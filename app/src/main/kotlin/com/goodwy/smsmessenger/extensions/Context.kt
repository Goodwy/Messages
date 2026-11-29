package com.goodwy.smsmessenger.extensions

import android.annotation.SuppressLint
import android.app.Application
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.ContactsContract.PhoneLookup
import android.provider.OpenableColumns
import android.provider.Telephony.Mms
import android.provider.Telephony.MmsSms
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import android.provider.Telephony.ThreadsColumns
import android.telephony.PhoneNumberUtils
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.text.TextUtils
import android.util.Log
import androidx.core.net.toUri
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.google.android.mms.pdu_alt.PduHeaders
import com.goodwy.commons.extensions.*
import com.goodwy.commons.helpers.*
import com.goodwy.commons.models.PhoneNumber
import com.goodwy.commons.models.SimpleContact
import com.goodwy.smsmessenger.R
import com.goodwy.smsmessenger.databases.MessagesDatabase
import com.goodwy.smsmessenger.domain.ActiveThreadTracker
import com.goodwy.smsmessenger.domain.ContactNameFormatter
import com.goodwy.smsmessenger.domain.MuteStatePolicy
import com.goodwy.smsmessenger.domain.PhoneDisplayPolicy
import com.goodwy.smsmessenger.helpers.Config
import com.goodwy.smsmessenger.helpers.FILE_SIZE_NONE
import com.goodwy.smsmessenger.helpers.MAX_MESSAGE_LENGTH
import com.goodwy.smsmessenger.helpers.MESSAGES_LIMIT
import com.goodwy.smsmessenger.helpers.MessagingCache
import com.goodwy.smsmessenger.helpers.NotificationHelper
import com.goodwy.smsmessenger.helpers.ShortcutHelper
import com.goodwy.smsmessenger.helpers.generateRandomId
import com.goodwy.smsmessenger.helpers.getCustomNotificationChannelId
import java.util.Locale
import com.goodwy.smsmessenger.helpers.AttachmentUtils.parseAttachmentNames
import com.goodwy.smsmessenger.interfaces.AttachmentsDao
import com.goodwy.smsmessenger.interfaces.ConversationsDao
import com.goodwy.smsmessenger.interfaces.DraftsDao
import com.goodwy.smsmessenger.interfaces.MessageAttachmentsDao
import com.goodwy.smsmessenger.interfaces.MessagesDao
import com.goodwy.smsmessenger.messaging.MessagingUtils
import com.goodwy.smsmessenger.messaging.MessagingUtils.Companion.ADDRESS_SEPARATOR
import com.goodwy.smsmessenger.messaging.SmsSender
import com.goodwy.smsmessenger.messaging.isShortCodeWithLetters
import com.goodwy.smsmessenger.messaging.scheduleMessage
import com.goodwy.smsmessenger.models.Attachment
import com.goodwy.smsmessenger.models.Conversation
import com.goodwy.smsmessenger.models.Draft
import com.goodwy.smsmessenger.models.Message
import com.goodwy.smsmessenger.models.MessageAttachment
import com.goodwy.smsmessenger.models.NamePhoto
import com.goodwy.smsmessenger.models.RecycleBinMessage
import org.xmlpull.v1.XmlPullParserException
import java.io.FileNotFoundException
import kotlin.time.Duration.Companion.minutes

val Context.config: Config
    get() = Config.newInstance(applicationContext)

fun Context.getMessagesDB() = MessagesDatabase.getInstance(this)

val Context.conversationsDB: ConversationsDao
    get() = getMessagesDB().ConversationsDao()

val Context.attachmentsDB: AttachmentsDao
    get() = getMessagesDB().AttachmentsDao()

val Context.messageAttachmentsDB: MessageAttachmentsDao
    get() = getMessagesDB().MessageAttachmentsDao()

val Context.messagesDB: MessagesDao
    get() = getMessagesDB().MessagesDao()

val Context.draftsDB: DraftsDao
    get() = getMessagesDB().DraftsDao()

val Context.notificationHelper
    get() = NotificationHelper(this)

val Context.messagingUtils
    get() = MessagingUtils(this)

val Context.smsSender
    get() = SmsSender.getInstance(applicationContext as Application)

val Context.shortcutHelper get() = ShortcutHelper(this)

fun Context.getMessages(
    threadId: Long,
    dateFrom: Int = -1,
    includeScheduledMessages: Boolean = true,
    limit: Int = MESSAGES_LIMIT,
): ArrayList<Message> {
    val uri = Sms.CONTENT_URI
    val projection = arrayOf(
        Sms._ID,
        Sms.BODY,
        Sms.TYPE,
        Sms.ADDRESS,
        Sms.DATE,
        Sms.READ,
        Sms.THREAD_ID,
        Sms.SUBSCRIPTION_ID,
        Sms.STATUS
    )

    val rangeQuery = if (dateFrom == -1) "" else "AND ${Sms.DATE} < ${dateFrom.toLong() * 1000}"
    val selection = "${Sms.THREAD_ID} = ? $rangeQuery"
    val selectionArgs = arrayOf(threadId.toString())
    val sortOrder = "${Sms.DATE} DESC LIMIT $limit"

    val blockStatus = HashMap<String, Boolean>()
    val blockedNumbers = getBlockedNumbers()
    var messages = ArrayList<Message>()

    val privateCursor = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
    var contacts = ArrayList<SimpleContact>()
    ensureBackgroundThread {
        SimpleContactsHelper(this).getAvailableContacts(false) {
            val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
            contacts = ArrayList(it + privateContacts)
        }
    }
    queryCursor(uri, projection, selection, selectionArgs, sortOrder, showErrors = true) { cursor ->
        val senderNumber = cursor.getStringValue(Sms.ADDRESS) ?: return@queryCursor

        val isNumberBlocked = blockStatus.getOrPut(senderNumber) { isNumberBlocked(senderNumber, blockedNumbers) }

        if (isNumberBlocked && !config.showBlockedNumbers) {
            return@queryCursor
        }

        val id = cursor.getLongValue(Sms._ID)
        val body = cursor.getStringValue(Sms.BODY)
        val type = cursor.getIntValue(Sms.TYPE)
        val namePhoto = getNameAndPhotoFromPhoneNumber(senderNumber)
        val senderName = namePhoto.name
        val photoUri = namePhoto.photoUri ?: ""
        val date = (cursor.getLongValue(Sms.DATE) / 1000).toInt()
        val read = cursor.getIntValue(Sms.READ) == 1
        val thread = cursor.getLongValue(Sms.THREAD_ID)
        val subscriptionId = cursor.getIntValueOr(
            key = Sms.SUBSCRIPTION_ID,
            defaultValue = SubscriptionManager.INVALID_SUBSCRIPTION_ID
        )

        val status = cursor.getIntValue(Sms.STATUS)
        val participants = senderNumber.split(ADDRESS_SEPARATOR).map { number ->
            if (contacts.isNotEmpty()) {
                val contact = contacts.firstOrNull { it.doesHavePhoneNumber(number) }
                if (contact != null) {
                    val phoneNumber = PhoneNumber(number, 0, "", number)
                    SimpleContact(
                        rawId = 0,
                        contactId = 0,
                        name = contact.name,
                        photoUri = contact.photoUri,
                        phoneNumbers = arrayListOf(phoneNumber),
                        birthdays = ArrayList(),
                        anniversaries = ArrayList(),
                        company = contact.company,
                        jobPosition = contact.jobPosition
                    )
                }
                else {
                    val phoneNumber = PhoneNumber(number, 0, "", number)
                    val participantPhoto = getNameAndPhotoFromPhoneNumber(number)
                    SimpleContact(
                        rawId = 0,
                        contactId = 0,
                        name = participantPhoto.name,
                        photoUri = photoUri,
                        phoneNumbers = arrayListOf(phoneNumber),
                        birthdays = ArrayList(),
                        anniversaries = ArrayList()
                    )
                }
            } else {
                val phoneNumber = PhoneNumber(number, 0, "", number)
                val participantPhoto = getNameAndPhotoFromPhoneNumber(number)
                SimpleContact(
                    rawId = 0,
                    contactId = 0,
                    name = participantPhoto.name,
                    photoUri = photoUri,
                    phoneNumbers = arrayListOf(phoneNumber),
                    birthdays = ArrayList(),
                    anniversaries = ArrayList()
                )
            }
        }
        val isMMS = false
        val message =
            Message(
                id = id,
                body = body,
                type = type,
                status = status,
                participants = ArrayList(participants),
                date = date,
                read = read,
                threadId = thread,
                isMMS = isMMS,
                attachment = null,
                senderPhoneNumber = senderNumber,
                senderName = senderName,
                senderPhotoUri = photoUri,
                subscriptionId = subscriptionId
            )
        messages.add(message)
    }

    messages.addAll(getMMS(threadId, sortOrder, dateFrom))

    if (includeScheduledMessages) {
        try {
            val scheduledMessages = messagesDB.getScheduledThreadMessages(threadId)
            messages.addAll(scheduledMessages)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    messages = messages
        .filter { it.participants.isNotEmpty() }
        .filterNot { it.isScheduled && it.millis() < System.currentTimeMillis() }
        .sortedWith(compareBy<Message> { it.date }.thenBy { it.id })
        .takeLast(limit)
        .toMutableList() as ArrayList<Message>

    val starredIds = runCatching { messagesDB.getStarredMessageIds(threadId).toHashSet() }.getOrDefault(emptySet())
    if (starredIds.isNotEmpty()) {
        messages.forEach { msg ->
            if (msg.id in starredIds) {
                msg.isStarred = true
            }
        }
    }

    return messages
}

// as soon as a message contains multiple recipients it counts as an MMS instead of SMS
fun Context.getMMS(
    threadId: Long? = null,
    sortOrder: String? = null,
    dateFrom: Int = -1,
): ArrayList<Message> {
    val uri = Mms.CONTENT_URI
    val projection = arrayOf(
        Mms._ID,
        Mms.DATE,
        Mms.READ,
        Mms.MESSAGE_BOX,
        Mms.THREAD_ID,
        Mms.SUBSCRIPTION_ID,
        Mms.STATUS
    )

    var selection: String? = null
    var selectionArgs: Array<String>? = null

    if (threadId == null && dateFrom != -1) {
        // Should not multiply 1000 here, because date in mms's database is different from sms's.
        selection = "${Sms.DATE} < ${dateFrom.toLong()}"
    } else if (threadId != null && dateFrom == -1) {
        selection = "${Sms.THREAD_ID} = ?"
        selectionArgs = arrayOf(threadId.toString())
    } else if (threadId != null) {
        selection = "${Sms.THREAD_ID} = ? AND ${Sms.DATE} < ${dateFrom.toLong()}"
        selectionArgs = arrayOf(threadId.toString())
    }

    val messages = ArrayList<Message>()
    val contactsMap = HashMap<Int, SimpleContact>()
    queryCursor(uri, projection, selection, selectionArgs, sortOrder, showErrors = true) { cursor ->
        val mmsId = cursor.getLongValue(Mms._ID)
        val type = cursor.getIntValue(Mms.MESSAGE_BOX)
        val date = cursor.getLongValue(Mms.DATE).toInt()
        val read = cursor.getIntValue(Mms.READ) == 1
        val threadId = cursor.getLongValue(Mms.THREAD_ID)
        val subscriptionId = cursor.getIntValue(Mms.SUBSCRIPTION_ID)
        val status = cursor.getIntValue(Mms.STATUS)
        val participants = getThreadParticipants(threadId, contactsMap)

        val isMMS = true
        var senderNumber = ""
        val attachment = getMmsAttachment(mmsId)
        val body = attachment.text
        var senderName = ""
        var senderPhotoUri = ""

        if (type != Mms.MESSAGE_BOX_SENT && type != Mms.MESSAGE_BOX_FAILED) {
            senderNumber = getMMSSender(mmsId)
            val namePhoto = getNameAndPhotoFromPhoneNumber(senderNumber)
            senderName = namePhoto.name
            senderPhotoUri = namePhoto.photoUri ?: ""
        }

        val message =
            Message(
                id = mmsId,
                body = body,
                type = type,
                status = status,
                participants = participants,
                date = date,
                read = read,
                threadId = threadId,
                isMMS = isMMS,
                attachment = attachment,
                senderPhoneNumber = senderNumber,
                senderName = senderName,
                senderPhotoUri = senderPhotoUri,
                subscriptionId = subscriptionId
            )
        messages.add(message)

        participants.forEach {
            contactsMap[it.rawId] = it
        }
    }

    return messages
}

fun Context.getMMSSender(msgId: Long): String {
    val uri = "${Mms.CONTENT_URI}/$msgId/addr".toUri()
    val projection = arrayOf(
        Mms.Addr.ADDRESS
    )

    val selection = "${Mms.Addr.TYPE} = ?"
    val selectionArgs = arrayOf(PduHeaders.FROM.toString())

    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, null)
        cursor?.use {
            if (it.moveToFirst()) {
                return it.getStringValue(Mms.Addr.ADDRESS)
            }
        }
    } catch (_: Exception) {
    }
    return ""
}

//fun Context.getUnreadCountsByThread(): Map<Long, Int> {
//    val result = HashMap<Long, Int>(128)
//
//    fun bump(id: Long) {
//        result[id] = (result[id] ?: 0) + 1
//    }
//
//    // Unread SMS
//    queryCursor(
//        uri = Sms.CONTENT_URI,
//        projection = arrayOf(Sms.THREAD_ID),
//        selection = "${Sms.READ}=0 AND ${Sms.TYPE}=${Sms.MESSAGE_TYPE_INBOX}",
//        selectionArgs = null,
//        showErrors = false
//    ) { bump(it.getLongValue(Sms.THREAD_ID)) }
//
//    // Unread MMS
//    queryCursor(
//        uri = Mms.CONTENT_URI,
//        projection = arrayOf(Mms.THREAD_ID),
//        selection = "${Mms.READ}=0 AND ${Mms.MESSAGE_BOX}=${Mms.MESSAGE_BOX_INBOX}",
//        selectionArgs = null,
//        showErrors = false
//    ) { bump(it.getLongValue(Mms.THREAD_ID)) }
//
//    return result
//}

fun Context.getConversations(
    threadId: Long? = null,
    privateContacts: ArrayList<SimpleContact> = ArrayList(),
//    limit: Int = 50,
//    offset: Int = 0,
): ArrayList<Conversation> {
    val archiveAvailable = config.isArchiveAvailable
    val useRecycleBin = config.useRecycleBin

    val uri = "${Threads.CONTENT_URI}?simple=true".toUri()
    val projection = mutableListOf(
        Threads._ID,
        Threads.SNIPPET,
        Threads.DATE,
        Threads.READ,
        Threads.RECIPIENT_IDS,
    )

    if (archiveAvailable) {
        projection += Threads.ARCHIVED
    }

    var selection = "${Threads.MESSAGE_COUNT} > 0"
    var selectionArgs = arrayOf<String>()
    if (threadId != null) {
        selection += " AND ${Threads._ID} = ?"
        selectionArgs += threadId.toString()
    }

    val sortOrder = "${Threads.DATE} DESC"
    // On some devices, more than 50 conversations do not load
//    val sortOrder = "${Threads.DATE} DESC LIMIT $limit OFFSET $offset"

    val conversations = ArrayList<Conversation>()
    val simpleContactHelper = SimpleContactsHelper(this)
    val blockedNumbers = getBlockedNumbers()
//    val unreadMap = getUnreadCountsByThread()
    try {
        SimpleContactsHelper(this).getAvailableContacts(false) { contacts ->
            queryCursorUnsafe(
                uri,
                projection.toTypedArray(),
                selection,
                selectionArgs,
                sortOrder
            ) { cursor ->
                val id = cursor.getLongValue(Threads._ID)
//            var snippet = cursor.getStringValue(Threads.SNIPPET) ?: ""
//            if (snippet.isEmpty()) {
//                snippet = getThreadSnippet(id)
//            }
                val snippet = getThreadSnippet(id)

                var date = cursor.getLongValue(Threads.DATE)
                if (date.toString().length > 10) {
                    date /= 1000
                }

                // drafts are stored locally they take priority over the original date
                val draft = draftsDB.getDraftById(id)
                if (draft != null) {
                    date = draft.date / 1000
                }

                val rawIds = cursor.getStringValue(Threads.RECIPIENT_IDS)
                val recipientIds =
                    rawIds.split(" ").filter { it.areDigitsOnly() }.map { it.toInt() }.toMutableList()
                val phoneNumbers = getThreadPhoneNumbers(recipientIds)
                val isBlocked = phoneNumbers.any { isNumberBlocked(it, blockedNumbers) }
                if (phoneNumbers.isEmpty() || (isBlocked && !config.showBlockedNumbers)) {
                    return@queryCursorUnsafe
                }

                val names = getThreadContactNames(phoneNumbers, privateContacts)
                val title = TextUtils.join(", ", names.toTypedArray())
                var photoUri =
                    if (phoneNumbers.size == 1) simpleContactHelper.getPhotoUriFromPhoneNumber(
                        phoneNumbers.first()
                    ) else ""
                val isGroupConversation = phoneNumbers.size > 1
                val read = cursor.getIntValue(Threads.READ) == 1
                val archived =
                    if (archiveAvailable) cursor.getIntValue(Threads.ARCHIVED) == 1 else false

                // Updating the Android SMS database on some devices takes a very long time,
                // so this method does not work correctly when the read/unread status changes quickly.
                // Therefore, it is better to take data from the application database, as it is updated instantly.
                //val unreadCount = if (!read) unreadMap[id] ?: 0 else 0
                val unreadCount = messagesDB.getThreadUnreadMessages(id)

                val deleted =
                    if (useRecycleBin) messagesDB.getNonRecycledThreadMessages(id).isEmpty()
                        && messagesDB.getThreadMessagesFromRecycleBin(id).isNotEmpty()
                    else false

                var contact =
                    if (phoneNumbers.size == 1) contacts.firstOrNull { it.doesHavePhoneNumber(phoneNumbers.first()) }
                    else null
                if (contact == null && phoneNumbers.size == 1) {
                    contact = privateContacts.firstOrNull { it.doesHavePhoneNumber(phoneNumbers.first()) }

                    if (contact == null) {
                        contact = contacts.firstOrNull { it.phoneNumbers.map { it.value }.any { it == phoneNumbers.first() } }
                    }
                }
                if (photoUri == "" && contact != null) photoUri = contact.photoUri

                val isABusinessContact =
                    if (phoneNumbers.size == 1) contact?.isABusinessContact() ?: isShortCodeWithLetters(phoneNumbers.first())
                    else false

                val conversation = Conversation(
                    threadId = id,
                    snippet = snippet,
                    date = date.toInt(),
                    read = read,
                    title = title,
                    photoUri = photoUri,
                    isGroupConversation = isGroupConversation,
                    phoneNumber = phoneNumbers.first(),
                    isArchived = archived,
                    isDeleted = deleted,
                    unreadCount = unreadCount,
                    isCompany = isABusinessContact,
                    isBlocked = isBlocked
                )
                conversations.add(conversation)
            }
        }
    } catch (sqliteException: SQLiteException) {
        if (
            sqliteException.message?.contains("no such column: archived") == true
            && archiveAvailable
        ) {
            config.isArchiveAvailable = false
            return getConversations(threadId, privateContacts)
        } else {
            showErrorToast(sqliteException)
        }
        baseConfig.lastError = "Context.getConversations() SQLiteException: $sqliteException"
    } catch (e: Exception) {
        showErrorToast(e)
        baseConfig.lastError = "Context.getConversations(): $e"
    }

    conversations.sortByDescending { it.date }
    return conversations
}

private fun Context.queryCursorUnsafe(
    uri: Uri,
    projection: Array<String>,
    selection: String? = null,
    selectionArgs: Array<String>? = null,
    sortOrder: String? = null,
    callback: (cursor: Cursor) -> Unit,
) {
    val cursor = contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)
    cursor?.use {
        if (cursor.moveToFirst()) {
            do {
                callback(cursor)
            } while (cursor.moveToNext())
        }
    }
}

// Export not working
//fun Context.getConversationIds(): List<Long> {
//    val projection = arrayOf(Threads._ID)
//    val sortOrder = "${Threads.DATE} ASC"
//    val conversationIds = mutableListOf<Long>()
//    queryCursor(Threads.CONTENT_URI, projection, null, null, sortOrder, true) { cursor ->
//        val id = cursor.getLongValue(Threads._ID)
//        conversationIds.add(id)
//    }
//    return conversationIds
//}

fun Context.getConversationIds(): List<Long> {
    val uri = "${Threads.CONTENT_URI}?simple=true".toUri()
    val projection = arrayOf(Threads._ID)
//    val selection = "${Threads.MESSAGE_COUNT} > 0"
    val sortOrder = "${Threads.DATE} ASC"
    val conversationIds = mutableListOf<Long>()
    queryCursor(uri, projection, null, null, sortOrder, true) { cursor ->
        val id = cursor.getLongValue(Threads._ID)
        conversationIds.add(id)
    }
    return conversationIds
}


// based on https://stackoverflow.com/a/6446831/1967672
@SuppressLint("NewApi")
fun Context.getMmsAttachment(id: Long): MessageAttachment {
    val uri = if (isQPlus()) {
        Mms.Part.CONTENT_URI
    } else {
        "content://mms/part".toUri()
    }

    val projection = arrayOf(
        Mms._ID,
        Mms.Part.CONTENT_TYPE,
        Mms.Part.TEXT
    )
    val selection = "${Mms.Part.MSG_ID} = ?"
    val selectionArgs = arrayOf(id.toString())
    val messageAttachment = MessageAttachment(id, "", arrayListOf())

    var attachmentNames: List<String>? = null
    var attachmentCount = 0
    queryCursor(uri, projection, selection, selectionArgs, showErrors = true) { cursor ->
        val partId = cursor.getLongValue(Mms._ID)
        val mimetype = cursor.getStringValue(Mms.Part.CONTENT_TYPE)
        if (mimetype == "text/plain") {
            messageAttachment.text = cursor
                .getStringValue(Mms.Part.TEXT)
                ?.take(MAX_MESSAGE_LENGTH)
                .orEmpty()
        } else if (mimetype.startsWith("image/") || mimetype.startsWith("video/")) {
            val fileUri = Uri.withAppendedPath(uri, partId.toString())

            messageAttachment.attachments.add(
                Attachment(
                    id = partId,
                    messageId = id,
                    uriString = fileUri.toString(),
                    mimetype = mimetype,
                    width = 0,
                    height = 0,
                    filename = ""
                )
            )
        } else if (mimetype != "application/smil") {
            val attachmentName = attachmentNames?.getOrNull(attachmentCount) ?: ""
            val attachment = Attachment(
                id = partId,
                messageId = id,
                uriString = Uri.withAppendedPath(uri, partId.toString()).toString(),
                mimetype = mimetype,
                width = 0,
                height = 0,
                filename = attachmentName
            )
            messageAttachment.attachments.add(attachment)
            attachmentCount++
        } else {
            val text = cursor.getStringValue(Mms.Part.TEXT)
            attachmentNames = try {
                parseAttachmentNames(text)
            } catch (e: XmlPullParserException) {
                e.printStackTrace()
                null
            }
        }
    }

    return messageAttachment
}

fun Context.getLatestMMS(): Message? {
    val sortOrder = "${Mms.DATE} DESC LIMIT 1"
    return getMMS(sortOrder = sortOrder).firstOrNull()
}

fun Context.getThreadSnippet(threadId: Long): String {
    val sortOrder = "${Mms.DATE} DESC LIMIT 1"
    val latestMms = getMMS(threadId, sortOrder).firstOrNull()
    var snippet = latestMms?.body ?: ""

    val uri = Sms.CONTENT_URI
    val projection = arrayOf(
        Sms.BODY
    )

    val selection = "${Sms.THREAD_ID} = ? AND ${Sms.DATE} > ?"
    val selectionArgs = arrayOf(
        threadId.toString(),
        latestMms?.date?.toString() ?: "0"
    )
    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, sortOrder)
        cursor?.use {
            if (cursor.moveToFirst()) {
                snippet = cursor.getStringValue(Sms.BODY)
            }
        }
    } catch (_: Exception) {
    }
    return snippet
}

fun Context.getMessageRecipientAddress(messageId: Long): String {
    val uri = Sms.CONTENT_URI
    val projection = arrayOf(
        Sms.ADDRESS
    )

    val selection = "${Sms._ID} = ?"
    val selectionArgs = arrayOf(messageId.toString())

    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, null)
        cursor?.use {
            if (cursor.moveToFirst()) {
                return cursor.getStringValue(Sms.ADDRESS)
            }
        }
    } catch (_: Exception) {
    }

    return ""
}

fun Context.getThreadParticipants(
    threadId: Long,
    contactsMap: HashMap<Int, SimpleContact>?,
): ArrayList<SimpleContact> {
    MessagingCache.participantsCache.get(threadId)?.let {
        return it.map { contact ->
            contact.copy(
                phoneNumbers = contact.phoneNumbers.toArrayList(),
                birthdays = contact.birthdays.toArrayList(),
                anniversaries = contact.anniversaries.toArrayList()
            )
        }.toArrayList()
    }

    val uri = "${MmsSms.CONTENT_CONVERSATIONS_URI}?simple=true".toUri()
    val projection = arrayOf(
        ThreadsColumns.RECIPIENT_IDS
    )
    val selection = "${Mms._ID} = ?"
    val selectionArgs = arrayOf(threadId.toString())
    val participants = ArrayList<SimpleContact>()
    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, null)
        cursor?.use {
            if (cursor.moveToFirst()) {
                val address = cursor.getStringValue(ThreadsColumns.RECIPIENT_IDS)
                address.split(" ").filter { it.areDigitsOnly() }.forEach {
                    val addressId = it.toInt()
                    if (contactsMap?.containsKey(addressId) == true) {
                        participants.add(contactsMap[addressId]!!)
                        return@forEach
                    }

                    val number = getPhoneNumberFromAddressId(addressId)
                    val namePhoto = getNameAndPhotoFromPhoneNumber(number)
                    val name = namePhoto.name
                    val photoUri = namePhoto.photoUri ?: ""
                    val company = namePhoto.company
                    val jobPosition = namePhoto.jobPosition
                    val phoneNumber = PhoneNumber(number, 0, "", number)
                    val contact = SimpleContact(
                        rawId = addressId,
                        contactId = if (namePhoto.isContact) addressId else 0,
                        name = name,
                        photoUri = photoUri,
                        phoneNumbers = arrayListOf(phoneNumber),
                        birthdays = ArrayList(),
                        anniversaries = ArrayList(),
                        company = company,
                        jobPosition = jobPosition,
                    )
                    participants.add(contact)
                }
            }
        }
    } catch (e: Exception) {
        showErrorToast(e)
    }

    MessagingCache.participantsCache.put(threadId, participants)
    return participants
}

fun Context.getThreadPhoneNumbers(recipientIds: List<Int>): ArrayList<String> {
    val numbers = ArrayList<String>()
    recipientIds.forEach {
        numbers.add(getPhoneNumberFromAddressId(it))
    }
    return numbers
}

fun Context.getThreadContactNames(
    phoneNumbers: List<String>,
    privateContacts: ArrayList<SimpleContact>,
): ArrayList<String> {
    val names = ArrayList<String>()
    phoneNumbers.forEach { number ->
        val name = SimpleContactsHelper(this).getNameFromPhoneNumber(number)
        if (name != number) {
            names.add(name)
        } else {
            val privateContact = privateContacts.firstOrNull { it.doesHavePhoneNumber(number) }
            if (privateContact == null) {
                names.add(name)
            } else {
                names.add(privateContact.name)
            }
        }
    }
    return names
}

fun Context.getPhoneNumberFromAddressId(canonicalAddressId: Int): String {
    val uri = Uri.withAppendedPath(MmsSms.CONTENT_URI, "canonical-addresses")
    val projection = arrayOf(
        Mms.Addr.ADDRESS
    )

    val selection = "${Mms._ID} = ?"
    val selectionArgs = arrayOf(canonicalAddressId.toString())
    try {
        val cursor = contentResolver.query(uri, projection, selection, selectionArgs, null)
        cursor?.use {
            if (cursor.moveToFirst()) {
                return cursor.getStringValue(Mms.Addr.ADDRESS)
            }
        }
    } catch (e: Exception) {
        showErrorToast(e)
    }
    return ""
}

fun Context.getSuggestedContacts(
    privateContacts: ArrayList<SimpleContact>,
): ArrayList<SimpleContact> {
    val contacts = ArrayList<SimpleContact>()
    val uri = Sms.CONTENT_URI
    val projection = arrayOf(
        Sms.ADDRESS
    )

    val sortOrder = "${Sms.DATE} DESC LIMIT 50"
    val blockedNumbers = getBlockedNumbers()

    queryCursor(uri, projection, null, null, sortOrder, showErrors = true) { cursor ->
        val senderNumber = cursor.getStringValue(Sms.ADDRESS) ?: return@queryCursor
        val namePhoto = getNameAndPhotoFromPhoneNumber(senderNumber)
        val senderName = namePhoto.name
        val photoUri = namePhoto.photoUri ?: ""
        var company = ""
        var jobPosition = ""
        if (isNumberBlocked(senderNumber, blockedNumbers) && !config.showBlockedNumbers) {
            return@queryCursor
        } else if (namePhoto.name == senderNumber) {
            if (privateContacts.isNotEmpty()) {
                val privateContact = privateContacts.firstOrNull {
                    it.phoneNumbers.first().normalizedNumber == senderNumber
                }
                if (privateContact != null) {
//                    senderName = privateContact.name
//                    photoUri = privateContact.photoUri
                    company = privateContact.company
                    jobPosition = privateContact.jobPosition
                } else {
                    return@queryCursor
                }
            } else {
                return@queryCursor
            }
        } else {
            if (privateContacts.isNotEmpty()) {
                val privateContact =
                    privateContacts.firstOrNull { it.phoneNumbers.first().normalizedNumber == senderNumber }
                if (privateContact != null) {
//                    senderName = privateContact.name
//                    photoUri = privateContact.photoUri
                    company = privateContact.company
                    jobPosition = privateContact.jobPosition
                }
            }
        }

        val phoneNumber = PhoneNumber(senderNumber, 0, "", senderNumber)
        val contact = SimpleContact(
            rawId = 0,
            contactId = 0,
            name = senderName,
            photoUri = photoUri,
            phoneNumbers = arrayListOf(phoneNumber),
            birthdays = ArrayList(),
            anniversaries = ArrayList(),
            company = company,
            jobPosition = jobPosition
        )
        if (!contacts.map { it.phoneNumbers.first().normalizedNumber.trimToComparableNumber() }
                .contains(senderNumber.trimToComparableNumber())) {
            contacts.add(contact)
        }
    }

    return contacts
}

fun Context.getNameAndPhotoFromPhoneNumber(number: String): NamePhoto {
    MessagingCache.namePhoto.get(number)?.let { return it }
    if (!hasPermission(PERMISSION_READ_CONTACTS)) {
        return NamePhoto(number, null)
    }

    val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
    val projection = arrayOf(
        PhoneLookup.DISPLAY_NAME,
        PhoneLookup.PHOTO_URI,
        PhoneLookup._ID
    )

    val result = try {
        val cursor = contentResolver.query(uri, projection, null, null, null)
        cursor.use {
            if (cursor?.moveToFirst() == true) {
                val name = cursor.getStringValue(PhoneLookup.DISPLAY_NAME)
                val photoUri = cursor.getStringValue(PhoneLookup.PHOTO_URI)
                val contactId = cursor.getLongValue(PhoneLookup._ID)
                val (company, title) = getCompanyAndTitleByContactId(contactId)
                NamePhoto(name, photoUri, company ?: "", title ?: "", isContact = true)
            } else {
                NamePhoto(number, null)
            }
        }
    } catch (_: Exception) {
        NamePhoto(number, null)
    }

    MessagingCache.namePhoto.put(number, result)
    return result
}

private fun Context.getCompanyAndTitleByContactId(contactId: Long): Pair<String?, String?> {
    val organizationUri = ContactsContract.Data.CONTENT_URI
    val organizationProjection = arrayOf(
        ContactsContract.CommonDataKinds.Organization.COMPANY,
        ContactsContract.CommonDataKinds.Organization.TITLE
    )

    val organizationSelection = """
        ${ContactsContract.Data.CONTACT_ID} = ? AND 
        ${ContactsContract.Data.MIMETYPE} = ?
    """.trimIndent()

    val organizationSelectionArgs = arrayOf(
        contactId.toString(),
        ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE
    )

    try {
        val cursor = contentResolver.query(
            organizationUri,
            organizationProjection,
            organizationSelection,
            organizationSelectionArgs,
            null
        )
        cursor.use {
            if (cursor?.moveToFirst() == true) {
                val company = cursor.getStringValue(ContactsContract.CommonDataKinds.Organization.COMPANY)
                val title = cursor.getStringValue(ContactsContract.CommonDataKinds.Organization.TITLE)
                return Pair(
                    if (company.isNullOrEmpty()) null else company,
                    if (title.isNullOrEmpty()) null else title
                )
            }
        }
    } catch (_: Exception) {
    }

    return Pair(null, null)
}

fun Context.insertNewSMS(
    address: String,
    subject: String,
    body: String,
    date: Long,
    dateSent: Long,
    read: Int,
    threadId: Long,
    type: Int,
    subscriptionId: Int,
): Long {
    val uri = Sms.CONTENT_URI
    val contentValues = ContentValues().apply {
        put(Sms.ADDRESS, address)
        put(Sms.SUBJECT, subject)
        put(Sms.BODY, body)
        put(Sms.DATE, date)
        put(Sms.DATE_SENT, dateSent)
        put(Sms.READ, read)
        put(Sms.THREAD_ID, threadId)
        put(Sms.TYPE, type)
        put(Sms.SUBSCRIPTION_ID, subscriptionId)
    }

    return try {
        val newUri = contentResolver.insert(uri, contentValues)
        newUri?.lastPathSegment?.toLong() ?: 0L
    } catch (_: Exception) {
        0L
    }
}

fun Context.removeAllArchivedConversations(callback: (() -> Unit)? = null) {
    ensureBackgroundThread {
        try {
            for (conversation in conversationsDB.getAllArchived()) {
                deleteConversation(conversation.threadId)
            }
            toast(R.string.archive_emptied_successfully)
            callback?.invoke()
        } catch (_: Exception) {
            toast(com.goodwy.commons.R.string.unknown_error_occurred)
        }
    }
}

fun Context.deleteConversation(threadId: Long) {
    var uri = Sms.CONTENT_URI
    val selection = "${Sms.THREAD_ID} = ?"
    val selectionArgs = arrayOf(threadId.toString())
    try {
        contentResolver.delete(uri, selection, selectionArgs)
    } catch (e: Exception) {
        showErrorToast(e)
    }

    uri = Mms.CONTENT_URI
    try {
        contentResolver.delete(uri, selection, selectionArgs)
    } catch (e: Exception) {
        e.printStackTrace()
    }

    conversationsDB.deleteThreadId(threadId)
    messagesDB.deleteThreadMessages(threadId)
    MessagingCache.participantsCache.remove(threadId)

    if (config.customNotifications.contains(threadId.toString())) {
        config.removeCustomNotificationsByThreadId(threadId)
        notificationManager.deleteNotificationChannel(getCustomNotificationChannelId(threadId))
    }
    if (shortcutHelper.getShortcut(threadId) != null) {
        shortcutHelper.removeShortcutForThread(threadId)
    }
}

fun Context.checkAndDeleteOldRecycleBinMessages(callback: (() -> Unit)? = null) {
    if (
        config.useRecycleBin
        && config.lastRecycleBinCheck < System.currentTimeMillis() - DAY_SECONDS * 1000
    ) {
        config.lastRecycleBinCheck = System.currentTimeMillis()
        ensureBackgroundThread {
            try {
                messagesDB.getOldRecycleBinMessages(
                    timestamp = System.currentTimeMillis() - MONTH_SECONDS * 1000L
                ).forEach { message ->
                    deleteMessage(message.id, message.isMMS)
                }
                callback?.invoke()
            } catch (_: Exception) {
            }
        }
    }
}

fun Context.emptyMessagesRecycleBin() {
    val messages = messagesDB.getAllRecycleBinMessages()
    for (message in messages) {
        deleteMessage(message.id, message.isMMS)

        if (shortcutHelper.getShortcut(message.threadId) != null) {
            shortcutHelper.removeShortcutForThread(message.threadId)
        }
    }
}

fun Context.emptyMessagesRecycleBinForConversation(threadId: Long) {
    val messages = messagesDB.getThreadMessagesFromRecycleBin(threadId)
    for (message in messages) {
        deleteMessage(message.id, message.isMMS)
    }

    if (shortcutHelper.getShortcut(threadId) != null) {
        shortcutHelper.removeShortcutForThread(threadId)
    }
}

fun Context.restoreAllMessagesFromRecycleBinForConversation(threadId: Long) {
    messagesDB.deleteThreadMessagesFromRecycleBin(threadId)
}

fun Context.moveMessageToRecycleBin(id: Long) {
    try {
        messagesDB.insertRecycleBinEntry(RecycleBinMessage(id, System.currentTimeMillis()))
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun Context.restoreMessageFromRecycleBin(id: Long) {
    try {
        messagesDB.deleteFromRecycleBin(id)
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun Context.updateConversationArchivedStatus(threadId: Long, archived: Boolean) {
    val uri = Threads.CONTENT_URI
    val values = ContentValues().apply {
        put(Threads.ARCHIVED, archived)
    }
    val selection = "${Threads._ID} = ?"
    val selectionArgs = arrayOf(threadId.toString())
    try {
        contentResolver.update(uri, values, selection, selectionArgs)
    } catch (sqliteException: SQLiteException) {
        if (
            sqliteException.message?.contains("no such column: archived") == true
            && config.isArchiveAvailable
        ) {
            config.isArchiveAvailable = false
            return
        } else {
            throw sqliteException
        }
    }
    if (archived) {
        conversationsDB.moveToArchive(threadId)
    } else {
        conversationsDB.unarchive(threadId)
    }
}

fun Context.deleteMessage(id: Long, isMMS: Boolean) {
    val uri = if (isMMS) Mms.CONTENT_URI else Sms.CONTENT_URI
    val selection = "${Sms._ID} = ?"
    val selectionArgs = arrayOf(id.toString())
    try {
        contentResolver.delete(uri, selection, selectionArgs)
        messagesDB.delete(id)
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun Context.deleteScheduledMessage(messageId: Long) {
    try {
        messagesDB.delete(messageId)
    } catch (e: Exception) {
        showErrorToast(e)
    }
}

fun Context.markMessageRead(id: Long, isMMS: Boolean) {
    val uri = if (isMMS) Mms.CONTENT_URI else Sms.CONTENT_URI
    val contentValues = ContentValues().apply {
        put(Sms.READ, 1)
        put(Sms.SEEN, 1)
    }
    val selection = "${Sms._ID} = ?"
    val selectionArgs = arrayOf(id.toString())
    contentResolver.update(uri, contentValues, selection, selectionArgs)
    messagesDB.markRead(id)
}

fun Context.getUnreadMMSCountFromSystem(threadId: Long): Int {
    return try {
        val cursor = contentResolver.query(
            Mms.CONTENT_URI,
            arrayOf("COUNT(*)"),
            "${Mms.THREAD_ID} = ? AND ${Mms.READ} = 0",
            arrayOf(threadId.toString()),
            null
        )
        cursor?.use {
            if (it.moveToFirst()) it.getInt(0) else 0
        } ?: 0
    } catch (e: Exception) {
        0
    }
}

fun Context.markThreadMessagesRead(threadId: Long) {
    messagesDB.markThreadRead(threadId)
    conversationsDB.markRead(threadId)

    val id = threadId.toString()

    val smsValues = ContentValues().apply {
        put(Sms.READ, 1)
        put(Sms.SEEN, 1)
    }
    val smsSelection = "${Sms.THREAD_ID}=? AND ${Sms.TYPE}=?"
    val smsArgs = arrayOf(id, Sms.MESSAGE_TYPE_INBOX.toString())
    contentResolver.update(Sms.CONTENT_URI, smsValues, smsSelection, smsArgs)

    val mmsValues = ContentValues().apply {
        put(Mms.READ, 1)
        put(Mms.SEEN, 1)
    }
    val mmsSelection = "${Mms.THREAD_ID}=? AND ${Mms.MESSAGE_BOX}=?"
    val mmsArgs = arrayOf(id, Mms.MESSAGE_BOX_INBOX.toString())
    contentResolver.update(Mms.CONTENT_URI, mmsValues, mmsSelection, mmsArgs)
}

fun Context.markThreadMessagesUnread(threadId: Long) {
    conversationsDB.markUnread(threadId)

    val id = threadId.toString()

    val smsValues = ContentValues().apply {
        put(Sms.READ, 0)
        put(Sms.SEEN, 0)
    }
    val smsSelection = "${Sms.THREAD_ID}=? AND ${Sms.TYPE}=?"
    val smsArgs = arrayOf(id, Sms.MESSAGE_TYPE_INBOX.toString())
    contentResolver.update(Sms.CONTENT_URI, smsValues, smsSelection, smsArgs)

    val mmsValues = ContentValues().apply {
        put(Mms.READ, 0)
        put(Mms.SEEN, 0)
    }
    val mmsSelection = "${Mms.THREAD_ID}=? AND ${Mms.MESSAGE_BOX}=?"
    val mmsArgs = arrayOf(id, Mms.MESSAGE_BOX_INBOX.toString())
    contentResolver.update(Mms.CONTENT_URI, mmsValues, mmsSelection, mmsArgs)
}

//If you need to mark a conversation as unread, simply mark the last message as unread
fun Context.markLastMessageUnread(threadId: Long) {
    conversationsDB.markUnread(threadId)

    val id = threadId.toString()

    // First, we try to find the latest SMS.
    val smsCursor = contentResolver.query(
        Sms.CONTENT_URI,
        arrayOf(Sms._ID),
        "${Sms.THREAD_ID}=? AND ${Sms.TYPE}=?",
        arrayOf(id, Sms.MESSAGE_TYPE_INBOX.toString()),
        "${Sms.DATE} DESC LIMIT 1"
    )

    smsCursor?.use { cursor ->
        if (cursor.moveToFirst()) {
            val smsId = cursor.getLong(cursor.getColumnIndexOrThrow(Sms._ID))
            markSingleMessageUnread(smsId, false)
            return
        }
    }

    // If there is no SMS, we look for the last MMS.
    val mmsCursor = contentResolver.query(
        Mms.CONTENT_URI,
        arrayOf(Mms._ID),
        "${Mms.THREAD_ID}=? AND ${Mms.MESSAGE_BOX}=?",
        arrayOf(id, Mms.MESSAGE_BOX_INBOX.toString()),
        "${Mms.DATE} DESC LIMIT 1"
    )

    mmsCursor?.use { cursor ->
        if (cursor.moveToFirst()) {
            val mmsId = cursor.getLong(cursor.getColumnIndexOrThrow(Mms._ID))
            markSingleMessageUnread(mmsId, true)
            return
        }
    }
}

private fun Context.markSingleMessageUnread(messageId: Long, isMms: Boolean) {
    val values = ContentValues().apply {
        if (isMms) {
            put(Mms.READ, 0)
            put(Mms.SEEN, 0)
        } else {
            put(Sms.READ, 0)
            put(Sms.SEEN, 0)
        }
    }

    val uri = if (isMms) {
        Uri.withAppendedPath(Mms.CONTENT_URI, messageId.toString())
    } else {
        Uri.withAppendedPath(Sms.CONTENT_URI, messageId.toString())
    }

    try {
        contentResolver.update(uri, values, null, null)
    } catch (e: Exception) {
        Log.e("MarkUnread", "Error marking message as unread: ${e.message}")
    }
}

@SuppressLint("NewApi")
fun Context.getThreadId(address: String): Long {
    return try {
        Threads.getOrCreateThreadId(this, address)
    } catch (_: Exception) {
        0L
    }
}

@SuppressLint("NewApi")
fun Context.getThreadId(addresses: Set<String>): Long {
    return try {
        Threads.getOrCreateThreadId(this, addresses)
    } catch (_: Exception) {
        0L
    }
}

fun Context.showReceivedMessageNotification(
    messageId: Long,
    address: String,
    senderName: String,
    body: String,
    threadId: Long,
    bitmap: Bitmap?,
    subscriptionId: Int?,
    contact: SimpleContact? = null
) {
    ensureBackgroundThread {
        if (shouldSuppressNotificationForThread(threadId)) {
            return@ensureBackgroundThread
        }
        Handler(Looper.getMainLooper()).post {
            notificationHelper.showMessageNotification(
                messageId = messageId,
                address = address,
                body = body,
                threadId = threadId,
                bitmap = bitmap,
                sender = senderName,
                subscriptionId = subscriptionId,
                contact = contact
            )
        }
    }
}

fun Context.shouldSuppressNotificationForThread(threadId: Long): Boolean {
    return ActiveThreadTracker.isThreadActive(threadId) || isConversationMuted(threadId)
}

fun Context.isConversationMuted(threadId: Long, nowMillis: Long = System.currentTimeMillis()): Boolean {
    return try {
        val mutedUntil = conversationsDB.getMutedUntil(threadId) ?: MuteStatePolicy.NOT_MUTED
        MuteStatePolicy.isMuted(mutedUntil, nowMillis)
    } catch (_: Exception) {
        false
    }
}

fun Context.updateConversationMutedUntil(threadId: Long, mutedUntil: Long) {
    try {
        conversationsDB.updateMutedUntil(threadId, mutedUntil)
    } catch (_: Exception) {
    }
}

fun Context.updateConversationCategory(threadId: Long, category: String) {
    try {
        conversationsDB.updateCategory(threadId, category)
    } catch (_: Exception) {
    }
}

fun Context.setMessageStarred(messageId: Long, isStarred: Boolean) {
    try {
        messagesDB.updateStarred(messageId, isStarred)
    } catch (_: Exception) {
    }
}

fun Context.syncThreadMessagesToRoom(threadId: Long, limit: Int = 1000): List<Message> {
    return try {
        val systemMessages = getMessages(
            threadId = threadId,
            includeScheduledMessages = false,
            limit = limit
        )
        if (systemMessages.isNotEmpty()) {
            messagesDB.insertMessages(*systemMessages.toTypedArray())
        }
        systemMessages
    } catch (_: Exception) {
        emptyList()
    }
}

fun Context.getContactLookupUriFromPhoneNumber(number: String): String? {
    if (number.isBlank() || !hasPermission(PERMISSION_READ_CONTACTS)) return null
    val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
    val projection = arrayOf(PhoneLookup._ID, PhoneLookup.LOOKUP_KEY)
    return try {
        contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLongValue(PhoneLookup._ID)
                val lookupKey = cursor.getStringValue(PhoneLookup.LOOKUP_KEY)
                if (id > 0L && !lookupKey.isNullOrEmpty()) {
                    ContactsContract.Contacts.getLookupUri(id, lookupKey)?.toString()
                } else {
                    null
                }
            } else {
                null
            }
        }
    } catch (_: Exception) {
        null
    }
}

fun Context.getDeviceCountryIso(): String {
    val telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    val networkIso = telephonyManager?.networkCountryIso?.uppercase(Locale.US)?.takeIf { it.length == 2 }
    val simIso = telephonyManager?.simCountryIso?.uppercase(Locale.US)?.takeIf { it.length == 2 }
    val localeIso = Locale.getDefault().country.uppercase(Locale.US).takeIf { it.length == 2 }
    return networkIso ?: simIso ?: localeIso ?: "US"
}

fun Context.formatDisplayPhoneNumber(rawNumber: String): String {
    val countryIso = getDeviceCountryIso()
    return PhoneDisplayPolicy.formatWithFallback(rawNumber, config.formatPhoneNumbers) { canonical ->
        PhoneNumberUtils.formatNumber(canonical, countryIso)
    }
}

fun Context.formatDisplayContactOrNumber(raw: String, isGroup: Boolean = false): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return trimmed
    if (isGroup) {
        val parts = trimmed.split(", ").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size > 1) {
            val formattedParts = parts.map { formatDisplayContactOrNumber(it) }
            val separator = if (config.displayLastNameFirst && formattedParts.any { it.contains(',') }) "; " else ", "
            return formattedParts.joinToString(separator)
        }
    }
    return if (PhoneDisplayPolicy.shouldFormatPhoneNumber(trimmed)) {
        formatDisplayPhoneNumber(trimmed)
    } else {
        ContactNameFormatter.formatDisplayName(trimmed, config.displayLastNameFirst)
    }
}

fun Context.formatConversationDisplayTitle(conversation: Conversation): String {
    if (conversation.usesCustomTitle) return conversation.title
    if (!conversation.isGroupConversation) {
        return formatDisplayContactOrNumber(conversation.title)
    }
    val parts = conversation.title.split(", ").map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.isEmpty()) return conversation.title
    val formattedParts = parts.map { formatDisplayContactOrNumber(it) }
    val separator = if (config.displayLastNameFirst && formattedParts.any { it.contains(',') }) "; " else ", "
    return formattedParts.joinToString(separator)
}

fun Context.getNameFromAddress(address: String, privateCursor: Cursor?): String {
    var sender = getNameAndPhotoFromPhoneNumber(address).name
    if (address == sender) {
        val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
        sender = privateContacts.firstOrNull { it.doesHavePhoneNumber(address) }?.name ?: address
    }
    return sender
}

fun Context.getNamePhotoFromAddress(address: String, privateCursor: Cursor?): NamePhoto {
    var sender = getNameAndPhotoFromPhoneNumber(address)
    if (address == sender.name) {
        val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
        val contact = privateContacts.firstOrNull { it.doesHavePhoneNumber(address) }
        sender = NamePhoto(contact?.name ?: address, contact?.photoUri, contact?.company ?: "", contact?.jobPosition ?: "")
    }
    return sender
}

fun Context.getContactFromAddress(address: String, callback: ((contact: SimpleContact?) -> Unit)) {
    val privateCursor = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
    SimpleContactsHelper(this).getAvailableContacts(false) {
        var contact = it.firstOrNull { it.doesHavePhoneNumber(address) }
        if (contact == null) {
            val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
            val privateContact = privateContacts.firstOrNull { it.doesHavePhoneNumber(address) }
            contact = privateContact
        }
        if (contact == null) {
            contact = it.firstOrNull { it.phoneNumbers.map { it.value }.any { it == address } }
        }
        callback(contact)
    }
}

fun Context.getNotificationBitmap(photoUri: String): Bitmap? {
    val size = resources.getDimension(R.dimen.notification_large_icon_size).toInt()
    if (photoUri.isEmpty()) {
        return null
    }

    val options = RequestOptions()
        .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
        .centerCrop()

    return try {
        Glide.with(this)
            .asBitmap()
            .load(photoUri)
            .apply(options)
            .apply(RequestOptions.circleCropTransform())
            .into(size, size)
            .get()
    } catch (_: Exception) {
        null
    }
}

fun Context.removeDiacriticsIfNeeded(text: String): String {
    return if (config.useSimpleCharacters) text.normalizeString() else text
}

fun Context.getSmsDraft(threadId: Long): String {
    val draft = try {
        draftsDB.getDraftById(threadId)
    } catch (_: Exception) {
        null
    }

    return draft?.body.orEmpty()
}

fun Context.getAllDrafts(): HashMap<Long, String> {
    val drafts = HashMap<Long, String>()
    try {
        draftsDB.getAll().forEach {
            drafts[it.threadId] = it.body
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }

    return drafts
}

fun Context.saveSmsDraft(body: String, threadId: Long) {
    val draft = Draft(
        threadId = threadId,
        body = body,
        date = System.currentTimeMillis()
    )

    try {
        draftsDB.insertOrUpdate(draft)
    } catch (e: Exception) {
        e.printStackTrace()
        showErrorToast(e)
    }
}

fun Context.deleteSmsDraft(threadId: Long) {
    try {
        draftsDB.delete(threadId)
    } catch (e: Exception) {
        e.printStackTrace()
        showErrorToast(e)
    }
}

fun Context.updateLastConversationMessage(threadId: Long) {
    updateLastConversationMessage(setOf(threadId))
}

fun Context.updateLastConversationMessage(threadIds: Iterable<Long>) {
    // update the date and the snippet of the threads, by triggering the
    // following Android code (which runs even if no messages are deleted):
    // https://android.googlesource.com/platform/packages/providers/TelephonyProvider/+/android14-release/src/com/android/providers/telephony/MmsSmsProvider.java#1409
    val uri = Threads.CONTENT_URI
    val selection =
        "1 = 0" // always-false condition, because we don't actually want to delete any messages
    try {
        contentResolver.delete(uri, selection, null)
        for (threadId in threadIds) {
            val newConversation = getConversations(threadId)[0]
            insertOrUpdateConversation(newConversation)
        }
    } catch (_: Exception) {
    }
}

fun Context.getFileSizeFromUri(uri: Uri): Long {
    val assetFileDescriptor = try {
        contentResolver.openAssetFileDescriptor(uri, "r")
    } catch (_: FileNotFoundException) {
        null
    }

    // uses ParcelFileDescriptor#getStatSize underneath if failed
    val length = assetFileDescriptor?.use { it.length } ?: FILE_SIZE_NONE
    if (length != -1L) {
        return length
    }

    // if "content://" uri scheme, try contentResolver table
    if (uri.scheme.equals(ContentResolver.SCHEME_CONTENT)) {
        return contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                // maybe shouldn't trust ContentResolver for size:
                // https://stackoverflow.com/questions/48302972/content-resolver-returns-wrong-size
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex == -1) {
                    return@use FILE_SIZE_NONE
                }
                cursor.moveToFirst()
                return try {
                    cursor.getLong(sizeIndex)
                } catch (_: Throwable) {
                    FILE_SIZE_NONE
                }
            } ?: FILE_SIZE_NONE
    } else {
        return FILE_SIZE_NONE
    }
}

// fix a glitch at enabling Release version minifying from 5.12.3
// reset messages in 5.14.3 again, as PhoneNumber is no longer minified
// reset messages in 5.19.1 again, as SimpleContact is no longer minified
fun Context.clearAllMessagesIfNeeded(callback: () -> Unit) {
    if (!config.wasDbCleared) {
        ensureBackgroundThread {
            messagesDB.deleteAll()
            config.wasDbCleared = true
            Handler(Looper.getMainLooper()).post(callback)
        }
    } else {
        callback()
    }
}

fun Context.subscriptionManagerCompat(): SubscriptionManager {
    return getSystemService(SubscriptionManager::class.java)
}

fun Context.insertOrUpdateConversation(
    conversation: Conversation,
    cachedConv: Conversation? = conversationsDB.getConversationWithThreadId(conversation.threadId),
) {
    var updatedConv = conversation
    if (cachedConv != null) {
        if (cachedConv.usesCustomTitle) {
            updatedConv = updatedConv.copy(
                title = cachedConv.title,
                usesCustomTitle = true
            )
        }
        updatedConv = updatedConv.copy(
            category = cachedConv.category,
            mutedUntil = cachedConv.mutedUntil
        )
    }
    conversationsDB.insertOrUpdate(updatedConv)
}

fun Context.renameConversation(conversation: Conversation, newTitle: String): Conversation {
    val updatedConv = conversation.copy(title = newTitle, usesCustomTitle = true)
    try {
        conversationsDB.insertOrUpdate(updatedConv)
        ensureBackgroundThread {
            shortcutHelper.createOrUpdateShortcut(updatedConv)
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
    return updatedConv
}

fun Context.createTemporaryThread(
    message: Message,
    threadId: Long = generateRandomId(),
    cachedConv: Conversation?,
) {
    val simpleContactHelper = SimpleContactsHelper(this)
    val privateCursor = getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
    simpleContactHelper.getAvailableContacts(false) { contacts ->
        val addresses = message.participants.getAddresses()
        var photoUri = if (addresses.size == 1) {
            simpleContactHelper.getPhotoUriFromPhoneNumber(addresses.first())
        } else {
            ""
        }

        val title = if (cachedConv != null && cachedConv.usesCustomTitle) {
            cachedConv.title
        } else {
            message.participants.getThreadTitle()
        }

        var contact =
            if (addresses.size == 1) contacts.firstOrNull { it.doesHavePhoneNumber(addresses.first()) }
            else null
        if (contact == null && addresses.size == 1) {
            val privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
            contact = privateContacts.firstOrNull { it.doesHavePhoneNumber(addresses.first()) }

            if (contact == null) {
                contact = contacts.firstOrNull { it.phoneNumbers.map { it.value }.any { it == addresses.first() } }
            }
        }
        if (photoUri == "" && contact != null) photoUri = contact.photoUri

        val isABusinessContact =
            if (addresses.size == 1) contact?.isABusinessContact() ?: isShortCodeWithLetters(addresses.first())
            else false

        val conversation = Conversation(
            threadId = threadId,
            snippet = message.body,
            date = message.date,
            read = true,
            title = title,
            photoUri = photoUri,
            isGroupConversation = addresses.size > 1,
            phoneNumber = addresses.first(),
            isScheduled = true,
            usesCustomTitle = cachedConv?.usesCustomTitle == true,
            isArchived = false,
            unreadCount = 0,
            isCompany = isABusinessContact,
            isBlocked = false
        )
        try {
            conversationsDB.insertOrUpdate(conversation)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

fun Context.updateScheduledMessagesThreadId(messages: List<Message>, newThreadId: Long) {
    val scheduledMessages = messages.map { it.copy(threadId = newThreadId) }.toTypedArray()
    messagesDB.insertMessages(*scheduledMessages)
}

fun Context.clearExpiredScheduledMessages(threadId: Long, messagesToDelete: List<Message>? = null) {
    val messages = messagesToDelete ?: messagesDB.getScheduledThreadMessages(threadId)
    val cutoff = System.currentTimeMillis() - 1.minutes.inWholeMilliseconds

    try {
        messages.filter { it.isScheduled && it.millis() < cutoff }.forEach { msg ->
            messagesDB.delete(msg.id)
        }
        if (messages.filterNot { it.isScheduled && it.millis() < cutoff }.isEmpty()) {
            // delete empty temporary thread
            val conversation = conversationsDB.getConversationWithThreadId(threadId)
            if (conversation != null && conversation.isScheduled) {
                conversationsDB.deleteThreadId(threadId)
            }
        }
    } catch (e: Exception) {
        e.printStackTrace()
        return
    }
}

fun Context.rescheduleAllScheduledMessages() {
    val scheduledMessages = try {
        messagesDB.getAllScheduledMessages()
    } catch (_: Exception) {
        return
    }

    scheduledMessages.forEach { message ->
        runCatching { scheduleMessage(message) }
    }
}

fun Context.getDefaultKeyboardHeight(): Int {
    return resources.getDimensionPixelSize(R.dimen.default_keyboard_height)
}

fun Context.shouldUnarchive(): Boolean {
    return config.isArchiveAvailable && !config.keepConversationsArchived
}

fun Context.copyToUri(src: Uri, dst: Uri) {
    contentResolver.openInputStream(src)?.use { input ->
        contentResolver.openOutputStream(dst, "rwt")?.use { out ->
            input.copyTo(out)
        }
    }
}

//Goodwy
@SuppressLint("MissingPermission")
fun Context.areMultipleSIMsAvailable(): Boolean {
    return try {
        telecomManager.callCapablePhoneAccounts.size > 1
    } catch (_: Exception) {
        false
    }
}

@SuppressLint("UseCompatLoadingForDrawables")
fun Context.getPackageDrawable(packageName: String): Drawable {
    return resources.getDrawable(
        when (packageName) {
            TELEGRAM_PACKAGE -> R.drawable.ic_telegram_vector
            SIGNAL_PACKAGE -> R.drawable.ic_signal_vector
            WHATSAPP_PACKAGE -> R.drawable.ic_whatsapp_vector
            VIBER_PACKAGE -> R.drawable.ic_viber_vector
            else -> R.drawable.ic_threema_vector
        }, theme
    )
}

fun Context.getTextSizeMessage() = when (config.fontSizeMessage) {
    FONT_SIZE_SMALL -> resources.getDimension(com.goodwy.commons.R.dimen.normal_text_size)
    FONT_SIZE_MEDIUM -> resources.getDimension(com.goodwy.commons.R.dimen.bigger_text_size)
    FONT_SIZE_LARGE -> resources.getDimension(com.goodwy.commons.R.dimen.big_text_size)
    else -> resources.getDimension(com.goodwy.commons.R.dimen.extra_big_text_size)
}
