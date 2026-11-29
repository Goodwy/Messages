package com.goodwy.smsmessenger.domain

import java.util.concurrent.atomic.AtomicLong

/**
 * Tracks the currently foregrounded conversation thread ID so incoming SMS/MMS
 * notifications and screen wake-locks are suppressed while the user is actively
 * viewing that exact chat (Issue #108).
 */
object ActiveThreadTracker {
    const val NO_ACTIVE_THREAD = -1L

    private val activeThreadId = AtomicLong(NO_ACTIVE_THREAD)

    fun onThreadResumed(threadId: Long) {
        if (threadId > 0L) {
            activeThreadId.set(threadId)
        }
    }

    fun onThreadPaused(threadId: Long) {
        if (threadId > 0L) {
            activeThreadId.compareAndSet(threadId, NO_ACTIVE_THREAD)
        }
    }

    fun isThreadActive(threadId: Long): Boolean {
        return threadId > 0L && activeThreadId.get() == threadId
    }

    fun currentThreadId(): Long = activeThreadId.get()

    fun clear() {
        activeThreadId.set(NO_ACTIVE_THREAD)
    }
}
