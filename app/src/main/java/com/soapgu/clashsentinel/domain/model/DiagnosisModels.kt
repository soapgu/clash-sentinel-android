package com.soapgu.clashsentinel.domain.model

enum class DiagnosisStatus {
    TESTABLE,
    SKIPPED,
}

enum class DiagnosisSkipReason {
    NO_REAL_NODES,
    FIXED_IP,
    MULTIPLE_IPS,
    MIXED_ENDPOINTS,
    MULTIPLE_DOMAINS,
    IPV6_ONLY,
    NO_IPV4,
    SINGLE_DNS_IP,
}

data class DiagnosisCandidate(
    val ip: String,
    val eligible: Boolean,
    val success: Int,
    val total: Int,
    val successRate: Double,
    val averageMs: Double,
    val failedPorts: List<Int> = emptyList(),
    val sources: List<String> = emptyList(),
    val sourceLabels: String? = null,
) {
    init {
        Ipv4Validator.requireValid(ip, "candidateIp")
        require(total > 0) { "总测试次数必须大于 0" }
        require(success in 0..total) { "成功次数必须在 0..$total 范围内" }
        require(successRate in 0.0..100.0) { "成功率必须在 0..100 范围内" }
        require(averageMs >= 0.0) { "平均耗时不能为负数" }
        require(failedPorts.all { it in 1..65535 }) { "存在非法端口号" }
        if (eligible) {
            require(success == total && failedPorts.isEmpty()) {
                "仅 100% 探测成功且无失败端口的候选才允许标记为 eligible"
            }
        }
    }
}

data class DiagnosisSnapshot(
    val id: String,
    val status: DiagnosisStatus,
    val generatedAtEpochMs: Long,
    val savedAtEpochMs: Long,
    val subscriptionFingerprint: String? = null,
    val domain: String? = null,
    val skipReason: DiagnosisSkipReason? = null,
    val detail: String? = null,
    val testedPorts: List<Int> = emptyList(),
    val testRounds: Int = 5,
    val candidates: List<DiagnosisCandidate> = emptyList(),
    val recommendedIp: String? = null,
) {
    init {
        require(id.isNotBlank()) { "诊断 ID 不能为空" }
        require(testRounds > 0) { "测试轮次必须大于 0" }
        require(testedPorts.all { it in 1..65535 }) { "存在非法测试端口号" }
        if (recommendedIp != null) {
            Ipv4Validator.requireValid(recommendedIp, "recommendedIp")
        }
    }

    fun isFresh(nowEpochMs: Long, ttlMs: Long = DEFAULT_REPORT_TTL_MS): Boolean {
        val age = nowEpochMs - savedAtEpochMs
        return age in 0..ttlMs
    }

    companion object {
        const val DEFAULT_REPORT_TTL_MS: Long = 30 * 60 * 1_000L
    }
}
