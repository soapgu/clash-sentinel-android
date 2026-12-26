package com.soapgu.clashsentinel.data.subscription

import com.soapgu.clashsentinel.domain.model.DiagnosisSkipReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionParserTest {

    private val parser = SubscriptionParser()

    @Test
    fun `parses valid subscription, filters info nodes, and extracts dns upstreams with DoH redaction`() {
        val yaml = """
            dns:
              default-nameserver:
                - 223.5.5.5
              nameserver:
                - https://dns.example.com/secret-token/dns-query#DIRECT
                - tcp://1.1.1.1:853
              fallback:
                - udp://119.29.29.29:53
            proxies:
              - { name: "官网地址: example.org", server: "1.1.1.1", port: 443, type: ss }
              - { name: "剩余流量：120GB", server: "2.2.2.2", port: 443, type: ss }
              - { name: "HK 01", server: "Entry.Example.Com", port: 9051, type: vmess }
              - { name: "JP 02", server: "entry.example.com", port: 9052, type: vmess }
        """.trimIndent()

        val parsed = parser.parse(yaml)
        assertFalse(parsed.usedFallbackLineParser)
        assertEquals(4, parsed.totalNodeCount)
        assertEquals(2, parsed.filteredInfoNodeCount)

        val testable = parsed.classification as SubscriptionEntryClassification.Testable
        assertEquals("entry.example.com", testable.domain)
        assertEquals(listOf(9051, 9052), testable.ports)
        assertEquals(2, testable.realNodeCount)

        assertEquals(4, parsed.dnsUpstreams.size)
        val doh = parsed.dnsUpstreams.filterIsInstance<SubscriptionDnsUpstream.Doh>().single()
        assertEquals("https://dns.example.com/[redacted]", doh.redactedUrl)
        assertFalse(doh.redactedUrl.contains("secret-token"))
        val tcp = parsed.dnsUpstreams.filterIsInstance<SubscriptionDnsUpstream.Tcp>().single()
        assertEquals("1.1.1.1", tcp.host)
        assertEquals(853, tcp.port)
    }

    @Test
    fun `falls back to line parser when yaml has malformed non-proxy sections`() {
        val brokenYaml = """
            rules:
              - [unclosed_bracket
            dns:
              nameserver:
                - 223.5.5.5
            proxies:
              - name: "到期时间: 2027-01-01"
                server: 8.8.8.8
                port: 80
              - name: "SG 01"
                server: node.fallback.example
                port: 10001
              - { name: "US 02", server: node.fallback.example, port: 10002 }
        """.trimIndent()

        val parsed = parser.parse(brokenYaml)
        assertTrue(parsed.usedFallbackLineParser)
        val testable = parsed.classification as SubscriptionEntryClassification.Testable
        assertEquals("node.fallback.example", testable.domain)
        assertEquals(listOf(10001, 10002), testable.ports)
        assertEquals(1, parsed.dnsUpstreams.size)
    }

    @Test
    fun `falls back to line parser for JSON-quoted inline proxy objects`() {
        val brokenJsonProxiesYaml = """
            rules:
              - [unclosed_bracket
            proxies:
              - {"name":"HK 01","type":"ssr","server":"edge.example.com","port":"19999"}
              - {"name":"JP 02","type":"anytls","server":"edge.example.com","port":58304}
        """.trimIndent()

        val parsed = parser.parse(brokenJsonProxiesYaml)
        assertTrue(parsed.usedFallbackLineParser)
        val testable = parsed.classification as SubscriptionEntryClassification.Testable
        assertEquals("edge.example.com", testable.domain)
        assertEquals(listOf(19999, 58304), testable.ports)
    }

    @Test
    fun `classifies skip reasons accurately`() {
        val fixedIp = parser.parse(
            """
            proxies:
              - { name: "A", server: "203.0.113.10", port: 443 }
            """.trimIndent(),
        )
        assertEquals(
            DiagnosisSkipReason.FIXED_IP,
            (fixedIp.classification as SubscriptionEntryClassification.Skipped).reason,
        )

        val multipleDomains = parser.parse(
            """
            proxies:
              - { name: "A", server: "a.example.com", port: 443 }
              - { name: "B", server: "b.example.com", port: 444 }
            """.trimIndent(),
        )
        assertEquals(
            DiagnosisSkipReason.MULTIPLE_DOMAINS,
            (multipleDomains.classification as SubscriptionEntryClassification.Skipped).reason,
        )

        val mixed = parser.parse(
            """
            proxies:
              - { name: "A", server: "a.example.com", port: 443 }
              - { name: "B", server: "203.0.113.10", port: 444 }
            """.trimIndent(),
        )
        assertEquals(
            DiagnosisSkipReason.MIXED_ENDPOINTS,
            (mixed.classification as SubscriptionEntryClassification.Skipped).reason,
        )

        val ipv6Only = parser.parse(
            """
            proxies:
              - { name: "A", server: "2001:db8::1", port: 443 }
            """.trimIndent(),
        )
        assertEquals(
            DiagnosisSkipReason.IPV6_ONLY,
            (ipv6Only.classification as SubscriptionEntryClassification.Skipped).reason,
        )
    }
}
