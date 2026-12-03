package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.SupremeOnApplication
import com.example.data.BackupRestoreResult
import com.example.data.HistoryCategory
import com.example.data.PeriodOverviewMetrics
import com.example.data.StorageStatsSummary
import com.example.data.db.BatterySessionEntity
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.ExternalPowerEventEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.MonitoringEventLogEntity
import com.example.data.db.NetworkHourlyRecordEntity
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.UsbConnectionHistoryEntity
import com.example.data.db.UsbDeviceEntity
import com.example.data.prefs.UserSettings
import com.example.domain.AppSortOption
import com.example.domain.AppUsageSummary
import com.example.domain.BatteryCapacitySummary
import com.example.domain.FloatingTimerMode
import com.example.domain.HourlyScreenPoint
import com.example.domain.InsightItem
import com.example.domain.LiveBatterySnapshot
import com.example.domain.MonitoringHealthStatus
import com.example.domain.NetworkSortOption
import com.example.domain.RuntimePredictions
import com.example.domain.TelemetryCalculators
import com.example.domain.TimeFilter
import com.example.domain.UsbPeriodFilter
import com.example.monitoring.LiveNetworkStatus
import com.example.service.FloatingOverlayService
import com.example.service.MonitoringForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

enum class DrillLevel { LIFETIME, YEAR, MONTH, DAY, HOUR }

data class HierarchicalNavState(
    val level: DrillLevel = DrillLevel.LIFETIME,
    val selectedYear: Int? = null,
    val selectedMonth: Int? = null,
    val selectedDate: LocalDate? = null,
    val selectedHour: Int? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class SupremeViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SupremeOnApplication
    private val container = app.container
    private val repo = container.repository
    private val settingsRepo = container.settingsRepository

    val settings: StateFlow<UserSettings> = repo.userSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val liveBattery: StateFlow<LiveBatterySnapshot> = repo.liveBattery
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), container.batteryMonitor.readCurrentSnapshot())

    val liveNetwork: StateFlow<LiveNetworkStatus> = repo.liveNetwork
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), container.networkMonitor.readConnectionStatus())

    val currentForegroundPkg: StateFlow<String?> = repo.currentForegroundPackage
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // Refresh trigger for UI-only reloads without modifying historical records
    private val _manualRefreshTick = MutableStateFlow(0L)
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    // Usage Screen Filters
    private val _usageTimeFilter = MutableStateFlow(TimeFilter.TODAY)
    val usageTimeFilter: StateFlow<TimeFilter> = _usageTimeFilter.asStateFlow()

    private val _customStartDate = MutableStateFlow(LocalDate.now().minusDays(6))
    val customStartDate: StateFlow<LocalDate> = _customStartDate.asStateFlow()

    private val _customEndDate = MutableStateFlow(LocalDate.now())
    val customEndDate: StateFlow<LocalDate> = _customEndDate.asStateFlow()

    private val _includeSystemApps = MutableStateFlow(false)
    val includeSystemApps: StateFlow<Boolean> = _includeSystemApps.asStateFlow()

    private val _appSortOption = MutableStateFlow(AppSortOption.FOREGROUND_TIME)
    val appSortOption: StateFlow<AppSortOption> = _appSortOption.asStateFlow()

    private val _appSearchQuery = MutableStateFlow("")
    val appSearchQuery: StateFlow<String> = _appSearchQuery.asStateFlow()

    private val _selectedHourlyDate = MutableStateFlow(LocalDate.now())
    val selectedHourlyDate: StateFlow<LocalDate> = _selectedHourlyDate.asStateFlow()

    // Network filters
    private val _networkTimeFilter = MutableStateFlow(TimeFilter.TODAY)
    val networkTimeFilter: StateFlow<TimeFilter> = _networkTimeFilter.asStateFlow()

    private val _networkSortOption = MutableStateFlow(NetworkSortOption.TOTAL)
    val networkSortOption: StateFlow<NetworkSortOption> = _networkSortOption.asStateFlow()

    // USB filters
    private val _usbPeriodFilter = MutableStateFlow(UsbPeriodFilter.TODAY)
    val usbPeriodFilter: StateFlow<UsbPeriodFilter> = _usbPeriodFilter.asStateFlow()

    // Hierarchical drill-down state
    private val _drillState = MutableStateFlow(HierarchicalNavState())
    val drillState: StateFlow<HierarchicalNavState> = _drillState.asStateFlow()

    // Status message for exports / backups / actions
    private val _actionStatusMessage = MutableStateFlow<String?>(null)
    val actionStatusMessage: StateFlow<String?> = _actionStatusMessage.asStateFlow()

    private val _storageStats = MutableStateFlow<StorageStatsSummary?>(null)
    val storageStats: StateFlow<StorageStatsSummary?> = _storageStats.asStateFlow()

    private val _hourlyProfile = MutableStateFlow<List<HourlyScreenPoint>>(emptyList())
    val hourlyProfile: StateFlow<List<HourlyScreenPoint>> = _hourlyProfile.asStateFlow()

    // Today's baseline flows for Home Dashboard
    val todayOverview: StateFlow<PeriodOverviewMetrics> = repo.observePeriodOverview(TimeFilter.TODAY)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PeriodOverviewMetrics())

    val todayApps: StateFlow<List<AppUsageSummary>> = combine(_includeSystemApps, _manualRefreshTick) { sys, _ -> sys }
        .flatMapLatest { includeSys ->
            repo.observeAppSummaries(TimeFilter.TODAY, includeSystemApps = includeSys)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Filtered Usage Screen Flows
    val filteredOverview: StateFlow<PeriodOverviewMetrics> = combine(
        _usageTimeFilter, _customStartDate, _customEndDate, _manualRefreshTick
    ) { f, s, e, _ -> Triple(f, s, e) }
        .flatMapLatest { (f, s, e) -> repo.observePeriodOverview(f, s, e) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PeriodOverviewMetrics())

    val filteredApps: StateFlow<List<AppUsageSummary>> = combine(
        _usageTimeFilter, _customStartDate, _customEndDate, _includeSystemApps, _appSortOption
    ) { f, s, e, sys, sort ->
        listOf(f, s, e, sys, sort)
    }.flatMapLatest { params ->
        val f = params[0] as TimeFilter
        val s = params[1] as LocalDate
        val e = params[2] as LocalDate
        val sys = params[3] as Boolean
        val sort = params[4] as AppSortOption
        repo.observeAppSummaries(f, s, e, sys, sort)
    }.combine(_appSearchQuery) { list, q ->
        if (q.isBlank()) list
        else list.filter {
            it.appName.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Battery & Health Flows
    val batterySessions: StateFlow<List<BatterySessionEntity>> = repo.observeBatterySessions(100)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val capacitySummary: StateFlow<BatteryCapacitySummary> = repo.observeCapacitySummary()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            BatteryCapacitySummary(null, null, 0, null, 0, null, null, 0, null, null, null, null, "Initial", "Collecting sessions")
        )

    // Network Flows
    val networkOverview: StateFlow<PeriodOverviewMetrics> = _networkTimeFilter
        .flatMapLatest { f -> repo.observePeriodOverview(f, _customStartDate.value, _customEndDate.value) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PeriodOverviewMetrics())

    val networkApps: StateFlow<List<AppUsageSummary>> = combine(
        _networkTimeFilter, _includeSystemApps, _networkSortOption
    ) { f, sys, sort -> Triple(f, sys, sort) }
        .flatMapLatest { (f, sys, sort) ->
            repo.observeAppSummaries(f, _customStartDate.value, _customEndDate.value, sys)
                .map { list -> repo.sortForNetwork(list, sort) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // USB & External Power Flows
    val usbDevices: StateFlow<List<UsbDeviceEntity>> = repo.observeUsbDevices()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val usbHistory: StateFlow<List<UsbConnectionHistoryEntity>> = repo.observeUsbHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val powerEvents: StateFlow<List<ExternalPowerEventEntity>> = repo.observePowerEvents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val monitoringLogs: StateFlow<List<MonitoringEventLogEntity>> = repo.observeMonitoringLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dailyHistory: StateFlow<List<DailyAggregateEntity>> = repo.observeDailyHistoryRange(
        LocalDate.now().minusYears(5).toString(),
        LocalDate.now().toString()
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val monitoringHealth: StateFlow<MonitoringHealthStatus> = combine(settings, _manualRefreshTick) { s, _ ->
        repo.getMonitoringHealthStatus(s)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), repo.getMonitoringHealthStatus(UserSettings()))

    val runtimePredictions: StateFlow<RuntimePredictions> = combine(
        liveBattery, todayOverview, todayApps, currentForegroundPkg, batterySessions
    ) { bat, overview, apps, curPkg, sessions ->
        val activeDis = sessions.firstOrNull { !it.isFinalized && !it.isCharging }
        repo.computeRuntimePredictions(bat, overview, apps, curPkg, activeDis)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RuntimePredictions())

    val insights: StateFlow<List<InsightItem>> = combine(
        todayOverview, todayApps, _hourlyProfile, capacitySummary, liveBattery
    ) { overview, apps, profile, cap, live ->
        repo.generateInsights(overview, apps, profile, cap, live, settings.value)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Periodic UI auto-refresh ticker (never creates samples or alters database totals)
    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                container.foregroundCoordinator.ensureAppIdentity(app.packageName)
                container.foregroundCoordinator.repairDuplicateRecoveredSessionsIfNeeded(container.aggregationEngine)
            }
        }
        refreshHourlyProfile(_selectedHourlyDate.value)
        refreshStorageStats()
        refreshNetworkNow(lookbackHours = 48)
        viewModelScope.launch {
            while (true) {
                if (settings.value.autoUiRefreshEnabled) {
                    if (settings.value.networkMonitoringEnabled) {
                        withContext(Dispatchers.IO) {
                            runCatching { container.networkMonitor.syncNetworkStats(lookbackHours = 6) }
                        }
                    } else {
                        container.networkMonitor.refreshConnectionStatus()
                    }
                    _manualRefreshTick.value = System.currentTimeMillis()
                    refreshHourlyProfile(_selectedHourlyDate.value)
                }
                delay(5_000L)
            }
        }
    }

    fun refreshNetworkNow(lookbackHours: Int = 24) {
        viewModelScope.launch(Dispatchers.IO) {
            if (settings.value.networkMonitoringEnabled) {
                runCatching { container.networkMonitor.syncNetworkStats(lookbackHours = lookbackHours) }
            } else {
                container.networkMonitor.refreshConnectionStatus()
            }
            _manualRefreshTick.value = System.currentTimeMillis()
        }
    }

    fun manualRefreshVisibleData() {
        viewModelScope.launch {
            _isRefreshing.value = true
            withContext(Dispatchers.IO) {
                runCatching { container.networkMonitor.syncNetworkStats(lookbackHours = 24) }
                runCatching { container.foregroundCoordinator.reconcileFromUsageEvents(lookbackHours = 6) }
                refreshHourlyProfileInternal(_selectedHourlyDate.value)
                _storageStats.value = container.backupManager.getStorageStats()
            }
            _manualRefreshTick.value = System.currentTimeMillis()
            delay(300L)
            _isRefreshing.value = false
        }
    }

    fun setUsageTimeFilter(filter: TimeFilter) {
        _usageTimeFilter.value = filter
    }

    fun setCustomDateRange(start: LocalDate, end: LocalDate) {
        _customStartDate.value = minOf(start, end)
        _customEndDate.value = maxOf(start, end)
        _usageTimeFilter.value = TimeFilter.CUSTOM
    }

    fun setIncludeSystemApps(include: Boolean) {
        _includeSystemApps.value = include
    }

    fun setAppSortOption(option: AppSortOption) {
        _appSortOption.value = option
    }

    fun setAppSearchQuery(query: String) {
        _appSearchQuery.value = query
    }

    fun setSelectedHourlyDate(date: LocalDate) {
        _selectedHourlyDate.value = date
        refreshHourlyProfile(date)
    }

    fun setNetworkTimeFilter(filter: TimeFilter) {
        _networkTimeFilter.value = filter
    }

    fun setNetworkSortOption(option: NetworkSortOption) {
        _networkSortOption.value = option
    }

    fun setUsbPeriodFilter(filter: UsbPeriodFilter) {
        _usbPeriodFilter.value = filter
    }

    fun updateDrillState(state: HierarchicalNavState) {
        _drillState.value = state
    }

    fun refreshHourlyProfile(date: LocalDate) {
        viewModelScope.launch(Dispatchers.IO) {
            refreshHourlyProfileInternal(date)
        }
    }

    private suspend fun refreshHourlyProfileInternal(date: LocalDate) {
        _hourlyProfile.value = repo.getHourlyScreenProfile(date)
    }

    fun refreshStorageStats() {
        viewModelScope.launch(Dispatchers.IO) {
            _storageStats.value = container.backupManager.getStorageStats()
        }
    }

    fun updateSettings(transform: (UserSettings) -> UserSettings) {
        viewModelScope.launch {
            settingsRepo.update(transform)
            val next = settingsRepo.current()
            FloatingOverlayService.syncState(app, next)
            if (next.batteryMonitoringEnabled || next.foregroundTrackingEnabled || next.screenTimeTrackingEnabled) {
                if (!MonitoringForegroundService.isRunning) {
                    runCatching { MonitoringForegroundService.start(app) }
                }
            }
        }
    }

    fun activateOrToggleModeD() {
        viewModelScope.launch {
            val s = settingsRepo.current()
            val overview = todayOverview.value
            settingsRepo.update { cur ->
                if (cur.floatingTimerMode == FloatingTimerMode.MODE_D_ACTIVATION) {
                    cur.copy(floatingTimerMode = cur.previousStandardMode, modeDActivatedAtMs = 0L)
                } else {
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
            FloatingOverlayService.syncState(app, settingsRepo.current())
        }
    }

    fun exportUsbAndChargingCsv(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                app.contentResolver.openOutputStream(uri)?.use { os ->
                    container.usbMonitor.exportUsbAndChargingCsv(os)
                } ?: error("Cannot open output stream")
            }
            _actionStatusMessage.value = if (result.isSuccess) {
                "USB and charging history exported as CSV."
            } else {
                "CSV export failed: ${result.exceptionOrNull()?.message}"
            }
        }
    }

    fun exportZipBackup(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                app.contentResolver.openOutputStream(uri)?.use { os ->
                    container.backupManager.exportZipBackup(os)
                } ?: BackupRestoreResult(false, "Unable to open destination file")
            }.getOrElse { BackupRestoreResult(false, it.message ?: "Export error") }
            _actionStatusMessage.value = res.message
            refreshStorageStats()
        }
    }

    fun verifyAndRestoreBackup(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val verify = runCatching {
                app.contentResolver.openInputStream(uri)?.use { ins ->
                    container.backupManager.verifyBackupZip(ins)
                } ?: BackupRestoreResult(false, "Unable to read archive")
            }.getOrElse { BackupRestoreResult(false, it.message ?: "Verification error") }

            if (!verify.success) {
                _actionStatusMessage.value = verify.message
                return@launch
            }

            val restore = runCatching {
                app.contentResolver.openInputStream(uri)?.use { ins ->
                    container.backupManager.importZipBackup(ins)
                } ?: BackupRestoreResult(false, "Unable to read archive")
            }.getOrElse { BackupRestoreResult(false, it.message ?: "Restore error") }

            _actionStatusMessage.value = restore.message
            refreshStorageStats()
            _manualRefreshTick.value = System.currentTimeMillis()
        }
    }

    fun deleteHistory(category: HistoryCategory, start: LocalDate? = null, end: LocalDate? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            container.backupManager.deleteHistory(category, start, end)
            _actionStatusMessage.value = "Deleted ${category.label}."
            refreshStorageStats()
            _manualRefreshTick.value = System.currentTimeMillis()
        }
    }

    fun runAggregationNow() {
        viewModelScope.launch(Dispatchers.IO) {
            val count = container.aggregationEngine.runAggregationAndSafeCleanup()
            _actionStatusMessage.value = "Aggregation finished ($count raw records finalized)."
            refreshStorageStats()
            _manualRefreshTick.value = System.currentTimeMillis()
        }
    }

    fun clearStatusMessage() {
        _actionStatusMessage.value = null
    }

    suspend fun loadAppDetailHistory(
        packageName: String
    ): Triple<List<HourlyAppAggregateEntity>, List<RawForegroundSessionEntity>, List<NetworkHourlyRecordEntity>> =
        withContext(Dispatchers.IO) {
            repo.getAppDetailHistory(packageName)
        }

    fun observeBatterySession(sessionId: Long): Flow<BatterySessionEntity?> =
        repo.observeBatterySessionById(sessionId)

    suspend fun loadSessionSamples(sessionId: Long, limit: Int, offset: Int): List<RawBatterySampleEntity> =
        withContext(Dispatchers.IO) {
            repo.getSamplesForSession(sessionId, limit, offset)
        }

    fun parseSessionProfile(json: String?) = container.batteryMonitor.parseCompressedProfile(json)

    suspend fun loadHourlyDetailRecords(date: LocalDate, hour: Int): List<HourlyAppAggregateEntity> =
        withContext(Dispatchers.IO) {
            container.database.hourlyAggregateDao().getForDate(date.toString())
                .filter { it.localHour == hour }
                .sortedByDescending { it.totalForegroundMs }
        }
}
