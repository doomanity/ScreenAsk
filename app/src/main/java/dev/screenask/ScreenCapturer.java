package dev.screenask;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.DisplayMetrics;
import android.view.Display;

import java.nio.ByteBuffer;

/**
 * Android 14+ allows createVirtualDisplay only once per MediaProjection, so the display
 * lives as long as the session and a surface is attached only while grabbing a frame.
 */
final class ScreenCapturer {
    interface Callback {
        void onFrame(Bitmap bitmap);
        void onError(String message);
    }

    private final DisplayManager displays;
    private final HandlerThread thread = new HandlerThread("capture");
    private final Handler handler;
    private final VirtualDisplay virtualDisplay;
    private ImageReader reader;

    ScreenCapturer(Context context, MediaProjection projection) {
        displays = context.getSystemService(DisplayManager.class);
        thread.start();
        handler = new Handler(thread.getLooper());
        DisplayMetrics m = metrics();
        virtualDisplay = projection.createVirtualDisplay("screenask",
                m.widthPixels, m.heightPixels, m.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, handler);
    }

    /** Callback runs on the capture thread. One capture at a time. */
    void capture(Callback callback) {
        handler.post(() -> {
            try {
                start(callback);
            } catch (RuntimeException e) {
                detach();
                callback.onError("Capture failed: " + e.getMessage());
            }
        });
    }

    private void start(Callback callback) {
        DisplayMetrics m = metrics();
        ImageReader current = ImageReader.newInstance(
                m.widthPixels, m.heightPixels, PixelFormat.RGBA_8888, 2);
        reader = current;

        Runnable timeout = () -> {
            if (reader != current) return;
            detach();
            callback.onError("No frame received from the screen");
        };

        current.setOnImageAvailableListener(source -> {
            if (reader != current) return;
            Bitmap bitmap = null;
            String error = null;
            try (Image image = source.acquireLatestImage()) {
                if (image == null) return;
                bitmap = toBitmap(image);
            } catch (RuntimeException | OutOfMemoryError e) {
                error = "Capture failed: " + e.getMessage();
            }
            handler.removeCallbacks(timeout);
            detach();
            if (bitmap != null) callback.onFrame(bitmap);
            else callback.onError(error);
        }, handler);

        virtualDisplay.resize(m.widthPixels, m.heightPixels, m.densityDpi);
        virtualDisplay.setSurface(current.getSurface());
        handler.postDelayed(timeout, 3000);
    }

    private static Bitmap toBitmap(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer pixels = plane.getBuffer();
        int paddedWidth = plane.getRowStride() / plane.getPixelStride();
        Bitmap padded = Bitmap.createBitmap(paddedWidth, image.getHeight(), Bitmap.Config.ARGB_8888);
        padded.copyPixelsFromBuffer(pixels);
        if (paddedWidth == image.getWidth()) return padded;
        Bitmap cropped = Bitmap.createBitmap(padded, 0, 0, image.getWidth(), image.getHeight());
        padded.recycle();
        return cropped;
    }

    private void detach() {
        if (reader == null) return;
        virtualDisplay.setSurface(null);
        reader.close();
        reader = null;
    }

    @SuppressWarnings("deprecation")
    private DisplayMetrics metrics() {
        DisplayMetrics m = new DisplayMetrics();
        displays.getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m);
        return m;
    }

    void release() {
        handler.post(() -> {
            handler.removeCallbacksAndMessages(null);
            detach();
            virtualDisplay.release();
            thread.quitSafely();
        });
    }
}
