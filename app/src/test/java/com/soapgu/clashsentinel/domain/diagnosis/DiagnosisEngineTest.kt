package com.soapgu.clashsentinel.domain.diagnosis

import com.soapgu.clashsentinel.data.local.secure.KeystoreCrypto
import com.soapgu.clashsentinel.data.local.secure.SecureConfigStore
import com.soapgu.clashsentinel.data.local.secure.SettingsStore
import com.soapgu.clashsentinel.data.network.ControllerConfigResult
import com.soapgu.clashsentinel.data.network.MihomoControllerGateway
import com.soapgu.clashsentinel.data.network.PhysicalNetworkHandle
import com.soapgu.clashsentinel.data.network.PhysicalNetworkProvider
import com.soapgu.clashsentinel.data.subscription.FetchedSubscription
import com.soapgu.clashsentinel.data.subscription.SubscriptionDnsUpstream
import com.soapgu.clashsentinel.data.subscription.SubscriptionFetchChannel
import com.soapgu.clashsentinel.data.subscription.SubscriptionFetchResult
import com.soapgu.clashsentinel.data.subscription.SubscriptionGateway
import com.soapgu.clashsentinel.data.subscription.SubscriptionParser
import com.soapgu.clashsentinel.domain.dns.DiscoveredIpEntry
import com.soapgu.clashsentinel.domain.dns.DnsCandidateDiscoverer
import com.soapgu.clashsentinel.domain.health.FakePhysicalNetworkHandle
import com.soapgu.clashsentinel.domain.health.InMemoryDiagnosisDao
import com.soapgu.clashsentinel.domain.health.InMemoryEventDao
import com.soapgu.clashsentinel.domain.model.DiagnosisSkipReason
import com.soapgu.clashsentinel.domain.model.DiagnosisStatus
import com.soapgu.clashsentinel.domain.model.SecretConfig
import com.soapgu.clashsentinel.domain.model.SentinelSettings
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosisEngineTest {

    private val sampleYaml = """
        proxies:
          - { name: "HK 01", server: "entry.example.com", port: 9051 }
          - { name: "JP 02", server: "entry.example.com", port: 9052 }
    """.trimIndent()

    @Test
    fun `enforces 100 percent eligibility, records failed ports, and recommends fastest eligible IP`() = runTest {
        val diagnosisDao = InMemoryDiagnosisDao()
        val eventDao = InMemoryEventDao()

        val discoverer = object : DnsCandidateDiscoverer {
            override suspend fun discover(
                network: PhysicalNetworkHandle,
                domain: String,
                subscriptionDnsUpstreams: List<SubscriptionDnsUpstream>,
                controllerBaseUrl: String,
                controllerSecret: String,
                publicFallbackDnsEnabled: Boolean,
                timeoutMs: Long,
            ): List<DiscoveredIpEntry> = listOf(
                DiscoveredIpEntry("203.0.113.1", listOf("system"), "系统物理网卡 DNS"),
                DiscoveredIpEntry("203.0.113.2", listOf("resolver:223.5.5.5"), "公共 DNS（223.5.5.5）"),
                DiscoveredIpEntry("203.0.113.3", listOf("mihomo-dns"), "CMFA 本地 DNS"),
            )
        }

        val tcpProber = object : TcpPortProber {
            override suspend fun probe(network: PhysicalNetworkHandle, ip: String, port: Int, timeoutMs: Int): TcpProbeResult {
                return when (ip) {
                    // 100% success, 45ms
                    "203.0.113.1" -> TcpProbeResult(ip, port, true, 45.0)
                    // 100% success, 18ms -> should be recommended
                    "203.0.113.2" -> TcpProbeResult(ip, port, true, 18.0)
                    // Fails on port 9052 -> NOT eligible
                    "203.0.113.3" -> TcpProbeResult(ip, port, port != 9052, if (port != 9052) 10.0 else 500.0)
                    else -> TcpProbeResult(ip, port, false, 500.0)
                }
            }
        }

        val engine = buildEngine(
            diagnosisDao = diagnosisDao,
            eventDao = eventDao,
            subscriptionContent = sampleYaml,
            discoverer = discoverer,
            tcpProber = tcpProber,
        )

        val stages = mutableListOf<DiagnosisStage>()
        val snapshot = engine.runDiagnosisWithContext(
            settings = SentinelSettings(testRounds = 3, samplePortCount = 12),
            secretConfig = SecretConfig(subscriptionUrl = "https://sub.example.com/a"),
            emitProgress = { stages.add(it.stage) },
        )

        assertNotNull(snapshot)
        assertEquals(DiagnosisStatus.TESTABLE, snapshot!!.status)
        assertEquals("entry.example.com", snapshot.domain)
        assertEquals("203.0.113.2", snapshot.recommendedIp)
        assertEquals(3, snapshot.candidates.size)

        assertEquals("203.0.113.2", snapshot.candidates[0].ip)
        assertTrue(snapshot.candidates[0].eligible)

        assertEquals("203.0.113.1", snapshot.candidates[1].ip)
        assertTrue(snapshot.candidates[1].eligible)

        assertEquals("203.0.113.3", snapshot.candidates[2].ip)
        assertFalse(snapshot.candidates[2].eligible)
        assertEquals(listOf(9052), snapshot.candidates[2].failedPorts)

        assertTrue(DiagnosisStage.COMPLETED in stages)
        assertNotNull(diagnosisDao.getLatestSnapshot())
    }

    @Test
    fun `produces SKIPPED with NO_IPV4 when dns discovery returns empty`() = runTest {
        val discoverer = object : DnsCandidateDiscoverer {
            override suspend fun discover(
                network: PhysicalNetworkHandle,
                domain: String,
                subscriptionDnsUpstreams: List<SubscriptionDnsUpstream>,
                controllerBaseUrl: String,
                controllerSecret: String,
                publicFallbackDnsEnabled: Boolean,
                timeoutMs: Long,
            ): List<DiscoveredIpEntry> = emptyList()
        }

        val engine = buildEngine(
            diagnosisDao = InMemoryDiagnosisDao(),
            eventDao = InMemoryEventDao(),
            subscriptionContent = sampleYaml,
            discoverer = discoverer,
            tcpProber = object : TcpPortProber {
                override suspend fun probe(network: PhysicalNetworkHandle, ip: String, port: Int, timeoutMs: Int) =
                    TcpProbeResult(ip, port, true, 10.0)
            },
        )

        val snapshot = engine.runDiagnosisWithContext(
            settings = SentinelSettings(testRounds = 2),
            secretConfig = SecretConfig(subscriptionUrl = "https://sub.example.com/a"),
            emitProgress = {},
        )

        assertNotNull(snapshot)
        assertEquals(DiagnosisStatus.SKIPPED, snapshot!!.status)
        assertEquals(DiagnosisSkipReason.NO_IPV4, snapshot.skipReason)
        assertNull(snapshot.recommendedIp)
    }

    private fun buildEngine(
        diagnosisDao: InMemoryDiagnosisDao,
        eventDao: InMemoryEventDao,
        subscriptionContent: String,
        discoverer: DnsCandidateDiscoverer,
        tcpProber: TcpPortProber,
    ): DiagnosisEngine {
        val provider = object : PhysicalNetworkProvider {
            override fun getActivePhysicalNetwork(): PhysicalNetworkHandle = FakePhysicalNetworkHandle()
        }
        val controller = object : MihomoControllerGateway {
            override suspend fun fetchRuntimeConfig(baseUrl: String, secret: String, timeoutMs: Long) =
                ControllerConfigResult.Success(7890, 7890, null)
            override suspend fun queryLocalDnsA(baseUrl: String, secret: String, domain: String, timeoutMs: Long) = emptyList<String>()
        }
        val subGateway = object : SubscriptionGateway {
            override suspend fun fetch(
                subscriptionUrl: String,
                timeoutMs: Long,
                proxyPort: Int,
                proxyHost: String,
            ) = SubscriptionFetchResult.Success(
                    FetchedSubscription(
                        content = subscriptionContent,
                        sha256Fingerprint = "abc123",
                        channel = SubscriptionFetchChannel.PHYSICAL_DIRECT,
                        fetchedAtEpochMs = 10_000L,
                    ),
                )
            override suspend fun readCached(): FetchedSubscription? = null
        }

        return DiagnosisEngine(
            physicalNetworkProvider = provider,
            controllerGateway = controller,
            subscriptionGateway = subGateway,
            subscriptionParser = SubscriptionParser(),
            dnsDiscoverer = discoverer,
            tcpPortProber = tcpProber,
            diagnosisDao = diagnosisDao,
            eventDao = eventDao,
            settingsProvider = { SentinelSettings() },
            secretConfigProvider = { SecretConfig() },
            clock = { 10_000L },
            idGenerator = { "diag-test-1" },
        )
    }
}
