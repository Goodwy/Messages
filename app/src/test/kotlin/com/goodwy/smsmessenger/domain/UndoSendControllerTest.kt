package com.goodwy.smsmessenger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoSendControllerTest {

    @Test
    fun ticksDownAndDispatchesAtZero() {
        val controller = UndoSendController()
        controller.enqueue(
            text = "Hello",
            subscriptionId = 1,
            attachmentUris = listOf("content://media/1"),
            messageToResend = null,
            delaySeconds = 3
        )

        assertTrue(controller.hasPending())
        assertEquals(3, controller.currentPending()?.remainingSeconds)

        val tick1 = controller.tick()
        assertTrue(tick1.readyToDispatch.isEmpty())
        assertEquals(2, controller.currentPending()?.remainingSeconds)

        val tick2 = controller.tick()
        assertTrue(tick2.readyToDispatch.isEmpty())
        assertEquals(1, controller.currentPending()?.remainingSeconds)

        val tick3 = controller.tick()
        assertEquals(1, tick3.readyToDispatch.size)
        assertEquals("Hello", tick3.readyToDispatch[0].text)
        assertEquals(listOf("content://media/1"), tick3.readyToDispatch[0].attachmentUris)
        assertFalse(controller.hasPending())
    }

    @Test
    fun undoLatestCancelsAndRestoresMessage() {
        val controller = UndoSendController()
        controller.enqueue("Oops wrong chat", 2, emptyList(), 99L, delaySeconds = 5)

        val cancelled = controller.undoLatest()
        assertNotNull(cancelled)
        assertEquals("Oops wrong chat", cancelled!!.text)
        assertEquals(99L, cancelled.messageToResend)
        assertFalse(controller.hasPending())
        assertNull(controller.undoLatest())
    }

    @Test
    fun sendNowAndFlushAllDrainQueueInOrder() {
        val controller = UndoSendController()
        val first = controller.enqueue("First", 1, emptyList(), null, delaySeconds = 5)
        controller.enqueue("Second", 1, emptyList(), null, delaySeconds = 5)
        controller.enqueue("Third", 1, emptyList(), null, delaySeconds = 5)

        val immediate = controller.sendNow(first.id)
        assertEquals("First", immediate?.text)

        val flushed = controller.flushAll()
        assertEquals(listOf("Second", "Third"), flushed.map { it.text })
        assertFalse(controller.hasPending())
    }
}
