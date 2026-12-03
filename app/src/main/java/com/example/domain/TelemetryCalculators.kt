package com.example.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

data class EnergySamplePoint(
    val timestampMs: Long,
    val powerW: Double?,
    val isCharging: Boolean,
    val isScreenOn: Boolean
)

data class ChargingPowerSample(
    val timestampMs: Long,
    val batteryPct: Int,
    val currentMa: Double?,
    val powerW: Double?,
    val isScreenOn: Boolean
)

data class ChargingPowerStats(
    val screenOnMinW: Double?,
    val screenOnAvgW: Double?,
    val screenOnMaxW: Double?,
    val screenOffMinW: Double?,
    val screenOffAvgW: Double?,
    val screenOffMaxW: Double?,
    val overallMinW: Double?,
    val overallAvgW: Double?,
    val overallMaxW: Double?,
    val plateauExcludedMs: Long,
    val plateauUncertain: Boolean
)

data class ScreenOffDischargeResult(
    val dischargeMah: Double?,
    val quality: MeasurementQuality,
    val note: String
)

data class CapacityEligibilityResult(
    val isEligible: Boolean,
    val estimatedCapacityMah: Double?,
    val pctDelta: Int,
    val mahDelta: Double?,
    val rejectionReason: String?
)

object TelemetryCalculators {

    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun localDateString(timestampMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        return Instant.ofEpochMilli(timestampMs).atZone(zoneId).toLocalDate().format(dateFormatter)
    }

    fun localHour(timestampMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): Int {
        return Instant.ofEpochMilli(timestampMs).atZone(zoneId).hour
    }

    fun hourBucketStartMs(timestampMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): Long {
        val zdt = Instant.ofEpochMilli(timestampMs).atZone(zoneId)
            .withMinute(0)
            .withSecond(0)
            .withNano(0)
        return zdt.toInstant().toEpochMilli()
    }

    fun dateRangeBounds(
        filter: TimeFilter,
        customStartDate: LocalDate? = null,
        customEndDate: LocalDate? = null,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis()
    ): Pair<Long, Long> {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val endOfToday = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
        return when (filter) {
            TimeFilter.TODAY -> today.atStartOfDay(zoneId).toInstant().toEpochMilli() to endOfToday
            TimeFilter.YESTERDAY -> {
                val y = today.minusDays(1)
                y.atStartOfDay(zoneId).toInstant().toEpochMilli() to
                    (today.atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L)
            }
            TimeFilter.THIS_WEEK -> {
                val startOfWeek = today.minusDays((today.dayOfWeek.value - 1).toLong())
                startOfWeek.atStartOfDay(zoneId).toInstant().toEpochMilli() to endOfToday
            }
            TimeFilter.LAST_7_DAYS -> {
                today.minusDays(6).atStartOfDay(zoneId).toInstant().toEpochMilli() to endOfToday
            }
            TimeFilter.LAST_30_DAYS -> {
                today.minusDays(29).atStartOfDay(zoneId).toInstant().toEpochMilli() to endOfToday
            }
            TimeFilter.THIS_MONTH -> {
                today.withDayOfMonth(1).atStartOfDay(zoneId).toInstant().toEpochMilli() to endOfToday
            }
            TimeFilter.LAST_MONTH -> {
                val firstThisMonth = today.withDayOfMonth(1)
                val firstLastMonth = firstThisMonth.minusMonths(1)
                firstLastMonth.atStartOfDay(zoneId).toInstant().toEpochMilli() to
                    (firstThisMonth.atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L)
            }
            TimeFilter.THIS_YEAR -> {
                today.withDayOfYear(1).atStartOfDay(zoneId).toInstant().toEpochMilli() to endOfToday
            }
            TimeFilter.LIFETIME -> 0L to endOfToday
            TimeFilter.CUSTOM -> {
                val start = (customStartDate ?: today).atStartOfDay(zoneId).toInstant().toEpochMilli()
                val end = (customEndDate ?: today).plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
                minOf(start, end) to maxOf(start, end)
            }
        }
    }

    /**
     * Second-level duration formatter across the entire app (e.g., "1h 23m 55s").
     */
    fun formatDurationSeconds(durationMs: Long): String {
        val safeSec = (durationMs.coerceAtLeast(0L) / 1000L)
        val hours = safeSec / 3600L
        val minutes = (safeSec % 3600L) / 60L
        val seconds = safeSec % 60L
        return when {
            hours > 0 -> "${hours}h ${minutes}m ${seconds}s"
            minutes > 0 -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }

    /**
     * Floating timer format:
     * Full Precision: HH:MM:SS
     * Compact: HH:MM when >= 1 hour, +MM:SS when < 1 hour
     */
    fun formatFloatingDuration(durationMs: Long?, compact: Boolean): String {
        if (durationMs == null || durationMs < 0L) return "--:--"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (!compact) {
            "%02d:%02d:%02d".format(hours, minutes, seconds)
        } else if (hours > 0) {
            "%02d:%02d".format(hours, minutes)
        } else {
            "+%02d:%02d".format(minutes, seconds)
        }
    }

    fun formatBytes(bytes: Long?): String {
        if (bytes == null) return "Unavailable"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return "%.1f KB".format(kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return "%.2f MB".format(mb)
        val gb = mb / 1024.0
        return "%.2f GB".format(gb)
    }

    fun formatValue(value: Double?, decimals: Int = 1, unit: String = ""): String {
        if (value == null || value.isNaN() || value.isInfinite()) return "Unavailable"
        val formatted = "%.${decimals}f".format(value)
        return if (unit.isEmpty()) formatted else "$formatted $unit"
    }

    fun calculatePowerW(voltageV: Double, currentMa: Double): Double {
        return voltageV * (currentMa / 1000.0)
    }

    /**
     * Numerical trapezoidal integration of power over time, skipping intervals larger than maxGapMs.
     */
    fun integrateEnergyJoules(
        samples: List<EnergySamplePoint>,
        maxGapMs: Long = 120_000L
    ): Double? {
        if (samples.size < 2) return null
        val sorted = samples.sortedBy { it.timestampMs }
        var totalJoules = 0.0
        var validPairs = 0
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1]
            val curr = sorted[i]
            val dtMs = curr.timestampMs - prev.timestampMs
            if (dtMs <= 0L || dtMs > maxGapMs) continue
            val p1 = prev.powerW?.let { abs(it) } ?: continue
            val p2 = curr.powerW?.let { abs(it) } ?: continue
            val avgP = (p1 + p2) / 2.0
            totalJoules += avgP * (dtMs / 1000.0)
            validPairs++
        }
        return if (validPairs > 0) totalJoules else null
    }

    /**
     * Screen-off discharge formula:
     * Screen-Off Discharge (mAh) = Remaining Charge Before Screen-Off - Remaining Charge After Screen-On
     */
    fun calculateScreenOffDischargeMah(
        beforeMah: Double?,
        afterMah: Double?,
        startPct: Int,
        endPct: Int,
        wasChargingInterrupted: Boolean
    ): ScreenOffDischargeResult {
        if (wasChargingInterrupted) {
            return ScreenOffDischargeResult(
                dischargeMah = null,
                quality = MeasurementQuality.PARTIAL,
                note = "Charging occurred during screen-off interval"
            )
        }
        if (beforeMah == null || afterMah == null || beforeMah <= 0.0 || afterMah < 0.0) {
            return ScreenOffDischargeResult(
                dischargeMah = null,
                quality = MeasurementQuality.UNAVAILABLE,
                note = "Charge-counter boundaries unavailable"
            )
        }
        val delta = beforeMah - afterMah
        if (delta < -15.0) {
            return ScreenOffDischargeResult(
                dischargeMah = null,
                quality = MeasurementQuality.UNAVAILABLE,
                note = "Inconsistent counter increase during discharge"
            )
        }
        if (endPct > startPct + 1) {
            return ScreenOffDischargeResult(
                dischargeMah = null,
                quality = MeasurementQuality.UNAVAILABLE,
                note = "Battery percentage rose without charging"
            )
        }
        return ScreenOffDischargeResult(
            dischargeMah = delta.coerceAtLeast(0.0),
            quality = MeasurementQuality.MEASURED,
            note = "Measured from screen-off/on boundaries"
        )
    }

    /**
     * Capacity estimation eligibility and calculation:
     * Estimated Capacity (mAh) = (|Delta mAh| / |Delta %|) * 100
     * Requires |Delta %| >= 20 percentage points, valid non-negative charge counters, no huge gaps.
     */
    fun evaluateCapacitySession(
        startMah: Double?,
        endMah: Double?,
        startPct: Int,
        endPct: Int,
        isCharging: Boolean,
        gapMs: Long,
        durationMs: Long
    ): CapacityEligibilityResult {
        val pctDelta = abs(endPct - startPct)
        if (startMah == null || endMah == null || startMah <= 0.0 || endMah <= 0.0) {
            return CapacityEligibilityResult(false, null, pctDelta, null, "Invalid charge-counter boundary")
        }
        if (startPct !in 0..100 || endPct !in 0..100) {
            return CapacityEligibilityResult(false, null, pctDelta, null, "Invalid battery percentage")
        }
        if (pctDelta < 20) {
            return CapacityEligibilityResult(false, null, pctDelta, null, "Percentage change < 20 pts ($pctDelta pts)")
        }
        val signedPctDelta = endPct - startPct
        val signedMahDelta = endMah - startMah
        if (isCharging && (signedPctDelta <= 0 || signedMahDelta <= 0.0)) {
            return CapacityEligibilityResult(false, null, pctDelta, null, "Inconsistent charging direction")
        }
        if (!isCharging && (signedPctDelta >= 0 || signedMahDelta >= 0.0)) {
            return CapacityEligibilityResult(false, null, pctDelta, null, "Inconsistent discharging direction")
        }
        if (durationMs > 0L && gapMs > durationMs * 0.5) {
            return CapacityEligibilityResult(false, null, pctDelta, null, "Excessive measurement gaps")
        }
        val mahDelta = abs(signedMahDelta)
        val estimated = (mahDelta / pctDelta.toDouble()) * 100.0
        if (estimated < 400.0 || estimated > 25_000.0) {
            return CapacityEligibilityResult(false, null, pctDelta, mahDelta, "Out-of-range capacity outlier")
        }
        return CapacityEligibilityResult(true, estimated, pctDelta, mahDelta, null)
    }

    /**
     * IQR outlier filtering for battery capacity estimates.
     */
    fun filterCapacityOutliers(values: List<Double>): List<Double> {
        if (values.size < 4) return values
        val sorted = values.sorted()
        val q1 = sorted[sorted.size / 4]
        val q3 = sorted[(sorted.size * 3) / 4]
        val iqr = q3 - q1
        val low = q1 - 1.5 * iqr
        val high = q3 + 1.5 * iqr
        val filtered = sorted.filter { it in low..high }
        return filtered.ifEmpty { values }
    }

    /**
     * Charging power stats excluding charging plateau at 100% or ~80% battery-protection hold.
     */
    fun calculateChargingPowerStats(
        samples: List<ChargingPowerSample>,
        isCharging: Boolean
    ): ChargingPowerStats {
        if (samples.isEmpty()) {
            return ChargingPowerStats(null, null, null, null, null, null, null, null, null, 0L, false)
        }
        val sorted = samples.sortedBy { it.timestampMs }
        var plateauExcludedMs = 0L
        var plateauUncertain = false

        val activeSamples = if (!isCharging) {
            sorted
        } else {
            // Identify tail plateau: sustained pct >= 99 or flat ~80% (79..81) with tiny current (< 120 mA or < 0.8 W)
            var cutoffIndex = sorted.size
            for (i in sorted.size - 1 downTo 1) {
                val s = sorted[i]
                val w = abs(s.powerW ?: 0.0)
                val ma = abs(s.currentMa ?: 0.0)
                val isFullPlateau = s.batteryPct >= 100 && (w < 1.2 || ma < 250.0)
                val isProtectionPlateau = s.batteryPct in 79..82 && (w < 0.9 || ma < 180.0) &&
                    (sorted.last().batteryPct - s.batteryPct <= 1)
                if (isFullPlateau || isProtectionPlateau) {
                    cutoffIndex = i
                } else {
                    break
                }
            }
            if (cutoffIndex < sorted.size) {
                plateauExcludedMs = (sorted.last().timestampMs - sorted[cutoffIndex].timestampMs).coerceAtLeast(0L)
            } else if (sorted.last().batteryPct in 79..82 || sorted.last().batteryPct == 100) {
                // Ended near protection limit / 100% without clear low-current plateau telemetry
                val lastW = sorted.last().powerW
                if (lastW == null) plateauUncertain = true
            }
            val sliced = sorted.subList(0, cutoffIndex.coerceAtLeast(1))
            if (sliced.size < 2 && sorted.size >= 2) {
                plateauUncertain = true
                sorted
            } else {
                sliced
            }
        }

        fun statsFor(list: List<ChargingPowerSample>): Triple<Double?, Double?, Double?> {
            val powers = list.mapNotNull { it.powerW?.let { p -> abs(p) } }.filter { it.isFinite() }
            if (powers.isEmpty()) return Triple(null, null, null)
            return Triple(powers.minOrNull(), powers.average(), powers.maxOrNull())
        }

        val (onMin, onAvg, onMax) = statsFor(activeSamples.filter { it.isScreenOn })
        val (offMin, offAvg, offMax) = statsFor(activeSamples.filter { !it.isScreenOn })
        val (allMin, allAvg, allMax) = statsFor(activeSamples)

        return ChargingPowerStats(
            screenOnMinW = onMin,
            screenOnAvgW = onAvg,
            screenOnMaxW = onMax,
            screenOffMinW = offMin,
            screenOffAvgW = offAvg,
            screenOffMaxW = offMax,
            overallMinW = allMin,
            overallAvgW = allAvg,
            overallMaxW = allMax,
            plateauExcludedMs = plateauExcludedMs,
            plateauUncertain = plateauUncertain
        )
    }

    /**
     * Remaining Energy (J) = Remaining Charge (mAh) * Voltage (V) * 3.6
     * Remaining Time (s) = Remaining Energy (J) / Average Power (W)
     */
    fun calculateRemainingTimeSeconds(
        remainingMah: Double?,
        voltageV: Double?,
        avgPowerW: Double?
    ): Long? {
        if (remainingMah == null || voltageV == null || avgPowerW == null) return null
        if (remainingMah <= 0.0 || voltageV <= 2.0 || avgPowerW <= 0.05) return null
        val remainingEnergyJ = remainingMah * voltageV * 3.6
        val seconds = remainingEnergyJ / avgPowerW
        if (!seconds.isFinite() || seconds <= 0.0) return null
        return seconds.roundToInt().toLong().coerceAtMost(999L * 3600L)
    }

    fun calculateAverageCurrentMa(attributedMah: Double?, onBatteryForegroundMs: Long): Double? {
        if (attributedMah == null || onBatteryForegroundMs < 5_000L) return null
        val hours = onBatteryForegroundMs / 3_600_000.0
        return if (hours > 0.0) attributedMah / hours else null
    }

    fun calculateAveragePowerW(attributedEnergyJoules: Double?, onBatteryForegroundMs: Long): Double? {
        if (attributedEnergyJoules == null || onBatteryForegroundMs < 5_000L) return null
        val seconds = onBatteryForegroundMs / 1000.0
        return if (seconds > 0.0) attributedEnergyJoules / seconds else null
    }
}
