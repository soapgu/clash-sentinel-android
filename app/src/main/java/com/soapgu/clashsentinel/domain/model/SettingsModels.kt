package com.soapgu.clashsentinel.domain.model

enum class ScreenOffPolicy {
    KEEP_NORMAL,
    REDUCE_FREQUENCY,
    PAUSE_UNTIL_WAKE,
}

/**
 * 普通非敏感监测与切换策略，保存在 Jetpack DataStore。
 */
data class SentinelSettings(
    val checkIntervalMs: Long = DEFAULT_CHECK_INTERVAL_MS,
    val requestTimeoutMs: Long = DEFAULT_REQUEST_TIMEOUT_MS,
    val entryFailureThreshold: Int = DEFAULT_ENTRY_FAILURE_THRESHOLD,
    val autoSwitchCooldownMs: Long = DEFAULT_AUTO_SWITCH_COOLDOWN_MS,
    val monitoringEnabled: Boolean = false,
    val autoSwitchEnabled: Boolean = false,
    val networkChangeTriggerEnabled: Boolean = true,
    val screenOffPolicy: ScreenOffPolicy = ScreenOffPolicy.REDUCE_FREQUENCY,
    val samplePortCount: Int = DEFAULT_SAMPLE_PORT_COUNT,
    val testRounds: Int = DEFAULT_TEST_ROUNDS,
    val forcedSamplePort: Int? = DEFAULT_FORCED_SAMPLE_PORT,
    val publicFallbackDnsEnabled: Boolean = true,
    val controllerBaseUrl: String = DEFAULT_CONTROLLER_BASE_URL,
    val localGatewayPort: Int = DEFAULT_LOCAL_GATEWAY_PORT,
    val updatedAtEpochMs: Long = 0L,
) {
    init {
        require(checkIntervalMs in 1_000L..86_400_000L) { "检测周期必须在 1 秒到 24 小时之间" }
        require(requestTimeoutMs in 500L..60_000L) { "请求超时必须在 500ms 到 60s 之间" }
        require(entryFailureThreshold in 1..100) { "失败阈值必须在 1..100 之间" }
        require(autoSwitchCooldownMs in 0L..86_400_000L) { "自动切换冷却时间不能超过 24 小时" }
        require(samplePortCount in 1..64) { "抽样端口数必须在 1..64 之间" }
        require(testRounds in 1..20) { "探测轮次必须在 1..20 之间" }
        if (forcedSamplePort != null) {
            require(forcedSamplePort in 1..65535) { "强制抽样端口非法: $forcedSamplePort" }
        }
        require(localGatewayPort in 1024..65535) { "本地回环端口必须在 1024..65535 之间" }
        require(
            controllerBaseUrl.startsWith("http://127.0.0.1:") ||
                controllerBaseUrl.startsWith("http://localhost:"),
        ) { "CMFA 控制接口必须为本机回环地址 (127.0.0.1 / localhost)" }
    }

    companion object {
        const val DEFAULT_CHECK_INTERVAL_MS: Long = 60_000L
        const val DEFAULT_REQUEST_TIMEOUT_MS: Long = 5_000L
        const val DEFAULT_ENTRY_FAILURE_THRESHOLD: Int = 3
        const val DEFAULT_AUTO_SWITCH_COOLDOWN_MS: Long = 300_000L
        const val DEFAULT_SAMPLE_PORT_COUNT: Int = 12
        const val DEFAULT_TEST_ROUNDS: Int = 5
        const val DEFAULT_FORCED_SAMPLE_PORT: Int = 9051
        const val DEFAULT_CONTROLLER_BASE_URL: String = "http://127.0.0.1:9090"
        const val DEFAULT_LOCAL_GATEWAY_PORT: Int = 14311
    }
}

/**
 * 敏感配置模型，仅通过 Android Keystore AES-256-GCM 加密后持久化，不进入 Room 或日志。
 */
data class SecretConfig(
    val subscriptionUrl: String = "",
    val controllerSecret: String = "",
    val localGatewayToken: String = "",
)
