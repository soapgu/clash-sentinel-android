package com.soapgu.clashsentinel.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainModelsTest {

    @Test
    fun `Ipv4Validator accepts valid addresses and rejects invalid ones`() {
        assertTrue(Ipv4Validator.isValid("198.51.100.20"))
        assertTrue(Ipv4Validator.isValid("0.0.0.0"))
        assertTrue(Ipv4Validator.isValid("255.255.255.255"))

        assertFalse(Ipv4Validator.isValid("198.51.100.256"))
        assertFalse(Ipv4Validator.isValid("198.51.100"))
        assertFalse(Ipv4Validator.isValid("01.2.3.4"))
        assertFalse(Ipv4Validator.isValid("entry.example.com"))
        assertFalse(Ipv4Validator.isValid(""))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `HealthSnapshot rejects internetSuccess greater than internetTotal`() {
        HealthSnapshot(
            status = HealthStatus.HEALTHY,
            internetSuccess = 4,
            internetTotal = 3,
            updatedAtEpochMs = 1_000L,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `SiteResult rejects fake latency when unreachable`() {
        SiteResult(
            target = SiteTarget.GOOGLE,
            reachable = false,
            durationMs = 120L,
            errorType = SiteErrorType.TIMEOUT,
            checkedAtEpochMs = 1_000L,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `SiteResult rejects serviceStatus on non-OpenAI target`() {
        SiteResult(
            target = SiteTarget.GITHUB,
            reachable = true,
            httpStatus = 200,
            durationMs = 85L,
            checkedAtEpochMs = 1_000L,
            serviceStatus = ServiceStatus.OPERATIONAL,
        )
    }

    @Test
    fun `SiteResult accepts OpenAI status metadata`() {
        val result = SiteResult(
            target = SiteTarget.OPENAI_STATUS,
            reachable = true,
            httpStatus = 200,
            durationMs = 210L,
            checkedAtEpochMs = 1_000L,
            serviceStatus = ServiceStatus.DEGRADED,
            incidentSummary = "Elevated error rates on API",
        )
        assertEquals(ServiceStatus.DEGRADED, result.serviceStatus)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `DiagnosisCandidate rejects eligible when not 100 percent successful`() {
        DiagnosisCandidate(
            ip = "198.51.100.20",
            eligible = true,
            success = 59,
            total = 60,
            successRate = 98.3,
            averageMs = 45.0,
            failedPorts = listOf(9051),
        )
    }

    @Test
    fun `DiagnosisSnapshot checks 30-minute freshness window`() {
        val savedAt = 1_000_000L
        val snapshot = DiagnosisSnapshot(
            id = "diag-1",
            status = DiagnosisStatus.TESTABLE,
            generatedAtEpochMs = savedAt,
            savedAtEpochMs = savedAt,
            domain = "entry.example.com",
            testedPorts = listOf(9051, 9052),
            testRounds = 5,
        )
        assertTrue(snapshot.isFresh(savedAt + 1_800_000L))
        assertFalse(snapshot.isFresh(savedAt + 1_800_001L))
        assertFalse(snapshot.isFresh(savedAt - 1L))
    }

    @Test
    fun `SentinelSettings defaults disable autoSwitch and bind loopback controller`() {
        val defaults = SentinelSettings()
        assertFalse(defaults.autoSwitchEnabled)
        assertEquals(60_000L, defaults.checkIntervalMs)
        assertEquals(3, defaults.entryFailureThreshold)
        assertEquals(300_000L, defaults.autoSwitchCooldownMs)
        assertEquals("http://127.0.0.1:9090", defaults.controllerBaseUrl)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `SentinelSettings rejects non-loopback controller URL`() {
        SentinelSettings(controllerBaseUrl = "http://192.168.1.2:9090")
    }
}
