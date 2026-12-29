package com.soapgu.clashsentinel.ui.diagnosis

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.soapgu.clashsentinel.domain.model.DiagnosisCandidate
import com.soapgu.clashsentinel.domain.model.DiagnosisSnapshot
import com.soapgu.clashsentinel.domain.model.DiagnosisStatus
import com.soapgu.clashsentinel.domain.model.EntryLockState
import com.soapgu.clashsentinel.ui.components.AlertBanner
import com.soapgu.clashsentinel.ui.components.EmptyStateCard
import com.soapgu.clashsentinel.ui.components.SectionHeader
import com.soapgu.clashsentinel.ui.components.StatusPill
import com.soapgu.clashsentinel.ui.format.SentinelFormatters
import com.soapgu.clashsentinel.ui.theme.StatusTone
import com.soapgu.clashsentinel.ui.theme.semanticColors
import java.util.Locale

private enum class CandidateTier {
    RECOMMENDED,
    ELIGIBLE_BACKUP,
    INELIGIBLE,
}

@Composable
fun DiagnosisScreen(
    uiState: DiagnosisUiState,
    onRunDiagnosis: () -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snapshot = uiState.latestDiagnosis
    val fresh = SentinelFormatters.isDiagnosisFresh(snapshot, uiState.nowEpochMs)
    val lockedIp = (uiState.lockState as? EntryLockState.Locked)?.ip

    val recommendedCandidates = snapshot?.candidates
        ?.filter { it.eligible && it.ip == snapshot.recommendedIp }
        .orEmpty()
    val backupCandidates = snapshot?.candidates
        ?.filter { it.eligible && it.ip != snapshot.recommendedIp }
        .orEmpty()
    val ineligibleCandidates = snapshot?.candidates
        ?.filterNot { it.eligible }
        .orEmpty()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "diagnosis_action_card") {
            DiagnosisActionCard(
                uiState = uiState,
                onRunDiagnosis = onRunDiagnosis,
                onNavigateToSettings = onNavigateToSettings,
            )
        }

        if (!uiState.hasSubscriptionConfigured) {
            item(key = "diagnosis_no_sub") {
                EmptyStateCard(
                    icon = Icons.Outlined.Dns,
                    title = "尚未配置订阅链接",
                    description = "请先在「事件与设置 → 应用设置」中填入订阅链接，系统将自动提取入口域名、抽样节点端口并并发汇总五类原生 DNS 视角。",
                    actionLabel = "前往配置订阅",
                    onAction = onNavigateToSettings,
                )
            }
        } else if (snapshot == null) {
            item(key = "diagnosis_empty") {
                EmptyStateCard(
                    icon = Icons.Outlined.Dns,
                    title = "尚无诊断报告",
                    description = "点击上方「执行多源严格诊断」，系统将在物理网卡直连环境下筛选 100% 端口探测合格的候选 IPv4。",
                )
            }
        } else {
            item(key = "diagnosis_summary") {
                DiagnosisSummaryCard(
                    snapshot = snapshot,
                    fresh = fresh,
                )
            }

            if (snapshot.status == DiagnosisStatus.SKIPPED) {
                item(key = "diagnosis_skipped") {
                    AlertBanner(
                        tone = StatusTone.WARNING,
                        title = SentinelFormatters.skipReasonLabel(snapshot.skipReason),
                        description = snapshot.detail ?: "当前订阅结构不支持统一入口域名优选。",
                    )
                }
            } else if (snapshot.candidates.isEmpty()) {
                item(key = "diagnosis_no_candidates") {
                    EmptyStateCard(
                        icon = Icons.Outlined.Info,
                        title = "未发现候选 IPv4",
                        description = snapshot.detail ?: "本次诊断未能从五类 DNS 视角发现有效 IPv4。",
                    )
                }
            } else {
                if (recommendedCandidates.isNotEmpty()) {
                    item(key = "tier_recommended_header") {
                        SectionHeader(
                            title = "推荐最优",
                            subtitle = "100% 探测合格且平均建连耗时最低",
                        )
                    }
                    items(recommendedCandidates, key = { "rec_${it.ip}" }) { candidate ->
                        CandidateItemCard(
                            candidate = candidate,
                            tier = CandidateTier.RECOMMENDED,
                            isCurrentLocked = candidate.ip == lockedIp,
                        )
                    }
                }

                if (backupCandidates.isNotEmpty()) {
                    item(key = "tier_backup_header") {
                        SectionHeader(
                            title = "可用备选（${backupCandidates.size}）",
                            subtitle = "100% 探测合格，可作为备选入口",
                        )
                    }
                    items(backupCandidates, key = { "bak_${it.ip}" }) { candidate ->
                        CandidateItemCard(
                            candidate = candidate,
                            tier = CandidateTier.ELIGIBLE_BACKUP,
                            isCurrentLocked = candidate.ip == lockedIp,
                        )
                    }
                }

                if (ineligibleCandidates.isNotEmpty()) {
                    item(key = "tier_ineligible_header") {
                        SectionHeader(
                            title = "不可用（${ineligibleCandidates.size}）",
                            subtitle = "未达到 100% 全成功严格准入标准",
                        )
                    }
                    items(ineligibleCandidates, key = { "bad_${it.ip}" }) { candidate ->
                        CandidateItemCard(
                            candidate = candidate,
                            tier = CandidateTier.INELIGIBLE,
                            isCurrentLocked = candidate.ip == lockedIp,
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

@Composable
private fun DiagnosisActionCard(
    uiState: DiagnosisUiState,
    onRunDiagnosis: () -> Unit,
    onNavigateToSettings: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "多视角原生 DNS 与严格端口诊断",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "物理网卡直连汇总五类 DNS 视角，对抽样节点端口执行多轮并发 TCP 探测；仅 100% 全部成功才标记合格。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = if (uiState.hasSubscriptionConfigured) onRunDiagnosis else onNavigateToSettings,
                    enabled = !uiState.isRunning,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (uiState.isRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("诊断进行中...")
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(if (uiState.hasSubscriptionConfigured) "执行多源严格诊断" else "先配置订阅链接")
                    }
                }
            }

            uiState.progress?.let { progress ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = progress.stage.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (progress.totalProbes > 0) {
                                Text(
                                    text = "${progress.completedProbes} / ${progress.totalProbes}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            text = progress.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (uiState.isRunning) {
                            if (progress.totalProbes > 0) {
                                LinearProgressIndicator(
                                    progress = {
                                        (progress.completedProbes.toFloat() / progress.totalProbes.toFloat())
                                            .coerceIn(0f, 1f)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosisSummaryCard(
    snapshot: DiagnosisSnapshot,
    fresh: Boolean,
) {
    val expiresAt = SentinelFormatters.diagnosisExpiresAtEpochMs(snapshot)
    val freshnessLabel = if (fresh) {
        "有效至 ${SentinelFormatters.formatTime(expiresAt)}"
    } else {
        "报告已过期"
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "最近诊断报告",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                StatusPill(
                    label = freshnessLabel,
                    tone = if (fresh) StatusTone.SUCCESS else StatusTone.WARNING,
                )
            }

            snapshot.domain?.let { domain ->
                SummaryLine(label = "入口域名", value = domain, monospace = true)
            }
            SummaryLine(
                label = "探测规格",
                value = "${snapshot.testedPorts.size} 个抽样端口 × ${snapshot.testRounds} 轮",
            )
            SummaryLine(
                label = "推荐最优",
                value = snapshot.recommendedIp ?: "暂无 100% 合格候选",
                monospace = snapshot.recommendedIp != null,
            )
            snapshot.subscriptionFingerprint?.let { fp ->
                SummaryLine(label = "订阅指纹", value = fp.take(12), monospace = true)
            }
            SummaryLine(
                label = "生成时间",
                value = SentinelFormatters.formatDateTime(snapshot.savedAtEpochMs),
            )
            snapshot.detail?.let { detail ->
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "当前为 P0 只读诊断视图，入口 IP 热切锁定将在 Milestone 4 接入。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SummaryLine(
    label: String,
    value: String,
    monospace: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CandidateItemCard(
    candidate: DiagnosisCandidate,
    tier: CandidateTier,
    isCurrentLocked: Boolean,
) {
    var expanded by rememberSaveable(candidate.ip) { mutableStateOf(false) }
    val sourceSummary = SentinelFormatters.summarizeDnsSources(
        sources = candidate.sources,
        sourceLabels = candidate.sourceLabels,
    )
    val badgeTone = when (tier) {
        CandidateTier.RECOMMENDED -> StatusTone.SUCCESS
        CandidateTier.ELIGIBLE_BACKUP -> StatusTone.SUCCESS
        CandidateTier.INELIGIBLE -> StatusTone.DANGER
    }
    val badgeLabel = when (tier) {
        CandidateTier.RECOMMENDED -> "推荐最优"
        CandidateTier.ELIGIBLE_BACKUP -> "可用备选"
        CandidateTier.INELIGIBLE -> "不可用"
    }
    val border = if (tier == CandidateTier.RECOMMENDED) {
        BorderStroke(1.5.dp, MaterialTheme.semanticColors.success.accent)
    } else {
        null
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        border = border,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = candidate.ip,
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                    if (isCurrentLocked) {
                        StatusPill(label = "当前锁定", tone = StatusTone.NEUTRAL, showDot = false)
                    }
                }
                StatusPill(label = badgeLabel, tone = badgeTone)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "成功率 ${candidate.success}/${candidate.total} (${formatPercent(candidate.successRate)})",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = if (candidate.success > 0) {
                        "平均 ${formatMs(candidate.averageMs)} ms"
                    } else {
                        "平均 -"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (candidate.failedPorts.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.semanticColors.danger.container,
                ) {
                    Text(
                        text = "失败端口：${candidate.failedPorts.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.semanticColors.danger.onContainer,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                sourceSummary.tags.forEach { tag ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Text(
                            text = tag,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (expanded) "收起 DNS 来源明细" else "展开 DNS 来源明细",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }

            AnimatedVisibility(visible = expanded) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Text(
                        text = sourceSummary.detailText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                    )
                }
            }
        }
    }
}

private fun formatPercent(value: Double): String =
    String.format(Locale.US, "%.1f%%", value)

private fun formatMs(value: Double): String =
    String.format(Locale.US, "%.1f", value)
