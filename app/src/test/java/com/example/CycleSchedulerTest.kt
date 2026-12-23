package com.example

import com.example.service.CycleScheduler
import com.example.service.PersistedCycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CycleSchedulerTest {

    // --- Anchored scheduling: press time must not drift the interval ---

    @Test
    fun pressDurationIsInsideThePhase() {
        // 5 s interval, press finishes at t=2 s: deadline stays t=5 s,
        // not t=7 s as in v1.4.
        val end = CycleScheduler.anchoredPhaseEndMillis(
            scheduledStartMillis = 0L, targetOn = true,
            intervalOnSeconds = 5, intervalOffSeconds = 5,
            notBeforeMillis = 2_000L,
        )
        assertEquals(5_000L, end)
    }

    @Test
    fun splitIntervalsUseTheirOwnDuration() {
        val end = CycleScheduler.anchoredPhaseEndMillis(
            scheduledStartMillis = 1_000L, targetOn = true,
            intervalOnSeconds = 10, intervalOffSeconds = 3,
            notBeforeMillis = 3_000L,
        )
        assertEquals(11_000L, end)
    }

    @Test
    fun lateSuccessAdvancesByWholePeriodsKeepingAnchor() {
        // Succeeded at t=12 s for a phase that should have ended at 5 s:
        // next deadline is on the original grid (15 s), not re-anchored.
        val end = CycleScheduler.anchoredPhaseEndMillis(
            scheduledStartMillis = 0L, targetOn = true,
            intervalOnSeconds = 5, intervalOffSeconds = 5,
            notBeforeMillis = 12_000L,
        )
        assertEquals(15_000L, end)
    }

    @Test
    fun veryLateSuccessStillLandsOnAnchorGrid() {
        val end = CycleScheduler.anchoredPhaseEndMillis(
            scheduledStartMillis = 0L, targetOn = true,
            intervalOnSeconds = 5, intervalOffSeconds = 5,
            notBeforeMillis = 3_600_000L,
        )
        assertEquals(3_605_000L, end)
    }

    // --- Failure handling ---

    @Test
    fun retryBackoffGrowsAndCaps() {
        assertEquals(3_000L, CycleScheduler.retryDelayMillis(1))
        assertEquals(6_000L, CycleScheduler.retryDelayMillis(2))
        assertEquals(12_000L, CycleScheduler.retryDelayMillis(3))
        assertEquals(30_000L, CycleScheduler.retryDelayMillis(4))
        assertEquals(30_000L, CycleScheduler.retryDelayMillis(50))
    }

    @Test
    fun backgroundTicksAreOneSecondUiTicksAreSmooth() {
        assertEquals(100L, CycleScheduler.tickDelayMillis(uiVisible = true, remainingMillis = 5_000L))
        assertEquals(1_000L, CycleScheduler.tickDelayMillis(uiVisible = false, remainingMillis = 5_000L))
        assertEquals(250L, CycleScheduler.tickDelayMillis(uiVisible = false, remainingMillis = 250L))
        assertEquals(0L, CycleScheduler.tickDelayMillis(uiVisible = false, remainingMillis = 0L))
    }

    // --- Restore after process death ---

    private fun persisted(
        running: Boolean = true,
        phaseApplied: Boolean = true,
        targetOn: Boolean = true,
        phaseStart: Long = 0L,
        phaseEnd: Long = 5_000L,
        completed: Int = 7,
    ) = PersistedCycle(
        running = running,
        intervalOnSeconds = 5,
        intervalOffSeconds = 5,
        sessionStartMillis = 0L,
        phaseScheduledStartMillis = phaseStart,
        phaseEndMillis = phaseEnd,
        targetOn = targetOn,
        phaseApplied = phaseApplied,
        completedToggles = completed,
    )

    @Test
    fun noRestoreWhenNothingWasRunning() {
        assertNull(CycleScheduler.restorePlan(persisted(running = false), 1_000L, systemAirplaneOn = true))
    }

    @Test
    fun restoreKeepsWaitingWhenDeadlineAheadAndStateMatches() {
        val plan = CycleScheduler.restorePlan(persisted(), nowMillis = 2_000L, systemAirplaneOn = true)!!
        assertTrue(plan.targetOn)
        assertTrue(plan.phaseApplied)
        assertEquals(5_000L, plan.phaseEndMillis)
        assertEquals(7, plan.completedToggles)
    }

    @Test
    fun restoreReappliesSameTargetWhenSystemStateDiverged() {
        // User flipped airplane off manually while we were dead:
        // re-apply ON, do not flip to OFF.
        val plan = CycleScheduler.restorePlan(persisted(), nowMillis = 2_000L, systemAirplaneOn = false)!!
        assertTrue(plan.targetOn)
        assertFalse(plan.phaseApplied)
        assertEquals(7, plan.completedToggles)
    }

    @Test
    fun restoreCatchesUpOneToggleWhenDeadlinePassed() {
        val plan = CycleScheduler.restorePlan(persisted(), nowMillis = 7_000L, systemAirplaneOn = true)!!
        assertFalse(plan.targetOn)
        assertFalse(plan.phaseApplied)
        assertEquals(5_000L, plan.phaseScheduledStartMillis)
        assertEquals(10_000L, plan.phaseEndMillis)
    }

    @Test
    fun restoreAfterLongDeathRealignsToGridWithoutBurst() {
        val plan = CycleScheduler.restorePlan(persisted(), nowMillis = 100_000L, systemAirplaneOn = true)!!
        assertFalse(plan.targetOn)
        assertEquals(110_000L, plan.phaseEndMillis)
        assertEquals(7, plan.completedToggles)
    }

    @Test
    fun restoreRetriesSameTargetWhenPhaseNeverApplied() {
        val plan = CycleScheduler.restorePlan(
            persisted(phaseApplied = false), nowMillis = 2_000L, systemAirplaneOn = false,
        )!!
        assertTrue(plan.targetOn)
        assertFalse(plan.phaseApplied)
        assertEquals(7, plan.completedToggles)
    }

    @Test
    fun restoreDoesNotCountToggleItCannotProve() {
        // Phase was not marked applied but the system already matches:
        // treat as applied, completed count unchanged.
        val plan = CycleScheduler.restorePlan(
            persisted(phaseApplied = false), nowMillis = 2_000L, systemAirplaneOn = true,
        )!!
        assertTrue(plan.phaseApplied)
        assertEquals(7, plan.completedToggles)
        assertEquals(5_000L, plan.phaseEndMillis)
    }
}
