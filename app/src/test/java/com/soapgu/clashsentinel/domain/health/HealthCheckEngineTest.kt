package com.soapgu.clashsentinel.domain.health

import com.soapgu.clashsentinel.data.local.db.DiagnosisCandidateEntity
import com.soapgu.clashsentinel.data.local.db.DiagnosisDao
import com.soapgu.clashsentinel.data.local.db.DiagnosisSnapshotEntity
import com.soapgu.clashsentinel.data.local.db.EventDao
import com.soapgu.clashsentinel.data.local.db.EventEntity
import com.soapgu.clashsentinel.data.local.db.HealthDao
import com.soapgu.clashsentinel.data.local.db.HealthSnapshotEntity
import com.soapgu.clashsentinel.data.local.db.SiteDao
import com.soapgu.clashsentinel.data.local.db.SiteHistoryEntity
import com.soapgu.clashsentinel.data.local.db.SiteSnapshotEntity
import com.soapgu.clashsentinel.data.local.secure.KeystoreCrypto
import com.soapgu.clashsentinel.data.local.secure.SecureConfigStore
import com.soapgu.clashsentinel.data.local.secure.SettingsStore
import com.soapgu.clashsentinel.data.network.ControllerConfigResult
import com.soapgu.clashsentinel.data.network.MihomoControllerGateway
import com.soapgu.clashsentinel.data.network.NetworkClients
import com.soapgu.clashsentinel.data.network.PhysicalNetworkHandle
import com.soapgu.clashsentinel.data.network.PhysicalNetworkProvider
import com.soapgu.clashsentinel.data.network.PhysicalTransportType
import com.soapgu.clashsentinel.domain.diagnosis.TcpPortProber
import com.soapgu.clashsentinel.domain.diagnosis.TcpProbeResult
import com.soapgu.clashsentinel.domain.model.EntryLockState
import com.soapgu.clashsentinel.domain.model.EventRetention
import com.soapgu.clashsentinel.domain.model.HealthSnapshot
import com.soapgu.clashsentinel.domain.model.HealthStatus
import com.soapgu.clashsentinel.domain.model.HealthStatusDetail
import com.soapgu.clashsentinel.domain.model.SecretConfig
import com.soapgu.clashsentinel.domain.model.SentinelSettings
import com.soapgu.clashsentinel.domain.model.ServiceStatus
import com.soapgu.clashsentinel.domain.model.SiteTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.DatagramSocket
import java.net.InetAddress
import javax.net.SocketFactory

class HealthCheckEngineTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `internet down freezes entry consecutive failures and emits no fake durations`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(503)
        }

        val healthDao = InMemoryHealthDao()
        val siteDao = InMemorySiteDao()
        val eventDao = InMemoryEventDao()
        val engine = buildEngine(
            healthDao = healthDao,
            siteDao = siteDao,
            eventDao = eventDao,
            physicalNetwork = FakePhysicalNetworkHandle(),
            controllerResult = ControllerConfigResult.Success(proxyPort = server.port, rawMixedPort = server.port, rawHttpPort = null),
            tcpProbeSuccess = false,
        )

        val previous = HealthSnapshot(
            status = HealthStatus.ENTRY_SUSPECTED,
            lockState = EntryLockState.Locked("entry.example.com", "203.0.113.10"),
            consecutiveFailures = 2,
            updatedAtEpochMs = 1_000L,
        )

        val report = engine.runCheckWithContext(
            settings = SentinelSettings(requestTimeoutMs = 1_000L),
            secretConfig = SecretConfig(subscriptionUrl = "https://sub.example.com/a"),
            previousSnapshot = previous,
            entrySamplePorts = listOf(9051),
        )

        assertEquals(HealthStatus.INTERNET_DOWN, report.snapshot.status)
        assertEquals(2, report.snapshot.consecutiveFailures)
        assertEquals(0, report.snapshot.internetSuccess)
        assertNull(report.entryProbeSucceeded)
        report.domesticSites.forEach { site ->
            assertFalse(site.reachable)
            assertNull(site.durationMs)
            assertNull(site.httpStatus)
        }
    }

    @Test
    fun `proxy site failure does not increment locked entry consecutive failures`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/baidu", "/taobao", "/tencent" -> MockResponse().setResponseCode(200)
                "/google" -> MockResponse().setResponseCode(502)
                "/github" -> MockResponse().setResponseCode(200)
                "/openai" -> MockResponse().setResponseCode(200).setBody(
                    """{"status":{"indicator":"none"},"incidents":[]}""",
                )
                else -> MockResponse().setResponseCode(404)
            }
        }

        val healthDao = InMemoryHealthDao()
        val siteDao = InMemorySiteDao()
        val eventDao = InMemoryEventDao()
        val engine = buildEngine(
            healthDao = healthDao,
            siteDao = siteDao,
            eventDao = eventDao,
            physicalNetwork = FakePhysicalNetworkHandle(),
            controllerResult = ControllerConfigResult.Failure(
                detail = HealthStatusDetail.CONTROLLER_AUTH_FAILED,
                message = "401",
            ),
            tcpProbeSuccess = true,
            directProxyOverride = true,
        )

        val previous = HealthSnapshot(
            status = HealthStatus.ENTRY_SUSPECTED,
            lockState = EntryLockState.Locked("entry.example.com", "203.0.113.10"),
            consecutiveFailures = 2,
            updatedAtEpochMs = 1_000L,
        )

        val report = engine.runCheckWithContext(
            settings = SentinelSettings(requestTimeoutMs = 2_000L),
            secretConfig = SecretConfig(subscriptionUrl = "https://sub.example.com/a"),
            previousSnapshot = previous,
            entrySamplePorts = listOf(9051),
        )

        assertEquals(HealthStatus.HEALTHY, report.snapshot.status)
        assertEquals(HealthStatusDetail.CONTROLLER_AUTH_FAILED, report.snapshot.statusDetail)
        assertEquals(0, report.snapshot.consecutiveFailures)
        assertEquals(true, report.entryProbeSucceeded)

        val google = report.proxySites.first { it.target == SiteTarget.GOOGLE }
        assertFalse(google.reachable)
        assertNull(google.durationMs)

        val openAi = report.proxySites.first { it.target == SiteTarget.OPENAI_STATUS }
        assertTrue(openAi.reachable)
        assertEquals(ServiceStatus.OPERATIONAL, openAi.serviceStatus)
    }

    @Test
    fun `locked entry failure increments consecutiveFailures and reaches ENTRY_DOWN at threshold`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(200).setBody("""{"status":{"indicator":"none"},"incidents":[]}""")
        }

        val engine = buildEngine(
            healthDao = InMemoryHealthDao(),
            siteDao = InMemorySiteDao(),
            eventDao = InMemoryEventDao(),
            physicalNetwork = FakePhysicalNetworkHandle(),
            controllerResult = ControllerConfigResult.Success(server.port, server.port, null),
            tcpProbeSuccess = false,
            directProxyOverride = true,
        )

        val previous = HealthSnapshot(
            status = HealthStatus.ENTRY_SUSPECTED,
            lockState = EntryLockState.Locked("entry.example.com", "203.0.113.10"),
            consecutiveFailures = 2,
            updatedAtEpochMs = 1_000L,
        )

        val report = engine.runCheckWithContext(
            settings = SentinelSettings(entryFailureThreshold = 3, requestTimeoutMs = 2_000L),
            secretConfig = SecretConfig(subscriptionUrl = "https://sub.example.com/a"),
            previousSnapshot = previous,
            entrySamplePorts = listOf(9051),
        )

        assertEquals(HealthStatus.ENTRY_DOWN, report.snapshot.status)
        assertEquals(3, report.snapshot.consecutiveFailures)
        assertEquals(false, report.entryProbeSucceeded)
    }

    private fun buildEngine(
        healthDao: HealthDao,
        siteDao: SiteDao,
        eventDao: EventDao,
        physicalNetwork: PhysicalNetworkHandle?,
        controllerResult: ControllerConfigResult,
        tcpProbeSuccess: Boolean,
        directProxyOverride: Boolean = false,
    ): HealthCheckEngine {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val endpoints = SiteProbeEndpoints(
            baidu = "$baseUrl/baidu",
            taobao = "$baseUrl/taobao",
            tencent = "$baseUrl/tencent",
            google = "$baseUrl/google",
            github = "$baseUrl/github",
            openAiStatus = "$baseUrl/openai",
        )
        val testNetworkClients = if (directProxyOverride) {
            TestDirectProxyNetworkClients()
        } else {
            NetworkClients(OkHttpClient())
        }
        val provider = object : PhysicalNetworkProvider {
            override fun getActivePhysicalNetwork(): PhysicalNetworkHandle? = physicalNetwork
        }
        val controller = object : MihomoControllerGateway {
            override suspend fun fetchRuntimeConfig(baseUrl: String, secret: String, timeoutMs: Long) = controllerResult
            override suspend fun queryLocalDnsA(baseUrl: String, secret: String, domain: String, timeoutMs: Long) = emptyList<String>()
        }
        val tcpProber = object : TcpPortProber {
            override suspend fun probe(network: PhysicalNetworkHandle, ip: String, port: Int, timeoutMs: Int) =
                TcpProbeResult(ip, port, tcpProbeSuccess, if (tcpProbeSuccess) 15.0 else 500.0)
        }
        return HealthCheckEngine(
            physicalNetworkProvider = provider,
            networkClients = testNetworkClients,
            controllerGateway = controller,
            siteProber = SiteProber(endpoints = endpoints, clock = { 5_000L }),
            tcpPortProber = tcpProber,
            healthDao = healthDao,
            siteDao = siteDao,
            diagnosisDao = InMemoryDiagnosisDao(),
            eventDao = eventDao,
            settingsProvider = { SentinelSettings() },
            secretConfigProvider = { SecretConfig() },
            clock = { 5_000L },
        )
    }

    private class TestDirectProxyNetworkClients : NetworkClients(OkHttpClient()) {
        override fun createProxyProbeClient(
            proxyPort: Int,
            timeoutMs: Long,
            proxyHost: String,
            followRedirects: Boolean,
        ): OkHttpClient = createControllerClient(timeoutMs)
    }
}

internal class FakePhysicalNetworkHandle(
    override val transportType: PhysicalTransportType = PhysicalTransportType.WIFI,
    override val interfaceName: String? = "wlan0",
    override val dnsServers: List<String> = listOf("223.5.5.5"),
) : PhysicalNetworkHandle {
    override val socketFactory: SocketFactory = SocketFactory.getDefault()
    override fun resolveAllByName(hostname: String): List<InetAddress> = InetAddress.getAllByName(hostname).toList()
    override fun bindDatagramSocket(socket: DatagramSocket) = Unit
}

internal class InMemoryHealthDao : HealthDao {
    private val state = MutableStateFlow<HealthSnapshotEntity?>(null)
    override fun observeSnapshot(): Flow<HealthSnapshotEntity?> = state
    override suspend fun getSnapshot(): HealthSnapshotEntity? = state.value
    override suspend fun upsert(snapshot: HealthSnapshotEntity) {
        state.value = snapshot
    }
}

internal class InMemorySiteDao : SiteDao {
    private val snapshots = MutableStateFlow<List<SiteSnapshotEntity>>(emptyList())
    val history = mutableListOf<SiteHistoryEntity>()
    override fun observeSnapshots(): Flow<List<SiteSnapshotEntity>> = snapshots
    override suspend fun getSnapshots(): List<SiteSnapshotEntity> = snapshots.value
    override suspend fun upsertSnapshots(items: List<SiteSnapshotEntity>) {
        val map = snapshots.value.associateBy { it.target }.toMutableMap()
        items.forEach { map[it.target] = it }
        snapshots.value = map.values.toList()
    }
    override suspend fun insertHistory(items: List<SiteHistoryEntity>) {
        history.addAll(items)
    }
    override suspend fun pruneHistoryForTarget(target: SiteTarget, keepLimit: Int) = Unit
}

internal class InMemoryDiagnosisDao : DiagnosisDao {
    private val snapshot = MutableStateFlow<DiagnosisSnapshotEntity?>(null)
    private val candidates = MutableStateFlow<List<DiagnosisCandidateEntity>>(emptyList())
    override fun observeLatestSnapshot(): Flow<DiagnosisSnapshotEntity?> = snapshot
    override suspend fun getLatestSnapshot(): DiagnosisSnapshotEntity? = snapshot.value
    override fun observeCandidates(diagnosisId: String): Flow<List<DiagnosisCandidateEntity>> = candidates
    override suspend fun getCandidates(diagnosisId: String): List<DiagnosisCandidateEntity> = candidates.value
    override suspend fun clearAll() {
        snapshot.value = null
        candidates.value = emptyList()
    }
    override suspend fun insertSnapshot(snapshot: DiagnosisSnapshotEntity) {
        this.snapshot.value = snapshot
    }
    override suspend fun insertCandidates(candidates: List<DiagnosisCandidateEntity>) {
        this.candidates.value = candidates
    }
}

internal class InMemoryEventDao : EventDao {
    private val events = MutableStateFlow<List<EventEntity>>(emptyList())
    private var nextId = 1L
    override fun observeRecent(limit: Int): Flow<List<EventEntity>> = events
    override suspend fun insert(event: EventEntity): Long {
        val id = nextId++
        events.value = listOf(event.copy(id = id)) + events.value
        return id
    }
    override suspend fun pruneByRetention(retention: EventRetention, keepLimit: Int) = Unit
}
