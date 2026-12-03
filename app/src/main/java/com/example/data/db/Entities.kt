package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "app_identities")
data class AppIdentityEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val uid: Int,
    val isSystemApp: Boolean,
    val lastUpdatedAtMs: Long
)

@Entity(
    tableName = "raw_foreground_sessions",
    indices = [
        Index(value = ["packageName"]),
        Index(value = ["startTimeMs"]),
        Index(value = ["isAggregated", "isFinalized", "endTimeMs"])
    ]
)
data class RawForegroundSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val startTimeMs: Long,
    val endTimeMs: Long? = null,
    val durationMs: Long = 0L,
    val isOnBattery: Boolean = true,
    val screenSessionId: Long? = null,
    val startChargeMah: Double? = null,
    val endChargeMah: Double? = null,
    val attributedMah: Double? = null,
    val attributedEnergyJoules: Double? = null,
    val avgCurrentMa: Double? = null,
    val avgPowerW: Double? = null,
    val measurementQuality: String = "MEASURED",
    val isAggregated: Boolean = false,
    val isFinalized: Boolean = false
)

@Entity(
    tableName = "raw_screen_sessions",
    indices = [
        Index(value = ["startTimeMs"]),
        Index(value = ["isAggregated", "isFinalized", "endTimeMs"])
    ]
)
data class RawScreenSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val isScreenOn: Boolean,
    val startTimeMs: Long,
    val endTimeMs: Long? = null,
    val durationMs: Long = 0L,
    val startChargeMah: Double? = null,
    val endChargeMah: Double? = null,
    val startBatteryPct: Int = -1,
    val endBatteryPct: Int = -1,
    val wasChargingInterrupted: Boolean = false,
    val screenOffDischargeMah: Double? = null,
    val measurementQuality: String = "MEASURED",
    val isAggregated: Boolean = false,
    val isFinalized: Boolean = false
)

@Entity(
    tableName = "hourly_app_aggregates",
    indices = [
        Index(value = ["packageName", "hourStartMs"], unique = true),
        Index(value = ["localDate"]),
        Index(value = ["hourStartMs"])
    ]
)
data class HourlyAppAggregateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val hourStartMs: Long,
    val localDate: String,
    val localHour: Int,
    val totalForegroundMs: Long,
    val onBatteryForegroundMs: Long,
    val chargingForegroundMs: Long,
    val sessionCount: Int,
    val launchCount: Int,
    val attributedMah: Double? = null,
    val attributedEnergyJoules: Double? = null,
    val avgCurrentMa: Double? = null,
    val avgPowerW: Double? = null,
    val wifiRxBytes: Long? = null,
    val wifiTxBytes: Long? = null,
    val mobileRxBytes: Long? = null,
    val mobileTxBytes: Long? = null,
    val measurementQuality: String = "MEASURED"
)

@Entity(
    tableName = "daily_aggregates",
    indices = [Index(value = ["year", "month"])]
)
data class DailyAggregateEntity(
    @PrimaryKey val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val screenOnMs: Long = 0L,
    val screenOffMs: Long = 0L,
    val combinedAppForegroundMs: Long = 0L,
    val appsUsedCount: Int = 0,
    val totalSessionsCount: Int = 0,
    val wholeDeviceDischargeMah: Double? = null,
    val appAttributedDischargeMah: Double? = null,
    val screenOffDischargeMah: Double? = null,
    val unallocatedDischargeMah: Double? = null,
    val reconciliationAdjustmentMah: Double? = null,
    val totalEnergyJoules: Double? = null,
    val chargingSessionsCount: Int = 0,
    val dischargingSessionsCount: Int = 0,
    val wifiRxBytes: Long? = null,
    val wifiTxBytes: Long? = null,
    val mobileRxBytes: Long? = null,
    val mobileTxBytes: Long? = null,
    val usbInsertionsCount: Int = 0,
    val measurementQuality: String = "MEASURED"
)

@Entity(
    tableName = "battery_sessions",
    indices = [
        Index(value = ["startTimeMs"]),
        Index(value = ["isCharging", "isFinalized"])
    ]
)
data class BatterySessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val isCharging: Boolean,
    val startTimeMs: Long,
    val endTimeMs: Long? = null,
    val lastActiveTimeMs: Long = startTimeMs,
    val initialPct: Int,
    val finalPct: Int? = null,
    val pctChange: Int = 0,
    val initialRemainingMah: Double? = null,
    val finalRemainingMah: Double? = null,
    val deltaMah: Double? = null,
    val durationMs: Long = 0L,
    val activeMeasurementMs: Long = 0L,
    val gapMs: Long = 0L,
    val gapCount: Int = 0,
    val screenOnDurationMs: Long = 0L,
    val screenOffDurationMs: Long = 0L,
    val screenOnDeltaMah: Double? = null,
    val screenOffDeltaMah: Double? = null,
    val screenOnEnergyJoules: Double? = null,
    val screenOffEnergyJoules: Double? = null,
    val powerSource: String = "Battery",
    val avgCurrentMa: Double? = null,
    val avgPowerW: Double? = null,
    val minPowerW: Double? = null,
    val maxPowerW: Double? = null,
    val screenOnMinPowerW: Double? = null,
    val screenOnAvgPowerW: Double? = null,
    val screenOnMaxPowerW: Double? = null,
    val screenOffMinPowerW: Double? = null,
    val screenOffAvgPowerW: Double? = null,
    val screenOffMaxPowerW: Double? = null,
    val plateauExcludedMs: Long = 0L,
    val plateauUncertain: Boolean = false,
    val totalEnergyJoules: Double? = null,
    val avgTemperatureC: Float? = null,
    val sampleCount: Int = 0,
    val isCapacityEligible: Boolean = false,
    val capacityRejectionReason: String? = null,
    val estimatedCapacityMah: Double? = null,
    val compressedProfileJson: String? = null,
    val measurementQuality: String = "MEASURED",
    val isFinalized: Boolean = false
)

@Entity(
    tableName = "raw_battery_samples",
    foreignKeys = [
        ForeignKey(
            entity = BatterySessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["sessionId", "timestampMs"]),
        Index(value = ["timestampMs"])
    ]
)
data class RawBatterySampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val timestampMs: Long,
    val batteryPct: Int,
    val remainingMah: Double? = null,
    val currentMa: Double? = null,
    val voltageV: Double? = null,
    val powerW: Double? = null,
    val temperatureC: Float? = null,
    val isCharging: Boolean,
    val powerSource: String,
    val isScreenOn: Boolean,
    val samplingMode: String,
    val measurementQuality: String = "MEASURED"
)

@Entity(
    tableName = "battery_health_estimates",
    indices = [Index(value = ["timestampMs"]), Index(value = ["isChargingSession", "timestampMs"])]
)
data class BatteryHealthEstimateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val sessionId: Long,
    val isChargingSession: Boolean,
    val estimatedCapacityMah: Double,
    val designCapacityMah: Double? = null,
    val healthPct: Double? = null,
    val pctDelta: Int,
    val mahDelta: Double,
    val isOutlier: Boolean = false,
    val qualityLabel: String = "MEASURED"
)

@Entity(
    tableName = "network_hourly_records",
    indices = [
        Index(value = ["packageName", "hourStartMs"], unique = true),
        Index(value = ["localDate"])
    ]
)
data class NetworkHourlyRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val uid: Int,
    val hourStartMs: Long,
    val localDate: String,
    val wifiRxBytes: Long? = null,
    val wifiTxBytes: Long? = null,
    val mobileRxBytes: Long? = null,
    val mobileTxBytes: Long? = null,
    val granularity: String = "HOURLY",
    val measurementQuality: String = "MEASURED"
)

@Entity(tableName = "usb_devices")
data class UsbDeviceEntity(
    @PrimaryKey val deviceKey: String,
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val deviceClass: Int,
    val deviceSubclass: Int,
    val deviceProtocol: Int,
    val categoryName: String,
    val hasStableSerial: Boolean,
    val identityNote: String,
    val totalInsertions: Int = 0,
    val totalConnectedMs: Long = 0L,
    val lastConnectedAtMs: Long = 0L,
    val lastDisconnectedAtMs: Long? = null,
    val isCurrentlyConnected: Boolean = false
)

@Entity(
    tableName = "usb_connection_history",
    indices = [Index(value = ["deviceKey"]), Index(value = ["attachedAtMs"])]
)
data class UsbConnectionHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceKey: String,
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val categoryName: String,
    val hasStableSerial: Boolean,
    val attachedAtMs: Long,
    val detachedAtMs: Long? = null,
    val durationMs: Long = 0L,
    val isEstimatedDisconnect: Boolean = false,
    val measurementQuality: String = "MEASURED"
)

@Entity(
    tableName = "external_power_events",
    indices = [Index(value = ["startTimeMs"])]
)
data class ExternalPowerEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val powerSource: String,
    val startTimeMs: Long,
    val endTimeMs: Long? = null,
    val initialPct: Int,
    val finalPct: Int? = null,
    val durationMs: Long = 0L,
    val avgPowerW: Double? = null,
    val avgCurrentMa: Double? = null,
    val sessionId: Long? = null
)

@Entity(
    tableName = "monitoring_event_logs",
    indices = [Index(value = ["timestampMs"])]
)
data class MonitoringEventLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val subsystem: String,
    val eventType: String,
    val details: String,
    val status: String
)
