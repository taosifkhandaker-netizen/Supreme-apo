package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.TelemetryRepository
import com.example.data.db.AppIdentityEntity
import com.example.data.db.NetworkHourlyRecordEntity
import com.example.data.db.SupremeDatabase
import com.example.data.prefs.SettingsRepository
import com.example.domain.NetworkSortOption
import com.example.domain.TelemetryCalculators
import com.example.domain.TimeFilter
import com.example.monitoring.BatteryMonitorEngine
import com.example.monitoring.ForegroundAttributionCoordinator
import com.example.monitoring.NetworkMonitorEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NetworkMonitorTest {

    @Test
    fun `network overview includes full device rx and tx while app list respects system filter`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SupremeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val settingsRepo = SettingsRepository(context)
        val batteryMonitor = BatteryMonitorEngine(
            context, db.batterySessionDao(), db.batteryHealthDao(), db.usbAndPowerDao(), settingsRepo
        )
        val foregroundCoordinator = ForegroundAttributionCoordinator(
            context, db.appIdentityDao(), db.foregroundSessionDao(), db.screenSessionDao(),
            batteryMonitor, settingsRepo, db.monitoringLogDao()
        )
        val networkMonitor = NetworkMonitorEngine(context, db.networkHourlyDao(), db.appIdentityDao())
        val repo = TelemetryRepository(
            context, db, settingsRepo, batteryMonitor, foregroundCoordinator, networkMonitor
        )

        val now = System.currentTimeMillis()
        val hourStart = TelemetryCalculators.hourBucketStartMs(now, ZoneId.systemDefault())
        val dateStr = TelemetryCalculators.localDateString(hourStart, ZoneId.systemDefault())

        db.appIdentityDao().upsertAll(
            listOf(
                AppIdentityEntity("com.user.browser", "Browser", 10123, isSystemApp = false, lastUpdatedAtMs = now),
                AppIdentityEntity("com.user.chat", "Chat", 10124, isSystemApp = false, lastUpdatedAtMs = now),
                AppIdentityEntity("android.system", "Android System", 1000, isSystemApp = true, lastUpdatedAtMs = now)
            )
        )

        db.networkHourlyDao().upsertAll(
            listOf(
                NetworkHourlyRecordEntity(
                    packageName = "com.user.browser",
                    uid = 10123,
                    hourStartMs = hourStart,
                    localDate = dateStr,
                    wifiRxBytes = 5_000L,
                    wifiTxBytes = 1_000L,
                    mobileRxBytes = 2_000L,
                    mobileTxBytes = 500L,
                    granularity = "HOURLY",
                    measurementQuality = "MEASURED"
                ),
                NetworkHourlyRecordEntity(
                    packageName = "com.user.chat",
                    uid = 10124,
                    hourStartMs = hourStart,
                    localDate = dateStr,
                    wifiRxBytes = 1_000L,
                    wifiTxBytes = 2_500L,
                    mobileRxBytes = 4_000L,
                    mobileTxBytes = 800L,
                    granularity = "HOURLY",
                    measurementQuality = "MEASURED"
                ),
                NetworkHourlyRecordEntity(
                    packageName = "android.system",
                    uid = 1000,
                    hourStartMs = hourStart,
                    localDate = dateStr,
                    wifiRxBytes = 10_000L,
                    wifiTxBytes = 2_000L,
                    mobileRxBytes = 3_000L,
                    mobileTxBytes = 1_000L,
                    granularity = "HOURLY",
                    measurementQuality = "MEASURED"
                )
            )
        )

        val overview = repo.observePeriodOverview(TimeFilter.TODAY).first()
        assertEquals(16_000L, overview.wifiRxBytes)
        assertEquals(5_500L, overview.wifiTxBytes)
        assertEquals(9_000L, overview.mobileRxBytes)
        assertEquals(2_300L, overview.mobileTxBytes)
        assertEquals(21_500L, overview.wifiBytes)
        assertEquals(11_300L, overview.mobileBytes)
        assertEquals(32_800L, overview.totalNetworkBytes)

        val userApps = repo.observeAppSummaries(TimeFilter.TODAY, includeSystemApps = false).first()
        assertEquals(2, userApps.size)

        val byUpload = repo.sortForNetwork(userApps, NetworkSortOption.UPLOAD)
        assertEquals("com.user.chat", byUpload.first().packageName)

        val byMobile = repo.sortForNetwork(userApps, NetworkSortOption.MOBILE)
        assertEquals("com.user.chat", byMobile.first().packageName)

        val byWifi = repo.sortForNetwork(userApps, NetworkSortOption.WIFI)
        assertEquals("com.user.browser", byWifi.first().packageName)

        val allApps = repo.observeAppSummaries(TimeFilter.TODAY, includeSystemApps = true).first()
        assertEquals(3, allApps.size)

        db.close()
    }

    @Test
    fun `network monitor engine sync and status check execute safely`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SupremeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val engine = NetworkMonitorEngine(context, db.networkHourlyDao(), db.appIdentityDao())

        val status = engine.refreshConnectionStatus()
        assertNotNull(status.connectionType)

        engine.syncNetworkStats(lookbackHours = 24)
        val range = engine.billingCycleRangeMs(15)
        assertTrue(range.second >= range.first)

        db.close()
    }
}
