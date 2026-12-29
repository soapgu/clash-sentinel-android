package com.soapgu.clashsentinel.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soapgu.clashsentinel.data.local.db.HealthDao
import com.soapgu.clashsentinel.data.local.db.SiteDao
import com.soapgu.clashsentinel.data.local.secure.SecureConfigStore
import com.soapgu.clashsentinel.data.local.secure.SettingsStore
import com.soapgu.clashsentinel.data.network.PhysicalNetworkProvider
import com.soapgu.clashsentinel.data.network.PhysicalTransportType
import com.soapgu.clashsentinel.domain.health.HealthCheckEngine
import com.soapgu.clashsentinel.domain.model.HealthSnapshot
import com.soapgu.clashsentinel.domain.model.SentinelSettings
import com.soapgu.clashsentinel.domain.model.SiteResult
import com.soapgu.clashsentinel.domain.model.SiteTarget
import com.soapgu.clashsentinel.ui.format.SentinelFormatters
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DashboardUiState(
    val physicalTransport: PhysicalTransportType = PhysicalTransportType.NONE,
    val physicalInterfaceName: String? = null,
    val physicalDnsServers: List<String> = emptyList(),
    val effectiveProxyAddress: String? = null,
    val healthSnapshot: HealthSnapshot? = null,
    val sitesByTarget: Map<SiteTarget, SiteResult> = emptyMap(),
    val settings: SentinelSettings = SentinelSettings(),
    val hasSubscriptionConfigured: Boolean = false,
    val isHealthRunning: Boolean = false,
    val nowEpochMs: Long = System.currentTimeMillis(),
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val physicalNetworkProvider: PhysicalNetworkProvider,
    private val healthCheckEngine: HealthCheckEngine,
    healthDao: HealthDao,
    siteDao: SiteDao,
    settingsStore: SettingsStore,
    secureConfigStore: SecureConfigStore,
) : ViewModel() {

    private val isHealthRunning = MutableStateFlow(false)
    private val physicalStatus = MutableStateFlow(readPhysicalStatus())
    private val effectiveProxyAddress = MutableStateFlow<String?>(null)
    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private val clockTickerFlow = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(FRESHNESS_TICK_MS)
        }
    }

    private val persistedFlow = combine(
        healthDao.observeSnapshot().map { it?.toDomain() },
        siteDao.observeSnapshots().map { list -> list.associate { it.toDomain().target to it.toDomain() } },
        settingsStore.settingsFlow,
        secureConfigStore.configFlow.map { it.subscriptionUrl.isNotBlank() },
    ) { health, sites, settings, hasSub ->
        PersistedDashboardData(health, sites, settings, hasSub)
    }

    val uiState: StateFlow<DashboardUiState> = combine(
        persistedFlow,
        physicalStatus,
        effectiveProxyAddress,
        isHealthRunning,
        clockTickerFlow,
    ) { persisted, physical, proxyAddress, running, now ->
        DashboardUiState(
            physicalTransport = physical.transport,
            physicalInterfaceName = physical.interfaceName,
            physicalDnsServers = physical.dnsServers,
            effectiveProxyAddress = proxyAddress,
            healthSnapshot = persisted.health,
            sitesByTarget = persisted.sites,
            settings = persisted.settings,
            hasSubscriptionConfigured = persisted.hasSubscription,
            isHealthRunning = running,
            nowEpochMs = now,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState(),
    )

    fun refreshPhysicalNetwork() {
        val status = readPhysicalStatus()
        physicalStatus.value = status
        val iface = status.interfaceName?.let { " ($it)" }.orEmpty()
        _snackbarMessages.tryEmit("已刷新物理通道：${status.transport.displayName}$iface")
    }

    fun runHealthCheck() {
        if (isHealthRunning.value) return
        viewModelScope.launch {
            isHealthRunning.value = true
            physicalStatus.value = readPhysicalStatus()
            try {
                val report = healthCheckEngine.runCheck()
                effectiveProxyAddress.value = "${report.effectiveProxyHost}:${report.effectiveProxyPort}"
                physicalStatus.value = physicalStatus.value.copy(
                    transport = report.physicalTransport,
                    interfaceName = report.physicalInterfaceName,
                )
                val label = SentinelFormatters.healthLabel(report.snapshot.status)
                _snackbarMessages.tryEmit("健康检测完成：$label")
            } catch (e: Exception) {
                _snackbarMessages.tryEmit("健康检测异常：${e.message ?: e::class.java.simpleName}")
            } finally {
                isHealthRunning.value = false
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

    private data class PersistedDashboardData(
        val health: HealthSnapshot?,
        val sites: Map<SiteTarget, SiteResult>,
        val settings: SentinelSettings,
        val hasSubscription: Boolean,
    )

    companion object {
        private const val FRESHNESS_TICK_MS = 15_000L
    }
}
