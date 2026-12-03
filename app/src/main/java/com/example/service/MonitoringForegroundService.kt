package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.SupremeOnApplication
import com.example.data.db.MonitoringEventLogEntity
import com.example.monitoring.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MonitoringForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loopJob: Job? = null
    private var receiverRegistered = false
    private var lastTempAlertMs = 0L

    companion object {
        const val CHANNEL_MONITORING = "supreme_monitoring_channel"
        const val CHANNEL_ALERTS = "supreme_alerts_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_REFRESH_NOW = "com.example.ACTION_REFRESH_NOW"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, MonitoringForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val monitorChannel = NotificationChannel(
                    CHANNEL_MONITORING,
                    context.getString(R.string.notification_channel_monitoring),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.notification_channel_monitoring_desc)
                    setShowBadge(false)
                }
                val alertChannel = NotificationChannel(
                    CHANNEL_ALERTS,
                    context.getString(R.string.notification_channel_alerts),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = context.getString(R.string.notification_channel_alerts_desc)
                }
                nm.createNotificationChannel(monitorChannel)
                nm.createNotificationChannel(alertChannel)
            }
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val app = application as? SupremeOnApplication ?: return
            val ts = System.currentTimeMillis()
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    serviceScope.launch {
                        app.container.foregroundCoordinator.onScreenOff(ts)
                        app.container.batteryMonitor.recordSample("BOUNDARY_SCREEN_OFF")
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    serviceScope.launch {
                        app.container.batteryMonitor.recordSample("BOUNDARY_SCREEN_ON")
                        app.container.foregroundCoordinator.onScreenOn(ts)
                    }
                }
                Intent.ACTION_POWER_CONNECTED,
                Intent.ACTION_POWER_DISCONNECTED -> {
                    serviceScope.launch {
                        val snap = app.container.batteryMonitor.recordSample("BOUNDARY_POWER")
                        app.container.foregroundCoordinator.onChargingStateChanged(snap.isCharging, ts)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        ensureChannels(this)
        startForeground(NOTIFICATION_ID, buildNotification("Initializing device telemetry..."))
        registerSystemReceivers()
        startMonitoringLoops()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isRunning = true
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val app = application as? SupremeOnApplication
        if (app != null) {
            serviceScope.launch {
                val settings = app.container.settingsRepository.current()
                app.container.database.monitoringLogDao().insert(
                    MonitoringEventLogEntity(
                        timestampMs = System.currentTimeMillis(),
                        subsystem = "RECOVERY",
                        eventType = "TASK_REMOVED",
                        details = if (settings.autoRecoveryEnabled) "Scheduling automatic service recovery" else "Auto-recovery disabled",
                        status = if (settings.autoRecoveryEnabled) "RECOVERING" else "PAUSED"
                    )
                )
                if (settings.autoRecoveryEnabled) {
                    start(applicationContext)
                }
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        isRunning = false
        loopJob?.cancel()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(systemReceiver) }
            receiverRegistered = false
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerSystemReceivers() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(systemReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(systemReceiver, filter)
        }
        receiverRegistered = true
    }

    private fun startMonitoringLoops() {
        val app = application as? SupremeOnApplication ?: return
        loopJob?.cancel()
        loopJob = serviceScope.launch {
            app.container.foregroundCoordinator.initializeState()
            app.container.foregroundCoordinator.syncInstalledAppCatalog()
            app.container.foregroundCoordinator.ensureAppIdentity(applicationContext.packageName)
            runCatching {
                app.container.foregroundCoordinator.repairDuplicateRecoveredSessionsIfNeeded(app.container.aggregationEngine)
            }
            app.container.usbMonitor.reconcileConnectedDevicesOnStartup()
            runCatching {
                if (app.container.settingsRepository.current().networkMonitoringEnabled) {
                    app.container.networkMonitor.syncNetworkStats(lookbackHours = 48)
                }
            }

            var cycleCounter = 0
            while (isActive) {
                val settings = app.container.settingsRepository.current()
                val isScreenOn = app.container.foregroundCoordinator.isScreenOn.value

                if (settings.batteryMonitoringEnabled) {
                    val mode = when {
                        !isScreenOn && settings.adaptiveLowPowerSampling -> "ADAPTIVE_LOW_POWER"
                        settings.samplingIntervalSec == 1 -> "HIGH_PRECISION_1S"
                        else -> "STANDARD_${settings.samplingIntervalSec}S"
                    }
                    val snap = app.container.batteryMonitor.recordSample(mode)
                    app.container.foregroundCoordinator.onChargingStateChanged(snap.isCharging)
                    checkBatteryAlerts(snap.temperatureC, settings.notifyHighBatteryTemp)

                    if (cycleCounter % 6 == 0) {
                        val summary = "${snap.percentage}% • ${snap.statusLabel} • " +
                            (snap.powerW?.let { "%.1f W".format(it) } ?: "-- W")
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        nm.notify(NOTIFICATION_ID, buildNotification(summary))
                    }
                }

                if (cycleCounter % 3 == 0 && settings.networkMonitoringEnabled) {
                    app.container.networkMonitor.syncNetworkStats(lookbackHours = 24)
                }

                // Periodically reconcile UsageEvents + run Aggregation/Cleanup
                if (cycleCounter % 12 == 0) {
                    if (settings.foregroundTrackingEnabled) {
                        app.container.foregroundCoordinator.reconcileFromUsageEvents(lookbackHours = 6)
                    }
                    app.container.aggregationEngine.runAggregationAndSafeCleanup()
                }

                cycleCounter++
                val delayMs = when {
                    !isScreenOn && settings.adaptiveLowPowerSampling -> maxOf(settings.samplingIntervalSec, 30) * 1000L
                    else -> settings.samplingIntervalSec.coerceIn(1, 60) * 1000L
                }
                delay(delayMs)
            }
        }
    }

    private fun checkBatteryAlerts(tempC: Float?, enabled: Boolean) {
        if (!enabled || tempC == null) return
        if (!PermissionHelper.isNotificationsGranted(this)) return
        val now = System.currentTimeMillis()
        if (tempC >= 43.0f && now - lastTempAlertMs > 30 * 60_000L) {
            lastTempAlertMs = now
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val notif = NotificationCompat.Builder(this, CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("High Battery Temperature")
                .setContentText("Battery reached %.1f°C. Consider reducing load.".format(tempC))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .build()
            nm.notify(2001, notif)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_MONITORING)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Supreme ON Telemetry")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .build()
    }
}
