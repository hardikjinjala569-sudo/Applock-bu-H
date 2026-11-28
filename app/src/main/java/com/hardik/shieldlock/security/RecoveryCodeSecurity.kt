package com.hardik.shieldlock.security

import java.security.SecureRandom
import java.util.Locale

/** Generates high-entropy, one-time recovery codes. Only a salted verifier is persisted. */
object RecoveryCodeSecurity {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val CODE_LENGTH = 20
    private const val GROUP_SIZE = 4
    private val random = SecureRandom()

    fun generate(): String = buildString(CODE_LENGTH + CODE_LENGTH / GROUP_SIZE - 1) {
        repeat(CODE_LENGTH) { index ->
            if (index > 0 && index % GROUP_SIZE == 0) append('-')
            append(ALPHABET[random.nextInt(ALPHABET.length)])
        }
    }

    fun normalize(code: String): String =
        code.uppercase(Locale.ROOT).filterNot { it == '-' || it.isWhitespace() }

    fun isValid(code: String): Boolean {
        val normalized = normalize(code)
        return normalized.length == CODE_LENGTH && normalized.all { it in ALPHABET }
    }

    fun createRecord(code: String): CredentialRecord {
        val normalized = normalize(code)
        require(isValid(normalized)) { "Recovery code must contain exactly 20 valid characters." }
        return CredentialSecurity.create("recovery", normalized)
    }

    fun verify(code: String, saltBase64: String, verifierBase64: String): Boolean {
        val normalized = normalize(code)
        if (!isValid(normalized)) return false
        return CredentialSecurity.verify(
            normalized,
            CredentialRecord("recovery", saltBase64, verifierBase64)
        )
    }
}
