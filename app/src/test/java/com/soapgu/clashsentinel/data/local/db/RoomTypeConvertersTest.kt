package com.soapgu.clashsentinel.data.local.db

import com.soapgu.clashsentinel.domain.model.DiagnosisSkipReason
import com.soapgu.clashsentinel.domain.model.HealthStatus
import com.soapgu.clashsentinel.domain.model.SiteTarget
import com.soapgu.clashsentinel.domain.model.TaskRecoveryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoomTypeConvertersTest {

    private val converters = RoomTypeConverters()

    @Test
    fun `enum converters round-trip cleanly`() {
        assertEquals(
            HealthStatus.ENTRY_DOWN,
            converters.toHealthStatus(converters.fromHealthStatus(HealthStatus.ENTRY_DOWN)),
        )
        assertEquals(
            SiteTarget.OPENAI_STATUS,
            converters.toSiteTarget(converters.fromSiteTarget(SiteTarget.OPENAI_STATUS)),
        )
        assertEquals(
            DiagnosisSkipReason.MIXED_ENDPOINTS,
            converters.toDiagnosisSkipReason(
                converters.fromDiagnosisSkipReason(DiagnosisSkipReason.MIXED_ENDPOINTS),
            ),
        )
        assertNull(converters.toTaskRecoveryStatus(converters.fromTaskRecoveryStatus(null)))
        assertEquals(
            TaskRecoveryStatus.RECOVERED,
            converters.toTaskRecoveryStatus(
                converters.fromTaskRecoveryStatus(TaskRecoveryStatus.RECOVERED),
            ),
        )
    }

    @Test
    fun `list converters round-trip int and string lists`() {
        val ports = listOf(9051, 9052, 10086)
        assertEquals(ports, converters.toIntList(converters.fromIntList(ports)))
        assertEquals(emptyList<Int>(), converters.toIntList(""))

        val sources = listOf("system", "doh:dns.alidns.com", "authority:ns1.example.com")
        assertEquals(sources, converters.toStringList(converters.fromStringList(sources)))
        assertEquals(emptyList<String>(), converters.toStringList(""))
    }
}
