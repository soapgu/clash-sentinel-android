package com.soapgu.clashsentinel.ui.eventssettings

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.soapgu.clashsentinel.domain.model.EventRecord
import com.soapgu.clashsentinel.domain.model.SensitiveRedactor
import com.soapgu.clashsentinel.ui.components.EmptyStateCard
import com.soapgu.clashsentinel.ui.components.SectionHeader
import com.soapgu.clashsentinel.ui.components.StatusPill
import com.soapgu.clashsentinel.ui.format.SentinelFormatters
import com.soapgu.clashsentinel.ui.format.SettingsField
import com.soapgu.clashsentinel.ui.format.SettingsFormState

enum class EventsSettingsSection(val label: String) {
    EVENTS("审计事件"),
    SETTINGS("应用设置"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsSettingsScreen(
    uiState: EventsSettingsUiState,
    selectedSection: EventsSettingsSection,
    onSelectSection: (EventsSettingsSection) -> Unit,
    onSelectSeverityFilter: (EventSeverityFilter) -> Unit,
    onUpdateForm: ((SettingsFormState) -> SettingsFormState) -> Unit,
    onSaveSettings: () -> Unit,
    onResetDefaultParameters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            val sections = EventsSettingsSection.entries
            sections.forEachIndexed { index, section ->
                SegmentedButton(
                    selected = section == selectedSection,
                    onClick = { onSelectSection(section) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = sections.size),
                    label = {
                        val suffix = if (section == EventsSettingsSection.SETTINGS && uiState.hasUnsavedChanges) {
                            " •"
                        } else {
                            ""
                        }
                        Text(text = "${section.label}$suffix")
                    },
                )
            }
        }

        when (selectedSection) {
            EventsSettingsSection.EVENTS -> EventsListSection(
                uiState = uiState,
                onSelectSeverityFilter = onSelectSeverityFilter,
            )
            EventsSettingsSection.SETTINGS -> SettingsFormSection(
                uiState = uiState,
                onUpdateForm = onUpdateForm,
                onSaveSettings = onSaveSettings,
                onResetDefaultParameters = onResetDefaultParameters,
            )
        }
    }
}

@Composable
private fun EventsListSection(
    uiState: EventsSettingsUiState,
    onSelectSeverityFilter: (EventSeverityFilter) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "event_filter_row") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EventSeverityFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = filter == uiState.severityFilter,
                        onClick = { onSelectSeverityFilter(filter) },
                        label = { Text(filter.label) },
                    )
                }
            }
        }

        if (uiState.filteredEvents.isEmpty()) {
            item(key = "events_empty") {
                EmptyStateCard(
                    icon = Icons.Outlined.History,
                    title = "暂无匹配的审计事件",
                    description = "执行健康检测、候选诊断或修改配置后，脱敏审计事件将按时间倒序记录在此。",
                )
            }
        } else {
            item(key = "events_count") {
                Text(
                    text = "共 ${uiState.filteredEvents.size} 条记录（已自动脱敏敏感路径与密钥）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            items(uiState.filteredEvents, key = { it.id }) { event ->
                EventItemCard(event = event)
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

@Composable
private fun EventItemCard(event: EventRecord) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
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
                    StatusPill(
                        label = SentinelFormatters.eventSeverityLabel(event.severity),
                        tone = SentinelFormatters.eventSeverityTone(event.severity),
                    )
                    Text(
                        text = SentinelFormatters.eventTypeLabel(event.type),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = SentinelFormatters.formatDateTime(event.occurredAtEpochMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = event.summary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun SettingsFormSection(
    uiState: EventsSettingsUiState,
    onUpdateForm: ((SettingsFormState) -> SettingsFormState) -> Unit,
    onSaveSettings: () -> Unit,
    onResetDefaultParameters: () -> Unit,
) {
    var showSubscriptionUrl by rememberSaveable { mutableStateOf(false) }
    var showControllerSecret by rememberSaveable { mutableStateOf(false) }
    val form = uiState.form
    val errors = uiState.fieldErrors

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "connection_credentials_card") {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SectionHeader(
                        title = "订阅与 CMFA 连接",
                        subtitle = "订阅链接与控制密钥由 Android Keystore AES-256-GCM 加密存储",
                    )

                    OutlinedTextField(
                        value = form.subscriptionUrl,
                        onValueChange = { value -> onUpdateForm { it.copy(subscriptionUrl = value) } },
                        label = { Text("订阅链接（单订阅源）") },
                        singleLine = true,
                        isError = SettingsField.SUBSCRIPTION_URL in errors,
                        supportingText = {
                            val err = errors[SettingsField.SUBSCRIPTION_URL]
                            if (err != null) {
                                Text(err)
                            } else if (form.subscriptionUrl.isNotBlank()) {
                                Text("脱敏预览：${SensitiveRedactor.redactUrl(form.subscriptionUrl)}")
                            } else {
                                Text("用于提取唯一入口域名、节点端口与 DNS 上游")
                            }
                        },
                        visualTransformation = if (showSubscriptionUrl) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showSubscriptionUrl = !showSubscriptionUrl }) {
                                Icon(
                                    imageVector = if (showSubscriptionUrl) {
                                        Icons.Outlined.VisibilityOff
                                    } else {
                                        Icons.Outlined.Visibility
                                    },
                                    contentDescription = if (showSubscriptionUrl) "隐藏订阅链接" else "显示订阅链接",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = form.controllerBaseUrl,
                        onValueChange = { value -> onUpdateForm { it.copy(controllerBaseUrl = value) } },
                        label = { Text("CMFA 控制地址（仅本机回环）") },
                        singleLine = true,
                        isError = SettingsField.CONTROLLER_BASE_URL in errors,
                        supportingText = {
                            Text(
                                errors[SettingsField.CONTROLLER_BASE_URL]
                                    ?: "例如 http://127.0.0.1:9090",
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = form.controllerSecret,
                        onValueChange = { value -> onUpdateForm { it.copy(controllerSecret = value) } },
                        label = { Text("CMFA 控制接口 Secret（可选）") },
                        singleLine = true,
                        visualTransformation = if (showControllerSecret) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showControllerSecret = !showControllerSecret }) {
                                Icon(
                                    imageVector = if (showControllerSecret) {
                                        Icons.Outlined.VisibilityOff
                                    } else {
                                        Icons.Outlined.Visibility
                                    },
                                    contentDescription = if (showControllerSecret) "隐藏密钥" else "显示密钥",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item(key = "probe_params_card") {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SectionHeader(
                        title = "健康检测与严格诊断参数",
                        subtitle = "仅展示当前 P0 已生效参数，热切与守护策略将在 M4 / M5 接入",
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NumberInputField(
                            value = form.checkIntervalSeconds,
                            onValueChange = { v -> onUpdateForm { it.copy(checkIntervalSeconds = v) } },
                            label = "检测周期 (秒)",
                            error = errors[SettingsField.CHECK_INTERVAL_SECONDS],
                            helper = "1～86400",
                            modifier = Modifier.weight(1f),
                        )
                        NumberInputField(
                            value = form.requestTimeoutMs,
                            onValueChange = { v -> onUpdateForm { it.copy(requestTimeoutMs = v) } },
                            label = "请求超时 (ms)",
                            error = errors[SettingsField.REQUEST_TIMEOUT_MS],
                            helper = "500～60000",
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NumberInputField(
                            value = form.entryFailureThreshold,
                            onValueChange = { v -> onUpdateForm { it.copy(entryFailureThreshold = v) } },
                            label = "入口失败阈值",
                            error = errors[SettingsField.ENTRY_FAILURE_THRESHOLD],
                            helper = "连续 1～100 次",
                            modifier = Modifier.weight(1f),
                        )
                        NumberInputField(
                            value = form.samplePortCount,
                            onValueChange = { v -> onUpdateForm { it.copy(samplePortCount = v) } },
                            label = "抽样端口数",
                            error = errors[SettingsField.SAMPLE_PORT_COUNT],
                            helper = "1～64 个",
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NumberInputField(
                            value = form.testRounds,
                            onValueChange = { v -> onUpdateForm { it.copy(testRounds = v) } },
                            label = "探测轮次",
                            error = errors[SettingsField.TEST_ROUNDS],
                            helper = "1～20 轮",
                            modifier = Modifier.weight(1f),
                        )
                        NumberInputField(
                            value = form.forcedSamplePort,
                            onValueChange = { v -> onUpdateForm { it.copy(forcedSamplePort = v) } },
                            label = "强制抽样端口",
                            error = errors[SettingsField.FORCED_SAMPLE_PORT],
                            helper = "留空则不强制",
                            modifier = Modifier.weight(1f),
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "启用国内公共 DNS 补充源",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "诊断时额外查询 223.5.5.5 与 119.29.29.29 以补全候选 IPv4",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = form.publicFallbackDnsEnabled,
                            onCheckedChange = { checked ->
                                onUpdateForm { it.copy(publicFallbackDnsEnabled = checked) }
                            },
                        )
                    }
                }
            }
        }

        item(key = "settings_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onSaveSettings,
                    enabled = !uiState.isSaving,
                    modifier = Modifier.weight(1.3f),
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("保存中...")
                    } else {
                        Text(if (uiState.hasUnsavedChanges) "保存设置 *" else "保存设置")
                    }
                }
                OutlinedButton(
                    onClick = onResetDefaultParameters,
                    enabled = !uiState.isSaving,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("恢复默认参数")
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

@Composable
private fun NumberInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    error: String?,
    helper: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { input ->
            if (input.all { it.isDigit() }) {
                onValueChange(input)
            }
        },
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = { Text(error ?: helper) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
