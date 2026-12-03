package com.example.monitoring

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.example.data.db.BatteryHealthDao
import com.example.data.db.BatteryHealthEstimateEntity
import com.example.data.db.BatterySessionDao
import com.example.data.db.BatterySessionEntity
import com.example.data.db.ExternalPowerEventEntity
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.UsbAndPowerDao
import com.example.data.prefs.SettingsRepository
import com.example.domain.ChargingPowerSample
import com.example.domain.CompressedSamplePoint
import com.example.domain.EnergySamplePoint
import com.example.domain.LiveBatterySnapshot
import com.example.domain.MeasurementQuality
import com.example.domain.TelemetryCalculators
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

class BatteryMonitorEngine(
    private val context: Context,
    private val batterySessionDao: BatterySessionDao,
    private val batteryHealthDao: BatteryHealthDao,
    private val usbAndPowerDao: UsbAndPowerDao,
    private val settingsRepository: SettingsRepository
) {
    private val mutex = Mutex()
    private val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    private val _liveSnapshot = MutableStateFlow(readCurrentSnapshot())
    val liveSnapshot: StateFlow<LiveBatterySnapshot> = _liveSnapshot.asStateFlow()

    companion object {
        const val CONTINUATION_WINDOW_MS = 2 * 60 * 1000L // 2-minute logical session continuation rule
    }

    fun readCurrentSnapshot(): LiveBatterySnapshot {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 0

        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0

        val statusLabel = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
            else -> if (isCharging) "Charging" else "Discharging"
        }

        val powerSource = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> if (isCharging) "Other" else "Battery"
        }

        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
        val voltageV = if (voltageMv > 0) voltageMv / 1000.0 else null

        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val tempC = if (tempTenths != Int.MIN_VALUE && tempTenths > -500 && tempTenths < 1500) tempTenths / 10f else null

        val chargeCounterUah = batteryManager?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val remainingMah = if (chargeCounterUah != null && chargeCounterUah > 0L && chargeCounterUah != Long.MIN_VALUE) {
            chargeCounterUah / 1000.0
        } else null

        val currentNowUa = batteryManager?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val currentMa = if (currentNowUa != null && currentNowUa != Long.MIN_VALUE && abs(currentNowUa) < 30_000_000L) {
            // Normalize: positive when charging, negative or magnitude handled cleanly
            val rawMa = currentNowUa / 1000.0
            if (abs(rawMa) < 0.5) 0.0 else rawMa
        } else null

        val powerW = if (voltageV != null && currentMa != null) {
            TelemetryCalculators.calculatePowerW(voltageV, abs(currentMa))
        } else null

        val cycleCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            intent?.getIntExtra("android.os.extra.CYCLE_COUNT", -1)?.takeIf { it >= 0 }
        } else null

        val healthInt = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
            ?: BatteryManager.BATTERY_HEALTH_UNKNOWN
        val healthLabel = when (healthInt) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Unknown"
        }

        val quality = when {
            remainingMah != null && currentMa != null && voltageV != null -> MeasurementQuality.MEASURED
            voltageV != null || pct > 0 -> MeasurementQuality.PARTIAL
            else -> MeasurementQuality.UNAVAILABLE
        }

        return LiveBatterySnapshot(
            timestampMs = System.currentTimeMillis(),
            percentage = pct,
            isCharging = isCharging,
            statusLabel = statusLabel,
            powerSource = powerSource,
            remainingMah = remainingMah,
            currentMa = currentMa,
            voltageV = voltageV,
            powerW = powerW,
            temperatureC = tempC,
            cycleCount = cycleCount,
            healthStatusLabel = healthLabel,
            measurementQuality = quality
        )
    }

    suspend fun recordSample(samplingMode: String = "STANDARD"): LiveBatterySnapshot = mutex.withLock {
        val now = System.currentTimeMillis()
        val snap = readCurrentSnapshot()
        val isScreenOn = powerManager?.isInteractive ?: true
        val settings = settingsRepository.current()
        if (!settings.batteryMonitoringEnabled) {
            _liveSnapshot.value = snap
            return@withLock snap
        }

        var activeSession = batterySessionDao.getActiveSession()

        // If active session type changed (charging <-> discharging), finalize old session
        if (activeSession != null && activeSession.isCharging != snap.isCharging) {
            finalizeSessionLocked(activeSession, now, snap)
            activeSession = null
        }

        // Check 2-minute logical session continuation rule if no active session
        if (activeSession == null) {
            val latestSameType = batterySessionDao.getLatestSessionOfType(snap.isCharging)
            if (latestSameType != null &&
                latestSameType.isFinalized &&
                latestSameType.endTimeMs != null &&
                (now - latestSameType.endTimeMs) <= CONTINUATION_WINDOW_MS
            ) {
                val gap = (now - latestSameType.endTimeMs).coerceAtLeast(0L)
                activeSession = latestSameType.copy(
                    isFinalized = false,
                    endTimeMs = null,
                    gapMs = latestSameType.gapMs + gap,
                    gapCount = latestSameType.gapCount + 1,
                    lastActiveTimeMs = now
                )
                batterySessionDao.updateSession(activeSession)
            } else {
                val newId = batterySessionDao.insertSession(
                    BatterySessionEntity(
                        isCharging = snap.isCharging,
                        startTimeMs = now,
                        lastActiveTimeMs = now,
                        initialPct = snap.percentage,
                        finalPct = snap.percentage,
                        initialRemainingMah = snap.remainingMah,
                        finalRemainingMah = snap.remainingMah,
                        powerSource = snap.powerSource,
                        measurementQuality = snap.measurementQuality.name,
                        isFinalized = false
                    )
                )
                activeSession = batterySessionDao.getSessionById(newId)!!
            }
        }

        // Track external power events independently from USB peripheral events
        syncExternalPowerEvent(snap, activeSession.id, now)

        // Prevent duplicate timestamps
        val existingSamples = batterySessionDao.getSamplesForSession(activeSession.id)
        val lastSample = existingSamples.lastOrNull()
        val dtSinceLast = if (lastSample != null) (now - lastSample.timestampMs).coerceAtLeast(0L) else 0L

        if (lastSample == null || dtSinceLast >= 850L) {
            batterySessionDao.insertSample(
                RawBatterySampleEntity(
                    sessionId = activeSession.id,
                    timestampMs = now,
                    batteryPct = snap.percentage,
                    remainingMah = snap.remainingMah,
                    currentMa = snap.currentMa,
                    voltageV = snap.voltageV,
                    powerW = snap.powerW,
                    temperatureC = snap.temperatureC,
                    isCharging = snap.isCharging,
                    powerSource = snap.powerSource,
                    isScreenOn = isScreenOn,
                    samplingMode = samplingMode,
                    measurementQuality = snap.measurementQuality.name
                )
            )
        }

        val updatedSamples = batterySessionDao.getSamplesForSession(activeSession.id)
        val refreshedSession = recomputeSessionMetrics(activeSession, updatedSamples, now, finalize = false)
        batterySessionDao.updateSession(refreshedSession)

        val enrichedSnap = snap.copy(
            activeSessionId = refreshedSession.id,
            activeSessionDurationMs = refreshedSession.durationMs,
            activeScreenOnDurationMs = refreshedSession.screenOnDurationMs,
            activeScreenOffDurationMs = refreshedSession.screenOffDurationMs
        )
        _liveSnapshot.value = enrichedSnap
        settingsRepository.markCollectionTimestamp(now)
        enrichedSnap
    }

    suspend fun getSamplesBetween(startMs: Long, endMs: Long): List<RawBatterySampleEntity> {
        return batterySessionDao.getSamplesInRange(startMs, endMs)
    }

    private suspend fun finalizeSessionLocked(
        session: BatterySessionEntity,
        endMs: Long,
        endSnap: LiveBatterySnapshot
    ) {
        val samples = batterySessionDao.getSamplesForSession(session.id)
        val finalized = recomputeSessionMetrics(
            session = session.copy(
                finalPct = endSnap.percentage,
                finalRemainingMah = endSnap.remainingMah ?: session.finalRemainingMah
            ),
            samples = samples,
            nowMs = endMs,
            finalize = true
        )
        batterySessionDao.updateSession(finalized)

        // Store battery health estimate if eligible
        if (finalized.isCapacityEligible && finalized.estimatedCapacityMah != null && finalized.deltaMah != null) {
            val designCap = settingsRepository.current().designCapacityMah
            val existingSameType = batteryHealthDao.getLatest100ByType(finalized.isCharging)
            val allCaps = existingSameType.map { it.estimatedCapacityMah } + finalized.estimatedCapacityMah
            val acceptedCaps = TelemetryCalculators.filterCapacityOutliers(allCaps)
            val isOutlier = finalized.estimatedCapacityMah !in acceptedCaps

            batteryHealthDao.insert(
                BatteryHealthEstimateEntity(
                    timestampMs = endMs,
                    sessionId = finalized.id,
                    isChargingSession = finalized.isCharging,
                    estimatedCapacityMah = finalized.estimatedCapacityMah,
                    designCapacityMah = designCap,
                    healthPct = designCap?.takeIf { it > 0.0 }?.let { (finalized.estimatedCapacityMah / it) * 100.0 },
                    pctDelta = finalized.pctChange,
                    mahDelta = finalized.deltaMah,
                    isOutlier = isOutlier,
                    qualityLabel = finalized.measurementQuality
                )
            )
        }
    }

    private suspend fun syncExternalPowerEvent(snap: LiveBatterySnapshot, sessionId: Long, nowMs: Long) {
        val openEvent = usbAndPowerDao.getOpenPowerEvent()
        if (snap.isCharging) {
            if (openEvent == null) {
                usbAndPowerDao.insertPowerEvent(
                    ExternalPowerEventEntity(
                        powerSource = snap.powerSource,
                        startTimeMs = nowMs,
                        initialPct = snap.percentage,
                        sessionId = sessionId
                    )
                )
            } else if (openEvent.powerSource != snap.powerSource) {
                usbAndPowerDao.updatePowerEvent(
                    openEvent.copy(
                        endTimeMs = nowMs,
                        finalPct = snap.percentage,
                        durationMs = (nowMs - openEvent.startTimeMs).coerceAtLeast(0L)
                    )
                )
                usbAndPowerDao.insertPowerEvent(
                    ExternalPowerEventEntity(
                        powerSource = snap.powerSource,
                        startTimeMs = nowMs,
                        initialPct = snap.percentage,
                        sessionId = sessionId
                    )
                )
            }
        } else if (openEvent != null) {
            usbAndPowerDao.updatePowerEvent(
                openEvent.copy(
                    endTimeMs = nowMs,
                    finalPct = snap.percentage,
                    durationMs = (nowMs - openEvent.startTimeMs).coerceAtLeast(0L)
                )
            )
        }
    }

    private fun recomputeSessionMetrics(
        session: BatterySessionEntity,
        samples: List<RawBatterySampleEntity>,
        nowMs: Long,
        finalize: Boolean
    ): BatterySessionEntity {
        val endTs = if (finalize) nowMs else session.endTimeMs
        val duration = ((endTs ?: nowMs) - session.startTimeMs).coerceAtLeast(0L)
        val lastSample = samples.lastOrNull()
        val finalPct = lastSample?.batteryPct ?: session.finalPct ?: session.initialPct
        val finalMah = lastSample?.remainingMah ?: session.finalRemainingMah

        var screenOnMs = 0L
        var screenOffMs = 0L
        var activeMs = 0L
        var detectedGapMs = session.gapMs
        var detectedGapCount = session.gapCount
        val maxContiguousGapMs = 120_000L

        for (i in 1 until samples.size) {
            val prev = samples[i - 1]
            val curr = samples[i]
            val dt = (curr.timestampMs - prev.timestampMs).coerceAtLeast(0L)
            if (dt > maxContiguousGapMs) {
                detectedGapMs += dt
                detectedGapCount++
            } else {
                activeMs += dt
                if (prev.isScreenOn) screenOnMs += dt else screenOffMs += dt
            }
        }

        val energySamples = samples.map {
            EnergySamplePoint(it.timestampMs, it.powerW, it.isCharging, it.isScreenOn)
        }
        val totalEnergy = TelemetryCalculators.integrateEnergyJoules(energySamples, maxContiguousGapMs)
        val screenOnEnergy = TelemetryCalculators.integrateEnergyJoules(
            energySamples.filter { it.isScreenOn },
            maxContiguousGapMs
        )
        val screenOffEnergy = TelemetryCalculators.integrateEnergyJoules(
            energySamples.filter { !it.isScreenOn },
            maxContiguousGapMs
        )

        val powerStats = TelemetryCalculators.calculateChargingPowerStats(
            samples = samples.map {
                ChargingPowerSample(it.timestampMs, it.batteryPct, it.currentMa, it.powerW, it.isScreenOn)
            },
            isCharging = session.isCharging
        )

        val avgCurrent = samples.mapNotNull { it.currentMa?.let(::abs) }.takeIf { it.isNotEmpty() }?.average()
        val avgTemp = samples.mapNotNull { it.temperatureC }.takeIf { it.isNotEmpty() }?.average()?.toFloat()

        val deltaMah = if (session.initialRemainingMah != null && finalMah != null) {
            abs(finalMah - session.initialRemainingMah)
        } else null

        val capCheck = TelemetryCalculators.evaluateCapacitySession(
            startMah = session.initialRemainingMah,
            endMah = finalMah,
            startPct = session.initialPct,
            endPct = finalPct,
            isCharging = session.isCharging,
            gapMs = detectedGapMs,
            durationMs = duration
        )

        val compressedJson = compressProfile(samples)

        return session.copy(
            endTimeMs = endTs,
            lastActiveTimeMs = nowMs,
            finalPct = finalPct,
            pctChange = abs(finalPct - session.initialPct),
            finalRemainingMah = finalMah,
            deltaMah = deltaMah,
            durationMs = duration,
            activeMeasurementMs = activeMs,
            gapMs = detectedGapMs,
            gapCount = detectedGapCount,
            screenOnDurationMs = screenOnMs,
            screenOffDurationMs = screenOffMs,
            screenOnEnergyJoules = screenOnEnergy,
            screenOffEnergyJoules = screenOffEnergy,
            powerSource = lastSample?.powerSource ?: session.powerSource,
            avgCurrentMa = avgCurrent,
            avgPowerW = powerStats.overallAvgW,
            minPowerW = powerStats.overallMinW,
            maxPowerW = powerStats.overallMaxW,
            screenOnMinPowerW = powerStats.screenOnMinW,
            screenOnAvgPowerW = powerStats.screenOnAvgW,
            screenOnMaxPowerW = powerStats.screenOnMaxW,
            screenOffMinPowerW = powerStats.screenOffMinW,
            screenOffAvgPowerW = powerStats.screenOffAvgW,
            screenOffMaxPowerW = powerStats.screenOffMaxW,
            plateauExcludedMs = powerStats.plateauExcludedMs,
            plateauUncertain = powerStats.plateauUncertain,
            totalEnergyJoules = totalEnergy,
            avgTemperatureC = avgTemp,
            sampleCount = samples.size,
            isCapacityEligible = capCheck.isEligible,
            capacityRejectionReason = capCheck.rejectionReason,
            estimatedCapacityMah = capCheck.estimatedCapacityMah,
            compressedProfileJson = compressedJson,
            isFinalized = finalize
        )
    }

    private fun compressProfile(samples: List<RawBatterySampleEntity>, maxPoints: Int = 140): String? {
        if (samples.isEmpty()) return null
        val step = (samples.size / maxPoints).coerceAtLeast(1)
        val arr = JSONArray()
        for (i in samples.indices step step) {
            val s = samples[i]
            val obj = JSONObject()
            obj.put("t", s.timestampMs)
            obj.put("p", s.batteryPct)
            s.currentMa?.let { obj.put("c", it) }
            s.voltageV?.let { obj.put("v", it) }
            s.powerW?.let { obj.put("w", it) }
            s.tempCCompat(obj)
            obj.put("s", s.isScreenOn)
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun RawBatterySampleEntity.tempCCompat(obj: JSONObject) {
        temperatureC?.let { obj.put("k", it.toDouble()) }
    }

    fun parseCompressedProfile(json: String?): List<CompressedSamplePoint> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        CompressedSamplePoint(
                            timestampMs = o.getLong("t"),
                            pct = o.getInt("p"),
                            currentMa = if (o.has("c")) o.getDouble("c") else null,
                            voltageV = if (o.has("v")) o.getDouble("v") else null,
                            powerW = if (o.has("w")) o.getDouble("w") else null,
                            tempC = if (o.has("k")) o.getDouble("k").toFloat() else null,
                            isScreenOn = o.optBoolean("s", true)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
