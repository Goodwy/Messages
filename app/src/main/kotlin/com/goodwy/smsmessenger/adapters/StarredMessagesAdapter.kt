package com.goodwy.smsmessenger.adapters

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.goodwy.commons.extensions.applyColorFilter
import com.goodwy.commons.extensions.formatDateOrTime
import com.goodwy.commons.extensions.getProperPrimaryColor
import com.goodwy.commons.extensions.getProperTextColor
import com.goodwy.smsmessenger.R
import com.goodwy.smsmessenger.activities.SimpleActivity
import com.goodwy.smsmessenger.databinding.ItemStarredMessageBinding
import com.goodwy.smsmessenger.extensions.formatDisplayContactOrNumber
import com.goodwy.smsmessenger.models.Message

data class StarredMessageItem(
    val message: Message,
    val threadTitle: String,
    val isGroupThread: Boolean = false
)

class StarredMessagesAdapter(
    private val activity: SimpleActivity,
    private val showThreadHeader: Boolean,
    private val onItemClick: (StarredMessageItem) -> Unit,
    private val onUnstarClick: (StarredMessageItem) -> Unit
) : RecyclerView.Adapter<StarredMessagesAdapter.StarredViewHolder>() {

    private val items = ArrayList<StarredMessageItem>()

    @SuppressLint("NotifyDataSetChanged")
    fun submitItems(newItems: List<StarredMessageItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    fun removeMessageById(messageId: Long): Boolean {
        val index = items.indexOfFirst { it.message.id == messageId }
        if (index >= 0) {
            items.removeAt(index)
            notifyItemRemoved(index)
            return true
        }
        return false
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StarredViewHolder {
        val binding = ItemStarredMessageBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return StarredViewHolder(binding)
    }

    override fun onBindViewHolder(holder: StarredViewHolder, position: Int) {
        holder.bind(items[position])
    }

    inner class StarredViewHolder(
        private val binding: ItemStarredMessageBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: StarredMessageItem) {
            val message = item.message
            val textColor = activity.getProperTextColor()
            val primaryColor = activity.getProperPrimaryColor()

            val senderOrThreadLabel = resolveHeaderLabel(item)
            binding.starredMessageSender.apply {
                text = senderOrThreadLabel
                setTextColor(textColor)
            }

            val bodyPreview = resolveBodyPreview(message)
            binding.starredMessageBody.apply {
                text = bodyPreview
                setTextColor(textColor)
            }

            val dateText = message.millis().formatDateOrTime(
                context = activity,
                hideTimeOnOtherDays = true,
                showCurrentYear = false
            )
            binding.starredMessageDate.apply {
                text = dateText
                setTextColor(textColor)
            }

            binding.starredMessageUnstar.apply {
                applyColorFilter(primaryColor)
                setOnClickListener {
                    onUnstarClick(item)
                }
            }

            binding.root.setOnClickListener {
                onItemClick(item)
            }
        }

        private fun resolveHeaderLabel(item: StarredMessageItem): String {
            val message = item.message
            val rawSender = when {
                !message.isReceivedMessage() -> activity.getString(R.string.me)
                message.senderName.isNotBlank() -> activity.formatDisplayContactOrNumber(message.senderName)
                message.senderPhoneNumber.isNotBlank() -> activity.formatDisplayContactOrNumber(message.senderPhoneNumber)
                else -> item.threadTitle
            }

            if (!showThreadHeader) {
                return rawSender.ifBlank { item.threadTitle }
            }

            val formattedThread = if (item.threadTitle.isNotBlank()) {
                activity.formatDisplayContactOrNumber(item.threadTitle, isGroup = item.isGroupThread)
            } else {
                ""
            }

            return when {
                formattedThread.isBlank() -> rawSender
                !message.isReceivedMessage() -> "$formattedThread · $rawSender"
                item.isGroupThread && rawSender.isNotBlank() && !rawSender.equals(formattedThread, ignoreCase = true) ->
                    "$formattedThread · $rawSender"
                else -> formattedThread
            }
        }

        private fun resolveBodyPreview(message: Message): String {
            if (message.body.isNotBlank()) {
                return message.body.trim()
            }
            val attachments = message.attachment?.attachments.orEmpty()
            if (attachments.isNotEmpty()) {
                val first = attachments.first()
                val label = first.filename.ifBlank { first.mimetype }
                return if (attachments.size > 1) {
                    "$label (+${attachments.size - 1})"
                } else {
                    label
                }
            }
            return activity.getString(R.string.attachment)
        }
    }
}
