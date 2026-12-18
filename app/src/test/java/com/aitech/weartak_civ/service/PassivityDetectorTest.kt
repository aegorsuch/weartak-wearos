package com.aitech.weartak_civ.service

import org.junit.Assert.*
import org.junit.Test

class PassivityDetectorTest {
    private val detector = PassivityDetector()
    private var time = 0L

    private fun sample(x: Float = 0f, y: Float = 0f, z: Float = 9.81f) =
        detector.sample(time, time, x, y, z)

    private fun stillUntil(end: Long) {
        while (time < end) {
            time += 100
            sample()
        }
    }

    private fun arm() {
        detector.setTracking(false, null)
        detector.setTracking(true, true)
        sample()
    }

    private fun move() {
        for (x in listOf(3f, -3f, 3f)) {
            time += 100
            sample(x = x)
        }
    }

    @Test fun offByDefaultAndOnlyAnExplicitTrueWornObservationArmsTracking() {
        stillUntil(200_000)
        assertEquals(PassivityDetector.Level.NONE, detector.level)
        for (worn in listOf(false, null)) {
            detector.setTracking(true, worn)
            stillUntil(time + 200_000)
            assertEquals(PassivityDetector.Level.NONE, detector.level)
            assertFalse(detector.hasFreshSamples(time))
        }
        arm()
        stillUntil(time + 60_000)
        assertEquals(PassivityDetector.Level.WARNING, detector.level)
    }

    @Test fun warnsAtOneMinuteAndEscalatesAtThreeMinutesTotalNotThreeAdditionalMinutes() {
        arm()
        stillUntil(59_900)
        assertEquals(PassivityDetector.Level.NONE, detector.level)
        stillUntil(60_000)
        assertEquals(PassivityDetector.Level.WARNING, detector.level)
        stillUntil(179_900)
        assertEquals(PassivityDetector.Level.WARNING, detector.level)
        stillUntil(180_000)
        assertEquals(PassivityDetector.Level.ALERT, detector.level)
    }

    @Test fun customizedTimeoutsApplyToCurrentStillnessAndNeverClearAnIssuedAlert() {
        detector.setTimeouts(2, 4)
        arm()
        stillUntil(119_900)
        assertEquals(PassivityDetector.Level.NONE, detector.level)
        stillUntil(120_000)
        assertEquals(PassivityDetector.Level.WARNING, detector.level)
        stillUntil(179_900)
        assertEquals(PassivityDetector.Level.WARNING, detector.level)
        detector.setTimeouts(1, 3)
        stillUntil(180_000)
        assertEquals(PassivityDetector.Level.ALERT, detector.level)
        detector.setTimeouts(2, 4)
        stillUntil(180_100)
        assertEquals(PassivityDetector.Level.ALERT, detector.level)
    }

    @Test fun removalUnknownWornAndDisablingEraseAccumulatedTimeAndEmergency() {
        for ((enabled, worn) in listOf(false to true, true to false, true to null)) {
            arm()
            stillUntil(time + 180_000)
            assertEquals(PassivityDetector.Level.ALERT, detector.level)
            detector.setTracking(enabled, worn)
            assertEquals(PassivityDetector.Level.NONE, detector.level)
            assertFalse(detector.hasFreshSamples(time))
            time += 600_000
            arm()
            stillUntil(time + 59_900)
            assertEquals(PassivityDetector.Level.NONE, detector.level)
        }
    }

    @Test fun confirmedMovementClearsWarningOrAlarmAndStartsFreshInterval() {
        for (threshold in listOf(60_000L, 180_000L)) {
            arm()
            stillUntil(time + threshold)
            assertNotEquals(PassivityDetector.Level.NONE, detector.level)
            move()
            assertEquals(PassivityDetector.Level.NONE, detector.level)
            val recovered = time
            stillUntil(recovered + 59_900)
            assertEquals(PassivityDetector.Level.NONE, detector.level)
            stillUntil(recovered + 60_000)
            assertEquals(PassivityDetector.Level.WARNING, detector.level)
        }
    }

    @Test fun noiseOrASingleSpikeDoesNotMasqueradeAsConfirmedMovement() {
        arm()
        while (time < 180_000) {
            time += 100
            sample(x = if (time == 70_000L) 3f else if (time % 200 == 0L) 0.02f else -0.02f)
        }
        assertEquals(PassivityDetector.Level.ALERT, detector.level)
    }

    @Test fun gapsStaleFutureOutOfOrderAndInvalidSamplesCannotAccumulateStillness() {
        for (invalid in listOf("gap", "stale", "future", "out-of-order", "nan", "infinite")) {
            detector.setTracking(false, null)
            arm()
            stillUntil(time + 59_900)
            when (invalid) {
                "gap" -> { time += 10_000; sample() }
                "stale" -> detector.sample(time - 10_000, time, 0f, 0f, 9.81f)
                "future" -> detector.sample(time + 1, time, 0f, 0f, 9.81f)
                "out-of-order" -> detector.sample(time - 1, time, 0f, 0f, 9.81f)
                "nan" -> detector.sample(time + 1, time + 1, Float.NaN, 0f, 9.81f)
                else -> detector.sample(time + 1, time + 1, 0f, Float.POSITIVE_INFINITY, 9.81f)
            }
            stillUntil(time + 59_900)
            assertEquals(invalid, PassivityDetector.Level.NONE, detector.level)
        }
    }

    @Test fun absentSamplesClearWarningButDoNotInventRecoveryFromAnIssuedAlarm() {
        arm()
        stillUntil(60_000)
        time += 120_000
        detector.expire(time)
        assertEquals(PassivityDetector.Level.NONE, detector.level)
        assertFalse(detector.hasFreshSamples(time))
        sample()
        stillUntil(time + 180_000)
        assertEquals(PassivityDetector.Level.ALERT, detector.level)
        time += 120_000
        detector.expire(time)
        assertEquals(PassivityDetector.Level.ALERT, detector.level)
        sample()
        move()
        assertEquals(PassivityDetector.Level.NONE, detector.level)
    }
}
