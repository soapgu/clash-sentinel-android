package com.soapgu.clashsentinel.domain.diagnosis

import com.soapgu.clashsentinel.data.local.db.DiagnosisCandidateEntity
import com.soapgu.clashsentinel.data.local.db.DiagnosisDao
import com.soapgu.clashsentinel.data.local.db.DiagnosisSnapshotEntity
import com.soapgu.clashsentinel.data.local.db.EventDao
import com.soapgu.clashsentinel.data.local.db.EventEntity
import com.soapgu.clashsentinel.data.local.secure.SecureConfigStore
import com.soapgu.clashsentinel.data.local.secure.SettingsStore
import com.soapgu.clashsentinel.data.network.ControllerConfigResult
import com.soapgu.clashsentinel.data.network.MihomoControllerGateway
import com.soapgu.clashsentinel.data.network.NetworkClients
import com.soapgu.clashsentinel.data.network.PhysicalNetworkHandle
import com.soapgu.clashsentinel.data.network.PhysicalNetworkProvider
import com.soapgu.clashsentinel.data.subscription.PortSampler
import com.soapgu.clashsentinel.data.subscription.SubscriptionEntryClassification
import com.soapgu.clashsentinel.data.subscription.SubscriptionFetchChannel
import com.soapgu.clashsentinel.data.subscription.SubscriptionFetchResult
import com.soapgu.clashsentinel.data.subscription.SubscriptionGateway
import com.soapgu.clashsentinel.data.subscription.SubscriptionParser
import com.soapgu.clashsentinel.domain.dns.DiscoveredIpEntry
import com.soapgu.clashsentinel.domain.dns.DnsCandidateDiscoverer
import com.soapgu.clashsentinel.domain.dns.MultiSourceDnsDiscoverer
import com.soapgu.clashsentinel.domain.model.DiagnosisCandidate
import com.soapgu.clashsentinel.domain.model.DiagnosisSkipReason
import com.soapgu.clashsentinel.domain.model.DiagnosisSnapshot
import com.soapgu.clashsentinel.domain.model.DiagnosisStatus
import com.soapgu.clashsentinel.domain.model.EventRetention
import com.soapgu.clashsentinel.domain.model.EventSeverity
import com.soapgu.clashsentinel.domain.model.SecretConfig
import com.soapgu.clashsentinel.domain.model.SentinelSettings
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

enum class DiagnosisStage(val displayName: String) {
    FETCHING_SUBSCRIPTION("拉取并校验订阅"),
    PARSING_SUBSCRIPTION("解析入口域名与抽样端口"),
    DISCOVERING_DNS("多源原生 DNS 候选发现"),
    PROBING_PORTS("并发多轮 TCP 端口探测"),
    COMPLETED("诊断完成"),
    FAILED("诊断失败"),
}

data class DiagnosisProgress(
    val stage: DiagnosisStage,
    val message: String,
    val completedProbes: Int = 0,
    val totalProbes: Int = 0,
    val fetchChannel: SubscriptionFetchChannel? = null,
    val snapshot: DiagnosisSnapshot? = null,
)

/**
 * 多视角原生 DNS 发现与严格并发 TCP 端口诊断引擎：
 * - 拉取订阅（物理直连优先，失败回退 CMFA 代理）→ 容错解析 → 端口均匀抽样；
 * - 五类 DNS 视角并发合并去重；
 * - 默认 8 并发执行 `候选 IP × 样本端口 × testRounds` 纯 TCP 探测；
 * - 严格 100% 全成功准入，按平均建连耗时排序产出推荐 IP 并持久化。
 */
class DiagnosisEngine(
    private val physicalNetworkProvider: PhysicalNetworkProvider,
    private val controllerGateway: MihomoControllerGateway,
    private val subscriptionGateway: SubscriptionGateway,
    private val subscriptionParser: SubscriptionParser,
    private val dnsDiscoverer: DnsCandidateDiscoverer,
    private val tcpPortProber: TcpPortProber,
    private val diagnosisDao: DiagnosisDao,
    private val eventDao: EventDao,
    private val settingsProvider: suspend () -> SentinelSettings,
    private val secretConfigProvider: suspend () -> SecretConfig,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    constructor(
        physicalNetworkProvider: PhysicalNetworkProvider,
        controllerGateway: MihomoControllerGateway,
        subscriptionGateway: SubscriptionGateway,
        subscriptionParser: SubscriptionParser,
        dnsDiscoverer: DnsCandidateDiscoverer,
        tcpPortProber: TcpPortProber,
        diagnosisDao: DiagnosisDao,
        eventDao: EventDao,
        settingsStore: SettingsStore,
        secureConfigStore: SecureConfigStore,
        clock: () -> Long = { System.currentTimeMillis() },
        idGenerator: () -> String = { UUID.randomUUID().toString() },
    ) : this(
        physicalNetworkProvider = physicalNetworkProvider,
        controllerGateway = controllerGateway,
        subscriptionGateway = subscriptionGateway,
        subscriptionParser = subscriptionParser,
        dnsDiscoverer = dnsDiscoverer,
        tcpPortProber = tcpPortProber,
        diagnosisDao = diagnosisDao,
        eventDao = eventDao,
        settingsProvider = { settingsStore.settingsFlow.first() },
        secretConfigProvider = { secureConfigStore.getOrInitialize() },
        clock = clock,
        idGenerator = idGenerator,
    )

    fun runDiagnosis(): Flow<DiagnosisProgress> = channelFlow {
        val settings = settingsProvider()
        val secretConfig = secretConfigProvider()

        runDiagnosisWithContext(
            settings = settings,
            secretConfig = secretConfig,
            emitProgress = { send(it) },
        )
    }

    internal suspend fun runDiagnosisWithContext(
        settings: SentinelSettings,
        secretConfig: SecretConfig,
        emitProgress: suspend (DiagnosisProgress) -> Unit,
    ): DiagnosisSnapshot? {
        emitProgress(
            DiagnosisProgress(
                stage = DiagnosisStage.FETCHING_SUBSCRIPTION,
                message = "正在拉取订阅（优先物理直连，失败回退 CMFA 代理）...",
            ),
        )

        val (proxyHost, proxyPort) = when (
            val cfg = controllerGateway.fetchRuntimeConfig(
                baseUrl = settings.controllerBaseUrl,
                secret = secretConfig.controllerSecret,
                timeoutMs = settings.requestTimeoutMs,
            )
        ) {
            is ControllerConfigResult.Success ->
                NetworkClients.DEFAULT_LOOPBACK_HOST to cfg.proxyPort
            is ControllerConfigResult.Failure -> {
                val vpnProxy = physicalNetworkProvider.getActiveVpnHttpProxy()
                if (vpnProxy != null) {
                    vpnProxy.host to vpnProxy.port
                } else {
                    NetworkClients.DEFAULT_LOOPBACK_HOST to NetworkClients.DEFAULT_CMFA_PROXY_PORT
                }
            }
        }

        val fetched = when (
            val fetchResult = subscriptionGateway.fetch(
                subscriptionUrl = secretConfig.subscriptionUrl,
                timeoutMs = settings.requestTimeoutMs.coerceAtLeast(8_000L),
                proxyPort = proxyPort,
                proxyHost = proxyHost,
            )
        ) {
            is SubscriptionFetchResult.Success -> fetchResult.subscription
            is SubscriptionFetchResult.Failure -> {
                emitProgress(
                    DiagnosisProgress(
                        stage = DiagnosisStage.FAILED,
                        message = fetchResult.message,
                    ),
                )
                appendEvent(EventSeverity.ERROR, "诊断失败：${fetchResult.message}")
                return null
            }
        }

        val channelNote = if (fetched.fallbackReason != null) {
            "${fetched.channel.displayName}（物理直连失败：${fetched.fallbackReason}）"
        } else {
            fetched.channel.displayName
        }

        emitProgress(
            DiagnosisProgress(
                stage = DiagnosisStage.PARSING_SUBSCRIPTION,
                message = "订阅已通过 $channelNote 拉取，正在解析节点与端口...",
                fetchChannel = fetched.channel,
            ),
        )

        val parsed = subscriptionParser.parse(fetched.content)
        val classification = parsed.classification
        if (classification is SubscriptionEntryClassification.Skipped) {
            val now = clock()
            val skippedSnapshot = DiagnosisSnapshot(
                id = idGenerator(),
                status = DiagnosisStatus.SKIPPED,
                generatedAtEpochMs = now,
                savedAtEpochMs = now,
                subscriptionFingerprint = fetched.sha256Fingerprint,
                domain = null,
                skipReason = classification.reason,
                detail = classification.detail,
                testedPorts = emptyList(),
                testRounds = settings.testRounds,
                candidates = emptyList(),
                recommendedIp = null,
            )
            persistSnapshot(skippedSnapshot)
            appendEvent(EventSeverity.WARNING, "诊断已跳过（${classification.reason}）：${classification.detail}")
            emitProgress(
                DiagnosisProgress(
                    stage = DiagnosisStage.COMPLETED,
                    message = classification.detail,
                    fetchChannel = fetched.channel,
                    snapshot = skippedSnapshot,
                ),
            )
            return skippedSnapshot
        }

        val testable = classification as SubscriptionEntryClassification.Testable
        val physicalNetwork = physicalNetworkProvider.getActivePhysicalNetwork()
        if (physicalNetwork == null) {
            val msg = "未检测到可用底层物理网卡（Wi-Fi / 蜂窝网络），无法绕过 VPN 执行多源诊断"
            emitProgress(
                DiagnosisProgress(
                    stage = DiagnosisStage.FAILED,
                    message = msg,
                    fetchChannel = fetched.channel,
                ),
            )
            appendEvent(EventSeverity.ERROR, "诊断失败：$msg")
            return null
        }

        val sampledPorts = PortSampler.sample(
            ports = testable.ports,
            samplePortCount = settings.samplePortCount,
            forcedSamplePort = settings.forcedSamplePort,
        )

        emitProgress(
            DiagnosisProgress(
                stage = DiagnosisStage.DISCOVERING_DNS,
                message = "入口域名 ${testable.domain}（抽样 ${sampledPorts.size} 个端口），正在并发汇总五类 DNS 视角...",
                fetchChannel = fetched.channel,
            ),
        )

        val discoveredIps = dnsDiscoverer.discover(
            network = physicalNetwork,
            domain = testable.domain,
            subscriptionDnsUpstreams = parsed.dnsUpstreams,
            controllerBaseUrl = settings.controllerBaseUrl,
            controllerSecret = secretConfig.controllerSecret,
            publicFallbackDnsEnabled = settings.publicFallbackDnsEnabled,
            timeoutMs = settings.requestTimeoutMs,
        )

        if (discoveredIps.isEmpty()) {
            val now = clock()
            val noIpv4Snapshot = DiagnosisSnapshot(
                id = idGenerator(),
                status = DiagnosisStatus.SKIPPED,
                generatedAtEpochMs = now,
                savedAtEpochMs = now,
                subscriptionFingerprint = fetched.sha256Fingerprint,
                domain = testable.domain,
                skipReason = DiagnosisSkipReason.NO_IPV4,
                detail = "五类 DNS 视角均未发现入口域名 ${testable.domain} 的有效 IPv4 记录",
                testedPorts = sampledPorts,
                testRounds = settings.testRounds,
                candidates = emptyList(),
                recommendedIp = null,
            )
            persistSnapshot(noIpv4Snapshot)
            appendEvent(EventSeverity.WARNING, noIpv4Snapshot.detail.orEmpty())
            emitProgress(
                DiagnosisProgress(
                    stage = DiagnosisStage.COMPLETED,
                    message = noIpv4Snapshot.detail.orEmpty(),
                    fetchChannel = fetched.channel,
                    snapshot = noIpv4Snapshot,
                ),
            )
            return noIpv4Snapshot
        }

        val totalProbes = discoveredIps.size * sampledPorts.size * settings.testRounds
        emitProgress(
            DiagnosisProgress(
                stage = DiagnosisStage.PROBING_PORTS,
                message = "发现 ${discoveredIps.size} 个候选 IPv4，开始执行 $totalProbes 次严格 TCP 探测...",
                completedProbes = 0,
                totalProbes = totalProbes,
                fetchChannel = fetched.channel,
            ),
        )

        val candidates = probeAllCandidates(
            network = physicalNetwork,
            discovered = discoveredIps,
            ports = sampledPorts,
            rounds = settings.testRounds,
            timeoutMs = settings.requestTimeoutMs.coerceAtMost(4_000L).toInt(),
            onProgress = { completed, total ->
                emitProgress(
                    DiagnosisProgress(
                        stage = DiagnosisStage.PROBING_PORTS,
                        message = "TCP 严格探测进行中：$completed / $total",
                        completedProbes = completed,
                        totalProbes = total,
                        fetchChannel = fetched.channel,
                    ),
                )
            },
        )

        val recommendedIp = candidates.firstOrNull { it.eligible }?.ip
        val eligibleCount = candidates.count { it.eligible }
        val now = clock()
        val detail = if (discoveredIps.size == 1) {
            "当前仅发现 1 个候选 IPv4（${discoveredIps.first().ip}），已完成 ${settings.testRounds} 轮严格端口验证"
        } else {
            "共发现 ${candidates.size} 个候选 IPv4，其中 $eligibleCount 个 100% 探测合格"
        }

        val snapshot = DiagnosisSnapshot(
            id = idGenerator(),
            status = DiagnosisStatus.TESTABLE,
            generatedAtEpochMs = now,
            savedAtEpochMs = now,
            subscriptionFingerprint = fetched.sha256Fingerprint,
            domain = testable.domain,
            skipReason = if (discoveredIps.size == 1) DiagnosisSkipReason.SINGLE_DNS_IP else null,
            detail = detail,
            testedPorts = sampledPorts,
            testRounds = settings.testRounds,
            candidates = candidates,
            recommendedIp = recommendedIp,
        )

        persistSnapshot(snapshot)
        appendEvent(
            severity = if (recommendedIp != null) EventSeverity.INFO else EventSeverity.WARNING,
            summary = "诊断完成：${testable.domain}，$detail${recommendedIp?.let { "，推荐最优 $it" } ?: "，暂无 100% 合格候选"}",
        )

        emitProgress(
            DiagnosisProgress(
                stage = DiagnosisStage.COMPLETED,
                message = detail,
                completedProbes = totalProbes,
                totalProbes = totalProbes,
                fetchChannel = fetched.channel,
                snapshot = snapshot,
            ),
        )
        return snapshot
    }

    private suspend fun probeAllCandidates(
        network: PhysicalNetworkHandle,
        discovered: List<DiscoveredIpEntry>,
        ports: List<Int>,
        rounds: Int,
        timeoutMs: Int,
        onProgress: suspend (completed: Int, total: Int) -> Unit,
    ): List<DiagnosisCandidate> = coroutineScope {
        val semaphore = Semaphore(MAX_CONCURRENCY)
        val completedCounter = AtomicInteger(0)
        val totalProbes = discovered.size * ports.size * rounds
        val reportStep = (totalProbes / 12).coerceAtLeast(1)

        val allJobs = buildList {
            for (round in 1..rounds) {
                for (entry in discovered) {
                    for (port in ports) {
                        add(
                            async {
                                semaphore.withPermit {
                                    val result = tcpPortProber.probe(network, entry.ip, port, timeoutMs)
                                    val done = completedCounter.incrementAndGet()
                                    if (done == totalProbes || done % reportStep == 0) {
                                        onProgress(done, totalProbes)
                                    }
                                    result
                                }
                            },
                        )
                    }
                }
            }
        }

        val resultsByIp = allJobs.awaitAll().groupBy { it.ip }
        val built = discovered.map { entry ->
            val ipResults = resultsByIp[entry.ip].orEmpty()
            val total = ipResults.size.coerceAtLeast(1)
            val successResults = ipResults.filter { it.success }
            val successCount = successResults.size
            val failedPorts = ipResults.filterNot { it.success }.map { it.port }.distinct().sorted()
            val eligible = successCount == total && failedPorts.isEmpty()
            val successRate = ((successCount * 1000.0) / total).roundToInt() / 10.0
            val averageMs = if (successResults.isNotEmpty()) {
                (successResults.map { it.durationMs }.average() * 10.0).roundToInt() / 10.0
            } else {
                0.0
            }
            DiagnosisCandidate(
                ip = entry.ip,
                eligible = eligible,
                success = successCount,
                total = total,
                successRate = successRate,
                averageMs = averageMs,
                failedPorts = failedPorts,
                sources = entry.sources,
                sourceLabels = entry.sourceLabels,
            )
        }

        built.sortedWith(
            compareByDescending<DiagnosisCandidate> { it.eligible }
                .thenByDescending { it.successRate }
                .thenBy { if (it.success > 0) it.averageMs else Double.MAX_VALUE }
                .thenBy { MultiSourceDnsDiscoverer.ipSortKey(it.ip) },
        )
    }

    private suspend fun persistSnapshot(snapshot: DiagnosisSnapshot) {
        val snapshotEntity = DiagnosisSnapshotEntity.fromDomain(snapshot)
        val candidateEntities = snapshot.candidates.mapIndexed { index, candidate ->
            DiagnosisCandidateEntity.fromDomain(
                diagnosisId = snapshot.id,
                rankOrder = index,
                model = candidate,
            )
        }
        diagnosisDao.replaceLatest(snapshotEntity, candidateEntities)
    }

    private suspend fun appendEvent(severity: EventSeverity, summary: String) {
        eventDao.appendAndPrune(
            EventEntity(
                type = "diagnosis",
                severity = severity,
                retention = EventRetention.ORDINARY,
                summary = summary,
                detailsJson = null,
                taskId = null,
                occurredAtEpochMs = clock(),
            ),
        )
    }

    companion object {
        const val MAX_CONCURRENCY = 8
    }
}
