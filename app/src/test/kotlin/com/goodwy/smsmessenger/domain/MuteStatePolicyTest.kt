package com.goodwy.smsmessenger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MuteStatePolicyTest {

    @Test
    fun computesExpectedMuteTimestamps() {
        val now = 1_700_000_000_000L
        assertEquals(MuteStatePolicy.NOT_MUTED, MuteStatePolicy.computeMutedUntil(MuteOption.UNMUTE, now))
        assertEquals(now + MuteStatePolicy.ONE_HOUR_MILLIS, MuteStatePolicy.computeMutedUntil(MuteOption.ONE_HOUR, now))
        assertEquals(now + MuteStatePolicy.EIGHT_HOURS_MILLIS, MuteStatePolicy.computeMutedUntil(MuteOption.EIGHT_HOURS, now))
        assertEquals(now + MuteStatePolicy.ONE_DAY_MILLIS, MuteStatePolicy.computeMutedUntil(MuteOption.ONE_DAY, now))
        assertEquals(MuteStatePolicy.MUTED_FOREVER, MuteStatePolicy.computeMutedUntil(MuteOption.FOREVER, now))
    }

    @Test
    fun evaluatesMuteStateAtBoundaries() {
        val now = 1_700_000_000_000L
        val until = MuteStatePolicy.computeMutedUntil(MuteOption.ONE_HOUR, now)

        assertTrue(MuteStatePolicy.isMuted(until, now))
        assertTrue(MuteStatePolicy.isMuted(until, until - 1L))
        assertFalse(MuteStatePolicy.isMuted(until, until))
        assertFalse(MuteStatePolicy.isMuted(until, until + 1000L))
        assertFalse(MuteStatePolicy.isMuted(MuteStatePolicy.NOT_MUTED, now))
    }

    @Test
    fun handlesForeverMuteAndRemainingMillis() {
        val now = 1_700_000_000_000L
        assertTrue(MuteStatePolicy.isMuted(MuteStatePolicy.MUTED_FOREVER, now))
        assertTrue(MuteStatePolicy.isMutedForever(MuteStatePolicy.MUTED_FOREVER))
        assertEquals(MuteStatePolicy.MUTED_FOREVER, MuteStatePolicy.remainingMillis(MuteStatePolicy.MUTED_FOREVER, now))
        assertEquals(0L, MuteStatePolicy.remainingMillis(MuteStatePolicy.NOT_MUTED, now))
        assertEquals(5000L, MuteStatePolicy.remainingMillis(now + 5000L, now))
    }
}
