package com.hardik.shieldlock.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class CredentialRecord(val type: String, val saltBase64: String, val verifierBase64: String)

/** Stores a random salt and PBKDF2 verifier; never persists the supplied credential. */
object CredentialSecurity {
    private const val ITERATIONS = 210_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_LENGTH_BYTES = 16

    fun create(type: String, credential: String): CredentialRecord {
        val salt = ByteArray(SALT_LENGTH_BYTES).also(SecureRandom()::nextBytes)
        val digest = derive(credential, salt)
        val encoder = Base64.getEncoder().withoutPadding()
        return CredentialRecord(type, encoder.encodeToString(salt), encoder.encodeToString(digest))
    }

    fun verify(credential: String, record: CredentialRecord): Boolean = runCatching {
        val decoder = Base64.getDecoder()
        val salt = decoder.decode(record.saltBase64)
        val expected = decoder.decode(record.verifierBase64)
        MessageDigest.isEqual(expected, derive(credential, salt))
    }.getOrDefault(false)

    private fun derive(credential: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(credential.toCharArray(), salt, ITERATIONS, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

/** Progressive, capped throttling that always leaves the owner a recovery path. */
object RetryPolicy {
    fun delayMillis(failures: Int): Long = when {
        failures < 5 -> 0L
        failures < 7 -> 15_000L
        failures < 10 -> 30_000L
        failures < 13 -> 60_000L
        else -> 300_000L
    }
}
