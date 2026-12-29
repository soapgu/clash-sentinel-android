package com.soapgu.clashsentinel.ui.format

import com.soapgu.clashsentinel.domain.model.SecretConfig
import com.soapgu.clashsentinel.domain.model.SentinelSettings
import java.net.URI

data class SettingsFormState(
    val subscriptionUrl: String = "",
    val controllerBaseUrl: String = SentinelSettings.DEFAULT_CONTROLLER_BASE_URL,
    val controllerSecret: String = "",
    val checkIntervalSeconds: String = (SentinelSettings.DEFAULT_CHECK_INTERVAL_MS / 1_000L).toString(),
    val requestTimeoutMs: String = SentinelSettings.DEFAULT_REQUEST_TIMEOUT_MS.toString(),
    val entryFailureThreshold: String = SentinelSettings.DEFAULT_ENTRY_FAILURE_THRESHOLD.toString(),
    val samplePortCount: String = SentinelSettings.DEFAULT_SAMPLE_PORT_COUNT.toString(),
    val testRounds: String = SentinelSettings.DEFAULT_TEST_ROUNDS.toString(),
    val forcedSamplePort: String = SentinelSettings.DEFAULT_FORCED_SAMPLE_PORT.toString(),
    val publicFallbackDnsEnabled: Boolean = true,
) {
    companion object {
        fun from(settings: SentinelSettings, secretConfig: SecretConfig): SettingsFormState =
            SettingsFormState(
                subscriptionUrl = secretConfig.subscriptionUrl,
                controllerBaseUrl = settings.controllerBaseUrl,
                controllerSecret = secretConfig.controllerSecret,
                checkIntervalSeconds = (settings.checkIntervalMs / 1_000L).toString(),
                requestTimeoutMs = settings.requestTimeoutMs.toString(),
                entryFailureThreshold = settings.entryFailureThreshold.toString(),
                samplePortCount = settings.samplePortCount.toString(),
                testRounds = settings.testRounds.toString(),
                forcedSamplePort = settings.forcedSamplePort?.toString().orEmpty(),
                publicFallbackDnsEnabled = settings.publicFallbackDnsEnabled,
            )
    }
}

enum class SettingsField {
    SUBSCRIPTION_URL,
    CONTROLLER_BASE_URL,
    CHECK_INTERVAL_SECONDS,
    REQUEST_TIMEOUT_MS,
    ENTRY_FAILURE_THRESHOLD,
    SAMPLE_PORT_COUNT,
    TEST_ROUNDS,
    FORCED_SAMPLE_PORT,
}

sealed interface SettingsValidationResult {
    data class Valid(
        val settings: SentinelSettings,
        val subscriptionUrl: String,
        val controllerSecret: String,
    ) : SettingsValidationResult

    data class Invalid(
        val fieldErrors: Map<SettingsField, String>,
    ) : SettingsValidationResult
}

object SettingsFormValidator {

    fun validate(
        form: SettingsFormState,
        currentSettings: SentinelSettings,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): SettingsValidationResult {
        val errors = linkedMapOf<SettingsField, String>()

        val subUrl = form.subscriptionUrl.trim()
        if (subUrl.isNotEmpty() && !isValidHttpUrl(subUrl)) {
            errors[SettingsField.SUBSCRIPTION_URL] = "订阅链接必须是合法的 http:// 或 https:// 地址"
        }

        val controllerUrl = form.controllerBaseUrl.trim()
        if (!isValidLoopbackControllerUrl(controllerUrl)) {
            errors[SettingsField.CONTROLLER_BASE_URL] =
                "控制地址仅支持本机回环（如 http://127.0.0.1:9090）"
        }

        val checkIntervalSec = form.checkIntervalSeconds.trim().toLongOrNull()
        if (checkIntervalSec == null || checkIntervalSec !in 1L..86_400L) {
            errors[SettingsField.CHECK_INTERVAL_SECONDS] = "检测周期必须在 1～86400 秒之间"
        }

        val requestTimeoutMs = form.requestTimeoutMs.trim().toLongOrNull()
        if (requestTimeoutMs == null || requestTimeoutMs !in 500L..60_000L) {
            errors[SettingsField.REQUEST_TIMEOUT_MS] = "请求超时必须在 500～60000 毫秒之间"
        }

        val failureThreshold = form.entryFailureThreshold.trim().toIntOrNull()
        if (failureThreshold == null || failureThreshold !in 1..100) {
            errors[SettingsField.ENTRY_FAILURE_THRESHOLD] = "连续失败阈值必须在 1～100 之间"
        }

        val samplePortCount = form.samplePortCount.trim().toIntOrNull()
        if (samplePortCount == null || samplePortCount !in 1..64) {
            errors[SettingsField.SAMPLE_PORT_COUNT] = "抽样端口数必须在 1～64 之间"
        }

        val testRounds = form.testRounds.trim().toIntOrNull()
        if (testRounds == null || testRounds !in 1..20) {
            errors[SettingsField.TEST_ROUNDS] = "探测轮次必须在 1～20 之间"
        }

        val forcedPortText = form.forcedSamplePort.trim()
        val forcedPort: Int? = if (forcedPortText.isEmpty()) {
            null
        } else {
            val parsed = forcedPortText.toIntOrNull()
            if (parsed == null || parsed !in 1..65535) {
                errors[SettingsField.FORCED_SAMPLE_PORT] = "强制端口留空或填写 1～65535 的整数"
                null
            } else {
                parsed
            }
        }

        if (errors.isNotEmpty()) {
            return SettingsValidationResult.Invalid(errors)
        }

        val nextSettings = currentSettings.copy(
            checkIntervalMs = checkIntervalSec!! * 1_000L,
            requestTimeoutMs = requestTimeoutMs!!,
            entryFailureThreshold = failureThreshold!!,
            samplePortCount = samplePortCount!!,
            testRounds = testRounds!!,
            forcedSamplePort = forcedPort,
            publicFallbackDnsEnabled = form.publicFallbackDnsEnabled,
            controllerBaseUrl = controllerUrl,
            updatedAtEpochMs = nowEpochMs,
        )

        return SettingsValidationResult.Valid(
            settings = nextSettings,
            subscriptionUrl = subUrl,
            controllerSecret = form.controllerSecret.trim(),
        )
    }

    private fun isValidHttpUrl(raw: String): Boolean {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    }

    private fun isValidLoopbackControllerUrl(raw: String): Boolean {
        if (!raw.startsWith("http://127.0.0.1:") && !raw.startsWith("http://localhost:")) {
            return false
        }
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        return uri.port in 1..65535
    }
}
