package dev.screenask;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** API key is stored AES-GCM encrypted with a key that never leaves the Android Keystore. */
final class Settings {
    static final String DEFAULT_MODEL = "claude-sonnet-5-5";
    static final String DEFAULT_PROMPT =
            "This is a screenshot of my phone. If it shows one or more questions, answer each one: "
            + "give the answer first, then a short reason. Otherwise, explain what is on the screen "
            + "and anything useful about it. Be concise. Use plain text without Markdown. "
            + "If some text is unreadable or cut off, say so instead of guessing.";

    private static final String KEY_ALIAS = "screenask_api_key";
    private static final int IV_BYTES = 12;

    private final SharedPreferences prefs;

    Settings(Context context) {
        prefs = context.getSharedPreferences("screenask", Context.MODE_PRIVATE);
    }

    String model() {
        return prefs.getString("model", DEFAULT_MODEL);
    }

    String prompt() {
        return prefs.getString("prompt", DEFAULT_PROMPT);
    }

    void save(String model, String prompt) {
        prefs.edit()
                .putString("model", model.isEmpty() ? DEFAULT_MODEL : model)
                .putString("prompt", prompt.isEmpty() ? DEFAULT_PROMPT : prompt)
                .apply();
    }

    boolean hasApiKey() {
        return prefs.contains("key");
    }

    void saveApiKey(String apiKey) throws GeneralSecurityException, java.io.IOException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, secretKey());
        byte[] iv = cipher.getIV();
        byte[] data = cipher.doFinal(apiKey.getBytes(StandardCharsets.UTF_8));
        byte[] blob = Arrays.copyOf(iv, iv.length + data.length);
        System.arraycopy(data, 0, blob, iv.length, data.length);
        prefs.edit().putString("key", Base64.encodeToString(blob, Base64.NO_WRAP)).apply();
    }

    String apiKey() throws GeneralSecurityException, java.io.IOException {
        String stored = prefs.getString("key", null);
        if (stored == null) throw new GeneralSecurityException("No API key saved");
        byte[] blob = Base64.decode(stored, Base64.NO_WRAP);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, blob, 0, IV_BYTES));
        byte[] data = cipher.doFinal(blob, IV_BYTES, blob.length - IV_BYTES);
        return new String(data, StandardCharsets.UTF_8);
    }

    private static SecretKey secretKey() throws GeneralSecurityException, java.io.IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey existing = (SecretKey) store.getKey(KEY_ALIAS, null);
        if (existing != null) return existing;

        KeyGenerator generator =
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }
}
