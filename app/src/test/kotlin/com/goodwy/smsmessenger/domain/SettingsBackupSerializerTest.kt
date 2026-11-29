package com.goodwy.smsmessenger.domain

import com.goodwy.smsmessenger.domain.SettingsBackupSerializer.BackupPreferences
import com.goodwy.smsmessenger.domain.SettingsBackupSerializer.SettingsBackupPayload
import com.goodwy.smsmessenger.domain.SettingsBackupSerializer.ThreadOverrideBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsBackupSerializerTest {

    @Test
    fun roundTripPreservesPreferencesAndThreadOverrides() {
        val original = SettingsBackupPayload(
            schemaVersion = SettingsBackupSerializer.CURRENT_SCHEMA_VERSION,
            exportedAtMillis = 1_700_000_000_000L,
            preferences = BackupPreferences(
                showCharacterCounter = true,
                sendOnEnter = true,
                undoSendDelaySeconds = 8,
                showGroupSenderNames = false,
                formatPhoneNumbers = true,
                displayLastNameFirst = true,
                returnToInboxFromNotification = false,
                blockedKeywords = listOf("promo", "winner"),
                pinnedConversations = listOf("12", "44")
            ),
            threadOverrides = listOf(
                ThreadOverrideBackup(
                    threadId = 12L,
                    phoneNumber = "+1 555-123-4567",
                    category = InboxCategory.OTP.storageKey,
                    mutedUntil = MuteStatePolicy.MUTED_FOREVER
                ),
                ThreadOverrideBackup(
                    threadId = 44L,
                    phoneNumber = "555-987-6543",
                    category = InboxCategory.PERSONAL.storageKey,
                    mutedUntil = 1_800_000_000_000L
                )
            )
        )

        val encoded = SettingsBackupSerializer.encode(original)
        val decoded = SettingsBackupSerializer.decodeAndValidate(encoded).getOrThrow()

        assertEquals(original, decoded)
    }

    @Test
    fun toleratesUnknownJsonFieldsFromFutureMinorRevisions() {
        val raw = """
            {
              "schemaVersion": 1,
              "exportedAtMillis": 12345,
              "futureTopLevelKey": "ignored",
              "preferences": {
                "displayLastNameFirst": true,
                "unknownFutureToggle": true
              },
              "threadOverrides": []
            }
        """.trimIndent()

        val decoded = SettingsBackupSerializer.decodeAndValidate(raw).getOrThrow()
        assertTrue(decoded.preferences.displayLastNameFirst)
    }

    @Test
    fun rejectsEmptyMalformedAndUnsupportedSchemaVersion() {
        assertTrue(SettingsBackupSerializer.decodeAndValidate("").isFailure)
        assertTrue(SettingsBackupSerializer.decodeAndValidate("   ").isFailure)
        assertTrue(SettingsBackupSerializer.decodeAndValidate("{not valid json").isFailure)

        val futureSchema = """{"schemaVersion": 99, "preferences": {}}"""
        assertTrue(SettingsBackupSerializer.decodeAndValidate(futureSchema).isFailure)

        val zeroSchema = """{"schemaVersion": 0, "preferences": {}}"""
        assertTrue(SettingsBackupSerializer.decodeAndValidate(zeroSchema).isFailure)
    }

    @Test
    fun sanitizesOutOfRangeEnumsAndInvalidThreadOverrides() {
        val raw = """
            {
              "schemaVersion": 1,
              "preferences": {
                "bubbleStyle": 99,
                "lockScreenVisibilitySetting": -3,
                "undoSendDelaySeconds": 42,
                "mmsFileSizeLimit": 10,
                "blockedKeywords": [" spam ", "", "spam"],
                "pinnedConversations": ["123", "not-a-number", "123"]
              },
              "threadOverrides": [
                {"threadId": 1, "phoneNumber": "5551234567", "category": "invalid_cat", "mutedUntil": -5},
                {"threadId": 2, "phoneNumber": " 5557654321 ", "category": "otp", "mutedUntil": -1},
                {"threadId": 3, "phoneNumber": "5550001111", "category": "all", "mutedUntil": 0}
              ]
            }
        """.trimIndent()

        val decoded = SettingsBackupSerializer.decodeAndValidate(raw).getOrThrow()
        assertEquals(3, decoded.preferences.bubbleStyle)
        assertEquals(1, decoded.preferences.lockScreenVisibilitySetting)
        assertEquals(5, decoded.preferences.undoSendDelaySeconds)
        assertEquals(614_400L, decoded.preferences.mmsFileSizeLimit)
        assertEquals(listOf("spam"), decoded.preferences.blockedKeywords)
        assertEquals(listOf("123"), decoded.preferences.pinnedConversations)

        // Entry 1 (invalid category + invalid mute) and Entry 3 (ALL + 0) should be dropped
        assertEquals(1, decoded.threadOverrides.size)
        val kept = decoded.threadOverrides.first()
        assertEquals(2L, kept.threadId)
        assertEquals("5557654321", kept.phoneNumber)
        assertEquals(InboxCategory.OTP.storageKey, kept.category)
        assertEquals(MuteStatePolicy.MUTED_FOREVER, kept.mutedUntil)
    }

    @Test
    fun matchThreadOverrideMatchesByThreadIdOrNormalizedPhoneFallback() {
        val knownIds = setOf(10L, 20L)
        val phoneMap = mapOf(
            PhoneDisplayPolicy.comparisonKey("+1 (555) 222-3333") to 20L
        )

        // Exact threadId match wins
        val exact = ThreadOverrideBackup(threadId = 10L, phoneNumber = "5559998888", category = "personal")
        assertEquals(10L, SettingsBackupSerializer.matchThreadOverride(exact, knownIds, phoneMap))

        // Different device threadId falls back to normalized phone number match
        val crossDevice = ThreadOverrideBackup(threadId = 999L, phoneNumber = "555-222-3333", category = "otp")
        assertEquals(20L, SettingsBackupSerializer.matchThreadOverride(crossDevice, knownIds, phoneMap))

        // Unmatched returns null
        val unknown = ThreadOverrideBackup(threadId = 888L, phoneNumber = "555-000-9999", category = "otp")
        assertNull(SettingsBackupSerializer.matchThreadOverride(unknown, knownIds, phoneMap))
    }
}
