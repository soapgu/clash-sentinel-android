package com.soapgu.clashsentinel.ui.diagnosis

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soapgu.clashsentinel.data.local.db.DiagnosisDao
import com.soapgu.clashsentinel.data.local.db.HealthDao
import com.soapgu.clashsentinel.data.local.secure.SecureConfigStore
import com.soapgu.clashsentinel.domain.diagnosis.DiagnosisEngine
import com.soapgu.clashsentinel.domain.diagnosis.DiagnosisProgress
import com.soapgu.clashsentinel.domain.diagnosis.DiagnosisStage
import com.soapgu.clashsentinel.domain.model.DiagnosisSnapshot
import com.soapgu.clashsentinel.domain.model.EntryLockState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DiagnosisUiState(
    val latestDiagnosis: DiagnosisSnapshot? = null,
    val lockState: EntryLockState = EntryLockState.Unlocked,
    val hasSubscriptionConfigured: Boolean = false,
    val isRunning: Boolean = false,
    val progress: DiagnosisProgress? = null,
    val nowEpochMs: Long = System.currentTimeMillis(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DiagnosisViewModel @Inject constructor(
    private val diagnosisEngine: DiagnosisEngine,
    diagnosisDao: DiagnosisDao,
    healthDao: HealthDao,
    secureConfigStore: SecureConfigStore,
) : ViewModel() {

    private val isRunning = MutableStateFlow(false)
    private val progress = MutableStateFlow<DiagnosisProgress?>(null)
    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private val clockTickerFlow = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(FRESHNESS_TICK_MS)
        }
    }

    private val latestDiagnosisFlow = diagnosisDao.observeLatestSnapshot().flatMapLatest { entity ->
        if (entity == null) {
            flowOf(null)
        } else {
            diagnosisDao.observeCandidates(entity.id).map { candidates ->
                entity.toDomain(candidates.map { it.toDomain() })
            }
        }
    }

    private val persistedFlow = combine(
        latestDiagnosisFlow,
        healthDao.observeSnapshot().map { it?.toDomain()?.lockState ?: EntryLockState.Unlocked },
        secureConfigStore.configFlow.map { it.subscriptionUrl.isNotBlank() },
    ) { diagnosis, lockState, hasSub ->
        Triple(diagnosis, lockState, hasSub)
    }

    val uiState: StateFlow<DiagnosisUiState> = combine(
        persistedFlow,
        isRunning,
        progress,
        clockTickerFlow,
    ) { (diagnosis, lockState, hasSub), running, currentProgress, now ->
        DiagnosisUiState(
            latestDiagnosis = diagnosis,
            lockState = lockState,
            hasSubscriptionConfigured = hasSub,
            isRunning = running,
            progress = currentProgress,
            nowEpochMs = now,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DiagnosisUiState(),
    )

    fun runDiagnosis() {
        if (isRunning.value) return
        viewModelScope.launch {
            isRunning.value = true
            try {
                diagnosisEngine.runDiagnosis().collect { step ->
                    progress.value = step
                    if (step.stage == DiagnosisStage.COMPLETED || step.stage == DiagnosisStage.FAILED) {
                        _snackbarMessages.tryEmit(step.message)
                    }
                }
            } catch (e: Exception) {
                _snackbarMessages.tryEmit("诊断异常：${e.message ?: e::class.java.simpleName}")
            } finally {
                isRunning.value = false
            }
        }
    }

    companion object {
        private const val FRESHNESS_TICK_MS = 15_000L
    }
}
