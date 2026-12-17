package com.nexus.assistant.control;

import org.json.JSONObject;

/** Single gateway for actions emitted by the agent. */
public final class ActionExecutor {
    private ActionExecutor() { }

    public static boolean execute(JSONObject action) throws Exception {
        if (action == null) throw new IllegalArgumentException("Action is missing.");
        return NexusAccessibilityService.execute(action);
    }
}
