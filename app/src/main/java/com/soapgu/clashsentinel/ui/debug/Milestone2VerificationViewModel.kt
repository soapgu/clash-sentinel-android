package com.soapgu.clashsentinel.ui.debug

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soapgu.clashsentinel.data.local.db.DiagnosisDao
import com.soapgu.clashsentinel.data.local.db.EventDao
import com.soapgu.clashsentinel.data.local.db.HealthDao
import com.soapgu.clashsentinel.data.local.db.SiteDao
import com.soapgu.clashsentinel.data.local.secure.SecureConfigStore
import com.soapgu.clashsentinel.data.local.secure.SettingsStore
import com.soapgu.clashsentinel.data.network.PhysicalNetworkProvider
import com.soapgu.clashsentinel.data.network.PhysicalTransportType
import com.soapgu.clashsentinel.domain.diagnosis.DiagnosisEngine
import com.soapgu.clashsentinel.domain.diagnosis.DiagnosisProgress
import com.soapgu.clashsentinel.domain.diagnosis.DiagnosisStage
import com.soapgu.clashsentinel.domain.health.HealthCheckEngine
import com.soapgu.clashsentinel.domain.model.DiagnosisSnapshot
import com.soapgu.clashsentinel.domain.model.EventRecord
import com.soapgu.clashsentinel.domain.model.HealthSnapshot
import com.soapgu.clashsentinel.domain.model.SecretConfig
import com.soapgu.clashsentinel.domain.model.SentinelSettings
import com.soapgu.clashsentinel.domain.model.SiteResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class Milestone2UiState(
    val physicalTransport: PhysicalTransportType = PhysicalTransportType.NONE,
    val physicalInterfaceName: String? = null,
    val physicalDnsServers: List<String> = emptyList(),
    val effectiveProxyAddress: String? = null,
    val healthSnapshot: HealthSnapshot? = null,
    val sites: List<SiteResult> = emptyList(),
    val latestDiagnosis: DiagnosisSnapshot? = null,
    val diagnosisProgress: DiagnosisProgress? = null,
    val events: List<EventRecord> = emptyList(),
    val settings: SentinelSettings = SentinelSettings(),
    val secretConfig: SecretConfig = SecretConfig(),
    val isHealthRunning: Boolean = false,
    val isDiagnosisRunning: Boolean = false,
    val feedbackMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class Milestone2VerificationViewModel @Inject constructor(
    private val physicalNetworkProvider: PhysicalNetworkProvider,
    private val healthCheckEngine: HealthCheckEngine,
    private val diagnosisEngine: DiagnosisEngine,
    private val settingsStore: SettingsStore,
    private val secureConfigStore: SecureConfigStore,
    healthDao: HealthDao,
    siteDao: SiteDao,
    diagnosisDao: DiagnosisDao,
    eventDao: EventDao,
) : ViewModel() {

    private val isHealthRunning = MutableStateFlow(false)
    private val isDiagnosisRunning = MutableStateFlow(false)
    private val diagnosisProgress = MutableStateFlow<DiagnosisProgress?>(null)
    private val feedbackMessage = MutableStateFlow<String?>(null)
    private val physicalStatus = MutableStateFlow(readPhysicalStatus())
    private val effectiveProxyAddress = MutableStateFlow<String?>(null)

    private val latestDiagnosisFlow = diagnosisDao.observeLatestSnapshot().flatMapLatest { entity ->
        if (entity == null) {
            flowOf(null)
        } else {
            diagnosisDao.observeCandidates(entity.id).map { candidates ->
                entity.toDomain(candidates.map { it.toDomain() })
            }
        }
    }

    private val persistedStateFlow = combine(
        healthDao.observeSnapshot().map { it?.toDomain() },
        siteDao.observeSnapshots().map { list -> list.map { it.toDomain() } },
        latestDiagnosisFlow,
        eventDao.observeRecent(50).map { list -> list.map { it.toDomain() } },
        settingsStore.settingsFlow,
    ) { health, sites, diagnosis, events, settings ->
        PersistedData(health, sites, diagnosis, events, settings)
    }

    private val runtimeStateFlow = combine(
        physicalStatus,
        effectiveProxyAddress,
        isHealthRunning,
        isDiagnosisRunning,
        diagnosisProgress,
    ) { physical, proxyAddress, healthBusy, diagBusy, progress ->
        RuntimeData(physical, proxyAddress, healthBusy, diagBusy, progress)
    }

    val uiState: StateFlow<Milestone2UiState> = combine(
        persistedStateFlow,
        runtimeStateFlow,
        secureConfigStore.configFlow,
        feedbackMessage,
    ) { persisted, runtime, secret, message ->
        Milestone2UiState(
            physicalTransport = runtime.physical.transport,
            physicalInterfaceName = runtime.physical.interfaceName,
            physicalDnsServers = runtime.physical.dnsServers,
            effectiveProxyAddress = runtime.proxyAddress,
            healthSnapshot = persisted.health,
            sites = persisted.sites,
            latestDiagnosis = persisted.diagnosis,
            diagnosisProgress = runtime.progress,
            events = persisted.events,
            settings = persisted.settings,
            secretConfig = secret,
            isHealthRunning = runtime.healthBusy,
            isDiagnosisRunning = runtime.diagBusy,
            feedbackMessage = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = Milestone2UiState(),
    )

    fun refreshPhysicalNetwork() {
        physicalStatus.value = readPhysicalStatus()
    }

    fun runHealthCheck() {
        if (isHealthRunning.value) return
        viewModelScope.launch {
            isHealthRunning.value = true
            feedbackMessage.value = null
            physicalStatus.value = readPhysicalStatus()
            try {
                val report = healthCheckEngine.runCheck()
                effectiveProxyAddress.value = "${report.effectiveProxyHost}:${report.effectiveProxyPort}"
                physicalStatus.value = PhysicalStatus(
                    transport = report.physicalTransport,
                    interfaceName = report.physicalInterfaceName,
                    dnsServers = physicalStatus.value.dnsServers,
                )
                feedbackMessage.value = "四层健康检测完成：${report.snapshot.status}"
            } catch (e: Exception) {
                feedbackMessage.value = "健康检测异常：${e.message ?: e::class.java.simpleName}"
            } finally {
                isHealthRunning.value = false
            }
        }
    }

    fun runDiagnosis() {
        if (isDiagnosisRunning.value) return
        viewModelScope.launch {
            isDiagnosisRunning.value = true
            feedbackMessage.value = null
            physicalStatus.value = readPhysicalStatus()
            try {
                diagnosisEngine.runDiagnosis().collect { progress ->
                    diagnosisProgress.value = progress
                    if (progress.stage == DiagnosisStage.COMPLETED || progress.stage == DiagnosisStage.FAILED) {
                        feedbackMessage.value = progress.message
                    }
                }
            } catch (e: Exception) {
                feedbackMessage.value = "诊断异常：${e.message ?: e::class.java.simpleName}"
            } finally {
                isDiagnosisRunning.value = false
            }
        }
    }

    fun saveConnectionConfig(
        subscriptionUrl: String,
        controllerBaseUrl: String,
        controllerSecret: String,
    ) {
        viewModelScope.launch {
            val trimmedBase = controllerBaseUrl.trim()
            if (!trimmedBase.startsWith("http://127.0.0.1:") &&
                !trimmedBase.startsWith("http://localhost:")
            ) {
                feedbackMessage.value = "CMFA 控制地址必须为本机回环地址（如 http://127.0.0.1:9090）"
                return@launch
            }
            try {
                secureConfigStore.updateSubscriptionUrl(subscriptionUrl)
                secureConfigStore.updateControllerSecret(controllerSecret)
                val current = settingsStore.settingsFlow.first()
                settingsStore.save(
                    current.copy(
                        controllerBaseUrl = trimmedBase,
                        updatedAtEpochMs = System.currentTimeMillis(),
                    ),
                )
                feedbackMessage.value = "配置已加密保存（订阅 URL 与控制密钥由 Android Keystore 加密存储）"
            } catch (e: Exception) {
                feedbackMessage.value = "保存配置失败：${e.message ?: e::class.java.simpleName}"
            }
        }
    }

    private fun readPhysicalStatus(): PhysicalStatus {
        val active = physicalNetworkProvider.getActivePhysicalNetwork()
        return if (active == null) {
            PhysicalStatus(PhysicalTransportType.NONE, null, emptyList())
        } else {
            PhysicalStatus(active.transportType, active.interfaceName, active.dnsServers)
        }
    }

    private data class PhysicalStatus(
        val transport: PhysicalTransportType,
        val interfaceName: String?,
        val dnsServers: List<String>,
    )

    private data class PersistedData(
        val health: HealthSnapshot?,
        val sites: List<SiteResult>,
        val diagnosis: DiagnosisSnapshot?,
        val events: List<EventRecord>,
        val settings: SentinelSettings,
    )

    private data class RuntimeData(
        val physical: PhysicalStatus,
        val proxyAddress: String?,
        val healthBusy: Boolean,
        val diagBusy: Boolean,
        val progress: DiagnosisProgress?,
    )
}
