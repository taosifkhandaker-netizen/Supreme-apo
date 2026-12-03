package com.example

import android.app.Application
import android.content.Context
import com.example.data.BackupAndDataManager
import com.example.data.TelemetryRepository
import com.example.data.db.SupremeDatabase
import com.example.data.prefs.SettingsRepository
import com.example.monitoring.AggregationAndCleanupEngine
import com.example.monitoring.BatteryMonitorEngine
import com.example.monitoring.ForegroundAttributionCoordinator
import com.example.monitoring.NetworkMonitorEngine
import com.example.monitoring.UsbMonitorEngine
import com.example.service.MonitoringForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val database: SupremeDatabase = SupremeDatabase.getInstance(context)
    val settingsRepository = SettingsRepository(context)
    val batteryMonitor = BatteryMonitorEngine(
        context = context,
        batterySessionDao = database.batterySessionDao(),
        batteryHealthDao = database.batteryHealthDao(),
        usbAndPowerDao = database.usbAndPowerDao(),
        settingsRepository = settingsRepository
    )
    val foregroundCoordinator = ForegroundAttributionCoordinator(
        context = context,
        appIdentityDao = database.appIdentityDao(),
        foregroundSessionDao = database.foregroundSessionDao(),
        screenSessionDao = database.screenSessionDao(),
        batteryMonitor = batteryMonitor,
        settingsRepository = settingsRepository,
        logDao = database.monitoringLogDao()
    )
    val networkMonitor = NetworkMonitorEngine(
        context = context,
        networkHourlyDao = database.networkHourlyDao(),
        appIdentityDao = database.appIdentityDao()
    )
    val usbMonitor = UsbMonitorEngine(
        context = context,
        usbAndPowerDao = database.usbAndPowerDao(),
        logDao = database.monitoringLogDao(),
        settingsRepository = settingsRepository
    )
    val aggregationEngine = AggregationAndCleanupEngine(
        db = database,
        settingsRepository = settingsRepository
    )
    val backupManager = BackupAndDataManager(
        context = context,
        db = database,
        settingsRepository = settingsRepository
    )
    val repository = TelemetryRepository(
        context = context,
        db = database,
        settingsRepository = settingsRepository,
        batteryMonitor = batteryMonitor,
        foregroundCoordinator = foregroundCoordinator,
        networkMonitor = networkMonitor
    )
}

class SupremeOnApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        MonitoringForegroundService.ensureChannels(this)
        appScope.launch {
            val settings = container.settingsRepository.current()
            if (settings.autoRecoveryEnabled) {
                runCatching { MonitoringForegroundService.start(this@SupremeOnApplication) }
            }
        }
    }
}
