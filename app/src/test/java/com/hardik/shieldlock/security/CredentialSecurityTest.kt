package com.hardik.shieldlock.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CredentialSecurityTest {
    @Test fun verifierAcceptsOriginalCredential() {
        val record = CredentialSecurity.create("pin", "5274")
        assertTrue(CredentialSecurity.verify("5274", record))
    }
    @Test fun verifierRejectsIncorrectCredential() {
        val record = CredentialSecurity.create("password", "local-pass-123")
        assertFalse(CredentialSecurity.verify("wrong-pass", record))
    }
    @Test fun identicalCredentialsUseIndependentRandomSalts() {
        val first = CredentialSecurity.create("pin", "5274")
        val second = CredentialSecurity.create("pin", "5274")
        assertNotEquals(first.saltBase64, second.saltBase64)
        assertNotEquals(first.verifierBase64, second.verifierBase64)
    }
    @Test fun recordDoesNotContainOriginalCredential() {
        val secret = "long-private-password"
        val record = CredentialSecurity.create("password", secret)
        assertFalse(record.saltBase64.contains(secret))
        assertFalse(record.verifierBase64.contains(secret))
    }
    @Test fun retryDelayIncreasesAndIsCapped() {
        assertEquals(0L, RetryPolicy.delayMillis(4))
        assertEquals(15_000L, RetryPolicy.delayMillis(5))
        assertEquals(30_000L, RetryPolicy.delayMillis(7))
        assertEquals(60_000L, RetryPolicy.delayMillis(10))
        assertEquals(300_000L, RetryPolicy.delayMillis(20))
    }
}
