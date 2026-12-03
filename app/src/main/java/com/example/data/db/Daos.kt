package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AppIdentityDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(apps: List<AppIdentityEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(app: AppIdentityEntity)

    @Query("SELECT * FROM app_identities")
    fun observeAll(): Flow<List<AppIdentityEntity>>

    @Query("SELECT * FROM app_identities")
    suspend fun getAll(): List<AppIdentityEntity>

    @Query("SELECT * FROM app_identities WHERE packageName = :packageName LIMIT 1")
    suspend fun getByPackage(packageName: String): AppIdentityEntity?

    @Query("DELETE FROM app_identities")
    suspend fun deleteAll()
}

@Dao
interface ForegroundSessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: RawForegroundSessionEntity): Long

    @Update
    suspend fun update(session: RawForegroundSessionEntity)

    @Query("SELECT * FROM raw_foreground_sessions WHERE isFinalized = 0 ORDER BY startTimeMs DESC LIMIT 1")
    suspend fun getActiveSession(): RawForegroundSessionEntity?

    @Query("SELECT * FROM raw_foreground_sessions WHERE isFinalized = 1 AND isAggregated = 0 ORDER BY startTimeMs ASC")
    suspend fun getUnaggregatedFinalizedSessions(): List<RawForegroundSessionEntity>

    @Query("SELECT * FROM raw_foreground_sessions WHERE startTimeMs BETWEEN :startMs AND :endMs ORDER BY startTimeMs DESC")
    fun observeInRange(startMs: Long, endMs: Long): Flow<List<RawForegroundSessionEntity>>

    @Query("SELECT * FROM raw_foreground_sessions WHERE packageName = :packageName AND startTimeMs BETWEEN :startMs AND :endMs ORDER BY startTimeMs DESC LIMIT :limit")
    suspend fun getForPackageInRange(packageName: String, startMs: Long, endMs: Long, limit: Int = 200): List<RawForegroundSessionEntity>

    @Query("SELECT * FROM raw_foreground_sessions WHERE startTimeMs <= :endMs AND (endTimeMs IS NULL OR endTimeMs >= :startMs) ORDER BY startTimeMs ASC")
    suspend fun getAllInRange(startMs: Long, endMs: Long): List<RawForegroundSessionEntity>

    @Query("SELECT * FROM raw_foreground_sessions ORDER BY startTimeMs ASC")
    suspend fun getAllOrdered(): List<RawForegroundSessionEntity>

    @Query("UPDATE raw_foreground_sessions SET isAggregated = 1 WHERE id IN (:ids)")
    suspend fun markAggregated(ids: List<Long>)

    @Query("UPDATE raw_foreground_sessions SET isAggregated = 0 WHERE startTimeMs >= :sinceMs")
    suspend fun markUnaggregatedSince(sinceMs: Long)

    @Query("DELETE FROM raw_foreground_sessions WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM raw_foreground_sessions WHERE isFinalized = 1 AND isAggregated = 1 AND endTimeMs IS NOT NULL AND endTimeMs < :cutoffMs")
    suspend fun deleteExpiredRawSessions(cutoffMs: Long): Int

    @Query("DELETE FROM raw_foreground_sessions WHERE startTimeMs BETWEEN :startMs AND :endMs")
    suspend fun deleteInRange(startMs: Long, endMs: Long)

    @Query("DELETE FROM raw_foreground_sessions")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM raw_foreground_sessions")
    suspend fun countAll(): Int
}

@Dao
interface ScreenSessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: RawScreenSessionEntity): Long

    @Update
    suspend fun update(session: RawScreenSessionEntity)

    @Query("SELECT * FROM raw_screen_sessions WHERE isFinalized = 0 ORDER BY startTimeMs DESC LIMIT 1")
    suspend fun getActiveSession(): RawScreenSessionEntity?

    @Query("SELECT * FROM raw_screen_sessions WHERE isFinalized = 1 AND isAggregated = 0 ORDER BY startTimeMs ASC")
    suspend fun getUnaggregatedFinalizedSessions(): List<RawScreenSessionEntity>

    @Query("SELECT * FROM raw_screen_sessions WHERE startTimeMs BETWEEN :startMs AND :endMs ORDER BY startTimeMs DESC")
    fun observeInRange(startMs: Long, endMs: Long): Flow<List<RawScreenSessionEntity>>

    @Query("UPDATE raw_screen_sessions SET isAggregated = 1 WHERE id IN (:ids)")
    suspend fun markAggregated(ids: List<Long>)

    @Query("UPDATE raw_screen_sessions SET isAggregated = 0 WHERE startTimeMs >= :sinceMs")
    suspend fun markUnaggregatedSince(sinceMs: Long)

    @Query("DELETE FROM raw_screen_sessions WHERE isFinalized = 1 AND isAggregated = 1 AND endTimeMs IS NOT NULL AND endTimeMs < :cutoffMs")
    suspend fun deleteExpiredRawSessions(cutoffMs: Long): Int

    @Query("DELETE FROM raw_screen_sessions WHERE startTimeMs BETWEEN :startMs AND :endMs")
    suspend fun deleteInRange(startMs: Long, endMs: Long)

    @Query("DELETE FROM raw_screen_sessions")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM raw_screen_sessions")
    suspend fun countAll(): Int
}

@Dao
interface HourlyAggregateDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: HourlyAppAggregateEntity)

    @Query("SELECT * FROM hourly_app_aggregates WHERE packageName = :packageName AND hourStartMs = :hourStartMs LIMIT 1")
    suspend fun getBucket(packageName: String, hourStartMs: Long): HourlyAppAggregateEntity?

    @Query("SELECT * FROM hourly_app_aggregates WHERE hourStartMs BETWEEN :startMs AND :endMs ORDER BY hourStartMs ASC")
    fun observeInRange(startMs: Long, endMs: Long): Flow<List<HourlyAppAggregateEntity>>

    @Query("SELECT * FROM hourly_app_aggregates WHERE hourStartMs BETWEEN :startMs AND :endMs")
    suspend fun getInRange(startMs: Long, endMs: Long): List<HourlyAppAggregateEntity>

    @Query("SELECT * FROM hourly_app_aggregates WHERE localDate = :localDate ORDER BY localHour ASC")
    suspend fun getForDate(localDate: String): List<HourlyAppAggregateEntity>

    @Query("SELECT * FROM hourly_app_aggregates WHERE packageName = :packageName AND hourStartMs BETWEEN :startMs AND :endMs ORDER BY hourStartMs DESC")
    suspend fun getForAppInRange(packageName: String, startMs: Long, endMs: Long): List<HourlyAppAggregateEntity>

    @Query("SELECT * FROM hourly_app_aggregates")
    suspend fun getAll(): List<HourlyAppAggregateEntity>

    @Query("DELETE FROM hourly_app_aggregates WHERE hourStartMs BETWEEN :startMs AND :endMs")
    suspend fun deleteInRange(startMs: Long, endMs: Long)

    @Query("DELETE FROM hourly_app_aggregates WHERE localDate IN (:dates)")
    suspend fun deleteForDates(dates: List<String>)

    @Query("DELETE FROM hourly_app_aggregates")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM hourly_app_aggregates")
    suspend fun countAll(): Int
}

@Dao
interface DailyAggregateDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: DailyAggregateEntity)

    @Query("SELECT * FROM daily_aggregates WHERE localDate = :localDate LIMIT 1")
    suspend fun getByDate(localDate: String): DailyAggregateEntity?

    @Query("SELECT * FROM daily_aggregates WHERE localDate = :localDate LIMIT 1")
    fun observeByDate(localDate: String): Flow<DailyAggregateEntity?>

    @Query("SELECT * FROM daily_aggregates WHERE localDate BETWEEN :startDate AND :endDate ORDER BY localDate ASC")
    fun observeDateRange(startDate: String, endDate: String): Flow<List<DailyAggregateEntity>>

    @Query("SELECT * FROM daily_aggregates WHERE localDate BETWEEN :startDate AND :endDate ORDER BY localDate ASC")
    suspend fun getDateRange(startDate: String, endDate: String): List<DailyAggregateEntity>

    @Query("SELECT * FROM daily_aggregates ORDER BY localDate DESC")
    suspend fun getAll(): List<DailyAggregateEntity>

    @Query("DELETE FROM daily_aggregates WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteDateRange(startDate: String, endDate: String)

    @Query("DELETE FROM daily_aggregates WHERE localDate IN (:dates)")
    suspend fun deleteForDates(dates: List<String>)

    @Query("DELETE FROM daily_aggregates")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM daily_aggregates")
    suspend fun countAll(): Int
}

@Dao
interface BatterySessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: BatterySessionEntity): Long

    @Update
    suspend fun updateSession(session: BatterySessionEntity)

    @Query("SELECT * FROM battery_sessions WHERE id = :id LIMIT 1")
    suspend fun getSessionById(id: Long): BatterySessionEntity?

    @Query("SELECT * FROM battery_sessions WHERE id = :id LIMIT 1")
    fun observeSessionById(id: Long): Flow<BatterySessionEntity?>

    @Query("SELECT * FROM battery_sessions WHERE isFinalized = 0 ORDER BY startTimeMs DESC LIMIT 1")
    suspend fun getActiveSession(): BatterySessionEntity?

    @Query("SELECT * FROM battery_sessions WHERE isCharging = :isCharging ORDER BY lastActiveTimeMs DESC LIMIT 1")
    suspend fun getLatestSessionOfType(isCharging: Boolean): BatterySessionEntity?

    @Query("SELECT * FROM battery_sessions ORDER BY startTimeMs DESC LIMIT :limit")
    fun observeRecentSessions(limit: Int = 100): Flow<List<BatterySessionEntity>>

    @Query("SELECT * FROM battery_sessions WHERE startTimeMs BETWEEN :startMs AND :endMs ORDER BY startTimeMs DESC")
    fun observeSessionsInRange(startMs: Long, endMs: Long): Flow<List<BatterySessionEntity>>

    @Query("SELECT * FROM battery_sessions ORDER BY startTimeMs DESC")
    suspend fun getAllSessions(): List<BatterySessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSample(sample: RawBatterySampleEntity): Long

    @Query("SELECT * FROM raw_battery_samples WHERE sessionId = :sessionId ORDER BY timestampMs ASC")
    suspend fun getSamplesForSession(sessionId: Long): List<RawBatterySampleEntity>

    @Query("SELECT * FROM raw_battery_samples WHERE sessionId = :sessionId ORDER BY timestampMs ASC LIMIT :limit OFFSET :offset")
    suspend fun getSamplesPaginated(sessionId: Long, limit: Int, offset: Int): List<RawBatterySampleEntity>

    @Query("SELECT * FROM raw_battery_samples WHERE timestampMs BETWEEN :startMs AND :endMs ORDER BY timestampMs ASC")
    suspend fun getSamplesInRange(startMs: Long, endMs: Long): List<RawBatterySampleEntity>

    @Query("DELETE FROM raw_battery_samples WHERE sessionId IN (SELECT id FROM battery_sessions WHERE isFinalized = 1 AND endTimeMs IS NOT NULL AND endTimeMs < :cutoffMs)")
    suspend fun deleteExpiredRawSamples(cutoffMs: Long): Int

    @Query("DELETE FROM battery_sessions WHERE startTimeMs BETWEEN :startMs AND :endMs")
    suspend fun deleteSessionsInRange(startMs: Long, endMs: Long)

    @Query("DELETE FROM battery_sessions")
    suspend fun deleteAllSessions()

    @Query("DELETE FROM raw_battery_samples")
    suspend fun deleteAllSamples()

    @Query("SELECT COUNT(*) FROM battery_sessions")
    suspend fun countSessions(): Int

    @Query("SELECT COUNT(*) FROM raw_battery_samples")
    suspend fun countRawSamples(): Int
}

@Dao
interface BatteryHealthDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(estimate: BatteryHealthEstimateEntity): Long

    @Query("SELECT * FROM battery_health_estimates ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<BatteryHealthEstimateEntity>>

    @Query("SELECT * FROM battery_health_estimates WHERE isChargingSession = :isCharging AND isOutlier = 0 ORDER BY timestampMs DESC LIMIT 100")
    suspend fun getLatest100ByType(isCharging: Boolean): List<BatteryHealthEstimateEntity>

    @Query("SELECT * FROM battery_health_estimates WHERE timestampMs >= :sinceMs AND isOutlier = 0 ORDER BY timestampMs DESC")
    suspend fun getSince(sinceMs: Long): List<BatteryHealthEstimateEntity>

    @Query("SELECT * FROM battery_health_estimates ORDER BY timestampMs DESC")
    suspend fun getAll(): List<BatteryHealthEstimateEntity>

    @Query("DELETE FROM battery_health_estimates WHERE timestampMs BETWEEN :startMs AND :endMs")
    suspend fun deleteInRange(startMs: Long, endMs: Long)

    @Query("DELETE FROM battery_health_estimates")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM battery_health_estimates")
    suspend fun countAll(): Int
}

@Dao
interface NetworkHourlyDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(records: List<NetworkHourlyRecordEntity>)

    @Query("SELECT * FROM network_hourly_records WHERE hourStartMs BETWEEN :startMs AND :endMs ORDER BY hourStartMs ASC")
    fun observeInRange(startMs: Long, endMs: Long): Flow<List<NetworkHourlyRecordEntity>>

    @Query("SELECT * FROM network_hourly_records WHERE hourStartMs BETWEEN :startMs AND :endMs")
    suspend fun getInRange(startMs: Long, endMs: Long): List<NetworkHourlyRecordEntity>

    @Query("SELECT * FROM network_hourly_records WHERE packageName = :packageName AND hourStartMs BETWEEN :startMs AND :endMs ORDER BY hourStartMs DESC")
    suspend fun getForAppInRange(packageName: String, startMs: Long, endMs: Long): List<NetworkHourlyRecordEntity>

    @Query("SELECT * FROM network_hourly_records")
    suspend fun getAll(): List<NetworkHourlyRecordEntity>

    @Query("DELETE FROM network_hourly_records WHERE hourStartMs BETWEEN :startMs AND :endMs")
    suspend fun deleteInRange(startMs: Long, endMs: Long)

    @Query("DELETE FROM network_hourly_records")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM network_hourly_records")
    suspend fun countAll(): Int
}

@Dao
interface UsbAndPowerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDevice(device: UsbDeviceEntity)

    @Query("SELECT * FROM usb_devices ORDER BY lastConnectedAtMs DESC")
    fun observeDevices(): Flow<List<UsbDeviceEntity>>

    @Query("SELECT * FROM usb_devices WHERE deviceKey = :key LIMIT 1")
    suspend fun getDevice(key: String): UsbDeviceEntity?

    @Query("SELECT * FROM usb_devices")
    suspend fun getAllDevices(): List<UsbDeviceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(record: UsbConnectionHistoryEntity): Long

    @Update
    suspend fun updateHistory(record: UsbConnectionHistoryEntity)

    @Query("SELECT * FROM usb_connection_history WHERE detachedAtMs IS NULL")
    suspend fun getOpenConnections(): List<UsbConnectionHistoryEntity>

    @Query("SELECT * FROM usb_connection_history WHERE deviceKey = :key AND detachedAtMs IS NULL ORDER BY attachedAtMs DESC LIMIT 1")
    suspend fun getOpenConnectionForDevice(key: String): UsbConnectionHistoryEntity?

    @Query("SELECT * FROM usb_connection_history ORDER BY attachedAtMs DESC")
    fun observeHistory(): Flow<List<UsbConnectionHistoryEntity>>

    @Query("SELECT * FROM usb_connection_history WHERE attachedAtMs BETWEEN :startMs AND :endMs ORDER BY attachedAtMs DESC")
    fun observeHistoryInRange(startMs: Long, endMs: Long): Flow<List<UsbConnectionHistoryEntity>>

    @Query("SELECT * FROM usb_connection_history ORDER BY attachedAtMs DESC")
    suspend fun getAllHistory(): List<UsbConnectionHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPowerEvent(event: ExternalPowerEventEntity): Long

    @Update
    suspend fun updatePowerEvent(event: ExternalPowerEventEntity)

    @Query("SELECT * FROM external_power_events WHERE endTimeMs IS NULL ORDER BY startTimeMs DESC LIMIT 1")
    suspend fun getOpenPowerEvent(): ExternalPowerEventEntity?

    @Query("SELECT * FROM external_power_events ORDER BY startTimeMs DESC")
    fun observePowerEvents(): Flow<List<ExternalPowerEventEntity>>

    @Query("SELECT * FROM external_power_events ORDER BY startTimeMs DESC")
    suspend fun getAllPowerEvents(): List<ExternalPowerEventEntity>

    @Query("DELETE FROM usb_connection_history WHERE attachedAtMs BETWEEN :startMs AND :endMs")
    suspend fun deleteUsbHistoryInRange(startMs: Long, endMs: Long)

    @Query("DELETE FROM usb_connection_history")
    suspend fun deleteAllUsbHistory()

    @Query("DELETE FROM usb_devices")
    suspend fun deleteAllUsbDevices()

    @Query("DELETE FROM external_power_events WHERE startTimeMs BETWEEN :startMs AND :endMs")
    suspend fun deletePowerEventsInRange(startMs: Long, endMs: Long)

    @Query("DELETE FROM external_power_events")
    suspend fun deleteAllPowerEvents()

    @Query("SELECT COUNT(*) FROM usb_connection_history")
    suspend fun countUsbHistory(): Int

    @Query("SELECT COUNT(*) FROM external_power_events")
    suspend fun countPowerEvents(): Int
}

@Dao
interface MonitoringLogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: MonitoringEventLogEntity)

    @Query("SELECT * FROM monitoring_event_logs ORDER BY timestampMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<MonitoringEventLogEntity>>

    @Query("DELETE FROM monitoring_event_logs WHERE timestampMs < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long)

    @Query("DELETE FROM monitoring_event_logs")
    suspend fun deleteAll()
}
