package com.example.readmymi.ui.settings

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.readmymi.AppLogger
import com.example.readmymi.PrefsManager
import com.example.readmymi.SensorForegroundService
import com.example.readmymi.mqtt.BatteryOptimizationHelper
import com.example.readmymi.mqtt.MqttConfig
import com.example.readmymi.mqtt.MqttConnectionState
import com.example.readmymi.mqtt.MqttCredentialStore
import com.example.readmymi.mqtt.MqttCredentials
import com.example.readmymi.mqtt.MqttPayloadSerializer
import com.example.readmymi.mqtt.MqttTestResult
import com.example.readmymi.mqtt.MqttTlsFactory
import com.example.readmymi.mqtt.MqttTrustMode
import com.example.readmymi.ui.DropdownSelector
import com.example.readmymi.ui.SettingsCard
import com.example.readmymi.ui.theme.dangerColor
import com.example.readmymi.ui.theme.successColor
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun MqttSettingsCard(
    prefs: PrefsManager,
    scanIntervalSeconds: Int = prefs.scanIntervalSeconds
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialStore = remember { MqttCredentialStore(context) }
    val initialCreds = remember { credentialStore.loadCredentials() }
    val initialCaPem = remember { credentialStore.loadCustomCaPem() }

    val mqttStatus by SensorForegroundService.mqttStatus.collectAsState()
    val liveSensorData by SensorForegroundService.liveSensorData.collectAsState()

    var mqttEnabled by remember { mutableStateOf(prefs.mqttEnabled) }
    var mqttConsentGranted by remember { mutableStateOf(prefs.mqttConsentGranted) }
    var host by remember { mutableStateOf(prefs.mqttHost) }
    var portText by remember { mutableStateOf(prefs.mqttPort.toString()) }
    var username by remember { mutableStateOf(initialCreds.username) }
    var password by remember { mutableStateOf(initialCreds.password) }
    var passwordVisible by remember { mutableStateOf(false) }
    var topicPrefix by remember { mutableStateOf(prefs.mqttTopicPrefix) }
    var publishInterval by remember { mutableStateOf(prefs.mqttPublishIntervalSeconds) }
    var trustMode by remember { mutableStateOf(MqttTrustMode.fromPrefValue(prefs.mqttTrustMode)) }
    var customCaPem by remember { mutableStateOf(initialCaPem) }

    var showConsentDialog by remember { mutableStateOf(false) }
    var pendingActionAfterConsent by remember { mutableStateOf<(() -> Unit)?>(null) }
    var isTesting by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<MqttTestResult?>(null) }

    var isBatteryUnrestricted by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isBatteryUnrestricted = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val pemFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val content = context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.bufferedReader(Charsets.UTF_8).readText()
                }.orEmpty()
                if (content.isNotBlank()) {
                    customCaPem = content.trim()
                    val validation = MqttTlsFactory.validateCaPem(customCaPem)
                    if (validation.isSuccess) {
                        Toast.makeText(
                            context,
                            "Loaded ${validation.getOrNull()} CA certificate(s).",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        Toast.makeText(
                            context,
                            "Imported file does not contain a valid X.509 PEM certificate.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to read certificate: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val dateFormatter = remember {
        DateTimeFormatter.ofPattern("dd.MM HH:mm:ss", Locale.getDefault()).withZone(ZoneId.systemDefault())
    }

    fun sendReloadIntentIfRunning() {
        if (SensorForegroundService.isServiceRunning) {
            try {
                val intent = Intent(context, SensorForegroundService::class.java).apply {
                    action = "MQTT_RELOAD_CONFIG"
                }
                context.startService(intent)
            } catch (e: Exception) {
                AppLogger.log("MQTT", "Failed to notify service of config change: ${e.message}")
            }
        }
    }

    fun persistSettings(enabledOverride: Boolean = mqttEnabled): Boolean {
        val parsedPort = portText.trim().toIntOrNull()
        if (parsedPort == null || parsedPort !in 1..65535) {
            Toast.makeText(context, "Port must be between 1 and 65535.", Toast.LENGTH_LONG).show()
            return false
        }
        val normalizedPrefix = MqttPayloadSerializer.normalizePrefix(topicPrefix)
        topicPrefix = normalizedPrefix
        prefs.mqttEnabled = enabledOverride
        prefs.mqttConsentGranted = mqttConsentGranted
        prefs.mqttHost = host.trim()
        prefs.mqttPort = parsedPort
        prefs.mqttTopicPrefix = normalizedPrefix
        prefs.mqttPublishIntervalSeconds = publishInterval
        prefs.mqttTrustMode = trustMode.prefValue

        credentialStore.saveCredentials(username.trim(), password)
        credentialStore.saveCustomCaPem(customCaPem)
        sendReloadIntentIfRunning()
        return true
    }

    fun buildCurrentConfig(consentOverride: Boolean = mqttConsentGranted): MqttConfig {
        val parsedPort = portText.trim().toIntOrNull() ?: 8883
        val isMatchScan = publishInterval == PrefsManager.MQTT_PUBLISH_INTERVAL_MATCH_SCAN
        val effectiveInterval = if (isMatchScan) scanIntervalSeconds.coerceAtLeast(15) else publishInterval
        return MqttConfig(
            enabled = mqttEnabled,
            consentGranted = consentOverride,
            host = host.trim(),
            port = parsedPort,
            topicPrefix = MqttPayloadSerializer.normalizePrefix(topicPrefix),
            publishIntervalSeconds = effectiveInterval,
            matchScanInterval = isMatchScan,
            trustMode = trustMode,
            customCaPem = customCaPem.trim(),
            clientId = prefs.mqttClientId
        )
    }

    fun triggerTestPublish() {
        isTesting = true
        testResult = null
        val cfg = buildCurrentConfig(consentOverride = true)
        val creds = MqttCredentials(username.trim(), password)
        scope.launch {
            val result = SensorForegroundService.runMqttTestPublish(
                context = context,
                config = cfg,
                credentials = creds,
                latestReading = liveSensorData
            )
            testResult = result
            isTesting = false
        }
    }

    SettingsCard {
        SettingsSectionHeader("MQTT Cloud Publisher", Icons.Default.CloudUpload)

        SwitchRow(
            label = "Enable MQTT Publishing",
            checked = mqttEnabled,
            onCheckedChange = { checked ->
                if (checked && !mqttConsentGranted) {
                    pendingActionAfterConsent = {
                        mqttEnabled = true
                        persistSettings(enabledOverride = true)
                    }
                    showConsentDialog = true
                } else {
                    mqttEnabled = checked
                    prefs.mqttEnabled = checked
                    sendReloadIntentIfRunning()
                }
            }
        )

        // Status summary card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val (statusLabel, statusTint) = when (val s = mqttStatus.state) {
                    is MqttConnectionState.Disabled -> "Disabled" to MaterialTheme.colorScheme.onSurfaceVariant
                    is MqttConnectionState.Disconnected -> "Disconnected" to MaterialTheme.colorScheme.onSurfaceVariant
                    is MqttConnectionState.WaitingForNetwork -> "Waiting for network" to MaterialTheme.colorScheme.secondary
                    is MqttConnectionState.Connecting -> "Connecting over TLS..." to MaterialTheme.colorScheme.primary
                    is MqttConnectionState.Connected -> "Connected (TLS)" to successColor()
                    is MqttConnectionState.Reconnecting -> {
                        val secs = (s.nextRetryDelayMs / 1000L).coerceAtLeast(1L)
                        "Reconnecting (attempt #${s.attempt} in ${secs}s)" to MaterialTheme.colorScheme.tertiary
                    }
                    is MqttConnectionState.Error -> "Config error: ${s.message}" to dangerColor()
                }
                Text(
                    text = "Status: $statusLabel",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = statusTint
                )
                Text(
                    text = "Outbox queue: ${mqttStatus.pendingOutboxCount} reading(s) pending backfill",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                mqttStatus.lastPublishTimestampMs?.let { ts ->
                    Text(
                        text = "Last published: ${dateFormatter.format(Instant.ofEpochMilli(ts))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                mqttStatus.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = "Last error: $err",
                        style = MaterialTheme.typography.bodySmall,
                        color = dangerColor()
                    )
                }
            }
        }

        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            label = { Text("Broker Host (EMQX Serverless)") },
            placeholder = { Text("xxxxx.ala.eu-central-1.emqxsl.com") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = portText,
            onValueChange = { portText = it.filter { ch -> ch.isDigit() } },
            label = { Text("Port (TLS)") },
            placeholder = { Text("8883") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("Username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (passwordVisible) "Hide password" else "Show password"
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        SettingsHint("Username, password, and custom CA PEM are encrypted with Android Keystore.")

        OutlinedTextField(
            value = topicPrefix,
            onValueChange = { topicPrefix = it },
            label = { Text("Topic Prefix") },
            placeholder = { Text("readmymi") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        val previewPrefix = MqttPayloadSerializer.normalizePrefix(topicPrefix)
        SettingsHint(
            "Topics: $previewPrefix/<MAC>/state, $previewPrefix/<MAC>/history, $previewPrefix/status"
        )

        DropdownSelector(
            label = "Publish Interval",
            options = listOf(PrefsManager.MQTT_PUBLISH_INTERVAL_MATCH_SCAN, 15, 30, 60, 120, 300, 600, 900),
            selectedOption = publishInterval,
            optionToString = { s ->
                when (s) {
                    PrefsManager.MQTT_PUBLISH_INTERVAL_MATCH_SCAN ->
                        "Match scan interval (${formatIntervalLabel(scanIntervalSeconds)})"
                    60 -> "60 seconds (Default)"
                    else -> formatIntervalLabel(s)
                }
            },
            onOptionSelected = { publishInterval = it }
        )
        if (publishInterval == PrefsManager.MQTT_PUBLISH_INTERVAL_MATCH_SCAN) {
            SettingsHint(
                "Publishes the first live reading from each scan cycle immediately (currently every ${formatIntervalLabel(scanIntervalSeconds)})."
            )
        }

        DropdownSelector(
            label = "TLS Certificate Trust",
            options = MqttTrustMode.entries,
            selectedOption = trustMode,
            optionToString = { mode ->
                when (mode) {
                    MqttTrustMode.SYSTEM -> "System CAs (Default)"
                    MqttTrustMode.CUSTOM_CA -> "Custom CA Certificate (PEM)"
                }
            },
            onOptionSelected = { trustMode = it }
        )

        if (trustMode == MqttTrustMode.CUSTOM_CA) {
            OutlinedButton(
                onClick = { pemFilePicker.launch(arrayOf("application/x-pem-file", "application/x-x509-ca-cert", "text/plain", "*/*")) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Import CA Certificate (.pem / .crt)")
            }

            OutlinedTextField(
                value = customCaPem,
                onValueChange = { customCaPem = it },
                label = { Text("CA Certificate PEM") },
                placeholder = { Text("-----BEGIN CERTIFICATE-----\n...\n-----END CERTIFICATE-----") },
                minLines = 3,
                maxLines = 6,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                modifier = Modifier.fillMaxWidth()
            )

            val certCount = remember(customCaPem) {
                if (customCaPem.isBlank()) null else MqttTlsFactory.validateCaPem(customCaPem)
            }
            if (certCount != null) {
                if (certCount.isSuccess) {
                    SettingsHint("Valid X.509 PEM (${certCount.getOrNull()} certificate(s) loaded).")
                } else {
                    Text(
                        text = certCount.exceptionOrNull()?.message ?: "Invalid PEM certificate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = dangerColor()
                    )
                }
            }
        }

        // Battery optimization exemption helper
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (isBatteryUnrestricted) Icons.Default.CheckCircle else Icons.Default.BatterySaver,
                    contentDescription = null,
                    tint = if (isBatteryUnrestricted) successColor() else MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isBatteryUnrestricted) "Background Battery: Unrestricted" else "Battery Optimization Active",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (isBatteryUnrestricted) {
                            "Android Doze will not throttle the 24/7 MQTT connection."
                        } else {
                            "Exempt ReadMyMi from battery optimization for reliable 24/7 MQTT keepalive."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!isBatteryUnrestricted) {
                    TextButton(
                        onClick = {
                            try {
                                context.startActivity(BatteryOptimizationHelper.createExemptionIntent(context))
                            } catch (e: Exception) {
                                Toast.makeText(context, "Unable to open battery settings: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    ) {
                        Text("Allow")
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    if (persistSettings()) {
                        Toast.makeText(context, "MQTT settings saved.", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.weight(1f).height(44.dp),
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                Text("Save & Apply", maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    if (!mqttConsentGranted) {
                        pendingActionAfterConsent = { triggerTestPublish() }
                        showConsentDialog = true
                    } else {
                        triggerTestPublish()
                    }
                },
                enabled = !isTesting,
                modifier = Modifier.weight(1f).height(44.dp),
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                if (isTesting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Test Publish", maxLines = 1)
            }
        }

        testResult?.let { res ->
            Text(
                text = res.message,
                style = MaterialTheme.typography.bodySmall,
                color = if (res.success) successColor() else dangerColor()
            )
        }
    }

    if (showConsentDialog) {
        AlertDialog(
            onDismissRequest = {
                showConsentDialog = false
                pendingActionAfterConsent = null
            },
            title = { Text("Opt-In Network Publishing") },
            text = {
                Text(
                    "Enabling MQTT sends your sensor MAC address, temperature, humidity, battery percentage, " +
                        "and reading timestamp over TLS to the broker you configure.\n\n" +
                        "No data leaves your device while MQTT is disabled. Continue?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        mqttConsentGranted = true
                        prefs.mqttConsentGranted = true
                        showConsentDialog = false
                        val pending = pendingActionAfterConsent
                        pendingActionAfterConsent = null
                        pending?.invoke()
                    }
                ) {
                    Text("I Agree & Enable")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showConsentDialog = false
                        pendingActionAfterConsent = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun formatIntervalLabel(seconds: Int): String {
    return when {
        seconds == 60 -> "1 minute"
        seconds >= 60 && seconds % 60 == 0 -> "${seconds / 60} minutes"
        else -> "$seconds seconds"
    }
}
