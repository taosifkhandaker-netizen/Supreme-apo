package com.example.monitoring

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import com.example.data.db.AppIdentityDao
import com.example.data.db.AppIdentityEntity
import com.example.data.db.NetworkHourlyDao
import com.example.data.db.NetworkHourlyRecordEntity
import com.example.domain.MeasurementQuality
import com.example.domain.TelemetryCalculators
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId

data class LiveNetworkStatus(
    val isConnected: Boolean = false,
    val connectionType: String = "Disconnected",
    val isMetered: Boolean = false,
    val statsAvailable: Boolean = false,
    val rxBytesPerSec: Long = 0L,
    val txBytesPerSec: Long = 0L,
    val sessionDownloadBytes: Long? = null,
    val sessionUploadBytes: Long? = null
)

class NetworkMonitorEngine(
    private val context: Context,
    private val networkHourlyDao: NetworkHourlyDao,
    private val appIdentityDao: AppIdentityDao
) {
    private val mutex = Mutex()
    private val _liveStatus = MutableStateFlow(readConnectionStatus())
    val liveStatus: StateFlow<LiveNetworkStatus> = _liveStatus.asStateFlow()

    private var lastSampleTimeMs: Long = 0L
    private var lastTotalRx: Long = TrafficStats.getTotalRxBytes().takeIf { it >= 0L } ?: 0L
    private var lastTotalTx: Long = TrafficStats.getTotalTxBytes().takeIf { it >= 0L } ?: 0L
    private var sessionStartRx: Long = lastTotalRx
    private var sessionStartTx: Long = lastTotalTx

    // Tracks cumulative TrafficStats baselines per UID for real-time active-hour delta fallback
    private var lastMobileRx: Long = TrafficStats.getMobileRxBytes().takeIf { it >= 0L } ?: 0L
    private var lastMobileTx: Long = TrafficStats.getMobileTxBytes().takeIf { it >= 0L } ?: 0L
    private val uidBaselines = mutableMapOf<Int, Pair<Long, Long>>()

    fun readConnectionStatus(): LiveNetworkStatus {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return LiveNetworkStatus()
        val usageGranted = PermissionHelper.isUsageAccessGranted(context)
        val curRx = TrafficStats.getTotalRxBytes().takeIf { it >= 0L }
        val curTx = TrafficStats.getTotalTxBytes().takeIf { it >= 0L }
        val sessionDl = curRx?.let { (it - sessionStartRx).coerceAtLeast(0L) }
        val sessionUl = curTx?.let { (it - sessionStartTx).coerceAtLeast(0L) }

        val network = cm.activeNetwork ?: return LiveNetworkStatus(
            isConnected = false,
            connectionType = "Offline",
            statsAvailable = usageGranted,
            sessionDownloadBytes = sessionDl,
            sessionUploadBytes = sessionUl
        )
        val caps = cm.getNetworkCapabilities(network) ?: return LiveNetworkStatus(
            isConnected = false,
            connectionType = "Offline",
            statsAvailable = usageGranted,
            sessionDownloadBytes = sessionDl,
            sessionUploadBytes = sessionUl
        )
        val type = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Other"
        }
        val connected = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val metered = cm.isActiveNetworkMetered

        val now = System.currentTimeMillis()
        var rxRate = 0L
        var txRate = 0L
        if (lastSampleTimeMs > 0L && now > lastSampleTimeMs && curRx != null && curTx != null) {
            val dtSec = ((now - lastSampleTimeMs) / 1000.0).coerceAtLeast(0.5)
            rxRate = ((curRx - lastTotalRx).coerceAtLeast(0L) / dtSec).toLong()
            txRate = ((curTx - lastTotalTx).coerceAtLeast(0L) / dtSec).toLong()
        }
        if (curRx != null) lastTotalRx = curRx
        if (curTx != null) lastTotalTx = curTx
        lastSampleTimeMs = now

        return LiveNetworkStatus(
            isConnected = connected,
            connectionType = type,
            isMetered = metered,
            statsAvailable = usageGranted,
            rxBytesPerSec = rxRate,
            txBytesPerSec = txRate,
            sessionDownloadBytes = sessionDl,
            sessionUploadBytes = sessionUl
        )
    }

    fun refreshConnectionStatus(): LiveNetworkStatus {
        val status = readConnectionStatus()
        _liveStatus.value = status
        return status
    }

    suspend fun syncNetworkStats(lookbackHours: Int = 24): Boolean = mutex.withLock {
        val status = refreshConnectionStatus()

        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val currentHourStart = TelemetryCalculators.hourBucketStartMs(now, zone)
        val startRange = currentHourStart - (lookbackHours - 1) * 3_600_000L

        val usageGranted = PermissionHelper.isUsageAccessGranted(context)
        val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager

        val uidPkgCache = buildUidPackageMap().toMutableMap()
        val recordsMap = mutableMapOf<Pair<String, Long>, NetworkAccum>()
        val newIdentities = mutableListOf<AppIdentityEntity>()

        if (usageGranted && nsm != null) {
            // Query full lookback window at once so 2-hour NetworkStatsManager buckets are never clipped
            queryRangeWithFallback(
                nsm = nsm,
                networkType = ConnectivityManager.TYPE_WIFI,
                startMs = startRange,
                endMs = now,
                zone = zone,
                uidPkgCache = uidPkgCache,
                newIdentities = newIdentities,
                out = recordsMap,
                isWifi = true
            )
            queryRangeWithFallback(
                nsm = nsm,
                networkType = ConnectivityManager.TYPE_MOBILE,
                startMs = startRange,
                endMs = now,
                zone = zone,
                uidPkgCache = uidPkgCache,
                newIdentities = newIdentities,
                out = recordsMap,
                isWifi = false
            )
        }

        // Supplement with live TrafficStats delta for the current active hour when NetworkStatsManager
        // has not yet flushed a bucket for the current hour (or when Usage Access is not yet granted).
        // Always update TrafficStats baselines so hour boundaries never accumulate stale deltas.
        val hasCurrentHourNsm = recordsMap.keys.any { it.second == currentHourStart }
        collectTrafficStatsDeltaForCurrentHour(
            currentHourStart = currentHourStart,
            isWifiActive = status.connectionType == "Wi-Fi" || status.connectionType == "Ethernet",
            recordIntoMap = !hasCurrentHourNsm,
            uidPkgCache = uidPkgCache,
            newIdentities = newIdentities,
            out = recordsMap
        )

        if (newIdentities.isNotEmpty()) {
            appIdentityDao.upsertAll(newIdentities.distinctBy { it.packageName })
        }

        if (recordsMap.isEmpty()) return@withLock usageGranted

        val entities = recordsMap.map { (key, acc) ->
            val (pkg, hourStart) = key
            NetworkHourlyRecordEntity(
                packageName = pkg,
                uid = acc.uid,
                hourStartMs = hourStart,
                localDate = TelemetryCalculators.localDateString(hourStart, zone),
                wifiRxBytes = acc.wifiRx,
                wifiTxBytes = acc.wifiTx,
                mobileRxBytes = acc.mobileRx,
                mobileTxBytes = acc.mobileTx,
                granularity = acc.granularity,
                measurementQuality = MeasurementQuality.MEASURED.name
            )
        }
        networkHourlyDao.upsertAll(entities)
        true
    }

    @Suppress("DEPRECATION")
    private fun queryRangeWithFallback(
        nsm: NetworkStatsManager,
        networkType: Int,
        startMs: Long,
        endMs: Long,
        zone: ZoneId,
        uidPkgCache: MutableMap<Int, String>,
        newIdentities: MutableList<AppIdentityEntity>,
        out: MutableMap<Pair<String, Long>, NetworkAccum>,
        isWifi: Boolean
    ) {
        var foundAny = querySummaryForSubscriber(
            nsm, networkType, null, startMs, endMs, zone, uidPkgCache, newIdentities, out, isWifi
        )
        if (!foundAny) {
            foundAny = querySummaryForSubscriber(
                nsm, networkType, "", startMs, endMs, zone, uidPkgCache, newIdentities, out, isWifi
            )
        }
        // If per-UID buckets are empty, check device-level summary so whole-device bytes are still captured
        if (!foundAny) {
            val bucket = runCatching { nsm.querySummaryForDevice(networkType, null, startMs, endMs) }.getOrNull()
                ?: runCatching { nsm.querySummaryForDevice(networkType, "", startMs, endMs) }.getOrNull()
            if (bucket != null) {
                val rx = bucket.rxBytes.coerceAtLeast(0L)
                val tx = bucket.txBytes.coerceAtLeast(0L)
                if (rx > 0L || tx > 0L) {
                    val hourStart = TelemetryCalculators.hourBucketStartMs(
                        bucket.startTimeStamp.coerceIn(startMs, endMs),
                        zone
                    )
                    val devPkg = "device.system"
                    newIdentities.add(
                        AppIdentityEntity(
                            packageName = devPkg,
                            appName = "Device System Traffic",
                            uid = 1000,
                            isSystemApp = true,
                            lastUpdatedAtMs = System.currentTimeMillis()
                        )
                    )
                    val acc = out.getOrPut(devPkg to hourStart) {
                        NetworkAccum(uid = 1000, granularity = "DEVICE_SUMMARY")
                    }
                    if (isWifi) {
                        acc.wifiRx = (acc.wifiRx ?: 0L) + rx
                        acc.wifiTx = (acc.wifiTx ?: 0L) + tx
                    } else {
                        acc.mobileRx = (acc.mobileRx ?: 0L) + rx
                        acc.mobileTx = (acc.mobileTx ?: 0L) + tx
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun querySummaryForSubscriber(
        nsm: NetworkStatsManager,
        networkType: Int,
        subscriberId: String?,
        startMs: Long,
        endMs: Long,
        zone: ZoneId,
        uidPkgCache: MutableMap<Int, String>,
        newIdentities: MutableList<AppIdentityEntity>,
        out: MutableMap<Pair<String, Long>, NetworkAccum>,
        isWifi: Boolean
    ): Boolean {
        val stats = runCatching { nsm.querySummary(networkType, subscriberId, startMs, endMs) }.getOrNull()
            ?: return false
        val bucket = NetworkStats.Bucket()
        var found = false
        try {
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                val rx = bucket.rxBytes.coerceAtLeast(0L)
                val tx = bucket.txBytes.coerceAtLeast(0L)
                if (rx == 0L && tx == 0L) continue
                found = true
                val uid = bucket.uid
                val pkg = resolvePackageForUid(uid, uidPkgCache, newIdentities)
                val bucketTs = bucket.startTimeStamp.takeIf { it > 0L }?.coerceIn(startMs, endMs) ?: endMs
                val hourStart = TelemetryCalculators.hourBucketStartMs(bucketTs, zone)
                val key = pkg to hourStart
                val acc = out.getOrPut(key) { NetworkAccum(uid = uid, granularity = "HOURLY") }
                if (isWifi) {
                    acc.wifiRx = (acc.wifiRx ?: 0L) + rx
                    acc.wifiTx = (acc.wifiTx ?: 0L) + tx
                } else {
                    acc.mobileRx = (acc.mobileRx ?: 0L) + rx
                    acc.mobileTx = (acc.mobileTx ?: 0L) + tx
                }
            }
        } finally {
            stats.close()
        }
        return found
    }

    private suspend fun collectTrafficStatsDeltaForCurrentHour(
        currentHourStart: Long,
        isWifiActive: Boolean,
        recordIntoMap: Boolean,
        uidPkgCache: MutableMap<Int, String>,
        newIdentities: MutableList<AppIdentityEntity>,
        out: MutableMap<Pair<String, Long>, NetworkAccum>
    ) {
        val curMobRx = TrafficStats.getMobileRxBytes().takeIf { it >= 0L } ?: lastMobileRx
        val curMobTx = TrafficStats.getMobileTxBytes().takeIf { it >= 0L } ?: lastMobileTx
        val mobDeltaRx = (curMobRx - lastMobileRx).coerceAtLeast(0L)
        val mobDeltaTx = (curMobTx - lastMobileTx).coerceAtLeast(0L)
        lastMobileRx = curMobRx
        lastMobileTx = curMobTx

        val pm = context.packageManager
        val installed = runCatching { pm.getInstalledApplications(PackageManager.GET_META_DATA) }
            .getOrDefault(emptyList())

        var anyUidDelta = false
        val existingForHour = if (recordIntoMap) {
            networkHourlyDao.getInRange(currentHourStart, currentHourStart + 3_599_999L)
                .associateBy { it.packageName }
        } else {
            emptyMap()
        }

        for (info in installed) {
            val uid = info.uid
            val uRx = TrafficStats.getUidRxBytes(uid).takeIf { it >= 0L } ?: continue
            val uTx = TrafficStats.getUidTxBytes(uid).takeIf { it >= 0L } ?: continue
            val prev = uidBaselines[uid]
            uidBaselines[uid] = uRx to uTx
            if (!recordIntoMap || prev == null) continue

            val dRx = (uRx - prev.first).coerceAtLeast(0L)
            val dTx = (uTx - prev.second).coerceAtLeast(0L)
            if (dRx == 0L && dTx == 0L) continue

            anyUidDelta = true
            val pkg = resolvePackageForUid(uid, uidPkgCache, newIdentities)
            val existing = existingForHour[pkg]
            val acc = out.getOrPut(pkg to currentHourStart) {
                NetworkAccum(
                    uid = uid,
                    wifiRx = existing?.wifiRxBytes,
                    wifiTx = existing?.wifiTxBytes,
                    mobileRx = existing?.mobileRxBytes,
                    mobileTx = existing?.mobileTxBytes,
                    granularity = existing?.granularity ?: "CUMULATIVE_DELTA"
                )
            }
            if (isWifiActive) {
                acc.wifiRx = (acc.wifiRx ?: 0L) + dRx
                acc.wifiTx = (acc.wifiTx ?: 0L) + dTx
            } else {
                acc.mobileRx = (acc.mobileRx ?: 0L) + dRx
                acc.mobileTx = (acc.mobileTx ?: 0L) + dTx
            }
        }

        // Also ensure device-level TrafficStats delta is captured even if per-UID counters are restricted
        if (recordIntoMap && !anyUidDelta && (mobDeltaRx > 0L || mobDeltaTx > 0L)) {
            val mobPkg = "device.mobile"
            newIdentities.add(
                AppIdentityEntity(
                    packageName = mobPkg,
                    appName = "Mobile Network Traffic",
                    uid = 0,
                    isSystemApp = true,
                    lastUpdatedAtMs = System.currentTimeMillis()
                )
            )
            val existing = existingForHour[mobPkg]
            val acc = out.getOrPut(mobPkg to currentHourStart) {
                NetworkAccum(
                    uid = 0,
                    mobileRx = existing?.mobileRxBytes,
                    mobileTx = existing?.mobileTxBytes,
                    granularity = "CUMULATIVE_DELTA"
                )
            }
            acc.mobileRx = (acc.mobileRx ?: 0L) + mobDeltaRx
            acc.mobileTx = (acc.mobileTx ?: 0L) + mobDeltaTx
        }
    }

    private fun resolvePackageForUid(
        uid: Int,
        cache: MutableMap<Int, String>,
        newIdentities: MutableList<AppIdentityEntity>
    ): String {
        cache[uid]?.let { return it }
        val pm = context.packageManager
        val pkg = when (uid) {
            NetworkStats.Bucket.UID_REMOVED -> "removed.apps"
            NetworkStats.Bucket.UID_TETHERING -> "tethering.hotspot"
            1000 -> "android.system"
            0 -> "root.kernel"
            else -> runCatching { pm.getPackagesForUid(uid)?.firstOrNull() }.getOrNull()
                ?: runCatching { pm.getNameForUid(uid) }.getOrNull()
                ?: "uid:$uid"
        }
        cache[uid] = pkg
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
        val label = info?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }
            ?: when (pkg) {
                "removed.apps" -> "Uninstalled Apps"
                "tethering.hotspot" -> "Hotspot & Tethering"
                "android.system" -> "Android System"
                "root.kernel" -> "OS / Kernel"
                "device.system" -> "Device System Traffic"
                "device.mobile" -> "Mobile Network Traffic"
                else -> pkg
            }
        val isSys = info?.let { (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0 }
            ?: (uid < 10_000 || pkg.startsWith("uid:") || pkg.startsWith("device."))
        newIdentities.add(
            AppIdentityEntity(
                packageName = pkg,
                appName = label,
                uid = uid,
                isSystemApp = isSys,
                lastUpdatedAtMs = System.currentTimeMillis()
            )
        )
        return pkg
    }

    private suspend fun buildUidPackageMap(): Map<Int, String> {
        val map = mutableMapOf<Int, String>()
        val dbApps = appIdentityDao.getAll()
        for (app in dbApps) {
            if (app.appName != app.packageName) {
                map.putIfAbsent(app.uid, app.packageName)
            }
        }
        return map
    }

    fun billingCycleRangeMs(startDay: Int, zone: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> {
        val today = LocalDate.now(zone)
        val clampedDay = startDay.coerceIn(1, 28)
        val cycleStart = if (today.dayOfMonth >= clampedDay) {
            today.withDayOfMonth(clampedDay)
        } else {
            today.minusMonths(1).withDayOfMonth(clampedDay)
        }
        val startMs = cycleStart.atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
        return startMs to endMs
    }

    private data class NetworkAccum(
        val uid: Int,
        var wifiRx: Long? = null,
        var wifiTx: Long? = null,
        var mobileRx: Long? = null,
        var mobileTx: Long? = null,
        var granularity: String = "HOURLY"
    )
}
