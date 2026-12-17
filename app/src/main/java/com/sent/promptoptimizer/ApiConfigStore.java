package com.sent.promptoptimizer;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Stores saved model options separately from each encrypted API token. */
public final class ApiConfigStore {
    private static final String PREFS = "model_api_configuration";
    private static final String PROFILES = "profiles_json_v1";
    private static final String ACTIVE_PROFILE = "active_profile_id_v1";
    private static final int MAX_PROFILES = 50;

    private final SharedPreferences preferences;
    private final ApiKeyStore keyStore;

    public ApiConfigStore(Context context) {
        Context app = context.getApplicationContext();
        preferences = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        keyStore = new ApiKeyStore(app);
        migrateLegacyProfile();
    }

    /** Returns a stable, editable snapshot of every saved model configuration. */
    public synchronized List<ApiProfile> listProfiles() {
        ensureProfileList();
        return Collections.unmodifiableList(parseProfiles(preferences.getString(PROFILES, "[]")));
    }

    public synchronized String getActiveProfileId() {
        ensureProfileList();
        String id = preferences.getString(ACTIVE_PROFILE, "");
        if (findProfile(id) == null) {
            List<ApiProfile> profiles = parseProfiles(preferences.getString(PROFILES, "[]"));
            return profiles.isEmpty() ? "default" : profiles.get(0).getId();
        }
        return id;
    }

    public synchronized ApiProfile readProfile() {
        return readProfile(getActiveProfileId());
    }

    public synchronized ApiProfile readProfile(String profileId) {
        ensureProfileList();
        ApiProfile found = findProfile(profileId);
        if (found != null) return found;
        return defaultProfile();
    }

    public synchronized void selectProfile(String profileId) {
        ensureProfileList();
        if (findProfile(profileId) == null) throw new IllegalArgumentException("找不到这个模型配置。");
        if (!preferences.edit().putString(ACTIVE_PROFILE, profileId).commit()) {
            throw new IllegalStateException("模型配置切换失败，请重试。");
        }
    }

    public synchronized boolean hasSavedKey() {
        ApiProfile profile = readProfile();
        return keyStore.hasToken(profile.getId(), profile.getBaseUrl());
    }

    public synchronized boolean hasSavedKey(String profileId) {
        ApiProfile profile = findProfile(profileId);
        return profile != null && keyStore.hasToken(profile.getId(), profile.getBaseUrl());
    }

    public synchronized String readKey() {
        ApiProfile profile = readProfile();
        return keyStore.read(profile.getId(), profile.getBaseUrl());
    }

    public synchronized String readKey(String profileId) {
        ApiProfile profile = findProfile(profileId);
        return profile == null ? "" : keyStore.read(profile.getId(), profile.getBaseUrl());
    }

    public synchronized boolean isConfigured() {
        return !listProfiles().isEmpty();
    }

    public synchronized boolean isOnlineEnabled() {
        return preferences.getBoolean("online", false) && isConfigured();
    }

    public synchronized void setOnlineEnabled(boolean enabled) {
        preferences.edit().putBoolean("online", enabled && isConfigured()).apply();
    }

    public synchronized boolean isHttpAllowed() { return isHttpAllowed(getActiveProfileId()); }

    public synchronized boolean isHttpAllowed(String profileId) {
        return preferences.getBoolean("allow_http_profile_" + profileId, false);
    }

    public synchronized void clearKey() { keyStore.clear(readProfile().getId()); }

    public synchronized void deleteProfile(String profileId) {
        ensureProfileList();
        List<ApiProfile> profiles = parseProfiles(preferences.getString(PROFILES, "[]"));
        ApiProfile found = null;
        for (ApiProfile profile : profiles) if (profile.getId().equals(profileId)) { found = profile; break; }
        if (found == null) throw new IllegalArgumentException("找不到这个模型配置。");
        boolean wasActive = found.getId().equals(preferences.getString(ACTIVE_PROFILE, ""));
        profiles.remove(found);
        keyStore.clear(found.getId());
        SharedPreferences.Editor editor = preferences.edit().putString(PROFILES, serializeProfiles(profiles))
            .remove("allow_http_profile_" + found.getId());
        if (wasActive) {
            editor.putBoolean("online", false);
            if (profiles.isEmpty()) editor.remove(ACTIVE_PROFILE);
            else editor.putString(ACTIVE_PROFILE, profiles.get(0).getId());
        }
        if (!editor.commit()) throw new IllegalStateException("模型配置删除失败，请重试。");
    }

    public synchronized void save(ApiProfile profile, String replacementKey, boolean clearKey, boolean allowHttp) {
        if (profile == null) throw new IllegalArgumentException("模型配置无效。");
        if (!profile.usesHttps()) {
            if (!profile.isHttpHostLocalOrPrivate()) {
                throw new IllegalArgumentException("明文 HTTP 仅允许 localhost、.local 或私有网段地址，请改用 HTTPS 或本机/局域网服务。");
            }
            if (!allowHttp) throw new IllegalArgumentException("使用 HTTP 前，请勾选可信本地服务确认。");
        }
        String nextKey = replacementKey == null ? "" : replacementKey.trim();
        validateKey(nextKey);
        if (!preferences.edit().putBoolean("online", false).commit()) {
            throw new IllegalStateException("配置保存失败，请检查设备可用空间。");
        }

        ensureProfileList();
        List<ApiProfile> profiles = parseProfiles(preferences.getString(PROFILES, "[]"));
        ApiProfile old = null;
        int oldIndex = -1;
        for (int i = 0; i < profiles.size(); i++) {
            if (profiles.get(i).getId().equals(profile.getId())) { old = profiles.get(i); oldIndex = i; break; }
        }
        if (old == null && profiles.size() >= MAX_PROFILES) {
            throw new IllegalStateException("最多保存 " + MAX_PROFILES + " 个模型配置。");
        }

        ApiProfile stored = withDefaultName(profile);
        if (clearKey || (old != null && !old.getBaseUrl().equals(stored.getBaseUrl()) && nextKey.isEmpty())) {
            keyStore.clear(stored.getId());
        }
        if (!nextKey.isEmpty()) keyStore.save(stored.getId(), nextKey, stored.getBaseUrl());
        if (oldIndex >= 0) profiles.set(oldIndex, stored); else profiles.add(0, stored);

        boolean saved = preferences.edit()
            .putString(PROFILES, serializeProfiles(profiles))
            .putString(ACTIVE_PROFILE, stored.getId())
            .putBoolean("allow_http_profile_" + stored.getId(), allowHttp && !stored.usesHttps())
            .commit();
        if (!saved) throw new IllegalStateException("配置保存失败，请重试。");
    }

    private ApiProfile withDefaultName(ApiProfile profile) {
        if (!profile.getName().trim().isEmpty()) return profile;
        String displayName = profile.getProvider() + " · " + profile.getModel();
        if (displayName.length() > 80) displayName = displayName.substring(0, 80);
        return new ApiProfile(profile.getId(), displayName, profile.getProvider(), profile.getBaseUrl(),
            profile.getModel(), profile.getTemperature(), profile.getMaxInputTokens(), profile.getMaxTokens(),
            profile.getThinkingStrength(), profile.getProtocol());
    }

    private void migrateLegacyProfile() {
        if (preferences.contains(PROFILES)) return;
        if (!preferences.getBoolean("configured", false)) {
            preferences.edit().putString(PROFILES, "[]").commit();
            return;
        }
        String provider = preferences.getString("provider", ApiProfile.PROVIDER_OPENAI);
        String baseUrl = preferences.getString("base_url", ApiProfile.presetBaseUrl(provider));
        String model = preferences.getString("model", ApiProfile.presetModel(provider));
        try {
            ApiProfile legacy = withDefaultName(new ApiProfile("legacy-default", "", provider,
                baseUrl, model, preferences.getFloat("temperature", 0.7f),
                ApiProfile.DEFAULT_MAX_INPUT_TOKENS, preferences.getInt("max_tokens", 2048),
                ApiProfile.THINKING_AUTO,
                preferences.getString("protocol", ApiProfile.PROTOCOL_CHAT_COMPLETIONS)));
            keyStore.migrateLegacyToken(legacy.getId(), legacy.getBaseUrl());
            List<ApiProfile> migrated = new ArrayList<>();
            migrated.add(legacy);
            boolean saved = preferences.edit()
                .putString(PROFILES, serializeProfiles(migrated))
                .putString(ACTIVE_PROFILE, legacy.getId())
                .putBoolean("allow_http_profile_" + legacy.getId(), preferences.getBoolean("allow_http", false))
                .commit();
            if (!saved) throw new IllegalStateException("配置迁移失败，请重启应用重试。");
        } catch (RuntimeException exception) {
            if (exception instanceof IllegalStateException) throw exception;
            throw new IllegalStateException("旧模型配置迁移失败，请检查原有 API 配置。");
        }
    }

    private void ensureProfileList() {
        if (!preferences.contains(PROFILES)) migrateLegacyProfile();
    }

    private ApiProfile findProfile(String profileId) {
        if (profileId == null || profileId.isEmpty()) return null;
        for (ApiProfile profile : parseProfiles(preferences.getString(PROFILES, "[]"))) {
            if (profile.getId().equals(profileId)) return profile;
        }
        return null;
    }

    private static ApiProfile defaultProfile() {
        String provider = ApiProfile.PROVIDER_OPENAI;
        return new ApiProfile("default", "", provider, ApiProfile.presetBaseUrl(provider),
            ApiProfile.presetModel(provider), 0.7f, ApiProfile.DEFAULT_MAX_INPUT_TOKENS,
            ApiProfile.DEFAULT_MAX_OUTPUT_TOKENS, ApiProfile.THINKING_AUTO,
            ApiProfile.PROTOCOL_CHAT_COMPLETIONS);
    }

    static String serializeProfiles(List<ApiProfile> profiles) {
        JSONArray array = new JSONArray();
        for (ApiProfile profile : profiles) {
            JSONObject item = new JSONObject();
            try {
                item.put("id", profile.getId());
                item.put("name", profile.getName());
                item.put("provider", profile.getProvider());
                item.put("base_url", profile.getBaseUrl());
                item.put("model", profile.getModel());
                item.put("temperature", (double) profile.getTemperature());
                item.put("max_input_tokens", profile.getMaxInputTokens());
                item.put("max_output_tokens", profile.getMaxTokens());
                item.put("thinking_strength", profile.getThinkingStrength());
                item.put("protocol", profile.getProtocol());
                array.put(item);
            } catch (JSONException exception) {
                throw new IllegalArgumentException("模型配置序列化失败。", exception);
            }
        }
        return array.toString();
    }

    static List<ApiProfile> parseProfiles(String json) {
        List<ApiProfile> profiles = new ArrayList<>();
        java.util.Set<String> ids = new java.util.HashSet<>();
        try {
            JSONArray array = new JSONArray(json == null ? "[]" : json);
            for (int i = 0; i < array.length() && profiles.size() < MAX_PROFILES; i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null || item.optString("id", "").isEmpty()) continue;
                if (!ids.add(item.optString("id", ""))) continue;
                try {
                    profiles.add(new ApiProfile(
                        item.optString("id", ""), item.optString("name", ""),
                        item.optString("provider", ApiProfile.PROVIDER_CUSTOM),
                        item.optString("base_url", ""), item.optString("model", ""),
                        (float) item.optDouble("temperature", 0.7),
                        item.optInt("max_input_tokens", ApiProfile.DEFAULT_MAX_INPUT_TOKENS),
                        item.optInt("max_output_tokens", ApiProfile.DEFAULT_MAX_OUTPUT_TOKENS),
                        item.optString("thinking_strength", ApiProfile.THINKING_AUTO),
                        item.optString("protocol", ApiProfile.PROTOCOL_CHAT_COMPLETIONS)));
                } catch (RuntimeException ignoredInvalidEntry) {
                    // A corrupted item does not hide other readable saved configurations.
                }
            }
        } catch (JSONException ignoredCorruptedList) {
            // Recover as an empty list; the next explicit save replaces the malformed payload.
        }
        return profiles;
    }

    public static void validateKey(String key) {
        if (key.length() > 4096 || key.indexOf('\r') >= 0 || key.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("API 密钥格式不正确，请移除换行。");
        }
    }
}
