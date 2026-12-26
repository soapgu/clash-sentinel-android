package com.soapgu.clashsentinel.domain.health

import com.soapgu.clashsentinel.data.local.db.DiagnosisDao
import com.soapgu.clashsentinel.data.local.db.EventDao
import com.soapgu.clashsentinel.data.local.db.EventEntity
import com.soapgu.clashsentinel.data.local.db.HealthDao
import com.soapgu.clashsentinel.data.local.db.HealthSnapshotEntity
import com.soapgu.clashsentinel.data.local.db.SiteDao
import com.soapgu.clashsentinel.data.local.db.SiteHistoryEntity
import com.soapgu.clashsentinel.data.local.db.SiteSnapshotEntity
import com.soapgu.clashsentinel.data.local.secure.SecureConfigStore
import com.soapgu.clashsentinel.data.local.secure.SettingsStore
import com.soapgu.clashsentinel.data.network.ControllerConfigResult
import com.soapgu.clashsentinel.data.network.MihomoControllerGateway
import com.soapgu.clashsentinel.data.network.NetworkClients
import com.soapgu.clashsentinel.data.network.PhysicalNetworkHandle
import com.soapgu.clashsentinel.data.network.PhysicalNetworkProvider
import com.soapgu.clashsentinel.data.network.PhysicalTransportType
import com.soapgu.clashsentinel.domain.diagnosis.TcpPortProber
import com.soapgu.clashsentinel.domain.model.EntryLockState
import com.soapgu.clashsentinel.domain.model.EventRetention
import com.soapgu.clashsentinel.domain.model.EventSeverity
import com.soapgu.clashsentinel.domain.model.HealthSnapshot
import com.soapgu.clashsentinel.domain.model.HealthStatus
import com.soapgu.clashsentinel.domain.model.HealthStatusDetail
import com.soapgu.clashsentinel.domain.model.SecretConfig
import com.soapgu.clashsentinel.domain.model.SentinelSettings
import com.soapgu.clashsentinel.domain.model.ServiceStatus
import com.soapgu.clashsentinel.domain.model.SiteErrorType
import com.soapgu.clashsentinel.domain.model.SiteResult
import com.soapgu.clashsentinel.domain.model.SiteTarget
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first

data class HealthCheckReport(
    val snapshot: HealthSnapshot,
    val physicalTransport: PhysicalTransportType,
    val physicalInterfaceName: String?,
    val effectiveProxyHost: String,
    val effectiveProxyPort: Int,
    val domesticSites: List<SiteResult>,
    val proxySites: List<SiteResult>,
    val entryProbeSucceeded: Boolean?,
)

/**
 * 四层解耦健康检测引擎：
 * 1. 物理互联网基线（百度 / 淘宝 / 腾讯，物理网卡直连）：>=2 正常，1 不确定，0 断网；
 * 2. 当前入口健康度（仅互联网正常且已锁定时执行快速 TCP 探测，否则冻结故障计数）；
 * 3. 代理站点访问质量（Google / GitHub / OpenAI 状态页，经 CMFA 本地代理，不影响入口故障计数）；
 * 4. OpenAI 官方服务状态（从 summary.json 解析，异常降级 UNKNOWN）。
 */
class HealthCheckEngine(
    private val physicalNetworkProvider: PhysicalNetworkProvider,
    private val networkClients: NetworkClients,
    private val controllerGateway: MihomoControllerGateway,
    private val siteProber: SiteProber,
    private val tcpPortProber: TcpPortProber,
    private val healthDao: HealthDao,
    private val siteDao: SiteDao,
    private val diagnosisDao: DiagnosisDao,
    private val eventDao: EventDao,
    private val settingsProvider: suspend () -> SentinelSettings,
    private val secretConfigProvider: suspend () -> SecretConfig,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    constructor(
        physicalNetworkProvider: PhysicalNetworkProvider,
        networkClients: NetworkClients,
        controllerGateway: MihomoControllerGateway,
        siteProber: SiteProber,
        tcpPortProber: TcpPortProber,
        healthDao: HealthDao,
        siteDao: SiteDao,
        diagnosisDao: DiagnosisDao,
        eventDao: EventDao,
        settingsStore: SettingsStore,
        secureConfigStore: SecureConfigStore,
        clock: () -> Long = { System.currentTimeMillis() },
    ) : this(
        physicalNetworkProvider = physicalNetworkProvider,
        networkClients = networkClients,
        controllerGateway = controllerGateway,
        siteProber = siteProber,
        tcpPortProber = tcpPortProber,
        healthDao = healthDao,
        siteDao = siteDao,
        diagnosisDao = diagnosisDao,
        eventDao = eventDao,
        settingsProvider = { settingsStore.settingsFlow.first() },
        secretConfigProvider = { secureConfigStore.getOrInitialize() },
        clock = clock,
    )

    suspend fun runCheck(): HealthCheckReport {
        val settings = settingsProvider()
        val secretConfig = secretConfigProvider()
        val previousSnapshot = healthDao.getSnapshot()?.toDomain()
        val latestDiagnosis = diagnosisDao.getLatestSnapshot()
        val samplePorts = latestDiagnosis?.testedPorts.orEmpty()

        return runCheckWithContext(
            settings = settings,
            secretConfig = secretConfig,
            previousSnapshot = previousSnapshot,
            entrySamplePorts = samplePorts,
        )
    }

    internal suspend fun runCheckWithContext(
        settings: SentinelSettings,
        secretConfig: SecretConfig,
        previousSnapshot: HealthSnapshot?,
        entrySamplePorts: List<Int>,
    ): HealthCheckReport = coroutineScope {
        val physicalNetwork = physicalNetworkProvider.getActivePhysicalNetwork()
        val timeoutMs = settings.requestTimeoutMs
        val lockState = previousSnapshot?.lockState ?: EntryLockState.Unlocked
        val previousFailures = previousSnapshot?.consecutiveFailures ?: 0

        // 1. 并发探测国内三站（物理网卡直连）与获取 CMFA 运行端口
        val controllerDeferred = async {
            controllerGateway.fetchRuntimeConfig(
                baseUrl = settings.controllerBaseUrl,
                secret = secretConfig.controllerSecret,
                timeoutMs = timeoutMs,
            )
        }

        val domesticResults: List<SiteResult> = if (physicalNetwork != null) {
            val directClient = networkClients.createPhysicalDirectClient(
                network = physicalNetwork,
                timeoutMs = timeoutMs,
            )
            DOMESTIC_TARGETS.map { target ->
                async {
                    siteProber.probeSite(
                        target = target,
                        client = directClient,
                        isProxyChannel = false,
                    )
                }
            }.awaitAll()
        } else {
            val now = clock()
            DOMESTIC_TARGETS.map { target ->
                SiteResult(
                    target = target,
                    reachable = false,
                    errorType = SiteErrorType.CONNECTION,
                    checkedAtEpochMs = now,
                )
            }
        }

        val internetSuccess = domesticResults.count { it.reachable }
        val internetTotal = domesticResults.size
        val internetOk = internetSuccess >= 2

        val controllerResult = controllerDeferred.await()
        val (effectiveProxyHost, effectiveProxyPort) = when (controllerResult) {
            is ControllerConfigResult.Success ->
                NetworkClients.DEFAULT_LOOPBACK_HOST to controllerResult.proxyPort
            is ControllerConfigResult.Failure -> {
                val vpnProxy = physicalNetworkProvider.getActiveVpnHttpProxy()
                if (vpnProxy != null) {
                    vpnProxy.host to vpnProxy.port
                } else {
                    NetworkClients.DEFAULT_LOOPBACK_HOST to NetworkClients.DEFAULT_CMFA_PROXY_PORT
                }
            }
        }
        val controllerDetail: HealthStatusDetail? = when (controllerResult) {
            is ControllerConfigResult.Success -> null
            is ControllerConfigResult.Failure -> controllerResult.detail
        }

        // 2. 并发执行 Layer 2（已锁定入口快速 TCP 探测）与 Layer 3/4（代理站点 + OpenAI 官方状态）
        val entryProbeDeferred = async {
            if (internetOk && physicalNetwork != null && lockState is EntryLockState.Locked) {
                probeLockedEntry(
                    network = physicalNetwork,
                    lockedIp = lockState.ip,
                    ports = entrySamplePorts,
                    timeoutMs = timeoutMs.coerceAtMost(3_000L).toInt(),
                )
            } else {
                null
            }
        }

        val proxyClient = networkClients.createProxyProbeClient(
            proxyPort = effectiveProxyPort,
            timeoutMs = timeoutMs,
            proxyHost = effectiveProxyHost,
        )
        val proxyResults: List<SiteResult> = PROXY_TARGETS.map { target ->
            async {
                siteProber.probeSite(
                    target = target,
                    client = proxyClient,
                    isProxyChannel = true,
                )
            }
        }.awaitAll()

        val entryProbeOk = entryProbeDeferred.await()

        // 3. 按四层解耦状态机计算健康状态与连续失败次数（海外站点失败绝不影响入口失败计数）
        val nextFailures: Int
        val healthStatus: HealthStatus
        when {
            internetSuccess == 0 -> {
                nextFailures = previousFailures
                healthStatus = HealthStatus.INTERNET_DOWN
            }
            internetSuccess == 1 -> {
                nextFailures = previousFailures
                healthStatus = HealthStatus.INTERNET_UNCERTAIN
            }
            lockState is EntryLockState.Locked && entryProbeOk == false -> {
                nextFailures = previousFailures + 1
                healthStatus = if (nextFailures >= settings.entryFailureThreshold) {
                    HealthStatus.ENTRY_DOWN
                } else {
                    HealthStatus.ENTRY_SUSPECTED
                }
            }
            lockState is EntryLockState.Locked && entryProbeOk == true -> {
                nextFailures = 0
                healthStatus = if (proxyResults.none { it.reachable }) {
                    HealthStatus.PROXY_ERROR
                } else {
                    HealthStatus.HEALTHY
                }
            }
            else -> {
                // 未锁定状态不累积入口失败次数
                nextFailures = 0
                healthStatus = if (proxyResults.none { it.reachable }) {
                    HealthStatus.PROXY_ERROR
                } else {
                    HealthStatus.HEALTHY
                }
            }
        }

        val statusDetail = controllerDetail
            ?: if (secretConfig.subscriptionUrl.isBlank()) {
                HealthStatusDetail.SUBSCRIPTION_NOT_CONFIGURED
            } else {
                null
            }

        val now = clock()
        val snapshot = HealthSnapshot(
            status = healthStatus,
            statusDetail = statusDetail,
            subscriptionFingerprint = previousSnapshot?.subscriptionFingerprint,
            lockState = lockState,
            internetSuccess = internetSuccess,
            internetTotal = internetTotal,
            consecutiveFailures = nextFailures,
            recommendedIp = previousSnapshot?.recommendedIp,
            autoSwitchCooldownUntilEpochMs = previousSnapshot?.autoSwitchCooldownUntilEpochMs,
            updatedAtEpochMs = now,
        )

        // 4. 持久化快照、站点历史与审计事件
        val allSites = domesticResults + proxyResults
        healthDao.upsert(HealthSnapshotEntity.fromDomain(snapshot))
        siteDao.recordSiteResults(
            snapshots = allSites.map { SiteSnapshotEntity.fromDomain(it) },
            history = allSites.map { SiteHistoryEntity.fromDomain(it) },
        )
        eventDao.appendAndPrune(
            EventEntity(
                type = "health_check",
                severity = when (healthStatus) {
                    HealthStatus.HEALTHY -> EventSeverity.INFO
                    HealthStatus.INTERNET_UNCERTAIN,
                    HealthStatus.ENTRY_SUSPECTED,
                    HealthStatus.PROXY_ERROR,
                    -> EventSeverity.WARNING
                    HealthStatus.INTERNET_DOWN,
                    HealthStatus.ENTRY_DOWN,
                    -> EventSeverity.ERROR
                    HealthStatus.UNKNOWN -> EventSeverity.WARNING
                },
                retention = EventRetention.ORDINARY,
                summary = buildEventSummary(
                    status = healthStatus,
                    internetSuccess = internetSuccess,
                    internetTotal = internetTotal,
                    proxyResults = proxyResults,
                ),
                detailsJson = null,
                taskId = null,
                occurredAtEpochMs = now,
            ),
        )

        HealthCheckReport(
            snapshot = snapshot,
            physicalTransport = physicalNetwork?.transportType ?: PhysicalTransportType.NONE,
            physicalInterfaceName = physicalNetwork?.interfaceName,
            effectiveProxyHost = effectiveProxyHost,
            effectiveProxyPort = effectiveProxyPort,
            domesticSites = domesticResults,
            proxySites = proxyResults,
            entryProbeSucceeded = entryProbeOk,
        )
    }

    private suspend fun probeLockedEntry(
        network: PhysicalNetworkHandle,
        lockedIp: String,
        ports: List<Int>,
        timeoutMs: Int,
    ): Boolean {
        val probePorts = if (ports.isNotEmpty()) {
            ports.take(QUICK_ENTRY_PROBE_PORT_LIMIT)
        } else {
            listOf(DEFAULT_FALLBACK_ENTRY_PORT)
        }
        for (port in probePorts) {
            val result = tcpPortProber.probe(network, lockedIp, port, timeoutMs)
            if (result.success) return true
        }
        return false
    }

    private fun buildEventSummary(
        status: HealthStatus,
        internetSuccess: Int,
        internetTotal: Int,
        proxyResults: List<SiteResult>,
    ): String {
        val proxyOk = proxyResults.count { it.reachable }
        val openAi = proxyResults.firstOrNull { it.target == SiteTarget.OPENAI_STATUS }
        val openAiLabel = openAi?.serviceStatus ?: ServiceStatus.UNKNOWN
        return "健康检测完成：$status（国内 $internetSuccess/$internetTotal，代理站点 $proxyOk/${proxyResults.size}，OpenAI $openAiLabel）"
    }

    companion object {
        val DOMESTIC_TARGETS: List<SiteTarget> = listOf(
            SiteTarget.BAIDU,
            SiteTarget.TAOBAO,
            SiteTarget.TENCENT,
        )
        val PROXY_TARGETS: List<SiteTarget> = listOf(
            SiteTarget.GOOGLE,
            SiteTarget.GITHUB,
            SiteTarget.OPENAI_STATUS,
        )
        private const val QUICK_ENTRY_PROBE_PORT_LIMIT = 3
        private const val DEFAULT_FALLBACK_ENTRY_PORT = 443
    }
}
