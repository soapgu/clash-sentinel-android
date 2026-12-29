package com.soapgu.clashsentinel.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soapgu.clashsentinel.ui.dashboard.DashboardScreen
import com.soapgu.clashsentinel.ui.dashboard.DashboardViewModel
import com.soapgu.clashsentinel.ui.diagnosis.DiagnosisScreen
import com.soapgu.clashsentinel.ui.diagnosis.DiagnosisViewModel
import com.soapgu.clashsentinel.ui.eventssettings.EventsSettingsScreen
import com.soapgu.clashsentinel.ui.eventssettings.EventsSettingsSection
import com.soapgu.clashsentinel.ui.eventssettings.EventsSettingsViewModel
import kotlinx.coroutines.flow.merge

private enum class SentinelTab(
    val label: String,
    val title: String,
    val icon: ImageVector,
) {
    DASHBOARD("总览", "Clash Sentinel", Icons.Outlined.MonitorHeart),
    CANDIDATES("候选 IP", "候选 IP 诊断", Icons.Outlined.Dns),
    EVENTS_AND_SETTINGS("事件与设置", "事件与设置", Icons.Outlined.History),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClashSentinelApp(
    dashboardViewModel: DashboardViewModel = hiltViewModel(),
    diagnosisViewModel: DiagnosisViewModel = hiltViewModel(),
    eventsSettingsViewModel: EventsSettingsViewModel = hiltViewModel(),
) {
    val dashboardState by dashboardViewModel.uiState.collectAsStateWithLifecycle()
    val diagnosisState by diagnosisViewModel.uiState.collectAsStateWithLifecycle()
    val eventsSettingsState by eventsSettingsViewModel.uiState.collectAsStateWithLifecycle()

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var selectedSettingsSection by rememberSaveable { mutableStateOf(EventsSettingsSection.EVENTS) }
    val snackbarHostState = remember { SnackbarHostState() }
    val tabs = SentinelTab.entries
    val currentTab = tabs[selectedTabIndex]

    LaunchedEffect(dashboardViewModel, diagnosisViewModel, eventsSettingsViewModel) {
        merge(
            dashboardViewModel.snackbarMessages,
            diagnosisViewModel.snackbarMessages,
            eventsSettingsViewModel.snackbarMessages,
        ).collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val navigateToSettings = {
        selectedSettingsSection = EventsSettingsSection.SETTINGS
        selectedTabIndex = SentinelTab.EVENTS_AND_SETTINGS.ordinal
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = currentTab.title) },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
        when (currentTab) {
            SentinelTab.DASHBOARD -> DashboardScreen(
                uiState = dashboardState,
                onRunHealthCheck = dashboardViewModel::runHealthCheck,
                onRefreshPhysical = dashboardViewModel::refreshPhysicalNetwork,
                onNavigateToDiagnosis = { selectedTabIndex = SentinelTab.CANDIDATES.ordinal },
                onNavigateToSettings = navigateToSettings,
                modifier = Modifier.padding(innerPadding),
            )
            SentinelTab.CANDIDATES -> DiagnosisScreen(
                uiState = diagnosisState,
                onRunDiagnosis = diagnosisViewModel::runDiagnosis,
                onNavigateToSettings = navigateToSettings,
                modifier = Modifier.padding(innerPadding),
            )
            SentinelTab.EVENTS_AND_SETTINGS -> EventsSettingsScreen(
                uiState = eventsSettingsState,
                selectedSection = selectedSettingsSection,
                onSelectSection = { selectedSettingsSection = it },
                onSelectSeverityFilter = eventsSettingsViewModel::setSeverityFilter,
                onUpdateForm = eventsSettingsViewModel::updateForm,
                onSaveSettings = eventsSettingsViewModel::saveSettings,
                onResetDefaultParameters = eventsSettingsViewModel::resetDefaultParameters,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }
}
