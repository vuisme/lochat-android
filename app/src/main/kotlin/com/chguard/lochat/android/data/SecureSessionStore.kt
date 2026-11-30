package com.chguard.lochat.android.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.chguard.lochat.android.data.model.AppSettings
import com.chguard.lochat.android.data.model.PlatformProfile
import com.chguard.lochat.android.data.model.ScheduledMessageItem
import com.chguard.lochat.android.data.model.UserSession
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.loChatDataStore by preferencesDataStore(name = "lochat_secure_prefs")

class SecureSessionStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "lochat_master_aes_key_v1"
        private const val GCM_TAG_BITS = 128

        private val PREF_SESSION = stringPreferencesKey("encrypted_user_session")
        private val PREF_RECOVERY_KEY = stringPreferencesKey("encrypted_recovery_key")
        private val PREF_MEGOLM_CACHE = stringPreferencesKey("encrypted_megolm_sessions")
        private val PREF_OLM_ACCOUNT = stringPreferencesKey("encrypted_olm_account_state")
        private val PREF_PLATFORM_MODE = stringPreferencesKey("platform_mode")
        private val PREF_EFFECTIVE_PLATFORM = stringPreferencesKey("effective_platform_profile")
        private val PREF_APP_SETTINGS = stringPreferencesKey("app_ui_settings_v1")
        private val PREF_MUTED_ROOMS = stringPreferencesKey("muted_room_ids_v1")
        private val PREF_TELEGRAM_BOT_TOKEN = stringPreferencesKey("encrypted_tg_bot_token_v1")
        private val PREF_LAST_SYNC_BATCH = stringPreferencesKey("last_sync_next_batch_v1")
        private val PREF_SCHEDULED_MESSAGES = stringPreferencesKey("encrypted_scheduled_messages_v1")
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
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

    private fun encryptString(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptString(encoded: String): String? {
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            val ivLen = combined[0].toInt() and 0xFF
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    suspend fun saveSession(session: UserSession) {
        val raw = json.encodeToString(session)
        val encrypted = encryptString(raw)
        context.loChatDataStore.edit { prefs ->
            prefs[PREF_SESSION] = encrypted
        }
    }

    suspend fun loadSession(): UserSession? {
        val prefs = context.loChatDataStore.data.first()
        val encrypted = prefs[PREF_SESSION] ?: return null
        val raw = decryptString(encrypted) ?: return null
        return runCatching { json.decodeFromString<UserSession>(raw) }.getOrNull()
    }

    suspend fun saveRecoveryKey(recoveryKey: String) {
        val encrypted = encryptString(recoveryKey)
        context.loChatDataStore.edit { prefs ->
            prefs[PREF_RECOVERY_KEY] = encrypted
        }
    }

    suspend fun loadRecoveryKey(): String? {
        val prefs = context.loChatDataStore.data.first()
        val encrypted = prefs[PREF_RECOVERY_KEY] ?: return null
        return decryptString(encrypted)
    }

    suspend fun saveMegolmCache(sessionsMap: Map<String, String>) {
        val raw = json.encodeToString(sessionsMap)
        val encrypted = encryptString(raw)
        context.loChatDataStore.edit { prefs ->
            prefs[PREF_MEGOLM_CACHE] = encrypted
        }
    }

    suspend fun loadMegolmCache(): Map<String, String> {
        val prefs = context.loChatDataStore.data.first()
        val encrypted = prefs[PREF_MEGOLM_CACHE] ?: return emptyMap()
        val raw = decryptString(encrypted) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    suspend fun saveOlmAccountState(rawStateJson: String) {
        val encrypted = encryptString(rawStateJson)
        context.loChatDataStore.edit { prefs ->
            prefs[PREF_OLM_ACCOUNT] = encrypted
        }
    }

    suspend fun loadOlmAccountState(): String? {
        val prefs = context.loChatDataStore.data.first()
        val encrypted = prefs[PREF_OLM_ACCOUNT] ?: return null
        return decryptString(encrypted)
    }

    suspend fun savePlatformPrefs(mode: PlatformProfile, effective: PlatformProfile) {
        context.loChatDataStore.edit { prefs ->
            prefs[PREF_PLATFORM_MODE] = mode.wireId
            if (effective != PlatformProfile.AUTO) {
                prefs[PREF_EFFECTIVE_PLATFORM] = effective.wireId
            }
        }
    }

    suspend fun loadPlatformPrefs(): Pair<PlatformProfile, PlatformProfile> {
        val prefs = context.loChatDataStore.data.first()
        val mode = PlatformProfile.fromModeWire(prefs[PREF_PLATFORM_MODE])
        val effective = PlatformProfile.fromConcreteWire(prefs[PREF_EFFECTIVE_PLATFORM])
        return mode to effective
    }

    suspend fun saveAppSettings(settings: AppSettings) {
        val raw = json.encodeToString(settings)
        context.loChatDataStore.edit { prefs ->
            prefs[PREF_APP_SETTINGS] = raw
        }
    }

    suspend fun loadAppSettings(): AppSettings {
        val prefs = context.loChatDataStore.data.first()
        val raw = prefs[PREF_APP_SETTINGS] ?: return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
    }

    suspend fun saveMutedRooms(roomIds: Set<String>) {
        val raw = json.encodeToString(roomIds.toList())
        context.loChatDataStore.edit { prefs ->
            prefs[PREF_MUTED_ROOMS] = raw
        }
    }

    suspend fun loadMutedRooms(): Set<String> {
        val prefs = context.loChatDataStore.data.first()
        val raw = prefs[PREF_MUTED_ROOMS] ?: return emptySet()
        return runCatching { json.decodeFromString<List<String>>(raw).toSet() }.getOrDefault(emptySet())
    }

    suspend fun saveTelegramBotToken(token: String) {
        val clean = token.trim()
        context.loChatDataStore.edit { prefs ->
            if (clean.isEmpty()) {
                prefs.remove(PREF_TELEGRAM_BOT_TOKEN)
            } else {
                prefs[PREF_TELEGRAM_BOT_TOKEN] = encryptString(clean)
            }
        }
    }

    suspend fun loadTelegramBotToken(): String {
        val prefs = context.loChatDataStore.data.first()
        val enc = prefs[PREF_TELEGRAM_BOT_TOKEN] ?: return ""
        return decryptString(enc).orEmpty()
    }

    suspend fun saveLastSyncBatch(token: String?) {
        context.loChatDataStore.edit { prefs ->
            if (token.isNullOrBlank()) {
                prefs.remove(PREF_LAST_SYNC_BATCH)
            } else {
                prefs[PREF_LAST_SYNC_BATCH] = token
            }
        }
    }

    suspend fun loadLastSyncBatch(): String? {
        val prefs = context.loChatDataStore.data.first()
        return prefs[PREF_LAST_SYNC_BATCH]?.takeIf { it.isNotBlank() }
    }

    suspend fun saveScheduledMessages(items: List<ScheduledMessageItem>) {
        val raw = json.encodeToString(items)
        val encrypted = encryptString(raw)
        context.loChatDataStore.edit { prefs ->
            prefs[PREF_SCHEDULED_MESSAGES] = encrypted
        }
    }

    suspend fun loadScheduledMessages(): List<ScheduledMessageItem> {
        val prefs = context.loChatDataStore.data.first()
        val encrypted = prefs[PREF_SCHEDULED_MESSAGES] ?: return emptyList()
        val raw = decryptString(encrypted) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ScheduledMessageItem>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun clearAll() {
        val prefs = context.loChatDataStore.data.first()
        val savedMode = prefs[PREF_PLATFORM_MODE]
        val savedEffective = prefs[PREF_EFFECTIVE_PLATFORM]
        val savedSettings = prefs[PREF_APP_SETTINGS]
        context.loChatDataStore.edit {
            it.clear()
            if (savedMode != null) it[PREF_PLATFORM_MODE] = savedMode
            if (savedEffective != null) it[PREF_EFFECTIVE_PLATFORM] = savedEffective
            if (savedSettings != null) it[PREF_APP_SETTINGS] = savedSettings
        }
    }
}
