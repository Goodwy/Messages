package com.goodwy.smsmessenger.helpers

import android.content.Context
import android.net.Uri
import com.goodwy.smsmessenger.domain.MuteStatePolicy
import com.goodwy.smsmessenger.domain.PhoneDisplayPolicy
import com.goodwy.smsmessenger.domain.SettingsBackupSerializer
import com.goodwy.smsmessenger.domain.SettingsBackupSerializer.BackupPreferences
import com.goodwy.smsmessenger.domain.SettingsBackupSerializer.SettingsBackupPayload
import com.goodwy.smsmessenger.domain.SettingsBackupSerializer.ThreadOverrideBackup
import com.goodwy.smsmessenger.extensions.config
import com.goodwy.smsmessenger.extensions.conversationsDB

/**
 * Android SAF bridge for local offline JSON settings backup and restore (Issue #87).
 * Delegates all serialization and schema validation to pure-JVM [SettingsBackupSerializer].
 */
object SettingsBackupHelper {

    fun buildPayload(context: Context): SettingsBackupPayload {
        val cfg = context.config
        val preferences = BackupPreferences(
            showCharacterCounter = cfg.showCharacterCounter,
            useSimpleCharacters = cfg.useSimpleCharacters,
            sendOnEnter = cfg.sendOnEnter,
            enableDeliveryReports = cfg.enableDeliveryReports,
            sendLongMessageMMS = cfg.sendLongMessageMMS,
            sendGroupMessageMMS = cfg.sendGroupMessageMMS,
            lockScreenVisibilitySetting = cfg.lockScreenVisibilitySetting,
            mmsFileSizeLimit = cfg.mmsFileSizeLimit,
            useRecycleBin = cfg.useRecycleBin,
            keepConversationsArchived = cfg.keepConversationsArchived,
            bubbleStyle = cfg.bubbleStyle,
            bubbleInvertColor = cfg.bubbleInvertColor,
            bubbleInContactColor = cfg.bubbleInContactColor,
            actionOnMessageClickSetting = cfg.actionOnMessageClickSetting,
            threadTopStyle = cfg.threadTopStyle,
            unreadAtTop = cfg.unreadAtTop,
            unreadIndicatorPosition = cfg.unreadIndicatorPosition,
            showSimSelectionDialog = cfg.showSimSelectionDialog,
            copyNumberAndDelete = cfg.copyNumberAndDelete,
            fontSizeMessage = cfg.fontSizeMessage,
            soundOnOutGoingMessages = cfg.soundOnOutGoingMessages,
            notifyTurnsOnScreen = cfg.notifyTurnsOnScreen,
            showNumberInTitle = cfg.showNumberInTitle,
            swipeRightAction = cfg.swipeRightAction,
            swipeLeftAction = cfg.swipeLeftAction,
            swipeVibration = cfg.swipeVibration,
            swipeRipple = cfg.swipeRipple,
            showInboxCategories = cfg.showInboxCategories,
            showSmartReplies = cfg.showSmartReplies,
            undoSendDelaySeconds = cfg.undoSendDelaySeconds,
            enableReactionBadges = cfg.enableReactionBadges,
            enableOfflineLinkPreviews = cfg.enableOfflineLinkPreviews,
            showGroupSenderNames = cfg.showGroupSenderNames,
            formatPhoneNumbers = cfg.formatPhoneNumbers,
            displayLastNameFirst = cfg.displayLastNameFirst,
            returnToInboxFromNotification = cfg.returnToInboxFromNotification,
            blockedKeywords = cfg.blockedKeywords.toList().sorted(),
            pinnedConversations = cfg.pinnedConversations.toList().sorted()
        )

        val threadOverrides = try {
            context.conversationsDB.getAll().mapNotNull { conv ->
                val hasCategory = conv.category.isNotBlank()
                val hasMute = conv.mutedUntil != MuteStatePolicy.NOT_MUTED
                if (hasCategory || hasMute) {
                    ThreadOverrideBackup(
                        threadId = conv.threadId,
                        phoneNumber = conv.phoneNumber,
                        category = conv.category,
                        mutedUntil = conv.mutedUntil
                    )
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            emptyList()
        }

        return SettingsBackupPayload(
            schemaVersion = SettingsBackupSerializer.CURRENT_SCHEMA_VERSION,
            exportedAtMillis = System.currentTimeMillis(),
            preferences = preferences,
            threadOverrides = threadOverrides
        )
    }

    fun applyPayload(context: Context, payload: SettingsBackupPayload): Int {
        val cfg = context.config
        val p = payload.preferences

        cfg.showCharacterCounter = p.showCharacterCounter
        cfg.useSimpleCharacters = p.useSimpleCharacters
        cfg.sendOnEnter = p.sendOnEnter
        cfg.enableDeliveryReports = p.enableDeliveryReports
        cfg.sendLongMessageMMS = p.sendLongMessageMMS
        cfg.sendGroupMessageMMS = p.sendGroupMessageMMS
        cfg.lockScreenVisibilitySetting = p.lockScreenVisibilitySetting
        cfg.mmsFileSizeLimit = p.mmsFileSizeLimit
        cfg.useRecycleBin = p.useRecycleBin
        cfg.keepConversationsArchived = p.keepConversationsArchived
        cfg.bubbleStyle = p.bubbleStyle
        cfg.bubbleInvertColor = p.bubbleInvertColor
        cfg.bubbleInContactColor = p.bubbleInContactColor
        cfg.actionOnMessageClickSetting = p.actionOnMessageClickSetting
        cfg.threadTopStyle = p.threadTopStyle
        cfg.unreadAtTop = p.unreadAtTop
        cfg.unreadIndicatorPosition = p.unreadIndicatorPosition
        cfg.showSimSelectionDialog = p.showSimSelectionDialog
        cfg.copyNumberAndDelete = p.copyNumberAndDelete
        cfg.fontSizeMessage = p.fontSizeMessage
        cfg.soundOnOutGoingMessages = p.soundOnOutGoingMessages
        cfg.notifyTurnsOnScreen = p.notifyTurnsOnScreen
        cfg.showNumberInTitle = p.showNumberInTitle
        cfg.swipeRightAction = p.swipeRightAction
        cfg.swipeLeftAction = p.swipeLeftAction
        cfg.swipeVibration = p.swipeVibration
        cfg.swipeRipple = p.swipeRipple
        cfg.showInboxCategories = p.showInboxCategories
        cfg.showSmartReplies = p.showSmartReplies
        cfg.undoSendDelaySeconds = p.undoSendDelaySeconds
        cfg.enableReactionBadges = p.enableReactionBadges
        cfg.enableOfflineLinkPreviews = p.enableOfflineLinkPreviews
        cfg.showGroupSenderNames = p.showGroupSenderNames
        cfg.formatPhoneNumbers = p.formatPhoneNumbers
        cfg.displayLastNameFirst = p.displayLastNameFirst
        cfg.returnToInboxFromNotification = p.returnToInboxFromNotification
        cfg.blockedKeywords = p.blockedKeywords.toHashSet()
        cfg.pinnedConversations = p.pinnedConversations.toHashSet()

        var appliedOverrides = 0
        if (payload.threadOverrides.isNotEmpty()) {
            try {
                val localConversations = context.conversationsDB.getAll()
                val knownThreadIds = localConversations.map { it.threadId }.toSet()
                val phoneKeyToThreadId = HashMap<String, Long>(localConversations.size)
                localConversations.forEach { conv ->
                    val key = PhoneDisplayPolicy.comparisonKey(conv.phoneNumber)
                    if (key.isNotEmpty() && !phoneKeyToThreadId.containsKey(key)) {
                        phoneKeyToThreadId[key] = conv.threadId
                    }
                }

                payload.threadOverrides.forEach { override ->
                    val matchedThreadId = SettingsBackupSerializer.matchThreadOverride(
                        override = override,
                        knownThreadIds = knownThreadIds,
                        phoneKeyToThreadId = phoneKeyToThreadId
                    )
                    if (matchedThreadId != null) {
                        context.conversationsDB.updateCategory(matchedThreadId, override.category)
                        context.conversationsDB.updateMutedUntil(matchedThreadId, override.mutedUntil)
                        appliedOverrides++
                    }
                }
            } catch (_: Exception) {
            }
        }

        cfg.needRestart = true
        refreshConversations()
        return appliedOverrides
    }

    fun exportToUri(context: Context, uri: Uri): Result<Unit> {
        return try {
            val payload = buildPayload(context)
            val jsonText = SettingsBackupSerializer.encode(payload)
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(jsonText.toByteArray(Charsets.UTF_8))
                stream.flush()
            } ?: return Result.failure(IllegalStateException("Unable to open output stream"))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun importFromUri(context: Context, uri: Uri): Result<Int> {
        return try {
            val rawJson = context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            } ?: return Result.failure(IllegalStateException("Unable to open input stream"))

            val parsedResult = SettingsBackupSerializer.decodeAndValidate(rawJson)
            parsedResult.map { payload ->
                applyPayload(context, payload)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
