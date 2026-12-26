package com.soapgu.clashsentinel.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveRedactorTest {

    @Test
    fun `redactUrl hides private path and query parameters`() {
        val redacted = SensitiveRedactor.redactUrl(
            "https://sub.example.com/api/v1/client/subscribe?token=super-secret-token",
        )
        assertEquals("https://sub.example.com/[redacted]", redacted)
        assertFalse(redacted.contains("super-secret-token"))
    }

    @Test
    fun `redactText masks DoH paths, Bearer tokens, and secret key-values`() {
        val raw = "GET https://doh.example.com/private-id/dns-query failed; Authorization: Bearer my-secret-key; password=abc123"
        val redacted = SensitiveRedactor.redactText(raw)
        assertFalse(redacted.contains("private-id"))
        assertFalse(redacted.contains("my-secret-key"))
        assertFalse(redacted.contains("abc123"))
        assertTrue(redacted.contains("https://doh.example.com/[redacted]"))
        assertTrue(redacted.contains("Bearer [redacted]"))
        assertTrue(redacted.contains("password=[redacted]"))
    }
}
