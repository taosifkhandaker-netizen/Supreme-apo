package com.example.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.SupremeOnApplication
import com.example.data.prefs.UserSettings
import com.example.domain.FloatingTimerMode
import com.example.domain.TelemetryCalculators
import com.example.domain.TimeFilter
import com.example.monitoring.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

class FloatingOverlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var windowManager: WindowManager? = null
    private var timerView: LinearLayout? = null
    private var timerParams: WindowManager.LayoutParams? = null
    private var timerRows: List<TextView> = emptyList()

    private var infoView: LinearLayout? = null
    private var infoParams: WindowManager.LayoutParams? = null
    private var infoRows: List<TextView> = emptyList()

    private var updateJob: Job? = null
    private var cornerIndex = 0
    private var lastCornerShiftMs = 0L

    companion object {
        const val NOTIFICATION_ID = 1002

        fun syncState(context: Context, settings: UserSettings) {
            val shouldRun = (settings.floatingTimerEnabled || settings.floatingInfoEnabled) &&
                PermissionHelper.isOverlayGranted(context)
            val intent = Intent(context, FloatingOverlayService::class.java)
            if (shouldRun) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } else {
                context.stopService(intent)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        MonitoringForegroundService.ensureChannels(this)
        val notif = NotificationCompat.Builder(this, MonitoringForegroundService.CHANNEL_MONITORING)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Supreme ON Overlays")
            .setContentText("Floating telemetry overlay active")
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notif)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        startRefreshLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        updateJob?.cancel()
        removeTimerView()
        removeInfoView()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startRefreshLoop() {
        val app = application as? SupremeOnApplication ?: return
        updateJob?.cancel()
        updateJob = scope.launch {
            while (isActive) {
                if (!PermissionHelper.isOverlayGranted(this@FloatingOverlayService)) {
                    stopSelf()
                    break
                }
                val settings = app.container.settingsRepository.current()
                if (!settings.floatingTimerEnabled && !settings.floatingInfoEnabled) {
                    stopSelf()
                    break
                }

                if (settings.floatingTimerEnabled) {
                    ensureTimerView(settings)
                    updateTimerValues(app, settings)
                } else {
                    removeTimerView()
                }

                if (settings.floatingInfoEnabled) {
                    ensureInfoView(settings)
                    updateInfoValues(app, settings)
                } else {
                    removeInfoView()
                }

                delay(1000L)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureTimerView(settings: UserSettings) {
        if (timerView != null) {
            applyTimerStyling(settings)
            return
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 14, 20, 14)
        }
        val rows = (0 until 4).map {
            TextView(this).apply {
                typeface = Typeface.MONOSPACE
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
        }
        rows.forEach { layout.addView(it) }
        timerRows = rows

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = settings.timerX
            y = settings.timerY
        }

        val longPressHandler = Handler(Looper.getMainLooper())
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        var longPressed = false

        val longPressRunnable = Runnable {
            if (!moved) {
                longPressed = true
                toggleModeD()
            }
        }

        layout.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    longPressed = false
                    longPressHandler.postDelayed(longPressRunnable, 2000L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        moved = true
                        longPressHandler.removeCallbacks(longPressRunnable)
                        params.x = initialX + dx
                        params.y = initialY + dy
                        runCatching { windowManager?.updateViewLayout(layout, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    longPressHandler.removeCallbacks(longPressRunnable)
                    if (moved) {
                        val app = application as? SupremeOnApplication
                        scope.launch {
                            app?.container?.settingsRepository?.update {
                                it.copy(timerX = params.x, timerY = params.y)
                            }
                        }
                    } else if (!longPressed && event.action == MotionEvent.ACTION_UP) {
                        cycleStandardMode()
                    }
                    true
                }
                else -> false
            }
        }

        timerView = layout
        timerParams = params
        applyTimerStyling(settings)
        runCatching { windowManager?.addView(layout, params) }
    }

    private fun applyTimerStyling(settings: UserSettings) {
        val layout = timerView ?: return
        val textColor = parseHexColor(settings.timerTextHex, Color.CYAN)
        val bgColor = parseHexColor(settings.timerBgHex, Color.parseColor("#0B1524"))
        val alphaInt = (settings.timerOpacity.coerceIn(0.15f, 1.0f) * 255).toInt()
        if (settings.timerBgEnabled) {
            val drawable = GradientDrawable().apply {
                setColor(Color.argb(alphaInt, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor)))
                cornerRadius = 24f
                setStroke(2, Color.argb(90, Color.red(textColor), Color.green(textColor), Color.blue(textColor)))
            }
            layout.background = drawable
        } else {
            layout.background = null
        }
        val weightFlag = if (settings.timerFontWeight >= 600) Typeface.BOLD else Typeface.NORMAL
        timerRows.forEach { tv ->
            tv.setTextColor(Color.argb(alphaInt, Color.red(textColor), Color.green(textColor), Color.blue(textColor)))
            tv.textSize = settings.timerTextSizeSp.coerceIn(9f, 24f)
            tv.setTypeface(Typeface.MONOSPACE, weightFlag)
        }
    }

    private suspend fun updateTimerValues(app: SupremeOnApplication, settings: UserSettings) {
        if (timerRows.size < 4) return
        val repo = app.container.repository
        val live = app.container.batteryMonitor.liveSnapshot.value
        val overview = repo.observePeriodOverview(TimeFilter.TODAY).first()
        val apps = repo.observeAppSummaries(TimeFilter.TODAY).first()
        val currentPkg = app.container.foregroundCoordinator.currentForegroundPackage.value
        val activeSession = app.container.database.batterySessionDao().getActiveSession()

        val mode = settings.floatingTimerMode
        val remMah = live.remainingMah
        val volt = live.voltageV

        val row1: String
        val row2: String
        val row3: String
        val row4: String

        when (mode) {
            FloatingTimerMode.MODE_A_TODAY_OVERALL -> {
                val mah = overview.appAttributedDischargeMah ?: overview.wholeDeviceDischargeMah
                val timeMs = overview.totalScreenOnMs
                val avgPow = TelemetryCalculators.calculateAveragePowerW(
                    overview.totalEnergyJoules,
                    overview.combinedAppForegroundMs
                )
                val remSec = TelemetryCalculators.calculateRemainingTimeSeconds(remMah, volt, avgPow)
                row1 = "A ${mah?.let { "%.1f".format(it) } ?: "--"}"
                row2 = TelemetryCalculators.formatFloatingDuration(timeMs, settings.timerCompactFormat)
                row3 = avgPow?.let { "%.2f".format(it) } ?: "--"
                row4 = TelemetryCalculators.formatFloatingDuration(remSec?.times(1000L), settings.timerCompactFormat)
            }
            FloatingTimerMode.MODE_B_CURRENT_APP -> {
                val appSummary = currentPkg?.let { p -> apps.firstOrNull { it.packageName == p } }
                val mah = appSummary?.attributedMah
                val timeMs = appSummary?.totalForegroundMs
                val avgPow = appSummary?.avgPowerW
                val remSec = TelemetryCalculators.calculateRemainingTimeSeconds(remMah, volt, avgPow)
                row1 = "B ${mah?.let { "%.1f".format(it) } ?: "--"}"
                row2 = TelemetryCalculators.formatFloatingDuration(timeMs, settings.timerCompactFormat)
                row3 = avgPow?.let { "%.2f".format(it) } ?: "--"
                row4 = TelemetryCalculators.formatFloatingDuration(remSec?.times(1000L), settings.timerCompactFormat)
            }
            FloatingTimerMode.MODE_C_DISCHARGE_SESSION -> {
                val disSession = activeSession?.takeIf { !it.isCharging }
                val mah = disSession?.deltaMah
                val timeMs = disSession?.screenOnDurationMs
                val avgPow = disSession?.avgPowerW
                val remSec = TelemetryCalculators.calculateRemainingTimeSeconds(remMah, volt, avgPow)
                row1 = "C ${mah?.let { "%.1f".format(it) } ?: "--"}"
                row2 = TelemetryCalculators.formatFloatingDuration(timeMs, settings.timerCompactFormat)
                row3 = avgPow?.let { "%.2f".format(it) } ?: "--"
                row4 = TelemetryCalculators.formatFloatingDuration(remSec?.times(1000L), settings.timerCompactFormat)
            }
            FloatingTimerMode.MODE_D_ACTIVATION -> {
                val currentMah = overview.appAttributedDischargeMah ?: 0.0
                val currentScreen = overview.totalScreenOnMs
                val currentEnergy = overview.totalEnergyJoules ?: 0.0
                val deltaMah = (currentMah - settings.modeDBaselineMah).coerceAtLeast(0.0)
                val deltaScreen = (currentScreen - settings.modeDBaselineScreenOnMs).coerceAtLeast(0L)
                val deltaEnergy = (currentEnergy - settings.modeDBaselineEnergyJ).coerceAtLeast(0.0)
                val avgPow = TelemetryCalculators.calculateAveragePowerW(deltaEnergy, deltaScreen)
                val remSec = TelemetryCalculators.calculateRemainingTimeSeconds(remMah, volt, avgPow)
                row1 = "D ${"%.1f".format(deltaMah)}"
                row2 = TelemetryCalculators.formatFloatingDuration(deltaScreen, settings.timerCompactFormat)
                row3 = avgPow?.let { "%.2f".format(it) } ?: "--"
                row4 = TelemetryCalculators.formatFloatingDuration(remSec?.times(1000L), settings.timerCompactFormat)
            }
        }

        // Strict values-only four-row layout; only row 1 has the A/B/C/D prefix
        timerRows[0].text = row1
        timerRows[1].text = row2
        timerRows[2].text = row3
        timerRows[3].text = row4
    }

    private fun cycleStandardMode() {
        val app = application as? SupremeOnApplication ?: return
        scope.launch {
            val s = app.container.settingsRepository.current()
            val modes = if (s.modeDActivatedAtMs > 0L) {
                listOf(
                    FloatingTimerMode.MODE_A_TODAY_OVERALL,
                    FloatingTimerMode.MODE_B_CURRENT_APP,
                    FloatingTimerMode.MODE_C_DISCHARGE_SESSION,
                    FloatingTimerMode.MODE_D_ACTIVATION
                )
            } else {
                listOf(
                    FloatingTimerMode.MODE_A_TODAY_OVERALL,
                    FloatingTimerMode.MODE_B_CURRENT_APP,
                    FloatingTimerMode.MODE_C_DISCHARGE_SESSION
                )
            }
            val nextIdx = (modes.indexOf(s.floatingTimerMode) + 1) % modes.size
            val nextMode = modes[nextIdx]
            app.container.settingsRepository.update { cur ->
                cur.copy(
                    floatingTimerMode = nextMode,
                    previousStandardMode = if (nextMode != FloatingTimerMode.MODE_D_ACTIVATION) nextMode else cur.previousStandardMode
                )
            }
        }
    }

    private fun toggleModeD() {
        val app = application as? SupremeOnApplication ?: return
        scope.launch {
            val s = app.container.settingsRepository.current()
            if (s.floatingTimerMode == FloatingTimerMode.MODE_D_ACTIVATION) {
                app.container.settingsRepository.update { cur ->
                    cur.copy(
                        floatingTimerMode = cur.previousStandardMode,
                        modeDActivatedAtMs = 0L
                    )
                }
            } else {
                val overview = app.container.repository.observePeriodOverview(TimeFilter.TODAY).first()
                app.container.settingsRepository.update { cur ->
                    cur.copy(
                        previousStandardMode = if (cur.floatingTimerMode != FloatingTimerMode.MODE_D_ACTIVATION) {
                            cur.floatingTimerMode
                        } else cur.previousStandardMode,
                        floatingTimerMode = FloatingTimerMode.MODE_D_ACTIVATION,
                        modeDActivatedAtMs = System.currentTimeMillis(),
                        modeDBaselineMah = overview.appAttributedDischargeMah ?: 0.0,
                        modeDBaselineScreenOnMs = overview.totalScreenOnMs,
                        modeDBaselineEnergyJ = overview.totalEnergyJoules ?: 0.0
                    )
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureInfoView(settings: UserSettings) {
        val desiredFlags = if (settings.infoPassThrough) {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        val density = resources.displayMetrics.density
        val widthPx = (settings.infoWidthDp.coerceIn(110, 320) * density).toInt()
        val heightPx = (settings.infoHeightDp.coerceIn(70, 360) * density).toInt()

        if (infoView != null && infoParams != null) {
            val p = infoParams!!
            p.flags = desiredFlags
            p.width = widthPx
            p.height = heightPx
            applyInfoStyling(settings)
            runCatching { windowManager?.updateViewLayout(infoView, p) }
            return
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 14)
        }
        val rows = (0 until 6).map {
            TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
        }
        rows.forEach { layout.addView(it) }
        infoRows = rows

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            type,
            desiredFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = settings.infoX
            y = settings.infoY
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        layout.setOnTouchListener { _, event ->
            if (settings.infoPassThrough) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    runCatching { windowManager?.updateViewLayout(layout, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val app = application as? SupremeOnApplication
                    scope.launch {
                        app?.container?.settingsRepository?.update {
                            it.copy(infoX = params.x, infoY = params.y)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        infoView = layout
        infoParams = params
        applyInfoStyling(settings)
        runCatching { windowManager?.addView(layout, params) }
    }

    private fun applyInfoStyling(settings: UserSettings) {
        val layout = infoView ?: return
        val textColor = parseHexColor(settings.infoTextHex, Color.WHITE)
        val bgColor = parseHexColor(settings.infoBgHex, Color.parseColor("#0B1524"))
        val alphaInt = (settings.infoOpacity.coerceIn(0.15f, 1.0f) * 255).toInt()
        if (settings.infoBgEnabled) {
            layout.background = GradientDrawable().apply {
                setColor(Color.argb(alphaInt, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor)))
                cornerRadius = 22f
                setStroke(2, Color.argb(70, 0, 229, 255))
            }
        } else {
            layout.background = null
        }
        infoRows.forEach { tv ->
            tv.setTextColor(Color.argb(alphaInt, Color.red(textColor), Color.green(textColor), Color.blue(textColor)))
            tv.textSize = settings.infoTextSizeSp.coerceIn(9f, 22f)
        }
    }

    private suspend fun updateInfoValues(app: SupremeOnApplication, settings: UserSettings) {
        val live = app.container.batteryMonitor.liveSnapshot.value
        val overview = app.container.repository.observePeriodOverview(TimeFilter.TODAY).first()
        val fgPkg = app.container.foregroundCoordinator.currentForegroundPackage.value
        val fgName = fgPkg?.let { app.container.database.appIdentityDao().getByPackage(it)?.appName ?: it } ?: "--"

        val configuredKeys = settings.infoRowsConfig.split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(6)
        infoRows.forEachIndexed { idx, tv ->
            val key = configuredKeys.getOrNull(idx)
            if (key == null) {
                tv.visibility = View.GONE
            } else {
                tv.visibility = View.VISIBLE
                tv.text = formatInfoRow(key, live, overview.totalScreenOnMs, fgName, settings.infoValueOnly, settings.infoShowIcons)
            }
        }

        // Auto corner shifting when enabled
        if (settings.infoAutoCornerShift && infoParams != null && infoView != null) {
            val now = System.currentTimeMillis()
            val intervalMs = settings.infoCornerIntervalSec.coerceIn(5, 120) * 1000L
            if (now - lastCornerShiftMs >= intervalMs) {
                lastCornerShiftMs = now
                val metrics = resources.displayMetrics
                val p = infoParams!!
                val maxX = (metrics.widthPixels - p.width - 24).coerceAtLeast(24)
                val maxY = (metrics.heightPixels - p.height - 96).coerceAtLeast(80)
                when (cornerIndex % 4) {
                    0 -> { p.x = 24; p.y = 96 }
                    1 -> { p.x = maxX; p.y = 96 }
                    2 -> { p.x = maxX; p.y = maxY }
                    else -> { p.x = 24; p.y = maxY }
                }
                cornerIndex++
                runCatching { windowManager?.updateViewLayout(infoView, p) }
            }
        }
    }

    private fun formatInfoRow(
        key: String,
        live: com.example.domain.LiveBatterySnapshot,
        screenOnMs: Long,
        fgName: String,
        valueOnly: Boolean,
        showIcons: Boolean
    ): String {
        val icon = if (showIcons) {
            when (key) {
                "BATTERY_PCT" -> "⚡ "
                "POWER_W" -> "◈ "
                "CURRENT_MA" -> "↕ "
                "TEMP_C" -> "🌡 "
                "VOLTAGE_V" -> "⎓ "
                "SCREEN_TIME" -> "◷ "
                "FOREGROUND_APP" -> "▣ "
                else -> "• "
            }
        } else ""
        val label = if (valueOnly) "" else when (key) {
            "BATTERY_PCT" -> "Bat: "
            "POWER_W" -> "Pwr: "
            "CURRENT_MA" -> "Cur: "
            "TEMP_C" -> "Tmp: "
            "VOLTAGE_V" -> "Vlt: "
            "SCREEN_TIME" -> "Scr: "
            "FOREGROUND_APP" -> "App: "
            else -> ""
        }
        val value = when (key) {
            "BATTERY_PCT" -> "${live.percentage}%"
            "POWER_W" -> live.powerW?.let { "%.2f W".format(it) } ?: "--"
            "CURRENT_MA" -> live.currentMa?.let { "%.0f mA".format(it) } ?: "--"
            "TEMP_C" -> live.temperatureC?.let { "%.1f°C".format(it) } ?: "--"
            "VOLTAGE_V" -> live.voltageV?.let { "%.2f V".format(it) } ?: "--"
            "SCREEN_TIME" -> TelemetryCalculators.formatFloatingDuration(screenOnMs, compact = false)
            "FOREGROUND_APP" -> fgName.take(16)
            else -> "--"
        }
        return "$icon$label$value"
    }

    private fun parseHexColor(hex: String, fallback: Int): Int {
        return runCatching {
            val clean = if (hex.startsWith("#")) hex else "#$hex"
            Color.parseColor(clean)
        }.getOrDefault(fallback)
    }

    private fun removeTimerView() {
        timerView?.let { runCatching { windowManager?.removeView(it) } }
        timerView = null
        timerParams = null
    }

    private fun removeInfoView() {
        infoView?.let { runCatching { windowManager?.removeView(it) } }
        infoView = null
        infoParams = null
    }
}
