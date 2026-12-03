package com.example.monitoring

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.PowerManager
import com.example.data.db.AppIdentityDao
import com.example.data.db.AppIdentityEntity
import com.example.data.db.ForegroundSessionDao
import com.example.data.db.MonitoringEventLogEntity
import com.example.data.db.MonitoringLogDao
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.ScreenSessionDao
import com.example.data.prefs.SettingsRepository
import com.example.domain.EnergySamplePoint
import com.example.domain.MeasurementQuality
import com.example.domain.TelemetryCalculators
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

/**
 * Enforces single-application foreground attribution, screen-off pause boundaries,
 * and UsageStats reconciliation without double counting.
 */
class ForegroundAttributionCoordinator(
    private val context: Context,
    private val appIdentityDao: AppIdentityDao,
    private val foregroundSessionDao: ForegroundSessionDao,
    private val screenSessionDao: ScreenSessionDao,
    private val batteryMonitor: BatteryMonitorEngine,
    private val settingsRepository: SettingsRepository,
    private val logDao: MonitoringLogDao
) {
    private val mutex = Mutex()

    private val _currentForegroundPackage = MutableStateFlow<String?>(null)
    val currentForegroundPackage: StateFlow<String?> = _currentForegroundPackage.asStateFlow()

    private val _isScreenOn = MutableStateFlow(true)
    val isScreenOn: StateFlow<Boolean> = _isScreenOn.asStateFlow()

    private val ignoredTransientPackages = setOf(
        "com.android.systemui",
        "android",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller"
    )

    suspend fun initializeState() = mutex.withLock {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val screenInteractive = pm?.isInteractive ?: true
        _isScreenOn.value = screenInteractive

        val activeScreen = screenSessionDao.getActiveSession()
        if (activeScreen == null) {
            val battery = batteryMonitor.readCurrentSnapshot()
            screenSessionDao.insert(
                RawScreenSessionEntity(
                    isScreenOn = screenInteractive,
                    startTimeMs = System.currentTimeMillis(),
                    startChargeMah = battery.remainingMah,
                    startBatteryPct = battery.percentage,
                    measurementQuality = MeasurementQuality.MEASURED.name
                )
            )
        }
        val activeFg = foregroundSessionDao.getActiveSession()
        if (activeFg != null && !screenInteractive) {
            closeActiveForegroundLocked(System.currentTimeMillis(), MeasurementQuality.RECOVERED)
        } else {
            _currentForegroundPackage.value = activeFg?.packageName
        }
    }

    suspend fun onAccessibilityWindowFocus(packageName: String, timestampMs: Long = System.currentTimeMillis()) =
        mutex.withLock {
            val settings = settingsRepository.current()
            if (!settings.foregroundTrackingEnabled) return@withLock
            if (!_isScreenOn.value) return@withLock
            if (packageName.isBlank()) return@withLock

            // Consistent attribution policy for system overlays/permission dialogs:
            // Do not attribute transient system overlays or notification shade as standalone app usage
            // unless no previous app exists.
            val currentActive = foregroundSessionDao.getActiveSession()
            if (packageName in ignoredTransientPackages && currentActive != null) {
                return@withLock
            }

            if (currentActive != null && currentActive.packageName == packageName) {
                return@withLock
            }

            ensureAppIdentity(packageName)

            if (currentActive != null) {
                closeActiveForegroundLocked(timestampMs, MeasurementQuality.MEASURED)
            }

            val snap = batteryMonitor.readCurrentSnapshot()
            val screenSession = screenSessionDao.getActiveSession()
            foregroundSessionDao.insert(
                RawForegroundSessionEntity(
                    packageName = packageName,
                    startTimeMs = timestampMs,
                    isOnBattery = !snap.isCharging,
                    screenSessionId = screenSession?.id,
                    startChargeMah = snap.remainingMah,
                    measurementQuality = MeasurementQuality.MEASURED.name,
                    isFinalized = false
                )
            )
            _currentForegroundPackage.value = packageName
            settingsRepository.markCollectionTimestamp(timestampMs)
        }

    suspend fun onChargingStateChanged(isCharging: Boolean, timestampMs: Long = System.currentTimeMillis()) =
        mutex.withLock {
            val activeFg = foregroundSessionDao.getActiveSession() ?: return@withLock
            val activeIsOnBattery = !isCharging
            if (activeFg.isOnBattery == activeIsOnBattery) return@withLock

            // Split foreground interval at exact charging/on-battery boundary so charging time
            // never contaminates on-battery attribution!
            val pkg = activeFg.packageName
            closeActiveForegroundLocked(timestampMs, MeasurementQuality.MEASURED)
            if (_isScreenOn.value) {
                val snap = batteryMonitor.readCurrentSnapshot()
                val screenSession = screenSessionDao.getActiveSession()
                foregroundSessionDao.insert(
                    RawForegroundSessionEntity(
                        packageName = pkg,
                        startTimeMs = timestampMs,
                        isOnBattery = activeIsOnBattery,
                        screenSessionId = screenSession?.id,
                        startChargeMah = snap.remainingMah,
                        measurementQuality = MeasurementQuality.MEASURED.name
                    )
                )
            }
        }

    suspend fun onScreenOff(timestampMs: Long = System.currentTimeMillis()) = mutex.withLock {
        _isScreenOn.value = false
        val settings = settingsRepository.current()
        // 1. Close active app interval and stop screen-on app attribution completely
        closeActiveForegroundLocked(timestampMs, MeasurementQuality.MEASURED)
        _currentForegroundPackage.value = null

        val snap = batteryMonitor.readCurrentSnapshot()

        // 2. Close active screen-on session
        val activeScreen = screenSessionDao.getActiveSession()
        if (activeScreen != null && activeScreen.isScreenOn) {
            val dur = (timestampMs - activeScreen.startTimeMs).coerceAtLeast(0L)
            screenSessionDao.update(
                activeScreen.copy(
                    endTimeMs = timestampMs,
                    durationMs = dur,
                    endChargeMah = snap.remainingMah,
                    endBatteryPct = snap.percentage,
                    isFinalized = true
                )
            )
        }

        // 3. Start screen-off boundary interval if screen-time tracking enabled
        if (settings.screenTimeTrackingEnabled) {
            screenSessionDao.insert(
                RawScreenSessionEntity(
                    isScreenOn = false,
                    startTimeMs = timestampMs,
                    startChargeMah = snap.remainingMah,
                    startBatteryPct = snap.percentage,
                    wasChargingInterrupted = snap.isCharging,
                    measurementQuality = MeasurementQuality.MEASURED.name
                )
            )
        }
    }

    suspend fun onScreenOn(timestampMs: Long = System.currentTimeMillis()) = mutex.withLock {
        _isScreenOn.value = true
        val settings = settingsRepository.current()
        val snap = batteryMonitor.readCurrentSnapshot()

        // 1. Close screen-off interval and compute whole-device screen-off discharge
        val activeScreen = screenSessionDao.getActiveSession()
        if (activeScreen != null && !activeScreen.isScreenOn) {
            val dur = (timestampMs - activeScreen.startTimeMs).coerceAtLeast(0L)
            val offDischarge = TelemetryCalculators.calculateScreenOffDischargeMah(
                beforeMah = activeScreen.startChargeMah,
                afterMah = snap.remainingMah,
                startPct = activeScreen.startBatteryPct,
                endPct = snap.percentage,
                wasChargingInterrupted = activeScreen.wasChargingInterrupted || snap.isCharging
            )
            screenSessionDao.update(
                activeScreen.copy(
                    endTimeMs = timestampMs,
                    durationMs = dur,
                    endChargeMah = snap.remainingMah,
                    endBatteryPct = snap.percentage,
                    screenOffDischargeMah = offDischarge.dischargeMah,
                    measurementQuality = offDischarge.quality.name,
                    isFinalized = true
                )
            )
        } else if (activeScreen != null && activeScreen.isScreenOn) {
            // Already open, leave it
        }

        // 2. Open new screen-on interval
        if (settings.screenTimeTrackingEnabled) {
            screenSessionDao.insert(
                RawScreenSessionEntity(
                    isScreenOn = true,
                    startTimeMs = timestampMs,
                    startChargeMah = snap.remainingMah,
                    startBatteryPct = snap.percentage,
                    measurementQuality = MeasurementQuality.MEASURED.name
                )
            )
        }

        // 3. Reinitialize foreground detection via UsageEvents if available
        if (settings.foregroundTrackingEnabled && PermissionHelper.isUsageAccessGranted(context)) {
            val latestPkg = detectLatestForegroundFromUsageEvents(timestampMs - 30_000L, timestampMs)
            if (latestPkg != null && latestPkg !in ignoredTransientPackages) {
                ensureAppIdentity(latestPkg)
                val screenSession = screenSessionDao.getActiveSession()
                foregroundSessionDao.insert(
                    RawForegroundSessionEntity(
                        packageName = latestPkg,
                        startTimeMs = timestampMs,
                        isOnBattery = !snap.isCharging,
                        screenSessionId = screenSession?.id,
                        startChargeMah = snap.remainingMah,
                        measurementQuality = MeasurementQuality.MEASURED.name
                    )
                )
                _currentForegroundPackage.value = latestPkg
            }
        }
    }

    private fun getAppFirstInstallTimeMs(): Long {
        return runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
        }.getOrDefault(0L)
    }

    /**
     * One-time / idempotent self-healing cleanup for duplicate RECOVERED sessions
     * or pre-install events, rebuilding affected hourly/daily aggregates cleanly.
     */
    suspend fun repairDuplicateRecoveredSessionsIfNeeded(aggregationEngine: AggregationAndCleanupEngine): Int {
        val (deletedIds, affectedDates, minStartMs) = mutex.withLock {
            val now = System.currentTimeMillis()
            val zone = java.time.ZoneId.systemDefault()
            val installMs = getAppFirstInstallTimeMs()
            val all = foregroundSessionDao.getAllOrdered()
            if (all.isEmpty()) return@withLock Triple(emptyList<Long>(), emptySet<String>(), now)

            val measured = all.filter { it.measurementQuality != MeasurementQuality.RECOVERED.name }
            val recovered = all.filter { it.measurementQuality == MeasurementQuality.RECOVERED.name }
            val keptIntervals = measured.map { it.startTimeMs..(it.endTimeMs ?: now) }.toMutableList()

            val toDelete = mutableListOf<Long>()
            val dates = mutableSetOf<String>()
            var earliestAffected = now

            for (row in recovered) {
                val endMs = row.endTimeMs ?: row.startTimeMs
                val beforeInstall = installMs > 0L && row.startTimeMs < (installMs - 60_000L)
                val overlaps = keptIntervals.any { range ->
                    minOf(endMs, range.last) - maxOf(row.startTimeMs, range.first) > 500L
                }
                if (beforeInstall || overlaps) {
                    toDelete.add(row.id)
                    dates.add(TelemetryCalculators.localDateString(row.startTimeMs, zone))
                    dates.add(TelemetryCalculators.localDateString(endMs, zone))
                    if (row.startTimeMs < earliestAffected) earliestAffected = row.startTimeMs
                } else {
                    keptIntervals.add(row.startTimeMs..endMs)
                }
            }

            if (toDelete.isNotEmpty()) {
                toDelete.chunked(500).forEach { chunk ->
                    foregroundSessionDao.deleteByIds(chunk)
                }
                logDao.insert(
                    MonitoringEventLogEntity(
                        timestampMs = now,
                        subsystem = "FOREGROUND",
                        eventType = "DEDUP_REPAIR",
                        details = "Removed ${toDelete.size} duplicate recovered sessions and rebuilt daily totals",
                        status = "OK"
                    )
                )
            }
            Triple(toDelete, dates, earliestAffected)
        }

        if (deletedIds.isNotEmpty() && affectedDates.isNotEmpty()) {
            val dayStartMin = affectedDates.minOf { dateStr ->
                java.time.LocalDate.parse(dateStr)
                    .atStartOfDay(java.time.ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            }
            aggregationEngine.rebuildAggregatesForDates(
                dates = affectedDates.toList(),
                sinceMs = minOf(minStartMs, dayStartMin)
            )
        }
        return deletedIds.size
    }

    /**
     * Reconciles historical foreground intervals from Android UsageEvents when Usage Access is granted
     * without duplicating intervals already captured by AccessibilityService or prior reconciliations.
     */
    suspend fun reconcileFromUsageEvents(lookbackHours: Int = 24): Int = mutex.withLock {
        if (!PermissionHelper.isUsageAccessGranted(context)) return@withLock 0
        val settings = settingsRepository.current()
        if (!settings.foregroundTrackingEnabled) return@withLock 0

        val now = System.currentTimeMillis()
        val installMs = getAppFirstInstallTimeMs()
        val lookbackStart = now - lookbackHours * 3_600_000L
        val start = if (installMs > 0L) maxOf(lookbackStart, installMs) else lookbackStart
        if (start >= now) return@withLock 0

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return@withLock 0
        val events = usm.queryEvents(start, now) ?: return@withLock 0

        val existing = foregroundSessionDao.getAllInRange(start - 60_000L, now)
        val existingIntervals = existing.map { it.startTimeMs..(it.endTimeMs ?: now) }.toMutableList()

        val event = UsageEvents.Event()
        var currentPkg: String? = null
        var currentStart: Long? = null
        var recoveredCount = 0

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            if (pkg in ignoredTransientPackages) continue
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    if (currentPkg != null && currentStart != null && event.timeStamp > currentStart) {
                        if (insertRecoveredIfNoOverlap(currentPkg, currentStart, event.timeStamp, existingIntervals)) {
                            recoveredCount++
                        }
                    }
                    currentPkg = pkg
                    currentStart = event.timeStamp
                }
                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED -> {
                    if (currentPkg == pkg && currentStart != null && event.timeStamp > currentStart) {
                        if (insertRecoveredIfNoOverlap(pkg, currentStart, event.timeStamp, existingIntervals)) {
                            recoveredCount++
                        }
                        currentPkg = null
                        currentStart = null
                    }
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                UsageEvents.Event.KEYGUARD_SHOWN,
                26, // DEVICE_SHUTDOWN
                27  // DEVICE_STARTUP
                -> {
                    if (currentPkg != null && currentStart != null && event.timeStamp > currentStart) {
                        if (insertRecoveredIfNoOverlap(currentPkg, currentStart, event.timeStamp, existingIntervals)) {
                            recoveredCount++
                        }
                    }
                    currentPkg = null
                    currentStart = null
                }
            }
        }
        if (recoveredCount > 0) {
            logDao.insert(
                MonitoringEventLogEntity(
                    timestampMs = now,
                    subsystem = "FOREGROUND",
                    eventType = "RECONCILED",
                    details = "Recovered $recoveredCount non-overlapping intervals via UsageEvents",
                    status = "OK"
                )
            )
        }
        recoveredCount
    }

    private suspend fun insertRecoveredIfNoOverlap(
        pkg: String,
        startMs: Long,
        endMs: Long,
        existingIntervals: MutableList<LongRange>
    ): Boolean {
        val duration = endMs - startMs
        if (duration < 1000L) return false
        val overlaps = existingIntervals.any { range ->
            minOf(endMs, range.last) - maxOf(startMs, range.first) > 500L
        }
        if (overlaps) return false
        ensureAppIdentity(pkg)
        foregroundSessionDao.insert(
            RawForegroundSessionEntity(
                packageName = pkg,
                startTimeMs = startMs,
                endTimeMs = endMs,
                durationMs = duration,
                isOnBattery = true,
                measurementQuality = MeasurementQuality.RECOVERED.name,
                isFinalized = true
            )
        )
        existingIntervals.add(startMs..endMs)
        return true
    }

    private suspend fun closeActiveForegroundLocked(endMs: Long, quality: MeasurementQuality) {
        val active = foregroundSessionDao.getActiveSession() ?: return
        val safeEnd = endMs.coerceAtLeast(active.startTimeMs)
        val dur = safeEnd - active.startTimeMs
        val snap = batteryMonitor.readCurrentSnapshot()

        // Compute attributed mAh & energy from overlapping battery samples inside [startTimeMs, safeEnd]
        val samples = batteryMonitor.getSamplesBetween(active.startTimeMs, safeEnd)
        val attributedMah: Double?
        val attributedEnergyJ: Double?
        val avgCurrentMa: Double?
        val avgPowerW: Double?
        val finalQuality: MeasurementQuality

        if (!active.isOnBattery) {
            // Charging foreground time must NEVER count as battery discharge consumption!
            attributedMah = null
            attributedEnergyJ = null
            avgCurrentMa = null
            avgPowerW = null
            finalQuality = quality
        } else {
            val counterDelta = if (active.startChargeMah != null && snap.remainingMah != null) {
                (active.startChargeMah - snap.remainingMah).takeIf { it >= 0.0 }
            } else null

            val energySamples = samples.filter { !it.isCharging }.map {
                EnergySamplePoint(it.timestampMs, it.powerW, it.isCharging, it.isScreenOn)
            }
            val integratedEnergy = TelemetryCalculators.integrateEnergyJoules(energySamples)
                ?: if (snap.powerW != null && dur >= 2_000L) {
                    abs(snap.powerW) * (dur / 1000.0)
                } else null

            val sampleCurrentAvg = samples.filter { !it.isCharging }.mapNotNull { it.currentMa?.let(::abs) }
                .takeIf { it.isNotEmpty() }?.average()
                ?: snap.currentMa?.let(::abs)

            val integratedMah = if (counterDelta != null && counterDelta > 0.05) {
                counterDelta
            } else if (sampleCurrentAvg != null && dur >= 2_000L) {
                sampleCurrentAvg * (dur / 3_600_000.0)
            } else null

            attributedMah = integratedMah
            attributedEnergyJ = integratedEnergy
            avgCurrentMa = TelemetryCalculators.calculateAverageCurrentMa(attributedMah, dur)
                ?: sampleCurrentAvg
            avgPowerW = TelemetryCalculators.calculateAveragePowerW(attributedEnergyJ, dur)
                ?: snap.powerW?.let(::abs)
            finalQuality = if (counterDelta != null) MeasurementQuality.MEASURED else if (attributedMah != null) MeasurementQuality.ESTIMATED else MeasurementQuality.UNAVAILABLE
        }

        foregroundSessionDao.update(
            active.copy(
                endTimeMs = safeEnd,
                durationMs = dur,
                endChargeMah = snap.remainingMah,
                attributedMah = attributedMah,
                attributedEnergyJoules = attributedEnergyJ,
                avgCurrentMa = avgCurrentMa,
                avgPowerW = avgPowerW,
                measurementQuality = finalQuality.name,
                isFinalized = true
            )
        )
    }

    suspend fun syncInstalledAppCatalog() {
        val pm = context.packageManager
        val installed = runCatching { pm.getInstalledApplications(PackageManager.GET_META_DATA) }
            .getOrDefault(emptyList())
        val now = System.currentTimeMillis()
        val entities = installed.map { info ->
            val label = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(info.packageName)
            val isSys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            AppIdentityEntity(
                packageName = info.packageName,
                appName = label,
                uid = info.uid,
                isSystemApp = isSys,
                lastUpdatedAtMs = now
            )
        }
        if (entities.isNotEmpty()) {
            appIdentityDao.upsertAll(entities)
        }
    }

    suspend fun ensureAppIdentity(packageName: String) {
        val existing = appIdentityDao.getByPackage(packageName)
        if (existing != null && existing.appName != existing.packageName) return
        val pm = context.packageManager
        val info = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull()
        val label = info?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
            ?: if (packageName == context.packageName) "Supreme ON" else packageName
        val isSys = info?.let { (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0 } ?: false
        val uid = info?.uid ?: -1
        appIdentityDao.upsert(
            AppIdentityEntity(
                packageName = packageName,
                appName = label,
                uid = uid,
                isSystemApp = isSys,
                lastUpdatedAtMs = System.currentTimeMillis()
            )
        )
    }

    private fun detectLatestForegroundFromUsageEvents(startMs: Long, endMs: Long): String? {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val events = usm.queryEvents(startMs, endMs) ?: return null
        val event = UsageEvents.Event()
        var latestPkg: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                latestPkg = event.packageName
            }
        }
        return latestPkg
    }
}
