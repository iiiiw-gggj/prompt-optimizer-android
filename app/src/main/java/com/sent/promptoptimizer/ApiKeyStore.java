package com.sent.promptoptimizer;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Stores each saved model's API key encrypted with a non-exportable Android Keystore AES key. */
public final class ApiKeyStore {
    private static final String PREFS = "encrypted_model_credentials";
    private static final String KEY_ALIAS = "prompt_optimizer_api_token_v1";
    private static final String LEGACY_VALUE = "encrypted_token_v1";
    private static final String LEGACY_ENDPOINT = "bound_endpoint";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private final SharedPreferences encryptedValues;

    public ApiKeyStore(Context context) {
        encryptedValues = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Backwards-compatible methods for the original single-profile settings. */
    public synchronized void save(String rawToken, String endpoint) { save("legacy-default", rawToken, endpoint); }
    public synchronized String read(String endpoint) { return read("legacy-default", endpoint); }
    public synchronized boolean hasToken(String endpoint) { return hasToken("legacy-default", endpoint); }

    public synchronized void save(String profileId, String rawToken, String endpoint) {
        String id = validateProfileId(profileId);
        String token = rawToken == null ? "" : rawToken.trim();
        if (token.isEmpty()) {
            clear(id);
            return;
        }
        try {
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] ciphertext = cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
            byte[] combined = Arrays.copyOf(iv, iv.length + ciphertext.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
            boolean saved = encryptedValues.edit()
                .putString(valueKey(id), Base64.encodeToString(combined, Base64.NO_WRAP))
                .putString(endpointKey(id), endpoint)
                .commit();
            if (!saved) throw new IllegalStateException("storage unavailable");
        } catch (Exception exception) {
            throw new IllegalStateException("API 密钥加密失败，请稍后重试。");
        }
    }

    public synchronized String read(String profileId, String endpoint) {
        String id = validateProfileId(profileId);
        if (!endpoint.equals(encryptedValues.getString(endpointKey(id), ""))) return "";
        String encoded = encryptedValues.getString(valueKey(id), "");
        if (encoded.isEmpty()) return "";
        try {
            byte[] combined = Base64.decode(encoded, Base64.NO_WRAP);
            if (combined.length < 12 + 16) throw new IllegalArgumentException("short ciphertext");
            byte[] iv = Arrays.copyOfRange(combined, 0, 12);
            byte[] ciphertext = Arrays.copyOfRange(combined, 12, combined.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new IllegalStateException("本机加密密钥已失效，请在模型设置中重新填写密钥。");
        }
    }

    public synchronized boolean hasToken(String profileId, String endpoint) {
        String id = validateProfileId(profileId);
        return endpoint.equals(encryptedValues.getString(endpointKey(id), ""))
            && !encryptedValues.getString(valueKey(id), "").isEmpty();
    }

    public synchronized void clear() { clear("legacy-default"); }

    public synchronized void clear(String profileId) {
        String id = validateProfileId(profileId);
        if (!encryptedValues.edit().remove(valueKey(id)).remove(endpointKey(id)).commit()) {
            throw new IllegalStateException("本机密钥移除失败，请重试。");
        }
    }

    public synchronized void migrateLegacyToken(String profileId, String endpoint) {
        String id = validateProfileId(profileId);
        String encoded = "";
        if (endpoint.equals(encryptedValues.getString(LEGACY_ENDPOINT, ""))) {
            encoded = encryptedValues.getString(LEGACY_VALUE, "");
        }
        if (encoded.isEmpty() && endpoint.equals(encryptedValues.getString(endpointKey("legacy-default"), ""))) {
            encoded = encryptedValues.getString(valueKey("legacy-default"), "");
        }
        if (encoded.isEmpty()) return;
        // The same Keystore AES key decrypts this existing ciphertext; no plaintext migration is needed.
        SharedPreferences.Editor editor = encryptedValues.edit()
            .putString(valueKey(id), encoded).putString(endpointKey(id), endpoint)
            .remove(LEGACY_VALUE).remove(LEGACY_ENDPOINT);
        if (!"legacy-default".equals(id)) {
            editor.remove(valueKey("legacy-default")).remove(endpointKey("legacy-default"));
        }
        if (!editor.commit()) throw new IllegalStateException("旧 API 密钥迁移失败，请重启应用重试。");
    }

    private static String validateProfileId(String profileId) {
        if (profileId == null || !profileId.matches("[A-Za-z0-9_-]{1,80}")) {
            throw new IllegalArgumentException("模型配置 ID 无效。");
        }
        return profileId;
    }

    private static String valueKey(String id) { return "encrypted_token_v1_" + id; }
    private static String endpointKey(String id) { return "bound_endpoint_" + id; }

    private SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(ANDROID_KEYSTORE);
        keyStore.load(null);
        java.security.Key existing = keyStore.getKey(KEY_ALIAS, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;
        KeyGenerator generator = KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
        generator.init(new android.security.keystore.KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT
                | android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build());
        return generator.generateKey();
    }
}
