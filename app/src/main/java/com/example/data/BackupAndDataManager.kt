package com.example.data

import android.content.Context
import androidx.room.withTransaction
import com.example.data.db.AppIdentityEntity
import com.example.data.db.BatteryHealthEstimateEntity
import com.example.data.db.BatterySessionEntity
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.ExternalPowerEventEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.NetworkHourlyRecordEntity
import com.example.data.db.SupremeDatabase
import com.example.data.db.UsbConnectionHistoryEntity
import com.example.data.db.UsbDeviceEntity
import com.example.data.prefs.SettingsRepository
import com.example.domain.FloatingTimerMode
import com.example.domain.TelemetryCalculators
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class StorageStatsSummary(
    val databaseBytes: Long,
    val totalRecords: Int,
    val temporaryRawRecords: Int,
    val aggregateRecords: Int,
    val batterySessionRecords: Int,
    val usbAndPowerRecords: Int,
    val lastAggregationMs: Long,
    val lastBackupMs: Long
)

enum class HistoryCategory(val label: String) {
    APP_USAGE("Application Usage History"),
    SCREEN_TIME("Screen-Time History"),
    BATTERY_HISTORY("Battery & Session History"),
    BATTERY_HEALTH("Battery-Health History"),
    NETWORK("Network Traffic History"),
    USB("USB Peripheral History"),
    CHARGING("Charging / External Power History"),
    ALL("Complete Monitoring History")
}

data class BackupRestoreResult(
    val success: Boolean,
    val message: String,
    val restoredCounts: Map<String, Int> = emptyMap()
)

class BackupAndDataManager(
    private val context: Context,
    private val db: SupremeDatabase,
    private val settingsRepository: SettingsRepository
) {
    companion object {
        const val BACKUP_FORMAT_VERSION = 1
    }

    suspend fun getStorageStats(): StorageStatsSummary {
        val dbFile = context.getDatabasePath(SupremeDatabase.DATABASE_NAME)
        val walFile = context.getDatabasePath("${SupremeDatabase.DATABASE_NAME}-wal")
        val sizeBytes = (if (dbFile.exists()) dbFile.length() else 0L) +
            (if (walFile.exists()) walFile.length() else 0L)

        val rawFg = db.foregroundSessionDao().countAll()
        val rawScr = db.screenSessionDao().countAll()
        val rawSamples = db.batterySessionDao().countRawSamples()
        val tempCount = rawFg + rawScr + rawSamples

        val hourly = db.hourlyAggregateDao().countAll()
        val daily = db.dailyAggregateDao().countAll()
        val net = db.networkHourlyDao().countAll()
        val aggCount = hourly + daily + net

        val sessions = db.batterySessionDao().countSessions()
        val health = db.batteryHealthDao().countAll()
        val usb = db.usbAndPowerDao().countUsbHistory()
        val power = db.usbAndPowerDao().countPowerEvents()

        val settings = settingsRepository.current()
        return StorageStatsSummary(
            databaseBytes = sizeBytes,
            totalRecords = tempCount + aggCount + sessions + health + usb + power,
            temporaryRawRecords = tempCount,
            aggregateRecords = aggCount,
            batterySessionRecords = sessions + health,
            usbAndPowerRecords = usb + power,
            lastAggregationMs = settings.lastAggregationMs,
            lastBackupMs = settings.lastBackupMs
        )
    }

    suspend fun deleteHistory(
        category: HistoryCategory,
        startDate: LocalDate? = null,
        endDate: LocalDate? = null
    ) {
        val zone = ZoneId.systemDefault()
        val hasRange = startDate != null && endDate != null
        val startMs = startDate?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: 0L
        val endMs = endDate?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()?.minus(1L) ?: Long.MAX_VALUE
        val startDateStr = startDate?.toString()
        val endDateStr = endDate?.toString()

        db.withTransaction {
            when (category) {
                HistoryCategory.APP_USAGE -> {
                    if (hasRange && startDateStr != null && endDateStr != null) {
                        db.foregroundSessionDao().deleteInRange(startMs, endMs)
                        db.hourlyAggregateDao().deleteInRange(startMs, endMs)
                    } else {
                        db.foregroundSessionDao().deleteAll()
                        db.hourlyAggregateDao().deleteAll()
                    }
                }
                HistoryCategory.SCREEN_TIME -> {
                    if (hasRange && startDateStr != null && endDateStr != null) {
                        db.screenSessionDao().deleteInRange(startMs, endMs)
                        db.dailyAggregateDao().deleteDateRange(startDateStr, endDateStr)
                    } else {
                        db.screenSessionDao().deleteAll()
                        db.dailyAggregateDao().deleteAll()
                    }
                }
                HistoryCategory.BATTERY_HISTORY -> {
                    if (hasRange) {
                        db.batterySessionDao().deleteSessionsInRange(startMs, endMs)
                    } else {
                        db.batterySessionDao().deleteAllSamples()
                        db.batterySessionDao().deleteAllSessions()
                    }
                }
                HistoryCategory.BATTERY_HEALTH -> {
                    if (hasRange) {
                        db.batteryHealthDao().deleteInRange(startMs, endMs)
                    } else {
                        db.batteryHealthDao().deleteAll()
                    }
                }
                HistoryCategory.NETWORK -> {
                    if (hasRange) {
                        db.networkHourlyDao().deleteInRange(startMs, endMs)
                    } else {
                        db.networkHourlyDao().deleteAll()
                    }
                }
                HistoryCategory.USB -> {
                    if (hasRange) {
                        db.usbAndPowerDao().deleteUsbHistoryInRange(startMs, endMs)
                    } else {
                        db.usbAndPowerDao().deleteAllUsbHistory()
                        db.usbAndPowerDao().deleteAllUsbDevices()
                    }
                }
                HistoryCategory.CHARGING -> {
                    if (hasRange) {
                        db.usbAndPowerDao().deletePowerEventsInRange(startMs, endMs)
                    } else {
                        db.usbAndPowerDao().deleteAllPowerEvents()
                    }
                }
                HistoryCategory.ALL -> {
                    if (hasRange && startDateStr != null && endDateStr != null) {
                        db.foregroundSessionDao().deleteInRange(startMs, endMs)
                        db.screenSessionDao().deleteInRange(startMs, endMs)
                        db.hourlyAggregateDao().deleteInRange(startMs, endMs)
                        db.dailyAggregateDao().deleteDateRange(startDateStr, endDateStr)
                        db.batterySessionDao().deleteSessionsInRange(startMs, endMs)
                        db.batteryHealthDao().deleteInRange(startMs, endMs)
                        db.networkHourlyDao().deleteInRange(startMs, endMs)
                        db.usbAndPowerDao().deleteUsbHistoryInRange(startMs, endMs)
                        db.usbAndPowerDao().deletePowerEventsInRange(startMs, endMs)
                    } else {
                        db.foregroundSessionDao().deleteAll()
                        db.screenSessionDao().deleteAll()
                        db.hourlyAggregateDao().deleteAll()
                        db.dailyAggregateDao().deleteAll()
                        db.batterySessionDao().deleteAllSamples()
                        db.batterySessionDao().deleteAllSessions()
                        db.batteryHealthDao().deleteAll()
                        db.networkHourlyDao().deleteAll()
                        db.usbAndPowerDao().deleteAllUsbHistory()
                        db.usbAndPowerDao().deleteAllUsbDevices()
                        db.usbAndPowerDao().deleteAllPowerEvents()
                        db.monitoringLogDao().deleteAll()
                    }
                }
            }
        }
    }

    suspend fun exportZipBackup(outputStream: OutputStream): BackupRestoreResult {
        return runCatching {
            val entries = linkedMapOf<String, ByteArray>()
            entries["apps.json"] = serializeApps().toByteArray(Charsets.UTF_8)
            entries["hourly_app_aggregates.json"] = serializeHourly().toByteArray(Charsets.UTF_8)
            entries["daily_aggregates.json"] = serializeDaily().toByteArray(Charsets.UTF_8)
            entries["battery_sessions.json"] = serializeBatterySessions().toByteArray(Charsets.UTF_8)
            entries["battery_health.json"] = serializeBatteryHealth().toByteArray(Charsets.UTF_8)
            entries["network_hourly.json"] = serializeNetwork().toByteArray(Charsets.UTF_8)
            entries["usb_devices.json"] = serializeUsbDevices().toByteArray(Charsets.UTF_8)
            entries["usb_history.json"] = serializeUsbHistory().toByteArray(Charsets.UTF_8)
            entries["external_power.json"] = serializePowerEvents().toByteArray(Charsets.UTF_8)
            entries["settings.json"] = serializeSettings().toByteArray(Charsets.UTF_8)

            val checksums = JSONObject()
            entries.forEach { (name, bytes) -> checksums.put(name, sha256(bytes)) }

            val manifest = JSONObject().apply {
                put("app", "Supreme ON")
                put("backupFormatVersion", BACKUP_FORMAT_VERSION)
                put("dbSchemaVersion", 1)
                put("createdAtMs", System.currentTimeMillis())
                put("checksums", checksums)
            }

            ZipOutputStream(outputStream).use { zos ->
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                entries.forEach { (name, bytes) ->
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }
            settingsRepository.markBackupTimestamp()
            BackupRestoreResult(true, "Backup archive created and verified successfully.")
        }.getOrElse { err ->
            BackupRestoreResult(false, "Backup failed: ${err.message ?: "Unknown error"}")
        }
    }

    suspend fun verifyBackupZip(inputStream: InputStream): BackupRestoreResult {
        return runCatching {
            val files = readZipEntries(inputStream)
            val manifestBytes = files["manifest.json"]
                ?: return BackupRestoreResult(false, "Invalid archive: missing manifest.json")
            val manifest = JSONObject(manifestBytes.toString(Charsets.UTF_8))
            val version = manifest.optInt("backupFormatVersion", -1)
            if (version <= 0 || version > BACKUP_FORMAT_VERSION) {
                return BackupRestoreResult(false, "Incompatible backup version: $version")
            }
            val checksums = manifest.optJSONObject("checksums")
                ?: return BackupRestoreResult(false, "Manifest missing integrity checksums")

            val keys = checksums.keys()
            while (keys.hasNext()) {
                val fileName = keys.next()
                val expected = checksums.getString(fileName)
                val actualBytes = files[fileName]
                    ?: return BackupRestoreResult(false, "Archive incomplete: missing $fileName")
                if (sha256(actualBytes) != expected) {
                    return BackupRestoreResult(false, "Integrity verification failed for $fileName")
                }
            }
            BackupRestoreResult(true, "Backup verified (v$version).")
        }.getOrElse { err ->
            BackupRestoreResult(false, "Verification failed: ${err.message ?: "Corrupt archive"}")
        }
    }

    suspend fun importZipBackup(inputStream: InputStream): BackupRestoreResult {
        return runCatching {
            val files = readZipEntries(inputStream)
            val manifestBytes = files["manifest.json"]
                ?: return BackupRestoreResult(false, "Invalid backup: missing manifest.json")
            val manifest = JSONObject(manifestBytes.toString(Charsets.UTF_8))
            val version = manifest.optInt("backupFormatVersion", -1)
            if (version <= 0 || version > BACKUP_FORMAT_VERSION) {
                return BackupRestoreResult(false, "Unsupported backup version $version")
            }
            val checksums = manifest.optJSONObject("checksums")
                ?: return BackupRestoreResult(false, "Missing checksums in manifest")
            val keys = checksums.keys()
            while (keys.hasNext()) {
                val fileName = keys.next()
                val bytes = files[fileName] ?: return BackupRestoreResult(false, "Missing $fileName")
                if (sha256(bytes) != checksums.getString(fileName)) {
                    return BackupRestoreResult(false, "Checksum mismatch in $fileName")
                }
            }

            val counts = mutableMapOf<String, Int>()
            db.withTransaction {
                files["apps.json"]?.let { bytes ->
                    val arr = JSONArray(bytes.toString(Charsets.UTF_8))
                    val list = (0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        AppIdentityEntity(
                            packageName = o.getString("packageName"),
                            appName = o.getString("appName"),
                            uid = o.getInt("uid"),
                            isSystemApp = o.getBoolean("isSystemApp"),
                            lastUpdatedAtMs = o.getLong("lastUpdatedAtMs")
                        )
                    }
                    db.appIdentityDao().upsertAll(list)
                    counts["Apps"] = list.size
                }

                files["hourly_app_aggregates.json"]?.let { bytes ->
                    val arr = JSONArray(bytes.toString(Charsets.UTF_8))
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        db.hourlyAggregateDao().upsert(
                            HourlyAppAggregateEntity(
                                packageName = o.getString("packageName"),
                                hourStartMs = o.getLong("hourStartMs"),
                                localDate = o.getString("localDate"),
                                localHour = o.getInt("localHour"),
                                totalForegroundMs = o.getLong("totalForegroundMs"),
                                onBatteryForegroundMs = o.getLong("onBatteryForegroundMs"),
                                chargingForegroundMs = o.getLong("chargingForegroundMs"),
                                sessionCount = o.getInt("sessionCount"),
                                launchCount = o.getInt("launchCount"),
                                attributedMah = o.optNullableDouble("attributedMah"),
                                attributedEnergyJoules = o.optNullableDouble("attributedEnergyJoules"),
                                avgCurrentMa = o.optNullableDouble("avgCurrentMa"),
                                avgPowerW = o.optNullableDouble("avgPowerW"),
                                wifiRxBytes = o.optNullableLong("wifiRxBytes"),
                                wifiTxBytes = o.optNullableLong("wifiTxBytes"),
                                mobileRxBytes = o.optNullableLong("mobileRxBytes"),
                                mobileTxBytes = o.optNullableLong("mobileTxBytes"),
                                measurementQuality = o.optString("measurementQuality", "RECOVERED")
                            )
                        )
                    }
                    counts["Hourly Aggregates"] = arr.length()
                }

                files["daily_aggregates.json"]?.let { bytes ->
                    val arr = JSONArray(bytes.toString(Charsets.UTF_8))
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        db.dailyAggregateDao().upsert(
                            DailyAggregateEntity(
                                localDate = o.getString("localDate"),
                                year = o.getInt("year"),
                                month = o.getInt("month"),
                                dayOfMonth = o.getInt("dayOfMonth"),
                                screenOnMs = o.getLong("screenOnMs"),
                                screenOffMs = o.getLong("screenOffMs"),
                                combinedAppForegroundMs = o.getLong("combinedAppForegroundMs"),
                                appsUsedCount = o.getInt("appsUsedCount"),
                                totalSessionsCount = o.getInt("totalSessionsCount"),
                                wholeDeviceDischargeMah = o.optNullableDouble("wholeDeviceDischargeMah"),
                                appAttributedDischargeMah = o.optNullableDouble("appAttributedDischargeMah"),
                                screenOffDischargeMah = o.optNullableDouble("screenOffDischargeMah"),
                                unallocatedDischargeMah = o.optNullableDouble("unallocatedDischargeMah"),
                                reconciliationAdjustmentMah = o.optNullableDouble("reconciliationAdjustmentMah"),
                                totalEnergyJoules = o.optNullableDouble("totalEnergyJoules"),
                                chargingSessionsCount = o.getInt("chargingSessionsCount"),
                                dischargingSessionsCount = o.getInt("dischargingSessionsCount"),
                                wifiRxBytes = o.optNullableLong("wifiRxBytes"),
                                wifiTxBytes = o.optNullableLong("wifiTxBytes"),
                                mobileRxBytes = o.optNullableLong("mobileRxBytes"),
                                mobileTxBytes = o.optNullableLong("mobileTxBytes"),
                                usbInsertionsCount = o.getInt("usbInsertionsCount"),
                                measurementQuality = o.optString("measurementQuality", "RECOVERED")
                            )
                        )
                    }
                    counts["Daily Aggregates"] = arr.length()
                }

                files["battery_sessions.json"]?.let { bytes ->
                    val arr = JSONArray(bytes.toString(Charsets.UTF_8))
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        db.batterySessionDao().insertSession(
                            BatterySessionEntity(
                                isCharging = o.getBoolean("isCharging"),
                                startTimeMs = o.getLong("startTimeMs"),
                                endTimeMs = o.optNullableLong("endTimeMs"),
                                lastActiveTimeMs = o.getLong("lastActiveTimeMs"),
                                initialPct = o.getInt("initialPct"),
                                finalPct = o.optNullableInt("finalPct"),
                                pctChange = o.getInt("pctChange"),
                                initialRemainingMah = o.optNullableDouble("initialRemainingMah"),
                                finalRemainingMah = o.optNullableDouble("finalRemainingMah"),
                                deltaMah = o.optNullableDouble("deltaMah"),
                                durationMs = o.getLong("durationMs"),
                                activeMeasurementMs = o.getLong("activeMeasurementMs"),
                                gapMs = o.getLong("gapMs"),
                                gapCount = o.getInt("gapCount"),
                                screenOnDurationMs = o.getLong("screenOnDurationMs"),
                                screenOffDurationMs = o.getLong("screenOffDurationMs"),
                                screenOnEnergyJoules = o.optNullableDouble("screenOnEnergyJoules"),
                                screenOffEnergyJoules = o.optNullableDouble("screenOffEnergyJoules"),
                                powerSource = o.getString("powerSource"),
                                avgCurrentMa = o.optNullableDouble("avgCurrentMa"),
                                avgPowerW = o.optNullableDouble("avgPowerW"),
                                minPowerW = o.optNullableDouble("minPowerW"),
                                maxPowerW = o.optNullableDouble("maxPowerW"),
                                screenOnMinPowerW = o.optNullableDouble("screenOnMinPowerW"),
                                screenOnAvgPowerW = o.optNullableDouble("screenOnAvgPowerW"),
                                screenOnMaxPowerW = o.optNullableDouble("screenOnMaxPowerW"),
                                screenOffMinPowerW = o.optNullableDouble("screenOffMinPowerW"),
                                screenOffAvgPowerW = o.optNullableDouble("screenOffAvgPowerW"),
                                screenOffMaxPowerW = o.optNullableDouble("screenOffMaxPowerW"),
                                plateauExcludedMs = o.optLong("plateauExcludedMs", 0L),
                                plateauUncertain = o.optBoolean("plateauUncertain", false),
                                totalEnergyJoules = o.optNullableDouble("totalEnergyJoules"),
                                avgTemperatureC = o.optNullableDouble("avgTemperatureC")?.toFloat(),
                                sampleCount = o.getInt("sampleCount"),
                                isCapacityEligible = o.getBoolean("isCapacityEligible"),
                                capacityRejectionReason = if (o.isNull("capacityRejectionReason")) null else o.getString("capacityRejectionReason"),
                                estimatedCapacityMah = o.optNullableDouble("estimatedCapacityMah"),
                                compressedProfileJson = if (o.isNull("compressedProfileJson")) null else o.getString("compressedProfileJson"),
                                measurementQuality = o.optString("measurementQuality", "RECOVERED"),
                                isFinalized = o.getBoolean("isFinalized")
                            )
                        )
                    }
                    counts["Battery Sessions"] = arr.length()
                }

                files["battery_health.json"]?.let { bytes ->
                    val arr = JSONArray(bytes.toString(Charsets.UTF_8))
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        db.batteryHealthDao().insert(
                            BatteryHealthEstimateEntity(
                                timestampMs = o.getLong("timestampMs"),
                                sessionId = o.getLong("sessionId"),
                                isChargingSession = o.getBoolean("isChargingSession"),
                                estimatedCapacityMah = o.getDouble("estimatedCapacityMah"),
                                designCapacityMah = o.optNullableDouble("designCapacityMah"),
                                healthPct = o.optNullableDouble("healthPct"),
                                pctDelta = o.getInt("pctDelta"),
                                mahDelta = o.getDouble("mahDelta"),
                                isOutlier = o.getBoolean("isOutlier"),
                                qualityLabel = o.getString("qualityLabel")
                            )
                        )
                    }
                    counts["Health Estimates"] = arr.length()
                }

                files["network_hourly.json"]?.let { bytes ->
                    val arr = JSONArray(bytes.toString(Charsets.UTF_8))
                    val list = (0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        NetworkHourlyRecordEntity(
                            packageName = o.getString("packageName"),
                            uid = o.getInt("uid"),
                            hourStartMs = o.getLong("hourStartMs"),
                            localDate = o.getString("localDate"),
                            wifiRxBytes = o.optNullableLong("wifiRxBytes"),
                            wifiTxBytes = o.optNullableLong("wifiTxBytes"),
                            mobileRxBytes = o.optNullableLong("mobileRxBytes"),
                            mobileTxBytes = o.optNullableLong("mobileTxBytes"),
                            granularity = o.getString("granularity"),
                            measurementQuality = o.getString("measurementQuality")
                        )
                    }
                    db.networkHourlyDao().upsertAll(list)
                    counts["Network Records"] = list.size
                }

                files["usb_devices.json"]?.let { bytes ->
                    val arr = JSONArray(bytes.toString(Charsets.UTF_8))
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        db.usbAndPowerDao().upsertDevice(
                            UsbDeviceEntity(
                                deviceKey = o.getString("deviceKey"),
                                deviceName = o.getString("deviceName"),
                                vendorId = o.getInt("vendorId"),
                                productId = o.getInt("productId"),
                                deviceClass = o.getInt("deviceClass"),
                                deviceSubclass = o.getInt("deviceSubclass"),
                                deviceProtocol = o.getInt("deviceProtocol"),
                                categoryName = o.getString("categoryName"),
                                hasStableSerial = o.getBoolean("hasStableSerial"),
                                identityNote = o.getString("identityNote"),
                                totalInsertions = o.getInt("totalInsertions"),
                                totalConnectedMs = o.getLong("totalConnectedMs"),
                                lastConnectedAtMs = o.getLong("lastConnectedAtMs"),
                                lastDisconnectedAtMs = o.optNullableLong("lastDisconnectedAtMs"),
                                isCurrentlyConnected = false
                            )
                        )
                    }
                    counts["USB Devices"] = arr.length()
                }

                files["usb_history.json"]?.let { bytes ->
                    val arr = JSONArray(bytes.toString(Charsets.UTF_8))
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        db.usbAndPowerDao().insertHistory(
                            UsbConnectionHistoryEntity(
                                deviceKey = o.getString("deviceKey"),
                                deviceName = o.getString("deviceName"),
                                vendorId = o.getInt("vendorId"),
                                productId = o.getInt("productId"),
                                categoryName = o.getString("categoryName"),
                                hasStableSerial = o.getBoolean("hasStableSerial"),
                                attachedAtMs = o.getLong("attachedAtMs"),
                                detachedAtMs = o.optNullableLong("detachedAtMs"),
                                durationMs = o.getLong("durationMs"),
                                isEstimatedDisconnect = o.getBoolean("isEstimatedDisconnect"),
                                measurementQuality = o.getString("measurementQuality")
                            )
                        )
                    }
                    counts["USB Events"] = arr.length()
                }

                files["external_power.json"]?.let { bytes ->
                    val arr = JSONArray(bytes.toString(Charsets.UTF_8))
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        db.usbAndPowerDao().insertPowerEvent(
                            ExternalPowerEventEntity(
                                powerSource = o.getString("powerSource"),
                                startTimeMs = o.getLong("startTimeMs"),
                                endTimeMs = o.optNullableLong("endTimeMs"),
                                initialPct = o.getInt("initialPct"),
                                finalPct = o.optNullableInt("finalPct"),
                                durationMs = o.getLong("durationMs"),
                                avgPowerW = o.optNullableDouble("avgPowerW"),
                                avgCurrentMa = o.optNullableDouble("avgCurrentMa"),
                                sessionId = o.optNullableLong("sessionId")
                            )
                        )
                    }
                    counts["Power Events"] = arr.length()
                }
            }

            files["settings.json"]?.let { bytes ->
                val o = JSONObject(bytes.toString(Charsets.UTF_8))
                settingsRepository.update { s ->
                    s.copy(
                        samplingIntervalSec = o.optInt("samplingIntervalSec", s.samplingIntervalSec),
                        adaptiveLowPowerSampling = o.optBoolean("adaptiveLowPowerSampling", s.adaptiveLowPowerSampling),
                        designCapacityMah = o.optNullableDouble("designCapacityMah") ?: s.designCapacityMah,
                        monthlyDataAllowanceMb = o.optLong("monthlyDataAllowanceMb", s.monthlyDataAllowanceMb),
                        billingCycleStartDay = o.optInt("billingCycleStartDay", s.billingCycleStartDay),
                        themeMode = o.optString("themeMode", s.themeMode)
                    )
                }
            }

            BackupRestoreResult(true, "Restore completed successfully.", counts)
        }.getOrElse { err ->
            BackupRestoreResult(false, "Restore failed: ${err.message ?: "Unknown error"}")
        }
    }

    private fun readZipEntries(inputStream: InputStream): Map<String, ByteArray> {
        val map = mutableMapOf<String, ByteArray>()
        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            val buffer = ByteArray(8192)
            while (entry != null) {
                if (!entry.isDirectory) {
                    val baos = ByteArrayOutputStream()
                    var len: Int
                    while (zis.read(buffer).also { len = it } > 0) {
                        baos.write(buffer, 0, len)
                    }
                    map[entry.name] = baos.toByteArray()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private suspend fun serializeApps(): String {
        val arr = JSONArray()
        db.appIdentityDao().getAll().forEach { a ->
            arr.put(JSONObject().apply {
                put("packageName", a.packageName)
                put("appName", a.appName)
                put("uid", a.uid)
                put("isSystemApp", a.isSystemApp)
                put("lastUpdatedAtMs", a.lastUpdatedAtMs)
            })
        }
        return arr.toString()
    }

    private suspend fun serializeHourly(): String {
        val arr = JSONArray()
        db.hourlyAggregateDao().getAll().forEach { h ->
            arr.put(JSONObject().apply {
                put("packageName", h.packageName)
                put("hourStartMs", h.hourStartMs)
                put("localDate", h.localDate)
                put("localHour", h.localHour)
                put("totalForegroundMs", h.totalForegroundMs)
                put("onBatteryForegroundMs", h.onBatteryForegroundMs)
                put("chargingForegroundMs", h.chargingForegroundMs)
                put("sessionCount", h.sessionCount)
                put("launchCount", h.launchCount)
                put("attributedMah", h.attributedMah ?: JSONObject.NULL)
                put("attributedEnergyJoules", h.attributedEnergyJoules ?: JSONObject.NULL)
                put("avgCurrentMa", h.avgCurrentMa ?: JSONObject.NULL)
                put("avgPowerW", h.avgPowerW ?: JSONObject.NULL)
                put("wifiRxBytes", h.wifiRxBytes ?: JSONObject.NULL)
                put("wifiTxBytes", h.wifiTxBytes ?: JSONObject.NULL)
                put("mobileRxBytes", h.mobileRxBytes ?: JSONObject.NULL)
                put("mobileTxBytes", h.mobileTxBytes ?: JSONObject.NULL)
                put("measurementQuality", h.measurementQuality)
            })
        }
        return arr.toString()
    }

    private suspend fun serializeDaily(): String {
        val arr = JSONArray()
        db.dailyAggregateDao().getAll().forEach { d ->
            arr.put(JSONObject().apply {
                put("localDate", d.localDate)
                put("year", d.year)
                put("month", d.month)
                put("dayOfMonth", d.dayOfMonth)
                put("screenOnMs", d.screenOnMs)
                put("screenOffMs", d.screenOffMs)
                put("combinedAppForegroundMs", d.combinedAppForegroundMs)
                put("appsUsedCount", d.appsUsedCount)
                put("totalSessionsCount", d.totalSessionsCount)
                put("wholeDeviceDischargeMah", d.wholeDeviceDischargeMah ?: JSONObject.NULL)
                put("appAttributedDischargeMah", d.appAttributedDischargeMah ?: JSONObject.NULL)
                put("screenOffDischargeMah", d.screenOffDischargeMah ?: JSONObject.NULL)
                put("unallocatedDischargeMah", d.unallocatedDischargeMah ?: JSONObject.NULL)
                put("reconciliationAdjustmentMah", d.reconciliationAdjustmentMah ?: JSONObject.NULL)
                put("totalEnergyJoules", d.totalEnergyJoules ?: JSONObject.NULL)
                put("chargingSessionsCount", d.chargingSessionsCount)
                put("dischargingSessionsCount", d.dischargingSessionsCount)
                put("wifiRxBytes", d.wifiRxBytes ?: JSONObject.NULL)
                put("wifiTxBytes", d.wifiTxBytes ?: JSONObject.NULL)
                put("mobileRxBytes", d.mobileRxBytes ?: JSONObject.NULL)
                put("mobileTxBytes", d.mobileTxBytes ?: JSONObject.NULL)
                put("usbInsertionsCount", d.usbInsertionsCount)
                put("measurementQuality", d.measurementQuality)
            })
        }
        return arr.toString()
    }

    private suspend fun serializeBatterySessions(): String {
        val arr = JSONArray()
        db.batterySessionDao().getAllSessions().forEach { b ->
            arr.put(JSONObject().apply {
                put("isCharging", b.isCharging)
                put("startTimeMs", b.startTimeMs)
                put("endTimeMs", b.endTimeMs ?: JSONObject.NULL)
                put("lastActiveTimeMs", b.lastActiveTimeMs)
                put("initialPct", b.initialPct)
                put("finalPct", b.finalPct ?: JSONObject.NULL)
                put("pctChange", b.pctChange)
                put("initialRemainingMah", b.initialRemainingMah ?: JSONObject.NULL)
                put("finalRemainingMah", b.finalRemainingMah ?: JSONObject.NULL)
                put("deltaMah", b.deltaMah ?: JSONObject.NULL)
                put("durationMs", b.durationMs)
                put("activeMeasurementMs", b.activeMeasurementMs)
                put("gapMs", b.gapMs)
                put("gapCount", b.gapCount)
                put("screenOnDurationMs", b.screenOnDurationMs)
                put("screenOffDurationMs", b.screenOffDurationMs)
                put("screenOnEnergyJoules", b.screenOnEnergyJoules ?: JSONObject.NULL)
                put("screenOffEnergyJoules", b.screenOffEnergyJoules ?: JSONObject.NULL)
                put("powerSource", b.powerSource)
                put("avgCurrentMa", b.avgCurrentMa ?: JSONObject.NULL)
                put("avgPowerW", b.avgPowerW ?: JSONObject.NULL)
                put("minPowerW", b.minPowerW ?: JSONObject.NULL)
                put("maxPowerW", b.maxPowerW ?: JSONObject.NULL)
                put("screenOnMinPowerW", b.screenOnMinPowerW ?: JSONObject.NULL)
                put("screenOnAvgPowerW", b.screenOnAvgPowerW ?: JSONObject.NULL)
                put("screenOnMaxPowerW", b.screenOnMaxPowerW ?: JSONObject.NULL)
                put("screenOffMinPowerW", b.screenOffMinPowerW ?: JSONObject.NULL)
                put("screenOffAvgPowerW", b.screenOffAvgPowerW ?: JSONObject.NULL)
                put("screenOffMaxPowerW", b.screenOffMaxPowerW ?: JSONObject.NULL)
                put("plateauExcludedMs", b.plateauExcludedMs)
                put("plateauUncertain", b.plateauUncertain)
                put("totalEnergyJoules", b.totalEnergyJoules ?: JSONObject.NULL)
                put("avgTemperatureC", b.avgTemperatureC?.toDouble() ?: JSONObject.NULL)
                put("sampleCount", b.sampleCount)
                put("isCapacityEligible", b.isCapacityEligible)
                put("capacityRejectionReason", b.capacityRejectionReason ?: JSONObject.NULL)
                put("estimatedCapacityMah", b.estimatedCapacityMah ?: JSONObject.NULL)
                put("compressedProfileJson", b.compressedProfileJson ?: JSONObject.NULL)
                put("measurementQuality", b.measurementQuality)
                put("isFinalized", b.isFinalized)
            })
        }
        return arr.toString()
    }

    private suspend fun serializeBatteryHealth(): String {
        val arr = JSONArray()
        db.batteryHealthDao().getAll().forEach { h ->
            arr.put(JSONObject().apply {
                put("timestampMs", h.timestampMs)
                put("sessionId", h.sessionId)
                put("isChargingSession", h.isChargingSession)
                put("estimatedCapacityMah", h.estimatedCapacityMah)
                put("designCapacityMah", h.designCapacityMah ?: JSONObject.NULL)
                put("healthPct", h.healthPct ?: JSONObject.NULL)
                put("pctDelta", h.pctDelta)
                put("mahDelta", h.mahDelta)
                put("isOutlier", h.isOutlier)
                put("qualityLabel", h.qualityLabel)
            })
        }
        return arr.toString()
    }

    private suspend fun serializeNetwork(): String {
        val arr = JSONArray()
        db.networkHourlyDao().getAll().forEach { n ->
            arr.put(JSONObject().apply {
                put("packageName", n.packageName)
                put("uid", n.uid)
                put("hourStartMs", n.hourStartMs)
                put("localDate", n.localDate)
                put("wifiRxBytes", n.wifiRxBytes ?: JSONObject.NULL)
                put("wifiTxBytes", n.wifiTxBytes ?: JSONObject.NULL)
                put("mobileRxBytes", n.mobileRxBytes ?: JSONObject.NULL)
                put("mobileTxBytes", n.mobileTxBytes ?: JSONObject.NULL)
                put("granularity", n.granularity)
                put("measurementQuality", n.measurementQuality)
            })
        }
        return arr.toString()
    }

    private suspend fun serializeUsbDevices(): String {
        val arr = JSONArray()
        db.usbAndPowerDao().getAllDevices().forEach { d ->
            arr.put(JSONObject().apply {
                put("deviceKey", d.deviceKey)
                put("deviceName", d.deviceName)
                put("vendorId", d.vendorId)
                put("productId", d.productId)
                put("deviceClass", d.deviceClass)
                put("deviceSubclass", d.deviceSubclass)
                put("deviceProtocol", d.deviceProtocol)
                put("categoryName", d.categoryName)
                put("hasStableSerial", d.hasStableSerial)
                put("identityNote", d.identityNote)
                put("totalInsertions", d.totalInsertions)
                put("totalConnectedMs", d.totalConnectedMs)
                put("lastConnectedAtMs", d.lastConnectedAtMs)
                put("lastDisconnectedAtMs", d.lastDisconnectedAtMs ?: JSONObject.NULL)
            })
        }
        return arr.toString()
    }

    private suspend fun serializeUsbHistory(): String {
        val arr = JSONArray()
        db.usbAndPowerDao().getAllHistory().forEach { h ->
            arr.put(JSONObject().apply {
                put("deviceKey", h.deviceKey)
                put("deviceName", h.deviceName)
                put("vendorId", h.vendorId)
                put("productId", h.productId)
                put("categoryName", h.categoryName)
                put("hasStableSerial", h.hasStableSerial)
                put("attachedAtMs", h.attachedAtMs)
                put("detachedAtMs", h.detachedAtMs ?: JSONObject.NULL)
                put("durationMs", h.durationMs)
                put("isEstimatedDisconnect", h.isEstimatedDisconnect)
                put("measurementQuality", h.measurementQuality)
            })
        }
        return arr.toString()
    }

    private suspend fun serializePowerEvents(): String {
        val arr = JSONArray()
        db.usbAndPowerDao().getAllPowerEvents().forEach { p ->
            arr.put(JSONObject().apply {
                put("powerSource", p.powerSource)
                put("startTimeMs", p.startTimeMs)
                put("endTimeMs", p.endTimeMs ?: JSONObject.NULL)
                put("initialPct", p.initialPct)
                put("finalPct", p.finalPct ?: JSONObject.NULL)
                put("durationMs", p.durationMs)
                put("avgPowerW", p.avgPowerW ?: JSONObject.NULL)
                put("avgCurrentMa", p.avgCurrentMa ?: JSONObject.NULL)
                put("sessionId", p.sessionId ?: JSONObject.NULL)
            })
        }
        return arr.toString()
    }

    private suspend fun serializeSettings(): String {
        val s = settingsRepository.current()
        return JSONObject().apply {
            put("samplingIntervalSec", s.samplingIntervalSec)
            put("adaptiveLowPowerSampling", s.adaptiveLowPowerSampling)
            put("designCapacityMah", s.designCapacityMah ?: JSONObject.NULL)
            put("monthlyDataAllowanceMb", s.monthlyDataAllowanceMb)
            put("billingCycleStartDay", s.billingCycleStartDay)
            put("themeMode", s.themeMode)
        }.toString()
    }

    private fun JSONObject.optNullableDouble(key: String): Double? =
        if (has(key) && !isNull(key)) optDouble(key) else null

    private fun JSONObject.optNullableLong(key: String): Long? =
        if (has(key) && !isNull(key)) optLong(key) else null

    private fun JSONObject.optNullableInt(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null
}
