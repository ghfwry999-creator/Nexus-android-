package com.nexus.assistant.api;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import android.util.Base64;

/** Supports OpenAI-compatible chat completions, Gemini generateContent and Anthropic Messages. */
public final class HttpAIProvider implements AIProvider {
    private final String provider, baseUrl, apiKey, model, visionModel;
    private final int maxTokens;

    public HttpAIProvider(String provider, String baseUrl, String apiKey,
                          String model, String visionModel, int maxTokens) {
        this.provider = provider == null ? "OPENAI_COMPAT" : provider;
        this.baseUrl = baseUrl == null ? "" : baseUrl;
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model == null ? "" : model;
        this.visionModel = visionModel == null ? "" : visionModel;
        this.maxTokens = maxTokens;
    }

    @Override public String getName() { return provider; }

    @Override public String sendVisionRequest(String prompt, byte[] jpegImage) throws Exception {
        if (apiKey.isEmpty() && !"OPENAI_COMPAT".equals(provider)) throw new IllegalStateException("API key is missing. Open API Settings.");
        if (model.isEmpty()) throw new IllegalStateException("Model ID is missing. Open API Settings.");
        String chosenModel = visionModel.isEmpty() ? model : visionModel;
        if ("GEMINI".equals(provider)) return sendGemini(prompt, jpegImage, chosenModel);
        if ("ANTHROPIC".equals(provider)) return sendAnthropic(prompt, jpegImage, chosenModel);
        return sendOpenAICompatible(prompt, jpegImage, chosenModel);
    }

    private String sendOpenAICompatible(String prompt, byte[] jpeg, String chosenModel) throws Exception {
        String endpoint = baseUrl.endsWith("/chat/completions") ? baseUrl : baseUrl + "/chat/completions";
        String imageData = "data:image/jpeg;base64," + Base64.encodeToString(jpeg, Base64.NO_WRAP);
        JSONArray content = new JSONArray();
        content.put(new JSONObject().put("type", "text").put("text", prompt));
        content.put(new JSONObject().put("type", "image_url")
                .put("image_url", new JSONObject().put("url", imageData).put("detail", "high")));
        JSONObject message = new JSONObject().put("role", "user").put("content", content);
        JSONObject body = new JSONObject()
                .put("model", chosenModel)
                .put("messages", new JSONArray().put(new JSONObject()
                        .put("role", "system").put("content", "You are NEXUS, an Android UI agent. Return exactly one JSON object, no markdown."))
                        .put(message))
                .put("temperature", 0.2)
                .put("max_tokens", maxTokens);
        JSONObject result = post(endpoint, body, apiKey.isEmpty() ? null : "Bearer " + apiKey, null);
        return result.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");
    }

    private String sendGemini(String prompt, byte[] jpeg, String chosenModel) throws Exception {
        String root = baseUrl.isEmpty() ? "https://generativelanguage.googleapis.com/v1beta" : baseUrl;
        String endpoint = root + "/models/" + chosenModel + ":generateContent";
        JSONObject imagePart = new JSONObject().put("inlineData", new JSONObject()
                .put("mimeType", "image/jpeg")
                .put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP)));
        JSONArray parts = new JSONArray().put(new JSONObject().put("text", prompt)).put(imagePart);
        JSONObject body = new JSONObject()
                .put("systemInstruction", new JSONObject().put("parts", new JSONArray().put(
                        new JSONObject().put("text", "You are NEXUS, an Android UI agent. Return exactly one JSON object, no markdown."))))
                .put("contents", new JSONArray().put(new JSONObject().put("role", "user").put("parts", parts)))
                .put("generationConfig", new JSONObject().put("temperature", 0.2).put("maxOutputTokens", maxTokens));
        JSONObject result = post(endpoint, body, null, null);
        JSONArray responseParts = result.getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts");
        for (int i = 0; i < responseParts.length(); i++) {
            JSONObject part = responseParts.getJSONObject(i);
            if (part.has("text")) return part.getString("text");
        }
        throw new IllegalStateException("Gemini returned no text part.");
    }

    private String sendAnthropic(String prompt, byte[] jpeg, String chosenModel) throws Exception {
        String root = baseUrl.isEmpty() ? "https://api.anthropic.com" : baseUrl;
        String endpoint = root.endsWith("/v1/messages") ? root : root + "/v1/messages";
        String encoded = Base64.encodeToString(jpeg, Base64.NO_WRAP);
        JSONArray content = new JSONArray()
                .put(new JSONObject().put("type", "image").put("source", new JSONObject()
                        .put("type", "base64").put("media_type", "image/jpeg").put("data", encoded)))
                .put(new JSONObject().put("type", "text").put("text", prompt));
        JSONObject body = new JSONObject().put("model", chosenModel).put("max_tokens", maxTokens)
                .put("system", "You are NEXUS, an Android UI agent. Return exactly one JSON object, no markdown.")
                .put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", content)));
        JSONObject result = post(endpoint, body, null, "2026-10-21");
        JSONArray parts = result.getJSONArray("content");
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.getJSONObject(i);
            if ("text".equals(part.optString("type"))) return part.getString("text");
        }
        throw new IllegalStateException("Provider returned no text content.");
    }

    private JSONObject post(String endpoint, JSONObject body, String authorization, String anthropicVersion) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(45000);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        connection.setRequestProperty("Accept", "application/json");
        if (authorization != null) connection.setRequestProperty("Authorization", authorization);
        if ("ANTHROPIC".equals(provider)) {
            connection.setRequestProperty("x-api-key", apiKey);
            connection.setRequestProperty("anthropic-version", anthropicVersion);
        }
        if ("GEMINI".equals(provider)) connection.setRequestProperty("x-goog-api-key", apiKey);
        try {
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(data.length);
            try (OutputStream out = connection.getOutputStream()) { out.write(data); }
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
            String text = readAll(stream);
            if (code < 200 || code >= 300) throw new IllegalStateException("API HTTP " + code + ": " + text);
            return new JSONObject(text);
        } finally { connection.disconnect(); }
    }

    private static String readAll(InputStream input) throws Exception {
        if (input == null) return "";
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            return out.toString("UTF-8");
        }
    }
}
