package com.hardik.shieldlock.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.hardik.shieldlock.security.CredentialRecord
import com.hardik.shieldlock.security.CredentialVault
import com.hardik.shieldlock.security.RetryPolicy
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.shieldLockDataStore by preferencesDataStore(name = "shieldlock_local")

data class AppSettings(
    val configured: Boolean = false,
    val credentialType: String = "pin",
    val salt: String = "",
    val verifier: String = "",
    val protectedPackages: Set<String> = emptySet(),
    val theme: String = "System",
    val lockStyle: String = "Classic PIN",
    val monitoring: Boolean = false,
    val biometricEnabled: Boolean = false,
    val gracePeriodSeconds: Int = 0,
    val hapticEnabled: Boolean = true,
    val soundEffectsEnabled: Boolean = false,
    val reduceMotion: Boolean = false,
    val systemSidebarEnabled: Boolean = false,
    val failures: Int = 0,
    val lockUntilMillis: Long = 0L,
    val recoverySalt: String = "",
    val recoveryVerifier: String = ""
) {
    val recoveryConfigured: Boolean get() = recoverySalt.isNotBlank() && recoveryVerifier.isNotBlank()
}

class AppPreferences(context: Context) {
    private val store = context.applicationContext.shieldLockDataStore
    val settings: Flow<AppSettings> = store.data
        .catch { error ->
            if (error is IOException) emit(androidx.datastore.preferences.core.emptyPreferences())
            else throw error
        }
        .map { prefs ->
            AppSettings(
                configured = prefs[Keys.CONFIGURED] ?: false,
                credentialType = prefs[Keys.CREDENTIAL_TYPE] ?: "pin",
                salt = CredentialVault.decrypt(prefs[Keys.SALT] ?: ""),
                verifier = CredentialVault.decrypt(prefs[Keys.VERIFIER] ?: ""),
                protectedPackages = prefs[Keys.PROTECTED] ?: emptySet(),
                theme = prefs[Keys.THEME] ?: "System",
                lockStyle = prefs[Keys.STYLE] ?: "Classic PIN",
                monitoring = prefs[Keys.MONITORING] ?: false,
                biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
                gracePeriodSeconds = (prefs[Keys.GRACE_PERIOD_SECONDS] ?: 0).coerceIn(0, 30),
                hapticEnabled = prefs[Keys.HAPTIC_ENABLED] ?: true,
                soundEffectsEnabled = prefs[Keys.SOUND_EFFECTS_ENABLED] ?: false,
                reduceMotion = prefs[Keys.REDUCE_MOTION] ?: false,
                systemSidebarEnabled = prefs[Keys.SYSTEM_SIDEBAR_ENABLED] ?: false,
                failures = prefs[Keys.FAILURES] ?: 0,
                lockUntilMillis = prefs[Keys.LOCK_UNTIL] ?: 0L,
                recoverySalt = CredentialVault.decrypt(prefs[Keys.RECOVERY_SALT] ?: ""),
                recoveryVerifier = CredentialVault.decrypt(prefs[Keys.RECOVERY_VERIFIER] ?: "")
            )
        }

    suspend fun saveCredential(record: CredentialRecord) {
        store.edit { prefs ->
            prefs[Keys.CONFIGURED] = true
            prefs[Keys.CREDENTIAL_TYPE] = record.type
            prefs[Keys.SALT] = CredentialVault.encrypt(record.saltBase64)
            prefs[Keys.VERIFIER] = CredentialVault.encrypt(record.verifierBase64)
            prefs[Keys.FAILURES] = 0
            prefs[Keys.LOCK_UNTIL] = 0L
        }
    }

    suspend fun saveRecoveryCode(record: CredentialRecord) {
        store.edit { prefs ->
            prefs[Keys.RECOVERY_SALT] = CredentialVault.encrypt(record.saltBase64)
            prefs[Keys.RECOVERY_VERIFIER] = CredentialVault.encrypt(record.verifierBase64)
        }
    }

    /** Atomically replaces the primary credential and consumes the one-time recovery code. */
    suspend fun replaceCredentialUsingRecovery(record: CredentialRecord) {
        store.edit { prefs ->
            prefs[Keys.CONFIGURED] = true
            prefs[Keys.CREDENTIAL_TYPE] = record.type
            prefs[Keys.SALT] = CredentialVault.encrypt(record.saltBase64)
            prefs[Keys.VERIFIER] = CredentialVault.encrypt(record.verifierBase64)
            prefs.remove(Keys.RECOVERY_SALT)
            prefs.remove(Keys.RECOVERY_VERIFIER)
            prefs[Keys.FAILURES] = 0
            prefs[Keys.LOCK_UNTIL] = 0L
        }
    }

    suspend fun setProtected(packageName: String, enabled: Boolean) {
        store.edit { prefs ->
            val current = prefs[Keys.PROTECTED]?.toMutableSet() ?: mutableSetOf()
            if (enabled) current.add(packageName) else current.remove(packageName)
            prefs[Keys.PROTECTED] = current
        }
    }

    suspend fun setTheme(value: String) { store.edit { it[Keys.THEME] = value } }
    suspend fun setLockStyle(value: String) { store.edit { it[Keys.STYLE] = value } }
    suspend fun setMonitoring(value: Boolean) { store.edit { it[Keys.MONITORING] = value } }
    suspend fun setBiometricEnabled(value: Boolean) { store.edit { it[Keys.BIOMETRIC_ENABLED] = value } }
    suspend fun setGracePeriodSeconds(value: Int) {
        store.edit { it[Keys.GRACE_PERIOD_SECONDS] = value.coerceIn(0, 30) }
    }
    suspend fun setHapticEnabled(value: Boolean) { store.edit { it[Keys.HAPTIC_ENABLED] = value } }
    suspend fun setSoundEffectsEnabled(value: Boolean) { store.edit { it[Keys.SOUND_EFFECTS_ENABLED] = value } }
    suspend fun setReduceMotion(value: Boolean) { store.edit { it[Keys.REDUCE_MOTION] = value } }
    suspend fun setSystemSidebarEnabled(value: Boolean) {
        store.edit { it[Keys.SYSTEM_SIDEBAR_ENABLED] = value }
    }

    suspend fun clearFailures() {
        store.edit { it[Keys.FAILURES] = 0; it[Keys.LOCK_UNTIL] = 0L }
    }

    suspend fun recordFailure(nowMillis: Long = System.currentTimeMillis()): Long {
        var until = nowMillis
        store.edit { prefs ->
            val failures = (prefs[Keys.FAILURES] ?: 0) + 1
            until = nowMillis + RetryPolicy.delayMillis(failures)
            prefs[Keys.FAILURES] = failures
            prefs[Keys.LOCK_UNTIL] = until
        }
        return until
    }

    private object Keys {
        val CONFIGURED = booleanPreferencesKey("configured")
        val CREDENTIAL_TYPE = stringPreferencesKey("credential_type")
        val SALT = stringPreferencesKey("credential_salt")
        val VERIFIER = stringPreferencesKey("credential_verifier")
        val PROTECTED = stringSetPreferencesKey("protected_packages")
        val THEME = stringPreferencesKey("theme")
        val STYLE = stringPreferencesKey("lock_style")
        val MONITORING = booleanPreferencesKey("monitoring")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val GRACE_PERIOD_SECONDS = intPreferencesKey("grace_period_seconds")
        val HAPTIC_ENABLED = booleanPreferencesKey("haptic_enabled")
        val SOUND_EFFECTS_ENABLED = booleanPreferencesKey("sound_effects_enabled")
        val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
        val SYSTEM_SIDEBAR_ENABLED = booleanPreferencesKey("system_sidebar_enabled")
        val FAILURES = intPreferencesKey("failures")
        val LOCK_UNTIL = longPreferencesKey("lock_until")
        val RECOVERY_SALT = stringPreferencesKey("recovery_salt")
        val RECOVERY_VERIFIER = stringPreferencesKey("recovery_verifier")
    }
}
