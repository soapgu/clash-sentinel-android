package com.soapgu.clashsentinel.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.soapgu.clashsentinel.domain.health.HealthCheckEngine
import com.soapgu.clashsentinel.domain.model.EntryLockState
import com.soapgu.clashsentinel.domain.model.HealthStatusDetail
import com.soapgu.clashsentinel.domain.model.SiteResult
import com.soapgu.clashsentinel.domain.model.SiteTarget
import com.soapgu.clashsentinel.ui.components.AlertBanner
import com.soapgu.clashsentinel.ui.components.SectionHeader
import com.soapgu.clashsentinel.ui.components.StatusPill
import com.soapgu.clashsentinel.ui.format.SentinelFormatters
import com.soapgu.clashsentinel.ui.theme.StatusTone
import com.soapgu.clashsentinel.ui.theme.semanticColors

@Composable
fun DashboardScreen(
    uiState: DashboardUiState,
    onRunHealthCheck: () -> Unit,
    onRefreshPhysical: () -> Unit,
    onNavigateToDiagnosis: () -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snapshot = uiState.healthSnapshot
    val healthStale = snapshot != null && SentinelFormatters.isStale(
        updatedAtEpochMs = snapshot.updatedAtEpochMs,
        nowEpochMs = uiState.nowEpochMs,
        checkIntervalMs = uiState.settings.checkIntervalMs,
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!uiState.hasSubscriptionConfigured) {
            item(key = "no_subscription_banner") {
                AlertBanner(
                    tone = StatusTone.WARNING,
                    title = "尚未配置订阅链接",
                    description = "配置订阅 URL 后可执行多源 DNS 与候选 IP 严格诊断。",
                    actionLabel = "去配置",
                    onAction = onNavigateToSettings,
                )
            }
        } else if (snapshot?.statusDetail != null) {
            val detail = snapshot.statusDetail
            item(key = "status_detail_banner") {
                AlertBanner(
                    tone = SentinelFormatters.healthDetailTone(detail),
                    title = SentinelFormatters.healthDetailTitle(detail),
                    description = SentinelFormatters.healthDetailDescription(detail),
                    actionLabel = if (detail == HealthStatusDetail.CONTROLLER_AUTH_FAILED) "检查配置" else null,
                    onAction = if (detail == HealthStatusDetail.CONTROLLER_AUTH_FAILED) onNavigateToSettings else null,
                )
            }
        }

        item(key = "hero_card") {
            HealthHeroCard(
                uiState = uiState,
                healthStale = healthStale,
                onRunHealthCheck = onRunHealthCheck,
                onRefreshPhysical = onRefreshPhysical,
                onNavigateToDiagnosis = onNavigateToDiagnosis,
            )
        }

        item(key = "domestic_baseline") {
            DomesticBaselineCard(
                sitesByTarget = uiState.sitesByTarget,
                nowEpochMs = uiState.nowEpochMs,
                checkIntervalMs = uiState.settings.checkIntervalMs,
            )
        }

        item(key = "proxy_sites") {
            ProxySitesCard(
                sitesByTarget = uiState.sitesByTarget,
                nowEpochMs = uiState.nowEpochMs,
                checkIntervalMs = uiState.settings.checkIntervalMs,
            )
        }

        item(key = "openai_official_status") {
            OpenAiOfficialStatusCard(
                result = uiState.sitesByTarget[SiteTarget.OPENAI_STATUS],
                nowEpochMs = uiState.nowEpochMs,
                checkIntervalMs = uiState.settings.checkIntervalMs,
            )
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

@Composable
private fun HealthHeroCard(
    uiState: DashboardUiState,
    healthStale: Boolean,
    onRunHealthCheck: () -> Unit,
    onRefreshPhysical: () -> Unit,
    onNavigateToDiagnosis: () -> Unit,
) {
    val snapshot = uiState.healthSnapshot
    val statusLabel = SentinelFormatters.healthLabel(snapshot?.status)
    val statusTone = SentinelFormatters.healthTone(snapshot?.status, stale = healthStale)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "连接健康总览",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusPill(label = statusLabel, tone = statusTone)
                        if (healthStale) {
                            StatusPill(label = "已过期", tone = StatusTone.WARNING, showDot = false)
                        }
                    }
                }
                Text(
                    text = if (snapshot != null) {
                        SentinelFormatters.formatTime(snapshot.updatedAtEpochMs)
                    } else {
                        "未检测"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 物理通道与代理通道条
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val ifaceText = uiState.physicalInterfaceName?.let { " ($it)" }.orEmpty()
                        val dnsCountText = if (uiState.physicalDnsServers.isEmpty()) {
                            "未检测到物理 DNS"
                        } else {
                            "${uiState.physicalDnsServers.size} 个物理 DNS"
                        }
                        Text(
                            text = "物理直连：${uiState.physicalTransport.displayName}$ifaceText · $dnsCountText",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                        val proxyText = uiState.effectiveProxyAddress ?: "待检测（自动探测 CMFA 端口）"
                        Text(
                            text = "代理通道：$proxyText",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onRefreshPhysical) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "刷新物理网卡",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // 入口锁定状态与核心指标
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val lockState = snapshot?.lockState ?: EntryLockState.Unlocked
                val lockTitle = when (lockState) {
                    EntryLockState.Unlocked -> "未锁定"
                    is EntryLockState.Locked -> lockState.ip
                }
                val lockSubtitle = when (lockState) {
                    EntryLockState.Unlocked -> "M4 接入热切锁定"
                    is EntryLockState.Locked -> lockState.domain
                }
                val lockIcon = when (lockState) {
                    EntryLockState.Unlocked -> Icons.Outlined.LockOpen
                    is EntryLockState.Locked -> Icons.Outlined.Lock
                }

                MetricTile(
                    icon = lockIcon,
                    label = "入口锁定",
                    value = lockTitle,
                    subtitle = lockSubtitle,
                    monospaceValue = lockState is EntryLockState.Locked,
                    modifier = Modifier.weight(1.3f),
                )

                val internetText = if (snapshot?.internetSuccess != null && snapshot.internetTotal != null) {
                    "${snapshot.internetSuccess}/${snapshot.internetTotal}"
                } else {
                    "-"
                }
                val failureText = if (snapshot != null) {
                    "${snapshot.consecutiveFailures}/${uiState.settings.entryFailureThreshold}"
                } else {
                    "-"
                }
                MetricTile(
                    icon = Icons.Outlined.NetworkCheck,
                    label = "基线 / 入口失败",
                    value = "$internetText · $failureText",
                    subtitle = "连续失败阈值 ${uiState.settings.entryFailureThreshold}",
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onRunHealthCheck,
                    enabled = !uiState.isHealthRunning,
                    modifier = Modifier.weight(1.2f),
                ) {
                    if (uiState.isHealthRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("检测中...")
                    } else {
                        Text("立即检测")
                    }
                }
                OutlinedButton(
                    onClick = onNavigateToDiagnosis,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Dns,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("候选诊断")
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    monospaceValue: Boolean = false,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                fontFamily = if (monospaceValue) FontFamily.Monospace else FontFamily.Default,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DomesticBaselineCard(
    sitesByTarget: Map<SiteTarget, SiteResult>,
    nowEpochMs: Long,
    checkIntervalMs: Long,
) {
    val results = HealthCheckEngine.DOMESTIC_TARGETS.map { it to sitesByTarget[it] }
    val latestCheckedAt = results.mapNotNull { it.second?.checkedAtEpochMs }.maxOrNull()
    val anyStale = latestCheckedAt != null && SentinelFormatters.isStale(
        updatedAtEpochMs = latestCheckedAt,
        nowEpochMs = nowEpochMs,
        checkIntervalMs = checkIntervalMs,
    )

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionHeader(
                title = "物理互联网基线",
                subtitle = "绕过 VPN 直连物理网卡（≥2 站可达视为联网正常）",
                trailing = {
                    if (anyStale) {
                        StatusPill(label = "已过期", tone = StatusTone.WARNING, showDot = false)
                    } else if (latestCheckedAt != null) {
                        Text(
                            text = SentinelFormatters.formatTime(latestCheckedAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                results.forEach { (target, result) ->
                    val stale = result != null && SentinelFormatters.isStale(
                        updatedAtEpochMs = result.checkedAtEpochMs,
                        nowEpochMs = nowEpochMs,
                        checkIntervalMs = checkIntervalMs,
                    )
                    val tone = when {
                        result == null || stale -> StatusTone.NEUTRAL
                        result.reachable -> StatusTone.SUCCESS
                        else -> StatusTone.DANGER
                    }
                    val toneColors = MaterialTheme.semanticColors.forTone(tone)

                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = SentinelFormatters.siteLabel(target),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = when {
                                    result == null -> "未检测"
                                    stale -> "已过期"
                                    result.reachable -> "${result.durationMs ?: "-"} ms"
                                    else -> SentinelFormatters.siteErrorLabel(result.errorType)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = toneColors.onContainer,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = when {
                                    result == null -> "-"
                                    result.reachable -> "HTTP ${result.httpStatus ?: "-"}"
                                    else -> "不可达"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProxySitesCard(
    sitesByTarget: Map<SiteTarget, SiteResult>,
    nowEpochMs: Long,
    checkIntervalMs: Long,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionHeader(
                title = "代理站点访问质量",
                subtitle = "经 CMFA 本地代理探测，异常仅作展示，不触发入口切换",
            )

            HealthCheckEngine.PROXY_TARGETS.forEachIndexed { index, target ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
                ProxySiteRow(
                    target = target,
                    result = sitesByTarget[target],
                    nowEpochMs = nowEpochMs,
                    checkIntervalMs = checkIntervalMs,
                )
            }
        }
    }
}

@Composable
private fun ProxySiteRow(
    target: SiteTarget,
    result: SiteResult?,
    nowEpochMs: Long,
    checkIntervalMs: Long,
) {
    val stale = result != null && SentinelFormatters.isStale(
        updatedAtEpochMs = result.checkedAtEpochMs,
        nowEpochMs = nowEpochMs,
        checkIntervalMs = checkIntervalMs,
    )
    val stateLabel = when {
        result == null -> "未检测"
        stale -> "已过期"
        result.reachable -> "可达"
        else -> "不可达"
    }
    val tone = when {
        result == null || stale -> StatusTone.NEUTRAL
        result.reachable -> StatusTone.SUCCESS
        else -> StatusTone.DANGER
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = SentinelFormatters.siteLabel(target),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                StatusPill(label = stateLabel, tone = tone)
            }
            Text(
                text = if (result != null) {
                    "检测于 ${SentinelFormatters.formatTime(result.checkedAtEpochMs)}"
                } else {
                    "尚无检测记录"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            when {
                result == null -> {
                    Text(
                        text = "-",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                result.reachable -> {
                    Text(
                        text = "${result.durationMs ?: "-"} ms",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        text = "HTTP ${result.httpStatus ?: "-"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    Text(
                        text = SentinelFormatters.siteErrorLabel(result.errorType),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.semanticColors.danger.onContainer,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "无有效延时",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun OpenAiOfficialStatusCard(
    result: SiteResult?,
    nowEpochMs: Long,
    checkIntervalMs: Long,
) {
    val stale = result != null && SentinelFormatters.isStale(
        updatedAtEpochMs = result.checkedAtEpochMs,
        nowEpochMs = nowEpochMs,
        checkIntervalMs = checkIntervalMs,
    )
    val serviceStatus = result?.serviceStatus
    val label = SentinelFormatters.serviceStatusLabel(serviceStatus)
    val tone = SentinelFormatters.serviceStatusTone(serviceStatus, stale = stale)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudQueue,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "OpenAI 官方服务状态",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(label = label, tone = tone)
                    if (stale) {
                        StatusPill(label = "已过期", tone = StatusTone.WARNING, showDot = false)
                    }
                }
            }

            val incident = result?.incidentSummary
            if (!incident.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.semanticColors.warning.container,
                ) {
                    Text(
                        text = "当前未解决事故：$incident",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.semanticColors.warning.onContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                    )
                }
            } else {
                Text(
                    text = if (result == null) {
                        "尚未获取 status.openai.com 官方状态摘要。"
                    } else if (serviceStatus == null || serviceStatus.name == "UNKNOWN") {
                        "当前无法获取或解析 OpenAI 官方状态页，记为未知。"
                    } else {
                        "当前无未解决的官方事故报告。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = if (result != null) {
                    "更新时间：${SentinelFormatters.formatTime(result.checkedAtEpochMs)}"
                } else {
                    "更新时间：尚无记录"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
