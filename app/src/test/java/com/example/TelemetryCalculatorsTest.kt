package com.example

import com.example.domain.ChargingPowerSample
import com.example.domain.EnergySamplePoint
import com.example.domain.MeasurementQuality
import com.example.domain.TelemetryCalculators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryCalculatorsTest {

    @Test
    fun `formatDurationSeconds supports second-level precision`() {
        assertEquals("1h 23m 55s", TelemetryCalculators.formatDurationSeconds(5035_000L))
        assertEquals("45m 12s", TelemetryCalculators.formatDurationSeconds(2712_000L))
        assertEquals("9s", TelemetryCalculators.formatDurationSeconds(9_000L))
    }

    @Test
    fun `formatFloatingDuration formats full and compact modes accurately`() {
        assertEquals("02:35:08", TelemetryCalculators.formatFloatingDuration(9308_000L, compact = false))
        assertEquals("02:35", TelemetryCalculators.formatFloatingDuration(9308_000L, compact = true))
        assertEquals("+45:32", TelemetryCalculators.formatFloatingDuration(2732_000L, compact = true))
    }

    @Test
    fun `capacity estimation enforces 20 percentage point threshold`() {
        val rejected = TelemetryCalculators.evaluateCapacitySession(
            startMah = 1000.0,
            endMah = 1500.0,
            startPct = 25,
            endPct = 40, // 15 pts < 20 even though endPct > 20
            isCharging = true,
            gapMs = 0L,
            durationMs = 1_800_000L
        )
        assertFalse(rejected.isEligible)
        assertNull(rejected.estimatedCapacityMah)

        val accepted = TelemetryCalculators.evaluateCapacitySession(
            startMah = 1000.0,
            endMah = 1600.0,
            startPct = 20,
            endPct = 40, // exactly 20 pts -> (600 / 20) * 100 = 3000 mAh
            isCharging = true,
            gapMs = 0L,
            durationMs = 1_800_000L
        )
        assertTrue(accepted.isEligible)
        assertEquals(3000.0, accepted.estimatedCapacityMah!!, 0.01)
    }

    @Test
    fun `screen off discharge handles valid boundaries and charging interruptions`() {
        val valid = TelemetryCalculators.calculateScreenOffDischargeMah(
            beforeMah = 2500.0,
            afterMah = 2440.0,
            startPct = 70,
            endPct = 68,
            wasChargingInterrupted = false
        )
        assertEquals(MeasurementQuality.MEASURED, valid.quality)
        assertEquals(60.0, valid.dischargeMah!!, 0.01)

        val interrupted = TelemetryCalculators.calculateScreenOffDischargeMah(
            beforeMah = 2500.0,
            afterMah = 2800.0,
            startPct = 70,
            endPct = 78,
            wasChargingInterrupted = true
        )
        assertEquals(MeasurementQuality.PARTIAL, interrupted.quality)
        assertNull(interrupted.dischargeMah)
    }

    @Test
    fun `energy integration skips gaps and plateau exclusion trims tail plateau`() {
        val energy = TelemetryCalculators.integrateEnergyJoules(
            listOf(
                EnergySamplePoint(0L, 2.0, isCharging = false, isScreenOn = true),
                EnergySamplePoint(10_000L, 4.0, isCharging = false, isScreenOn = true), // avg 3W * 10s = 30J
                EnergySamplePoint(500_000L, 4.0, isCharging = false, isScreenOn = true) // huge gap > 120s skipped
            )
        )
        assertNotNull(energy)
        assertEquals(30.0, energy!!, 0.01)

        val chgStats = TelemetryCalculators.calculateChargingPowerStats(
            samples = listOf(
                ChargingPowerSample(0L, 50, 3000.0, 15.0, isScreenOn = false),
                ChargingPowerSample(60_000L, 99, 2000.0, 10.0, isScreenOn = false),
                ChargingPowerSample(120_000L, 100, 120.0, 0.5, isScreenOn = false),
                ChargingPowerSample(300_000L, 100, 80.0, 0.3, isScreenOn = false)
            ),
            isCharging = true
        )
        assertTrue(chgStats.plateauExcludedMs > 0L)
        assertEquals(12.5, chgStats.screenOffAvgW!!, 0.01)
    }

    @Test
    fun `remaining runtime formula computes accurate seconds`() {
        // 2000 mAh * 4.0 V * 3.6 = 28,800 J; at 4.0 W -> 7,200 s (2 hours)
        val sec = TelemetryCalculators.calculateRemainingTimeSeconds(2000.0, 4.0, 4.0)
        assertEquals(7200L, sec)
    }
}
