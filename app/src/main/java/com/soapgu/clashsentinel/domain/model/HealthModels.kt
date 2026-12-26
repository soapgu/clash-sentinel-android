package com.soapgu.clashsentinel.domain.model

enum class HealthStatus {
    HEALTHY,
    INTERNET_UNCERTAIN,
    INTERNET_DOWN,
    ENTRY_SUSPECTED,
    ENTRY_DOWN,
    PROXY_ERROR,
    UNKNOWN,
}

enum class HealthStatusDetail {
    CONTROLLER_AUTH_FAILED,
    CONTROLLER_UNAVAILABLE,
    SUBSCRIPTION_NOT_CONFIGURED,
}

sealed interface EntryLockState {
    data object Unlocked : EntryLockState

    data class Locked(
        val domain: String,
        val ip: String,
    ) : EntryLockState {
        init {
            require(domain.isNotBlank()) { "锁定域名不能为空" }
            Ipv4Validator.requireValid(ip, "lockedIp")
        }
    }
}

data class HealthSnapshot(
    val status: HealthStatus,
    val statusDetail: HealthStatusDetail? = null,
    val subscriptionFingerprint: String? = null,
    val lockState: EntryLockState = EntryLockState.Unlocked,
    val internetSuccess: Int? = null,
    val internetTotal: Int? = null,
    val consecutiveFailures: Int = 0,
    val recommendedIp: String? = null,
    val autoSwitchCooldownUntilEpochMs: Long? = null,
    val updatedAtEpochMs: Long,
) {
    init {
        require(consecutiveFailures >= 0) { "连续失败次数不能为负数" }
        val bothNull = internetSuccess == null && internetTotal == null
        val bothValid = internetSuccess != null &&
            internetTotal != null &&
            internetSuccess >= 0 &&
            internetTotal > 0 &&
            internetSuccess <= internetTotal
        require(bothNull || bothValid) {
            "互联网探测成功数和总数必须同时存在，且成功数不能超过总数"
        }
        if (recommendedIp != null) {
            Ipv4Validator.requireValid(recommendedIp, "recommendedIp")
        }
    }
}

enum class SiteTarget {
    BAIDU,
    TAOBAO,
    TENCENT,
    GOOGLE,
    GITHUB,
    OPENAI_STATUS,
}

enum class SiteErrorType {
    DNS,
    TIMEOUT,
    CONNECTION,
    TLS,
    HTTP,
    PROXY,
    PARSE,
    UNKNOWN,
}

enum class ServiceStatus {
    OPERATIONAL,
    DEGRADED,
    PARTIAL_OUTAGE,
    MAJOR_OUTAGE,
    MAINTENANCE,
    UNKNOWN,
}

data class SiteResult(
    val target: SiteTarget,
    val reachable: Boolean,
    val httpStatus: Int? = null,
    val durationMs: Long? = null,
    val errorType: SiteErrorType? = null,
    val checkedAtEpochMs: Long,
    val serviceStatus: ServiceStatus? = null,
    val incidentSummary: String? = null,
) {
    init {
        if (reachable) {
            require(errorType == null) { "站点可达时不能包含错误类型" }
            if (httpStatus != null) {
                require(httpStatus in 100..599) { "非法 HTTP 状态码: $httpStatus" }
            }
            if (durationMs != null) {
                require(durationMs >= 0L) { "耗时不能为负数: $durationMs" }
            }
        } else {
            require(httpStatus == null && durationMs == null) {
                "站点不可达时不能保存 HTTP 状态或虚假耗时"
            }
        }
        if (target != SiteTarget.OPENAI_STATUS) {
            require(serviceStatus == null && incidentSummary == null) {
                "只有 OpenAI 状态目标可以保存官方服务状态"
            }
        }
        if (incidentSummary != null) {
            require(incidentSummary.length <= 2_000) { "事故摘要长度不能超过 2000" }
        }
    }
}
