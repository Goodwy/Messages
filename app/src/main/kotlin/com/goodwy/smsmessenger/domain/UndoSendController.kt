package com.goodwy.smsmessenger.domain

data class PendingOutgoingMessage(
    val id: Long,
    val text: String,
    val subscriptionId: Int,
    val attachmentUris: List<String>,
    val messageToResend: Long?,
    val remainingSeconds: Int
)

data class UndoTickResult(
    val readyToDispatch: List<PendingOutgoingMessage>,
    val remaining: List<PendingOutgoingMessage>
)

class UndoSendController {
    private val queue = ArrayList<PendingOutgoingMessage>()
    private var nextId = 1L

    fun enqueue(
        text: String,
        subscriptionId: Int,
        attachmentUris: List<String>,
        messageToResend: Long?,
        delaySeconds: Int
    ): PendingOutgoingMessage {
        val pending = PendingOutgoingMessage(
            id = nextId++,
            text = text,
            subscriptionId = subscriptionId,
            attachmentUris = attachmentUris.toList(),
            messageToResend = messageToResend,
            remainingSeconds = delaySeconds.coerceAtLeast(1)
        )
        queue.add(pending)
        return pending
    }

    fun tick(): UndoTickResult {
        val ready = ArrayList<PendingOutgoingMessage>()
        val updated = ArrayList<PendingOutgoingMessage>()
        for (item in queue) {
            val nextRemaining = item.remainingSeconds - 1
            if (nextRemaining <= 0) {
                ready.add(item.copy(remainingSeconds = 0))
            } else {
                updated.add(item.copy(remainingSeconds = nextRemaining))
            }
        }
        queue.clear()
        queue.addAll(updated)
        return UndoTickResult(readyToDispatch = ready, remaining = updated.toList())
    }

    fun undoLatest(): PendingOutgoingMessage? {
        if (queue.isEmpty()) return null
        return queue.removeAt(queue.lastIndex)
    }

    fun sendNow(id: Long? = null): PendingOutgoingMessage? {
        if (queue.isEmpty()) return null
        val index = if (id == null) queue.lastIndex else queue.indexOfFirst { it.id == id }
        if (index == -1) return null
        return queue.removeAt(index)
    }

    fun flushAll(): List<PendingOutgoingMessage> {
        if (queue.isEmpty()) return emptyList()
        val drained = queue.toList()
        queue.clear()
        return drained
    }

    fun currentPending(): PendingOutgoingMessage? = queue.lastOrNull()

    fun hasPending(): Boolean = queue.isNotEmpty()
}
