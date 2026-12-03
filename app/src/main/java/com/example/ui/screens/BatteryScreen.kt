package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.BatterySessionEntity
import com.example.data.db.RawBatterySampleEntity
import com.example.domain.AppSortOption
import com.example.domain.TelemetryCalculators
import com.example.ui.components.AppIconBadge
import com.example.ui.components.BatteryArcGauge
import com.example.ui.components.EmptyTelemetryCard
import com.example.ui.components.FilterChipRow
import com.example.ui.components.LineChartSeriesPoint
import com.example.ui.components.SectionHeader
import com.example.ui.components.SupremeCard
import com.example.ui.components.TagPill
import com.example.ui.components.TelemetryLineChart
import com.example.ui.theme.LocalSupremeColors
import com.example.ui.viewmodel.SupremeViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun BatteryScreen(
    viewModel: SupremeViewModel,
    onOpenSessionDetail: (Long) -> Unit,
    onOpenAppDetail: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalSupremeColors.current
    val live by viewModel.liveBattery.collectAsStateWithLifecycle()
    val sessions by viewModel.batterySessions.collectAsStateWithLifecycle()
    val capacity by viewModel.capacitySummary.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val todayOverview by viewModel.todayOverview.collectAsStateWithLifecycle()
    val todayApps by viewModel.todayApps.collectAsStateWithLifecycle()
    val includeSystem by viewModel.includeSystemApps.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Live, 1=Sessions, 2=Health, 3=Attribution
    var attributionSort by remember { mutableStateOf(AppSortOption.BATTERY_MAH) }
    var designCapInput by remember(settings.designCapacityMah) {
        mutableStateOf(settings.designCapacityMah?.toInt()?.toString() ?: "")
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("battery_screen_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Battery Intelligence",
                subtitle = "Live telemetry, sessions, capacity health & attribution"
            )
        }

        item {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Live") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Sessions") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Health") })
                Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Apps") })
            }
        }

        when (selectedTab) {
            0 -> {
                item {
                    SupremeCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BatteryArcGauge(
                                percentage = live.percentage,
                                isCharging = live.isCharging,
                                statusLabel = live.statusLabel,
                                powerSource = live.powerSource
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                BatteryStatRow("Remaining", live.remainingMah?.let { "%.0f mAh".format(it) } ?: "Unavailable")
                                BatteryStatRow("Current Flow", live.currentMa?.let { "%.0f mA".format(it) } ?: "Unavailable")
                                BatteryStatRow("Voltage", live.voltageV?.let { "%.3f V".format(it) } ?: "Unavailable")
                                BatteryStatRow("Instant Power", live.powerW?.let { "%.2f W".format(it) } ?: "Unavailable")
                                BatteryStatRow("Temperature", live.temperatureC?.let { "%.1f °C".format(it) } ?: "Unavailable")
                                BatteryStatRow("Health Flag", live.healthStatusLabel)
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = ext.cardBorder.copy(alpha = 0.5f))
                        BatteryStatRow("Active Session", TelemetryCalculators.formatDurationSeconds(live.activeSessionDurationMs))
                        BatteryStatRow("Session Screen-On", TelemetryCalculators.formatDurationSeconds(live.activeScreenOnDurationMs))
                        BatteryStatRow("Session Screen-Off", TelemetryCalculators.formatDurationSeconds(live.activeScreenOffDurationMs))
                    }
                }

                item {
                    SupremeCard {
                        Text("Sampling Rate Configuration", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                        Spacer(Modifier.height(6.dp))
                        FilterChipRow(
                            items = listOf(1, 2, 5, 10, 15, 30, 60),
                            selected = settings.samplingIntervalSec,
                            labelProvider = { "${it}s" },
                            onSelect = { sec -> viewModel.updateSettings { it.copy(samplingIntervalSec = sec) } }
                        )
                        if (settings.samplingIntervalSec == 1) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Warning: 1-second high-precision sampling increases background battery usage and may be throttled by Android background restrictions.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ext.amberCharge
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Adaptive Low-Power Mode", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Reduces wakeup frequency during screen-off periods.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.adaptiveLowPowerSampling,
                                onCheckedChange = { v -> viewModel.updateSettings { it.copy(adaptiveLowPowerSampling = v) } }
                            )
                        }
                    }
                }
            }
            1 -> {
                if (sessions.isEmpty()) {
                    item {
                        EmptyTelemetryCard(
                            icon = Icons.Rounded.BatteryChargingFull,
                            title = "No Recorded Sessions Yet",
                            message = "Charging and discharging logical sessions appear here with 2-minute continuation and full power curves."
                        )
                    }
                } else {
                    items(sessions, key = { it.id }) { session ->
                        BatterySessionSummaryCard(
                            session = session,
                            onClick = { onOpenSessionDetail(session.id) }
                        )
                    }
                }
            }
            2 -> {
                item {
                    SupremeCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, tint = ext.emeraldHealthy)
                            Text("Battery Capacity & Health", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = designCapInput,
                                onValueChange = { designCapInput = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Design Capacity (mAh)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("design_capacity_input")
                            )
                            Button(
                                onClick = {
                                    val v = designCapInput.toDoubleOrNull()?.takeIf { it in 500.0..25000.0 }
                                    viewModel.updateSettings { it.copy(designCapacityMah = v) }
                                },
                                modifier = Modifier.testTag("save_design_capacity_btn")
                            ) {
                                Text("Save")
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        BatteryStatRow("Design Capacity", capacity.designCapacityMah?.let { "%.0f mAh".format(it) } ?: "Not set")
                        BatteryStatRow("Combined Est. Capacity", capacity.combinedCapacityMah?.let { "%.0f mAh".format(it) } ?: "Unavailable")
                        BatteryStatRow("Combined Health", capacity.combinedHealthPct?.let { "%.1f %%".format(it) } ?: "Unavailable")
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ext.cardBorder.copy(alpha = 0.45f))
                        BatteryStatRow(
                            "Charging Est. (${capacity.chargingCount100}/100)",
                            capacity.chargingCapacity100Mah?.let { "%.0f mAh".format(it) } ?: "Unavailable"
                        )
                        BatteryStatRow("Charging Health", capacity.chargingHealthPct?.let { "%.1f %%".format(it) } ?: "Unavailable")
                        BatteryStatRow(
                            "Discharging Est. (${capacity.dischargingCount100}/100)",
                            capacity.dischargingCapacity100Mah?.let { "%.0f mAh".format(it) } ?: "Unavailable"
                        )
                        BatteryStatRow("Discharging Health", capacity.dischargingHealthPct?.let { "%.1f %%".format(it) } ?: "Unavailable")
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = ext.cardBorder.copy(alpha = 0.45f))
                        BatteryStatRow(
                            "Rolling 60-Day (${capacity.recent60DayCount})",
                            capacity.recent60DayCapacityMah?.let { "%.0f mAh".format(it) } ?: "Unavailable"
                        )
                        BatteryStatRow("60-Day Health", capacity.recent60DayHealthPct?.let { "%.1f %%".format(it) } ?: "Unavailable")
                        BatteryStatRow("Quality", capacity.qualityLabel)
                        Text(
                            text = capacity.confidenceLabel + ". Only sessions with >= 20 percentage-point delta and valid charge counters are accepted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
            3 -> {
                item {
                    SupremeCard {
                        Text("Whole-Device Reconciliation (Today)", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                        Spacer(Modifier.height(6.dp))
                        BatteryStatRow("Whole-Device Discharge", TelemetryCalculators.formatValue(todayOverview.wholeDeviceDischargeMah, 1, "mAh"))
                        BatteryStatRow("App-Attributed Discharge", TelemetryCalculators.formatValue(todayOverview.appAttributedDischargeMah, 1, "mAh"))
                        BatteryStatRow("Screen-Off Discharge", TelemetryCalculators.formatValue(todayOverview.screenOffDischargeMah, 1, "mAh"))
                        BatteryStatRow("Unallocated Discharge", TelemetryCalculators.formatValue(todayOverview.unallocatedDischargeMah, 1, "mAh"))
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = ext.amberCharge)
                            Text(
                                text = "Per-app battery consumption is estimated from single-focus foreground intervals and device-wide telemetry, not directly metered per app by hardware.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                item {
                    FilterChipRow(
                        items = listOf(
                            AppSortOption.BATTERY_MAH,
                            AppSortOption.ENERGY_JOULES,
                            AppSortOption.AVERAGE_POWER,
                            AppSortOption.FOREGROUND_TIME
                        ),
                        selected = attributionSort,
                        labelProvider = { it.label },
                        onSelect = { attributionSort = it }
                    )
                }
                val ranked = when (attributionSort) {
                    AppSortOption.BATTERY_MAH -> todayApps.sortedByDescending { it.attributedMah ?: -1.0 }
                    AppSortOption.ENERGY_JOULES -> todayApps.sortedByDescending { it.attributedEnergyJoules ?: -1.0 }
                    AppSortOption.AVERAGE_POWER -> todayApps.sortedByDescending { it.avgPowerW ?: -1.0 }
                    else -> todayApps.sortedByDescending { it.onBatteryForegroundMs }
                }
                if (ranked.isEmpty()) {
                    item {
                        EmptyTelemetryCard(
                            icon = Icons.Rounded.BatteryStd,
                            title = "No App Attribution Data Yet",
                            message = "On-battery foreground sessions will be ranked here."
                        )
                    }
                } else {
                    items(ranked, key = { it.packageName }) { app ->
                        SupremeCard(onClick = { onOpenAppDetail(app.packageName) }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AppIconBadge(app.packageName, app.appName, size = 38.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(app.appName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "On-Bat: ${TelemetryCalculators.formatDurationSeconds(app.onBatteryForegroundMs)} • " +
                                            "Avg ${TelemetryCalculators.formatValue(app.avgCurrentMa, 0, "mA")} • " +
                                            TelemetryCalculators.formatValue(app.avgPowerW, 2, "W"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        TelemetryCalculators.formatValue(app.attributedMah, 1, "mAh"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = ext.tealPulse
                                    )
                                    Text(
                                        TelemetryCalculators.formatValue(app.attributedEnergyJoules, 0, "J"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.amberCharge
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BatterySessionSummaryCard(session: BatterySessionEntity, onClick: () -> Unit) {
    val ext = LocalSupremeColors.current
    val fmt = remember { SimpleDateFormat("MMM dd HH:mm", Locale.getDefault()) }
    val titleColor = if (session.isCharging) ext.tealPulse else ext.coralDischarge
    SupremeCard(onClick = onClick) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "${if (session.isCharging) "Charging" else "Discharging"} (${session.powerSource})",
                style = MaterialTheme.typography.titleMedium,
                color = titleColor
            )
            Text(
                text = "${session.initialPct}% -> ${session.finalPct ?: session.initialPct}%",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${fmt.format(Date(session.startTimeMs))} • Dur: ${TelemetryCalculators.formatDurationSeconds(session.durationMs)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TagPill(TelemetryCalculators.formatValue(session.deltaMah, 1, "mAh"), ext.cyanAccent)
            TagPill(TelemetryCalculators.formatValue(session.avgPowerW, 2, "W avg"), ext.amberCharge)
            if (session.isCapacityEligible) TagPill("Cap Eligible", ext.emeraldHealthy)
            if (session.gapCount > 0) TagPill("${session.gapCount} gap(s)", ext.amberCharge)
        }
    }
}

@Composable
fun BatterySessionDetailScreen(
    sessionId: Long,
    viewModel: SupremeViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val ext = LocalSupremeColors.current
    val session by viewModel.observeBatterySession(sessionId).collectAsStateWithLifecycle(initialValue = null)
    var samples by remember(sessionId) { mutableStateOf<List<RawBatterySampleEntity>>(emptyList()) }
    var sampleOffset by remember { mutableIntStateOf(0) }
    val pageSize = 30

    LaunchedEffect(sessionId, sampleOffset) {
        samples = viewModel.loadSessionSamples(sessionId, pageSize, sampleOffset)
    }

    val s = session
    val fmt = remember { SimpleDateFormat("MMM dd HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("session_detail_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Text("Session #$sessionId Analytics", style = MaterialTheme.typography.headlineMedium)
            }
        }

        if (s == null) {
            item { Text("Loading session...", style = MaterialTheme.typography.bodyMedium) }
        } else {
            val profile = viewModel.parseSessionProfile(s.compressedProfileJson)
            item {
                SupremeCard {
                    Text(
                        "${if (s.isCharging) "Charging" else "Discharging"} • ${s.powerSource}",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (s.isCharging) ext.tealPulse else ext.coralDischarge
                    )
                    Spacer(Modifier.height(8.dp))
                    BatteryStatRow("Start", fmt.format(Date(s.startTimeMs)))
                    BatteryStatRow("End", s.endTimeMs?.let { fmt.format(Date(it)) } ?: "Ongoing")
                    BatteryStatRow("Level Change", "${s.initialPct}% -> ${s.finalPct ?: s.initialPct}% (${s.pctChange} pts)")
                    BatteryStatRow("Remaining mAh", "${TelemetryCalculators.formatValue(s.initialRemainingMah, 0)} -> ${TelemetryCalculators.formatValue(s.finalRemainingMah, 0)}")
                    BatteryStatRow("Delta mAh", TelemetryCalculators.formatValue(s.deltaMah, 1, "mAh"))
                    BatteryStatRow("Total Duration", TelemetryCalculators.formatDurationSeconds(s.durationMs))
                    BatteryStatRow("Screen-On / Off", "${TelemetryCalculators.formatDurationSeconds(s.screenOnDurationMs)} / ${TelemetryCalculators.formatDurationSeconds(s.screenOffDurationMs)}")
                    BatteryStatRow("Avg Current / Power", "${TelemetryCalculators.formatValue(s.avgCurrentMa, 0, "mA")} / ${TelemetryCalculators.formatValue(s.avgPowerW, 2, "W")}")
                    BatteryStatRow("Power Min / Max", "${TelemetryCalculators.formatValue(s.minPowerW, 2, "W")} / ${TelemetryCalculators.formatValue(s.maxPowerW, 2, "W")}")
                    if (s.isCharging) {
                        BatteryStatRow("Screen-On Chg Power", "${TelemetryCalculators.formatValue(s.screenOnMinPowerW, 1)} / ${TelemetryCalculators.formatValue(s.screenOnAvgPowerW, 1)} / ${TelemetryCalculators.formatValue(s.screenOnMaxPowerW, 1)} W")
                        BatteryStatRow("Screen-Off Chg Power", "${TelemetryCalculators.formatValue(s.screenOffMinPowerW, 1)} / ${TelemetryCalculators.formatValue(s.screenOffAvgPowerW, 1)} / ${TelemetryCalculators.formatValue(s.screenOffMaxPowerW, 1)} W")
                        BatteryStatRow("Plateau Excluded", TelemetryCalculators.formatDurationSeconds(s.plateauExcludedMs) + if (s.plateauUncertain) " (Uncertain)" else "")
                    }
                    BatteryStatRow("Energy", TelemetryCalculators.formatValue(s.totalEnergyJoules, 0, "J"))
                    BatteryStatRow("Avg Temperature", s.avgTemperatureC?.let { "%.1f °C".format(it) } ?: "Unavailable")
                    BatteryStatRow("Samples / Gaps", "${s.sampleCount} samples • ${s.gapCount} gaps (${TelemetryCalculators.formatDurationSeconds(s.gapMs)})")
                    BatteryStatRow(
                        "Capacity Eligibility",
                        if (s.isCapacityEligible) "Eligible (${TelemetryCalculators.formatValue(s.estimatedCapacityMah, 0, "mAh")})"
                        else s.capacityRejectionReason ?: "Rejected"
                    )
                }
            }

            // Graphs powered by permanent compressed profile (survives 24h raw cleanup!)
            item {
                SupremeCard {
                    Text("Session Telemetry Curves (Shaded = Screen-On)", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                    Spacer(Modifier.height(10.dp))
                    TelemetryLineChart(
                        title = "Current vs Time",
                        unit = "mA",
                        points = profile.mapNotNull { p -> p.currentMa?.let { LineChartSeriesPoint(abs(it).toFloat(), p.isScreenOn) } },
                        lineColor = ext.cyanAccent
                    )
                    Spacer(Modifier.height(12.dp))
                    TelemetryLineChart(
                        title = "Power vs Time",
                        unit = "W",
                        points = profile.mapNotNull { p -> p.powerW?.let { LineChartSeriesPoint(abs(it).toFloat(), p.isScreenOn) } },
                        lineColor = ext.amberCharge
                    )
                    Spacer(Modifier.height(12.dp))
                    TelemetryLineChart(
                        title = "Voltage vs Time",
                        unit = "V",
                        points = profile.mapNotNull { p -> p.voltageV?.let { LineChartSeriesPoint(it.toFloat(), p.isScreenOn) } },
                        lineColor = ext.tealPulse
                    )
                    Spacer(Modifier.height(12.dp))
                    TelemetryLineChart(
                        title = "Battery Percentage vs Time",
                        unit = "%",
                        points = profile.map { LineChartSeriesPoint(it.pct.toFloat(), it.isScreenOn) },
                        lineColor = ext.emeraldHealthy
                    )
                    Spacer(Modifier.height(12.dp))
                    TelemetryLineChart(
                        title = "Temperature vs Time",
                        unit = "°C",
                        points = profile.mapNotNull { p -> p.tempC?.let { LineChartSeriesPoint(it, p.isScreenOn) } },
                        lineColor = ext.coralDischarge
                    )
                }
            }

            // Paginated Raw Samples
            item {
                SupremeCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Detailed Raw Samples", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { sampleOffset = (sampleOffset - pageSize).coerceAtLeast(0) },
                                enabled = sampleOffset > 0
                            ) { Text("Prev") }
                            OutlinedButton(
                                onClick = { sampleOffset += pageSize },
                                enabled = samples.size == pageSize
                            ) { Text("Next") }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (samples.isEmpty()) {
                        Text(
                            "Raw samples were cleaned up after 24h; permanent compressed graphs remain intact above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        samples.forEach { sample ->
                            Text(
                                text = "${fmt.format(Date(sample.timestampMs))} • ${sample.batteryPct}% • " +
                                    "${TelemetryCalculators.formatValue(sample.currentMa, 0, "mA")} • " +
                                    "${TelemetryCalculators.formatValue(sample.voltageV, 2, "V")} • " +
                                    "${TelemetryCalculators.formatValue(sample.powerW, 2, "W")} • " +
                                    if (sample.isScreenOn) "SCR_ON" else "SCR_OFF",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BatteryStatRow(label: String, value: String) {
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
