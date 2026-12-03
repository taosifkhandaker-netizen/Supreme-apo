package com.example.monitoring

import androidx.room.withTransaction
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.MonitoringEventLogEntity
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.SupremeDatabase
import com.example.data.prefs.SettingsRepository
import com.example.domain.MeasurementQuality
import com.example.domain.TelemetryCalculators
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

class AggregationAndCleanupEngine(
    private val db: SupremeDatabase,
    private val settingsRepository: SettingsRepository
) {
    private val mutex = Mutex()

    companion object {
        const val RAW_RETENTION_MS = 24 * 60 * 60 * 1000L
    }

    suspend fun rebuildAggregatesForDates(
        dates: List<String>,
        sinceMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (dates.isEmpty()) return 0
        db.withTransaction {
            db.hourlyAggregateDao().deleteForDates(dates)
            db.dailyAggregateDao().deleteForDates(dates)
            db.foregroundSessionDao().markUnaggregatedSince(sinceMs)
            db.screenSessionDao().markUnaggregatedSince(sinceMs)
        }
        return runAggregationAndSafeCleanup(nowMs)
    }

    suspend fun runAggregationAndSafeCleanup(nowMs: Long = System.currentTimeMillis()): Int = mutex.withLock {
        val fgDao = db.foregroundSessionDao()
        val scrDao = db.screenSessionDao()
        val hourlyDao = db.hourlyAggregateDao()
        val dailyDao = db.dailyAggregateDao()
        val netDao = db.networkHourlyDao()
        val usbDao = db.usbAndPowerDao()
        val batterySessionDao = db.batterySessionDao()
        val logDao = db.monitoringLogDao()

        var processedCount = 0
        val zone = ZoneId.systemDefault()

        db.withTransaction {
            val pendingFg = fgDao.getUnaggregatedFinalizedSessions()
            val pendingScr = scrDao.getUnaggregatedFinalizedSessions()

            val touchedDates = mutableSetOf<String>()

            // 1. Split each finalized foreground session across local clock hour boundaries
            for (session in pendingFg) {
                val endMs = session.endTimeMs ?: continue
                if (endMs <= session.startTimeMs) {
                    fgDao.markAggregated(listOf(session.id))
                    continue
                }
                splitIntoHourSlices(session.startTimeMs, endMs, zone).forEachIndexed { idx, slice ->
                    val ratio = slice.durationMs.toDouble() / session.durationMs.coerceAtLeast(1L).toDouble()
                    val hourStart = TelemetryCalculators.hourBucketStartMs(slice.startMs, zone)
                    val dateStr = TelemetryCalculators.localDateString(slice.startMs, zone)
                    val hourInt = TelemetryCalculators.localHour(slice.startMs, zone)
                    touchedDates.add(dateStr)

                    val existing = hourlyDao.getBucket(session.packageName, hourStart)
                    val addOnBatMs = if (session.isOnBattery) slice.durationMs else 0L
                    val addChgMs = if (!session.isOnBattery) slice.durationMs else 0L
                    val addMah = session.attributedMah?.let { it * ratio }
                    val addEnergy = session.attributedEnergyJoules?.let { it * ratio }

                    val newTotalMs = (existing?.totalForegroundMs ?: 0L) + slice.durationMs
                    val newOnBatMs = (existing?.onBatteryForegroundMs ?: 0L) + addOnBatMs
                    val newChgMs = (existing?.chargingForegroundMs ?: 0L) + addChgMs
                    val newMah = combineNullableSum(existing?.attributedMah, addMah)
                    val newEnergy = combineNullableSum(existing?.attributedEnergyJoules, addEnergy)

                    hourlyDao.upsert(
                        HourlyAppAggregateEntity(
                            id = existing?.id ?: 0L,
                            packageName = session.packageName,
                            hourStartMs = hourStart,
                            localDate = dateStr,
                            localHour = hourInt,
                            totalForegroundMs = newTotalMs,
                            onBatteryForegroundMs = newOnBatMs,
                            chargingForegroundMs = newChgMs,
                            sessionCount = (existing?.sessionCount ?: 0) + if (idx == 0) 1 else 0,
                            launchCount = (existing?.launchCount ?: 0) + if (idx == 0) 1 else 0,
                            attributedMah = newMah,
                            attributedEnergyJoules = newEnergy,
                            avgCurrentMa = TelemetryCalculators.calculateAverageCurrentMa(newMah, newOnBatMs),
                            avgPowerW = TelemetryCalculators.calculateAveragePowerW(newEnergy, newOnBatMs),
                            wifiRxBytes = existing?.wifiRxBytes,
                            wifiTxBytes = existing?.wifiTxBytes,
                            mobileRxBytes = existing?.mobileRxBytes,
                            mobileTxBytes = existing?.mobileTxBytes,
                            measurementQuality = session.measurementQuality
                        )
                    )
                }
                fgDao.markAggregated(listOf(session.id))
                processedCount++
            }

            // 2. Collect dates touched by screen sessions
            for (scr in pendingScr) {
                val endMs = scr.endTimeMs ?: continue
                splitIntoHourSlices(scr.startTimeMs, endMs, zone).forEach { slice ->
                    touchedDates.add(TelemetryCalculators.localDateString(slice.startMs, zone))
                }
                scrDao.markAggregated(listOf(scr.id))
                processedCount++
            }

            // Also always refresh today's daily aggregate
            touchedDates.add(TelemetryCalculators.localDateString(nowMs, zone))

            // 3. Recompute daily aggregates idempotently for each touched date
            val allBatterySessions = batterySessionDao.getAllSessions()
            val allUsbHistory = usbDao.getAllHistory()

            for (dateStr in touchedDates) {
                val localDate = java.time.LocalDate.parse(dateStr)
                val dayStart = localDate.atStartOfDay(zone).toInstant().toEpochMilli()
                val dayEnd = localDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L

                val hourlyForDay = hourlyDao.getForDate(dateStr)
                val combinedFgMs = hourlyForDay.sumOf { it.totalForegroundMs }
                val appsCount = hourlyForDay.map { it.packageName }.distinct().size
                val sessionsCount = hourlyForDay.sumOf { it.sessionCount }
                val appMah = hourlyForDay.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
                val appEnergy = hourlyForDay.mapNotNull { it.attributedEnergyJoules }.takeIf { it.isNotEmpty() }?.sum()

                // Compute screen-on and screen-off totals for this day from finalized + active screen sessions
                val screenSessions = db.screenSessionDao().let {
                    // Use range query over overlapping sessions around this day
                    val startWindow = dayStart - 24 * 3_600_000L
                    var screenOnMs = 0L
                    var screenOffMs = 0L
                    var screenOffDischarge = 0.0
                    var hasScreenOffMah = false

                    // Query directly via DAO flow snapshot not needed inside transaction; use hourly fallback if empty
                    val rows = pendingScr.filter { it.startTimeMs <= dayEnd && (it.endTimeMs ?: nowMs) >= dayStart }
                    for (r in rows) {
                        val s = maxOf(r.startTimeMs, dayStart)
                        val e = minOf(r.endTimeMs ?: nowMs, dayEnd)
                        if (e > s) {
                            if (r.isScreenOn) screenOnMs += (e - s) else screenOffMs += (e - s)
                            if (!r.isScreenOn && r.screenOffDischargeMah != null) {
                                screenOffDischarge += r.screenOffDischargeMah
                                hasScreenOffMah = true
                            }
                        }
                    }
                    Quad(screenOnMs, screenOffMs, if (hasScreenOffMah) screenOffDischarge else null)
                }

                val existingDaily = dailyDao.getByDate(dateStr)
                val finalScreenOnMs = maxOf(existingDaily?.screenOnMs ?: 0L, screenSessions.a)
                    .let { if (it == 0L) combinedFgMs else it }
                val finalScreenOffMs = maxOf(existingDaily?.screenOffMs ?: 0L, screenSessions.b)
                val finalScreenOffMah = combineNullableMax(existingDaily?.screenOffDischargeMah, screenSessions.c)

                val dayDischargingSessions = allBatterySessions.filter {
                    !it.isCharging && it.startTimeMs in dayStart..dayEnd
                }
                val dayChargingSessions = allBatterySessions.filter {
                    it.isCharging && it.startTimeMs in dayStart..dayEnd
                }
                val wholeDeviceDischarge = dayDischargingSessions.mapNotNull { it.deltaMah }
                    .takeIf { it.isNotEmpty() }?.sum()
                val sessionEnergy = dayDischargingSessions.mapNotNull { it.totalEnergyJoules }
                    .takeIf { it.isNotEmpty() }?.sum()

                val unallocated = if (wholeDeviceDischarge != null) {
                    (wholeDeviceDischarge - (appMah ?: 0.0) - (finalScreenOffMah ?: 0.0)).coerceAtLeast(0.0)
                } else null
                val adjustment = if (wholeDeviceDischarge != null && appMah != null && appMah > wholeDeviceDischarge) {
                    wholeDeviceDischarge - appMah
                } else null

                val netForDay = netDao.getInRange(dayStart, dayEnd)
                val wifiRx = netForDay.mapNotNull { it.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
                val wifiTx = netForDay.mapNotNull { it.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
                val mobRx = netForDay.mapNotNull { it.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
                val mobTx = netForDay.mapNotNull { it.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()

                val usbCount = allUsbHistory.count { it.attachedAtMs in dayStart..dayEnd }

                dailyDao.upsert(
                    DailyAggregateEntity(
                        localDate = dateStr,
                        year = localDate.year,
                        month = localDate.monthValue,
                        dayOfMonth = localDate.dayOfMonth,
                        screenOnMs = finalScreenOnMs,
                        screenOffMs = finalScreenOffMs,
                        combinedAppForegroundMs = combinedFgMs,
                        appsUsedCount = appsCount,
                        totalSessionsCount = sessionsCount,
                        wholeDeviceDischargeMah = wholeDeviceDischarge,
                        appAttributedDischargeMah = appMah,
                        screenOffDischargeMah = finalScreenOffMah,
                        unallocatedDischargeMah = unallocated,
                        reconciliationAdjustmentMah = adjustment,
                        totalEnergyJoules = sessionEnergy ?: appEnergy,
                        chargingSessionsCount = dayChargingSessions.size,
                        dischargingSessionsCount = dayDischargingSessions.size,
                        wifiRxBytes = wifiRx,
                        wifiTxBytes = wifiTx,
                        mobileRxBytes = mobRx,
                        mobileTxBytes = mobTx,
                        usbInsertionsCount = usbCount,
                        measurementQuality = if (wholeDeviceDischarge != null || combinedFgMs > 0L) {
                            MeasurementQuality.MEASURED.name
                        } else {
                            MeasurementQuality.PARTIAL.name
                        }
                    )
                )
            }

            // 4. Safe cleanup: ONLY delete raw sessions & samples >= 24h old AFTER aggregation & finalization!
            val cutoffMs = nowMs - RAW_RETENTION_MS
            val deletedFg = fgDao.deleteExpiredRawSessions(cutoffMs)
            val deletedScr = scrDao.deleteExpiredRawSessions(cutoffMs)
            val deletedSamples = batterySessionDao.deleteExpiredRawSamples(cutoffMs)

            if (processedCount > 0 || deletedFg > 0 || deletedScr > 0 || deletedSamples > 0) {
                logDao.insert(
                    MonitoringEventLogEntity(
                        timestampMs = nowMs,
                        subsystem = "AGGREGATION",
                        eventType = "AGGREGATE_AND_CLEANUP",
                        details = "Aggregated $processedCount records; cleaned $deletedFg fg, $deletedScr scr, $deletedSamples samples >24h",
                        status = "OK"
                    )
                )
            }
        }

        settingsRepository.markAggregationTimestamp(nowMs)
        processedCount
    }

    private data class TimeSlice(val startMs: Long, val endMs: Long) {
        val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
    }

    private data class Quad(val a: Long, val b: Long, val c: Double?)

    private fun splitIntoHourSlices(startMs: Long, endMs: Long, zone: ZoneId): List<TimeSlice> {
        if (endMs <= startMs) return emptyList()
        val result = mutableListOf<TimeSlice>()
        var cursor = startMs
        while (cursor < endMs) {
            val zdt = Instant.ofEpochMilli(cursor).atZone(zone)
            val nextHour = zdt.plusHours(1).withMinute(0).withSecond(0).withNano(0).toInstant().toEpochMilli()
            val sliceEnd = minOf(endMs, nextHour)
            if (sliceEnd > cursor) {
                result.add(TimeSlice(cursor, sliceEnd))
            }
            cursor = sliceEnd.coerceAtLeast(cursor + 1L)
        }
        return result
    }

    private fun combineNullableSum(a: Double?, b: Double?): Double? {
        return when {
            a != null && b != null -> a + b
            a != null -> a
            b != null -> b
            else -> null
        }
    }

    private fun combineNullableMax(a: Double?, b: Double?): Double? {
        return when {
            a != null && b != null -> maxOf(a, b)
            a != null -> a
            b != null -> b
            else -> null
        }
    }
}
