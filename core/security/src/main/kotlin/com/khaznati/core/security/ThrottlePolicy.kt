package com.khaznati.core.security

/**
 * Authentication throttling policy (pure logic; persistence lives in the vault row).
 *
 * - Failures 1..[FREE_ATTEMPTS]: no delay.
 * - After that: 30 s doubling per additional failure, capped at 24 h.
 *
 * The policy is a pure function of the failure count so it can be unit tested
 * and cannot drift between UI, repository and tests.
 */
object ThrottlePolicy {

    const val FREE_ATTEMPTS: Int = 5
    const val BASE_LOCK_MILLIS: Long = 30_000L
    const val MAX_LOCK_MILLIS: Long = 24L * 60 * 60 * 1000 // 24 h

    /** Lock duration that should be applied after a failed attempt #[failCount] (1-based). */
    fun lockDurationAfterFailure(failCount: Int): Long {
        if (failCount <= FREE_ATTEMPTS) return 0L
        val exponent = (failCount - FREE_ATTEMPTS - 1).coerceAtMost(30)
        val duration = BASE_LOCK_MILLIS shl exponent
        return duration.coerceIn(BASE_LOCK_MILLIS, MAX_LOCK_MILLIS)
    }

    /** Whether the vault is currently locked, given the stored [lockUntilEpochMillis]. */
    fun isLocked(lockUntilEpochMillis: Long, nowEpochMillis: Long): Boolean =
        lockUntilEpochMillis > nowEpochMillis

    /** Remaining lock time in millis (0 when not locked). */
    fun remainingLockMillis(lockUntilEpochMillis: Long, nowEpochMillis: Long): Long =
        (lockUntilEpochMillis - nowEpochMillis).coerceAtLeast(0L)
}
