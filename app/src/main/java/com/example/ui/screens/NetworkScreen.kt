package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.SignalWifiStatusbar4Bar
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.NetworkSortOption
import com.example.domain.TelemetryCalculators
import com.example.domain.TimeFilter
import com.example.monitoring.PermissionHelper
import com.example.ui.components.AppIconBadge
import com.example.ui.components.DualComparisonBar
import com.example.ui.components.EmptyTelemetryCard
import com.example.ui.components.FilterChipRow
import com.example.ui.components.SectionHeader
import com.example.ui.components.SupremeCard
import com.example.ui.components.TagPill
import com.example.ui.theme.LocalSupremeColors
import com.example.ui.viewmodel.SupremeViewModel

@Composable
fun NetworkScreen(
    viewModel: SupremeViewModel,
    onOpenAppDetail: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ext = LocalSupremeColors.current
    val liveNet by viewModel.liveNetwork.collectAsStateWithLifecycle()
    val timeFilter by viewModel.networkTimeFilter.collectAsStateWithLifecycle()
    val sortOption by viewModel.networkSortOption.collectAsStateWithLifecycle()
    val overview by viewModel.networkOverview.collectAsStateWithLifecycle()
    val apps by viewModel.networkApps.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val includeSystem by viewModel.includeSystemApps.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshNetworkNow(lookbackHours = 48)
    }

    var allowanceInput by remember(settings.monthlyDataAllowanceMb) {
        mutableStateOf(settings.monthlyDataAllowanceMb.toString())
    }
    var cycleDayInput by remember(settings.billingCycleStartDay) {
        mutableStateOf(settings.billingCycleStartDay.toString())
    }

    val totalWifi = overview.wifiBytes ?: 0L
    val totalMobile = overview.mobileBytes ?: 0L
    val wifiDown = overview.wifiRxBytes
    val wifiUp = overview.wifiTxBytes
    val mobDown = overview.mobileRxBytes
    val mobUp = overview.mobileTxBytes
    val totalDown = if (wifiDown != null || mobDown != null) (wifiDown ?: 0L) + (mobDown ?: 0L) else null
    val totalUp = if (wifiUp != null || mobUp != null) (wifiUp ?: 0L) + (mobUp ?: 0L) else null

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("network_screen_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Network Traffic",
                subtitle = "Native NetworkStatsManager & TrafficStats • No VPN interception"
            )
        }

        item {
            SupremeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.SignalWifiStatusbar4Bar, contentDescription = "Connection", tint = ext.cyanAccent)
                        Column {
                            Text(
                                text = liveNet.connectionType,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (liveNet.isConnected) {
                                    if (liveNet.isMetered) "Connected • Metered" else "Connected • Unmetered"
                                } else "Offline",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    TagPill(
                        text = if (liveNet.statsAvailable) "GRANULARITY: HOURLY" else "USAGE ACCESS NEEDED",
                        color = if (liveNet.statsAvailable) ext.emeraldHealthy else ext.amberCharge
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ext.cardBorder.copy(alpha = 0.45f))
                NetRow(
                    "Live Rate (↓ / ↑)",
                    "${TelemetryCalculators.formatBytes(liveNet.rxBytesPerSec)}/s / ${TelemetryCalculators.formatBytes(liveNet.txBytesPerSec)}/s"
                )
                NetRow(
                    "Session Delta (↓ / ↑)",
                    "${TelemetryCalculators.formatBytes(liveNet.sessionDownloadBytes)} / ${TelemetryCalculators.formatBytes(liveNet.sessionUploadBytes)}"
                )

                if (!liveNet.statsAvailable) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ext.amberCharge)
                        Text(
                            "Grant Usage Access for full historical NetworkStatsManager history; live TrafficStats deltas still update while active.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.amberCharge,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { PermissionHelper.openUsageAccessSettings(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Grant Usage Access")
                    }
                }
            }
        }

        item {
            FilterChipRow(
                items = TimeFilter.entries.filter { it != TimeFilter.CUSTOM },
                selected = timeFilter,
                labelProvider = { it.label },
                onSelect = { viewModel.setNetworkTimeFilter(it) }
            )
        }

        item {
            SupremeCard {
                Text("Data Consumption Breakdown", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                Spacer(Modifier.height(8.dp))
                NetRow("Combined Data", TelemetryCalculators.formatBytes(overview.totalNetworkBytes))
                NetRow("Total Download", TelemetryCalculators.formatBytes(totalDown))
                NetRow("Total Upload", TelemetryCalculators.formatBytes(totalUp))
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ext.cardBorder.copy(alpha = 0.45f))
                NetRow("Wi-Fi Download / Upload", "${TelemetryCalculators.formatBytes(wifiDown)} / ${TelemetryCalculators.formatBytes(wifiUp)}")
                NetRow("Mobile Download / Upload", "${TelemetryCalculators.formatBytes(mobDown)} / ${TelemetryCalculators.formatBytes(mobUp)}")
                Spacer(Modifier.height(10.dp))
                DualComparisonBar(
                    leftLabel = "Wi-Fi",
                    leftValueText = TelemetryCalculators.formatBytes(overview.wifiBytes),
                    leftBytes = totalWifi,
                    leftColor = ext.cyanAccent,
                    rightLabel = "Mobile",
                    rightValueText = TelemetryCalculators.formatBytes(overview.mobileBytes),
                    rightBytes = totalMobile,
                    rightColor = ext.violetNetwork
                )
            }
        }

        // Allowance & Billing Cycle Management
        item {
            val mobUsedMb = totalMobile / (1024.0 * 1024.0)
            val allowanceMb = settings.monthlyDataAllowanceMb.coerceAtLeast(1L).toDouble()
            val pctUsed = (mobUsedMb / allowanceMb).toFloat().coerceIn(0f, 1f)
            val remainingMb = (allowanceMb - mobUsedMb).coerceAtLeast(0.0)

            SupremeCard {
                Text("Mobile Data Allowance & Billing Cycle", style = MaterialTheme.typography.titleMedium, color = ext.violetNetwork)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { pctUsed },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (pctUsed * 100f >= settings.mobileWarningThresholdPct) ext.amberCharge else ext.violetNetwork,
                    trackColor = ext.cardBorder
                )
                Spacer(Modifier.height(6.dp))
                NetRow("Used / Allowance", "%.1f MB / %.0f MB".format(mobUsedMb, allowanceMb))
                NetRow("Remaining Allowance", "%.1f MB".format(remainingMb))
                NetRow("Cycle Start Day", "Day ${settings.billingCycleStartDay} of month")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = allowanceInput,
                        onValueChange = { allowanceInput = it.filter(Char::isDigit) },
                        label = { Text("Allowance (MB)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cycleDayInput,
                        onValueChange = { cycleDayInput = it.filter(Char::isDigit) },
                        label = { Text("Cycle Day") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(0.7f)
                    )
                    Button(onClick = {
                        val mb = allowanceInput.toLongOrNull()?.coerceAtLeast(100L) ?: settings.monthlyDataAllowanceMb
                        val day = cycleDayInput.toIntOrNull()?.coerceIn(1, 28) ?: settings.billingCycleStartDay
                        viewModel.updateSettings { it.copy(monthlyDataAllowanceMb = mb, billingCycleStartDay = day) }
                    }) { Text("Save") }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChipRow(
                    items = NetworkSortOption.entries,
                    selected = sortOption,
                    labelProvider = { it.label },
                    onSelect = { viewModel.setNetworkSortOption(it) }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Include system applications", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = includeSystem, onCheckedChange = { viewModel.setIncludeSystemApps(it) })
                }
            }
        }

        val netApps = apps.filter { it.totalNetworkBytes != null }
        if (netApps.isEmpty()) {
            item {
                EmptyTelemetryCard(
                    icon = Icons.Rounded.DataUsage,
                    title = "No App-Level Network Traffic Yet",
                    message = if (overview.totalNetworkBytes != null) {
                        "System/OS traffic was detected (${TelemetryCalculators.formatBytes(overview.totalNetworkBytes)}). Enable 'Include system applications' above to inspect system UIDs."
                    } else {
                        "Traffic records appear here once Usage Access is enabled or active network transfers occur."
                    }
                )
            }
        } else {
            items(netApps, key = { it.packageName }) { app ->
                SupremeCard(onClick = { onOpenAppDetail(app.packageName) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AppIconBadge(app.packageName, app.appName, size = 38.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.appName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "↓ ${TelemetryCalculators.formatBytes(app.totalDownloadBytes)} • " +
                                    "↑ ${TelemetryCalculators.formatBytes(app.totalUploadBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "Wi-Fi: ${TelemetryCalculators.formatBytes(app.totalWifiBytes)} • " +
                                    "Mobile: ${TelemetryCalculators.formatBytes(app.totalMobileBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            TelemetryCalculators.formatBytes(app.totalNetworkBytes),
                            style = MaterialTheme.typography.labelLarge,
                            color = ext.cyanAccent
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NetRow(label: String, value: String) {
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
