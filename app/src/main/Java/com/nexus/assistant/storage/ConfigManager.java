package com.nexus.assistant.storage;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class ConfigManager {
    private static final String PREFS = "nexus_config";
    private static final String KEY_ALIAS = "nexus_api_key_v1";
    private final SharedPreferences prefs;

    public ConfigManager(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getProvider() { return prefs.getString("provider", "OPENAI_COMPAT"); }
    public String getBaseUrl() { return prefs.getString("base_url", "http://127.0.0.1:20128/v1"); }
    public String getModel() { return prefs.getString("model", ""); }
    public String getVisionModel() { return prefs.getString("vision_model", ""); }
    public int getMaxTokens() { return prefs.getInt("max_tokens", 700); }

    public void save(String provider, String baseUrl, String apiKey, String model, String visionModel, int maxTokens) throws Exception {
        String encrypted = encrypt(apiKey == null ? "" : apiKey.trim());
        prefs.edit()
                .putString("provider", provider)
                .putString("base_url", trimSlash(baseUrl == null ? "" : baseUrl.trim()))
                .putString("api_key_enc", encrypted)
                .putString("model", model == null ? "" : model.trim())
                .putString("vision_model", visionModel == null ? "" : visionModel.trim())
                .putInt("max_tokens", Math.max(256, Math.min(4096, maxTokens)))
                .apply();
    }

    public String getApiKey() {
        try { return decrypt(prefs.getString("api_key_enc", "")); }
        catch (Exception e) { return ""; }
    }

    public boolean isConfigured() {
        boolean keyRequired = !"OPENAI_COMPAT".equals(getProvider());
        return !getModel().isEmpty() && (!keyRequired || !getApiKey().isEmpty());
    }

    private static String trimSlash(String value) {
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        return value;
    }

    private SecretKey getOrCreateKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        java.security.Key existing = ks.getKey(KEY_ALIAS, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;

        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }

    private String encrypt(String plain) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        byte[] iv = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        byte[] combined = new byte[iv.length + ciphertext.length];
        System.arraycopy(iv, 0, combined, 0, iv.length);
        System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
        return Base64.encodeToString(combined, Base64.NO_WRAP);
    }

    private String decrypt(String encoded) throws Exception {
        if (encoded == null || encoded.isEmpty()) return "";
        byte[] combined = Base64.decode(encoded, Base64.NO_WRAP);
        byte[] iv = new byte[12];
        byte[] ciphertext = new byte[combined.length - iv.length];
        System.arraycopy(combined, 0, iv, 0, iv.length);
        System.arraycopy(combined, iv.length, ciphertext, 0, ciphertext.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
    }
}
