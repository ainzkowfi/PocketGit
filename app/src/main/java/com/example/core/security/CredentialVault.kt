package com.example.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.common.SecurityUtils
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.pocketGitDataStore: DataStore<Preferences> by preferencesDataStore(name = "pocketgit_secure_prefs")

enum class RemoteProviderType(val displayName: String, val defaultHost: String) {
    GITHUB("GitHub", "github.com"),
    GITLAB("GitLab", "gitlab.com"),
    GENERIC("Generic HTTPS", ""),
}

data class SavedCredential(
    val id: String,
    val label: String,
    val host: String,
    val providerType: RemoteProviderType,
    val maskedSuffix: String,
    val usernameHint: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

data class AppPreferences(
    val authorName: String = "",
    val authorEmail: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val autoFetchEnabled: Boolean = false,
    val autoFetchWifiOnly: Boolean = true,
    val autoFetchIntervalHours: Int = 6,
    val autoCheckUpdates: Boolean = true,
    val updateCheckIntervalMinutes: Int = 5,
    val updateRepoOverride: String = "",
    val updateCredId: String? = null,
    val dismissedUpdateTag: String = "",
    val onboardingCompleted: Boolean = false,
)

class KeystoreCipher {
    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "pocketgit_pat_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val IV_SIZE = 12
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decrypt(payloadBase64: String): String? {
        return try {
            val combined = Base64.decode(payloadBase64, Base64.NO_WRAP)
            if (combined.size <= IV_SIZE) return null
            val iv = combined.copyOfRange(0, IV_SIZE)
            val cipherText = combined.copyOfRange(IV_SIZE, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }
}

class CredentialVault(
    private val context: Context,
    private val cipher: KeystoreCipher = KeystoreCipher(),
) {
    private object Keys {
        val CREDENTIALS_META = stringPreferencesKey("credentials_meta_json")
        val AUTHOR_NAME = stringPreferencesKey("author_name")
        val AUTHOR_EMAIL = stringPreferencesKey("author_email")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val AUTO_FETCH_ENABLED = booleanPreferencesKey("auto_fetch_enabled")
        val AUTO_FETCH_WIFI_ONLY = booleanPreferencesKey("auto_fetch_wifi_only")
        val AUTO_FETCH_INTERVAL_HOURS = intPreferencesKey("auto_fetch_interval_hours")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val UPDATE_CHECK_INTERVAL_MIN = intPreferencesKey("update_check_interval_min")
        val UPDATE_REPO_OVERRIDE = stringPreferencesKey("update_repo_override")
        val UPDATE_CRED_ID = stringPreferencesKey("update_cred_id")
        val DISMISSED_UPDATE_TAG = stringPreferencesKey("dismissed_update_tag")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        fun tokenKey(id: String) = stringPreferencesKey("pat_blob_$id")
    }

    val credentialsFlow: Flow<List<SavedCredential>> = context.pocketGitDataStore.data.map { prefs ->
        parseMetadata(prefs[Keys.CREDENTIALS_META])
    }

    val preferencesFlow: Flow<AppPreferences> = context.pocketGitDataStore.data.map { prefs ->
        val mode = prefs[Keys.THEME_MODE]?.let { name ->
            ThemeMode.entries.firstOrNull { it.name == name }
        } ?: ThemeMode.SYSTEM
        AppPreferences(
            authorName = prefs[Keys.AUTHOR_NAME].orEmpty(),
            authorEmail = prefs[Keys.AUTHOR_EMAIL].orEmpty(),
            themeMode = mode,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            autoFetchEnabled = prefs[Keys.AUTO_FETCH_ENABLED] ?: false,
            autoFetchWifiOnly = prefs[Keys.AUTO_FETCH_WIFI_ONLY] ?: true,
            autoFetchIntervalHours = prefs[Keys.AUTO_FETCH_INTERVAL_HOURS] ?: 6,
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            updateCheckIntervalMinutes = prefs[Keys.UPDATE_CHECK_INTERVAL_MIN] ?: 5,
            updateRepoOverride = prefs[Keys.UPDATE_REPO_OVERRIDE].orEmpty(),
            updateCredId = prefs[Keys.UPDATE_CRED_ID]?.takeIf { it.isNotBlank() },
            dismissedUpdateTag = prefs[Keys.DISMISSED_UPDATE_TAG].orEmpty(),
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
        )
    }

    suspend fun saveCredential(
        label: String,
        host: String,
        providerType: RemoteProviderType,
        rawToken: String,
        existingId: String? = null,
        usernameHint: String = "",
    ): SavedCredential {
        val trimmedToken = rawToken.trim()
        val id = existingId ?: UUID.randomUUID().toString()
        val cleanHost = host.trim().lowercase().ifEmpty { providerType.defaultHost.ifEmpty { "custom" } }
        val entry = SavedCredential(
            id = id,
            label = label.trim().ifEmpty { "${providerType.displayName} ($cleanHost)" },
            host = cleanHost,
            providerType = providerType,
            maskedSuffix = SecurityUtils.maskToken(trimmedToken),
            usernameHint = usernameHint.trim(),
        )
        val encryptedBlob = withContext(Dispatchers.IO) { cipher.encrypt(trimmedToken) }
        context.pocketGitDataStore.edit { prefs ->
            prefs[Keys.tokenKey(id)] = encryptedBlob
            val list = parseMetadata(prefs[Keys.CREDENTIALS_META]).toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx >= 0) list[idx] = entry else list.add(0, entry)
            prefs[Keys.CREDENTIALS_META] = encodeMetadata(list)
        }
        return entry
    }

    suspend fun getToken(id: String): String? = withContext(Dispatchers.IO) {
        val prefs = context.pocketGitDataStore.data.first()
        val blob = prefs[Keys.tokenKey(id)] ?: return@withContext null
        cipher.decrypt(blob)
    }

    suspend fun getCredentialById(id: String): SavedCredential? {
        return credentialsFlow.first().firstOrNull { it.id == id }
    }

    suspend fun deleteCredential(id: String) {
        context.pocketGitDataStore.edit { prefs ->
            prefs.remove(Keys.tokenKey(id))
            val list = parseMetadata(prefs[Keys.CREDENTIALS_META]).filterNot { it.id == id }
            prefs[Keys.CREDENTIALS_META] = encodeMetadata(list)
        }
    }

    suspend fun updateAuthor(name: String, email: String) {
        context.pocketGitDataStore.edit { prefs ->
            prefs[Keys.AUTHOR_NAME] = name.trim()
            prefs[Keys.AUTHOR_EMAIL] = email.trim()
        }
    }

    suspend fun updateTheme(mode: ThemeMode, dynamicColor: Boolean) {
        context.pocketGitDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
            prefs[Keys.DYNAMIC_COLOR] = dynamicColor
        }
    }

    suspend fun updateAutoFetch(enabled: Boolean, wifiOnly: Boolean, intervalHours: Int) {
        context.pocketGitDataStore.edit { prefs ->
            prefs[Keys.AUTO_FETCH_ENABLED] = enabled
            prefs[Keys.AUTO_FETCH_WIFI_ONLY] = wifiOnly
            prefs[Keys.AUTO_FETCH_INTERVAL_HOURS] = intervalHours.coerceIn(1, 24)
        }
    }

    suspend fun updateAppUpdateSettings(
        autoCheck: Boolean,
        intervalMinutes: Int,
        repoOverride: String,
        credId: String?,
    ) {
        context.pocketGitDataStore.edit { prefs ->
            prefs[Keys.AUTO_CHECK_UPDATES] = autoCheck
            prefs[Keys.UPDATE_CHECK_INTERVAL_MIN] = intervalMinutes.coerceIn(2, 60)
            prefs[Keys.UPDATE_REPO_OVERRIDE] = repoOverride.trim()
            if (credId.isNullOrBlank()) prefs.remove(Keys.UPDATE_CRED_ID) else prefs[Keys.UPDATE_CRED_ID] = credId
        }
    }

    suspend fun dismissUpdateTag(tag: String) {
        context.pocketGitDataStore.edit { prefs ->
            prefs[Keys.DISMISSED_UPDATE_TAG] = tag
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.pocketGitDataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETED] = completed
        }
    }

    private fun parseMetadata(json: String?): List<SavedCredential> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val provider = RemoteProviderType.entries.firstOrNull {
                        it.name == obj.optString("providerType")
                    } ?: RemoteProviderType.GENERIC
                    add(
                        SavedCredential(
                            id = obj.getString("id"),
                            label = obj.optString("label"),
                            host = obj.optString("host"),
                            providerType = provider,
                            maskedSuffix = obj.optString("maskedSuffix"),
                            usernameHint = obj.optString("usernameHint"),
                            createdAtEpochMs = obj.optLong("createdAtEpochMs", 0L),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeMetadata(items: List<SavedCredential>): String {
        val arr = JSONArray()
        for (item in items) {
            val obj = JSONObject()
                .put("id", item.id)
                .put("label", item.label)
                .put("host", item.host)
                .put("providerType", item.providerType.name)
                .put("maskedSuffix", item.maskedSuffix)
                .put("usernameHint", item.usernameHint)
                .put("createdAtEpochMs", item.createdAtEpochMs)
            arr.put(obj)
        }
        return arr.toString()
    }
}
