package dev.agypocket.app.data.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dev.agypocket.app.data.model.ConnectionConfig
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore (AES-256-GCM) credential storage for the bridge Bearer token
 * plus local connection and replay state.
 */
class SecureStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveConfig(config: ConnectionConfig) {
        val encryptedToken = if (config.token.isNotEmpty()) encrypt(config.token) else ""
        prefs.edit()
            .putString(KEY_HOST, config.host)
            .putInt(KEY_PORT, config.port)
            .putString(KEY_TOKEN_ENC, encryptedToken)
            .putString(KEY_DEVICE_NAME, config.deviceName)
            .apply()
    }

    fun loadConfig(): ConnectionConfig {
        val host = prefs.getString(KEY_HOST, "127.0.0.1") ?: "127.0.0.1"
        val port = prefs.getInt(KEY_PORT, 18420)
        val deviceName = prefs.getString(KEY_DEVICE_NAME, "Android-AVF") ?: "Android-AVF"
        val encrypted = prefs.getString(KEY_TOKEN_ENC, "").orEmpty()
        val token = if (encrypted.isNotEmpty()) decrypt(encrypted).orEmpty() else ""
        return ConnectionConfig(
            host = host,
            port = port,
            token = token,
            deviceName = deviceName
        )
    }

    fun saveLastSeq(seq: Long) {
        prefs.edit().putLong(KEY_LAST_SEQ, seq).apply()
    }

    fun loadLastSeq(): Long = prefs.getLong(KEY_LAST_SEQ, 0L)

    fun saveSelectedWorkspace(path: String) {
        prefs.edit().putString(KEY_WORKSPACE, path).apply()
    }

    fun loadSelectedWorkspace(): String? = prefs.getString(KEY_WORKSPACE, null)

    fun savePreferredModel(model: String) {
        prefs.edit().putString(KEY_MODEL, model).apply()
    }

    fun loadPreferredModel(): String? = prefs.getString(KEY_MODEL, null)

    fun savePreferredThinking(effort: String) {
        prefs.edit().putString(KEY_THINKING, effort).apply()
    }

    fun loadPreferredThinking(): String? = prefs.getString(KEY_THINKING, null)

    fun savePermissionPreset(presetId: String) {
        prefs.edit().putString(KEY_PERMISSION_PRESET, presetId).apply()
    }

    fun loadPermissionPreset(): String? = prefs.getString(KEY_PERMISSION_PRESET, null)

    fun saveAllowNonWorkspaceAccess(allow: Boolean) {
        prefs.edit().putBoolean(KEY_ALLOW_NON_WORKSPACE, allow).apply()
    }

    fun loadAllowNonWorkspaceAccess(): Boolean? =
        if (prefs.contains(KEY_ALLOW_NON_WORKSPACE)) prefs.getBoolean(KEY_ALLOW_NON_WORKSPACE, false) else null

    fun saveRuntimeMode(mode: String) {
        prefs.edit().putString(KEY_RUNTIME_MODE, mode).apply()
    }

    fun loadRuntimeMode(): String? = prefs.getString(KEY_RUNTIME_MODE, null)

    fun saveGeminiApiKey(apiKey: String) {
        val enc = if (apiKey.isNotBlank()) encrypt(apiKey.trim()) else ""
        prefs.edit().putString(KEY_GEMINI_API_KEY_ENC, enc).apply()
    }

    fun loadGeminiApiKey(): String {
        val enc = prefs.getString(KEY_GEMINI_API_KEY_ENC, "").orEmpty()
        return if (enc.isNotEmpty()) decrypt(enc).orEmpty() else ""
    }

    fun saveEmbeddedOnboarded(done: Boolean) {
        prefs.edit().putBoolean(KEY_EMBEDDED_ONBOARDED, done).apply()
    }

    fun isEmbeddedOnboarded(): Boolean = prefs.getBoolean(KEY_EMBEDDED_ONBOARDED, false)

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String? {
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 14) return null
            val ivLen = combined[0].toInt() and 0xFF
            if (combined.size <= 1 + ivLen) return null
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "agypocket_bridge_token_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "agypocket_secure_prefs"
        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
        private const val KEY_TOKEN_ENC = "token_enc"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_LAST_SEQ = "last_seq"
        private const val KEY_WORKSPACE = "selected_workspace"
        private const val KEY_MODEL = "preferred_model"
        private const val KEY_THINKING = "preferred_thinking"
        private const val KEY_PERMISSION_PRESET = "local_permission_preset"
        private const val KEY_ALLOW_NON_WORKSPACE = "allow_non_workspace_access"
        private const val KEY_RUNTIME_MODE = "runtime_mode"
        private const val KEY_GEMINI_API_KEY_ENC = "gemini_api_key_enc"
        private const val KEY_EMBEDDED_ONBOARDED = "embedded_onboarded"
    }
}
