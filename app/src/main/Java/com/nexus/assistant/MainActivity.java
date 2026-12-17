package com.nexus.assistant;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.BitmapFactory;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.nexus.assistant.control.NexusAccessibilityService;
import com.nexus.assistant.storage.ConfigManager;
import com.nexus.assistant.ui.ApiSettingsActivity;
import com.nexus.assistant.vision.ScreenCaptureService;

public class MainActivity extends Activity {
    private static final int REQUEST_SCREEN_CAPTURE = 4101;
    private static final int REQUEST_NOTIFICATIONS = 4102;
    private EditText taskInput;
    private TextView status;
    private ImageView screenPreview;
    private BroadcastReceiver statusReceiver;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        registerStatusReceiver();
        requestNotificationPermissionIfNeeded();
    }

    private void buildUi() {
        int pad = dp(20);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(pad, dp(22), pad, pad);
        page.setBackgroundColor(0xFF0B0B12);

        TextView logo = new TextView(this);
        logo.setText("NEXUS"); logo.setTextSize(30); logo.setTextColor(0xFFF4F1FF); logo.setLetterSpacing(0.16f);
        page.addView(logo);
        TextView subtitle = new TextView(this);
        subtitle.setText("MOBILE AGENT  /  0.1.0"); subtitle.setTextSize(11); subtitle.setTextColor(0xFF9B93B5);
        page.addView(subtitle, new LinearLayout.LayoutParams(-1, dp(28)));

        TextView heading = new TextView(this);
        heading.setText("What should I do?"); heading.setTextSize(21); heading.setTextColor(0xFFF4F1FF);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
        headingParams.topMargin = dp(26); page.addView(heading, headingParams);

        taskInput = new EditText(this);
        taskInput.setTextColor(0xFFF7F5FF); taskInput.setHintTextColor(0xFF777188);
        taskInput.setHint("Describe a task on your phone..."); taskInput.setTextSize(15);
        taskInput.setGravity(Gravity.TOP | Gravity.START); taskInput.setMinLines(3); taskInput.setMaxLines(5);
        taskInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        taskInput.setBackgroundColor(0xFF191724);
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(-1, -2);
        inputParams.topMargin = dp(12); page.addView(taskInput, inputParams);

        Button start = makeButton("START AUTONOMOUS TASK", 0xFF8C72F7, 0xFFFFFFFF);
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(-1, dp(52));
        buttonParams.topMargin = dp(14); page.addView(start, buttonParams);
        start.setOnClickListener(v -> beginTask());

        Button stop = makeButton("STOP NEXUS", 0xFF292536, 0xFFFFB8C0);
        LinearLayout.LayoutParams stopParams = new LinearLayout.LayoutParams(-1, dp(48));
        stopParams.topMargin = dp(9); page.addView(stop, stopParams);
        stop.setOnClickListener(v -> stopTask());

        Button settings = makeButton("API PROVIDERS & SETTINGS", 0xFF191724, 0xFFD8D1F2);
        LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(-1, dp(48));
        settingsParams.topMargin = dp(9); page.addView(settings, settingsParams);
        settings.setOnClickListener(v -> startActivity(new Intent(this, ApiSettingsActivity.class)));

        TextView setup = new TextView(this);
        setup.setText("REQUIRED SETUP"); setup.setTextSize(11); setup.setTextColor(0xFF9B93B5);
        LinearLayout.LayoutParams setupParams = new LinearLayout.LayoutParams(-1, -2);
        setupParams.topMargin = dp(26); page.addView(setup, setupParams);
        Button accessibility = makeButton("ENABLE ACCESSIBILITY CONTROL", 0xFF191724, 0xFFD8D1F2);
        LinearLayout.LayoutParams accessParams = new LinearLayout.LayoutParams(-1, dp(46));
        accessParams.topMargin = dp(8); page.addView(accessibility, accessParams);
        accessibility.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        TextView previewLabel = new TextView(this);
        previewLabel.setText("LAST SCREEN CAPTURE"); previewLabel.setTextSize(10); previewLabel.setTextColor(0xFF9B93B5);
        LinearLayout.LayoutParams previewLabelParams = new LinearLayout.LayoutParams(-1, -2);
        previewLabelParams.topMargin = dp(18); page.addView(previewLabel, previewLabelParams);
        screenPreview = new ImageView(this);
        screenPreview.setAdjustViewBounds(true);
        screenPreview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        screenPreview.setBackgroundColor(0xFF14121D);
        page.addView(screenPreview, new LinearLayout.LayoutParams(-1, dp(190)));

        status = new TextView(this);
        status.setText("Ready. Configure an API and enable accessibility control.");
        status.setTextSize(13); status.setTextColor(0xFFB7B0CD); status.setPadding(dp(13), dp(13), dp(13), dp(13));
        status.setBackgroundColor(0xFF14121D);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = dp(18); page.addView(status, statusParams);

        TextView footer = new TextView(this);
        footer.setText("Screen sharing is visible while active. NEXUS stops after 18 actions, on errors, or when you press STOP.");
        footer.setTextSize(11); footer.setTextColor(0xFF777188); footer.setPadding(2, dp(14), 2, 0);
        page.addView(footer);

        ScrollView scroll = new ScrollView(this); scroll.setFillViewport(true); scroll.addView(page);
        setContentView(scroll);
    }

    private Button makeButton(String text, int background, int foreground) {
        Button button = new Button(this);
        button.setText(text); button.setTextSize(12); button.setAllCaps(false);
        button.setTextColor(foreground); button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(background));
        return button;
    }

    private void beginTask() {
        String task = taskInput.getText().toString().trim();
        if (task.isEmpty()) { taskInput.setError("Enter a task first"); return; }
        ConfigManager config = new ConfigManager(this);
        if (!config.isConfigured()) {
            toast("Configure your API key and model first.");
            startActivity(new Intent(this, ApiSettingsActivity.class));
            return;
        }
        if (!NexusAccessibilityService.isConnected()) {
            status.setText(isAccessibilityEnabled()
                    ? "NEXUS accessibility service is not connected yet. Check that it is enabled, then return and try again."
                    : "Enable NEXUS in Accessibility settings, return here, then start again.");
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(taskInput.getWindowToken(), 0);
        new AlertDialog.Builder(this)
                .setTitle("Share your screen with NEXUS?")
                .setMessage("NEXUS captures screenshots and sends them to the AI provider configured in API Settings. Screens may contain private information. Screen sharing stays visible while the task runs.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (dialog, which) -> {
                    MediaProjectionManager manager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
                    status.setText("Waiting for Android screen-sharing permission...");
                    startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_SCREEN_CAPTURE);
                }).show();
    }

    private boolean isAccessibilityEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        String target = new ComponentName(this, NexusAccessibilityService.class).flattenToString();
        return enabled != null && enabled.toLowerCase().contains(target.toLowerCase());
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_SCREEN_CAPTURE) {
            if (resultCode != RESULT_OK || data == null) {
                status.setText("Screen sharing was not approved. No screen data was captured.");
                return;
            }
            Intent service = new Intent(this, ScreenCaptureService.class)
                    .setAction(ScreenCaptureService.ACTION_START)
                    .putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                    .putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                    .putExtra(ScreenCaptureService.EXTRA_GOAL, taskInput.getText().toString().trim());
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service); else startService(service);
            status.setText("NEXUS started. Watch the screen and use STOP at any time.");
        }
    }

    private void stopTask() {
        Intent stop = new Intent(this, ScreenCaptureService.class).setAction(ScreenCaptureService.ACTION_STOP);
        startService(stop);
        status.setText("Stop requested.");
    }

    private void registerStatusReceiver() {
        statusReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                String value = intent.getStringExtra("status");
                if (value != null) status.setText(value);
            }
        };
        IntentFilter filter = new IntentFilter("com.nexus.assistant.AGENT_STATUS");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(statusReceiver, filter);
    }

    @Override protected void onResume() {
        super.onResume();
        byte[] image = ScreenCaptureService.getLatestJpeg();
        if (screenPreview != null && image != null) {
            screenPreview.setImageBitmap(BitmapFactory.decodeByteArray(image, 0, image.length));
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
        }
    }

    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }

    @Override protected void onDestroy() {
        if (statusReceiver != null) {
            try { unregisterReceiver(statusReceiver); } catch (Exception ignored) { }
        }
        super.onDestroy();
    }
}
