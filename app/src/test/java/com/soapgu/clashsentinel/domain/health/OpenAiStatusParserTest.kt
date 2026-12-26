package com.soapgu.clashsentinel.domain.health

import com.soapgu.clashsentinel.domain.model.ServiceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenAiStatusParserTest {

    private val parser = OpenAiStatusParser()

    @Test
    fun `parses operational status and ignores resolved incidents`() {
        val json = """
            {
              "status": { "indicator": "none", "description": "All Systems Operational" },
              "incidents": [
                { "name": "Old outage", "status": "resolved" }
              ]
            }
        """.trimIndent()
        val parsed = parser.parse(json)
        assertEquals(ServiceStatus.OPERATIONAL, parsed.serviceStatus)
        assertNull(parsed.incidentSummary)
    }

    @Test
    fun `parses degraded status and extracts first active incident`() {
        val json = """
            {
              "status": { "indicator": "minor" },
              "incidents": [
                { "name": "Resolved one", "status": "completed" },
                { "name": "Elevated API errors\nin Tokyo", "status": "investigating" }
              ]
            }
        """.trimIndent()
        val parsed = parser.parse(json)
        assertEquals(ServiceStatus.DEGRADED, parsed.serviceStatus)
        assertEquals("Elevated API errors in Tokyo", parsed.incidentSummary)
    }

    @Test
    fun `falls back to UNKNOWN on malformed json`() {
        val parsed = parser.parse("{not-valid-json")
        assertEquals(ServiceStatus.UNKNOWN, parsed.serviceStatus)
        assertNull(parsed.incidentSummary)
    }
}
