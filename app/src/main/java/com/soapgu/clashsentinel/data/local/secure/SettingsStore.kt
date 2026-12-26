package com.soapgu.clashsentinel.data.local.secure

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.soapgu.clashsentinel.domain.model.ScreenOffPolicy
import com.soapgu.clashsentinel.domain.model.SentinelSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sentinel_settings",
)

class SettingsStore(
    private val context: Context,
) {
    private val checkIntervalMsKey = longPreferencesKey("check_interval_ms")
    private val requestTimeoutMsKey = longPreferencesKey("request_timeout_ms")
    private val entryFailureThresholdKey = intPreferencesKey("entry_failure_threshold")
    private val autoSwitchCooldownMsKey = longPreferencesKey("auto_switch_cooldown_ms")
    private val monitoringEnabledKey = booleanPreferencesKey("monitoring_enabled")
    private val autoSwitchEnabledKey = booleanPreferencesKey("auto_switch_enabled")
    private val networkChangeTriggerEnabledKey = booleanPreferencesKey("network_change_trigger_enabled")
    private val screenOffPolicyKey = stringPreferencesKey("screen_off_policy")
    private val samplePortCountKey = intPreferencesKey("sample_port_count")
    private val testRoundsKey = intPreferencesKey("test_rounds")
    private val forcedSamplePortKey = intPreferencesKey("forced_sample_port")
    private val publicFallbackDnsEnabledKey = booleanPreferencesKey("public_fallback_dns_enabled")
    private val controllerBaseUrlKey = stringPreferencesKey("controller_base_url")
    private val localGatewayPortKey = intPreferencesKey("local_gateway_port")
    private val updatedAtEpochMsKey = longPreferencesKey("updated_at_epoch_ms")

    val settingsFlow: Flow<SentinelSettings> = context.settingsDataStore.data.map { prefs ->
        val rawForcedPort = prefs[forcedSamplePortKey]
        SentinelSettings(
            checkIntervalMs = prefs[checkIntervalMsKey] ?: SentinelSettings.DEFAULT_CHECK_INTERVAL_MS,
            requestTimeoutMs = prefs[requestTimeoutMsKey] ?: SentinelSettings.DEFAULT_REQUEST_TIMEOUT_MS,
            entryFailureThreshold = prefs[entryFailureThresholdKey]
                ?: SentinelSettings.DEFAULT_ENTRY_FAILURE_THRESHOLD,
            autoSwitchCooldownMs = prefs[autoSwitchCooldownMsKey]
                ?: SentinelSettings.DEFAULT_AUTO_SWITCH_COOLDOWN_MS,
            monitoringEnabled = prefs[monitoringEnabledKey] ?: false,
            autoSwitchEnabled = prefs[autoSwitchEnabledKey] ?: false,
            networkChangeTriggerEnabled = prefs[networkChangeTriggerEnabledKey] ?: true,
            screenOffPolicy = prefs[screenOffPolicyKey]
                ?.let { runCatching { ScreenOffPolicy.valueOf(it) }.getOrNull() }
                ?: ScreenOffPolicy.REDUCE_FREQUENCY,
            samplePortCount = prefs[samplePortCountKey] ?: SentinelSettings.DEFAULT_SAMPLE_PORT_COUNT,
            testRounds = prefs[testRoundsKey] ?: SentinelSettings.DEFAULT_TEST_ROUNDS,
            forcedSamplePort = when {
                rawForcedPort == null -> SentinelSettings.DEFAULT_FORCED_SAMPLE_PORT
                rawForcedPort <= 0 -> null
                else -> rawForcedPort
            },
            publicFallbackDnsEnabled = prefs[publicFallbackDnsEnabledKey] ?: true,
            controllerBaseUrl = prefs[controllerBaseUrlKey]
                ?: SentinelSettings.DEFAULT_CONTROLLER_BASE_URL,
            localGatewayPort = prefs[localGatewayPortKey]
                ?: SentinelSettings.DEFAULT_LOCAL_GATEWAY_PORT,
            updatedAtEpochMs = prefs[updatedAtEpochMsKey] ?: 0L,
        )
    }

    suspend fun save(settings: SentinelSettings) {
        context.settingsDataStore.edit { prefs ->
            prefs[checkIntervalMsKey] = settings.checkIntervalMs
            prefs[requestTimeoutMsKey] = settings.requestTimeoutMs
            prefs[entryFailureThresholdKey] = settings.entryFailureThreshold
            prefs[autoSwitchCooldownMsKey] = settings.autoSwitchCooldownMs
            prefs[monitoringEnabledKey] = settings.monitoringEnabled
            prefs[autoSwitchEnabledKey] = settings.autoSwitchEnabled
            prefs[networkChangeTriggerEnabledKey] = settings.networkChangeTriggerEnabled
            prefs[screenOffPolicyKey] = settings.screenOffPolicy.name
            prefs[samplePortCountKey] = settings.samplePortCount
            prefs[testRoundsKey] = settings.testRounds
            prefs[forcedSamplePortKey] = settings.forcedSamplePort ?: 0
            prefs[publicFallbackDnsEnabledKey] = settings.publicFallbackDnsEnabled
            prefs[controllerBaseUrlKey] = settings.controllerBaseUrl
            prefs[localGatewayPortKey] = settings.localGatewayPort
            prefs[updatedAtEpochMsKey] = settings.updatedAtEpochMs
        }
    }
}
