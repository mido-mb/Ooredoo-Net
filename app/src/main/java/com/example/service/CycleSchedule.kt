package com.example.service

/**
 * Pure scheduling / restore logic for the airplane-mode cycle.
 * Kept free of Android types so it can be unit-tested on the JVM:
 * anchored (drift-free) deadlines, failure retry backoff, background
 * tick cadence, and what a restarted service must resume.
 */

/** Snapshot of a running cycle, persisted so process death can resume it. */
data class PersistedCycle(
    val running: Boolean = false,
    val intervalOnSeconds: Int = 5,
    val intervalOffSeconds: Int = 5,
    val useRootFallback: Boolean = false,
    val vibrateOnToggle: Boolean = true,
    val sessionStartMillis: Long = 0L,
    /** Anchored, scheduled start of the current phase. */
    val phaseScheduledStartMillis: Long = 0L,
    /** Anchored deadline at which the next toggle is due. */
    val phaseEndMillis: Long = 0L,
    /** Airplane state the current phase is supposed to be in. */
    val targetOn: Boolean = false,
    /** True once [targetOn] was verified against the real system state. */
    val phaseApplied: Boolean = false,
    val completedToggles: Int = 0,
)

/** What a restarted service should do first. */
data class RestorePlan(
    val targetOn: Boolean,
    val phaseApplied: Boolean,
    val phaseScheduledStartMillis: Long,
    val phaseEndMillis: Long,
    val completedToggles: Int,
    val sessionStartMillis: Long,
)

object CycleScheduler {

    /** Never flip again sooner than this after a late success. */
    const val MIN_DWELL_MILLIS: Long = 1_000L

    fun phaseDurationMillis(targetOn: Boolean, intervalOnSeconds: Int, intervalOffSeconds: Int): Long =
        (if (targetOn) intervalOnSeconds else intervalOffSeconds).coerceIn(1, 86_400) * 1_000L

    fun periodMillis(intervalOnSeconds: Int, intervalOffSeconds: Int): Long =
        phaseDurationMillis(true, intervalOnSeconds, intervalOffSeconds) +
            phaseDurationMillis(false, intervalOnSeconds, intervalOffSeconds)

    /**
     * Deadline for a phase scheduled to start at [scheduledStartMillis].
     * The press duration is inside the phase, never added after it, so a
     * 5 s interval with a 2 s press still ends 5 s after the scheduled
     * start instead of drifting to 7 s. If the toggle only succeeded
     * after the deadline (retries, process death), the deadline advances
     * by whole periods, keeping the original anchor grid.
     */
    fun anchoredPhaseEndMillis(
        scheduledStartMillis: Long,
        targetOn: Boolean,
        intervalOnSeconds: Int,
        intervalOffSeconds: Int,
        notBeforeMillis: Long,
    ): Long {
        val duration = phaseDurationMillis(targetOn, intervalOnSeconds, intervalOffSeconds)
        val period = periodMillis(intervalOnSeconds, intervalOffSeconds)
        var end = scheduledStartMillis + duration
        val earliest = notBeforeMillis + MIN_DWELL_MILLIS
        if (end < earliest) {
            val missedPeriods = (earliest - end + period - 1) / period
            end += missedPeriods * period
        }
        return end
    }

    /**
     * Delay before retrying the SAME target after a failed toggle.
     * A failure never counts as a toggle and never flips the target;
     * backoff keeps a locked screen from being hammered.
     */
    fun retryDelayMillis(failedAttempts: Int): Long = when (failedAttempts.coerceAtLeast(1)) {
        1 -> 3_000L
        2 -> 6_000L
        3 -> 12_000L
        else -> 30_000L
    }

    /**
     * Counter cadence: smooth (100 ms) only while the UI is visible;
     * once per second in the background.
     */
    fun tickDelayMillis(uiVisible: Boolean, remainingMillis: Long): Long {
        if (remainingMillis <= 0L) return 0L
        val cadence = if (uiVisible) 100L else 1_000L
        return minOf(cadence, remainingMillis)
    }

    /**
     * How to resume after the process was killed and the sticky service
     * restarted with an empty intent. Null when no cycle was running.
     * Missed phases are caught up with a single toggle (no burst),
     * re-aligned to the anchored grid, and the real system state wins
     * over the persisted target.
     */
    fun restorePlan(persisted: PersistedCycle, nowMillis: Long, systemAirplaneOn: Boolean): RestorePlan? {
        if (!persisted.running) return null
        val sessionStart = if (persisted.sessionStartMillis > 0L) persisted.sessionStartMillis else nowMillis

        if (!persisted.phaseApplied) {
            // Retry the same target now, unless the system already
            // matches it: then treat the phase as applied without
            // counting a toggle we cannot prove we made.
            val applied = systemAirplaneOn == persisted.targetOn
            val end = if (applied) {
                anchoredPhaseEndMillis(
                    persisted.phaseScheduledStartMillis, persisted.targetOn,
                    persisted.intervalOnSeconds, persisted.intervalOffSeconds, nowMillis,
                )
            } else {
                persisted.phaseEndMillis
            }
            return RestorePlan(
                persisted.targetOn, applied, persisted.phaseScheduledStartMillis,
                end, persisted.completedToggles, sessionStart,
            )
        }

        return if (nowMillis < persisted.phaseEndMillis && systemAirplaneOn == persisted.targetOn) {
            // Deadline still ahead and state matches: keep waiting.
            RestorePlan(
                persisted.targetOn, true, persisted.phaseScheduledStartMillis,
                persisted.phaseEndMillis, persisted.completedToggles, sessionStart,
            )
        } else if (nowMillis < persisted.phaseEndMillis) {
            // Someone flipped it meanwhile: re-apply the same target
            // instead of flipping to the wrong side.
            RestorePlan(
                persisted.targetOn, false, persisted.phaseScheduledStartMillis,
                persisted.phaseEndMillis, persisted.completedToggles, sessionStart,
            )
        } else {
            // Deadline passed while dead: next toggle due immediately,
            // scheduled from the old deadline so the grid survives.
            val nextTarget = !persisted.targetOn
            RestorePlan(
                nextTarget, systemAirplaneOn == nextTarget, persisted.phaseEndMillis,
                anchoredPhaseEndMillis(
                    persisted.phaseEndMillis, nextTarget,
                    persisted.intervalOnSeconds, persisted.intervalOffSeconds, nowMillis,
                ),
                persisted.completedToggles, sessionStart,
            )
        }
    }
}
