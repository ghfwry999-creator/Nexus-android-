package com.nexus.assistant.api;

import android.content.Context;
import com.nexus.assistant.storage.ConfigManager;

public final class ProviderFactory {
    private ProviderFactory() { }

    public static AIProvider create(Context context) {
        ConfigManager config = new ConfigManager(context);
        return new HttpAIProvider(config.getProvider(), config.getBaseUrl(), config.getApiKey(),
                config.getModel(), config.getVisionModel(), config.getMaxTokens());
    }
}
