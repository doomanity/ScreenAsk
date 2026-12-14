package dev.screenask;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Setup only: Android requires an Activity to grant the overlay and screen capture permissions. */
public final class MainActivity extends Activity {
    private static final int REQUEST_CAPTURE = 1;

    private Settings settings;
    private EditText keyField;
    private EditText modelField;
    private EditText promptField;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        settings = new Settings(this);

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        form.setPadding(pad, pad, pad, pad);

        keyField = field(form, "Claude API key", "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (settings.hasApiKey()) keyField.setHint("Saved. Leave empty to keep it");
        modelField = field(form, "Model", settings.model(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        promptField = field(form, "Instructions", settings.prompt(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);

        Button start = new Button(this);
        start.setText("Start overlay");
        start.setOnClickListener(view -> start());
        form.addView(start);

        ScrollView root = new ScrollView(this);
        root.setFitsSystemWindows(true);
        root.addView(form);
        setContentView(root);

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
    }

    private EditText field(LinearLayout form, String label, String value, int inputType) {
        TextView title = new TextView(this);
        title.setText(label);
        form.addView(title);
        EditText edit = new EditText(this);
        edit.setInputType(inputType);
        edit.setText(value);
        form.addView(edit);
        return edit;
    }

    private void start() {
        String key = keyField.getText().toString().trim();
        try {
            if (!key.isEmpty()) settings.saveApiKey(key);
        } catch (Exception e) {
            toast("Could not save key: " + e.getMessage());
            return;
        }
        if (!settings.hasApiKey()) {
            toast("Enter your API key");
            return;
        }
        settings.save(modelField.getText().toString().trim(),
                promptField.getText().toString().trim());

        if (!android.provider.Settings.canDrawOverlays(this)) {
            toast("Allow \"Display over other apps\", then tap Start again");
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }

        MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
        Intent consent = Build.VERSION.SDK_INT >= 34
                ? manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                : manager.createScreenCaptureIntent();
        startActivityForResult(consent, REQUEST_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_CAPTURE || resultCode != RESULT_OK || data == null) return;
        startForegroundService(new Intent(this, OverlayService.class)
                .putExtra(OverlayService.EXTRA_RESULT_CODE, resultCode)
                .putExtra(OverlayService.EXTRA_RESULT_DATA, data));
        finishAndRemoveTask();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
