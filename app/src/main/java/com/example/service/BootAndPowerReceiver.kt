package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.SupremeOnApplication
import com.example.data.db.MonitoringEventLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootAndPowerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext as? SupremeOnApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val settings = app.container.settingsRepository.current()
                when (action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED -> {
                        app.container.usbMonitor.markOrphanedConnectionsAsEstimatedDisconnect()
                        app.container.database.monitoringLogDao().insert(
                            MonitoringEventLogEntity(
                                timestampMs = System.currentTimeMillis(),
                                subsystem = "RECOVERY",
                                eventType = action,
                                details = "Device boot/update recovery triggered",
                                status = if (settings.autoRecoveryEnabled) "RECOVERED" else "SKIPPED"
                            )
                        )
                        if (settings.autoRecoveryEnabled) {
                            MonitoringForegroundService.start(context)
                            if (settings.floatingTimerEnabled || settings.floatingInfoEnabled) {
                                FloatingOverlayService.syncState(context, settings)
                            }
                        }
                    }
                    Intent.ACTION_SHUTDOWN -> {
                        app.container.foregroundCoordinator.onScreenOff(System.currentTimeMillis())
                        app.container.aggregationEngine.runAggregationAndSafeCleanup()
                    }
                    Intent.ACTION_POWER_CONNECTED,
                    Intent.ACTION_POWER_DISCONNECTED -> {
                        val snap = app.container.batteryMonitor.recordSample("RECEIVER_POWER")
                        app.container.foregroundCoordinator.onChargingStateChanged(snap.isCharging)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
