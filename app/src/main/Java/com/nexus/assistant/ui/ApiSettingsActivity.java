package com.nexus.assistant.ui;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.nexus.assistant.storage.ConfigManager;

public class ApiSettingsActivity extends Activity {
    private Spinner provider;
    private EditText baseUrl, apiKey, model, visionModel, maxTokens;
    private boolean loading;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        loadValues();
    }

    private void buildUi() {
        int pad = dp(20);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL); page.setPadding(pad, dp(24), pad, pad);
        page.setBackgroundColor(0xFF0B0B12);
        TextView title = new TextView(this); title.setText("API SETTINGS"); title.setTextSize(23); title.setTextColor(0xFFF4F1FF);
        page.addView(title);
        TextView hint = new TextView(this);
        hint.setText("Use your own provider, API key and model. API keys are encrypted with Android Keystore on this device.");
        hint.setTextColor(0xFFAAA3C1); hint.setTextSize(12); hint.setPadding(0, dp(8), 0, dp(18)); page.addView(hint);

        addLabel(page, "PROVIDER");
        provider = new Spinner(this);
        String[] providers = {"OpenAI-compatible / Custom", "Google Gemini API", "Anthropic API"};
        provider.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, providers));
        page.addView(provider, new LinearLayout.LayoutParams(-1, dp(48)));
        provider.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, android.view.View view, int position, long id) {
                if (!loading) {
                    if (baseUrl != null && (baseUrl.getText().toString().trim().isEmpty() || isKnownDefault(baseUrl.getText().toString().trim()))) {
                        baseUrl.setText(defaultUrl(position));
                    }
                }
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });

        addLabel(page, "BASE URL"); baseUrl = addField(page, "http://127.0.0.1:20128/v1");
        addLabel(page, "API KEY"); apiKey = addField(page, "Paste API key"); apiKey.setInputType(129);
        addLabel(page, "MODEL ID"); model = addField(page, "Provider model ID");
        addLabel(page, "VISION MODEL (OPTIONAL)"); visionModel = addField(page, "Leave blank to use Model ID");
        addLabel(page, "MAX RESPONSE TOKENS"); maxTokens = addField(page, "700"); maxTokens.setInputType(2);

        TextView examples = new TextView(this);
        examples.setText("Examples:\nOpenAI-compatible: https://openrouter.ai/api/v1\nGemini: https://generativelanguage.googleapis.com/v1beta\nAnthropic: https://api.anthropic.com\nLocal loopback endpoints such as http://127.0.0.1:20128/v1 are allowed. API keys are optional for OpenAI-compatible local endpoints.");
        examples.setTextColor(0xFF8D86A5); examples.setTextSize(11); examples.setPadding(0, dp(16), 0, dp(16)); page.addView(examples);

        Button save = new Button(this); save.setText("SAVE API CONFIGURATION"); save.setAllCaps(false);
        save.setTextColor(0xFFFFFFFF); save.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF8C72F7));
        page.addView(save, new LinearLayout.LayoutParams(-1, dp(52)));
        save.setOnClickListener(v -> saveConfig());
        ScrollView scroll = new ScrollView(this); scroll.addView(page); setContentView(scroll);
    }

    private void loadValues() {
        loading = true;
        ConfigManager config = new ConfigManager(this);
        String p = config.getProvider();
        provider.setSelection("GEMINI".equals(p) ? 1 : "ANTHROPIC".equals(p) ? 2 : 0);
        baseUrl.setText(config.getBaseUrl());
        apiKey.setText(config.getApiKey());
        model.setText(config.getModel());
        visionModel.setText(config.getVisionModel());
        maxTokens.setText(String.valueOf(config.getMaxTokens()));
        loading = false;
    }

    private void saveConfig() {
        String key = apiKey.getText().toString().trim();
        String modelId = model.getText().toString().trim();
        if (key.isEmpty() && provider.getSelectedItemPosition() != 0) { apiKey.setError("API key is required for this provider"); return; }
        if (modelId.isEmpty()) { model.setError("Model ID is required"); return; }
        if (baseUrl.getText().toString().trim().isEmpty()) { baseUrl.setError("Base URL is required"); return; }
        String code = provider.getSelectedItemPosition() == 1 ? "GEMINI" : provider.getSelectedItemPosition() == 2 ? "ANTHROPIC" : "OPENAI_COMPAT";
        int tokens = 700;
        try { tokens = Integer.parseInt(maxTokens.getText().toString().trim()); } catch (Exception ignored) { }
        try {
            new ConfigManager(this).save(code, baseUrl.getText().toString(), key, modelId,
                    visionModel.getText().toString(), tokens);
            Toast.makeText(this, "API configuration saved securely.", Toast.LENGTH_LONG).show();
            finish();
        } catch (Exception e) {
            Toast.makeText(this, "Could not encrypt and save the API key: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private boolean isKnownDefault(String url) {
        return url.equals("http://127.0.0.1:20128/v1") || url.equals("https://api.openai.com/v1") || url.equals("https://generativelanguage.googleapis.com/v1beta") || url.equals("https://api.anthropic.com");
    }
    private String defaultUrl(int pos) {
        if (pos == 1) return "https://generativelanguage.googleapis.com/v1beta";
        if (pos == 2) return "https://api.anthropic.com";
        return "http://127.0.0.1:20128/v1";
    }
    private void addLabel(LinearLayout parent, String text) {
        TextView label = new TextView(this); label.setText(text); label.setTextSize(10); label.setTextColor(0xFF9B93B5);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(14); p.bottomMargin = dp(5); parent.addView(label, p);
    }
    private EditText addField(LinearLayout parent, String hint) {
        EditText field = new EditText(this); field.setSingleLine(true); field.setTextSize(14);
        field.setTextColor(0xFFF7F5FF); field.setHintTextColor(0xFF777188); field.setHint(hint);
        field.setPadding(dp(12), dp(8), dp(12), dp(8)); field.setBackgroundColor(0xFF191724);
        parent.addView(field, new LinearLayout.LayoutParams(-1, dp(48))); return field;
    }
    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }
}
