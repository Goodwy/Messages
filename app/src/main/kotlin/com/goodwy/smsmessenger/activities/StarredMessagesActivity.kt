package com.goodwy.smsmessenger.activities

import android.content.Intent
import android.os.Bundle
import com.goodwy.commons.extensions.beGoneIf
import com.goodwy.commons.extensions.beVisibleIf
import com.goodwy.commons.extensions.getProperAccentColor
import com.goodwy.commons.extensions.getProperTextColor
import com.goodwy.commons.extensions.getSurfaceColor
import com.goodwy.commons.extensions.isDynamicTheme
import com.goodwy.commons.extensions.isSystemInDarkMode
import com.goodwy.commons.extensions.toast
import com.goodwy.commons.extensions.viewBinding
import com.goodwy.commons.helpers.NavigationIcon
import com.goodwy.commons.helpers.ensureBackgroundThread
import com.goodwy.smsmessenger.R
import com.goodwy.smsmessenger.adapters.StarredMessageItem
import com.goodwy.smsmessenger.adapters.StarredMessagesAdapter
import com.goodwy.smsmessenger.databinding.ActivityStarredMessagesBinding
import com.goodwy.smsmessenger.extensions.conversationsDB
import com.goodwy.smsmessenger.extensions.messagesDB
import com.goodwy.smsmessenger.extensions.setMessageStarred
import com.goodwy.smsmessenger.helpers.SEARCHED_MESSAGE_ID
import com.goodwy.smsmessenger.helpers.THREAD_ID
import com.goodwy.smsmessenger.helpers.THREAD_TITLE
import com.goodwy.smsmessenger.helpers.refreshMessages

class StarredMessagesActivity : SimpleActivity() {

    private val binding by viewBinding(ActivityStarredMessagesBinding::inflate)
    private var adapter: StarredMessagesAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)

        setupEdgeToEdge(padBottomImeAndSystem = listOf(binding.starredMessagesList))
        setupMaterialScrollListener(
            scrollingView = binding.starredMessagesList,
            topAppBar = binding.starredAppbar
        )

        if (isDynamicTheme() && !isSystemInDarkMode()) {
            binding.starredMessagesList.setBackgroundColor(getSurfaceColor())
        }

        adapter = StarredMessagesAdapter(
            activity = this,
            showThreadHeader = true,
            onItemClick = { item -> openStarredMessage(item) },
            onUnstarClick = { item -> unstarMessage(item) }
        )
        binding.starredMessagesList.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.starredAppbar, NavigationIcon.Arrow)
        binding.starredFastscroller.updateColors(getProperAccentColor())
        loadStarredMessages()
    }

    private fun loadStarredMessages() {
        ensureBackgroundThread {
            val starredMessages = try {
                messagesDB.getStarredMessages()
            } catch (_: Exception) {
                emptyList()
            }

            val conversationsByThreadId = try {
                conversationsDB.getAll().associateBy { it.threadId }
            } catch (_: Exception) {
                emptyMap()
            }

            val items = starredMessages.map { message ->
                val conv = conversationsByThreadId[message.threadId]
                val threadTitle = conv?.title?.ifBlank { conv.phoneNumber }
                    ?: message.senderName.ifBlank { message.senderPhoneNumber }
                StarredMessageItem(
                    message = message,
                    threadTitle = threadTitle,
                    isGroupThread = conv?.isGroupConversation == true
                )
            }

            runOnUiThread {
                adapter?.submitItems(items)
                showOrHidePlaceholder(items.isEmpty())
            }
        }
    }

    private fun openStarredMessage(item: StarredMessageItem) {
        Intent(this, ThreadActivity::class.java).apply {
            putExtra(THREAD_ID, item.message.threadId)
            putExtra(THREAD_TITLE, item.threadTitle)
            putExtra(SEARCHED_MESSAGE_ID, item.message.id)
            startActivity(this)
        }
    }

    private fun unstarMessage(item: StarredMessageItem) {
        ensureBackgroundThread {
            setMessageStarred(item.message.id, false)
            refreshMessages()
            runOnUiThread {
                adapter?.removeMessageById(item.message.id)
                showOrHidePlaceholder((adapter?.itemCount ?: 0) == 0)
                toast(R.string.message_unstarred)
            }
        }
    }

    private fun showOrHidePlaceholder(show: Boolean) {
        binding.starredFastscroller.beGoneIf(show)
        binding.starredMessagesPlaceholder.beVisibleIf(show)
        binding.starredMessagesPlaceholder.setTextColor(getProperTextColor())
    }
}
