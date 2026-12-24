package com.example.ngaprofileanalyzer;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class SecureStore {
    private static final String PREFS = "nga_analyzer_secure";
    private static final String KEY_ALIAS = "nga_analyzer_local_key";
    private static final String LLM_KEY = "llm_api_key";
    private static final String NGA_SESSION = "nga_session_snapshot";
    private static final String NGA_UID = "nga_uid";
    private static final String NGA_CID = "nga_cid";
    private static final String NGA_UNAME = "nga_uname";

    private final SharedPreferences preferences;

    SecureStore(Context context) {
        preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    String getEndpoint() {
        return preferences.getString("llm_endpoint", "");
    }

    String getModel() {
        return preferences.getString("llm_model", "");
    }

    String getApiKey() {
        try {
            return getSecret(LLM_KEY);
        } catch (GeneralSecurityException error) {
            preferences.edit().remove(LLM_KEY).putBoolean("llm_verified", false).apply();
            return "";
        }
    }

    boolean hasValidLlmConfig() {
        return preferences.getBoolean("llm_verified", false)
                && !getEndpoint().isEmpty() && !getModel().isEmpty() && !getApiKey().isEmpty();
    }

    void saveLlmConfig(String endpoint, String apiKey, String model) throws GeneralSecurityException {
        if (endpoint.isEmpty() || apiKey.isEmpty() || model.isEmpty()) {
            throw new GeneralSecurityException("LLM 配置不完整");
        }
        putSecret(LLM_KEY, apiKey);
        preferences.edit()
                .putString("llm_endpoint", endpoint)
                .putString("llm_model", model)
                .putBoolean("llm_verified", true)
                .apply();
    }

    void saveNgaSession(String uid, String cid, String userName) throws GeneralSecurityException {
        try {
            NgaSession session = new NgaSession(uid, cid, userName);
            putSecret(NGA_SESSION, session.toJson());
            preferences.edit().remove(NGA_UID).remove(NGA_CID).remove(NGA_UNAME).apply();
        } catch (IllegalArgumentException | org.json.JSONException error) {
            throw new GeneralSecurityException("NGA 登录信息格式无效", error);
        }
    }

    boolean hasNgaSession() {
        return getNgaSession() != null;
    }

    NgaSession getNgaSession() {
        try {
            String snapshot = getSecret(NGA_SESSION);
            if (!snapshot.isEmpty()) {
                NgaSession session = NgaSession.fromJson(snapshot);
                preferences.edit().remove(NGA_UID).remove(NGA_CID).remove(NGA_UNAME).apply();
                return session;
            }
        } catch (GeneralSecurityException | org.json.JSONException | IllegalArgumentException error) {
            preferences.edit().remove(NGA_SESSION).apply();
        }
        try {
            String uid = getSecret(NGA_UID);
            String cid = getSecret(NGA_CID);
            String userName = getSecret(NGA_UNAME);
            if (uid.isEmpty() || cid.isEmpty()) {
                return null;
            }
            NgaSession legacy = new NgaSession(uid, cid, userName);
            putSecret(NGA_SESSION, legacy.toJson());
            preferences.edit().remove(NGA_UID).remove(NGA_CID).remove(NGA_UNAME).apply();
            return legacy;
        } catch (GeneralSecurityException | org.json.JSONException | IllegalArgumentException error) {
            return null;
        }
    }

    String getNgaCookie() {
        NgaSession session = getNgaSession();
        return session == null ? "" : session.toCookie();
    }

    String getNgaUserName() {
        NgaSession session = getNgaSession();
        return session == null ? "" : session.userName;
    }

    void clearNgaSession() {
        preferences.edit().remove(NGA_SESSION).remove(NGA_UID).remove(NGA_CID).remove(NGA_UNAME).apply();
    }

    private void putSecret(String name, String value) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, secretKey());
        byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        String encoded = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":"
                + Base64.encodeToString(encrypted, Base64.NO_WRAP);
        if (!preferences.edit().putString(name, encoded).commit()) {
            throw new GeneralSecurityException("无法保存本地配置");
        }
    }

    private String getSecret(String name) throws GeneralSecurityException {
        String encoded = preferences.getString(name, "");
        if (encoded == null || encoded.isEmpty()) {
            return "";
        }
        String[] parts = encoded.split(":", 2);
        if (parts.length != 2) {
            throw new GeneralSecurityException("本地配置已损坏");
        }
        try {
            byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
            byte[] encrypted = Base64.decode(parts[1], Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException error) {
            throw new GeneralSecurityException("本地配置已损坏", error);
        }
    }

    private SecretKey secretKey() throws GeneralSecurityException {
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (keyStore.containsAlias(KEY_ALIAS)) {
                return (SecretKey) keyStore.getKey(KEY_ALIAS, null);
            }
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            return generator.generateKey();
        } catch (IOException error) {
            throw new GeneralSecurityException("无法访问 Android Keystore", error);
        }
    }
}
