package com.example.domain

enum class MeasurementQuality(val label: String) {
    MEASURED("Measured"),
    ESTIMATED("Estimated"),
    RECOVERED("Recovered"),
    PARTIAL("Partial"),
    UNAVAILABLE("Unavailable")
}

enum class SubsystemStatus(val label: String) {
    ACTIVE("Active"),
    INACTIVE("Inactive"),
    RESTRICTED("Restricted"),
    PERMISSION_REQUIRED("Permission Required"),
    UNAVAILABLE("Unavailable")
}

enum class TimeFilter(val label: String) {
    TODAY("Today"),
    YESTERDAY("Yesterday"),
    THIS_WEEK("This Week"),
    LAST_7_DAYS("Last 7 Days"),
    LAST_30_DAYS("Last 30 Days"),
    THIS_MONTH("This Month"),
    LAST_MONTH("Last Month"),
    THIS_YEAR("This Year"),
    LIFETIME("Lifetime"),
    CUSTOM("Custom Range")
}

enum class AppSortOption(val label: String) {
    FOREGROUND_TIME("Foreground Time"),
    BATTERY_MAH("Battery (mAh)"),
    ENERGY_JOULES("Energy (J)"),
    AVERAGE_POWER("Avg Power (W)"),
    SESSION_COUNT("Sessions"),
    NETWORK_BYTES("Network Data")
}

enum class NetworkSortOption(val label: String) {
    TOTAL("Total Data"),
    DOWNLOAD("Download"),
    UPLOAD("Upload"),
    WIFI("Wi-Fi"),
    MOBILE("Mobile Data")
}

enum class UsbPeriodFilter(val label: String) {
    TODAY("Today"),
    THIS_WEEK("This Week"),
    THIS_MONTH("This Month"),
    LIFETIME("Lifetime")
}

enum class FloatingTimerMode(val code: String, val title: String) {
    MODE_A_TODAY_OVERALL("A", "Today Overall"),
    MODE_B_CURRENT_APP("B", "Current App"),
    MODE_C_DISCHARGE_SESSION("C", "Discharge Session"),
    MODE_D_ACTIVATION("D", "Activation Timer")
}

data class LiveBatterySnapshot(
    val timestampMs: Long = System.currentTimeMillis(),
    val percentage: Int = 0,
    val isCharging: Boolean = false,
    val statusLabel: String = "Unknown",
    val powerSource: String = "Battery",
    val remainingMah: Double? = null,
    val currentMa: Double? = null,
    val voltageV: Double? = null,
    val powerW: Double? = null,
    val temperatureC: Float? = null,
    val cycleCount: Int? = null,
    val healthStatusLabel: String = "Unknown",
    val activeSessionId: Long? = null,
    val activeSessionDurationMs: Long = 0L,
    val activeScreenOnDurationMs: Long = 0L,
    val activeScreenOffDurationMs: Long = 0L,
    val measurementQuality: MeasurementQuality = MeasurementQuality.UNAVAILABLE
)

data class RuntimePredictions(
    val remainingScreenOnSeconds: Long? = null,
    val remainingCurrentAppSeconds: Long? = null,
    val remainingRecentUsageSeconds: Long? = null,
    val remainingDischargeSessionSeconds: Long? = null,
    val currentAppName: String? = null,
    val hasSufficientData: Boolean = false,
    val note: String = "Collecting baseline measurements..."
)

data class AppUsageSummary(
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val totalForegroundMs: Long,
    val onBatteryForegroundMs: Long,
    val chargingForegroundMs: Long,
    val sessionCount: Int,
    val launchCount: Int,
    val avgSessionMs: Long,
    val shareOfForegroundPct: Float,
    val attributedMah: Double?,
    val attributedEnergyJoules: Double?,
    val avgCurrentMa: Double?,
    val avgPowerW: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?,
    val measurementQuality: MeasurementQuality
) {
    val totalWifiBytes: Long?
        get() = if (wifiRxBytes != null || wifiTxBytes != null) (wifiRxBytes ?: 0L) + (wifiTxBytes ?: 0L) else null

    val totalMobileBytes: Long?
        get() = if (mobileRxBytes != null || mobileTxBytes != null) (mobileRxBytes ?: 0L) + (mobileTxBytes ?: 0L) else null

    val totalNetworkBytes: Long?
        get() = if (totalWifiBytes != null || totalMobileBytes != null) (totalWifiBytes ?: 0L) + (totalMobileBytes ?: 0L) else null

    val totalDownloadBytes: Long?
        get() = if (wifiRxBytes != null || mobileRxBytes != null) (wifiRxBytes ?: 0L) + (mobileRxBytes ?: 0L) else null

    val totalUploadBytes: Long?
        get() = if (wifiTxBytes != null || mobileTxBytes != null) (wifiTxBytes ?: 0L) + (mobileTxBytes ?: 0L) else null
}

data class HourlyScreenPoint(
    val hour: Int,
    val screenOnMs: Long,
    val pctOfDay: Float,
    val historicalAvgMs: Long?,
    val intensity: Float
)

data class BatteryCapacitySummary(
    val designCapacityMah: Double?,
    val chargingCapacity100Mah: Double?,
    val chargingCount100: Int,
    val dischargingCapacity100Mah: Double?,
    val dischargingCount100: Int,
    val combinedCapacityMah: Double?,
    val recent60DayCapacityMah: Double?,
    val recent60DayCount: Int,
    val chargingHealthPct: Double?,
    val dischargingHealthPct: Double?,
    val combinedHealthPct: Double?,
    val recent60DayHealthPct: Double?,
    val qualityLabel: String,
    val confidenceLabel: String
)

data class BatteryAttributionSummary(
    val wholeDeviceDischargeMah: Double?,
    val appAttributedMah: Double?,
    val screenOffDischargeMah: Double?,
    val unallocatedDischargeMah: Double?,
    val unmatchedEstimateMah: Double?,
    val reconciliationAdjustmentMah: Double?,
    val measurementCoveragePct: Float
)

data class CompressedSamplePoint(
    val timestampMs: Long,
    val pct: Int,
    val currentMa: Double?,
    val voltageV: Double?,
    val powerW: Double?,
    val tempC: Float?,
    val isScreenOn: Boolean
)

data class MonitoringHealthStatus(
    val foregroundTracking: SubsystemStatus,
    val screenTimeTracking: SubsystemStatus,
    val batteryMonitoring: SubsystemStatus,
    val networkMonitoring: SubsystemStatus,
    val usbMonitoring: SubsystemStatus,
    val backgroundService: SubsystemStatus,
    val accessibilityGranted: Boolean,
    val usageAccessGranted: Boolean,
    val overlayGranted: Boolean,
    val notificationsGranted: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val lastCollectionMs: Long?,
    val lastAggregationMs: Long?,
    val lastBackupMs: Long?
)

data class InsightItem(
    val id: String,
    val category: String,
    val title: String,
    val detail: String,
    val isWarning: Boolean = false
)
