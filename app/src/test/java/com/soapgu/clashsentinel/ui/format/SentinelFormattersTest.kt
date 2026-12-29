package com.soapgu.clashsentinel.ui.format

import com.soapgu.clashsentinel.domain.model.DiagnosisSnapshot
import com.soapgu.clashsentinel.domain.model.DiagnosisStatus
import com.soapgu.clashsentinel.domain.model.HealthStatus
import com.soapgu.clashsentinel.domain.model.ServiceStatus
import com.soapgu.clashsentinel.ui.theme.StatusTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SentinelFormattersTest {

    @Test
    fun `isStale respects minimum 3-minute floor and 2x check interval`() {
        val base = 1_000_000L
        // checkInterval = 60s -> threshold = max(120s, 180s) = 180s
        assertFalse(SentinelFormatters.isStale(base, base + 179_999L, 60_000L))
        assertTrue(SentinelFormatters.isStale(base, base + 180_000L, 60_000L))

        // checkInterval = 120s -> threshold = 240s
        assertFalse(SentinelFormatters.isStale(base, base + 239_999L, 120_000L))
        assertTrue(SentinelFormatters.isStale(base, base + 240_000L, 120_000L))

        // null or invalid timestamp is always stale
        assertTrue(SentinelFormatters.isStale(null, base, 60_000L))
        assertTrue(SentinelFormatters.isStale(0L, base, 60_000L))
    }

    @Test
    fun `isDiagnosisFresh enforces strict 30-minute TTL`() {
        val savedAt = 10_000_000L
        val snapshot = DiagnosisSnapshot(
            id = "diag-1",
            status = DiagnosisStatus.TESTABLE,
            generatedAtEpochMs = savedAt,
            savedAtEpochMs = savedAt,
        )
        assertTrue(SentinelFormatters.isDiagnosisFresh(snapshot, savedAt + 1_799_999L))
        assertFalse(SentinelFormatters.isDiagnosisFresh(snapshot, savedAt + 1_800_000L))
        assertFalse(SentinelFormatters.isDiagnosisFresh(null, savedAt))
        assertEquals(savedAt + 1_800_000L, SentinelFormatters.diagnosisExpiresAtEpochMs(snapshot))
    }

    @Test
    fun `healthTone and serviceStatusTone degrade to neutral when stale`() {
        assertEquals(StatusTone.SUCCESS, SentinelFormatters.healthTone(HealthStatus.HEALTHY, stale = false))
        assertEquals(StatusTone.NEUTRAL, SentinelFormatters.healthTone(HealthStatus.HEALTHY, stale = true))
        assertEquals(StatusTone.DANGER, SentinelFormatters.healthTone(HealthStatus.ENTRY_DOWN, stale = false))
        assertEquals(StatusTone.WARNING, SentinelFormatters.healthTone(HealthStatus.INTERNET_UNCERTAIN, stale = false))

        assertEquals(StatusTone.SUCCESS, SentinelFormatters.serviceStatusTone(ServiceStatus.OPERATIONAL, stale = false))
        assertEquals(StatusTone.NEUTRAL, SentinelFormatters.serviceStatusTone(ServiceStatus.OPERATIONAL, stale = true))
        assertEquals(StatusTone.DANGER, SentinelFormatters.serviceStatusTone(ServiceStatus.MAJOR_OUTAGE, stale = false))
    }

    @Test
    fun `summarizeDnsSources groups five DNS perspectives cleanly`() {
        val summary = SentinelFormatters.summarizeDnsSources(
            sources = listOf(
                "subscription:nameserver:1:udp@223.5.5.5",
                "subscription:fallback:2:https@https://dns.example/[redacted]~abcd",
                "mihomo-dns",
                "system",
                "resolver:192.168.1.1",
                "authority:ns1.example.com",
                "resolver:223.5.5.5",
                "resolver:119.29.29.29",
            ),
            sourceLabels = "订阅 主 DNS UDP #1、CMFA 本地 DNS、公共 DNS（223.5.5.5）",
        )

        assertEquals(
            listOf(
                "订阅 DNS (2)",
                "CMFA 本地 DNS",
                "物理网卡/运营商 (1)",
                "权威 NS (1)",
                "公共 DNS (2)",
            ),
            summary.tags,
        )
        assertEquals("订阅 主 DNS UDP #1、CMFA 本地 DNS、公共 DNS（223.5.5.5）", summary.detailText)
    }
}
