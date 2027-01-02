package com.jsquared.zaudio.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

import kotlinx.serialization.Serializable

@Serializable
data class AssistantConfig(
    val ai: Service? = null,
    val zmedia: Service? = null,
    val place: AiPlace = AiPlace.AUTO,
)

interface AssistantSettings {
    val state: StateFlow<AssistantConfig>
    suspend fun save(kind: ServiceKind, service: Service?)
    suspend fun setPlace(place: AiPlace)
}

interface AssistantCrypto {
    fun encrypt(plain: String): String
    fun decrypt(payload: String): String?
}

class DefaultAssistantCrypto(context: Context) : AssistantCrypto {
    private val appContext = context.applicationContext
    private val prefsName = "zaudio_assistant_settings_crypto"
    override fun encrypt(plain: String): String {
        // delegate to SecretStore-style keystore via a private impl
        return KeystoreCrypto.encrypt(appContext, plain)
    }
    override fun decrypt(payload: String): String? = KeystoreCrypto.decrypt(appContext, payload)
}

private object KeystoreCrypto {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "zaudio_assistant_settings"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    fun encrypt(context: android.content.Context, plainText: String): String {
        val cipher = javax.crypto.Cipher.getInstance(TRANSFORMATION)
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val packed = ByteArray(iv.size + cipherBytes.size)
        System.arraycopy(iv, 0, packed, 0, iv.size)
        System.arraycopy(cipherBytes, 0, packed, iv.size, cipherBytes.size)
        return android.util.Base64.encodeToString(packed, android.util.Base64.NO_WRAP)
    }

    fun decrypt(context: android.content.Context, payload: String): String? = try {
        val packed = android.util.Base64.decode(payload, android.util.Base64.NO_WRAP)
        if (packed.size <= GCM_IV_BYTES) null
        else {
            val iv = packed.copyOfRange(0, GCM_IV_BYTES)
            val cipherBytes = packed.copyOfRange(GCM_IV_BYTES, packed.size)
            val cipher = javax.crypto.Cipher.getInstance(TRANSFORMATION)
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, getOrCreateKey(), javax.crypto.spec.GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }
    } catch (_: Exception) {
        null
    }

    private fun getOrCreateKey(): javax.crypto.SecretKey {
        val keyStore = java.security.KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? java.security.KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey
        val generator = javax.crypto.KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = android.security.keystore.KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}

class EncryptedAssistantSettings(
    context: Context,
    internal val crypto: AssistantCrypto = DefaultAssistantCrypto(context),
) : AssistantSettings {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val _state = MutableStateFlow(load())
    override val state: StateFlow<AssistantConfig> = _state.asStateFlow()

    private fun load(): AssistantConfig {
        val payload = prefs.getString(KEY_CONFIG, null) ?: return AssistantConfig()
        val json = crypto.decrypt(payload) ?: return AssistantConfig()
        return runCatching { Json.decodeFromString<AssistantConfig>(json) }.getOrNull()
            ?: AssistantConfig()
    }

    override suspend fun save(kind: ServiceKind, service: Service?) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val current = _state.value
                val next = when (kind) {
                    ServiceKind.AI -> current.copy(ai = service)
                    ServiceKind.ZMEDIA -> current.copy(zmedia = service)
                }
                persist(next)
                _state.value = next
            }
        }
    }

    override suspend fun setPlace(place: AiPlace) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val next = _state.value.copy(place = place)
                persist(next)
                _state.value = next
            }
        }
    }

    private fun persist(config: AssistantConfig) {
        val payload = crypto.encrypt(Json.encodeToString(config))
        prefs.edit().putString(KEY_CONFIG, payload).apply()
    }



    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "zaudio_assistant_settings"
        private const val PREFS_NAME = "zaudio_assistant_settings"
        private const val KEY_CONFIG = "config"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
    }
}