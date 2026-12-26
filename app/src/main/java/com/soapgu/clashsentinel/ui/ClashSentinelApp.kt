package com.soapgu.clashsentinel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soapgu.clashsentinel.domain.model.DiagnosisCandidate
import com.soapgu.clashsentinel.domain.model.EntryLockState
import com.soapgu.clashsentinel.domain.model.SiteResult
import com.soapgu.clashsentinel.domain.model.SiteTarget
import com.soapgu.clashsentinel.ui.debug.Milestone2UiState
import com.soapgu.clashsentinel.ui.debug.Milestone2VerificationViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SentinelTab(
    val label: String,
    val icon: ImageVector,
) {
    DASHBOARD("总览", Icons.Outlined.MonitorHeart),
    CANDIDATES("候选 IP", Icons.Outlined.Dns),
    EVENTS_AND_SETTINGS("事件与设置", Icons.Outlined.History),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClashSentinelApp(
    viewModel: Milestone2VerificationViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val tabs = SentinelTab.entries

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = "Clash Sentinel (M2 联调)") },
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = index == selectedTabIndex,
                        onClick = { selectedTabIndex = index },
                        icon = { Icon(imageVector = tab.icon, contentDescription = tab.label) },
                        label = { Text(text = tab.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            uiState.feedbackMessage?.let { msg ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            when (tabs[selectedTabIndex]) {
                SentinelTab.DASHBOARD -> DashboardVerificationTab(
                    uiState = uiState,
                    onRefreshPhysical = viewModel::refreshPhysicalNetwork,
                    onRunHealthCheck = viewModel::runHealthCheck,
                )
                SentinelTab.CANDIDATES -> DiagnosisVerificationTab(
                    uiState = uiState,
                    onRunDiagnosis = viewModel::runDiagnosis,
                )
                SentinelTab.EVENTS_AND_SETTINGS -> SettingsAndEventsVerificationTab(
                    uiState = uiState,
                    onSaveConfig = viewModel::saveConnectionConfig,
                )
            }
        }
    }
}

@Composable
private fun DashboardVerificationTab(
    uiState: Milestone2UiState,
    onRefreshPhysical: () -> Unit,
    onRunHealthCheck: () -> Unit,
) {
    val sitesByTarget = uiState.sites.associateBy { it.target }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("物理网卡隔离状态", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "当前物理通道：${uiState.physicalTransport.displayName}" +
                            (uiState.physicalInterfaceName?.let { " ($it)" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "物理 DNS：${uiState.physicalDnsServers.ifEmpty { listOf("未检测到") }.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    uiState.effectiveProxyAddress?.let { proxyAddr ->
                        Text(
                            text = "CMFA 代理通道：$proxyAddr",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRunHealthCheck,
                            enabled = !uiState.isHealthRunning,
                        ) {
                            Text(if (uiState.isHealthRunning) "检测中..." else "执行四层健康检测")
                        }
                        OutlinedButton(onClick = onRefreshPhysical) {
                            Text("刷新网卡")
                        }
                    }
                }
            }
        }

        item {
            val snap = uiState.healthSnapshot
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("总览快照", style = MaterialTheme.typography.titleMedium)
                    if (snap == null) {
                        Text("尚未执行过健康检测", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text("健康状态：${snap.status}", style = MaterialTheme.typography.bodyMedium)
                        snap.statusDetail?.let { detail ->
                            Text("附加提示：$detail", style = MaterialTheme.typography.bodySmall)
                        }
                        val lockLabel = when (val lock = snap.lockState) {
                            EntryLockState.Unlocked -> "未锁定（M4 接入热切锁定）"
                            is EntryLockState.Locked -> "${lock.domain} → ${lock.ip}"
                        }
                        Text("入口锁定：$lockLabel", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "国内基线：${snap.internetSuccess ?: "-"} / ${snap.internetTotal ?: "-"}，入口连续失败：${snap.consecutiveFailures}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "更新时间：${formatEpoch(snap.updatedAtEpochMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item {
            SiteGroupCard(
                title = "Layer 1 · 国内物理直连基线",
                targets = listOf(SiteTarget.BAIDU, SiteTarget.TAOBAO, SiteTarget.TENCENT),
                sitesByTarget = sitesByTarget,
            )
        }

        item {
            SiteGroupCard(
                title = "Layer 3 & 4 · 代理站点质量与 OpenAI 官方状态",
                targets = listOf(SiteTarget.GOOGLE, SiteTarget.GITHUB, SiteTarget.OPENAI_STATUS),
                sitesByTarget = sitesByTarget,
            )
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun SiteGroupCard(
    title: String,
    targets: List<SiteTarget>,
    sitesByTarget: Map<SiteTarget, SiteResult>,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            targets.forEach { target ->
                val result = sitesByTarget[target]
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val summary = when {
                        result == null -> "${target.name}: 尚未检测"
                        result.reachable -> "${target.name}: 可达 (HTTP ${result.httpStatus ?: "-"}, ${result.durationMs ?: "-"} ms)"
                        else -> "${target.name}: 不可达 (错误: ${result.errorType ?: "UNKNOWN"})"
                    }
                    Text(summary, style = MaterialTheme.typography.bodyMedium)
                    if (target == SiteTarget.OPENAI_STATUS && result != null) {
                        Text(
                            text = "OpenAI 官方状态：${result.serviceStatus ?: "UNKNOWN"}" +
                                (result.incidentSummary?.let { " | 事故：$it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosisVerificationTab(
    uiState: Milestone2UiState,
    onRunDiagnosis: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("多视角原生 DNS 与严格端口诊断", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "订阅拉取策略：优先物理直连，失败自动回退 CMFA 代理",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onRunDiagnosis,
                        enabled = !uiState.isDiagnosisRunning,
                    ) {
                        Text(if (uiState.isDiagnosisRunning) "诊断进行中..." else "拉取订阅并执行多源诊断")
                    }
                    uiState.diagnosisProgress?.let { progress ->
                        Text(
                            text = "[${progress.stage.displayName}] ${progress.message}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (progress.totalProbes > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (progress.completedProbes.toFloat() / progress.totalProbes.toFloat())
                                        .coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }

        val snapshot = uiState.latestDiagnosis
        if (snapshot != null) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("最近诊断摘要", style = MaterialTheme.typography.titleMedium)
                        Text("状态：${snapshot.status} | 入口域名：${snapshot.domain ?: "-"}", style = MaterialTheme.typography.bodyMedium)
                        snapshot.skipReason?.let { Text("提示/跳过原因：$it", style = MaterialTheme.typography.bodySmall) }
                        snapshot.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        Text(
                            "推荐最优 IP：${snapshot.recommendedIp ?: "无合格候选"} | 抽样端口：${snapshot.testedPorts.size} 个 × ${snapshot.testRounds} 轮",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "生成时间：${formatEpoch(snapshot.savedAtEpochMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            items(snapshot.candidates, key = { it.ip }) { candidate ->
                CandidateCard(candidate = candidate, isRecommended = candidate.ip == snapshot.recommendedIp)
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun CandidateCard(
    candidate: DiagnosisCandidate,
    isRecommended: Boolean,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val badge = when {
                isRecommended -> "推荐最优"
                candidate.eligible -> "可用备选"
                else -> "不可用"
            }
            Text(
                text = "${candidate.ip}  [$badge]",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = "成功率：${candidate.success}/${candidate.total} (${candidate.successRate}%) | 平均耗时：${candidate.averageMs} ms",
                style = MaterialTheme.typography.bodySmall,
            )
            if (candidate.failedPorts.isNotEmpty()) {
                Text(
                    text = "失败端口：${candidate.failedPorts.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                text = "DNS 来源：${candidate.sourceLabels ?: candidate.sources.joinToString(", ")}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsAndEventsVerificationTab(
    uiState: Milestone2UiState,
    onSaveConfig: (subscriptionUrl: String, controllerBaseUrl: String, controllerSecret: String) -> Unit,
) {
    var subUrl by rememberSaveable { mutableStateOf("") }
    var controllerUrl by rememberSaveable { mutableStateOf("") }
    var controllerSecret by rememberSaveable { mutableStateOf("") }
    var initialized by rememberSaveable { mutableStateOf(false) }
    var showSecrets by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uiState.secretConfig, uiState.settings.controllerBaseUrl) {
        if (!initialized) {
            subUrl = uiState.secretConfig.subscriptionUrl
            controllerSecret = uiState.secretConfig.controllerSecret
            controllerUrl = uiState.settings.controllerBaseUrl
            if (subUrl.isNotEmpty() || controllerUrl.isNotEmpty()) {
                initialized = true
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("订阅与 CMFA 连接配置", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = subUrl,
                        onValueChange = { subUrl = it },
                        label = { Text("订阅链接（Keystore 加密存储）") },
                        singleLine = true,
                        visualTransformation = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = controllerUrl,
                        onValueChange = { controllerUrl = it },
                        label = { Text("CMFA 控制地址（仅限本机回环）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = controllerSecret,
                        onValueChange = { controllerSecret = it },
                        label = { Text("CMFA 控制接口 Secret（可选）") },
                        singleLine = true,
                        visualTransformation = if (showSecrets) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onSaveConfig(subUrl, controllerUrl, controllerSecret) }) {
                            Text("保存配置")
                        }
                        TextButton(onClick = { showSecrets = !showSecrets }) {
                            Text(if (showSecrets) "隐藏敏感内容" else "显示敏感内容")
                        }
                    }
                }
            }
        }

        item {
            Text("最近事件（${uiState.events.size}）", style = MaterialTheme.typography.titleMedium)
        }

        items(uiState.events, key = { it.id }) { event ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "[${event.severity}] ${event.summary}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "${event.type} · ${formatEpoch(event.occurredAtEpochMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

private fun formatEpoch(epochMs: Long): String {
    if (epochMs <= 0L) return "-"
    return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(epochMs))
}
