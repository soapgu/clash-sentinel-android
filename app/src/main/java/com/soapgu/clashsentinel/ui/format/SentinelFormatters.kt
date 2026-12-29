package com.soapgu.clashsentinel.ui.format

import com.soapgu.clashsentinel.domain.model.DiagnosisSkipReason
import com.soapgu.clashsentinel.domain.model.DiagnosisSnapshot
import com.soapgu.clashsentinel.domain.model.EventSeverity
import com.soapgu.clashsentinel.domain.model.HealthStatus
import com.soapgu.clashsentinel.domain.model.HealthStatusDetail
import com.soapgu.clashsentinel.domain.model.ServiceStatus
import com.soapgu.clashsentinel.domain.model.SiteErrorType
import com.soapgu.clashsentinel.domain.model.SiteTarget
import com.soapgu.clashsentinel.ui.theme.StatusTone
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DnsSourceSummary(
    val tags: List<String>,
    val detailText: String,
)

object SentinelFormatters {

    const val MIN_STALE_THRESHOLD_MS: Long = 180_000L

    fun staleThresholdMs(checkIntervalMs: Long): Long =
        maxOf(checkIntervalMs * 2L, MIN_STALE_THRESHOLD_MS)

    fun isStale(
        updatedAtEpochMs: Long?,
        nowEpochMs: Long,
        checkIntervalMs: Long,
    ): Boolean {
        if (updatedAtEpochMs == null || updatedAtEpochMs <= 0L) return true
        val age = nowEpochMs - updatedAtEpochMs
        return age < 0L || age >= staleThresholdMs(checkIntervalMs)
    }

    fun isDiagnosisFresh(
        snapshot: DiagnosisSnapshot?,
        nowEpochMs: Long,
        ttlMs: Long = DiagnosisSnapshot.DEFAULT_REPORT_TTL_MS,
    ): Boolean {
        if (snapshot == null) return false
        val age = nowEpochMs - snapshot.savedAtEpochMs
        return age in 0L until ttlMs
    }

    fun diagnosisExpiresAtEpochMs(
        snapshot: DiagnosisSnapshot,
        ttlMs: Long = DiagnosisSnapshot.DEFAULT_REPORT_TTL_MS,
    ): Long = snapshot.savedAtEpochMs + ttlMs

    fun healthLabel(status: HealthStatus?): String = when (status) {
        HealthStatus.HEALTHY -> "入口正常"
        HealthStatus.INTERNET_UNCERTAIN -> "互联网状态不确定"
        HealthStatus.INTERNET_DOWN -> "互联网不可达"
        HealthStatus.ENTRY_SUSPECTED -> "入口疑似异常"
        HealthStatus.ENTRY_DOWN -> "入口异常"
        HealthStatus.PROXY_ERROR -> "代理通道异常"
        HealthStatus.UNKNOWN, null -> "尚未检测"
    }

    fun healthTone(status: HealthStatus?, stale: Boolean = false): StatusTone {
        if (stale) return StatusTone.NEUTRAL
        return when (status) {
            HealthStatus.HEALTHY -> StatusTone.SUCCESS
            HealthStatus.INTERNET_UNCERTAIN,
            HealthStatus.ENTRY_SUSPECTED,
            -> StatusTone.WARNING
            HealthStatus.INTERNET_DOWN,
            HealthStatus.ENTRY_DOWN,
            HealthStatus.PROXY_ERROR,
            -> StatusTone.DANGER
            HealthStatus.UNKNOWN, null -> StatusTone.NEUTRAL
        }
    }

    fun healthDetailTitle(detail: HealthStatusDetail): String = when (detail) {
        HealthStatusDetail.CONTROLLER_AUTH_FAILED -> "CMFA 控制接口鉴权失败"
        HealthStatusDetail.CONTROLLER_UNAVAILABLE -> "无法连接 CMFA 控制接口"
        HealthStatusDetail.SUBSCRIPTION_NOT_CONFIGURED -> "尚未配置订阅链接"
    }

    fun healthDetailDescription(detail: HealthStatusDetail): String = when (detail) {
        HealthStatusDetail.CONTROLLER_AUTH_FAILED ->
            "请检查设置中的 CMFA 控制接口 Secret 是否与 ClashMetaForAndroid 一致。"
        HealthStatusDetail.CONTROLLER_UNAVAILABLE ->
            "未能访问本地 external-controller，代理探测已尝试自动回退默认端口。"
        HealthStatusDetail.SUBSCRIPTION_NOT_CONFIGURED ->
            "请前往「事件与设置」填入订阅链接，即可执行多视角 DNS 与候选 IP 诊断。"
    }

    fun healthDetailTone(detail: HealthStatusDetail): StatusTone = when (detail) {
        HealthStatusDetail.CONTROLLER_AUTH_FAILED -> StatusTone.DANGER
        HealthStatusDetail.CONTROLLER_UNAVAILABLE,
        HealthStatusDetail.SUBSCRIPTION_NOT_CONFIGURED,
        -> StatusTone.WARNING
    }

    fun siteLabel(target: SiteTarget): String = when (target) {
        SiteTarget.BAIDU -> "百度"
        SiteTarget.TAOBAO -> "淘宝"
        SiteTarget.TENCENT -> "腾讯"
        SiteTarget.GOOGLE -> "Google"
        SiteTarget.GITHUB -> "GitHub"
        SiteTarget.OPENAI_STATUS -> "OpenAI 状态页"
    }

    fun siteErrorLabel(errorType: SiteErrorType?): String = when (errorType) {
        SiteErrorType.DNS -> "DNS 解析失败"
        SiteErrorType.TIMEOUT -> "请求超时"
        SiteErrorType.CONNECTION -> "连接失败"
        SiteErrorType.TLS -> "TLS 握手失败"
        SiteErrorType.HTTP -> "HTTP 异常"
        SiteErrorType.PROXY -> "代理通道错误"
        SiteErrorType.PARSE -> "响应解析失败"
        SiteErrorType.UNKNOWN, null -> "未知错误"
    }

    fun serviceStatusLabel(status: ServiceStatus?): String = when (status) {
        ServiceStatus.OPERATIONAL -> "服务正常"
        ServiceStatus.DEGRADED -> "性能降级"
        ServiceStatus.PARTIAL_OUTAGE -> "部分中断"
        ServiceStatus.MAJOR_OUTAGE -> "严重中断"
        ServiceStatus.MAINTENANCE -> "计划维护中"
        ServiceStatus.UNKNOWN, null -> "状态未知"
    }

    fun serviceStatusTone(status: ServiceStatus?, stale: Boolean = false): StatusTone {
        if (stale) return StatusTone.NEUTRAL
        return when (status) {
            ServiceStatus.OPERATIONAL -> StatusTone.SUCCESS
            ServiceStatus.DEGRADED,
            ServiceStatus.PARTIAL_OUTAGE,
            ServiceStatus.MAINTENANCE,
            -> StatusTone.WARNING
            ServiceStatus.MAJOR_OUTAGE -> StatusTone.DANGER
            ServiceStatus.UNKNOWN, null -> StatusTone.NEUTRAL
        }
    }

    fun skipReasonLabel(reason: DiagnosisSkipReason?): String = when (reason) {
        DiagnosisSkipReason.NO_REAL_NODES -> "未解析到真实代理节点"
        DiagnosisSkipReason.FIXED_IP -> "节点入口已为固定 IPv4，无需域名优选"
        DiagnosisSkipReason.MULTIPLE_IPS -> "节点包含多个固定 IP，不支持统一入口替换"
        DiagnosisSkipReason.MIXED_ENDPOINTS -> "订阅同时包含域名与固定 IP 入口"
        DiagnosisSkipReason.MULTIPLE_DOMAINS -> "订阅包含多个不同入口域名"
        DiagnosisSkipReason.IPV6_ONLY -> "入口仅包含 IPv6 地址"
        DiagnosisSkipReason.NO_IPV4 -> "未从任何 DNS 视角发现有效 IPv4"
        DiagnosisSkipReason.SINGLE_DNS_IP -> "仅发现 1 个候选 IPv4"
        null -> "未知原因"
    }

    fun eventSeverityLabel(severity: EventSeverity): String = when (severity) {
        EventSeverity.INFO -> "信息"
        EventSeverity.WARNING -> "警告"
        EventSeverity.ERROR -> "错误"
        EventSeverity.CRITICAL -> "严重"
    }

    fun eventSeverityTone(severity: EventSeverity): StatusTone = when (severity) {
        EventSeverity.INFO -> StatusTone.NEUTRAL
        EventSeverity.WARNING -> StatusTone.WARNING
        EventSeverity.ERROR,
        EventSeverity.CRITICAL,
        -> StatusTone.DANGER
    }

    fun eventTypeLabel(type: String): String = when (type) {
        "health_check" -> "健康检测"
        "diagnosis" -> "多源诊断"
        "settings_updated" -> "配置更新"
        "apply" -> "入口锁定"
        "reset" -> "解除锁定"
        "rollback" -> "配置回滚"
        "auto_switch" -> "自动切换"
        else -> type
    }

    fun summarizeDnsSources(
        sources: List<String>,
        sourceLabels: String?,
    ): DnsSourceSummary {
        val publicResolvers = setOf("223.5.5.5", "223.6.6.6", "119.29.29.29", "119.28.28.28")
        var subCount = 0
        var hasMihomo = false
        var hasSystem = false
        var carrierCount = 0
        var authorityCount = 0
        var publicCount = 0

        sources.distinct().forEach { tag ->
            when {
                tag.startsWith("subscription:") -> subCount++
                tag == "mihomo-dns" -> hasMihomo = true
                tag == "system" -> hasSystem = true
                tag.startsWith("authority:") -> authorityCount++
                tag.startsWith("resolver:") -> {
                    val ip = tag.removePrefix("resolver:")
                    if (ip in publicResolvers) publicCount++ else carrierCount++
                }
            }
        }

        val summaryTags = buildList {
            if (subCount > 0) add("订阅 DNS ($subCount)")
            if (hasMihomo) add("CMFA 本地 DNS")
            if (hasSystem || carrierCount > 0) {
                val label = if (carrierCount > 0) "物理网卡/运营商 ($carrierCount)" else "物理网卡 DNS"
                add(label)
            }
            if (authorityCount > 0) add("权威 NS ($authorityCount)")
            if (publicCount > 0) add("公共 DNS ($publicCount)")
        }

        val detail = sourceLabels?.takeIf { it.isNotBlank() }
            ?: sources.joinToString("、").ifBlank { "来源未知" }

        return DnsSourceSummary(
            tags = summaryTags.ifEmpty { listOf("其他来源") },
            detailText = detail,
        )
    }

    fun formatTime(epochMs: Long?): String {
        if (epochMs == null || epochMs <= 0L) return "尚无记录"
        return SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date(epochMs))
    }

    fun formatDateTime(epochMs: Long?): String {
        if (epochMs == null || epochMs <= 0L) return "尚无记录"
        return SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date(epochMs))
    }
}
