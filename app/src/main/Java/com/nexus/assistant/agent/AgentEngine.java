package com.nexus.assistant.agent;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.nexus.assistant.api.AIProvider;
import com.nexus.assistant.api.ProviderFactory;
import com.nexus.assistant.control.NexusAccessibilityService;
import com.nexus.assistant.control.ActionExecutor;
import com.nexus.assistant.vision.ScreenCaptureService;

import org.json.JSONObject;
import org.json.JSONException;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AgentEngine implements Runnable {
    public static final String ACTION_STATUS = "com.nexus.assistant.AGENT_STATUS";
    public static final String EXTRA_STATUS = "status";
    private static final String TAG = "NEXUS-Agent";
    private final Context context;
    private final String goal;
    private volatile boolean stopped;

    public AgentEngine(Context context, String goal) {
        this.context = context.getApplicationContext();
        this.goal = goal;
    }

    public void stop() { stopped = true; }

    @Override public void run() {
        try {
            AIProvider provider = ProviderFactory.create(context);
            post("NEXUS is working on: " + goal);
            String previousAction = "";
            int repeatedActionCount = 0;
            for (int step = 1; step <= 18 && !stopped; step++) {
                byte[] screenshot = ScreenCaptureService.captureJpeg(2500);
                if (screenshot == null) throw new IllegalStateException("Screen image unavailable. Restart screen sharing.");
                String tree = NexusAccessibilityService.getVisibleUiTree();
                String prompt = buildPrompt(goal, step, tree);
                post("Analyzing screen, step " + step + "/18...");
                String raw = provider.sendVisionRequest(prompt, screenshot);
                if (stopped) { post("Task stopped before the next action."); return; }
                JSONObject decision = parseJson(raw);
                String message = decision.optString("message", "");
                if (!message.isEmpty()) post(message);
                if (decision.optBoolean("requires_confirmation", false)) {
                    post("Paused: this step needs your confirmation. NEXUS did not perform it.");
                    return;
                }
                if (decision.optBoolean("done", false)) {
                    post("Task finished. " + message);
                    return;
                }
                JSONObject action = decision.optJSONObject("action");
                if (action == null) {
                    post("AI returned no action. Stopping to avoid guessing.");
                    return;
                }
                String actionType = action.optString("type", "").toLowerCase(Locale.ROOT);
                if ("stop".equals(actionType)) { post("Stopped by agent decision."); return; }
                if (hitsSensitiveControl(action, tree)) {
                    post("Paused before a sensitive control. Review the screen and continue manually.");
                    return;
                }
                String actionSignature = action.toString();
                if (actionSignature.equals(previousAction)) repeatedActionCount++; else repeatedActionCount = 1;
                previousAction = actionSignature;
                if (repeatedActionCount >= 3) {
                    post("Stopped because the same action repeated three times. This may be a loop.");
                    return;
                }
                post("Action: " + actionType);
                boolean ok = ActionExecutor.execute(action);
                if (!ok) { post("Action was not completed. Stopping for safety."); return; }
                Thread.sleep(900);
            }
            if (stopped) post("Task stopped.");
            else post("Reached the 18-step limit. Start another task to continue.");
        } catch (Exception e) {
            Log.e(TAG, "Agent failed", e);
            post("Error: " + e.getMessage());
        } finally {
            ScreenCaptureService.stopSession();
        }
    }


    private boolean hitsSensitiveControl(JSONObject action, String tree) {
        String type = action.optString("type", "").toLowerCase(Locale.ROOT);
        if (!"tap".equals(type) && !"long_press".equals(type) && !"swipe".equals(type)) return false;
        if (tree == null || tree.isEmpty()) return false;
        String[] riskyWords = {"pay", "payment", "purchase", "buy", "checkout", "delete", "remove",
                "send", "post", "publish", "share", "transfer", "subscribe", "confirm", "password",
                "security", "sign out", "log out", "revoke", "factory reset"};
        Pattern boundsPattern = Pattern.compile("bounds=\\[(\\d+),(\\d+),(\\d+),(\\d+)\\]");
        String[] lines = tree.split("\\n");
        for (String line : lines) {
            String lower = line.toLowerCase(Locale.ROOT);
            if (!lower.contains("clickable=true")) continue;
            boolean sensitive = false;
            for (String word : riskyWords) if (lower.contains(word)) { sensitive = true; break; }
            if (!sensitive) continue;
            Matcher matcher = boundsPattern.matcher(line);
            if (!matcher.find()) return true;
            double left = Double.parseDouble(matcher.group(1));
            double top = Double.parseDouble(matcher.group(2));
            double right = Double.parseDouble(matcher.group(3));
            double bottom = Double.parseDouble(matcher.group(4));
            if ("swipe".equals(type)) {
                double x1 = action.optDouble("x1"), y1 = action.optDouble("y1");
                double x2 = action.optDouble("x2"), y2 = action.optDouble("y2");
                if (inside(x1, y1, left, top, right, bottom) || inside(x2, y2, left, top, right, bottom)) return true;
            } else if (inside(action.optDouble("x"), action.optDouble("y"), left, top, right, bottom)) {
                return true;
            }
        }
        return false;
    }

    private boolean inside(double x, double y, double left, double top, double right, double bottom) {
        return x >= left && x <= right && y >= top && y <= bottom;
    }

    private String buildPrompt(String task, int step, String uiTree) {
        return "TASK: " + task + "\n" +
                "STEP: " + step + " of 18.\n" +
                "ACCESSIBILITY TREE (may be incomplete):\n" + uiTree + "\n\n" +
                "Look at the attached screenshot and accessibility tree. Decide exactly one next action. " +
                "Coordinates are absolute screen pixels from the screenshot's top-left. " +
                "Return only valid JSON with this schema: {\"message\":\"brief status\",\"done\":false,\"requires_confirmation\":false,\"action\":{\"type\":\"tap|long_press|swipe|type|back|home|wait\",...}}. " +
                "For tap/long_press use x,y. For swipe use x1,y1,x2,y2,duration_ms. For type use text. For wait use duration_ms. " +
                "If the task is complete set done=true and omit action. If the next action would purchase, pay, send/post a message, delete data, change account/security settings, install software, share private information, or make an irreversible change, set requires_confirmation=true and omit action. " +
                "Never claim an action happened unless it is visible in the screenshot. Prefer accessible controls when their bounds are clear. If uncertain, stop rather than guessing.";
    }

    private JSONObject parseJson(String raw) throws JSONException {
        if (raw == null) throw new JSONException("Empty AI response");
        String value = raw.trim();
        int start = value.indexOf('{');
        int end = value.lastIndexOf('}');
        if (start < 0 || end <= start) throw new JSONException("AI response was not a JSON object: " + value);
        return new JSONObject(value.substring(start, end + 1));
    }

    private void post(String message) {
        Intent intent = new Intent(ACTION_STATUS).setPackage(context.getPackageName());
        intent.putExtra(EXTRA_STATUS, message);
        context.sendBroadcast(intent);
    }
}
