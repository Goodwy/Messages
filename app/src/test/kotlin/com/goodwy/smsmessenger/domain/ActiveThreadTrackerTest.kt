package com.goodwy.smsmessenger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ActiveThreadTrackerTest {

    @Before
    fun setUp() {
        ActiveThreadTracker.clear()
    }

    @Test
    fun initiallyNoThreadIsActive() {
        assertEquals(ActiveThreadTracker.NO_ACTIVE_THREAD, ActiveThreadTracker.currentThreadId())
        assertFalse(ActiveThreadTracker.isThreadActive(1L))
        assertFalse(ActiveThreadTracker.isThreadActive(0L))
        assertFalse(ActiveThreadTracker.isThreadActive(-1L))
    }

    @Test
    fun resumeAndPauseSameThreadTogglesActiveState() {
        ActiveThreadTracker.onThreadResumed(42L)
        assertTrue(ActiveThreadTracker.isThreadActive(42L))
        assertFalse(ActiveThreadTracker.isThreadActive(99L))
        assertEquals(42L, ActiveThreadTracker.currentThreadId())

        ActiveThreadTracker.onThreadPaused(42L)
        assertFalse(ActiveThreadTracker.isThreadActive(42L))
        assertEquals(ActiveThreadTracker.NO_ACTIVE_THREAD, ActiveThreadTracker.currentThreadId())
    }

    @Test
    fun switchingThreadsDoesNotClearNewThreadWhenOldThreadPausesLate() {
        ActiveThreadTracker.onThreadResumed(10L)
        // Simulate activity B resuming before activity A's onPause fires
        ActiveThreadTracker.onThreadResumed(20L)
        ActiveThreadTracker.onThreadPaused(10L)

        assertTrue(ActiveThreadTracker.isThreadActive(20L))
        assertFalse(ActiveThreadTracker.isThreadActive(10L))
        assertEquals(20L, ActiveThreadTracker.currentThreadId())
    }

    @Test
    fun ignoresInvalidThreadIds() {
        ActiveThreadTracker.onThreadResumed(0L)
        assertEquals(ActiveThreadTracker.NO_ACTIVE_THREAD, ActiveThreadTracker.currentThreadId())

        ActiveThreadTracker.onThreadResumed(-5L)
        assertEquals(ActiveThreadTracker.NO_ACTIVE_THREAD, ActiveThreadTracker.currentThreadId())

        ActiveThreadTracker.onThreadResumed(77L)
        ActiveThreadTracker.onThreadPaused(0L)
        ActiveThreadTracker.onThreadPaused(-1L)
        assertTrue(ActiveThreadTracker.isThreadActive(77L))
    }

    @Test
    fun clearResetsActiveThread() {
        ActiveThreadTracker.onThreadResumed(123L)
        ActiveThreadTracker.clear()
        assertFalse(ActiveThreadTracker.isThreadActive(123L))
        assertEquals(ActiveThreadTracker.NO_ACTIVE_THREAD, ActiveThreadTracker.currentThreadId())
    }
}
