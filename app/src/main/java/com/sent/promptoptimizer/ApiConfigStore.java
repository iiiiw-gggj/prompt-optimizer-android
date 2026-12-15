package com.sent.promptoptimizer;

import android.content.Context;
import android.content.SharedPreferences;

/** Stores model options separately from the encrypted API token. */
public final class ApiConfigStore {
    private final SharedPreferences preferences;
    private final ApiKeyStore keyStore;

    public ApiConfigStore(Context context) {
        Context app = context.getApplicationContext();
        preferences = app.getSharedPreferences("model_api_configuration", Context.MODE_PRIVATE);
        keyStore = new ApiKeyStore(app);
    }

    public ApiProfile readProfile() {
        return new ApiProfile(
            preferences.getString("provider", ApiProfile.PROVIDER_OPENAI),
            preferences.getString("base_url", ApiProfile.presetBaseUrl(ApiProfile.PROVIDER_OPENAI)),
            preferences.getString("model", ApiProfile.presetModel(ApiProfile.PROVIDER_OPENAI)),
            preferences.getFloat("temperature", 0.7f),
            preferences.getInt("max_tokens", 2048),
            preferences.getString("protocol", ApiProfile.PROTOCOL_CHAT_COMPLETIONS));
    }

    public boolean hasSavedKey() { return keyStore.hasToken(readProfile().getBaseUrl()); }
    public String readKey() { return keyStore.read(readProfile().getBaseUrl()); }
    public boolean isConfigured() { return preferences.getBoolean("configured", false); }
    public boolean isOnlineEnabled() { return preferences.getBoolean("online", false) && isConfigured(); }
    public void setOnlineEnabled(boolean enabled) { preferences.edit().putBoolean("online", enabled).apply(); }
    public boolean isHttpAllowed() { return preferences.getBoolean("allow_http", false); }
    public void clearKey() { keyStore.clear(); }

    public void save(ApiProfile profile, String replacementKey, boolean clearKey, boolean allowHttp) {
        if (!profile.usesHttps() && !allowHttp) {
            throw new IllegalArgumentException("使用 HTTP 前，请勾选可信本地服务确认。" );
        }
        String nextKey = replacementKey == null ? "" : replacementKey.trim();
        validateKey(nextKey);
        // Fail closed across the two stores. Callers re-enable online mode only after success.
        if (!preferences.edit().putBoolean("online", false).commit()) {
            throw new IllegalStateException("配置保存失败，请检查设备可用空间。" );
        }
        boolean addressChanged = !readProfile().getBaseUrl().equals(profile.getBaseUrl());
        if (clearKey || (addressChanged && nextKey.isEmpty())) keyStore.clear();
        if (!nextKey.isEmpty()) keyStore.save(nextKey, profile.getBaseUrl());
        boolean saved = preferences.edit()
            .putString("provider", profile.getProvider())
            .putString("base_url", profile.getBaseUrl())
            .putString("model", profile.getModel())
            .putFloat("temperature", profile.getTemperature())
            .putInt("max_tokens", profile.getMaxTokens())
            .putString("protocol", profile.getProtocol())
            .putBoolean("allow_http", allowHttp && !profile.usesHttps())
            .putBoolean("configured", true)
            .commit();
        if (!saved) throw new IllegalStateException("配置保存失败，请重试。" );
    }

    public static void validateKey(String key) {
        if (key.length() > 4096 || key.indexOf('\r') >= 0 || key.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("API 密钥格式不正确，请移除换行。" );
        }
    }
}
