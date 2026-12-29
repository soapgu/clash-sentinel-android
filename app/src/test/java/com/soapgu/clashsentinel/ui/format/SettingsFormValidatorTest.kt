package com.soapgu.clashsentinel.ui.format

import com.soapgu.clashsentinel.domain.model.SentinelSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsFormValidatorTest {

    @Test
    fun `valid form produces valid SentinelSettings and trimmed credentials`() {
        val form = SettingsFormState(
            subscriptionUrl = "  https://sub.example.com/link/token123  ",
            controllerBaseUrl = "http://127.0.0.1:9090",
            controllerSecret = "  my-secret  ",
            checkIntervalSeconds = "90",
            requestTimeoutMs = "6000",
            entryFailureThreshold = "4",
            samplePortCount = "10",
            testRounds = "5",
            forcedSamplePort = "",
            publicFallbackDnsEnabled = false,
        )

        val result = SettingsFormValidator.validate(form, SentinelSettings(), nowEpochMs = 12345L)
        assertTrue(result is SettingsValidationResult.Valid)
        val valid = result as SettingsValidationResult.Valid
        assertEquals("https://sub.example.com/link/token123", valid.subscriptionUrl)
        assertEquals("my-secret", valid.controllerSecret)
        assertEquals(90_000L, valid.settings.checkIntervalMs)
        assertEquals(6_000L, valid.settings.requestTimeoutMs)
        assertEquals(4, valid.settings.entryFailureThreshold)
        assertEquals(10, valid.settings.samplePortCount)
        assertEquals(5, valid.settings.testRounds)
        assertNull(valid.settings.forcedSamplePort)
        assertEquals(false, valid.settings.publicFallbackDnsEnabled)
        assertEquals(12345L, valid.settings.updatedAtEpochMs)
    }

    @Test
    fun `invalid fields return field-specific errors`() {
        val form = SettingsFormState(
            subscriptionUrl = "ftp://invalid.example.com/sub",
            controllerBaseUrl = "http://192.168.1.2:9090",
            checkIntervalSeconds = "0",
            requestTimeoutMs = "100",
            entryFailureThreshold = "101",
            samplePortCount = "0",
            testRounds = "25",
            forcedSamplePort = "70000",
        )

        val result = SettingsFormValidator.validate(form, SentinelSettings())
        assertTrue(result is SettingsValidationResult.Invalid)
        val errors = (result as SettingsValidationResult.Invalid).fieldErrors
        assertEquals(8, errors.size)
        assertTrue(SettingsField.SUBSCRIPTION_URL in errors)
        assertTrue(SettingsField.CONTROLLER_BASE_URL in errors)
        assertTrue(SettingsField.CHECK_INTERVAL_SECONDS in errors)
        assertTrue(SettingsField.REQUEST_TIMEOUT_MS in errors)
        assertTrue(SettingsField.ENTRY_FAILURE_THRESHOLD in errors)
        assertTrue(SettingsField.SAMPLE_PORT_COUNT in errors)
        assertTrue(SettingsField.TEST_ROUNDS in errors)
        assertTrue(SettingsField.FORCED_SAMPLE_PORT in errors)
    }
}
