package com.goodwy.smsmessenger.adapters

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.net.toUri
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.goodwy.commons.extensions.applyColorFilter
import com.goodwy.commons.extensions.beVisibleIf
import com.goodwy.commons.extensions.copyToClipboard
import com.goodwy.commons.extensions.formatDateOrTime
import com.goodwy.commons.extensions.getProperPrimaryColor
import com.goodwy.commons.extensions.getProperTextColor
import com.goodwy.commons.extensions.showErrorToast
import com.goodwy.smsmessenger.activities.SimpleActivity
import com.goodwy.smsmessenger.activities.VCardViewerActivity
import com.goodwy.smsmessenger.databinding.ItemSharedFileBinding
import com.goodwy.smsmessenger.databinding.ItemSharedLinkBinding
import com.goodwy.smsmessenger.databinding.ItemSharedMediaBinding
import com.goodwy.smsmessenger.domain.OfflineLinkPreview
import com.goodwy.smsmessenger.extensions.isVCardMimeType
import com.goodwy.smsmessenger.extensions.launchViewIntent
import com.goodwy.smsmessenger.helpers.EXTRA_VCARD_URI

sealed interface SharedContentItem {
    val dateMillis: Long

    data class Media(
        val uri: Uri,
        val mimetype: String,
        val filename: String,
        override val dateMillis: Long,
        val isVideo: Boolean
    ) : SharedContentItem

    data class FileItem(
        val uri: Uri,
        val mimetype: String,
        val filename: String,
        override val dateMillis: Long
    ) : SharedContentItem

    data class Link(
        val preview: OfflineLinkPreview,
        override val dateMillis: Long
    ) : SharedContentItem
}

class SharedContentAdapter(
    private val activity: SimpleActivity
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private var items: List<SharedContentItem> = emptyList()

    companion object {
        private const val VIEW_TYPE_MEDIA = 1
        private const val VIEW_TYPE_FILE = 2
        private const val VIEW_TYPE_LINK = 3
    }

    @SuppressLint("NotifyDataSetChanged")
    fun submitItems(newItems: List<SharedContentItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun getItemViewType(position: Int): Int {
        return when (items[position]) {
            is SharedContentItem.Media -> VIEW_TYPE_MEDIA
            is SharedContentItem.FileItem -> VIEW_TYPE_FILE
            is SharedContentItem.Link -> VIEW_TYPE_LINK
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_MEDIA -> MediaViewHolder(ItemSharedMediaBinding.inflate(inflater, parent, false))
            VIEW_TYPE_FILE -> FileViewHolder(ItemSharedFileBinding.inflate(inflater, parent, false))
            else -> LinkViewHolder(ItemSharedLinkBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = items[position]) {
            is SharedContentItem.Media -> (holder as MediaViewHolder).bind(item)
            is SharedContentItem.FileItem -> (holder as FileViewHolder).bind(item)
            is SharedContentItem.Link -> (holder as LinkViewHolder).bind(item)
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        super.onViewRecycled(holder)
        if (holder is MediaViewHolder && !activity.isDestroyed && !activity.isFinishing) {
            Glide.with(activity).clear(holder.binding.sharedMediaThumbnail)
        }
    }

    inner class MediaViewHolder(val binding: ItemSharedMediaBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: SharedContentItem.Media) {
            val options = RequestOptions()
                .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
                .centerCrop()

            Glide.with(activity)
                .load(item.uri)
                .apply(options)
                .into(binding.sharedMediaThumbnail)

            binding.sharedMediaPlayIcon.beVisibleIf(item.isVideo)
            binding.root.setOnClickListener {
                activity.launchViewIntent(item.uri, item.mimetype, item.filename)
            }
        }
    }

    inner class FileViewHolder(val binding: ItemSharedFileBinding) : RecyclerView.ViewHolder(binding.root) {
        @SuppressLint("SetTextI18n")
        fun bind(item: SharedContentItem.FileItem) {
            val textColor = activity.getProperTextColor()
            val primaryColor = activity.getProperPrimaryColor()
            binding.sharedFileIcon.applyColorFilter(primaryColor)
            binding.sharedFileName.apply {
                text = item.filename.ifBlank { item.uri.lastPathSegment ?: item.mimetype }
                setTextColor(textColor)
            }
            val dateText = item.dateMillis.formatDateOrTime(
                context = activity,
                hideTimeOnOtherDays = true,
                showCurrentYear = false
            )
            binding.sharedFileMeta.apply {
                text = "${item.mimetype} · $dateText"
                setTextColor(textColor)
            }
            binding.root.setOnClickListener {
                if (item.mimetype.isVCardMimeType()) {
                    val intent = Intent(activity, VCardViewerActivity::class.java).apply {
                        putExtra(EXTRA_VCARD_URI, item.uri)
                    }
                    activity.startActivity(intent)
                } else {
                    activity.launchViewIntent(item.uri, item.mimetype, item.filename)
                }
            }
        }
    }

    inner class LinkViewHolder(val binding: ItemSharedLinkBinding) : RecyclerView.ViewHolder(binding.root) {
        @SuppressLint("SetTextI18n")
        fun bind(item: SharedContentItem.Link) {
            val textColor = activity.getProperTextColor()
            val primaryColor = activity.getProperPrimaryColor()
            val protocol = if (item.preview.isHttps) "HTTPS" else "HTTP"
            binding.sharedLinkService.apply {
                text = "${item.preview.serviceLabel} · $protocol"
                setTextColor(primaryColor)
            }
            binding.sharedLinkTitle.apply {
                text = item.preview.title
                setTextColor(textColor)
            }
            val dateText = item.dateMillis.formatDateOrTime(
                context = activity,
                hideTimeOnOtherDays = true,
                showCurrentYear = false
            )
            binding.sharedLinkMeta.apply {
                text = "${item.preview.domain} · $dateText"
                setTextColor(textColor)
            }
            binding.root.setOnClickListener {
                try {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, item.preview.url.toUri()))
                } catch (e: Exception) {
                    activity.showErrorToast(e)
                }
            }
            binding.root.setOnLongClickListener {
                activity.copyToClipboard(item.preview.url)
                true
            }
        }
    }
}
