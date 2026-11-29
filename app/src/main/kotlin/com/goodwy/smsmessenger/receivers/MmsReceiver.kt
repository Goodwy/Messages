package com.goodwy.smsmessenger.receivers

import android.content.Context
import android.net.Uri
import android.os.PowerManager
import com.bumptech.glide.Glide
import com.goodwy.commons.extensions.baseConfig
import com.goodwy.commons.extensions.getMyContactsCursor
import com.goodwy.commons.extensions.isNumberBlocked
import com.klinker.android.send_message.MmsReceivedReceiver
import com.goodwy.commons.helpers.ContactLookupResult
import com.goodwy.commons.helpers.SimpleContactsHelper
import com.goodwy.commons.helpers.ensureBackgroundThread
import com.goodwy.smsmessenger.R
import com.goodwy.smsmessenger.domain.ActiveThreadTracker
import com.goodwy.smsmessenger.extensions.config
import com.goodwy.smsmessenger.extensions.conversationsDB
import com.goodwy.smsmessenger.extensions.getConversations
import com.goodwy.smsmessenger.extensions.getLatestMMS
import com.goodwy.smsmessenger.extensions.getNameFromAddress
import com.goodwy.smsmessenger.extensions.insertOrUpdateConversation
import com.goodwy.smsmessenger.extensions.markMessageRead
import com.goodwy.smsmessenger.extensions.messagesDB
import com.goodwy.smsmessenger.extensions.notificationHelper
import com.goodwy.smsmessenger.extensions.shouldSuppressNotificationForThread
import com.goodwy.smsmessenger.extensions.shouldUnarchive
import com.goodwy.smsmessenger.extensions.showReceivedMessageNotification
import com.goodwy.smsmessenger.extensions.updateConversationArchivedStatus
import com.goodwy.smsmessenger.helpers.ReceiverUtils.isMessageFilteredOut
import com.goodwy.smsmessenger.helpers.refreshConversations
import com.goodwy.smsmessenger.helpers.refreshMessages
import com.goodwy.smsmessenger.models.Message

class MmsReceiver : MmsReceivedReceiver() {

    override fun isAddressBlocked(context: Context, address: String): Boolean {
        if (context.isNumberBlocked(address)) return true
        if (context.baseConfig.blockUnknownNumbers) {
            val privateCursor = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
            val result = SimpleContactsHelper(context).existsSync(address, privateCursor)
            return result == ContactLookupResult.NotFound
        }

        return false
    }

    override fun isContentBlocked(context: Context, content: String): Boolean {
        return isMessageFilteredOut(context, content)
    }

    override fun onMessageReceived(context: Context, messageUri: Uri) {
        val mms = context.getLatestMMS() ?: return
        val address = mms.getSender()?.phoneNumbers?.firstOrNull()?.normalizedNumber ?: ""
        val size = context.resources.getDimension(R.dimen.notification_large_icon_size).toInt()
        ensureBackgroundThread {
            handleMmsMessage(context, mms, size, address)
        }
    }

    override fun onError(context: Context, error: String) {
        context.notificationHelper.showMmsReceivedFailedNotification()
//        context.showErrorToast(context.getString(R.string.couldnt_download_mms))
    }

    private fun handleMmsMessage(
        context: Context,
        mms: Message,
        size: Int,
        address: String
    ) {
        val firstAttachmentUri = mms.attachment?.attachments?.firstOrNull()?.getUri()
        val glideBitmap = if (firstAttachmentUri != null) {
            try {
                Glide.with(context)
                    .asBitmap()
                    .load(firstAttachmentUri)
                    .centerCrop()
                    .into(size, size)
                    .get()
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        val senderName = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true).use {
            context.getNameFromAddress(address, it)
        }

        // Issue #83: Persist incoming MMS into Room immediately so unread group MMS deletion/recycle-bin never misses it
        runCatching { context.messagesDB.insertOrUpdate(mms) }

        val isViewingThread = ActiveThreadTracker.isThreadActive(mms.threadId)
        if (isViewingThread) {
            context.markMessageRead(mms.id, true)
            context.conversationsDB.markRead(mms.threadId)
        }

        if (!context.shouldSuppressNotificationForThread(mms.threadId)) {
            if (context.config.notifyTurnsOnScreen) {
                val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                @Suppress("DEPRECATION")
                val wakelock = powerManager.newWakeLock(
                    PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                    "goodwy.messages:mms.receiver"
                )
                wakelock.acquire(3000)
            }
            context.showReceivedMessageNotification(
                messageId = mms.id,
                address = address,
                senderName = senderName,
                body = mms.body,
                threadId = mms.threadId,
                bitmap = glideBitmap,
                subscriptionId = mms.subscriptionId
            )
        }

        val conversation = context.getConversations(mms.threadId).firstOrNull() ?: return
        runCatching { context.insertOrUpdateConversation(conversation) }
        if (context.shouldUnarchive()) {
            context.updateConversationArchivedStatus(mms.threadId, false)
        }
        refreshMessages()
        refreshConversations()
    }
}
