# NEXUS Mobile

Native Java Android agent prototype. Package: `com.nexus.assistant`.

## What is implemented

- Chat-style task input and a dark Android interface.
- Per-session Android screen-sharing consent using MediaProjection.
- Screenshot capture as JPEG, sent to the configured vision model.
- Accessibility service for taps, long presses, swipes, text entry, Back, Home and timed waits.
- Autonomous screenshot -> AI decision -> action -> screenshot loop.
- Maximum 18 actions per task, repeated-action loop detection and a STOP button plus notification action.
- OpenAI-compatible/custom chat-completions API, native Gemini `generateContent`, and native Anthropic `messages` adapters.
- Separate model ID and optional vision model ID.
- API key encrypted with Android Keystore (AES/GCM) before storage.
- Local HTTP is allowed only for `localhost` and `127.0.0.1`, useful for a local OpenAI-compatible proxy.
- Pauses instead of attempting a step when the model flags a sensitive action or a tap targets an accessible control labelled with a sensitive term.

## Requirements

- Android Studio with JDK 17.
- Android Gradle Plugin 8.13.2 and Gradle 8.13.
- Android SDK Platform 35.
- Device running Android 8.0 (API 26) or newer. The existing Redmi Note 8 / Android 11 setup is within the minimum supported range.

This repository is a source project, not a prebuilt APK. Open the `NEXUS_Mobile` folder in Android Studio, allow Gradle sync, then choose **Build > Build Bundle(s) / APK(s) > Build APK(s)**. The resulting debug APK is normally under `app/build/outputs/apk/debug/`.

## First run

1. Install and open NEXUS Mobile.
2. Open **API Providers & Settings**.
3. Choose a provider, set its base URL, API key (optional only for OpenAI-compatible endpoints), and a vision-capable model ID. You may set a different vision model ID.
4. Save the settings.
5. Open **Enable Accessibility Control** and enable NEXUS Mobile in Android Accessibility settings.
6. Return to NEXUS Mobile, enter a task and press **Start Autonomous Task**.
7. Read the screen-sharing disclosure and accept Android's system screen-capture prompt. On Android versions that offer a choice, select the entire screen rather than a single app window.
8. Press **STOP NEXUS** in the app or use **Stop** in the ongoing notification to end the session.

The app requests screen-capture approval for every session. Android also displays an ongoing notification while capture is active.

## Provider settings

### OpenAI-compatible / custom

- Base URL example: `https://api.openai.com/v1`
- OpenRouter example: `https://openrouter.ai/api/v1`
- Default local proxy: `http://127.0.0.1:20128/v1` (fits a same-phone OpenAI-compatible service such as an OmniRoute instance listening on that port).
- Endpoint: `/chat/completions`
- The selected model must accept image input using the OpenAI chat-completions image format.
- API key can be blank for local compatible endpoints with no authentication.

### Gemini

- Base URL: `https://generativelanguage.googleapis.com/v1beta`
- The model ID is the model name only, for example the current vision-capable model identifier shown in your provider console.
- Uses `generateContent` with `inlineData` image content and the `x-goog-api-key` header.

### Anthropic

- Base URL: `https://api.anthropic.com`
- Model ID must be an image-capable model available to your API account.
- Uses the Messages API with base64 image content and Anthropic API version `2026-10-21`.

Provider model availability and pricing change. Use model IDs shown by the provider you configured.

## Agent response contract

The model is asked to return one JSON object per screenshot:

```json
{
  "message": "Brief user-facing status",
  "done": false,
  "requires_confirmation": false,
  "action": {
    "type": "tap",
    "x": 420,
    "y": 860
  }
}
```

Supported actions:

- `tap`: `x`, `y`
- `long_press`: `x`, `y`
- `swipe`: `x1`, `y1`, `x2`, `y2`, optional `duration_ms`
- `type`: `text`
- `back`
- `home`
- `wait`: optional `duration_ms`

Set `done: true` and omit `action` when the task is complete. Set `requires_confirmation: true` when a step should be reviewed by the user. NEXUS pauses rather than carrying out that step.

## Important limitations

- Screenshots are uploaded to the AI provider configured by the user. Do not run NEXUS over private screens unless you are comfortable sending those images to that provider.
- Accessibility permission gives the app broad ability to inspect and interact with the interface. Enable it only if you trust this installed build.
- The sensitive-control pause is a best-effort heuristic, not a perfect safety boundary. Review actions and keep the STOP control available. Do not use the prototype for banking, purchases, account security changes, or other high-impact tasks.
- Some apps hide content from screen capture or do not expose controls through Accessibility. Secure fields, protected media and custom views may not work.
- This first prototype does not support voice input, background wake words, persistent memory across tasks, app-specific deep links, or a live video stream. The screen preview shows the latest captured frame when you return to NEXUS.
- A provider must offer a vision-capable model. Text-only models will not work for screen understanding.
- Stop interrupts the next agent step; an already-running HTTPS request can take up to 45 seconds to return.

## Android platform notes

MediaProjection is started only after the user grants system consent. Android 14+ requires the media-projection foreground-service type and specific permission, and the same projection token must not be used to create multiple virtual displays. This prototype creates one virtual display per user-approved session.

Accessibility gestures use Android's `dispatchGesture()` API and require `canPerformGestures` in the accessibility service metadata.

References:

- https://developer.android.com/media/grow/media-projection
- https://developer.android.com/develop/background-work/services/fgs/service-types
- https://developer.android.com/guide/topics/ui/accessibility/service
