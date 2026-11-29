package com.goodwy.smsmessenger.helpers

import android.content.Context
import com.goodwy.commons.activities.BaseSimpleActivity
import com.goodwy.commons.dialogs.RadioGroupDialog
import com.goodwy.commons.extensions.formatDateOrTime
import com.goodwy.commons.extensions.toast
import com.goodwy.commons.helpers.ensureBackgroundThread
import com.goodwy.commons.models.RadioItem
import com.goodwy.smsmessenger.R
import com.goodwy.smsmessenger.domain.InboxCategory
import com.goodwy.smsmessenger.domain.MuteOption
import com.goodwy.smsmessenger.domain.MuteStatePolicy
import com.goodwy.smsmessenger.extensions.updateConversationCategory
import com.goodwy.smsmessenger.extensions.updateConversationMutedUntil

object ConversationActionHelper {
    private const val CATEGORY_AUTO_ID = 0
    private const val CATEGORY_PERSONAL_ID = 1
    private const val CATEGORY_TRANSACTIONS_ID = 2
    private const val CATEGORY_PROMOTIONS_ID = 3
    private const val CATEGORY_OTP_ID = 4

    private const val MUTE_UNMUTE_ID = 0
    private const val MUTE_1_HOUR_ID = 1
    private const val MUTE_8_HOURS_ID = 2
    private const val MUTE_1_DAY_ID = 3
    private const val MUTE_FOREVER_ID = 4

    fun getCategoryLabel(context: Context, category: InboxCategory): String {
        return when (category) {
            InboxCategory.ALL -> context.getString(R.string.category_all)
            InboxCategory.PERSONAL -> context.getString(R.string.category_personal)
            InboxCategory.TRANSACTIONS -> context.getString(R.string.category_transactions)
            InboxCategory.PROMOTIONS -> context.getString(R.string.category_promotions)
            InboxCategory.OTP -> context.getString(R.string.category_otp)
        }
    }

    fun getManualCategoryLabel(context: Context, storageKey: String): String {
        val parsed = InboxCategory.fromStorageKey(storageKey)
        return if (parsed == null) {
            context.getString(R.string.category_auto)
        } else {
            getCategoryLabel(context, parsed)
        }
    }

    fun showCategoryPickerDialog(
        activity: BaseSimpleActivity,
        threadIds: List<Long>,
        currentManualKey: String = "",
        onUpdated: (newCategoryKey: String) -> Unit = {}
    ) {
        if (threadIds.isEmpty()) return
        val items = arrayListOf(
            RadioItem(CATEGORY_AUTO_ID, activity.getString(R.string.category_auto)),
            RadioItem(CATEGORY_PERSONAL_ID, activity.getString(R.string.category_personal)),
            RadioItem(CATEGORY_TRANSACTIONS_ID, activity.getString(R.string.category_transactions)),
            RadioItem(CATEGORY_PROMOTIONS_ID, activity.getString(R.string.category_promotions)),
            RadioItem(CATEGORY_OTP_ID, activity.getString(R.string.category_otp))
        )
        val checkedId = when (InboxCategory.fromStorageKey(currentManualKey)) {
            InboxCategory.PERSONAL -> CATEGORY_PERSONAL_ID
            InboxCategory.TRANSACTIONS -> CATEGORY_TRANSACTIONS_ID
            InboxCategory.PROMOTIONS -> CATEGORY_PROMOTIONS_ID
            InboxCategory.OTP -> CATEGORY_OTP_ID
            else -> CATEGORY_AUTO_ID
        }

        RadioGroupDialog(
            activity = activity,
            items = items,
            checkedItemId = checkedId,
            titleId = R.string.set_category
        ) { selected ->
            val newKey = when (selected as Int) {
                CATEGORY_PERSONAL_ID -> InboxCategory.PERSONAL.storageKey
                CATEGORY_TRANSACTIONS_ID -> InboxCategory.TRANSACTIONS.storageKey
                CATEGORY_PROMOTIONS_ID -> InboxCategory.PROMOTIONS.storageKey
                CATEGORY_OTP_ID -> InboxCategory.OTP.storageKey
                else -> ""
            }
            ensureBackgroundThread {
                threadIds.forEach { threadId ->
                    activity.updateConversationCategory(threadId, newKey)
                }
                activity.runOnUiThread {
                    val label = getManualCategoryLabel(activity, newKey)
                    activity.toast(activity.getString(R.string.category_updated, label))
                    refreshConversations()
                    onUpdated(newKey)
                }
            }
        }
    }

    fun showMuteDurationDialog(
        activity: BaseSimpleActivity,
        threadIds: List<Long>,
        isCurrentlyMuted: Boolean,
        onUpdated: (mutedUntil: Long) -> Unit = {}
    ) {
        if (threadIds.isEmpty()) return
        val items = arrayListOf<RadioItem>().apply {
            if (isCurrentlyMuted) {
                add(RadioItem(MUTE_UNMUTE_ID, activity.getString(R.string.unmute)))
            }
            add(RadioItem(MUTE_1_HOUR_ID, activity.getString(R.string.mute_1_hour)))
            add(RadioItem(MUTE_8_HOURS_ID, activity.getString(R.string.mute_8_hours)))
            add(RadioItem(MUTE_1_DAY_ID, activity.getString(R.string.mute_1_day)))
            add(RadioItem(MUTE_FOREVER_ID, activity.getString(R.string.mute_forever)))
        }

        RadioGroupDialog(
            activity = activity,
            items = items,
            titleId = R.string.mute_snooze
        ) { selected ->
            val option = when (selected as Int) {
                MUTE_UNMUTE_ID -> MuteOption.UNMUTE
                MUTE_1_HOUR_ID -> MuteOption.ONE_HOUR
                MUTE_8_HOURS_ID -> MuteOption.EIGHT_HOURS
                MUTE_1_DAY_ID -> MuteOption.ONE_DAY
                else -> MuteOption.FOREVER
            }
            val mutedUntil = MuteStatePolicy.computeMutedUntil(option, System.currentTimeMillis())
            ensureBackgroundThread {
                threadIds.forEach { threadId ->
                    activity.updateConversationMutedUntil(threadId, mutedUntil)
                }
                activity.runOnUiThread {
                    val toastText = when (option) {
                        MuteOption.UNMUTE -> activity.getString(R.string.notifications_unmuted)
                        MuteOption.ONE_HOUR -> activity.getString(R.string.muted_for, activity.getString(R.string.mute_1_hour))
                        MuteOption.EIGHT_HOURS -> activity.getString(R.string.muted_for, activity.getString(R.string.mute_8_hours))
                        MuteOption.ONE_DAY -> activity.getString(R.string.muted_for, activity.getString(R.string.mute_1_day))
                        MuteOption.FOREVER -> activity.getString(R.string.muted_forever)
                    }
                    activity.toast(toastText)
                    refreshConversations()
                    onUpdated(mutedUntil)
                }
            }
        }
    }

    fun formatMuteStatus(context: Context, mutedUntil: Long, nowMillis: Long = System.currentTimeMillis()): String {
        if (!MuteStatePolicy.isMuted(mutedUntil, nowMillis)) {
            return context.getString(R.string.notifications_active)
        }
        if (MuteStatePolicy.isMutedForever(mutedUntil)) {
            return context.getString(R.string.muted_forever)
        }
        val formattedTime = mutedUntil.formatDateOrTime(
            context = context,
            hideTimeOnOtherDays = false,
            showCurrentYear = false
        )
        return context.getString(R.string.muted_until_time, formattedTime)
    }
}
