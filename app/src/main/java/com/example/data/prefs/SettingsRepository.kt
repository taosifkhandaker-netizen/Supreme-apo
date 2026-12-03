package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.FloatingTimerMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

val Context.supremeDataStore: DataStore<Preferences> by preferencesDataStore(name = "supreme_on_prefs")

data class UserSettings(
    val foregroundTrackingEnabled: Boolean = true,
    val screenTimeTrackingEnabled: Boolean = true,
    val batteryMonitoringEnabled: Boolean = true,
    val networkMonitoringEnabled: Boolean = true,
    val usbMonitoringEnabled: Boolean = true,
    val autoRecoveryEnabled: Boolean = true,
    val autoUiRefreshEnabled: Boolean = true,
    val themeMode: String = "DARK", // DARK, LIGHT, SYSTEM
    val setupWizardCompleted: Boolean = false,
    val samplingIntervalSec: Int = 5,
    val adaptiveLowPowerSampling: Boolean = true,
    val designCapacityMah: Double? = null,
    // Network allowance
    val monthlyDataAllowanceMb: Long = 10_240L,
    val billingCycleStartDay: Int = 1,
    val mobileWarningThresholdPct: Int = 80,
    val dailyDataAlertMb: Long = 2_048L,
    val highDataAppAlertEnabled: Boolean = false,
    // Notifications
    val notifyExcessiveScreenTime: Boolean = false,
    val excessiveScreenTimeHours: Int = 6,
    val notifyHighAppUsage: Boolean = false,
    val notifyHighMobileData: Boolean = false,
    val notifyMonthlyDataThreshold: Boolean = false,
    val notifyHighBatteryTemp: Boolean = true,
    val notifyUnusualDischarge: Boolean = true,
    val notifyMonitoringInterruption: Boolean = true,
    val notifyPermissionRevocation: Boolean = true,
    // Floating Timer
    val floatingTimerEnabled: Boolean = false,
    val floatingTimerMode: FloatingTimerMode = FloatingTimerMode.MODE_A_TODAY_OVERALL,
    val previousStandardMode: FloatingTimerMode = FloatingTimerMode.MODE_A_TODAY_OVERALL,
    val timerTextHex: String = "#00E5FF",
    val timerBgHex: String = "#0B1524",
    val timerTextSizeSp: Float = 13f,
    val timerFontWeight: Int = 600,
    val timerBgEnabled: Boolean = true,
    val timerOpacity: Float = 0.88f,
    val timerX: Int = 40,
    val timerY: Int = 180,
    val timerCompactFormat: Boolean = false,
    val modeDActivatedAtMs: Long = 0L,
    val modeDBaselineMah: Double = 0.0,
    val modeDBaselineScreenOnMs: Long = 0L,
    val modeDBaselineEnergyJ: Double = 0.0,
    // Floating Info Window
    val floatingInfoEnabled: Boolean = false,
    val infoRowsConfig: String = "BATTERY_PCT,POWER_W,CURRENT_MA,TEMP_C,FOREGROUND_APP",
    val infoX: Int = 40,
    val infoY: Int = 400,
    val infoWidthDp: Int = 176,
    val infoHeightDp: Int = 132,
    val infoTextSizeSp: Float = 12f,
    val infoTextHex: String = "#F1F5F9",
    val infoBgHex: String = "#0B1524",
    val infoOpacity: Float = 0.85f,
    val infoBgEnabled: Boolean = true,
    val infoValueOnly: Boolean = false,
    val infoShowIcons: Boolean = true,
    val infoAutoCornerShift: Boolean = false,
    val infoCornerIntervalSec: Int = 15,
    val infoPassThrough: Boolean = false,
    // Operational timestamps
    val lastCollectionMs: Long = 0L,
    val lastAggregationMs: Long = 0L,
    val lastBackupMs: Long = 0L
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val FOREGROUND_ENABLED = booleanPreferencesKey("foreground_enabled")
        val SCREEN_ENABLED = booleanPreferencesKey("screen_enabled")
        val BATTERY_ENABLED = booleanPreferencesKey("battery_enabled")
        val NETWORK_ENABLED = booleanPreferencesKey("network_enabled")
        val USB_ENABLED = booleanPreferencesKey("usb_enabled")
        val AUTO_RECOVERY = booleanPreferencesKey("auto_recovery")
        val AUTO_UI_REFRESH = booleanPreferencesKey("auto_ui_refresh")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val WIZARD_DONE = booleanPreferencesKey("wizard_done")
        val SAMPLING_SEC = intPreferencesKey("sampling_sec")
        val ADAPTIVE_LOW_POWER = booleanPreferencesKey("adaptive_low_power")
        val DESIGN_CAP_MAH = doublePreferencesKey("design_cap_mah")
        val MONTHLY_ALLOWANCE_MB = longPreferencesKey("monthly_allowance_mb")
        val BILLING_START_DAY = intPreferencesKey("billing_start_day")
        val MOBILE_WARN_PCT = intPreferencesKey("mobile_warn_pct")
        val DAILY_DATA_ALERT_MB = longPreferencesKey("daily_data_alert_mb")
        val HIGH_DATA_APP_ALERT = booleanPreferencesKey("high_data_app_alert")
        val NOTIFY_SCREEN_TIME = booleanPreferencesKey("notify_screen_time")
        val SCREEN_TIME_LIMIT_H = intPreferencesKey("screen_time_limit_h")
        val NOTIFY_HIGH_APP = booleanPreferencesKey("notify_high_app")
        val NOTIFY_HIGH_MOBILE = booleanPreferencesKey("notify_high_mobile")
        val NOTIFY_MONTHLY_DATA = booleanPreferencesKey("notify_monthly_data")
        val NOTIFY_HIGH_TEMP = booleanPreferencesKey("notify_high_temp")
        val NOTIFY_UNUSUAL_DISCHARGE = booleanPreferencesKey("notify_unusual_discharge")
        val NOTIFY_INTERRUPTION = booleanPreferencesKey("notify_interruption")
        val NOTIFY_PERM_REVOKED = booleanPreferencesKey("notify_perm_revoked")
        val TIMER_ENABLED = booleanPreferencesKey("timer_enabled")
        val TIMER_MODE = stringPreferencesKey("timer_mode")
        val PREV_TIMER_MODE = stringPreferencesKey("prev_timer_mode")
        val TIMER_TEXT_HEX = stringPreferencesKey("timer_text_hex")
        val TIMER_BG_HEX = stringPreferencesKey("timer_bg_hex")
        val TIMER_TEXT_SIZE = floatPreferencesKey("timer_text_size")
        val TIMER_FONT_WEIGHT = intPreferencesKey("timer_font_weight")
        val TIMER_BG_ENABLED = booleanPreferencesKey("timer_bg_enabled")
        val TIMER_OPACITY = floatPreferencesKey("timer_opacity")
        val TIMER_X = intPreferencesKey("timer_x")
        val TIMER_Y = intPreferencesKey("timer_y")
        val TIMER_COMPACT = booleanPreferencesKey("timer_compact")
        val MODE_D_AT = longPreferencesKey("mode_d_at")
        val MODE_D_MAH = doublePreferencesKey("mode_d_mah")
        val MODE_D_SCREEN = longPreferencesKey("mode_d_screen")
        val MODE_D_ENERGY = doublePreferencesKey("mode_d_energy")
        val INFO_ENABLED = booleanPreferencesKey("info_enabled")
        val INFO_ROWS = stringPreferencesKey("info_rows")
        val INFO_X = intPreferencesKey("info_x")
        val INFO_Y = intPreferencesKey("info_y")
        val INFO_W = intPreferencesKey("info_w")
        val INFO_H = intPreferencesKey("info_h")
        val INFO_TEXT_SIZE = floatPreferencesKey("info_text_size")
        val INFO_TEXT_HEX = stringPreferencesKey("info_text_hex")
        val INFO_BG_HEX = stringPreferencesKey("info_bg_hex")
        val INFO_OPACITY = floatPreferencesKey("info_opacity")
        val INFO_BG_ENABLED = booleanPreferencesKey("info_bg_enabled")
        val INFO_VALUE_ONLY = booleanPreferencesKey("info_value_only")
        val INFO_SHOW_ICONS = booleanPreferencesKey("info_show_icons")
        val INFO_CORNER_SHIFT = booleanPreferencesKey("info_corner_shift")
        val INFO_CORNER_SEC = intPreferencesKey("info_corner_sec")
        val INFO_PASSTHROUGH = booleanPreferencesKey("info_passthrough")
        val LAST_COLLECTION = longPreferencesKey("last_collection")
        val LAST_AGGREGATION = longPreferencesKey("last_aggregation")
        val LAST_BACKUP = longPreferencesKey("last_backup")
    }

    val settingsFlow: Flow<UserSettings> = context.supremeDataStore.data.map { p ->
        UserSettings(
            foregroundTrackingEnabled = p[Keys.FOREGROUND_ENABLED] ?: true,
            screenTimeTrackingEnabled = p[Keys.SCREEN_ENABLED] ?: true,
            batteryMonitoringEnabled = p[Keys.BATTERY_ENABLED] ?: true,
            networkMonitoringEnabled = p[Keys.NETWORK_ENABLED] ?: true,
            usbMonitoringEnabled = p[Keys.USB_ENABLED] ?: true,
            autoRecoveryEnabled = p[Keys.AUTO_RECOVERY] ?: true,
            autoUiRefreshEnabled = p[Keys.AUTO_UI_REFRESH] ?: true,
            themeMode = p[Keys.THEME_MODE] ?: "DARK",
            setupWizardCompleted = p[Keys.WIZARD_DONE] ?: false,
            samplingIntervalSec = p[Keys.SAMPLING_SEC] ?: 5,
            adaptiveLowPowerSampling = p[Keys.ADAPTIVE_LOW_POWER] ?: true,
            designCapacityMah = p[Keys.DESIGN_CAP_MAH],
            monthlyDataAllowanceMb = p[Keys.MONTHLY_ALLOWANCE_MB] ?: 10_240L,
            billingCycleStartDay = p[Keys.BILLING_START_DAY] ?: 1,
            mobileWarningThresholdPct = p[Keys.MOBILE_WARN_PCT] ?: 80,
            dailyDataAlertMb = p[Keys.DAILY_DATA_ALERT_MB] ?: 2_048L,
            highDataAppAlertEnabled = p[Keys.HIGH_DATA_APP_ALERT] ?: false,
            notifyExcessiveScreenTime = p[Keys.NOTIFY_SCREEN_TIME] ?: false,
            excessiveScreenTimeHours = p[Keys.SCREEN_TIME_LIMIT_H] ?: 6,
            notifyHighAppUsage = p[Keys.NOTIFY_HIGH_APP] ?: false,
            notifyHighMobileData = p[Keys.NOTIFY_HIGH_MOBILE] ?: false,
            notifyMonthlyDataThreshold = p[Keys.NOTIFY_MONTHLY_DATA] ?: false,
            notifyHighBatteryTemp = p[Keys.NOTIFY_HIGH_TEMP] ?: true,
            notifyUnusualDischarge = p[Keys.NOTIFY_UNUSUAL_DISCHARGE] ?: true,
            notifyMonitoringInterruption = p[Keys.NOTIFY_INTERRUPTION] ?: true,
            notifyPermissionRevocation = p[Keys.NOTIFY_PERM_REVOKED] ?: true,
            floatingTimerEnabled = p[Keys.TIMER_ENABLED] ?: false,
            floatingTimerMode = p[Keys.TIMER_MODE]?.let { runCatching { FloatingTimerMode.valueOf(it) }.getOrNull() }
                ?: FloatingTimerMode.MODE_A_TODAY_OVERALL,
            previousStandardMode = p[Keys.PREV_TIMER_MODE]?.let { runCatching { FloatingTimerMode.valueOf(it) }.getOrNull() }
                ?: FloatingTimerMode.MODE_A_TODAY_OVERALL,
            timerTextHex = p[Keys.TIMER_TEXT_HEX] ?: "#00E5FF",
            timerBgHex = p[Keys.TIMER_BG_HEX] ?: "#0B1524",
            timerTextSizeSp = p[Keys.TIMER_TEXT_SIZE] ?: 13f,
            timerFontWeight = p[Keys.TIMER_FONT_WEIGHT] ?: 600,
            timerBgEnabled = p[Keys.TIMER_BG_ENABLED] ?: true,
            timerOpacity = p[Keys.TIMER_OPACITY] ?: 0.88f,
            timerX = p[Keys.TIMER_X] ?: 40,
            timerY = p[Keys.TIMER_Y] ?: 180,
            timerCompactFormat = p[Keys.TIMER_COMPACT] ?: false,
            modeDActivatedAtMs = p[Keys.MODE_D_AT] ?: 0L,
            modeDBaselineMah = p[Keys.MODE_D_MAH] ?: 0.0,
            modeDBaselineScreenOnMs = p[Keys.MODE_D_SCREEN] ?: 0L,
            modeDBaselineEnergyJ = p[Keys.MODE_D_ENERGY] ?: 0.0,
            floatingInfoEnabled = p[Keys.INFO_ENABLED] ?: false,
            infoRowsConfig = p[Keys.INFO_ROWS] ?: "BATTERY_PCT,POWER_W,CURRENT_MA,TEMP_C,FOREGROUND_APP",
            infoX = p[Keys.INFO_X] ?: 40,
            infoY = p[Keys.INFO_Y] ?: 400,
            infoWidthDp = p[Keys.INFO_W] ?: 176,
            infoHeightDp = p[Keys.INFO_H] ?: 132,
            infoTextSizeSp = p[Keys.INFO_TEXT_SIZE] ?: 12f,
            infoTextHex = p[Keys.INFO_TEXT_HEX] ?: "#F1F5F9",
            infoBgHex = p[Keys.INFO_BG_HEX] ?: "#0B1524",
            infoOpacity = p[Keys.INFO_OPACITY] ?: 0.85f,
            infoBgEnabled = p[Keys.INFO_BG_ENABLED] ?: true,
            infoValueOnly = p[Keys.INFO_VALUE_ONLY] ?: false,
            infoShowIcons = p[Keys.INFO_SHOW_ICONS] ?: true,
            infoAutoCornerShift = p[Keys.INFO_CORNER_SHIFT] ?: false,
            infoCornerIntervalSec = p[Keys.INFO_CORNER_SEC] ?: 15,
            infoPassThrough = p[Keys.INFO_PASSTHROUGH] ?: false,
            lastCollectionMs = p[Keys.LAST_COLLECTION] ?: 0L,
            lastAggregationMs = p[Keys.LAST_AGGREGATION] ?: 0L,
            lastBackupMs = p[Keys.LAST_BACKUP] ?: 0L
        )
    }

    suspend fun current(): UserSettings = settingsFlow.first()

    suspend fun update(transform: (UserSettings) -> UserSettings) {
        val current = current()
        val next = transform(current)
        context.supremeDataStore.edit { p ->
            p[Keys.FOREGROUND_ENABLED] = next.foregroundTrackingEnabled
            p[Keys.SCREEN_ENABLED] = next.screenTimeTrackingEnabled
            p[Keys.BATTERY_ENABLED] = next.batteryMonitoringEnabled
            p[Keys.NETWORK_ENABLED] = next.networkMonitoringEnabled
            p[Keys.USB_ENABLED] = next.usbMonitoringEnabled
            p[Keys.AUTO_RECOVERY] = next.autoRecoveryEnabled
            p[Keys.AUTO_UI_REFRESH] = next.autoUiRefreshEnabled
            p[Keys.THEME_MODE] = next.themeMode
            p[Keys.WIZARD_DONE] = next.setupWizardCompleted
            p[Keys.SAMPLING_SEC] = next.samplingIntervalSec
            p[Keys.ADAPTIVE_LOW_POWER] = next.adaptiveLowPowerSampling
            if (next.designCapacityMah != null) p[Keys.DESIGN_CAP_MAH] = next.designCapacityMah
            else p.remove(Keys.DESIGN_CAP_MAH)
            p[Keys.MONTHLY_ALLOWANCE_MB] = next.monthlyDataAllowanceMb
            p[Keys.BILLING_START_DAY] = next.billingCycleStartDay
            p[Keys.MOBILE_WARN_PCT] = next.mobileWarningThresholdPct
            p[Keys.DAILY_DATA_ALERT_MB] = next.dailyDataAlertMb
            p[Keys.HIGH_DATA_APP_ALERT] = next.highDataAppAlertEnabled
            p[Keys.NOTIFY_SCREEN_TIME] = next.notifyExcessiveScreenTime
            p[Keys.SCREEN_TIME_LIMIT_H] = next.excessiveScreenTimeHours
            p[Keys.NOTIFY_HIGH_APP] = next.notifyHighAppUsage
            p[Keys.NOTIFY_HIGH_MOBILE] = next.notifyHighMobileData
            p[Keys.NOTIFY_MONTHLY_DATA] = next.notifyMonthlyDataThreshold
            p[Keys.NOTIFY_HIGH_TEMP] = next.notifyHighBatteryTemp
            p[Keys.NOTIFY_UNUSUAL_DISCHARGE] = next.notifyUnusualDischarge
            p[Keys.NOTIFY_INTERRUPTION] = next.notifyMonitoringInterruption
            p[Keys.NOTIFY_PERM_REVOKED] = next.notifyPermissionRevocation
            p[Keys.TIMER_ENABLED] = next.floatingTimerEnabled
            p[Keys.TIMER_MODE] = next.floatingTimerMode.name
            p[Keys.PREV_TIMER_MODE] = next.previousStandardMode.name
            p[Keys.TIMER_TEXT_HEX] = next.timerTextHex
            p[Keys.TIMER_BG_HEX] = next.timerBgHex
            p[Keys.TIMER_TEXT_SIZE] = next.timerTextSizeSp
            p[Keys.TIMER_FONT_WEIGHT] = next.timerFontWeight
            p[Keys.TIMER_BG_ENABLED] = next.timerBgEnabled
            p[Keys.TIMER_OPACITY] = next.timerOpacity
            p[Keys.TIMER_X] = next.timerX
            p[Keys.TIMER_Y] = next.timerY
            p[Keys.TIMER_COMPACT] = next.timerCompactFormat
            p[Keys.MODE_D_AT] = next.modeDActivatedAtMs
            p[Keys.MODE_D_MAH] = next.modeDBaselineMah
            p[Keys.MODE_D_SCREEN] = next.modeDBaselineScreenOnMs
            p[Keys.MODE_D_ENERGY] = next.modeDBaselineEnergyJ
            p[Keys.INFO_ENABLED] = next.floatingInfoEnabled
            p[Keys.INFO_ROWS] = next.infoRowsConfig
            p[Keys.INFO_X] = next.infoX
            p[Keys.INFO_Y] = next.infoY
            p[Keys.INFO_W] = next.infoWidthDp
            p[Keys.INFO_H] = next.infoHeightDp
            p[Keys.INFO_TEXT_SIZE] = next.infoTextSizeSp
            p[Keys.INFO_TEXT_HEX] = next.infoTextHex
            p[Keys.INFO_BG_HEX] = next.infoBgHex
            p[Keys.INFO_OPACITY] = next.infoOpacity
            p[Keys.INFO_BG_ENABLED] = next.infoBgEnabled
            p[Keys.INFO_VALUE_ONLY] = next.infoValueOnly
            p[Keys.INFO_SHOW_ICONS] = next.infoShowIcons
            p[Keys.INFO_CORNER_SHIFT] = next.infoAutoCornerShift
            p[Keys.INFO_CORNER_SEC] = next.infoCornerIntervalSec
            p[Keys.INFO_PASSTHROUGH] = next.infoPassThrough
            p[Keys.LAST_COLLECTION] = next.lastCollectionMs
            p[Keys.LAST_AGGREGATION] = next.lastAggregationMs
            p[Keys.LAST_BACKUP] = next.lastBackupMs
        }
    }

    suspend fun markCollectionTimestamp(ts: Long = System.currentTimeMillis()) {
        context.supremeDataStore.edit { it[Keys.LAST_COLLECTION] = ts }
    }

    suspend fun markAggregationTimestamp(ts: Long = System.currentTimeMillis()) {
        context.supremeDataStore.edit { it[Keys.LAST_AGGREGATION] = ts }
    }

    suspend fun markBackupTimestamp(ts: Long = System.currentTimeMillis()) {
        context.supremeDataStore.edit { it[Keys.LAST_BACKUP] = ts }
    }
}
