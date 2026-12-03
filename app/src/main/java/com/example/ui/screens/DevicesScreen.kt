package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.TelemetryCalculators
import com.example.domain.UsbPeriodFilter
import com.example.ui.components.EmptyTelemetryCard
import com.example.ui.components.FilterChipRow
import com.example.ui.components.MetricMiniTile
import com.example.ui.components.SectionHeader
import com.example.ui.components.SupremeCard
import com.example.ui.components.TagPill
import com.example.ui.theme.LocalSupremeColors
import com.example.ui.viewmodel.SupremeViewModel
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale

@Composable
fun DevicesScreen(
    viewModel: SupremeViewModel,
    modifier: Modifier = Modifier
) {
    val ext = LocalSupremeColors.current
    val usbDevices by viewModel.usbDevices.collectAsStateWithLifecycle()
    val usbHistory by viewModel.usbHistory.collectAsStateWithLifecycle()
    val powerEvents by viewModel.powerEvents.collectAsStateWithLifecycle()
    val periodFilter by viewModel.usbPeriodFilter.collectAsStateWithLifecycle()

    var selectedDeviceKey by remember(usbDevices) { mutableStateOf(usbDevices.firstOrNull()?.deviceKey) }
    var dropdownExpanded by remember { mutableStateOf(false) }

    val csvExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            viewModel.exportUsbAndChargingCsv(uri)
        }
    }

    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
    val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
    val monthStart = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()

    val insertionsToday = usbHistory.count { it.attachedAtMs >= todayStart }
    val insertionsWeek = usbHistory.count { it.attachedAtMs >= weekStart }
    val insertionsMonth = usbHistory.count { it.attachedAtMs >= monthStart }
    val insertionsLifetime = usbHistory.size
    val activeUsbCount = usbDevices.count { it.isCurrentlyConnected }

    val filteredHistory = when (periodFilter) {
        UsbPeriodFilter.TODAY -> usbHistory.filter { it.attachedAtMs >= todayStart }
        UsbPeriodFilter.THIS_WEEK -> usbHistory.filter { it.attachedAtMs >= weekStart }
        UsbPeriodFilter.THIS_MONTH -> usbHistory.filter { it.attachedAtMs >= monthStart }
        UsbPeriodFilter.LIFETIME -> usbHistory
    }

    val selectedDevice = usbDevices.firstOrNull { it.deviceKey == selectedDeviceKey } ?: usbDevices.firstOrNull()
    val fmt = remember { SimpleDateFormat("MMM dd HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("devices_screen_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "USB & External Power",
                subtitle = "Independent USB peripheral and power-source tracking"
            )
        }

        // Export CSV button
        item {
            Button(
                onClick = { csvExporter.launch("supreme_on_usb_charging_history.csv") },
                modifier = Modifier.fillMaxWidth().testTag("export_usb_csv_button")
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null)
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text("Export USB and Charging History as CSV")
            }
        }

        // USB Connection Statistics
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricMiniTile(
                    label = "Connected Now",
                    value = "$activeUsbCount",
                    icon = Icons.Rounded.Usb,
                    accentColor = ext.cyanAccent,
                    subtitle = "${usbDevices.size} unique models",
                    modifier = Modifier.weight(1f)
                )
                MetricMiniTile(
                    label = "USB Insertions",
                    value = "$insertionsLifetime",
                    icon = Icons.Rounded.Usb,
                    accentColor = ext.tealPulse,
                    subtitle = "Today $insertionsToday • Wk $insertionsWeek • Mo $insertionsMonth",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            FilterChipRow(
                items = UsbPeriodFilter.entries,
                selected = periodFilter,
                labelProvider = { it.label },
                onSelect = { viewModel.setUsbPeriodFilter(it) }
            )
        }

        // Individual USB Device Tracking Dropdown
        item {
            SupremeCard {
                Text("Individual USB Device Tracking", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                Spacer(Modifier.height(8.dp))
                if (usbDevices.isEmpty()) {
                    Text(
                        "No USB peripherals observed yet. Attach any USB-OTG device to track descriptors and durations.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Box {
                        OutlinedButton(
                            onClick = { dropdownExpanded = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(selectedDevice?.deviceName ?: "Select USB Device", modifier = Modifier.weight(1f))
                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Select device")
                        }
                        DropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false }
                        ) {
                            usbDevices.forEach { dev ->
                                DropdownMenuItem(
                                    text = { Text("${dev.deviceName} (0x%04X:0x%04X)".format(dev.vendorId, dev.productId)) },
                                    onClick = {
                                        selectedDeviceKey = dev.deviceKey
                                        dropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    if (selectedDevice != null) {
                        val devHistory = usbHistory.filter { it.deviceKey == selectedDevice.deviceKey }
                        val durToday = devHistory.filter { it.attachedAtMs >= todayStart }.sumOf { it.durationMs }
                        val durMonth = devHistory.filter { it.attachedAtMs >= monthStart }.sumOf { it.durationMs }

                        Spacer(Modifier.height(10.dp))
                        DevRow("Vendor / Product ID", "0x%04X / 0x%04X".format(selectedDevice.vendorId, selectedDevice.productId))
                        DevRow("Category", selectedDevice.categoryName)
                        DevRow("Insertions", "${selectedDevice.totalInsertions}")
                        DevRow("Duration Today", TelemetryCalculators.formatDurationSeconds(durToday))
                        DevRow("Duration This Month", TelemetryCalculators.formatDurationSeconds(durMonth))
                        DevRow("Lifetime Duration", TelemetryCalculators.formatDurationSeconds(selectedDevice.totalConnectedMs))
                        DevRow("Status", if (selectedDevice.isCurrentlyConnected) "Connected" else "Disconnected")
                        DevRow("Last Connected", fmt.format(Date(selectedDevice.lastConnectedAtMs)))
                        Text(
                            text = selectedDevice.identityNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
        }

        // USB Connection History
        item {
            SectionHeader("USB Connection History", "${filteredHistory.size} event(s) in ${periodFilter.label}")
        }
        if (filteredHistory.isEmpty()) {
            item {
                EmptyTelemetryCard(
                    icon = Icons.Rounded.Usb,
                    title = "No USB Peripheral Events",
                    message = "USB attach and detach broadcasts are captured independently from battery charging."
                )
            }
        } else {
            items(filteredHistory, key = { it.id }) { event ->
                SupremeCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(event.deviceName, style = MaterialTheme.typography.titleSmall)
                        TagPill(
                            text = when {
                                event.detachedAtMs == null -> "CONNECTED"
                                event.isEstimatedDisconnect -> "EST. DISCONNECT"
                                else -> "DETACHED"
                            },
                            color = if (event.detachedAtMs == null) ext.emeraldHealthy
                            else if (event.isEstimatedDisconnect) ext.amberCharge
                            else ext.cyanAccent
                        )
                    }
                    Text(
                        "${event.categoryName} • VID 0x%04X PID 0x%04X".format(event.vendorId, event.productId),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Attached: ${fmt.format(Date(event.attachedAtMs))} • " +
                            "Dur: ${TelemetryCalculators.formatDurationSeconds(event.durationMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // External Power & Charging History (Independent)
        item {
            SectionHeader("External Power & Charging", "AC / USB / Wireless power sources")
        }
        if (powerEvents.isEmpty()) {
            item {
                EmptyTelemetryCard(
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = "No External Power Sessions",
                    message = "Charging events are tracked separately from USB data peripherals. Android does not expose charger brand/model."
                )
            }
        } else {
            items(powerEvents.take(40), key = { it.id }) { p ->
                SupremeCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Power Source: ${p.powerSource}", style = MaterialTheme.typography.titleSmall, color = ext.tealPulse)
                        Text("${p.initialPct}% -> ${p.finalPct ?: p.initialPct}%", style = MaterialTheme.typography.labelMedium)
                    }
                    Text(
                        "Start: ${fmt.format(Date(p.startTimeMs))} • Dur: ${TelemetryCalculators.formatDurationSeconds(p.durationMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun DevRow(label: String, value: String) {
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
