package com.goodwy.smsmessenger.activities

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Color
import android.graphics.PorterDuff
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.goodwy.commons.dialogs.ConfirmationDialog
import com.goodwy.commons.extensions.*
import com.goodwy.commons.helpers.*
import com.goodwy.commons.models.SimpleContact
import com.goodwy.smsmessenger.R
import com.goodwy.smsmessenger.adapters.ContactsAdapter
import com.goodwy.smsmessenger.adapters.SharedContentAdapter
import com.goodwy.smsmessenger.adapters.SharedContentItem
import com.goodwy.smsmessenger.adapters.StarredMessageItem
import com.goodwy.smsmessenger.adapters.StarredMessagesAdapter
import com.goodwy.smsmessenger.databinding.ActivityConversationDetailsBinding
import com.goodwy.smsmessenger.dialogs.RenameConversationDialog
import com.goodwy.smsmessenger.domain.MuteStatePolicy
import com.goodwy.smsmessenger.domain.OfflineLinkMetadata
import com.goodwy.smsmessenger.extensions.*
import com.goodwy.smsmessenger.helpers.*
import com.goodwy.smsmessenger.messaging.isShortCodeWithLetters
import com.goodwy.smsmessenger.models.Conversation

class ConversationDetailsActivity : SimpleActivity() {

    private enum class GalleryTab { MEDIA, FILES, LINKS }

    private var threadId: Long = 0L
    private var conversation: Conversation? = null
    private lateinit var participants: ArrayList<SimpleContact>

    private var buttonBg = Color.WHITE
    private var sharedMediaItems: List<SharedContentItem.Media> = emptyList()
    private var sharedFileItems: List<SharedContentItem.FileItem> = emptyList()
    private var sharedLinkItems: List<SharedContentItem.Link> = emptyList()
    private var selectedGalleryTab: GalleryTab = GalleryTab.MEDIA
    private var sharedContentAdapter: SharedContentAdapter? = null
    private var starredMessagesAdapter: StarredMessagesAdapter? = null

    private val binding by viewBinding(ActivityConversationDetailsBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)

        setupEdgeToEdge(padBottomSystem = listOf(binding.conversationDetailsNestedScrollview))

        initButton()

        threadId = intent.getLongExtra(THREAD_ID, 0L)
        ensureBackgroundThread {
            conversation = conversationsDB.getConversationWithThreadId(threadId)
            participants = if (conversation != null && conversation!!.isScheduled) {
                val message = messagesDB.getThreadMessages(conversation!!.threadId).firstOrNull()
                message?.participants ?: arrayListOf()
            } else {
                getThreadParticipants(threadId, null)
            }
            runOnUiThread {
                setupTopViews()
                setupTextViews()
                setupParticipants()
                updateButton()
                setupCustomNotifications()
                setupMuteAndCategory()
                setupStarredMessages()
                setupSharedContent()
            }
        }
    }

    private fun initButton() {
        val primaryColor = getProperPrimaryColor()
        val typeface = FontHelper.getTypeface(this)

        var drawableSMS = AppCompatResources.getDrawable(this, com.goodwy.commons.R.drawable.ic_phone_vector)
        drawableSMS = DrawableCompat.wrap(drawableSMS!!)
        DrawableCompat.setTint(drawableSMS, primaryColor)
        DrawableCompat.setTintMode(drawableSMS, PorterDuff.Mode.SRC_IN)
        binding.oneButton.apply {
            setCompoundDrawablesWithIntrinsicBounds(null, drawableSMS, null, null)
            setTypeface(typeface)
            setTextColor(primaryColor)
        }

//        var drawableCall = AppCompatResources.getDrawable(this, com.goodwy.commons.R.drawable.ic_videocam_vector)
//        drawableCall = DrawableCompat.wrap(drawableCall!!)
//        DrawableCompat.setTint(drawableCall, primaryColor)
//        DrawableCompat.setTintMode(drawableCall, PorterDuff.Mode.SRC_IN)
//        twoButton.setCompoundDrawablesWithIntrinsicBounds(null, drawableCall, null, null)

        var drawableVideoCall = AppCompatResources.getDrawable(this, com.goodwy.commons.R.drawable.ic_person_rounded)
        drawableVideoCall = DrawableCompat.wrap(drawableVideoCall!!)
        DrawableCompat.setTint(drawableVideoCall, primaryColor)
        DrawableCompat.setTintMode(drawableVideoCall, PorterDuff.Mode.SRC_IN)
        binding.threeButton.apply {
            setCompoundDrawablesWithIntrinsicBounds(null, drawableVideoCall, null, null)
            setTypeface(typeface)
            setTextColor(primaryColor)
        }

        var drawableMail = AppCompatResources.getDrawable(this, com.goodwy.commons.R.drawable.ic_ios_share)
        drawableMail = DrawableCompat.wrap(drawableMail!!)
        DrawableCompat.setTint(drawableMail, primaryColor)
        DrawableCompat.setTintMode(drawableMail, PorterDuff.Mode.SRC_IN)
        binding.fourButton.apply {
            setCompoundDrawablesWithIntrinsicBounds(null, drawableMail, null, null)
            setTypeface(typeface)
            setTextColor(primaryColor)
        }

        arrayOf(
            binding.conversationNumber,
            binding.conversationBirthdays
        ).forEach {
            it.setTextColor(primaryColor)
        }
    }

    override fun onResume() {
        super.onResume()
        buttonBg = if ((isLightTheme() || isGrayTheme()) && !isDynamicTheme()) Color.WHITE else getSurfaceColor()

//        setupToolbar(binding.conversationDetailsToolbar, NavigationIcon.Arrow)
//        setupTopAppBar(binding.conversationDetailsAppbar, NavigationIcon.Arrow)
        updateTextColors(binding.conversationDetailsHolder)

        val primaryColor = getProperPrimaryColor()
        binding.conversationNameHeading.setTextColor(primaryColor)
        binding.conversationNumber.setTextColor(primaryColor)
        binding.conversationBirthdays.setTextColor(primaryColor)
        binding.membersHeading.setTextColor(primaryColor)
        updateBackgroundColors()
        setupMenu()
        if (starredMessagesAdapter != null && threadId > 0L) {
            loadStarredMessages()
        }
    }

    private fun updateBackgroundColors() {
        if (isLightTheme() && !isDynamicTheme()) {
            val colorToWhite = getSurfaceColor()
            supportActionBar?.setBackgroundDrawable(colorToWhite.toDrawable())
            window.decorView.setBackgroundColor(colorToWhite)
            window.statusBarColor = colorToWhite
            //window.navigationBarColor = colorToWhite
            binding.contactActionsHolder.setBackgroundColor(colorToWhite)
            binding.collapsingToolbar.setBackgroundColor(colorToWhite)
        } else {
            val properBackgroundColor = getProperBackgroundColor()
            window.decorView.setBackgroundColor(properBackgroundColor)
            binding.contactActionsHolder.setBackgroundColor(properBackgroundColor)
            binding.collapsingToolbar.setBackgroundColor(properBackgroundColor)
        }

        binding.apply {
            arrayOf(
                oneButton, threeButton, fourButton,
                membersWrapper, conversationNumberContainer, conversationBirthdaysContainer,
                customNotificationsHolder, conversationCategoryHolder, starredMessagesHolder, sharedContentHolder, blockButton
            ).forEach {
                it.background.setTint(buttonBg)
            }
        }
        updateGalleryTabStyles()
    }

    private fun setupCustomNotifications() = binding.apply {
        val textColor = getProperTextColor()
        customNotificationsButtonChevron.setColorFilter(textColor)
        notificationsIcon.setColorFilter(textColor)
        customNotifications.isChecked = config.customNotifications.contains(threadId.toString())

        if (customNotifications.isChecked) {
            customNotificationsButtonHolder.alpha = 1f
            customNotificationsButtonHolder.isEnabled = true
        } else {
            customNotificationsButtonHolder.alpha = 0.6f
            customNotificationsButtonHolder.isEnabled = false
        }

        customNotificationsWrapper.setOnClickListener {
            customNotifications.toggle()
            if (customNotifications.isChecked) {
                customNotificationsButtonHolder.alpha = 1f
                customNotificationsButtonHolder.isEnabled = true
                config.addCustomNotificationsByThreadId(threadId)
                createNotificationChannel()
            } else {
                customNotificationsButtonHolder.alpha = 0.6f
                customNotificationsButtonHolder.isEnabled = false
                config.removeCustomNotificationsByThreadId(threadId)
                removeNotificationChannel()
            }
        }

        customNotificationsButtonHolder.setOnClickListener {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, getCustomNotificationChannelId(threadId))
                startActivity(this)
            }
        }
    }

    private fun setupMuteAndCategory() = binding.apply {
        val textColor = getProperTextColor()
        val primaryColor = getProperPrimaryColor()
        muteNotificationsChevron.setColorFilter(textColor)
        conversationCategoryChevron.setColorFilter(textColor)
        conversationCategoryValue.setTextColor(primaryColor)

        val updateMuteText = {
            muteNotificationsStatus.text = ConversationActionHelper.formatMuteStatus(
                context = this@ConversationDetailsActivity,
                mutedUntil = conversation?.mutedUntil ?: 0L
            )
        }
        updateMuteText()

        muteNotificationsHolder.setOnClickListener {
            val isMuted = MuteStatePolicy.isMuted(conversation?.mutedUntil ?: 0L)
            ConversationActionHelper.showMuteDurationDialog(
                activity = this@ConversationDetailsActivity,
                threadIds = listOf(threadId),
                isCurrentlyMuted = isMuted
            ) { newMutedUntil ->
                conversation = conversation?.copy(mutedUntil = newMutedUntil)
                updateMuteText()
            }
        }

        val updateCategoryText = {
            conversationCategoryValue.text = ConversationActionHelper.getManualCategoryLabel(
                context = this@ConversationDetailsActivity,
                storageKey = conversation?.category ?: ""
            )
        }
        updateCategoryText()

        conversationCategoryHolder.setOnClickListener {
            ConversationActionHelper.showCategoryPickerDialog(
                activity = this@ConversationDetailsActivity,
                threadIds = listOf(threadId),
                currentManualKey = conversation?.category ?: ""
            ) { newCategoryKey ->
                conversation = conversation?.copy(category = newCategoryKey)
                updateCategoryText()
            }
        }
    }

    private fun setupStarredMessages() {
        val adapter = StarredMessagesAdapter(
            activity = this,
            showThreadHeader = false,
            onItemClick = { item ->
                Intent(this, ThreadActivity::class.java).apply {
                    putExtra(THREAD_ID, item.message.threadId)
                    putExtra(THREAD_TITLE, item.threadTitle)
                    putExtra(SEARCHED_MESSAGE_ID, item.message.id)
                    startActivity(this)
                }
            },
            onUnstarClick = { item ->
                ensureBackgroundThread {
                    setMessageStarred(item.message.id, false)
                    refreshMessages()
                    runOnUiThread {
                        starredMessagesAdapter?.removeMessageById(item.message.id)
                        updateStarredMessagesVisibility()
                        toast(R.string.message_unstarred)
                    }
                }
            }
        )
        starredMessagesAdapter = adapter
        binding.starredMessagesRecyclerview.layoutManager = LinearLayoutManager(this)
        binding.starredMessagesRecyclerview.adapter = adapter
        loadStarredMessages()
    }

    private fun loadStarredMessages() {
        ensureBackgroundThread {
            val starred = try {
                messagesDB.getStarredThreadMessages(threadId)
            } catch (_: Exception) {
                emptyList()
            }
            val title = conversation?.title?.ifBlank { conversation?.phoneNumber.orEmpty() }
                ?: participants.getThreadTitle()
            val isGroup = conversation?.isGroupConversation == true || participants.size > 1
            val items = starred.map { message ->
                StarredMessageItem(
                    message = message,
                    threadTitle = title,
                    isGroupThread = isGroup
                )
            }
            runOnUiThread {
                starredMessagesAdapter?.submitItems(items)
                updateStarredMessagesVisibility()
            }
        }
    }

    private fun updateStarredMessagesVisibility() {
        val count = starredMessagesAdapter?.itemCount ?: 0
        val headingBase = getString(R.string.starred_messages)
        binding.starredMessagesHeading.text = if (count > 0) "$headingBase ($count)" else headingBase
        binding.starredMessagesRecyclerview.beVisibleIf(count > 0)
        binding.starredMessagesEmpty.beVisibleIf(count == 0)
    }

    private fun setupSharedContent() {
        val adapter = SharedContentAdapter(this)
        sharedContentAdapter = adapter
        binding.sharedContentRecyclerview.adapter = adapter

        binding.sharedTabMedia.setOnClickListener { selectGalleryTab(GalleryTab.MEDIA) }
        binding.sharedTabFiles.setOnClickListener { selectGalleryTab(GalleryTab.FILES) }
        binding.sharedTabLinks.setOnClickListener { selectGalleryTab(GalleryTab.LINKS) }
        updateGalleryTabStyles()

        ensureBackgroundThread {
            val threadMessages = try {
                if (config.useRecycleBin) {
                    messagesDB.getNonRecycledThreadMessages(threadId)
                } else {
                    messagesDB.getThreadMessages(threadId)
                }
            } catch (_: Exception) {
                emptyList()
            }.sortedByDescending { it.date }

            val media = ArrayList<SharedContentItem.Media>()
            val files = ArrayList<SharedContentItem.FileItem>()
            val links = ArrayList<SharedContentItem.Link>()
            val seenUrls = HashSet<String>()

            for (msg in threadMessages) {
                val dateMillis = msg.millis()
                msg.attachment?.attachments?.forEach { attachment ->
                    val mime = attachment.mimetype
                    val uri = attachment.getUri()
                    if (mime.isImageMimeType() || mime.isVideoMimeType()) {
                        media.add(
                            SharedContentItem.Media(
                                uri = uri,
                                mimetype = mime,
                                filename = attachment.filename,
                                dateMillis = dateMillis,
                                isVideo = mime.isVideoMimeType()
                            )
                        )
                    } else {
                        files.add(
                            SharedContentItem.FileItem(
                                uri = uri,
                                mimetype = mime,
                                filename = attachment.filename,
                                dateMillis = dateMillis
                            )
                        )
                    }
                }

                if (msg.body.isNotBlank()) {
                    OfflineLinkMetadata.extractUrls(msg.body).forEach { url ->
                        if (seenUrls.add(url)) {
                            val preview = OfflineLinkMetadata.parse(url)
                            if (preview != null) {
                                links.add(SharedContentItem.Link(preview = preview, dateMillis = dateMillis))
                            }
                        }
                    }
                }
            }

            runOnUiThread {
                sharedMediaItems = media
                sharedFileItems = files
                sharedLinkItems = links
                updateGalleryTabLabels()
                selectGalleryTab(selectedGalleryTab)
            }
        }
    }

    private fun updateGalleryTabLabels() = binding.apply {
        val mediaBase = getString(R.string.gallery_tab_media)
        val filesBase = getString(R.string.gallery_tab_files)
        val linksBase = getString(R.string.gallery_tab_links)
        sharedTabMedia.text = if (sharedMediaItems.isNotEmpty()) "$mediaBase (${sharedMediaItems.size})" else mediaBase
        sharedTabFiles.text = if (sharedFileItems.isNotEmpty()) "$filesBase (${sharedFileItems.size})" else filesBase
        sharedTabLinks.text = if (sharedLinkItems.isNotEmpty()) "$linksBase (${sharedLinkItems.size})" else linksBase
    }

    private fun selectGalleryTab(tab: GalleryTab) {
        selectedGalleryTab = tab
        updateGalleryTabStyles()
        val adapter = sharedContentAdapter ?: return

        when (tab) {
            GalleryTab.MEDIA -> {
                binding.sharedContentRecyclerview.layoutManager = GridLayoutManager(this, 3)
                adapter.submitItems(sharedMediaItems)
                binding.sharedContentRecyclerview.beVisibleIf(sharedMediaItems.isNotEmpty())
                binding.sharedContentEmpty.beVisibleIf(sharedMediaItems.isEmpty())
                binding.sharedContentEmpty.setText(R.string.no_shared_media)
            }
            GalleryTab.FILES -> {
                binding.sharedContentRecyclerview.layoutManager = LinearLayoutManager(this)
                adapter.submitItems(sharedFileItems)
                binding.sharedContentRecyclerview.beVisibleIf(sharedFileItems.isNotEmpty())
                binding.sharedContentEmpty.beVisibleIf(sharedFileItems.isEmpty())
                binding.sharedContentEmpty.setText(R.string.no_shared_files)
            }
            GalleryTab.LINKS -> {
                binding.sharedContentRecyclerview.layoutManager = LinearLayoutManager(this)
                adapter.submitItems(sharedLinkItems)
                binding.sharedContentRecyclerview.beVisibleIf(sharedLinkItems.isNotEmpty())
                binding.sharedContentEmpty.beVisibleIf(sharedLinkItems.isEmpty())
                binding.sharedContentEmpty.setText(R.string.no_shared_links)
            }
        }
    }

    private fun updateGalleryTabStyles() {
        val primaryColor = getProperPrimaryColor()
        val inactiveBg = getProperBackgroundColor()
        val textColor = getProperTextColor()
        val tabs = listOf(
            GalleryTab.MEDIA to binding.sharedTabMedia,
            GalleryTab.FILES to binding.sharedTabFiles,
            GalleryTab.LINKS to binding.sharedTabLinks
        )
        tabs.forEach { (tab, view) ->
            val isSelected = tab == selectedGalleryTab
            val bg = ResourcesCompat.getDrawable(resources, R.drawable.chip_pill_background, theme)?.mutate()
            bg?.applyColorFilter(if (isSelected) primaryColor else inactiveBg)
            view.background = bg
            view.setTextColor(if (isSelected) primaryColor.getContrastColor() else textColor)
        }
    }

    private fun createNotificationChannel() {
        val name = conversation?.title
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setLegacyStreamType(AudioManager.STREAM_NOTIFICATION)
            .build()

        NotificationChannel(getCustomNotificationChannelId(threadId), name, NotificationManager.IMPORTANCE_HIGH).apply {
            setBypassDnd(false)
            enableLights(true)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                audioAttributes
            )
            enableVibration(true)
            notificationManager.createNotificationChannel(this)
        }
    }

    private fun removeNotificationChannel() {
        notificationManager.deleteNotificationChannel(getCustomNotificationChannelId(threadId))
    }

    private fun setupTextViews() {
        binding.conversationName.apply {
            ResourcesCompat.getDrawable(
                resources,
                com.goodwy.commons.R.drawable.ic_edit_vector, theme
            )?.apply {
                applyColorFilter(getProperTextColor())
                setCompoundDrawablesWithIntrinsicBounds(null, null, this, null)
            }

            text = conversation?.title
            setOnClickListener {
                RenameConversationDialog(
                    this@ConversationDetailsActivity,
                    conversation!!
                ) { title ->
                    text = title
                    ensureBackgroundThread {
                        conversation = renameConversation(conversation!!, newTitle = title)
                    }
                }
            }
        }
    }

    private fun setupParticipants() {
        binding.membersWrapper.beVisibleIf(participants.size > 1)
        val adapter = ContactsAdapter(this, participants, binding.participantsRecyclerview) {
            val contact = it as SimpleContact
            val address = contact.phoneNumbers.first().normalizedNumber
            getContactFromAddress(address) { simpleContact ->
                if (simpleContact != null) {
                    runOnUiThread {
                        startContactDetailsIntentRecommendation(simpleContact)
                    }
                }
            }
        }
        binding.participantsRecyclerview.adapter = adapter
    }

    private fun setupTopViews() {
        val title = conversation?.title
        val threadTitle = if (!title.isNullOrEmpty()) title else participants.getThreadTitle()

        if (conversation != null) {
            if ((threadTitle == conversation!!.phoneNumber || conversation!!.isCompany) && conversation!!.photoUri == "") {
                val drawable =
                    if (conversation!!.isCompany) SimpleContactsHelper(this).getColoredCompanyIcon(threadTitle)
                    else SimpleContactsHelper(this).getColoredContactIcon(threadTitle)
                binding.topConversationDetails.conversationDetailsImage.setImageDrawable(drawable)
            } else {
                if (!isDestroyed || !isFinishing) {
                    val placeholder = if (participants.size > 1) {
                        SimpleContactsHelper(this).getColoredGroupIcon(threadTitle)
                    } else {
                        null
                    }
                    SimpleContactsHelper(this).loadContactImage(conversation!!.photoUri, binding.topConversationDetails.conversationDetailsImage, threadTitle, placeholder)
                }
            }
        } else {
            if (!isDestroyed || !isFinishing) {
                val placeholder = if (participants.size > 1) {
                    SimpleContactsHelper(this).getColoredGroupIcon(threadTitle)
                } else {
                    null
                }
                SimpleContactsHelper(this).loadContactImage("", binding.topConversationDetails.conversationDetailsImage, threadTitle, placeholder)
            }
        }

        val displayTitle = conversation?.let { formatConversationDisplayTitle(it) }
            ?: formatDisplayContactOrNumber(threadTitle, isGroup = participants.size > 1)
        binding.topConversationDetails.conversationDetailsName.apply {
            text = displayTitle
            setTextColor(getProperTextColor())
            setOnClickListener {
                if (conversation != null) {
                    RenameConversationDialog(this@ConversationDetailsActivity, conversation!!) { newTitle ->
                        ensureBackgroundThread {
                            val renamed = renameConversation(conversation!!, newTitle = newTitle)
                            conversation = renamed
                            runOnUiThread {
                                text = formatConversationDisplayTitle(renamed)
                            }
                        }
                    }
                }
            }
            setOnLongClickListener {
                copyToClipboard(displayTitle)
                true
            }
        }
    }

    private fun updateButton() = binding.apply {
        val primaryColor = getProperPrimaryColor()

        oneButton.alpha = if (participants.size == 1 && !isSpecialNumber()) 1f else 0.5f
        oneButton.isClickable = participants.size == 1 && !isSpecialNumber()
        if (participants.size == 1 && !isSpecialNumber()) {
            oneButton.setOnClickListener { dialNumber() }
            oneButton.setOnLongClickListener { toast(com.goodwy.commons.R.string.call); true; }
        }

        if (participants.size == 1) {
            val contact = participants.firstOrNull()
            if (contact != null) {
                val address = contact.phoneNumbers.first().normalizedNumber

                conversationNumberContainer.beVisible()
                conversationNumberContainer.setOnClickListener {
                    copyToClipboard(address)
                }
                conversationNumber.text = formatDisplayPhoneNumber(address)
                conversationNumber.setTextColor(primaryColor)

                getContactFromAddress(address) { simpleContact ->
                    if (simpleContact != null) {
                        runOnUiThread {
                            threeButton.alpha = 1f
                            threeButton.isClickable = true
                            threeButton.setOnClickListener { startContactDetailsIntentRecommendation(simpleContact) }
                            threeButton.setOnLongClickListener { toast(com.goodwy.commons.R.string.contact_details); true; }
                            topConversationDetails.conversationDetailsImage.setOnClickListener { startContactDetailsIntentRecommendation(simpleContact) }

                            val phoneNumber = simpleContact.phoneNumbers.firstOrNull { it.normalizedNumber == address }
                            if (phoneNumber != null) {
                                conversationNumberTypeContainer.beVisible()
                                conversationNumberType.apply {
                                    beVisible()
                                    //text = contact.phoneNumbers.filter { it.normalizedNumber == getCurrentPhoneNumber()}.toString()
                                    val phoneNumberType = phoneNumber.type
                                    val phoneNumberLabel = phoneNumber.label
                                    text = getPhoneNumberTypeText(phoneNumberType, phoneNumberLabel)
                                }
                                conversationFavoriteIcon.apply {
                                    beVisibleIf(phoneNumber.isPrimary)
                                    applyColorFilter(getProperTextColor())
                                }
                            }

                            if (simpleContact.birthdays.firstOrNull() != null) {
                                val monthName = getDateFormatFromDateString(this@ConversationDetailsActivity, simpleContact.birthdays.first(), "yyyy-MM-dd")
                                conversationBirthdaysContainer.beVisible()
                                conversationBirthdaysPress.setOnClickListener {
                                    if (monthName != null) copyToClipboard(monthName)
                                }
                                conversationBirthdaysTitle.apply {
                                    setTextColor(getProperTextColor())
                                }
                                conversationBirthdays.apply {
                                    text = monthName
                                    setTextColor(primaryColor)
                                }
                            }
                        }
                    } else {
//                        threeButton.alpha = 0.5f
//                        threeButton.isClickable = false
                        val drawable = ResourcesCompat.getDrawable(resources, com.goodwy.commons.R.drawable.ic_add_person_vector, theme)?.apply {
                            applyColorFilter(getProperPrimaryColor())
                        }
                        root.post {
                            threeButton.setCompoundDrawablesWithIntrinsicBounds(null, drawable, null, null)
                            threeButton.setText(com.goodwy.commons.R.string.add_contact)
                            topConversationDetails.conversationDetailsImage.contentDescription = getString(com.goodwy.commons.R.string.add_contact)

                            arrayOf(
                                threeButton, topConversationDetails.conversationDetailsImage
                            ).forEach {
                                it.setOnClickListener {
                                    Intent().apply {
                                        action = Intent.ACTION_INSERT_OR_EDIT
                                        type = "vnd.android.cursor.item/contact"
                                        putExtra(KEY_PHONE, address)
                                        launchActivityIntent(this)
                                    }
                                }
                            }
                            threeButton.setOnLongClickListener { toast(com.goodwy.commons.R.string.add_contact); true; }
                        }
                    }
                }
            } else {
                threeButton.alpha = 0.5f
                threeButton.isClickable = false
            }
        } else {
            threeButton.alpha = 0.5f
            threeButton.isClickable = false
        }

        fourButton.apply {
            setOnClickListener {
                launchShare()
            }
            setOnLongClickListener { toast(com.goodwy.commons.R.string.share); true; }
        }

        val red = resources.getColor(com.goodwy.commons.R.color.red_missed, theme)
        val isBlockNumbers = isBlockNumbers()
        val blockColor = if (isBlockNumbers) { primaryColor } else { red }
        blockButton.apply {
            setTypeface(FontHelper.getTypeface(this@ConversationDetailsActivity))
            setTextColor(blockColor)
            val unblockText = if (participants.size == 1) com.goodwy.strings.R.string.unblock_number else com.goodwy.strings.R.string.unblock_numbers
            val blockText = if (participants.size == 1) com.goodwy.commons.R.string.block_number else com.goodwy.commons.R.string.block_numbers
            blockButton.text = if (isBlockNumbers) { resources.getString(unblockText) } else { resources.getString(blockText)}
            blockButton.setOnClickListener {
                blockNumber()
            }
        }
    }

    private fun launchShare() {
        val numbers = participants.getAddresses()
        val numbersString = TextUtils.join(", ", numbers)
        Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_SUBJECT, numbersString)
            putExtra(Intent.EXTRA_TEXT, numbersString)
            type = "text/plain"
            startActivity(Intent.createChooser(this, getString(com.goodwy.commons.R.string.invite_via)))
        }
    }

    private fun isBlockNumbers(): Boolean {
        return participants.getAddresses().any { isNumberBlocked(it, getBlockedNumbers()) }
    }

    private fun blockNumber() {
        val numbers = participants.getAddresses()
        val numbersString = TextUtils.join(", ", numbers)
        val isBlockNumbers = isBlockNumbers()
        val baseString = if (isBlockNumbers) com.goodwy.strings.R.string.unblock_confirmation else com.goodwy.commons.R.string.block_confirmation
        val question = String.format(resources.getString(baseString), numbersString)

        ConfirmationDialog(this, question) {
            ensureBackgroundThread {
                numbers.forEach {
                    if (isBlockNumbers) {
                        deleteBlockedNumber(it)
                        val blockText = if (participants.size == 1) com.goodwy.commons.R.string.block_number else com.goodwy.commons.R.string.block_numbers
                        binding.blockButton.text = getString(blockText)
                        binding.blockButton.setTextColor(resources.getColor(com.goodwy.commons.R.color.red_missed, theme))
                    } else {
                        addBlockedNumber(it)
                        val unblockText = if (participants.size == 1) com.goodwy.strings.R.string.unblock_number else com.goodwy.strings.R.string.unblock_numbers
                        binding.blockButton.text = getString(unblockText)
                        binding.blockButton.setTextColor(getProperPrimaryColor())
                    }
                }
                refreshMessages()
//                startActivity(Intent(this, MainActivity::class.java))
//                finish()
            }
        }
    }

    private fun setupMenu() {
        val contrastColor = getProperBackgroundColor().getContrastColor()
        val itemColor = if (baseConfig.topAppBarColorIcon) getProperPrimaryColor() else contrastColor
        binding.conversationDetailsToolbar.setNavigationIconTint(itemColor)
        binding.conversationDetailsToolbar.setNavigationOnClickListener {
            finish()
        }
    }

    private fun isSpecialNumber(): Boolean {
        val addresses = participants.getAddresses()
        return addresses.any { isShortCodeWithLetters(it) }
    }

    private fun dialNumber() {
        val phoneNumber = participants.first().phoneNumbers.first().normalizedNumber
        dialNumber(phoneNumber)
    }
}
