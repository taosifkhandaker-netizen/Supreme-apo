package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.HistoryCategory
import com.example.domain.FloatingTimerMode
import com.example.domain.TelemetryCalculators
import com.example.monitoring.PermissionHelper
import com.example.ui.components.FilterChipRow
import com.example.ui.components.SectionHeader
import com.example.ui.components.SupremeCard
import com.example.ui.components.TagPill
import com.example.ui.theme.LocalSupremeColors
import com.example.ui.viewmodel.SupremeViewModel
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    viewModel: SupremeViewModel,
    openWizardInitially: Boolean = false,
    onWizardDismissed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ext = LocalSupremeColors.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val health by viewModel.monitoringHealth.collectAsStateWithLifecycle()
    val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()
    val logs by viewModel.monitoringLogs.collectAsStateWithLifecycle()
    val liveBattery by viewModel.liveBattery.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Controls, 1=Overlays, 2=Data&Backup, 3=Alerts&Theme
    var showWizard by remember(openWizardInitially) { mutableStateOf(openWizardInitially) }
    var pendingDeleteCategory by remember { mutableStateOf<HistoryCategory?>(null) }
    var deleteUseCustomRange by remember { mutableStateOf(false) }
    var deleteStartStr by remember { mutableStateOf(LocalDate.now().minusDays(7).toString()) }
    var deleteEndStr by remember { mutableStateOf(LocalDate.now().toString()) }
    var pendingRestoreUri by remember { mutableStateOf<android.net.Uri?>(null) }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.manualRefreshVisibleData()
    }

    val zipBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) viewModel.exportZipBackup(uri)
    }

    val zipRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingRestoreUri = uri
    }

    LaunchedEffect(Unit) {
        viewModel.refreshStorageStats()
    }

    if (showWizard) {
        PermissionWizardDialog(
            health = health,
            onRequestNotifications = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            onOpenUsage = { PermissionHelper.openUsageAccessSettings(context) },
            onOpenAccessibility = { PermissionHelper.openAccessibilitySettings(context) },
            onOpenOverlay = { PermissionHelper.openOverlaySettings(context) },
            onOpenBatteryOpt = { PermissionHelper.openBatteryOptimizationSettings(context) },
            onRefresh = { viewModel.manualRefreshVisibleData() },
            onComplete = {
                viewModel.updateSettings { it.copy(setupWizardCompleted = true) }
                showWizard = false
                onWizardDismissed()
            },
            onDismiss = {
                showWizard = false
                onWizardDismissed()
            }
        )
    }

    if (pendingRestoreUri != null) {
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            title = { Text("Confirm Backup Restoration") },
            text = {
                Text("Supreme ON will verify SHA-256 integrity and compatibility of the selected ZIP archive before importing its records into your local database.")
            },
            confirmButton = {
                Button(onClick = {
                    pendingRestoreUri?.let { viewModel.verifyAndRestoreBackup(it) }
                    pendingRestoreUri = null
                }) { Text("Verify & Restore") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreUri = null }) { Text("Cancel") }
            }
        )
    }

    if (pendingDeleteCategory != null) {
        val cat = pendingDeleteCategory!!
        AlertDialog(
            onDismissRequest = { pendingDeleteCategory = null },
            title = { Text("Delete ${cat.label}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "This action permanently deletes the selected local records. Unrelated categories (such as USB & Charging when clearing Screen-Time) remain intact."
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteUseCustomRange, onCheckedChange = { deleteUseCustomRange = it })
                        Text("Limit deletion to custom date range")
                    }
                    if (deleteUseCustomRange) {
                        OutlinedTextField(
                            value = deleteStartStr,
                            onValueChange = { deleteStartStr = it },
                            label = { Text("Start (YYYY-MM-DD)") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = deleteEndStr,
                            onValueChange = { deleteEndStr = it },
                            label = { Text("End (YYYY-MM-DD)") },
                            singleLine = true
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = ext.coralDischarge),
                    onClick = {
                        val s = if (deleteUseCustomRange) runCatching { LocalDate.parse(deleteStartStr) }.getOrNull() else null
                        val e = if (deleteUseCustomRange) runCatching { LocalDate.parse(deleteEndStr) }.getOrNull() else null
                        viewModel.deleteHistory(cat, s, e)
                        pendingDeleteCategory = null
                    }
                ) { Text("Confirm Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteCategory = null }) { Text("Cancel") }
            }
        )
    }

    val fmt = remember { SimpleDateFormat("MMM dd HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_screen_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Settings & Controls",
                subtitle = "Permissions, overlays, backups & offline privacy"
            )
        }

        item {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Monitor") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Overlays") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Data") })
                Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Alerts") })
            }
        }

        when (selectedTab) {
            0 -> {
                item {
                    SupremeCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Permission Setup Wizard", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                                Text(
                                    "Accessibility: ${if (health.accessibilityGranted) "Granted" else "Needed"} • " +
                                        "Usage: ${if (health.usageAccessGranted) "Granted" else "Needed"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(
                                onClick = { showWizard = true },
                                modifier = Modifier.testTag("open_permission_wizard_btn")
                            ) {
                                Text("Wizard")
                            }
                        }
                    }
                }

                item {
                    SupremeCard {
                        Text("Independent Monitoring Subsystems", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                        Spacer(Modifier.height(6.dp))
                        SettingToggleRow("Application Foreground Tracking", "Accessibility & Usage reconciliation", settings.foregroundTrackingEnabled) { v ->
                            viewModel.updateSettings { it.copy(foregroundTrackingEnabled = v) }
                        }
                        SettingToggleRow("Screen-Time Tracking", "Screen-on & screen-off boundary intervals", settings.screenTimeTrackingEnabled) { v ->
                            viewModel.updateSettings { it.copy(screenTimeTrackingEnabled = v) }
                        }
                        SettingToggleRow("Battery Monitoring", "Voltage, current, power, sessions & health", settings.batteryMonitoringEnabled) { v ->
                            viewModel.updateSettings { it.copy(batteryMonitoringEnabled = v) }
                        }
                        SettingToggleRow("Network Monitoring", "Wi-Fi & mobile traffic via NetworkStatsManager", settings.networkMonitoringEnabled) { v ->
                            viewModel.updateSettings { it.copy(networkMonitoringEnabled = v) }
                        }
                        SettingToggleRow("USB Peripheral Monitoring", "Event-driven USB attach/detach history", settings.usbMonitoringEnabled) { v ->
                            viewModel.updateSettings { it.copy(usbMonitoringEnabled = v) }
                        }
                        SettingToggleRow("Automatic Recovery", "Recover monitoring after reboot or service termination", settings.autoRecoveryEnabled) { v ->
                            viewModel.updateSettings { it.copy(autoRecoveryEnabled = v) }
                        }
                        SettingToggleRow("Automatic UI Refresh", "Background monitoring runs independently when off", settings.autoUiRefreshEnabled) { v ->
                            viewModel.updateSettings { it.copy(autoUiRefreshEnabled = v) }
                        }
                    }
                }

                item {
                    SupremeCard {
                        Text("Xiaomi HyperOS & Background Execution", style = MaterialTheme.typography.titleMedium, color = ext.amberCharge)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Android OEMs (such as HyperOS/MIUI) may restrict background services after task removal or deep sleep. Enable Unrestricted Battery and Autostart in system settings for best reliability; force-stopping the app via system settings halts all monitoring until reopened.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { PermissionHelper.openBatteryOptimizationSettings(context) }) {
                                Text("Battery Unrestricted")
                            }
                            OutlinedButton(onClick = { PermissionHelper.openAppDetailsSettings(context) }) {
                                Text("App Info / Autostart")
                            }
                        }
                    }
                }
            }
            1 -> {
                item {
                    if (!health.overlayGranted) {
                        SupremeCard {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ext.amberCharge)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Display Over Other Apps Required", style = MaterialTheme.typography.titleSmall)
                                    Text("Grant overlay permission to display Floating Timer and Floating Info Window above other apps.", style = MaterialTheme.typography.bodySmall)
                                }
                                Button(onClick = { PermissionHelper.openOverlaySettings(context) }) { Text("Grant") }
                            }
                        }
                    }
                }

                // Floating Timer Customization & Preview
                item {
                    var timerTextHex by remember(settings.timerTextHex) { mutableStateOf(settings.timerTextHex) }
                    var timerBgHex by remember(settings.timerBgHex) { mutableStateOf(settings.timerBgHex) }

                    SupremeCard {
                        Text("Floating Timer (4-Row Values-Only)", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                        Spacer(Modifier.height(6.dp))
                        SettingToggleRow("Enable Floating Timer", "Tap cycles A/B/C; 2s tap-and-hold toggles Mode D", settings.floatingTimerEnabled) { v ->
                            viewModel.updateSettings { it.copy(floatingTimerEnabled = v) }
                        }
                        SettingToggleRow("Compact Time Format", "HH:MM or +MM:SS (<1h) instead of HH:MM:SS", settings.timerCompactFormat) { v ->
                            viewModel.updateSettings { it.copy(timerCompactFormat = v) }
                        }
                        SettingToggleRow("Show Background", "Hex background behind floating timer", settings.timerBgEnabled) { v ->
                            viewModel.updateSettings { it.copy(timerBgEnabled = v) }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text("Direct Mode Selection", style = MaterialTheme.typography.labelLarge)
                        FilterChipRow(
                            items = FloatingTimerMode.entries,
                            selected = settings.floatingTimerMode,
                            labelProvider = { "${it.code}: ${it.title}" },
                            onSelect = { m ->
                                if (m == FloatingTimerMode.MODE_D_ACTIVATION) viewModel.activateOrToggleModeD()
                                else viewModel.updateSettings { it.copy(floatingTimerMode = m, previousStandardMode = m) }
                            }
                        )

                        Spacer(Modifier.height(8.dp))
                        // Live Preview of 4-row values-only timer
                        val previewColor = runCatching { Color(android.graphics.Color.parseColor(timerTextHex)) }.getOrDefault(ext.cyanAccent)
                        val previewBg = runCatching { Color(android.graphics.Color.parseColor(timerBgHex)) }.getOrDefault(MaterialTheme.colorScheme.surface)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (settings.timerBgEnabled) previewBg.copy(alpha = settings.timerOpacity) else Color.Transparent,
                            border = BorderStroke(1.dp, previewColor.copy(alpha = 0.45f))
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                val weight = if (settings.timerFontWeight >= 600) FontWeight.Bold else FontWeight.Normal
                                val sz = settings.timerTextSizeSp.sp
                                Text("${settings.floatingTimerMode.code} 142.5", color = previewColor, fontSize = sz, fontWeight = weight, fontFamily = FontFamily.Monospace)
                                Text(TelemetryCalculators.formatFloatingDuration(3_752_000L, settings.timerCompactFormat), color = previewColor, fontSize = sz, fontWeight = weight, fontFamily = FontFamily.Monospace)
                                Text("2.41", color = previewColor, fontSize = sz, fontWeight = weight, fontFamily = FontFamily.Monospace)
                                Text(TelemetryCalculators.formatFloatingDuration(14_400_000L, settings.timerCompactFormat), color = previewColor, fontSize = sz, fontWeight = weight, fontFamily = FontFamily.Monospace)
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = timerTextHex,
                                onValueChange = { timerTextHex = it },
                                label = { Text("Text Hex") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = timerBgHex,
                                onValueChange = { timerBgHex = it },
                                label = { Text("Bg Hex") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = {
                                viewModel.updateSettings { it.copy(timerTextHex = timerTextHex, timerBgHex = timerBgHex) }
                            }) { Text("Apply") }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text("Text Size: ${settings.timerTextSizeSp.toInt()} sp", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = settings.timerTextSizeSp,
                            onValueChange = { v -> viewModel.updateSettings { it.copy(timerTextSizeSp = v) } },
                            valueRange = 10f..22f
                        )
                        Text("Opacity: ${(settings.timerOpacity * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = settings.timerOpacity,
                            onValueChange = { v -> viewModel.updateSettings { it.copy(timerOpacity = v) } },
                            valueRange = 0.25f..1.0f
                        )
                    }
                }

                // Floating Information Window Customization
                item {
                    var infoRows by remember(settings.infoRowsConfig) { mutableStateOf(settings.infoRowsConfig) }
                    SupremeCard {
                        Text("Floating Information Window", style = MaterialTheme.typography.titleMedium, color = ext.tealPulse)
                        Spacer(Modifier.height(6.dp))
                        SettingToggleRow("Enable Floating Info Window", "Independent customizable multi-metric window", settings.floatingInfoEnabled) { v ->
                            viewModel.updateSettings { it.copy(floatingInfoEnabled = v) }
                        }
                        SettingToggleRow("Value-Only Display", "Hide metric labels", settings.infoValueOnly) { v ->
                            viewModel.updateSettings { it.copy(infoValueOnly = v) }
                        }
                        SettingToggleRow("Icon-Based Display", "Show metric glyph symbols", settings.infoShowIcons) { v ->
                            viewModel.updateSettings { it.copy(infoShowIcons = v) }
                        }
                        SettingToggleRow("Non-Touchable Pass-Through", "Touches pass through to underlying apps", settings.infoPassThrough) { v ->
                            viewModel.updateSettings { it.copy(infoPassThrough = v) }
                        }
                        SettingToggleRow("Automatic Corner Shifting", "Rotates corners every ${settings.infoCornerIntervalSec}s", settings.infoAutoCornerShift) { v ->
                            viewModel.updateSettings { it.copy(infoAutoCornerShift = v) }
                        }

                        OutlinedTextField(
                            value = infoRows,
                            onValueChange = { infoRows = it },
                            label = { Text("Rows (BATTERY_PCT,POWER_W,CURRENT_MA,TEMP_C,VOLTAGE_V,SCREEN_TIME,FOREGROUND_APP)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Button(onClick = { viewModel.updateSettings { it.copy(infoRowsConfig = infoRows) } }) {
                            Text("Save Info Rows")
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Window Width: ${settings.infoWidthDp} dp • Height: ${settings.infoHeightDp} dp", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = settings.infoWidthDp.toFloat(),
                            onValueChange = { v -> viewModel.updateSettings { it.copy(infoWidthDp = v.toInt()) } },
                            valueRange = 120f..300f
                        )
                        Slider(
                            value = settings.infoHeightDp.toFloat(),
                            onValueChange = { v -> viewModel.updateSettings { it.copy(infoHeightDp = v.toInt()) } },
                            valueRange = 80f..320f
                        )
                        Text("Corner Shift Interval: ${settings.infoCornerIntervalSec}s", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = settings.infoCornerIntervalSec.toFloat(),
                            onValueChange = { v -> viewModel.updateSettings { it.copy(infoCornerIntervalSec = v.toInt()) } },
                            valueRange = 5f..60f
                        )
                        Text("Live Preview: ${liveBattery.percentage}% • ${TelemetryCalculators.formatValue(liveBattery.powerW, 2, "W")}", style = MaterialTheme.typography.labelSmall, color = ext.cyanAccent)
                    }
                }
            }
            2 -> {
                // Storage & Aggregation Dashboard
                item {
                    SupremeCard {
                        Text("Local SQLite Storage & Retention", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                        Spacer(Modifier.height(8.dp))
                        val st = storageStats
                        DataStatRow("Database Size", TelemetryCalculators.formatBytes(st?.databaseBytes))
                        DataStatRow("Total Historical Records", "${st?.totalRecords ?: 0}")
                        DataStatRow("Temporary Raw Records (24h)", "${st?.temporaryRawRecords ?: 0}")
                        DataStatRow("Permanent Aggregates", "${st?.aggregateRecords ?: 0}")
                        DataStatRow("Battery Sessions & Health", "${st?.batterySessionRecords ?: 0}")
                        DataStatRow("USB & Charging Events", "${st?.usbAndPowerRecords ?: 0}")
                        DataStatRow(
                            "Last Aggregation",
                            st?.lastAggregationMs?.takeIf { it > 0L }?.let { fmt.format(Date(it)) } ?: "Not run yet"
                        )
                        DataStatRow(
                            "Last Backup",
                            st?.lastBackupMs?.takeIf { it > 0L }?.let { fmt.format(Date(it)) } ?: "Never"
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { viewModel.runAggregationNow() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Run Aggregation & Safe 24h Cleanup Now")
                        }
                    }
                }

                // ZIP Backup & Restore
                item {
                    SupremeCard {
                        Text("Full ZIP Backup & Restoration", style = MaterialTheme.typography.titleMedium, color = ext.tealPulse)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Exports all databases, aggregates, health records, USB/charging history, and settings with SHA-256 verification.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { zipBackupLauncher.launch("supreme_on_backup.zip") },
                                modifier = Modifier.weight(1f).testTag("backup_zip_button")
                            ) {
                                Icon(Icons.Rounded.Backup, contentDescription = null)
                                Text(" Backup ZIP")
                            }
                            OutlinedButton(
                                onClick = { zipRestoreLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                                modifier = Modifier.weight(1f).testTag("restore_zip_button")
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null)
                                Text(" Restore ZIP")
                            }
                        }
                    }
                }

                // Independent History Deletion
                item {
                    SupremeCard {
                        Text("Independent History Management", style = MaterialTheme.typography.titleMedium, color = ext.coralDischarge)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Delete individual subsystems or custom date ranges without affecting unrelated history.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        HistoryCategory.entries.forEach { cat ->
                            OutlinedButton(
                                onClick = { pendingDeleteCategory = cat },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = if (cat == HistoryCategory.ALL) ext.coralDischarge else MaterialTheme.colorScheme.onSurface
                                )
                            ) {
                                Icon(Icons.Rounded.DeleteForever, contentDescription = null)
                                Text(" Delete ${cat.label}", modifier = Modifier.weight(1f).padding(start = 6.dp))
                            }
                        }
                    }
                }

                // Privacy Guarantee & Recovery Logs
                item {
                    SupremeCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Security, contentDescription = null, tint = ext.emeraldHealthy)
                            Text("Offline Privacy Architecture", style = MaterialTheme.typography.titleMedium, color = ext.emeraldHealthy)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Supreme ON operates 100% offline. No passwords, typed text, messages, or screen contents are ever collected or transmitted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (logs.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ext.cardBorder.copy(alpha = 0.4f))
                            Text("Recent Recovery & System Logs", style = MaterialTheme.typography.labelLarge)
                            logs.take(8).forEach { l ->
                                Text(
                                    "${fmt.format(Date(l.timestampMs))} [${l.subsystem}] ${l.details}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
            3 -> {
                item {
                    SupremeCard {
                        Text("Appearance Theme", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                        Spacer(Modifier.height(8.dp))
                        FilterChipRow(
                            items = listOf("DARK", "LIGHT", "SYSTEM"),
                            selected = settings.themeMode,
                            labelProvider = { it },
                            onSelect = { mode -> viewModel.updateSettings { it.copy(themeMode = mode) } }
                        )
                    }
                }
                item {
                    SupremeCard {
                        Text("Optional Intelligence Notifications", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                        Spacer(Modifier.height(6.dp))
                        SettingToggleRow("Excessive Daily Screen Time", "Alert after ${settings.excessiveScreenTimeHours}h", settings.notifyExcessiveScreenTime) { v ->
                            viewModel.updateSettings { it.copy(notifyExcessiveScreenTime = v) }
                        }
                        SettingToggleRow("High Application Usage", "Alert on sustained single-app sessions", settings.notifyHighAppUsage) { v ->
                            viewModel.updateSettings { it.copy(notifyHighAppUsage = v) }
                        }
                        SettingToggleRow("High Mobile Data Consumption", "Alert when daily mobile threshold exceeded", settings.notifyHighMobileData) { v ->
                            viewModel.updateSettings { it.copy(notifyHighMobileData = v) }
                        }
                        SettingToggleRow("Monthly Data Threshold", "Alert at ${settings.mobileWarningThresholdPct}% of allowance", settings.notifyMonthlyDataThreshold) { v ->
                            viewModel.updateSettings { it.copy(notifyMonthlyDataThreshold = v) }
                        }
                        SettingToggleRow("High Battery Temperature", "Alert when temperature >= 43°C", settings.notifyHighBatteryTemp) { v ->
                            viewModel.updateSettings { it.copy(notifyHighBatteryTemp = v) }
                        }
                        SettingToggleRow("Unusual Battery Discharge", "Alert on abnormal drain rate", settings.notifyUnusualDischarge) { v ->
                            viewModel.updateSettings { it.copy(notifyUnusualDischarge = v) }
                        }
                        SettingToggleRow("Monitoring Interruptions", "Alert if background collection pauses", settings.notifyMonitoringInterruption) { v ->
                            viewModel.updateSettings { it.copy(notifyMonitoringInterruption = v) }
                        }
                        SettingToggleRow("Permission Revocation", "Alert if Accessibility or Usage Access is revoked", settings.notifyPermissionRevocation) { v ->
                            viewModel.updateSettings { it.copy(notifyPermissionRevocation = v) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionWizardDialog(
    health: com.example.domain.MonitoringHealthStatus,
    onRequestNotifications: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenBatteryOpt: () -> Unit,
    onRefresh: () -> Unit,
    onComplete: () -> Unit,
    onDismiss: () -> Unit
) {
    val ext = LocalSupremeColors.current
    var step by remember { mutableIntStateOf(0) }

    val steps = listOf(
        Triple("1. Usage Access", "Required for NetworkStatsManager traffic & UsageEvents reconciliation.", health.usageAccessGranted),
        Triple("2. Accessibility Service", "Primary engine for single-app foreground attribution (reads package names only, zero screen text).", health.accessibilityGranted),
        Triple("3. Notifications", "Keeps persistent low-power telemetry service reliable & delivers optional alerts.", health.notificationsGranted),
        Triple("4. Display Over Other Apps", "Required only if you enable the Floating Timer or Floating Info Window.", health.overlayGranted),
        Triple("5. Battery Optimization", "Helps prevent premature background termination during long monitoring sessions.", health.ignoringBatteryOptimizations)
    )
    val (title, desc, granted) = steps[step]

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Supreme ON Setup Wizard", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                Text(desc, style = MaterialTheme.typography.bodySmall)
                TagPill(
                    text = if (granted) "STATUS: GRANTED" else "STATUS: ACTION NEEDED",
                    color = if (granted) ext.emeraldHealthy else ext.amberCharge
                )
                Button(
                    onClick = {
                        when (step) {
                            0 -> onOpenUsage()
                            1 -> onOpenAccessibility()
                            2 -> onRequestNotifications()
                            3 -> onOpenOverlay()
                            4 -> onOpenBatteryOpt()
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (granted) "Open Settings Again" else "Grant Permission")
                }
                TextButton(onClick = onRefresh, modifier = Modifier.align(Alignment.End)) {
                    Text("Re-check Status")
                }
            }
        },
        confirmButton = {
            if (step < steps.lastIndex) {
                Button(onClick = { step++ }) { Text("Next") }
            } else {
                Button(onClick = onComplete) { Text("Finish") }
            }
        },
        dismissButton = {
            if (step > 0) {
                TextButton(onClick = { step-- }) { Text("Back") }
            } else {
                TextButton(onClick = onComplete) { Text("Skip") }
            }
        }
    )
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DataStatRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}
