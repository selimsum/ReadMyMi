package com.example.readmymi.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.readmymi.PrefsManager
import com.example.readmymi.ui.settings.AlertSettingsCard
import com.example.readmymi.ui.settings.DataSettingsCard
import com.example.readmymi.ui.settings.DeviceCard
import com.example.readmymi.ui.settings.DiagnosticsCard
import com.example.readmymi.ui.settings.DisplaySettingsCard
import com.example.readmymi.ui.settings.MqttSettingsCard
import com.example.readmymi.ui.settings.ScanSettingsCard
import com.example.readmymi.ui.settings.ServiceCard



@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    prefs: PrefsManager,
    lastMac: String,
    isServiceRunning: Boolean,
    onStartService: () -> Unit,
    onStopService: () -> Unit,
    onShowAbout: () -> Unit,
    onClearLastMac: () -> Unit,
    onRunSetupWizard: () -> Unit = onClearLastMac,
    onBack: () -> Unit
) {
    var tempUnit by remember { mutableStateOf(prefs.tempUnit) }
    var scanIntervalSeconds by remember { mutableStateOf(prefs.scanIntervalSeconds) }

    BackHandler { onBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                DeviceCard(
                    prefs = prefs,
                    lastMac = lastMac,
                    onClearLastMac = onClearLastMac,
                    onRunSetupWizard = onRunSetupWizard
                )
            }
            item {
                ScanSettingsCard(
                    prefs = prefs,
                    onScanIntervalChange = { scanIntervalSeconds = it }
                )
            }
            item {
                DisplaySettingsCard(
                    prefs = prefs,
                    tempUnit = tempUnit,
                    onTempUnitChange = { tempUnit = it }
                )
            }
            item { AlertSettingsCard(prefs = prefs, tempUnit = tempUnit) }
            item { DataSettingsCard(prefs) }
            item { MqttSettingsCard(prefs = prefs, scanIntervalSeconds = scanIntervalSeconds) }
            item { DiagnosticsCard(prefs, lastMac) }
            item {
                ServiceCard(
                    isServiceRunning = isServiceRunning,
                    onStartService = onStartService,
                    onStopService = onStopService,
                    onShowAbout = onShowAbout
                )
            }
        }
    }
}
