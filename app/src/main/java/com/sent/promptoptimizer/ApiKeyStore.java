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

/** Stores the API token encrypted with a non-exportable Android Keystore AES key. */
public final class ApiKeyStore {
    private static final String PREFS = "encrypted_model_credentials";
    private static final String KEY_ALIAS = "prompt_optimizer_api_token_v1";
    private static final String VALUE = "encrypted_token_v1";
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private final SharedPreferences encryptedValues;

    public ApiKeyStore(Context context) {
        encryptedValues = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized void save(String rawToken, String endpoint) {
        String token = rawToken == null ? "" : rawToken.trim();
        if (token.isEmpty()) {
            clear();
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
                .putString(VALUE, Base64.encodeToString(combined, Base64.NO_WRAP))
                .putString("bound_endpoint", endpoint)
                .commit();
            if (!saved) throw new IllegalStateException("storage unavailable");
        } catch (Exception exception) {
            throw new IllegalStateException("API 密钥加密失败，请稍后重试。" );
        }
    }

    public synchronized String read(String endpoint) {
        if (!endpoint.equals(encryptedValues.getString("bound_endpoint", ""))) return "";
        String encoded = encryptedValues.getString(VALUE, "");
        if (encoded.isEmpty()) return "";
        byte[] combined;
        try {
            combined = Base64.decode(encoded, Base64.NO_WRAP);
            if (combined.length < 12 + 16) throw new IllegalArgumentException("short ciphertext");
            byte[] iv = Arrays.copyOfRange(combined, 0, 12);
            byte[] ciphertext = Arrays.copyOfRange(combined, 12, combined.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new IllegalStateException("本机加密密钥已失效，请在 API 设置中重新填写密钥。" );
        }
    }

    public synchronized boolean hasToken(String endpoint) {
        return endpoint.equals(encryptedValues.getString("bound_endpoint", ""))
            && !encryptedValues.getString(VALUE, "").isEmpty();
    }

    public synchronized void clear() {
        if (!encryptedValues.edit().remove(VALUE).remove("bound_endpoint").commit()) {
            throw new IllegalStateException("本机密钥移除失败，请重试。" );
        }
    }

    private SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(ANDROID_KEYSTORE);
        keyStore.load(null);
        java.security.Key existing = keyStore.getKey(KEY_ALIAS, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;

        KeyGenerator generator = KeyGenerator.getInstance(KeyPropertiesAlias.AES, ANDROID_KEYSTORE);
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

    private static final class KeyPropertiesAlias {
        static final String AES = android.security.keystore.KeyProperties.KEY_ALGORITHM_AES;
        private KeyPropertiesAlias() {}
    }
}
