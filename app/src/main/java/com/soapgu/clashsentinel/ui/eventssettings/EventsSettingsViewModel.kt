package com.soapgu.clashsentinel.ui.eventssettings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soapgu.clashsentinel.data.local.db.EventDao
import com.soapgu.clashsentinel.data.local.db.EventEntity
import com.soapgu.clashsentinel.data.local.secure.SecureConfigStore
import com.soapgu.clashsentinel.data.local.secure.SettingsStore
import com.soapgu.clashsentinel.domain.model.EventRecord
import com.soapgu.clashsentinel.domain.model.EventRetention
import com.soapgu.clashsentinel.domain.model.EventSeverity
import com.soapgu.clashsentinel.domain.model.SecretConfig
import com.soapgu.clashsentinel.domain.model.SentinelSettings
import com.soapgu.clashsentinel.ui.format.SettingsField
import com.soapgu.clashsentinel.ui.format.SettingsFormState
import com.soapgu.clashsentinel.ui.format.SettingsFormValidator
import com.soapgu.clashsentinel.ui.format.SettingsValidationResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class EventSeverityFilter(val label: String) {
    ALL("全部"),
    WARNING_AND_ABOVE("警告及以上"),
    ERROR_AND_CRITICAL("错误与严重"),
}

data class EventsSettingsUiState(
    val events: List<EventRecord> = emptyList(),
    val filteredEvents: List<EventRecord> = emptyList(),
    val severityFilter: EventSeverityFilter = EventSeverityFilter.ALL,
    val form: SettingsFormState = SettingsFormState(),
    val fieldErrors: Map<SettingsField, String> = emptyMap(),
    val hasUnsavedChanges: Boolean = false,
    val isSaving: Boolean = false,
)

@HiltViewModel
class EventsSettingsViewModel @Inject constructor(
    private val settingsStore: SettingsStore,
    private val secureConfigStore: SecureConfigStore,
    private val eventDao: EventDao,
) : ViewModel() {

    private val severityFilter = MutableStateFlow(EventSeverityFilter.ALL)
    private val formDraft = MutableStateFlow(SettingsFormState())
    private val fieldErrors = MutableStateFlow<Map<SettingsField, String>>(emptyMap())
    private val isSaving = MutableStateFlow(false)
    private var baselineForm = SettingsFormState()
    private var formInitialized = false

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    init {
        viewModelScope.launch {
            combine(
                settingsStore.settingsFlow,
                secureConfigStore.configFlow,
            ) { settings, secret ->
                SettingsFormState.from(settings, secret)
            }.collect { loaded ->
                val wasDirty = formInitialized && formDraft.value != baselineForm
                baselineForm = loaded
                if (!formInitialized || !wasDirty) {
                    formDraft.value = loaded
                    formInitialized = true
                }
            }
        }
    }

    val uiState: StateFlow<EventsSettingsUiState> = combine(
        eventDao.observeRecent(100).map { list -> list.map { it.toDomain() } },
        severityFilter,
        formDraft,
        fieldErrors,
        isSaving,
    ) { events, filter, form, errors, saving ->
        val filtered = when (filter) {
            EventSeverityFilter.ALL -> events
            EventSeverityFilter.WARNING_AND_ABOVE -> events.filter {
                it.severity == EventSeverity.WARNING ||
                    it.severity == EventSeverity.ERROR ||
                    it.severity == EventSeverity.CRITICAL
            }
            EventSeverityFilter.ERROR_AND_CRITICAL -> events.filter {
                it.severity == EventSeverity.ERROR || it.severity == EventSeverity.CRITICAL
            }
        }
        EventsSettingsUiState(
            events = events,
            filteredEvents = filtered,
            severityFilter = filter,
            form = form,
            fieldErrors = errors,
            hasUnsavedChanges = formInitialized && form != baselineForm,
            isSaving = saving,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = EventsSettingsUiState(),
    )

    fun setSeverityFilter(filter: EventSeverityFilter) {
        severityFilter.value = filter
    }

    fun updateForm(transform: (SettingsFormState) -> SettingsFormState) {
        formDraft.update(transform)
        if (fieldErrors.value.isNotEmpty()) {
            fieldErrors.value = emptyMap()
        }
    }

    fun resetDefaultParameters() {
        val defaults = SentinelSettings()
        formDraft.update { current ->
            current.copy(
                checkIntervalSeconds = (defaults.checkIntervalMs / 1_000L).toString(),
                requestTimeoutMs = defaults.requestTimeoutMs.toString(),
                entryFailureThreshold = defaults.entryFailureThreshold.toString(),
                samplePortCount = defaults.samplePortCount.toString(),
                testRounds = defaults.testRounds.toString(),
                forcedSamplePort = defaults.forcedSamplePort?.toString().orEmpty(),
                publicFallbackDnsEnabled = defaults.publicFallbackDnsEnabled,
            )
        }
        fieldErrors.value = emptyMap()
        _snackbarMessages.tryEmit("已填入默认检测与诊断参数，点击「保存设置」后生效")
    }

    fun saveSettings() {
        if (isSaving.value) return
        viewModelScope.launch {
            isSaving.value = true
            try {
                val currentSettings = settingsStore.settingsFlow.first()
                when (val result = SettingsFormValidator.validate(formDraft.value, currentSettings)) {
                    is SettingsValidationResult.Invalid -> {
                        fieldErrors.value = result.fieldErrors
                        _snackbarMessages.tryEmit("请修正标红字段后再保存")
                    }
                    is SettingsValidationResult.Valid -> {
                        fieldErrors.value = emptyMap()
                        secureConfigStore.updateSubscriptionUrl(result.subscriptionUrl)
                        secureConfigStore.updateControllerSecret(result.controllerSecret)
                        settingsStore.save(result.settings)
                        val persistedForm = SettingsFormState.from(
                            settings = result.settings,
                            secretConfig = SecretConfig(
                                subscriptionUrl = result.subscriptionUrl,
                                controllerSecret = result.controllerSecret,
                            ),
                        )
                        baselineForm = persistedForm
                        formDraft.value = persistedForm

                        eventDao.appendAndPrune(
                            EventEntity(
                                type = "settings_updated",
                                severity = EventSeverity.INFO,
                                retention = EventRetention.ORDINARY,
                                summary = "已更新连接与监测参数（周期 ${result.settings.checkIntervalMs / 1_000L}s，抽样 ${result.settings.samplePortCount} 端口 × ${result.settings.testRounds} 轮）",
                                detailsJson = null,
                                taskId = null,
                                occurredAtEpochMs = System.currentTimeMillis(),
                            ),
                        )
                        _snackbarMessages.tryEmit("设置已保存（订阅 URL 与控制密钥已由 Keystore 加密存储）")
                    }
                }
            } catch (e: Exception) {
                _snackbarMessages.tryEmit("保存失败：${e.message ?: e::class.java.simpleName}")
            } finally {
                isSaving.value = false
            }
        }
    }
}
