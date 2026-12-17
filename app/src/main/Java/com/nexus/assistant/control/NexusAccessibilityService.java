package com.nexus.assistant.control;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONObject;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class NexusAccessibilityService extends AccessibilityService {
    private static volatile NexusAccessibilityService instance;

    @Override public void onServiceConnected() { super.onServiceConnected(); instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }
    @Override public void onDestroy() { if (instance == this) instance = null; super.onDestroy(); }

    public static boolean isConnected() { return instance != null; }

    public static String getVisibleUiTree() {
        NexusAccessibilityService service = instance;
        if (service == null) return "Accessibility service is not connected.";
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return "No accessible window tree is available.";
        StringBuilder out = new StringBuilder();
        try {
            appendNode(root, out, 0, new int[]{0});
            return out.toString();
        } finally { root.recycle(); }
    }

    private static void appendNode(AccessibilityNodeInfo node, StringBuilder out, int depth, int[] count) {
        if (node == null || count[0] >= 100 || out.length() > 6500) return;
        count[0]++;
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        if ((text != null && text.length() > 0) || (desc != null && desc.length() > 0) || node.isClickable()) {
            android.graphics.Rect bounds = new android.graphics.Rect();
            node.getBoundsInScreen(bounds);
            for (int i = 0; i < Math.min(depth, 5); i++) out.append("  ");
            out.append("- ");
            if (text != null) out.append("text=").append(text);
            if (desc != null) out.append(" desc=").append(desc);
            out.append(" clickable=").append(node.isClickable())
                    .append(" bounds=[").append(bounds.left).append(',').append(bounds.top).append(',')
                    .append(bounds.right).append(',').append(bounds.bottom).append("]\n");
        }
        for (int i = 0; i < node.getChildCount() && count[0] < 100; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                appendNode(child, out, depth + 1, count);
                child.recycle();
            }
        }
    }

    public static boolean execute(JSONObject action) throws Exception {
        NexusAccessibilityService service = instance;
        if (service == null) throw new IllegalStateException("Enable NEXUS in Android Accessibility settings first.");
        String type = action.optString("type", "").toLowerCase();
        switch (type) {
            case "tap":
                requireFields(action, "x", "y");
                return service.gesture(action.optDouble("x"), action.optDouble("y"),
                        action.optDouble("x"), action.optDouble("y"), 75);
            case "long_press":
                requireFields(action, "x", "y");
                return service.gesture(action.optDouble("x"), action.optDouble("y"),
                        action.optDouble("x"), action.optDouble("y"), 850);
            case "swipe":
                requireFields(action, "x1", "y1", "x2", "y2");
                return service.gesture(action.optDouble("x1"), action.optDouble("y1"),
                        action.optDouble("x2"), action.optDouble("y2"),
                        Math.max(150, Math.min(1200, action.optLong("duration_ms", 400))));
            case "type": return service.typeText(action.optString("text", ""));
            case "back": return service.performGlobalAction(GLOBAL_ACTION_BACK);
            case "home": return service.performGlobalAction(GLOBAL_ACTION_HOME);
            case "wait": SystemClock.sleep(Math.max(300, Math.min(4000, action.optLong("duration_ms", 1000)))); return true;
            default: throw new IllegalArgumentException("Unsupported action type: " + type);
        }
    }

    private static void requireFields(JSONObject action, String... names) {
        for (String name : names) if (!action.has(name)) throw new IllegalArgumentException("Action is missing coordinate: " + name);
    }

    private boolean typeText(String value) {
        if (value.length() > 2000) value = value.substring(0, 2000);
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null) focused = root;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        boolean result = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        if (focused != root) focused.recycle();
        root.recycle();
        return result;
    }

    private boolean gesture(double x1, double y1, double x2, double y2, long duration) throws Exception {
        android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
        android.view.WindowManager windowManager = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
        //noinspection deprecation
        windowManager.getDefaultDisplay().getRealMetrics(metrics);
        if (x1 < 0 || y1 < 0 || x2 < 0 || y2 < 0 ||
                x1 >= metrics.widthPixels || x2 >= metrics.widthPixels ||
                y1 >= metrics.heightPixels || y2 >= metrics.heightPixels) {
            throw new IllegalArgumentException("Gesture coordinates are outside the current screen.");
        }
        Path path = new Path();
        path.moveTo((float) x1, (float) y1);
        path.lineTo((float) x2, (float) y2);
        GestureDescription.Builder builder = new GestureDescription.Builder();
        builder.addStroke(new GestureDescription.StrokeDescription(path, 0, duration));
        CountDownLatch dispatchLatch = new CountDownLatch(1);
        CountDownLatch completionLatch = new CountDownLatch(1);
        AtomicBoolean started = new AtomicBoolean(false);
        AtomicBoolean completed = new AtomicBoolean(false);
        Handler mainHandler = new Handler(getMainLooper());
        boolean posted = mainHandler.post(() -> {
            boolean accepted = dispatchGesture(builder.build(), new GestureResultCallback() {
                @Override public void onCompleted(GestureDescription gestureDescription) {
                    completed.set(true); completionLatch.countDown();
                }
                @Override public void onCancelled(GestureDescription gestureDescription) { completionLatch.countDown(); }
            }, mainHandler);
            started.set(accepted);
            dispatchLatch.countDown();
        });
        return posted && dispatchLatch.await(2, TimeUnit.SECONDS) && started.get()
                && completionLatch.await(3, TimeUnit.SECONDS) && completed.get();
    }
}
