package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.ElectricBolt
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.TelemetryCalculators
import com.example.ui.components.AppIconBadge
import com.example.ui.components.BatteryArcGauge
import com.example.ui.components.EmptyTelemetryCard
import com.example.ui.components.MetricMiniTile
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusBadgePill
import com.example.ui.components.SupremeCard
import com.example.ui.components.TagPill
import com.example.ui.theme.LocalSupremeColors
import com.example.ui.viewmodel.SupremeViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: SupremeViewModel,
    onNavigateToUsage: () -> Unit,
    onNavigateToAppDetail: (String) -> Unit,
    onNavigateToSettingsWizard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalSupremeColors.current
    val liveBattery by viewModel.liveBattery.collectAsStateWithLifecycle()
    val todayOverview by viewModel.todayOverview.collectAsStateWithLifecycle()
    val todayApps by viewModel.todayApps.collectAsStateWithLifecycle()
    val predictions by viewModel.runtimePredictions.collectAsStateWithLifecycle()
    val healthStatus by viewModel.monitoringHealth.collectAsStateWithLifecycle()
    val insights by viewModel.insights.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    val timeFormatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("home_screen_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Device Intelligence",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (!settings.setupWizardCompleted || !healthStatus.accessibilityGranted || !healthStatus.usageAccessGranted) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onNavigateToSettingsWizard)
                            .testTag("home_permissions_banner"),
                        color = ext.amberCharge.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = "Permissions", tint = ext.amberCharge)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Complete Monitoring Permissions",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Grant Usage Access & Accessibility for exact foreground attribution.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "Setup",
                                style = MaterialTheme.typography.labelLarge,
                                color = ext.amberCharge
                            )
                        }
                    }
                }
            }
        }

        // 3.1 Live Battery Overview
        item {
            SupremeCard(
                accentBrush = Brush.linearGradient(
                    colors = listOf(
                        ext.cyanAccent.copy(alpha = 0.08f),
                        ext.tealPulse.copy(alpha = 0.03f)
                    )
                )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BatteryArcGauge(
                        percentage = liveBattery.percentage,
                        isCharging = liveBattery.isCharging,
                        statusLabel = liveBattery.statusLabel,
                        powerSource = liveBattery.powerSource
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryRowItem(
                            "Remaining",
                            liveBattery.remainingMah?.let { "%.0f mAh".format(it) } ?: "Unavailable"
                        )
                        TelemetryRowItem(
                            "Live Current",
                            liveBattery.currentMa?.let { "%.0f mA".format(it) } ?: "Unavailable"
                        )
                        TelemetryRowItem(
                            "Voltage",
                            liveBattery.voltageV?.let { "%.2f V".format(it) } ?: "Unavailable"
                        )
                        TelemetryRowItem(
                            "Power",
                            liveBattery.powerW?.let { "%.2f W".format(it) } ?: "Unavailable"
                        )
                        TelemetryRowItem(
                            "Temperature",
                            liveBattery.temperatureC?.let { "%.1f °C".format(it) } ?: "Unavailable"
                        )
                        TelemetryRowItem(
                            "Cycles",
                            liveBattery.cycleCount?.toString() ?: "Unavailable"
                        )
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = ext.cardBorder.copy(alpha = 0.6f)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Session: ${TelemetryCalculators.formatDurationSeconds(liveBattery.activeSessionDurationMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.cyanAccent
                    )
                    Text(
                        text = "Last sample: ${timeFormatter.format(Date(liveBattery.timestampMs))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 3.2 Today's Activity Overview
        item {
            SectionHeader(
                title = "Today's Activity",
                subtitle = "Measured screen-on, attribution, energy & I/O"
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricMiniTile(
                        label = "Screen-On Time",
                        value = TelemetryCalculators.formatDurationSeconds(todayOverview.totalScreenOnMs),
                        icon = Icons.Rounded.Schedule,
                        accentColor = ext.cyanAccent,
                        subtitle = "Avg: ${TelemetryCalculators.formatDurationSeconds(todayOverview.dailyAverageScreenOnMs)}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricMiniTile(
                        label = "App Foreground",
                        value = TelemetryCalculators.formatDurationSeconds(todayOverview.combinedAppForegroundMs),
                        icon = Icons.Rounded.Apps,
                        accentColor = ext.tealPulse,
                        subtitle = "${todayOverview.appsUsedCount} apps • ${todayOverview.totalSessionsCount} sessions",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricMiniTile(
                        label = "Whole Discharge",
                        value = TelemetryCalculators.formatValue(todayOverview.wholeDeviceDischargeMah, 1, "mAh"),
                        icon = Icons.Rounded.BatteryStd,
                        accentColor = ext.coralDischarge,
                        subtitle = "App-attr: ${TelemetryCalculators.formatValue(todayOverview.appAttributedDischargeMah, 1, "mAh")}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricMiniTile(
                        label = "Total Energy",
                        value = TelemetryCalculators.formatValue(todayOverview.totalEnergyJoules, 0, "J"),
                        icon = Icons.Rounded.ElectricBolt,
                        accentColor = ext.amberCharge,
                        subtitle = "Charge sessions: ${todayOverview.chargingSessionsCount}",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricMiniTile(
                        label = "Network Data",
                        value = TelemetryCalculators.formatBytes(todayOverview.totalNetworkBytes),
                        icon = Icons.Rounded.DataUsage,
                        accentColor = ext.violetNetwork,
                        modifier = Modifier.weight(1f)
                    )
                    MetricMiniTile(
                        label = "USB Connections",
                        value = "${todayOverview.usbInsertionsCount}",
                        icon = Icons.Rounded.Usb,
                        accentColor = ext.cyanAccent,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 3.3 Top Applications
        item {
            SectionHeader(
                title = "Top Applications Today",
                subtitle = "Single-focus attributed foreground & energy",
                actionLabel = "View All",
                onAction = onNavigateToUsage
            )
        }
        if (todayApps.isEmpty()) {
            item {
                EmptyTelemetryCard(
                    icon = Icons.Rounded.Apps,
                    title = "No App Foreground Sessions Yet",
                    message = "Use your device normally with Accessibility or Usage Access enabled to populate per-app telemetry."
                )
            }
        } else {
            item {
                SupremeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        todayApps.take(5).forEachIndexed { index, app ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onNavigateToAppDetail(app.packageName) }
                                    .padding(vertical = 4.dp)
                                    .testTag("home_top_app_$index"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                AppIconBadge(app.packageName, app.appName, size = 40.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = app.appName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = TelemetryCalculators.formatDurationSeconds(app.totalForegroundMs),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ext.cyanAccent
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    LinearProgressIndicator(
                                        progress = { (app.shareOfForegroundPct / 100f).coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(4.dp)),
                                        color = ext.cyanAccent,
                                        trackColor = ext.cardBorder
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "${String.format("%.1f", app.shareOfForegroundPct)}% • " +
                                            "${TelemetryCalculators.formatValue(app.attributedMah, 1, "mAh")} • " +
                                            TelemetryCalculators.formatValue(app.attributedEnergyJoules, 0, "J"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (index < todayApps.take(5).lastIndex) {
                                HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.45f))
                            }
                        }
                    }
                }
            }
        }

        // 3.4 Intelligent Runtime Predictions
        item {
            SectionHeader(
                title = "Runtime Predictions",
                subtitle = "Distinguished from measured telemetry"
            )
        }
        item {
            SupremeCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TagPill(
                            text = if (predictions.hasSufficientData) "ESTIMATED FROM MEASUREMENTS" else "INSUFFICIENT DATA",
                            color = if (predictions.hasSufficientData) ext.amberCharge else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(Icons.Rounded.Speed, contentDescription = null, tint = ext.amberCharge, modifier = Modifier.size(18.dp))
                    }
                    Text(
                        text = predictions.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PredictionCell(
                            label = "Rem. Screen-On",
                            seconds = predictions.remainingScreenOnSeconds,
                            modifier = Modifier.weight(1f)
                        )
                        PredictionCell(
                            label = "Rem. Current App",
                            seconds = predictions.remainingCurrentAppSeconds,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PredictionCell(
                            label = "Recent Conditions",
                            seconds = predictions.remainingRecentUsageSeconds,
                            modifier = Modifier.weight(1f)
                        )
                        PredictionCell(
                            label = "Discharge Session",
                            seconds = predictions.remainingDischargeSessionSeconds,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Intelligent Insights Preview
        if (insights.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Intelligent Insights",
                    subtitle = "Derived automatically from your device logs"
                )
            }
            item {
                SupremeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        insights.take(4).forEachIndexed { idx, ins ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = if (ins.isWarning) Icons.Rounded.WarningAmber else Icons.Rounded.Insights,
                                    contentDescription = ins.category,
                                    tint = if (ins.isWarning) ext.amberCharge else ext.tealPulse,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = "${ins.category} • ${ins.title}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = ins.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (idx < insights.take(4).lastIndex) {
                                HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.4f))
                            }
                        }
                    }
                }
            }
        }

        // 3.5 Monitoring Status
        item {
            SectionHeader(
                title = "Monitoring Status",
                subtitle = "Operational subsystem & permission health"
            )
        }
        item {
            SupremeCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusBadgePill("Foreground", healthStatus.foregroundTracking)
                        StatusBadgePill("Screen-Time", healthStatus.screenTimeTracking)
                        StatusBadgePill("Battery", healthStatus.batteryMonitoring)
                        StatusBadgePill("Network", healthStatus.networkMonitoring)
                        StatusBadgePill("USB", healthStatus.usbMonitoring)
                        StatusBadgePill("Service", healthStatus.backgroundService)
                    }
                    HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.45f))
                    Text(
                        text = "Last collection: ${healthStatus.lastCollectionMs?.let { timeFormatter.format(Date(it)) } ?: "None yet"} • " +
                            "Last aggregation: ${healthStatus.lastAggregationMs?.let { timeFormatter.format(Date(it)) } ?: "Pending"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryRowItem(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun PredictionCell(label: String, seconds: Long?, modifier: Modifier = Modifier) {
    val ext = LocalSupremeColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = seconds?.let { TelemetryCalculators.formatDurationSeconds(it * 1000L) } ?: "Unavailable",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = if (seconds != null) ext.amberCharge else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
