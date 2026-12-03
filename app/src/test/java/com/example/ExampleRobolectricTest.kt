package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.BackupAndDataManager
import com.example.data.HistoryCategory
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.SupremeDatabase
import com.example.data.db.UsbConnectionHistoryEntity
import com.example.data.prefs.SettingsRepository
import com.example.monitoring.AggregationAndCleanupEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `app name matches Supreme ON`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Supreme ON", context.getString(R.string.app_name))
    }

    @Test
    fun `navigate across all six main tabs`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen_list").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_usage").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("usage_screen_list").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_battery").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("battery_screen_list").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_network").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("network_screen_list").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_devices").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("devices_screen_list").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen_list").assertIsDisplayed()

        composeRule.onNodeWithTag("global_refresh_button").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun `aggregation is idempotent and deleting screen time preserves usb history`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SupremeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val settingsRepo = SettingsRepository(context)
        val engine = AggregationAndCleanupEngine(db, settingsRepo)
        val backup = BackupAndDataManager(context, db, settingsRepo)

        val now = System.currentTimeMillis()
        val oldStart = now - 30 * 3_600_000L
        val oldEnd = oldStart + 1_800_000L

        db.foregroundSessionDao().insert(
            RawForegroundSessionEntity(
                packageName = "com.example.testapp",
                startTimeMs = oldStart,
                endTimeMs = oldEnd,
                durationMs = 1_800_000L,
                isOnBattery = true,
                attributedMah = 120.0,
                attributedEnergyJoules = 1600.0,
                isFinalized = true,
                isAggregated = false
            )
        )
        db.usbAndPowerDao().insertHistory(
            UsbConnectionHistoryEntity(
                deviceKey = "PATH:1234:5678:/dev/bus/usb/001/002",
                deviceName = "Test USB DAC",
                vendorId = 0x1234,
                productId = 0x5678,
                categoryName = "USB Audio Device",
                hasStableSerial = false,
                attachedAtMs = now - 600_000L,
                detachedAtMs = now - 300_000L,
                durationMs = 300_000L
            )
        )

        val firstProcessed = engine.runAggregationAndSafeCleanup(now)
        val secondProcessed = engine.runAggregationAndSafeCleanup(now)
        assertEquals(1, firstProcessed)
        assertEquals(0, secondProcessed)

        // Old finalized raw session >24h was cleaned up safely AFTER aggregation
        assertEquals(0, db.foregroundSessionDao().countAll())
        // Permanent hourly aggregate remains
        assertTrue(db.hourlyAggregateDao().countAll() >= 1)

        // ZIP Backup & Verify round-trip
        val zipOut = ByteArrayOutputStream()
        val exportRes = backup.exportZipBackup(zipOut)
        assertTrue(exportRes.success)
        val verifyRes = backup.verifyBackupZip(ByteArrayInputStream(zipOut.toByteArray()))
        assertTrue(verifyRes.success)

        // Independent history deletion: deleting screen-time must NOT delete USB history
        db.dailyAggregateDao().upsert(DailyAggregateEntity("2026-12-01", 2026, 12, 1, screenOnMs = 60_000L))
        backup.deleteHistory(HistoryCategory.SCREEN_TIME)
        assertEquals(0, db.dailyAggregateDao().countAll())
        assertEquals(1, db.usbAndPowerDao().countUsbHistory())

        db.close()
    }

    @Test
    fun `dedup repair removes duplicate recovered sessions and rebuilds exact daily totals`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SupremeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val settingsRepo = SettingsRepository(context)
        val batteryMonitor = com.example.monitoring.BatteryMonitorEngine(
            context, db.batterySessionDao(), db.batteryHealthDao(), db.usbAndPowerDao(), settingsRepo
        )
        val coordinator = com.example.monitoring.ForegroundAttributionCoordinator(
            context,
            db.appIdentityDao(),
            db.foregroundSessionDao(),
            db.screenSessionDao(),
            batteryMonitor,
            settingsRepo,
            db.monitoringLogDao()
        )
        val engine = AggregationAndCleanupEngine(db, settingsRepo)

        val now = System.currentTimeMillis()
        val s1Start = now - 300_000L
        val s1End = now - 200_000L
        val s2Start = now - 150_000L
        val s2End = now - 148_500L // 1.5s short session

        // Simulate 3 duplicate copies of the same RECOVERED intervals (as caused by prior bug)
        repeat(3) {
            db.foregroundSessionDao().insert(
                RawForegroundSessionEntity(
                    packageName = "com.microsoft.office.word",
                    startTimeMs = s1Start,
                    endTimeMs = s1End,
                    durationMs = s1End - s1Start,
                    isOnBattery = true,
                    measurementQuality = com.example.domain.MeasurementQuality.RECOVERED.name,
                    isFinalized = true
                )
            )
            db.foregroundSessionDao().insert(
                RawForegroundSessionEntity(
                    packageName = "com.android.chrome",
                    startTimeMs = s2Start,
                    endTimeMs = s2End,
                    durationMs = s2End - s2Start,
                    isOnBattery = true,
                    measurementQuality = com.example.domain.MeasurementQuality.RECOVERED.name,
                    isFinalized = true
                )
            )
        }
        engine.runAggregationAndSafeCleanup(now)

        val removed = coordinator.repairDuplicateRecoveredSessionsIfNeeded(engine)
        assertEquals(4, removed)
        assertEquals(2, db.foregroundSessionDao().getAllInRange(s1Start - 1000L, now).size)

        val todayStr = com.example.domain.TelemetryCalculators.localDateString(now)
        val rebuiltDaily = db.dailyAggregateDao().getByDate(todayStr)
        assertEquals(101_500L, rebuiltDaily?.combinedAppForegroundMs)

        db.close()
    }
}
