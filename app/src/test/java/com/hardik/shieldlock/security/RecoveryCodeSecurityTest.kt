package com.hardik.shieldlock.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryCodeSecurityTest {
    @Test fun generatedCodeHasFiveReadableGroups() {
        val code = RecoveryCodeSecurity.generate()
        assertEquals(5, code.split('-').size)
        assertTrue(code.split('-').all { it.length == 4 })
    }

    @Test fun generatedCodeVerifiesAfterFormattingIsRemoved() {
        val code = RecoveryCodeSecurity.generate()
        val record = RecoveryCodeSecurity.createRecord(code)
        assertTrue(RecoveryCodeSecurity.verify(code.lowercase(), record.saltBase64, record.verifierBase64))
        assertTrue(RecoveryCodeSecurity.verify(code.replace("-", ""), record.saltBase64, record.verifierBase64))
    }

    @Test fun recordCreationRejectsMalformedRecoveryCodes() {
        assertFalse(RecoveryCodeSecurity.isValid("short"))
        assertFalse(RecoveryCodeSecurity.isValid("AAAA-BBBB-CCCC-DDDD-EEEE!"))
        assertTrue(RecoveryCodeSecurity.isValid("abcd-efgh-jkmn-pqrs-2345"))
        try {
            RecoveryCodeSecurity.createRecord("not-valid")
            throw AssertionError("Expected malformed recovery code to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected: invalid input must never produce an unusable recovery verifier.
        }
    }

    @Test fun incorrectOrMalformedRecoveryCodeIsRejected() {
        val record = RecoveryCodeSecurity.createRecord(RecoveryCodeSecurity.generate())
        assertFalse(RecoveryCodeSecurity.verify("AAAA-BBBB-CCCC-DDDD-EEEE", record.saltBase64, record.verifierBase64))
        assertFalse(RecoveryCodeSecurity.verify("not a recovery code", record.saltBase64, record.verifierBase64))
    }

    @Test fun generatedCodesUseIndependentRandomValues() {
        assertTrue(RecoveryCodeSecurity.generate() != RecoveryCodeSecurity.generate())
    }
}
