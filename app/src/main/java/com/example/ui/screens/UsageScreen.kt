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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.NetworkHourlyRecordEntity
import com.example.data.db.RawForegroundSessionEntity
import com.example.domain.AppSortOption
import com.example.domain.AppUsageSummary
import com.example.domain.TelemetryCalculators
import com.example.domain.TimeFilter
import com.example.ui.components.AppIconBadge
import com.example.ui.components.EmptyTelemetryCard
import com.example.ui.components.FilterChipRow
import com.example.ui.components.Hourly24ScreenChart
import com.example.ui.components.SectionHeader
import com.example.ui.components.SupremeCard
import com.example.ui.components.TagPill
import com.example.ui.theme.LocalSupremeColors
import com.example.ui.viewmodel.DrillLevel
import com.example.ui.viewmodel.HierarchicalNavState
import com.example.ui.viewmodel.SupremeViewModel
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsageScreen(
    viewModel: SupremeViewModel,
    onOpenAppDetail: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalSupremeColors.current
    val timeFilter by viewModel.usageTimeFilter.collectAsStateWithLifecycle()
    val customStart by viewModel.customStartDate.collectAsStateWithLifecycle()
    val customEnd by viewModel.customEndDate.collectAsStateWithLifecycle()
    val includeSystem by viewModel.includeSystemApps.collectAsStateWithLifecycle()
    val sortOption by viewModel.appSortOption.collectAsStateWithLifecycle()
    val searchQuery by viewModel.appSearchQuery.collectAsStateWithLifecycle()
    val overview by viewModel.filteredOverview.collectAsStateWithLifecycle()
    val apps by viewModel.filteredApps.collectAsStateWithLifecycle()
    val hourlyProfile by viewModel.hourlyProfile.collectAsStateWithLifecycle()
    val selectedHourlyDate by viewModel.selectedHourlyDate.collectAsStateWithLifecycle()
    val dailyHistory by viewModel.dailyHistory.collectAsStateWithLifecycle()
    val drillState by viewModel.drillState.collectAsStateWithLifecycle()

    var selectedSubTab by remember { mutableIntStateOf(0) } // 0=Apps, 1=24h Profile, 2=History Drilldown
    var showRangePicker by remember { mutableStateOf(false) }

    if (showRangePicker) {
        val pickerState = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { showRangePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val s = pickerState.selectedStartDateMillis
                    val e = pickerState.selectedEndDateMillis ?: s
                    if (s != null && e != null) {
                        val sDate = Instant.ofEpochMilli(s).atZone(ZoneId.of("UTC")).toLocalDate()
                        val eDate = Instant.ofEpochMilli(e).atZone(ZoneId.of("UTC")).toLocalDate()
                        viewModel.setCustomDateRange(sDate, eDate)
                    }
                    showRangePicker = false
                }) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showRangePicker = false }) { Text("Cancel") }
            }
        ) {
            DateRangePicker(state = pickerState, modifier = Modifier.height(420.dp))
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("usage_screen_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Usage & Screen-Time",
                subtitle = if (timeFilter == TimeFilter.CUSTOM) "$customStart to $customEnd" else timeFilter.label
            )
        }

        item {
            FilterChipRow(
                items = TimeFilter.entries,
                selected = timeFilter,
                labelProvider = { it.label },
                onSelect = { f ->
                    if (f == TimeFilter.CUSTOM) showRangePicker = true
                    else viewModel.setUsageTimeFilter(f)
                }
            )
        }

        // Overview summary card
        item {
            SupremeCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Total Screen-On", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            TelemetryCalculators.formatDurationSeconds(overview.totalScreenOnMs),
                            style = MaterialTheme.typography.headlineMedium,
                            color = ext.cyanAccent
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Daily Average", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            TelemetryCalculators.formatDurationSeconds(overview.dailyAverageScreenOnMs),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = ext.cardBorder.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Active Days: ${overview.activeDaysCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Apps: ${overview.appsUsedCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Sessions: ${overview.totalSessionsCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Sub-tabs: By App | 24h Hourly | Drill-Down
        item {
            TabRow(
                selectedTabIndex = selectedSubTab,
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ) {
                Tab(selected = selectedSubTab == 0, onClick = { selectedSubTab = 0 }, text = { Text("Apps") })
                Tab(selected = selectedSubTab == 1, onClick = { selectedSubTab = 1 }, text = { Text("24h Profile") })
                Tab(selected = selectedSubTab == 2, onClick = { selectedSubTab = 2 }, text = { Text("Timeline") })
            }
        }

        when (selectedSubTab) {
            0 -> {
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { viewModel.setAppSearchQuery(it) },
                        label = { Text("Search applications") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "Search") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("usage_search_field")
                    )
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChipRow(
                            items = AppSortOption.entries,
                            selected = sortOption,
                            labelProvider = { it.label },
                            onSelect = { viewModel.setAppSortOption(it) }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Include system applications",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Switch(
                                checked = includeSystem,
                                onCheckedChange = { viewModel.setIncludeSystemApps(it) },
                                modifier = Modifier.testTag("include_system_apps_switch")
                            )
                        }
                    }
                }
                if (apps.isEmpty()) {
                    item {
                        EmptyTelemetryCard(
                            icon = Icons.Rounded.Apps,
                            title = "No Matching App Records",
                            message = "No foreground sessions recorded for the selected period and filter."
                        )
                    }
                } else {
                    items(apps, key = { it.packageName }) { app ->
                        AppUsageListCard(app = app, onClick = { onOpenAppDetail(app.packageName) })
                    }
                }
            }
            1 -> {
                item {
                    SupremeCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(onClick = { viewModel.setSelectedHourlyDate(selectedHourlyDate.minusDays(1)) }) {
                                Text("Prev Day")
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    selectedHourlyDate.toString(),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ext.cyanAccent
                                )
                                Text("24-Hour Screen Profile", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(
                                onClick = { viewModel.setSelectedHourlyDate(selectedHourlyDate.plusDays(1)) },
                                enabled = selectedHourlyDate.isBefore(LocalDate.now())
                            ) {
                                Text("Next Day")
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Hourly24ScreenChart(points = hourlyProfile)
                    }
                }
            }
            2 -> {
                item {
                    HierarchicalDrillDownSection(
                        drillState = drillState,
                        dailyHistory = dailyHistory,
                        viewModel = viewModel,
                        onOpenAppDetail = onOpenAppDetail
                    )
                }
            }
        }
    }
}

@Composable
private fun AppUsageListCard(app: AppUsageSummary, onClick: () -> Unit) {
    val ext = LocalSupremeColors.current
    SupremeCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AppIconBadge(app.packageName, app.appName, size = 44.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = app.appName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = TelemetryCalculators.formatDurationSeconds(app.totalForegroundMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = ext.cyanAccent
                    )
                }
                Text(
                    text = "On-Bat: ${TelemetryCalculators.formatDurationSeconds(app.onBatteryForegroundMs)} • " +
                        "Sessions: ${app.sessionCount} • Avg: ${TelemetryCalculators.formatDurationSeconds(app.avgSessionMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TagPill(
                        text = TelemetryCalculators.formatValue(app.attributedMah, 1, "mAh"),
                        color = ext.tealPulse
                    )
                    TagPill(
                        text = TelemetryCalculators.formatValue(app.attributedEnergyJoules, 0, "J"),
                        color = ext.amberCharge
                    )
                    TagPill(
                        text = TelemetryCalculators.formatBytes(app.totalNetworkBytes),
                        color = ext.violetNetwork
                    )
                }
            }
        }
    }
}

@Composable
private fun HierarchicalDrillDownSection(
    drillState: HierarchicalNavState,
    dailyHistory: List<com.example.data.db.DailyAggregateEntity>,
    viewModel: SupremeViewModel,
    onOpenAppDetail: (String) -> Unit
) {
    val ext = LocalSupremeColors.current
    var hourApps by remember { mutableStateOf<List<HourlyAppAggregateEntity>>(emptyList()) }
    var dayHourly by remember { mutableStateOf<List<com.example.domain.HourlyScreenPoint>>(emptyList()) }

    LaunchedEffect(drillState) {
        if (drillState.level == DrillLevel.DAY && drillState.selectedDate != null) {
            dayHourly = viewModel.run {
                setSelectedHourlyDate(drillState.selectedDate)
                hourlyProfile.value
            }
        } else if (drillState.level == DrillLevel.HOUR && drillState.selectedDate != null && drillState.selectedHour != null) {
            hourApps = viewModel.loadHourlyDetailRecords(drillState.selectedDate, drillState.selectedHour)
        }
    }

    SupremeCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = when (drillState.level) {
                    DrillLevel.LIFETIME -> "Lifetime -> Select Year"
                    DrillLevel.YEAR -> "${drillState.selectedYear} -> Select Month"
                    DrillLevel.MONTH -> "${drillState.selectedYear}-${"%02d".format(drillState.selectedMonth)} -> Select Day"
                    DrillLevel.DAY -> "${drillState.selectedDate} -> Select Hour"
                    DrillLevel.HOUR -> "${drillState.selectedDate} %02d:00".format(drillState.selectedHour ?: 0)
                },
                style = MaterialTheme.typography.titleMedium,
                color = ext.cyanAccent
            )
            if (drillState.level != DrillLevel.LIFETIME) {
                TextButton(onClick = {
                    val prev = when (drillState.level) {
                        DrillLevel.YEAR -> HierarchicalNavState(DrillLevel.LIFETIME)
                        DrillLevel.MONTH -> HierarchicalNavState(DrillLevel.YEAR, drillState.selectedYear)
                        DrillLevel.DAY -> HierarchicalNavState(DrillLevel.MONTH, drillState.selectedYear, drillState.selectedMonth)
                        DrillLevel.HOUR -> HierarchicalNavState(DrillLevel.DAY, drillState.selectedYear, drillState.selectedMonth, drillState.selectedDate)
                        DrillLevel.LIFETIME -> drillState
                    }
                    viewModel.updateDrillState(prev)
                }) { Text("Up") }
            }
        }

        Spacer(Modifier.height(10.dp))

        when (drillState.level) {
            DrillLevel.LIFETIME -> {
                val byYear = dailyHistory.groupBy { it.year }.toSortedMap(compareByDescending { it })
                if (byYear.isEmpty()) {
                    Text("No aggregated historical years yet.", style = MaterialTheme.typography.bodySmall)
                } else {
                    byYear.forEach { (year, rows) ->
                        val totalMs = rows.sumOf { it.screenOnMs }
                        DrillRow(
                            title = "$year (${rows.size} days)",
                            subtitle = "Screen-On: ${TelemetryCalculators.formatDurationSeconds(totalMs)} • " +
                                "Energy: ${TelemetryCalculators.formatValue(rows.mapNotNull { it.totalEnergyJoules }.takeIf { it.isNotEmpty() }?.sum(), 0, "J")}",
                            onClick = { viewModel.updateDrillState(HierarchicalNavState(DrillLevel.YEAR, selectedYear = year)) }
                        )
                    }
                }
            }
            DrillLevel.YEAR -> {
                val byMonth = dailyHistory.filter { it.year == drillState.selectedYear }
                    .groupBy { it.month }.toSortedMap(compareByDescending { it })
                byMonth.forEach { (month, rows) ->
                    val monthName = Month.of(month).getDisplayName(TextStyle.FULL, Locale.getDefault())
                    DrillRow(
                        title = "$monthName (${rows.size} days)",
                        subtitle = "Screen-On: ${TelemetryCalculators.formatDurationSeconds(rows.sumOf { it.screenOnMs })}",
                        onClick = {
                            viewModel.updateDrillState(
                                HierarchicalNavState(DrillLevel.MONTH, drillState.selectedYear, selectedMonth = month)
                            )
                        }
                    )
                }
            }
            DrillLevel.MONTH -> {
                val days = dailyHistory.filter { it.year == drillState.selectedYear && it.month == drillState.selectedMonth }
                    .sortedByDescending { it.dayOfMonth }
                days.forEach { d ->
                    val date = LocalDate.parse(d.localDate)
                    DrillRow(
                        title = d.localDate,
                        subtitle = "Screen-On: ${TelemetryCalculators.formatDurationSeconds(d.screenOnMs)} • ${d.appsUsedCount} apps",
                        onClick = {
                            viewModel.refreshHourlyProfile(date)
                            viewModel.updateDrillState(
                                HierarchicalNavState(DrillLevel.DAY, drillState.selectedYear, drillState.selectedMonth, date)
                            )
                        }
                    )
                }
            }
            DrillLevel.DAY -> {
                val profile = viewModel.hourlyProfile.collectAsStateWithLifecycle().value
                profile.filter { it.screenOnMs > 0L }.forEach { h ->
                    DrillRow(
                        title = "%02d:00 – %02d:00".format(h.hour, (h.hour + 1) % 24),
                        subtitle = "Duration: ${TelemetryCalculators.formatDurationSeconds(h.screenOnMs)} (${String.format("%.1f", h.pctOfDay)}%)",
                        onClick = {
                            viewModel.updateDrillState(
                                drillState.copy(level = DrillLevel.HOUR, selectedHour = h.hour)
                            )
                        }
                    )
                }
                if (profile.none { it.screenOnMs > 0L }) {
                    Text("No hourly screen-on buckets recorded for this day.", style = MaterialTheme.typography.bodySmall)
                }
            }
            DrillLevel.HOUR -> {
                if (hourApps.isEmpty()) {
                    Text("No aggregated per-app buckets in this hour yet.", style = MaterialTheme.typography.bodySmall)
                } else {
                    hourApps.forEach { bucket ->
                        DrillRow(
                            title = bucket.packageName,
                            subtitle = "FG: ${TelemetryCalculators.formatDurationSeconds(bucket.totalForegroundMs)} • " +
                                "${TelemetryCalculators.formatValue(bucket.attributedMah, 1, "mAh")} • " +
                                TelemetryCalculators.formatValue(bucket.attributedEnergyJoules, 0, "J"),
                            onClick = { onOpenAppDetail(bucket.packageName) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DrillRow(title: String, subtitle: String, onClick: () -> Unit) {
    val ext = LocalSupremeColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = "Open", tint = ext.cyanAccent)
    }
    HorizontalDivider(color = ext.cardBorder.copy(alpha = 0.4f))
}

@Composable
fun AppDetailScreen(
    packageName: String,
    viewModel: SupremeViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val ext = LocalSupremeColors.current
    val todayApps by viewModel.todayApps.collectAsStateWithLifecycle()
    val appSummary = todayApps.firstOrNull { it.packageName == packageName }

    var history by remember(packageName) {
        mutableStateOf<Triple<List<HourlyAppAggregateEntity>, List<RawForegroundSessionEntity>, List<NetworkHourlyRecordEntity>>?>(null)
    }
    LaunchedEffect(packageName) {
        history = viewModel.loadAppDetailHistory(packageName)
    }

    val hourlyList = history?.first.orEmpty()
    val rawSessions = history?.second.orEmpty()
    val netList = history?.third.orEmpty()
    val fmt = remember { SimpleDateFormat("MMM dd HH:mm:ss", Locale.getDefault()) }

    val totalFg = appSummary?.totalForegroundMs ?: hourlyList.sumOf { it.totalForegroundMs }
    val onBatFg = appSummary?.onBatteryForegroundMs ?: hourlyList.sumOf { it.onBatteryForegroundMs }
    val sessionsCount = appSummary?.sessionCount ?: hourlyList.sumOf { it.sessionCount }
    val avgSession = if (sessionsCount > 0) totalFg / sessionsCount else 0L
    val totalMah = appSummary?.attributedMah ?: hourlyList.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
    val totalEnergy = appSummary?.attributedEnergyJoules ?: hourlyList.mapNotNull { it.attributedEnergyJoules }.takeIf { it.isNotEmpty() }?.sum()
    val avgCur = TelemetryCalculators.calculateAverageCurrentMa(totalMah, onBatFg)
    val avgPow = TelemetryCalculators.calculateAveragePowerW(totalEnergy, onBatFg)

    val wifiRx = netList.mapNotNull { it.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
    val wifiTx = netList.mapNotNull { it.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
    val mobRx = netList.mapNotNull { it.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
    val mobTx = netList.mapNotNull { it.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()
    val totalWifi = if (wifiRx != null || wifiTx != null) (wifiRx ?: 0L) + (wifiTx ?: 0L) else null
    val totalMob = if (mobRx != null || mobTx != null) (mobRx ?: 0L) + (mobTx ?: 0L) else null
    val totalDown = if (wifiRx != null || mobRx != null) (wifiRx ?: 0L) + (mobRx ?: 0L) else null
    val totalUp = if (wifiTx != null || mobTx != null) (wifiTx ?: 0L) + (mobTx ?: 0L) else null
    val totalNet = if (totalWifi != null || totalMob != null) (totalWifi ?: 0L) + (totalMob ?: 0L) else null

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("app_detail_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("app_detail_back")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                AppIconBadge(packageName, appSummary?.appName ?: packageName, size = 44.dp)
                Column {
                    Text(
                        appSummary?.appName ?: packageName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Application Overview
        item {
            SupremeCard {
                Text("Application Overview", style = MaterialTheme.typography.titleMedium, color = ext.cyanAccent)
                Spacer(Modifier.height(8.dp))
                DetailRow("Total Foreground Time", TelemetryCalculators.formatDurationSeconds(totalFg))
                DetailRow("On-Battery Foreground", TelemetryCalculators.formatDurationSeconds(onBatFg))
                DetailRow("Foreground Sessions", "$sessionsCount")
                DetailRow("Average Session", TelemetryCalculators.formatDurationSeconds(avgSession))
                DetailRow("Usage Share Today", appSummary?.let { "%.1f%%".format(it.shareOfForegroundPct) } ?: "Unavailable")
            }
        }

        // Battery Analytics
        item {
            SupremeCard {
                Text("Battery Analytics (Estimated)", style = MaterialTheme.typography.titleMedium, color = ext.tealPulse)
                Spacer(Modifier.height(8.dp))
                DetailRow("Attributed Battery", TelemetryCalculators.formatValue(totalMah, 2, "mAh"))
                DetailRow("Estimated Energy", TelemetryCalculators.formatValue(totalEnergy, 1, "J"))
                DetailRow("Average Current", TelemetryCalculators.formatValue(avgCur, 1, "mA"))
                DetailRow("Average Power", TelemetryCalculators.formatValue(avgPow, 2, "W"))
                DetailRow("On-Battery Duration", TelemetryCalculators.formatDurationSeconds(onBatFg))
            }
        }

        // Network Analytics
        item {
            SupremeCard {
                Text("Network Analytics", style = MaterialTheme.typography.titleMedium, color = ext.violetNetwork)
                Spacer(Modifier.height(8.dp))
                DetailRow("Downloaded", TelemetryCalculators.formatBytes(totalDown))
                DetailRow("Uploaded", TelemetryCalculators.formatBytes(totalUp))
                DetailRow("Wi-Fi Consumption", TelemetryCalculators.formatBytes(totalWifi))
                DetailRow("Mobile Data Consumption", TelemetryCalculators.formatBytes(totalMob))
                DetailRow("Total Network Data", TelemetryCalculators.formatBytes(totalNet))
            }
        }

        // Recent Individual Sessions
        item {
            SectionHeader("Recent Foreground Sessions", "Second-level precision")
        }
        if (rawSessions.isEmpty()) {
            item {
                Text("No raw sessions retained in the last 7 days.", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            items(rawSessions.take(25)) { s ->
                SupremeCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(fmt.format(Date(s.startTimeMs)), style = MaterialTheme.typography.labelMedium)
                        Text(
                            TelemetryCalculators.formatDurationSeconds(s.durationMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = ext.cyanAccent
                        )
                    }
                    Text(
                        "${if (s.isOnBattery) "On Battery" else "Charging"} • " +
                            "${TelemetryCalculators.formatValue(s.attributedMah, 2, "mAh")} • ${s.measurementQuality}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Historical Daily Rollup
        item {
            SectionHeader("Daily & Monthly History", "Aggregated buckets")
        }
        items(hourlyList.groupBy { it.localDate }.entries.toList()) { (date, list) ->
            val dayMs = list.sumOf { it.totalForegroundMs }
            val dayMah = list.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
            SupremeCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(date, style = MaterialTheme.typography.titleSmall)
                    Text(TelemetryCalculators.formatDurationSeconds(dayMs), style = MaterialTheme.typography.labelMedium, color = ext.cyanAccent)
                }
                Text(
                    "Sessions: ${list.sumOf { it.sessionCount }} • " +
                        "Battery: ${TelemetryCalculators.formatValue(dayMah, 1, "mAh")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}
