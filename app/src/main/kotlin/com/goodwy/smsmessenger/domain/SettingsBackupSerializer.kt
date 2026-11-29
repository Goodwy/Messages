package com.goodwy.smsmessenger.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Pure-JVM, R8-safe (kotlinx.serialization compile-time serializers, no reflection)
 * local JSON settings backup & restore codec (Issue #87).
 * Includes allowlisted app preferences plus per-thread category overrides and mute schedules.
 */
object SettingsBackupSerializer {

    const val CURRENT_SCHEMA_VERSION = 1

    private val VALID_UNDO_DELAYS = setOf(0, 3, 5, 8)
    private val VALID_BUBBLE_STYLES = 0..3
    private val VALID_LOCK_SCREEN_VISIBILITY = 1..3
    private val VALID_ACTION_ON_CLICK = 1..4
    private val VALID_THREAD_TOP_STYLE = 1..2
    private val VALID_UNREAD_INDICATOR_POSITION = 1..2
    private val VALID_SWIPE_ACTIONS = 0..10
    private val VALID_FONT_SIZE_MESSAGE = 0..4

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        isLenient = false
    }

    @Serializable
    data class SettingsBackupPayload(
        val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
        val exportedAtMillis: Long = 0L,
        val preferences: BackupPreferences = BackupPreferences(),
        val threadOverrides: List<ThreadOverrideBackup> = emptyList()
    )

    @Serializable
    data class BackupPreferences(
        val showCharacterCounter: Boolean = false,
        val useSimpleCharacters: Boolean = false,
        val sendOnEnter: Boolean = false,
        val enableDeliveryReports: Boolean = false,
        val sendLongMessageMMS: Boolean = false,
        val sendGroupMessageMMS: Boolean = false,
        val lockScreenVisibilitySetting: Int = 1,
        val mmsFileSizeLimit: Long = 614_400L,
        val useRecycleBin: Boolean = true,
        val keepConversationsArchived: Boolean = false,
        val bubbleStyle: Int = 1,
        val bubbleInvertColor: Boolean = false,
        val bubbleInContactColor: Boolean = false,
        val actionOnMessageClickSetting: Int = 3,
        val threadTopStyle: Int = 2,
        val unreadAtTop: Boolean = false,
        val unreadIndicatorPosition: Int = 2,
        val showSimSelectionDialog: Boolean = false,
        val copyNumberAndDelete: Boolean = false,
        val fontSizeMessage: Int = 1,
        val soundOnOutGoingMessages: Boolean = false,
        val notifyTurnsOnScreen: Boolean = false,
        val showNumberInTitle: Boolean = true,
        val swipeRightAction: Int = 1,
        val swipeLeftAction: Int = 2,
        val swipeVibration: Boolean = true,
        val swipeRipple: Boolean = false,
        val showInboxCategories: Boolean = true,
        val showSmartReplies: Boolean = true,
        val undoSendDelaySeconds: Int = 5,
        val enableReactionBadges: Boolean = true,
        val enableOfflineLinkPreviews: Boolean = false,
        val showGroupSenderNames: Boolean = true,
        val formatPhoneNumbers: Boolean = true,
        val displayLastNameFirst: Boolean = false,
        val returnToInboxFromNotification: Boolean = true,
        val blockedKeywords: List<String> = emptyList(),
        val pinnedConversations: List<String> = emptyList()
    )

    @Serializable
    data class ThreadOverrideBackup(
        val threadId: Long,
        val phoneNumber: String = "",
        val category: String = "",
        val mutedUntil: Long = 0L
    )

    fun encode(payload: SettingsBackupPayload): String {
        val sanitized = sanitize(payload.copy(schemaVersion = CURRENT_SCHEMA_VERSION))
        return json.encodeToString(SettingsBackupPayload.serializer(), sanitized)
    }

    fun decodeAndValidate(rawJson: String): Result<SettingsBackupPayload> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Backup file is empty"))
        }
        return try {
            val parsed = json.decodeFromString(SettingsBackupPayload.serializer(), trimmed)
            if (parsed.schemaVersion < 1 || parsed.schemaVersion > CURRENT_SCHEMA_VERSION) {
                Result.failure(
                    IllegalArgumentException("Unsupported backup schema version: ${parsed.schemaVersion}")
                )
            } else {
                Result.success(sanitize(parsed))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Resolves a backed-up thread override to a local threadId, matching exact threadId first
     * and falling back to normalized phone number matching for cross-device restores.
     */
    fun matchThreadOverride(
        override: ThreadOverrideBackup,
        knownThreadIds: Set<Long>,
        phoneKeyToThreadId: Map<String, Long>
    ): Long? {
        if (override.threadId > 0L && override.threadId in knownThreadIds) {
            return override.threadId
        }
        val key = PhoneDisplayPolicy.comparisonKey(override.phoneNumber)
        if (key.isNotEmpty()) {
            return phoneKeyToThreadId[key]
        }
        return null
    }

    private fun sanitize(payload: SettingsBackupPayload): SettingsBackupPayload {
        val p = payload.preferences
        val cleanPrefs = p.copy(
            lockScreenVisibilitySetting = p.lockScreenVisibilitySetting.coerceIn(
                VALID_LOCK_SCREEN_VISIBILITY.first,
                VALID_LOCK_SCREEN_VISIBILITY.last
            ),
            mmsFileSizeLimit = if (p.mmsFileSizeLimit == -1L || p.mmsFileSizeLimit >= 102_400L) {
                p.mmsFileSizeLimit
            } else {
                614_400L
            },
            bubbleStyle = p.bubbleStyle.coerceIn(VALID_BUBBLE_STYLES.first, VALID_BUBBLE_STYLES.last),
            actionOnMessageClickSetting = p.actionOnMessageClickSetting.coerceIn(
                VALID_ACTION_ON_CLICK.first,
                VALID_ACTION_ON_CLICK.last
            ),
            threadTopStyle = p.threadTopStyle.coerceIn(
                VALID_THREAD_TOP_STYLE.first,
                VALID_THREAD_TOP_STYLE.last
            ),
            unreadIndicatorPosition = p.unreadIndicatorPosition.coerceIn(
                VALID_UNREAD_INDICATOR_POSITION.first,
                VALID_UNREAD_INDICATOR_POSITION.last
            ),
            fontSizeMessage = p.fontSizeMessage.coerceIn(
                VALID_FONT_SIZE_MESSAGE.first,
                VALID_FONT_SIZE_MESSAGE.last
            ),
            swipeRightAction = p.swipeRightAction.coerceIn(
                VALID_SWIPE_ACTIONS.first,
                VALID_SWIPE_ACTIONS.last
            ),
            swipeLeftAction = p.swipeLeftAction.coerceIn(
                VALID_SWIPE_ACTIONS.first,
                VALID_SWIPE_ACTIONS.last
            ),
            undoSendDelaySeconds = if (p.undoSendDelaySeconds in VALID_UNDO_DELAYS) {
                p.undoSendDelaySeconds
            } else {
                5
            },
            blockedKeywords = p.blockedKeywords
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct(),
            pinnedConversations = p.pinnedConversations
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.all { ch -> ch.isDigit() } }
                .distinct()
        )

        val cleanOverrides = payload.threadOverrides.mapNotNull { entry ->
            val normalizedCategory = sanitizeCategory(entry.category)
            val normalizedMuted = sanitizeMutedUntil(entry.mutedUntil)
            if (normalizedCategory.isEmpty() && normalizedMuted == MuteStatePolicy.NOT_MUTED) {
                null
            } else {
                entry.copy(
                    phoneNumber = entry.phoneNumber.trim(),
                    category = normalizedCategory,
                    mutedUntil = normalizedMuted
                )
            }
        }

        return payload.copy(
            preferences = cleanPrefs,
            threadOverrides = cleanOverrides
        )
    }

    private fun sanitizeCategory(raw: String): String {
        val cat = InboxCategory.fromStorageKey(raw)
        return if (cat != null && cat != InboxCategory.ALL) cat.storageKey else ""
    }

    private fun sanitizeMutedUntil(raw: Long): Long {
        return when {
            raw == MuteStatePolicy.MUTED_FOREVER || raw == -1L -> MuteStatePolicy.MUTED_FOREVER
            raw > 0L -> raw
            else -> MuteStatePolicy.NOT_MUTED
        }
    }
}
