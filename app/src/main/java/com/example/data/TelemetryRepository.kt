package com.example.data

import android.content.Context
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.PowerManager
import com.example.data.db.AppIdentityEntity
import com.example.data.db.BatteryHealthEstimateEntity
import com.example.data.db.BatterySessionEntity
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.ExternalPowerEventEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.MonitoringEventLogEntity
import com.example.data.db.NetworkHourlyRecordEntity
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.SupremeDatabase
import com.example.data.db.UsbConnectionHistoryEntity
import com.example.data.db.UsbDeviceEntity
import com.example.data.prefs.SettingsRepository
import com.example.data.prefs.UserSettings
import com.example.domain.AppSortOption
import com.example.domain.AppUsageSummary
import com.example.domain.BatteryAttributionSummary
import com.example.domain.BatteryCapacitySummary
import com.example.domain.HourlyScreenPoint
import com.example.domain.InsightItem
import com.example.domain.LiveBatterySnapshot
import com.example.domain.MeasurementQuality
import com.example.domain.MonitoringHealthStatus
import com.example.domain.NetworkSortOption
import com.example.domain.RuntimePredictions
import com.example.domain.SubsystemStatus
import com.example.domain.TelemetryCalculators
import com.example.domain.TimeFilter
import com.example.monitoring.BatteryMonitorEngine
import com.example.monitoring.ForegroundAttributionCoordinator
import com.example.monitoring.LiveNetworkStatus
import com.example.monitoring.NetworkMonitorEngine
import com.example.monitoring.PermissionHelper
import com.example.service.MonitoringForegroundService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class PeriodOverviewMetrics(
    val totalScreenOnMs: Long = 0L,
    val dailyAverageScreenOnMs: Long = 0L,
    val activeDaysCount: Int = 0,
    val combinedAppForegroundMs: Long = 0L,
    val appsUsedCount: Int = 0,
    val totalSessionsCount: Int = 0,
    val wholeDeviceDischargeMah: Double? = null,
    val appAttributedDischargeMah: Double? = null,
    val screenOffDischargeMah: Double? = null,
    val unallocatedDischargeMah: Double? = null,
    val totalEnergyJoules: Double? = null,
    val chargingSessionsCount: Int = 0,
    val dischargingSessionsCount: Int = 0,
    val wifiBytes: Long? = null,
    val mobileBytes: Long? = null,
    val wifiRxBytes: Long? = null,
    val wifiTxBytes: Long? = null,
    val mobileRxBytes: Long? = null,
    val mobileTxBytes: Long? = null,
    val totalNetworkBytes: Long? = null,
    val usbInsertionsCount: Int = 0
)

class TelemetryRepository(
    private val context: Context,
    private val db: SupremeDatabase,
    private val settingsRepository: SettingsRepository,
    private val batteryMonitor: BatteryMonitorEngine,
    private val foregroundCoordinator: ForegroundAttributionCoordinator,
    private val networkMonitor: NetworkMonitorEngine
) {
    val liveBattery: Flow<LiveBatterySnapshot> = batteryMonitor.liveSnapshot
    val liveNetwork: Flow<LiveNetworkStatus> = networkMonitor.liveStatus
    val currentForegroundPackage: Flow<String?> = foregroundCoordinator.currentForegroundPackage
    val userSettings: Flow<UserSettings> = settingsRepository.settingsFlow

    fun observeApps(): Flow<List<AppIdentityEntity>> = db.appIdentityDao().observeAll()

    fun observeBatterySessions(limit: Int = 100): Flow<List<BatterySessionEntity>> =
        db.batterySessionDao().observeRecentSessions(limit)

    fun observeBatterySessionById(id: Long): Flow<BatterySessionEntity?> =
        db.batterySessionDao().observeSessionById(id)

    fun observeHealthEstimates(): Flow<List<BatteryHealthEstimateEntity>> =
        db.batteryHealthDao().observeAll()

    fun observeUsbDevices(): Flow<List<UsbDeviceEntity>> =
        db.usbAndPowerDao().observeDevices()

    fun observeUsbHistory(): Flow<List<UsbConnectionHistoryEntity>> =
        db.usbAndPowerDao().observeHistory()

    fun observePowerEvents(): Flow<List<ExternalPowerEventEntity>> =
        db.usbAndPowerDao().observePowerEvents()

    fun observeMonitoringLogs(): Flow<List<MonitoringEventLogEntity>> =
        db.monitoringLogDao().observeRecent(40)

    fun observeDailyHistoryRange(startDate: String, endDate: String): Flow<List<DailyAggregateEntity>> =
        db.dailyAggregateDao().observeDateRange(startDate, endDate)

    fun observeAppSummaries(
        filter: TimeFilter,
        customStart: LocalDate? = null,
        customEnd: LocalDate? = null,
        includeSystemApps: Boolean = false,
        sortOption: AppSortOption = AppSortOption.FOREGROUND_TIME
    ): Flow<List<AppUsageSummary>> {
        val (startMs, endMs) = TelemetryCalculators.dateRangeBounds(filter, customStart, customEnd)
        return combine(
            db.appIdentityDao().observeAll(),
            db.hourlyAggregateDao().observeInRange(startMs, endMs),
            db.foregroundSessionDao().observeInRange(startMs, endMs),
            db.networkHourlyDao().observeInRange(startMs, endMs)
        ) { apps, hourly, rawFg, netRecords ->
            buildAppSummaries(apps, hourly, rawFg, netRecords, includeSystemApps, sortOption)
        }
    }

    fun observePeriodOverview(
        filter: TimeFilter,
        customStart: LocalDate? = null,
        customEnd: LocalDate? = null
    ): Flow<PeriodOverviewMetrics> {
        val (startMs, endMs) = TelemetryCalculators.dateRangeBounds(filter, customStart, customEnd)
        val zone = ZoneId.systemDefault()
        val startDate = TelemetryCalculators.localDateString(startMs, zone)
        val endDate = TelemetryCalculators.localDateString(endMs, zone)

        val partA = combine(
            db.dailyAggregateDao().observeDateRange(startDate, endDate),
            db.foregroundSessionDao().observeInRange(startMs, endMs),
            db.screenSessionDao().observeInRange(startMs, endMs)
        ) { dailies, rawFg, rawScr -> Triple(dailies, rawFg, rawScr) }

        val partB = combine(
            db.batterySessionDao().observeSessionsInRange(startMs, endMs),
            db.networkHourlyDao().observeInRange(startMs, endMs),
            db.usbAndPowerDao().observeHistoryInRange(startMs, endMs)
        ) { batSessions, netRecords, usbHistory -> Triple(batSessions, netRecords, usbHistory) }

        return combine(partA, partB) { (dailies, rawFg, rawScr), (batSessions, netRecords, usbHistory) ->

            val now = System.currentTimeMillis()
            val pendingFg = rawFg.filter { !it.isAggregated }
            val pendingScr = rawScr.filter { !it.isAggregated }

            val liveScreenOnMs = pendingScr.filter { it.isScreenOn }.sumOf {
                ((it.endTimeMs ?: now) - it.startTimeMs).coerceAtLeast(0L)
            }
            val liveFgMs = pendingFg.sumOf {
                ((it.endTimeMs ?: now) - it.startTimeMs).coerceAtLeast(0L)
            }

            val totalFgMs = dailies.sumOf { it.combinedAppForegroundMs } + liveFgMs
            val rawScreenOnTotal = dailies.sumOf { it.screenOnMs } + liveScreenOnMs
            val totalScreenOnMs = maxOf(rawScreenOnTotal, totalFgMs)

            val activeDays = dailies.count { it.screenOnMs > 0L || it.combinedAppForegroundMs > 0L }
                .coerceAtLeast(if (totalScreenOnMs > 0L) 1 else 0)
            val dailyAvg = if (activeDays > 0) totalScreenOnMs / activeDays else 0L

            val appsUsed = maxOf(
                dailies.maxOfOrNull { it.appsUsedCount } ?: 0,
                pendingFg.map { it.packageName }.distinct().size
            )
            val sessionsCount = dailies.sumOf { it.totalSessionsCount } + pendingFg.size

            val discharging = batSessions.filter { !it.isCharging }
            val charging = batSessions.filter { it.isCharging }
            val wholeDischarge = discharging.mapNotNull { it.deltaMah }.takeIf { it.isNotEmpty() }?.sum()
            val appMah = (dailies.mapNotNull { it.appAttributedDischargeMah } +
                pendingFg.mapNotNull { it.attributedMah }).takeIf { it.isNotEmpty() }?.sum()
            val screenOffMah = (dailies.mapNotNull { it.screenOffDischargeMah } +
                pendingScr.filter { !it.isScreenOn }.mapNotNull { it.screenOffDischargeMah })
                .takeIf { it.isNotEmpty() }?.sum()
            val unallocated = if (wholeDischarge != null) {
                (wholeDischarge - (appMah ?: 0.0) - (screenOffMah ?: 0.0)).coerceAtLeast(0.0)
            } else null

            val totalEnergy = discharging.mapNotNull { it.totalEnergyJoules }.takeIf { it.isNotEmpty() }?.sum()
                ?: pendingFg.mapNotNull { it.attributedEnergyJoules }.takeIf { it.isNotEmpty() }?.sum()

            val wifiRx = netRecords.mapNotNull { it.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val wifiTx = netRecords.mapNotNull { it.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val mobRx = netRecords.mapNotNull { it.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val mobTx = netRecords.mapNotNull { it.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val wifiBytes = if (wifiRx != null || wifiTx != null) (wifiRx ?: 0L) + (wifiTx ?: 0L) else null
            val mobileBytes = if (mobRx != null || mobTx != null) (mobRx ?: 0L) + (mobTx ?: 0L) else null
            val totalNet = if (wifiBytes != null || mobileBytes != null) {
                (wifiBytes ?: 0L) + (mobileBytes ?: 0L)
            } else null

            PeriodOverviewMetrics(
                totalScreenOnMs = totalScreenOnMs,
                dailyAverageScreenOnMs = dailyAvg,
                activeDaysCount = activeDays,
                combinedAppForegroundMs = totalFgMs,
                appsUsedCount = appsUsed,
                totalSessionsCount = sessionsCount,
                wholeDeviceDischargeMah = wholeDischarge,
                appAttributedDischargeMah = appMah,
                screenOffDischargeMah = screenOffMah,
                unallocatedDischargeMah = unallocated,
                totalEnergyJoules = totalEnergy,
                chargingSessionsCount = charging.size,
                dischargingSessionsCount = discharging.size,
                wifiBytes = wifiBytes,
                mobileBytes = mobileBytes,
                wifiRxBytes = wifiRx,
                wifiTxBytes = wifiTx,
                mobileRxBytes = mobRx,
                mobileTxBytes = mobTx,
                totalNetworkBytes = totalNet,
                usbInsertionsCount = usbHistory.size
            )
        }
    }

    suspend fun getHourlyScreenProfile(date: LocalDate): List<HourlyScreenPoint> {
        val zone = ZoneId.systemDefault()
        val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
        val dateStr = date.toString()

        val hourlyForDay = db.hourlyAggregateDao().getForDate(dateStr)
        val rawFg = db.foregroundSessionDao().observeInRange(dayStart, dayEnd).first()
            .filter { !it.isAggregated }

        val hourTotals = LongArray(24)
        for (h in hourlyForDay) {
            if (h.localHour in 0..23) hourTotals[h.localHour] += h.totalForegroundMs
        }
        val now = System.currentTimeMillis()
        for (fg in rawFg) {
            val end = fg.endTimeMs ?: now
            val midHour = TelemetryCalculators.localHour(fg.startTimeMs, zone)
            if (midHour in 0..23) {
                hourTotals[midHour] += (end - fg.startTimeMs).coerceAtLeast(0L)
            }
        }

        // Historical average per hour from last 30 days (excluding selected date)
        val histStart = date.minusDays(30).atStartOfDay(zone).toInstant().toEpochMilli()
        val histHourly = db.hourlyAggregateDao().getInRange(histStart, dayStart - 1L)
        val histByHourAndDate = histHourly.groupBy { it.localHour }

        val dayTotalMs = hourTotals.sum().coerceAtLeast(1L)
        val maxHourMs = hourTotals.maxOrNull()?.coerceAtLeast(1L) ?: 1L

        return (0..23).map { hour ->
            val ms = hourTotals[hour]
            val histGroups = histByHourAndDate[hour]?.groupBy { it.localDate }
            val histAvg = if (histGroups != null && histGroups.isNotEmpty()) {
                histGroups.values.map { list -> list.sumOf { it.totalForegroundMs } }.average().toLong()
            } else null

            HourlyScreenPoint(
                hour = hour,
                screenOnMs = ms,
                pctOfDay = (ms.toFloat() / dayTotalMs.toFloat()) * 100f,
                historicalAvgMs = histAvg,
                intensity = (ms.toFloat() / maxHourMs.toFloat()).coerceIn(0f, 1f)
            )
        }
    }

    fun observeCapacitySummary(): Flow<BatteryCapacitySummary> {
        return combine(
            db.batteryHealthDao().observeAll(),
            settingsRepository.settingsFlow
        ) { estimates, settings ->
            val valid = estimates.filter { !it.isOutlier }
            val charging100 = valid.filter { it.isChargingSession }.take(100)
            val discharging100 = valid.filter { !it.isChargingSession }.take(100)

            val chgCaps = TelemetryCalculators.filterCapacityOutliers(charging100.map { it.estimatedCapacityMah })
            val disCaps = TelemetryCalculators.filterCapacityOutliers(discharging100.map { it.estimatedCapacityMah })

            val chgAvg = chgCaps.takeIf { it.isNotEmpty() }?.average()
            val disAvg = disCaps.takeIf { it.isNotEmpty() }?.average()
            val combined = listOfNotNull(chgAvg, disAvg).takeIf { it.isNotEmpty() }?.average()

            val cutoff60d = System.currentTimeMillis() - 60L * 24 * 3_600_000L
            val recent60 = valid.filter { it.timestampMs >= cutoff60d }
            val recentCaps = TelemetryCalculators.filterCapacityOutliers(recent60.map { it.estimatedCapacityMah })
            val recentAvg = recentCaps.takeIf { it.isNotEmpty() }?.average()

            val design = settings.designCapacityMah?.takeIf { it > 0.0 }
            val totalSamples = charging100.size + discharging100.size
            val quality = when {
                totalSamples >= 10 -> "High"
                totalSamples >= 3 -> "Moderate"
                totalSamples >= 1 -> "Initial"
                else -> "Insufficient Data"
            }
            val confidence = when {
                totalSamples >= 20 -> "High confidence ($totalSamples eligible sessions >=20%)"
                totalSamples >= 1 -> "Developing ($totalSamples eligible sessions; 100 per type target)"
                else -> "Need >= 1 session with >= 20 percentage-point delta"
            }

            BatteryCapacitySummary(
                designCapacityMah = design,
                chargingCapacity100Mah = chgAvg,
                chargingCount100 = charging100.size,
                dischargingCapacity100Mah = disAvg,
                dischargingCount100 = discharging100.size,
                combinedCapacityMah = combined,
                recent60DayCapacityMah = recentAvg,
                recent60DayCount = recent60.size,
                chargingHealthPct = if (design != null && chgAvg != null) (chgAvg / design) * 100.0 else null,
                dischargingHealthPct = if (design != null && disAvg != null) (disAvg / design) * 100.0 else null,
                combinedHealthPct = if (design != null && combined != null) (combined / design) * 100.0 else null,
                recent60DayHealthPct = if (design != null && recentAvg != null) (recentAvg / design) * 100.0 else null,
                qualityLabel = quality,
                confidenceLabel = confidence
            )
        }
    }

    suspend fun getAppDetailHistory(packageName: String): Triple<List<HourlyAppAggregateEntity>, List<RawForegroundSessionEntity>, List<NetworkHourlyRecordEntity>> {
        val now = System.currentTimeMillis()
        val yearAgo = now - 365L * 24 * 3_600_000L
        val hourly = db.hourlyAggregateDao().getForAppInRange(packageName, yearAgo, now)
        val raw = db.foregroundSessionDao().getForPackageInRange(packageName, now - 7L * 24 * 3_600_000L, now, 100)
        val net = db.networkHourlyDao().getForAppInRange(packageName, yearAgo, now)
        return Triple(hourly, raw, net)
    }

    suspend fun getSamplesForSession(sessionId: Long, limit: Int = 50, offset: Int = 0): List<RawBatterySampleEntity> =
        db.batterySessionDao().getSamplesPaginated(sessionId, limit, offset)

    fun computeRuntimePredictions(
        liveSnap: LiveBatterySnapshot,
        todayOverview: PeriodOverviewMetrics,
        todayApps: List<AppUsageSummary>,
        currentPkg: String?,
        activeDischargeSession: BatterySessionEntity?
    ): RuntimePredictions {
        if (liveSnap.isCharging) {
            return RuntimePredictions(
                hasSufficientData = false,
                note = "Device is currently charging; discharge runtime predictions resume on battery."
            )
        }
        val remMah = liveSnap.remainingMah
        val volt = liveSnap.voltageV
        if (remMah == null || remMah <= 0.0 || volt == null || volt <= 2.5) {
            return RuntimePredictions(
                hasSufficientData = false,
                note = "Waiting for valid charge-counter (mAh) and voltage readings."
            )
        }

        val allAppAvgPowerW = TelemetryCalculators.calculateAveragePowerW(
            todayOverview.totalEnergyJoules,
            todayOverview.combinedAppForegroundMs
        )
        val remScreenOn = TelemetryCalculators.calculateRemainingTimeSeconds(remMah, volt, allAppAvgPowerW)

        val currentApp = currentPkg?.let { pkg -> todayApps.firstOrNull { it.packageName == pkg } }
        val remCurrentApp = TelemetryCalculators.calculateRemainingTimeSeconds(
            remMah,
            volt,
            currentApp?.avgPowerW
        )

        val recentPowerW = liveSnap.powerW?.takeIf { it > 0.1 } ?: allAppAvgPowerW
        val remRecent = TelemetryCalculators.calculateRemainingTimeSeconds(remMah, volt, recentPowerW)

        val sessionPowerW = activeDischargeSession?.takeIf { !it.isCharging }?.avgPowerW
        val remSession = TelemetryCalculators.calculateRemainingTimeSeconds(remMah, volt, sessionPowerW)

        val hasAny = remScreenOn != null || remCurrentApp != null || remRecent != null || remSession != null
        return RuntimePredictions(
            remainingScreenOnSeconds = remScreenOn,
            remainingCurrentAppSeconds = remCurrentApp,
            remainingRecentUsageSeconds = remRecent,
            remainingDischargeSessionSeconds = remSession,
            currentAppName = currentApp?.appName,
            hasSufficientData = hasAny,
            note = if (hasAny) {
                "Estimated from measured mAh, voltage, and observed power draw."
            } else {
                "Collecting more on-battery samples before predicting runtime."
            }
        )
    }

    fun getMonitoringHealthStatus(settings: UserSettings): MonitoringHealthStatus {
        val acc = PermissionHelper.isAccessibilityEnabled(context)
        val usage = PermissionHelper.isUsageAccessGranted(context)
        val overlay = PermissionHelper.isOverlayGranted(context)
        val notif = PermissionHelper.isNotificationsGranted(context)
        val ignoreOpt = PermissionHelper.isIgnoringBatteryOptimizations(context)
        val serviceRunning = MonitoringForegroundService.isRunning
        val usbAvailable = context.getSystemService(Context.USB_SERVICE) as? UsbManager != null

        val fgStatus = when {
            !settings.foregroundTrackingEnabled -> SubsystemStatus.INACTIVE
            !acc && !usage -> SubsystemStatus.PERMISSION_REQUIRED
            !serviceRunning -> SubsystemStatus.RESTRICTED
            else -> SubsystemStatus.ACTIVE
        }
        val screenStatus = when {
            !settings.screenTimeTrackingEnabled -> SubsystemStatus.INACTIVE
            !serviceRunning -> SubsystemStatus.RESTRICTED
            else -> SubsystemStatus.ACTIVE
        }
        val batStatus = when {
            !settings.batteryMonitoringEnabled -> SubsystemStatus.INACTIVE
            !serviceRunning -> SubsystemStatus.RESTRICTED
            else -> SubsystemStatus.ACTIVE
        }
        val netStatus = when {
            !settings.networkMonitoringEnabled -> SubsystemStatus.INACTIVE
            !usage -> SubsystemStatus.PERMISSION_REQUIRED
            else -> SubsystemStatus.ACTIVE
        }
        val usbStatus = when {
            !usbAvailable -> SubsystemStatus.UNAVAILABLE
            !settings.usbMonitoringEnabled -> SubsystemStatus.INACTIVE
            else -> SubsystemStatus.ACTIVE
        }
        val bgStatus = when {
            !serviceRunning -> SubsystemStatus.INACTIVE
            !ignoreOpt -> SubsystemStatus.RESTRICTED
            else -> SubsystemStatus.ACTIVE
        }

        return MonitoringHealthStatus(
            foregroundTracking = fgStatus,
            screenTimeTracking = screenStatus,
            batteryMonitoring = batStatus,
            networkMonitoring = netStatus,
            usbMonitoring = usbStatus,
            backgroundService = bgStatus,
            accessibilityGranted = acc,
            usageAccessGranted = usage,
            overlayGranted = overlay,
            notificationsGranted = notif,
            ignoringBatteryOptimizations = ignoreOpt,
            lastCollectionMs = settings.lastCollectionMs.takeIf { it > 0L },
            lastAggregationMs = settings.lastAggregationMs.takeIf { it > 0L },
            lastBackupMs = settings.lastBackupMs.takeIf { it > 0L }
        )
    }

    fun generateInsights(
        overview: PeriodOverviewMetrics,
        apps: List<AppUsageSummary>,
        hourlyProfile: List<HourlyScreenPoint>,
        capacity: BatteryCapacitySummary,
        live: LiveBatterySnapshot,
        settings: UserSettings
    ): List<InsightItem> {
        val list = mutableListOf<InsightItem>()
        val topApp = apps.firstOrNull()
        if (topApp != null) {
            list.add(
                InsightItem(
                    id = "top_app",
                    category = "Usage",
                    title = "Most Used: ${topApp.appName}",
                    detail = "${TelemetryCalculators.formatDurationSeconds(topApp.totalForegroundMs)} (${String.format("%.1f", topApp.shareOfForegroundPct)}% of active app time)"
                )
            )
        }
        val peakHour = hourlyProfile.maxByOrNull { it.screenOnMs }?.takeIf { it.screenOnMs > 0L }
        if (peakHour != null) {
            list.add(
                InsightItem(
                    id = "peak_hour",
                    category = "Screen Time",
                    title = "Peak Activity Window: %02d:00–%02d:00".format(peakHour.hour, (peakHour.hour + 1) % 24),
                    detail = "${TelemetryCalculators.formatDurationSeconds(peakHour.screenOnMs)} recorded in this clock hour."
                )
            )
        }
        val topBatteryApp = apps.filter { it.attributedMah != null }.maxByOrNull { it.attributedMah ?: 0.0 }
        if (topBatteryApp != null && topBatteryApp.attributedMah != null) {
            list.add(
                InsightItem(
                    id = "top_bat_app",
                    category = "Battery",
                    title = "Highest Estimated Draw: ${topBatteryApp.appName}",
                    detail = "%.1f mAh attributed (%s avg power)".format(
                        topBatteryApp.attributedMah,
                        TelemetryCalculators.formatValue(topBatteryApp.avgPowerW, 2, "W")
                    )
                )
            )
        }
        if (overview.screenOffDischargeMah != null && overview.screenOffDischargeMah > 0.0) {
            list.add(
                InsightItem(
                    id = "screen_off_draw",
                    category = "Battery",
                    title = "Screen-Off Standby Discharge",
                    detail = "%.1f mAh consumed at device level while screen was off (never assigned to apps).".format(
                        overview.screenOffDischargeMah
                    )
                )
            )
        }
        if (live.remainingMah == null) {
            list.add(
                InsightItem(
                    id = "coverage_warn",
                    category = "Coverage",
                    title = "Charge Counter Unavailable",
                    detail = "Device hardware did not report BATTERY_PROPERTY_CHARGE_COUNTER; mAh estimates rely on current integration when available.",
                    isWarning = true
                )
            )
        }
        if (capacity.combinedHealthPct != null) {
            list.add(
                InsightItem(
                    id = "health_status",
                    category = "Battery Health",
                    title = "Estimated Health: %.1f%%".format(capacity.combinedHealthPct),
                    detail = "${capacity.confidenceLabel}."
                )
            )
        }
        val topNetApp = apps.filter { it.totalNetworkBytes != null }.maxByOrNull { it.totalNetworkBytes ?: 0L }
        if (topNetApp != null && topNetApp.totalNetworkBytes != null) {
            list.add(
                InsightItem(
                    id = "top_net",
                    category = "Network",
                    title = "Top Network Consumer: ${topNetApp.appName}",
                    detail = "${TelemetryCalculators.formatBytes(topNetApp.totalNetworkBytes)} total (${TelemetryCalculators.formatBytes(topNetApp.totalWifiBytes)} Wi-Fi, ${TelemetryCalculators.formatBytes(topNetApp.totalMobileBytes)} Mobile)."
                )
            )
        }
        val mobMb = (overview.mobileBytes ?: 0L) / (1024.0 * 1024.0)
        if (settings.monthlyDataAllowanceMb > 0L) {
            val pct = (mobMb / settings.monthlyDataAllowanceMb.toDouble()) * 100.0
            if (pct >= settings.mobileWarningThresholdPct) {
                list.add(
                    InsightItem(
                        id = "mob_warn",
                        category = "Network",
                        title = "Mobile Data Threshold Reached",
                        detail = "%.1f%% of %d MB monthly allowance used.".format(pct, settings.monthlyDataAllowanceMb),
                        isWarning = true
                    )
                )
            }
        }
        return list
    }

    private fun buildAppSummaries(
        apps: List<AppIdentityEntity>,
        hourly: List<HourlyAppAggregateEntity>,
        rawFg: List<RawForegroundSessionEntity>,
        netRecords: List<NetworkHourlyRecordEntity>,
        includeSystem: Boolean,
        sortOption: AppSortOption
    ): List<AppUsageSummary> {
        val appMap = apps.associateBy { it.packageName }
        val now = System.currentTimeMillis()
        val unaggregatedFg = rawFg.filter { !it.isAggregated }

        val allPkgs = (hourly.map { it.packageName } +
            unaggregatedFg.map { it.packageName } +
            netRecords.map { it.packageName }).distinct()

        val hourlyByPkg = hourly.groupBy { it.packageName }
        val rawByPkg = unaggregatedFg.groupBy { it.packageName }
        val netByPkg = netRecords.groupBy { it.packageName }

        val preliminary = allPkgs.mapNotNull { pkg ->
            val identity = appMap[pkg]
            val isSys = identity?.isSystemApp ?: false
            if (!includeSystem && isSys) return@mapNotNull null

            val hList = hourlyByPkg[pkg].orEmpty()
            val rList = rawByPkg[pkg].orEmpty()
            val nList = netByPkg[pkg].orEmpty()

            val hTotalMs = hList.sumOf { it.totalForegroundMs }
            val hOnBatMs = hList.sumOf { it.onBatteryForegroundMs }
            val hChgMs = hList.sumOf { it.chargingForegroundMs }
            val rTotalMs = rList.sumOf { ((it.endTimeMs ?: now) - it.startTimeMs).coerceAtLeast(0L) }
            val rOnBatMs = rList.filter { it.isOnBattery }.sumOf { ((it.endTimeMs ?: now) - it.startTimeMs).coerceAtLeast(0L) }
            val rChgMs = rList.filter { !it.isOnBattery }.sumOf { ((it.endTimeMs ?: now) - it.startTimeMs).coerceAtLeast(0L) }

            val totalMs = hTotalMs + rTotalMs
            val onBatMs = hOnBatMs + rOnBatMs
            val chgMs = hChgMs + rChgMs
            val sessions = hList.sumOf { it.sessionCount } + rList.size
            val launches = hList.sumOf { it.launchCount } + rList.size
            val avgSess = if (sessions > 0) totalMs / sessions else 0L

            val mahList = hList.mapNotNull { it.attributedMah } + rList.mapNotNull { it.attributedMah }
            val energyList = hList.mapNotNull { it.attributedEnergyJoules } + rList.mapNotNull { it.attributedEnergyJoules }
            val totalMah = mahList.takeIf { it.isNotEmpty() }?.sum()
            val totalEnergy = energyList.takeIf { it.isNotEmpty() }?.sum()

            val avgCur = TelemetryCalculators.calculateAverageCurrentMa(totalMah, onBatMs)
            val avgPow = TelemetryCalculators.calculateAveragePowerW(totalEnergy, onBatMs)

            val wifiRx = nList.mapNotNull { it.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val wifiTx = nList.mapNotNull { it.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val mobRx = nList.mapNotNull { it.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val mobTx = nList.mapNotNull { it.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()

            if (totalMs == 0L && wifiRx == null && wifiTx == null && mobRx == null && mobTx == null) {
                return@mapNotNull null
            }

            AppUsageSummary(
                packageName = pkg,
                appName = identity?.appName ?: pkg,
                isSystemApp = isSys,
                totalForegroundMs = totalMs,
                onBatteryForegroundMs = onBatMs,
                chargingForegroundMs = chgMs,
                sessionCount = sessions,
                launchCount = launches,
                avgSessionMs = avgSess,
                shareOfForegroundPct = 0f,
                attributedMah = totalMah,
                attributedEnergyJoules = totalEnergy,
                avgCurrentMa = avgCur,
                avgPowerW = avgPow,
                wifiRxBytes = wifiRx,
                wifiTxBytes = wifiTx,
                mobileRxBytes = mobRx,
                mobileTxBytes = mobTx,
                measurementQuality = if (totalMah != null) MeasurementQuality.MEASURED else MeasurementQuality.PARTIAL
            )
        }

        val combinedFg = preliminary.sumOf { it.totalForegroundMs }.coerceAtLeast(1L)
        val withShares = preliminary.map {
            it.copy(shareOfForegroundPct = (it.totalForegroundMs.toFloat() / combinedFg.toFloat()) * 100f)
        }

        return when (sortOption) {
            AppSortOption.FOREGROUND_TIME -> withShares.sortedByDescending { it.totalForegroundMs }
            AppSortOption.BATTERY_MAH -> withShares.sortedByDescending { it.attributedMah ?: -1.0 }
            AppSortOption.ENERGY_JOULES -> withShares.sortedByDescending { it.attributedEnergyJoules ?: -1.0 }
            AppSortOption.AVERAGE_POWER -> withShares.sortedByDescending { it.avgPowerW ?: -1.0 }
            AppSortOption.SESSION_COUNT -> withShares.sortedByDescending { it.sessionCount }
            AppSortOption.NETWORK_BYTES -> withShares.sortedByDescending { it.totalNetworkBytes ?: -1L }
        }
    }

    fun sortForNetwork(list: List<AppUsageSummary>, sortOption: NetworkSortOption): List<AppUsageSummary> {
        return when (sortOption) {
            NetworkSortOption.TOTAL -> list.sortedByDescending { it.totalNetworkBytes ?: -1L }
            NetworkSortOption.DOWNLOAD -> list.sortedByDescending { it.totalDownloadBytes ?: -1L }
            NetworkSortOption.UPLOAD -> list.sortedByDescending { it.totalUploadBytes ?: -1L }
            NetworkSortOption.WIFI -> list.sortedByDescending { it.totalWifiBytes ?: -1L }
            NetworkSortOption.MOBILE -> list.sortedByDescending { it.totalMobileBytes ?: -1L }
        }
    }
}
