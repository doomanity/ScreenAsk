package dev.screenask;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class OverlayService extends Service {
    static final String EXTRA_RESULT_CODE = "resultCode";
    static final String EXTRA_RESULT_DATA = "resultData";
    private static final String ACTION_STOP = "dev.screenask.STOP";
    private static final String CHANNEL = "overlay";
    private static final int GREEN = 0xFF33FF66;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();

    private WindowManager windows;
    private MediaProjection projection;
    private ScreenCapturer capturer;

    private TextView bubble;
    private WindowManager.LayoutParams bubbleParams;
    private LinearLayout panel;
    private WindowManager.LayoutParams panelParams;
    private TextView answerView;
    private ScrollView scroll;

    private boolean busy;
    private boolean destroyed;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (projection != null) return START_NOT_STICKY;

        // Order matters: the foreground service must exist before getMediaProjection().
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);

        Intent data = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED);
        if (data == null || resultCode != Activity.RESULT_OK) {
            stopSelf();
            return START_NOT_STICKY;
        }

        try {
            projection = getSystemService(MediaProjectionManager.class)
                    .getMediaProjection(resultCode, data);
            projection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    stopSelf();
                }
            }, main);
            capturer = new ScreenCapturer(this, projection);
            windows = getSystemService(WindowManager.class);
            addBubble();
            addPanel();
        } catch (RuntimeException e) {
            android.util.Log.e("ScreenAsk", "Start failed", e);
            android.widget.Toast.makeText(this, "Start failed: " + e.getMessage(),
                    android.widget.Toast.LENGTH_LONG).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private Notification notification() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Overlay", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, OverlayService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("ScreenAsk is running")
                .setContentText("Tap the bubble to ask about the screen")
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .setOngoing(true)
                .build();
    }

    private void addBubble() {
        bubble = new TextView(this);
        bubble.setText("?");
        bubble.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        bubble.setTextSize(24);
        bubble.setTextColor(GREEN);
        bubble.setGravity(Gravity.CENTER);
        bubble.setBackground(retroBox());

        bubbleParams = overlayParams(dp(56), dp(56));
        bubbleParams.gravity = Gravity.TOP | Gravity.START;
        bubbleParams.x = dp(8);
        bubbleParams.y = dp(160);

        int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        bubble.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private boolean dragged;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startX = bubbleParams.x;
                        startY = bubbleParams.y;
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        if (Math.hypot(dx, dy) > slop) dragged = true;
                        if (dragged) {
                            bubbleParams.x = startX + Math.round(dx);
                            bubbleParams.y = startY + Math.round(dy);
                            windows.updateViewLayout(bubble, bubbleParams);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragged) view.performClick();
                        return true;
                    default:
                        return true;
                }
            }
        });
        bubble.setOnClickListener(view -> askAboutScreen());
        windows.addView(bubble, bubbleParams);
    }

    private static final int GRAY = 0xFFC0C0C0;
    private static final int NAVY = 0xFF000080;

    private void addPanel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(8), dp(6), dp(8), dp(8));
        panel.setBackground(retroBox());

        LinearLayout titleBar = new LinearLayout(this);
        titleBar.setGravity(Gravity.CENTER_VERTICAL);
        titleBar.setBackgroundColor(GREEN);
        titleBar.setPadding(dp(6), dp(2), dp(6), dp(2));
        TextView title = new TextView(this);
        title.setText("SCREENASK.EXE");
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setTextColor(Color.BLACK);
        titleBar.addView(title, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        titleBar.addView(button("[COPY]", view -> getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("answer", answerView.getText()))));
        titleBar.addView(button("[X]", view -> panel.setVisibility(View.GONE)));
        titleBar.addView(button("[OFF]", view -> stopSelf()));
        panel.addView(titleBar);

        answerView = new TextView(this);
        answerView.setTypeface(Typeface.MONOSPACE);
        answerView.setTextColor(GREEN);
        answerView.setTextSize(14);
        answerView.setPadding(dp(4), dp(8), dp(4), dp(4));
        scroll = new ScrollView(this);
        scroll.addView(answerView);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        panelParams = overlayParams(WindowManager.LayoutParams.MATCH_PARENT, panelHeight());
        panelParams.gravity = Gravity.BOTTOM;
        panelParams.horizontalMargin = 0.03f;
        panelParams.verticalMargin = 0.02f;
        panel.setVisibility(View.GONE);
        windows.addView(panel, panelParams);
    }

    private TextView button(String label, View.OnClickListener listener) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        button.setTextColor(Color.BLACK);
        button.setPadding(dp(8), dp(6), dp(8), dp(6));
        button.setOnClickListener(listener);
        return button;
    }

    private GradientDrawable retroBox() {
        GradientDrawable box = new GradientDrawable();
        box.setShape(GradientDrawable.RECTANGLE);
        box.setColor(0xF2000000);
        box.setStroke(dp(2), GREEN);
        return box;
    }

    private WindowManager.LayoutParams overlayParams(int width, int height) {
        return new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
    }

    private void askAboutScreen() {
        if (busy) return;
        busy = true;
        // Hide our own windows so they are not part of the screenshot.
        bubble.setVisibility(View.INVISIBLE);
        panel.setVisibility(View.GONE);
        main.postDelayed(() -> {
            if (destroyed) return;
            capturer.capture(new ScreenCapturer.Callback() {
                @Override
                public void onFrame(Bitmap bitmap) {
                    main.post(() -> send(bitmap));
                }

                @Override
                public void onError(String message) {
                    main.post(() -> finishRequest(message));
                }
            });
        }, 250);
    }

    private void send(Bitmap screenshot) {
        if (destroyed) {
            screenshot.recycle();
            return;
        }
        bubble.setText("...");
        bubble.setVisibility(View.VISIBLE);
        show("> READING SCREEN, ASKING CLAUDE_");
        network.execute(() -> {
            String result;
            try {
                Settings settings = new Settings(this);
                result = ClaudeClient.ask(
                        settings.apiKey(), settings.model(), settings.prompt(), screenshot);
            } catch (Exception | OutOfMemoryError e) {
                result = "Error: " + e.getMessage();
            } finally {
                screenshot.recycle();
            }
            String answer = result;
            main.post(() -> finishRequest(answer));
        });
    }

    private void finishRequest(String text) {
        if (destroyed) return;
        busy = false;
        bubble.setText("?");
        bubble.setVisibility(View.VISIBLE);
        show(text);
    }

    private void show(String text) {
        answerView.setText(text);
        scroll.scrollTo(0, 0);
        panel.setVisibility(View.VISIBLE);
    }

    private int panelHeight() {
        return Math.round(getResources().getDisplayMetrics().heightPixels * 0.45f);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (panel == null || !panel.isAttachedToWindow()) return;
        panelParams.height = panelHeight();
        windows.updateViewLayout(panel, panelParams);
        bubbleParams.x = dp(8);
        bubbleParams.y = dp(80);
        windows.updateViewLayout(bubble, bubbleParams);
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        network.shutdownNow();
        if (bubble != null && bubble.isAttachedToWindow()) windows.removeView(bubble);
        if (panel != null && panel.isAttachedToWindow()) windows.removeView(panel);
        if (capturer != null) capturer.release();
        if (projection != null) projection.stop();
        super.onDestroy();
    }
}
