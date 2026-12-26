package com.soapgu.clashsentinel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

private enum class SentinelTab(
    val label: String,
    val icon: ImageVector,
    val placeholderText: String,
) {
    DASHBOARD("总览", Icons.Outlined.MonitorHeart, "健康监测与入口状态看板将在 Milestone 3 接入"),
    CANDIDATES("候选 IP", Icons.Outlined.Dns, "多源 DNS 候选发现与严格端口诊断结果将在 Milestone 3 接入"),
    EVENTS_AND_SETTINGS("事件与设置", Icons.Outlined.History, "审计事件流与策略设置将在 Milestone 3 接入"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClashSentinelApp() {
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val tabs = SentinelTab.entries
    val currentTab = tabs[selectedTabIndex]

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = "Clash Sentinel") },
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
                .padding(innerPadding)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = currentTab.label,
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = currentTab.placeholderText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}
