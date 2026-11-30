package com.chguard.lochat.android.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Poll
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.chguard.lochat.android.data.model.E2eeStatus
import com.chguard.lochat.android.data.model.EncryptedFileInfo
import com.chguard.lochat.android.data.model.InlineHtmlImage
import com.chguard.lochat.android.data.model.MediaGalleryItem
import com.chguard.lochat.android.data.model.MentionCandidate
import com.chguard.lochat.android.data.model.MessageContent
import com.chguard.lochat.android.data.model.PresenceState
import com.chguard.lochat.android.data.model.ReadReceiptUser
import com.chguard.lochat.android.data.model.RoomMember
import com.chguard.lochat.android.data.model.RoomSummary
import com.chguard.lochat.android.data.model.ScheduledMessageItem
import com.chguard.lochat.android.data.model.SendStatus
import com.chguard.lochat.android.data.model.StickerItem
import com.chguard.lochat.android.data.model.StickerPack
import com.chguard.lochat.android.data.model.TimelineMessage
import com.chguard.lochat.android.data.model.UserDeviceSecurityInfo
import com.chguard.lochat.android.data.model.UserSession
import com.chguard.lochat.android.data.model.resolvePresenceUi
import com.chguard.lochat.android.data.network.MatrixClientEngine
import com.chguard.lochat.android.ui.components.CallEventTimelineCard
import com.chguard.lochat.android.ui.components.CreatePollSheet
import com.chguard.lochat.android.ui.components.E2eeUnlockBottomSheet
import com.chguard.lochat.android.ui.components.EmojiPickerPanel
import com.chguard.lochat.android.ui.components.ForwardMessageSheet
import com.chguard.lochat.android.ui.components.InlineAudioPlayerCard
import com.chguard.lochat.android.ui.components.LightboxMediaItem
import com.chguard.lochat.android.ui.components.LoChatAvatar
import com.chguard.lochat.android.ui.components.NativeMemberInfoScreen
import com.chguard.lochat.android.ui.components.PollBubbleCard
import com.chguard.lochat.android.ui.components.ReadReceiptsDetailSheet
import com.chguard.lochat.android.ui.components.ReadReceiptsRow
import com.chguard.lochat.android.ui.components.RoomDetailsSheet
import com.chguard.lochat.android.ui.components.RoomScheduledMessagesSheet
import com.chguard.lochat.android.ui.components.ScheduleMessagePickerSheet
import com.chguard.lochat.android.ui.components.StickerVisual
import com.chguard.lochat.android.ui.components.SwipeToReplyBox
import com.chguard.lochat.android.ui.components.ZoomableMediaLightbox
import com.chguard.lochat.android.ui.components.buildRichMessageText
import com.chguard.lochat.android.ui.components.rememberMentionInlineContent
import com.chguard.lochat.android.ui.theme.LocalLoChatColors
import com.chguard.lochat.android.ui.theme.loChatUsernameColor
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private val QuickReactions = listOf("👍", "❤️", "😂", "😍", "😢", "🔥", "🎉", "🙏")

private val chatTimeHhMmFmt = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
}
private val chatDateDayMonthFmt = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("dd 'tháng' MM", Locale.getDefault())
}
private val chatDateFullFmt = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
}

private fun localEpochDay(tsMs: Long): Long {
    val offset = TimeZone.getDefault().getOffset(tsMs).toLong()
    return (tsMs + offset) / 86_400_000L
}

private data class ActiveVideoPlayback(
    val title: String,
    val mxcUrl: String,
    val encryptedFile: EncryptedFileInfo?,
    val mimeType: String,
    val localPreviewUri: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRoomScreen(
    session: UserSession?,
    room: RoomSummary?,
    allRooms: List<RoomSummary>,
    members: List<RoomMember>,
    messages: List<TimelineMessage>,
    scheduledMessages: List<ScheduledMessageItem> = emptyList(),
    ignoredUserIds: Set<String> = emptySet(),
    initialUnreadEventId: String? = null,
    stickerPacks: List<StickerPack>,
    savedTelegramBotToken: String,
    isImportingStickers: Boolean,
    directorySearchResults: List<RoomMember>,
    isSearchingDirectory: Boolean,
    replyingTo: TimelineMessage?,
    editingMessage: TimelineMessage?,
    snackbarHostState: SnackbarHostState,
    resolveMxc: (String?, Int?, Int?) -> String?,
    resolveMedia: (String?, Int?, Int?, EncryptedFileInfo?, String?) -> String?,
    onFetchCustomUsername: suspend (String) -> String = { "" },
    onFetchMemberDevices: suspend (String) -> List<UserDeviceSecurityInfo> = { emptyList() },
    onGetSharedRooms: (String) -> List<RoomSummary> = { emptyList() },
    onFetchRemoteMediaBytes: suspend (String?, EncryptedFileInfo?, String) -> ByteArray? = { _, _, _ -> null },
    onPrepareMediaUri: suspend (String, EncryptedFileInfo?, String, String?) -> Result<Uri>,
    onBack: () -> Unit,
    onOpenRoom: (String) -> Unit = {},
    onStartRoomCall: (Boolean) -> Unit = {},
    onStartMemberDirectCall: (RoomMember, Boolean) -> Unit = { _, _ -> },
    onSetMemberPowerLevel: (RoomMember, Int) -> Unit = { _, _ -> },
    onBanMember: (RoomMember) -> Unit = {},
    onToggleIgnoreMember: (RoomMember) -> Unit = {},
    onSendMessage: (String, List<MentionCandidate>) -> Unit,
    onSendSticker: (StickerItem) -> Unit,
    onOpenStickerImportDialog: () -> Unit,
    onDeleteStickerPack: (String) -> Unit,
    onSaveMessageMediaAsSticker: (String, String?, String?, EncryptedFileInfo?, String) -> Unit,
    onSaveLightboxToGallery: (LightboxMediaItem) -> Unit,
    onShareLightboxItem: (LightboxMediaItem) -> Unit,
    onCreatePoll: (String, List<String>, Boolean, Int, Boolean) -> Unit,
    onVotePoll: (String, List<String>) -> Unit,
    onEndPoll: (String) -> Unit,
    onSendLocation: (String, Double, Double) -> Unit,
    onTypingChange: (Boolean) -> Unit,
    onAttachUri: (Uri) -> Unit,
    onReplySelect: (TimelineMessage?) -> Unit,
    onStartEdit: (TimelineMessage) -> Unit,
    onCancelEdit: () -> Unit,
    onReactionToggle: (String, String) -> Unit,
    onTogglePin: (String) -> Unit,
    onUnsendMessage: (String) -> Unit,
    onForwardMessage: (String, TimelineMessage) -> Unit,
    onShareExternally: (TimelineMessage) -> Unit,
    onOpenUrlOrTarget: (String) -> Unit,
    onToggleMuteRoom: () -> Unit,
    onUpdateRoomAvatar: (Uri) -> Unit,
    onSearchDirectoryUsers: (String) -> Unit,
    onInviteUser: (String) -> Unit,
    onKickMember: (RoomMember) -> Unit,
    onUpdateRoomInfo: (String, String) -> Unit,
    onLeaveRoom: () -> Unit,
    onOpenDirectChat: (RoomMember) -> Unit,
    onLoadOlder: ((Boolean) -> Unit) -> Unit,
    e2eeStatus: E2eeStatus = E2eeStatus.Locked,
    e2eeDebugReport: String? = null,
    onDismissE2eeDebugReport: () -> Unit = {},
    onRetryDecryptLocked: () -> Unit = {},
    onUnlockE2ee: (String) -> Unit = {},
    onScheduleMessage: (String, List<MentionCandidate>, Long) -> Unit = { _, _, _ -> },
    onCancelScheduledMessage: (String) -> Unit = {},
    onRescheduleMessage: (String, Long) -> Unit = { _, _ -> },
    onSendScheduledNow: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val inputFocusRequester = remember { FocusRequester() }
    val extendedColors = LocalLoChatColors.current

    var draftField by remember(room?.roomId) { mutableStateOf(TextFieldValue("")) }
    val activeMentions = remember(room?.roomId) { mutableStateListOf<MentionCandidate>() }

    var showEmojiPicker by rememberSaveable { mutableStateOf(false) }
    var openPickerInStickerTab by rememberSaveable { mutableStateOf(false) }
    var showAttachmentTools by rememberSaveable { mutableStateOf(false) }
    var showCreatePollSheet by rememberSaveable { mutableStateOf(false) }
    var showLocationDialog by rememberSaveable { mutableStateOf(false) }
    var showSchedulePickerSheet by rememberSaveable { mutableStateOf(false) }
    var showScheduledQueueSheet by rememberSaveable { mutableStateOf(false) }
    var showE2eeUnlockSheet by rememberSaveable { mutableStateOf(false) }
    var reschedulingTarget by remember { mutableStateOf<ScheduledMessageItem?>(null) }
    var showRoomDetails by rememberSaveable { mutableStateOf(false) }
    var showInRoomSearch by rememberSaveable { mutableStateOf(false) }
    var inRoomQuery by rememberSaveable { mutableStateOf("") }
    var isLoadingOlder by remember(room?.roomId) { mutableStateOf(false) }
    var pendingPrependAnchor by remember(room?.roomId) { mutableStateOf<Pair<String, Int>?>(null) }
    var lastHeadEventId by remember(room?.roomId) { mutableStateOf(messages.firstOrNull()?.eventId) }
    var lastEmptyLoadAtMs by remember(room?.roomId) { mutableLongStateOf(0L) }
    val hasMoreHistory = room?.hasMoreHistory == true

    var selectedActionMessage by remember { mutableStateOf<TimelineMessage?>(null) }
    var forwardingMessage by remember { mutableStateOf<TimelineMessage?>(null) }
    var inspectedMember by remember { mutableStateOf<RoomMember?>(null) }
    var inspectedReaders by remember { mutableStateOf<List<ReadReceiptUser>?>(null) }
    var lightboxItems by remember { mutableStateOf<List<LightboxMediaItem>>(emptyList()) }
    var lightboxInitialIdx by remember { mutableIntStateOf(0) }
    var activeVideo by remember { mutableStateOf<ActiveVideoPlayback?>(null) }

    val myPowerLevel = remember(members, session?.userId) {
        members.firstOrNull { it.userId == session?.userId }?.powerLevel ?: 0
    }

    // Collect all viewable room photos so Lightbox supports horizontal swiping across timeline images
    val roomLightboxCatalog = remember(messages) {
        val list = ArrayList<LightboxMediaItem>()
        messages.forEach { msg ->
            when (val c = msg.content) {
                is MessageContent.Image -> {
                    val full = c.localPreviewUri
                        ?: resolveMedia(c.mxcUrl, null, null, c.encryptedFile, c.mimeType)
                    if (!full.isNullOrBlank()) {
                        list.add(
                            LightboxMediaItem(
                                id = msg.eventId,
                                title = c.caption ?: c.body,
                                senderName = msg.senderName,
                                timestamp = msg.timestamp,
                                fullUrl = full,
                                mxcUrl = c.mxcUrl,
                                encryptedFile = c.encryptedFile,
                                mimeType = c.mimeType,
                            )
                        )
                    }
                }
                is MessageContent.Gallery -> {
                    c.items.forEachIndexed { i, item ->
                        if (item.itemType != "m.video" && !item.mimeType.startsWith("video/")) {
                            val full = resolveMedia(item.mxcUrl, null, null, item.encryptedFile, item.mimeType)
                            if (!full.isNullOrBlank()) {
                                list.add(
                                    LightboxMediaItem(
                                        id = "${msg.eventId}_$i",
                                        title = c.caption.ifBlank { item.body },
                                        senderName = msg.senderName,
                                        timestamp = msg.timestamp,
                                        fullUrl = full,
                                        mxcUrl = item.mxcUrl,
                                        encryptedFile = item.encryptedFile,
                                        mimeType = item.mimeType,
                                    )
                                )
                            }
                        }
                    }
                }
                is MessageContent.Notice -> {
                    if (!c.mxcUrl.isNullOrBlank()) {
                        val full = resolveMedia(c.mxcUrl, null, null, c.encryptedFile, c.mimeType)
                        if (!full.isNullOrBlank()) {
                            list.add(
                                LightboxMediaItem(
                                    id = "${msg.eventId}_n0",
                                    title = c.cardTitle ?: c.body,
                                    senderName = msg.senderName,
                                    timestamp = msg.timestamp,
                                    fullUrl = full,
                                    mxcUrl = c.mxcUrl,
                                    encryptedFile = c.encryptedFile,
                                    mimeType = c.mimeType,
                                )
                            )
                        }
                    }
                    c.inlineImages.forEachIndexed { idx, img ->
                        val full = img.mxcUrl?.let { resolveMedia(it, null, null, img.encryptedFile, img.mimeType) }
                            ?: img.httpUrl
                        if (!full.isNullOrBlank()) {
                            list.add(
                                LightboxMediaItem(
                                    id = "${msg.eventId}_ni_$idx",
                                    title = img.alt.ifBlank { c.cardTitle ?: "Hình ảnh thông báo" },
                                    senderName = msg.senderName,
                                    timestamp = msg.timestamp,
                                    fullUrl = full,
                                    mxcUrl = img.mxcUrl,
                                    encryptedFile = img.encryptedFile,
                                    mimeType = img.mimeType,
                                )
                            )
                        }
                    }
                }
                is MessageContent.Text -> {
                    c.inlineImages.forEachIndexed { idx, img ->
                        val full = img.mxcUrl?.let { resolveMedia(it, null, null, img.encryptedFile, img.mimeType) }
                            ?: img.httpUrl
                        if (!full.isNullOrBlank()) {
                            list.add(
                                LightboxMediaItem(
                                    id = "${msg.eventId}_ti_$idx",
                                    title = img.alt.ifBlank { "Hình ảnh" },
                                    senderName = msg.senderName,
                                    timestamp = msg.timestamp,
                                    fullUrl = full,
                                    mxcUrl = img.mxcUrl,
                                    encryptedFile = img.encryptedFile,
                                    mimeType = img.mimeType,
                                )
                            )
                        }
                    }
                }
                else -> Unit
            }
        }
        list
    }

    fun openImageInLightbox(fullUrl: String, fallbackTitle: String) {
        val existingIdx = roomLightboxCatalog.indexOfFirst { it.fullUrl == fullUrl }
        if (existingIdx >= 0) {
            lightboxItems = roomLightboxCatalog
            lightboxInitialIdx = existingIdx
        } else {
            lightboxItems = listOf(LightboxMediaItem(id = fullUrl, title = fallbackTitle, fullUrl = fullUrl))
            lightboxInitialIdx = 0
        }
    }

    BackHandler {
        when {
            lightboxItems.isNotEmpty() -> lightboxItems = emptyList()
            activeVideo != null -> activeVideo = null
            showEmojiPicker -> showEmojiPicker = false
            showAttachmentTools -> showAttachmentTools = false
            showInRoomSearch -> {
                showInRoomSearch = false
                inRoomQuery = ""
            }
            editingMessage != null -> {
                onCancelEdit()
                draftField = TextFieldValue("")
            }
            else -> onBack()
        }
    }

    LaunchedEffect(editingMessage?.eventId) {
        val editMsg = editingMessage
        if (editMsg != null && editMsg.content is MessageContent.Text) {
            val txt = editMsg.content.body
            draftField = TextFieldValue(txt, selection = TextRange(txt.length))
            showEmojiPicker = false
            showAttachmentTools = false
            runCatching { inputFocusRequester.requestFocus() }
        }
    }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            showAttachmentTools = false
            onAttachUri(uri)
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            showAttachmentTools = false
            onAttachUri(uri)
        }
    }

    val displayedMessages = remember(messages, showInRoomSearch, inRoomQuery) {
        val q = inRoomQuery.trim()
        if (!showInRoomSearch || q.isEmpty()) {
            messages
        } else {
            messages.filter { msg ->
                when (val c = msg.content) {
                    is MessageContent.Text -> c.body.contains(q, ignoreCase = true)
                    is MessageContent.Notice -> (c.cardTitle.orEmpty() + " " + c.body).contains(q, ignoreCase = true)
                    is MessageContent.Image -> (c.caption ?: c.body).contains(q, ignoreCase = true)
                    is MessageContent.Video -> (c.caption ?: c.body).contains(q, ignoreCase = true)
                    is MessageContent.Poll -> c.question.contains(q, ignoreCase = true)
                    is MessageContent.FileAttachment -> c.fileName.contains(q, ignoreCase = true)
                    else -> false
                } || msg.senderName.contains(q, ignoreCase = true)
            }
        }
    }

    // Instant Frame-0 positioning: start directly at first unread message (or bottom if all read)
    // with ZERO top-to-bottom scroll animation on room entry!
    val initialLazyIndex = remember(room?.roomId) {
        if (messages.isEmpty()) {
            0
        } else {
            val unreadIdx = initialUnreadEventId?.let { target ->
                messages.indexOfFirst { it.eventId == target }
            } ?: -1
            if (unreadIdx >= 0) (unreadIdx + 1) else messages.size
        }
    }
    val listState = key(room?.roomId) {
        rememberLazyListState(initialFirstVisibleItemIndex = initialLazyIndex)
    }
    var initialScrollSettled by remember(room?.roomId) { mutableStateOf(messages.isNotEmpty()) }
    var lastSeenTailEventId by remember(room?.roomId) { mutableStateOf(messages.lastOrNull()?.eventId) }

    val isAtBottom by remember(listState, displayedMessages) {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            displayedMessages.isEmpty() || lastVisible >= displayedMessages.lastIndex
        }
    }

    LaunchedEffect(room?.roomId, displayedMessages.size, displayedMessages.lastOrNull()?.eventId) {
        if (showInRoomSearch || displayedMessages.isEmpty()) return@LaunchedEffect
        val currentTailId = displayedMessages.lastOrNull()?.eventId
        if (!initialScrollSettled) {
            val unreadIdx = initialUnreadEventId?.let { target ->
                displayedMessages.indexOfFirst { it.eventId == target }
            } ?: -1
            val targetIdx = if (unreadIdx >= 0) (unreadIdx + 1) else displayedMessages.size
            listState.scrollToItem(targetIdx)
            initialScrollSettled = true
            lastSeenTailEventId = currentTailId
        } else if (currentTailId != null && currentTailId != lastSeenTailEventId) {
            val isNewTailOutgoing = displayedMessages.lastOrNull()?.isOutgoing == true
            lastSeenTailEventId = currentTailId
            if (isNewTailOutgoing || isAtBottom) {
                listState.animateScrollToItem(displayedMessages.size)
            }
        }
    }

    val imeBottomPx = WindowInsets.ime.getBottom(density)
    LaunchedEffect(imeBottomPx > 0) {
        if (imeBottomPx > 0 && displayedMessages.isNotEmpty() && !showInRoomSearch && isAtBottom) {
            listState.scrollToItem(displayedMessages.size)
        }
    }

    LaunchedEffect(room?.roomId, listState, initialScrollSettled, showInRoomSearch, hasMoreHistory) {
        if (!initialScrollSettled || showInRoomSearch || !hasMoreHistory) return@LaunchedEffect
        snapshotFlow {
            Triple(listState.firstVisibleItemIndex, listState.isScrollInProgress, displayedMessages.size)
        }
            .distinctUntilChanged()
            .collect { (firstIdx, _, count) ->
                if (firstIdx <= 2 &&
                    count > 0 &&
                    !isLoadingOlder &&
                    (System.currentTimeMillis() - lastEmptyLoadAtMs) > 2500L
                ) {
                    val firstMsgItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index >= 1 }
                    val msgIdx = ((firstMsgItem?.index ?: 1) - 1).coerceIn(0, displayedMessages.lastIndex)
                    val anchorId = displayedMessages.getOrNull(msgIdx)?.eventId
                    val anchorOffset = if (firstMsgItem != null && firstMsgItem.offset < 0) -firstMsgItem.offset else 0
                    pendingPrependAnchor = anchorId?.let { it to anchorOffset }
                    isLoadingOlder = true
                    onLoadOlder { loadedAny ->
                        isLoadingOlder = false
                        if (!loadedAny) {
                            pendingPrependAnchor = null
                            lastEmptyLoadAtMs = System.currentTimeMillis()
                        }
                    }
                }
            }
    }

    LaunchedEffect(displayedMessages.firstOrNull()?.eventId, displayedMessages.size) {
        val newHeadId = displayedMessages.firstOrNull()?.eventId
        val anchor = pendingPrependAnchor
        if (anchor != null && newHeadId != null && newHeadId != lastHeadEventId) {
            val newMsgIdx = displayedMessages.indexOfFirst { it.eventId == anchor.first }
            if (newMsgIdx >= 0) {
                listState.scrollToItem(newMsgIdx + 1, anchor.second.coerceAtLeast(0))
            }
            pendingPrependAnchor = null
        }
        lastHeadEventId = newHeadId
    }

    val activeMentionToken: Pair<Int, String>? = remember(draftField.text, draftField.selection) {
        extractMentionTokenAtCursor(draftField.text, draftField.selection.start)
    }

    val mentionSuggestions: List<MentionCandidate> = remember(activeMentionToken, members, room?.isDirect, session?.userId) {
        val tokenPair = activeMentionToken ?: return@remember emptyList()
        val query = tokenPair.second.trim()
        val candidates = ArrayList<MentionCandidate>()
        if (room?.isDirect != true && ("room".startsWith(query, ignoreCase = true) || query.isEmpty())) {
            candidates.add(
                MentionCandidate(
                    userId = MentionCandidate.ROOM_MENTION_ID,
                    displayName = "room",
                    isRoomMention = true,
                )
            )
        }
        members
            .filter { m ->
                m.userId != session?.userId &&
                    (query.isEmpty() ||
                        m.displayName.contains(query, ignoreCase = true) ||
                        m.customUsername.contains(query, ignoreCase = true))
            }
            .take(8)
            .forEach { m ->
                candidates.add(
                    MentionCandidate(
                        userId = m.userId,
                        displayName = m.displayName,
                        avatarMxc = m.avatarMxc,
                        customUsername = m.customUsername,
                    )
                )
            }
        candidates
    }

    fun insertMentionCandidate(candidate: MentionCandidate) {
        val currentText = draftField.text
        val cursor = draftField.selection.start.coerceIn(0, currentText.length)
        val tokenInfo = extractMentionTokenAtCursor(currentText, cursor)
        val startReplace = tokenInfo?.first ?: cursor
        val insertLabel = if (candidate.isRoomMention) "@room " else "@${candidate.displayName} "
        val newText = buildString {
            append(currentText.substring(0, startReplace))
            append(insertLabel)
            if (cursor < currentText.length) {
                append(currentText.substring(cursor))
            }
        }
        if (activeMentions.none { it.userId == candidate.userId }) {
            activeMentions.add(candidate)
        }
        val newCursor = startReplace + insertLabel.length
        draftField = TextFieldValue(newText, selection = TextRange(newCursor))
    }

    fun insertEmojiAtCursor(emoji: String) {
        val text = draftField.text
        val start = draftField.selection.min.coerceIn(0, text.length)
        val end = draftField.selection.max.coerceIn(0, text.length)
        val next = text.substring(0, start) + emoji + text.substring(end)
        val nextCursor = start + emoji.length
        draftField = TextFieldValue(next, selection = TextRange(nextCursor))
    }

    fun deleteLastCharacterAtCursor() {
        val text = draftField.text
        if (text.isEmpty()) return
        val start = draftField.selection.min.coerceIn(0, text.length)
        val end = draftField.selection.max.coerceIn(0, text.length)
        if (start != end) {
            val next = text.substring(0, start) + text.substring(end)
            draftField = TextFieldValue(next, selection = TextRange(start))
            return
        }
        if (start == 0) return
        val prevOffset = Character.offsetByCodePoints(text, start, -1)
        val next = text.substring(0, prevOffset) + text.substring(start)
        draftField = TextFieldValue(next, selection = TextRange(prevOffset))
    }

    fun scrollToEventId(targetId: String) {
        val idx = displayedMessages.indexOfFirst { it.eventId == targetId }
        if (idx >= 0) {
            scope.launch {
                listState.animateScrollToItem(idx + 1)
            }
        }
    }

    fun handleMentionPillClick(targetToken: String) {
        val clean = targetToken.trim().removePrefix("@")
        val matched = members.firstOrNull {
            it.userId.equals(targetToken, ignoreCase = true) ||
                it.displayName.equals(clean, ignoreCase = true) ||
                (it.customUsername.isNotBlank() && it.customUsername.removePrefix("@").equals(clean, ignoreCase = true)) ||
                it.randomLocalpart.equals(clean, ignoreCase = true)
        }
        if (matched != null) {
            inspectedMember = matched
        } else if (targetToken.startsWith("@") && targetToken.contains(":")) {
            inspectedMember = RoomMember(
                userId = targetToken,
                displayName = targetToken.removePrefix("@").substringBefore(":"),
            )
        }
    }

    fun handleInRoomUrlOrTarget(rawUrl: String) {
        val extracted = MatrixClientEngine.extractLoChatOrMatrixTarget(rawUrl)
        if (extracted != null && extracted.startsWith("@")) {
            handleMentionPillClick(extracted)
            return
        }
        onOpenUrlOrTarget(rawUrl)
    }

    val dmPartnerMember = remember(room?.isDirect, room?.dmPartnerId, members, session?.userId) {
        if (room?.isDirect != true) null
        else members.firstOrNull { it.userId == room.dmPartnerId }
            ?: members.firstOrNull { it.userId != session?.userId }
    }

    val latestPinnedMessage = remember(room?.pinnedEventIds, messages) {
        val lastPinId = room?.pinnedEventIds?.lastOrNull() ?: return@remember null
        messages.firstOrNull { it.eventId == lastPinId }
    }

    val topCutoutInsets = WindowInsets.statusBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    val horizontalCutoutInsets = WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
    val bottomUnionInsets = WindowInsets.ime
        .union(WindowInsets.navigationBars)
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(extendedColors.chatCanvas),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Top Bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.windowInsetsPadding(topCutoutInsets)) {
                    TopAppBar(
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ),
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại")
                            }
                        },
                        title = {
                            var presenceNowMs by remember(room?.roomId) { mutableLongStateOf(System.currentTimeMillis()) }
                            LaunchedEffect(room?.roomId, room?.isDirect) {
                                presenceNowMs = System.currentTimeMillis()
                                if (room?.isDirect == true) {
                                    while (true) {
                                        delay(30_000L)
                                        presenceNowMs = System.currentTimeMillis()
                                    }
                                }
                            }
                            val dmPresenceUi = if (room?.isDirect == true) {
                                resolvePresenceUi(
                                    serverPresence = room.partnerPresence,
                                    serverLastActiveAgoMs = room.partnerLastActiveAgoMs,
                                    serverUpdatedAtMs = room.partnerPresenceUpdatedAtMs,
                                    lastActivityMs = room.partnerLastActivityMs,
                                    nowMs = presenceNowMs,
                                )
                            } else {
                                null
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showRoomDetails = true }
                                    .padding(vertical = 2.dp),
                            ) {
                                LoChatAvatar(
                                    title = room?.name ?: "Cuộc trò chuyện",
                                    resolvedAvatarUrl = resolveMxc(room?.avatarMxc, 96, 96),
                                    size = 38.dp,
                                    showOnlineIndicator = dmPresenceUi?.isOnline == true,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = room?.name ?: "Cuộc trò chuyện",
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (room?.isMuted == true) {
                                            Spacer(Modifier.width(5.dp))
                                            Icon(
                                                imageVector = Icons.Rounded.NotificationsOff,
                                                contentDescription = "Đã tắt âm",
                                                modifier = Modifier.size(14.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    val dmPresenceText = dmPresenceUi?.statusText.orEmpty()
                                    val subtitle = when {
                                        room?.typingUsers?.isNotEmpty() == true ->
                                            "${room.typingUsers.joinToString(", ")} đang nhập..."
                                        room?.isDirect == true -> listOfNotNull(
                                            dmPartnerMember?.customHandle?.takeIf { it.isNotBlank() },
                                            dmPresenceText.takeIf { it.isNotBlank() },
                                        ).joinToString(" • ")
                                        room != null -> "${members.size.coerceAtLeast(room.memberCount)} thành viên"
                                        else -> ""
                                    }
                                    if (subtitle.isNotBlank()) {
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = when {
                                                room?.typingUsers?.isNotEmpty() == true -> MaterialTheme.colorScheme.primary
                                                dmPresenceUi?.isOnline == true -> extendedColors.onlineBadge
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        },
                        actions = {
                            IconButton(onClick = { onStartRoomCall(false) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Call,
                                    contentDescription = "Gọi thoại",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            IconButton(onClick = { onStartRoomCall(true) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Videocam,
                                    contentDescription = "Gọi video",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            IconButton(onClick = {
                                showInRoomSearch = !showInRoomSearch
                                if (!showInRoomSearch) inRoomQuery = ""
                            }) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "Tìm trong phòng",
                                    tint = if (showInRoomSearch) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { showRoomDetails = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = "Thông tin phòng",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )

                    AnimatedVisibility(visible = showInRoomSearch) {
                        OutlinedTextField(
                            value = inRoomQuery,
                            onValueChange = { inRoomQuery = it },
                            placeholder = {
                                Text("Tìm trong phòng...", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            trailingIcon = {
                                IconButton(onClick = {
                                    inRoomQuery = ""
                                    showInRoomSearch = false
                                }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Đóng")
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }

                    if (latestPinnedMessage != null && !showInRoomSearch) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { scrollToEventId(latestPinnedMessage.eventId) },
                        ) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PushPin,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Tin nhắn ghim (${room?.pinnedEventIds?.size ?: 1})",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = when (val pc = latestPinnedMessage.content) {
                                            is MessageContent.Text -> pc.body
                                            is MessageContent.Notice -> pc.cardTitle ?: pc.body
                                            is MessageContent.Image -> "📷 ${pc.caption ?: pc.body}"
                                            is MessageContent.Video -> "🎬 ${pc.caption ?: pc.body}"
                                            is MessageContent.Poll -> "📊 ${pc.question}"
                                            is MessageContent.Gallery -> "🖼️ ${pc.caption.ifBlank { "${pc.items.size} ảnh" }}"
                                            is MessageContent.FileAttachment -> "📎 ${pc.fileName}"
                                            else -> "Tin nhắn"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                }
            }

            // 2. Message Timeline Viewport
            val memberById = remember(members) { members.associateBy { it.userId } }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(horizontalCutoutInsets)
                    .consumeWindowInsets(bottomUnionInsets),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    item(key = "load_older_header", contentType = "load_older_header") {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = isLoadingOlder,
                            enter = fadeIn(tween(180)) + expandVertically(tween(220)),
                            exit = fadeOut(tween(160)) + shrinkVertically(tween(200)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                                    tonalElevation = 1.dp,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Đang tải tin nhắn cũ...",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        if (!isLoadingOlder) {
                            Spacer(Modifier.height(4.dp))
                        }
                    }

                    itemsIndexed(
                        items = displayedMessages,
                        key = { _, m -> m.eventId },
                        contentType = { _, m -> m.content::class.simpleName },
                    ) { index, message ->
                        val prevMsg = displayedMessages.getOrNull(index - 1)
                        val nextMsg = displayedMessages.getOrNull(index + 1)

                        val showDateHeader = prevMsg == null || !isSameDay(prevMsg.timestamp, message.timestamp)
                        val groupedWithPrev = !showDateHeader &&
                            prevMsg != null &&
                            prevMsg.senderId == message.senderId &&
                            abs(message.timestamp - prevMsg.timestamp) < 180_000L
                        val groupedWithNext = nextMsg != null &&
                            isSameDay(message.timestamp, nextMsg.timestamp) &&
                            nextMsg.senderId == message.senderId &&
                            abs(nextMsg.timestamp - message.timestamp) < 180_000L

                        val isFirstUnread = !showInRoomSearch &&
                            initialUnreadEventId != null &&
                            message.eventId == initialUnreadEventId

                        if (showDateHeader) {
                            DateSeparatorChip(timestampMs = message.timestamp)
                        } else if (!isFirstUnread) {
                            Spacer(Modifier.height(if (groupedWithPrev) 2.dp else 9.dp))
                        }

                        if (isFirstUnread) {
                            UnreadMessagesDividerChip()
                        }

                        val senderMember = memberById[message.senderId]
                        val canSwipeReply = message.content !is MessageContent.Redacted &&
                            message.content !is MessageContent.EncryptedLocked

                        SwipeToReplyBox(
                            enabled = canSwipeReply,
                            onSwipeReply = {
                                onReplySelect(message)
                                runCatching { inputFocusRequester.requestFocus() }
                                keyboardController?.show()
                            },
                        ) {
                            MessageBubbleRow(
                                message = message,
                                senderCustomHandle = senderMember?.customHandle.orEmpty(),
                                members = members,
                                myUserId = session?.userId.orEmpty(),
                                myDisplayName = session?.displayName.orEmpty(),
                                myPowerLevel = myPowerLevel,
                                isDirectRoom = room?.isDirect == true,
                                isPinned = room?.pinnedEventIds?.contains(message.eventId) == true,
                                showSenderHeader = !message.isOutgoing && !room?.isDirect.orFalse() && (!groupedWithPrev || isFirstUnread),
                                showSenderAvatar = !message.isOutgoing && !room?.isDirect.orFalse() && !groupedWithNext,
                                resolveMxc = resolveMxc,
                                resolveMedia = resolveMedia,
                                onFetchRemoteMediaBytes = onFetchRemoteMediaBytes,
                                onPrepareMediaUri = onPrepareMediaUri,
                                onLongPress = { selectedActionMessage = message },
                                onInspectSender = {
                                    inspectedMember = senderMember ?: RoomMember(
                                        userId = message.senderId,
                                        displayName = message.senderName,
                                        avatarMxc = message.senderAvatarMxc,
                                    )
                                },
                                onClickReaders = { inspectedReaders = message.readBy },
                                onClickMentionPill = { target -> handleMentionPillClick(target) },
                                onJumpToReply = { replyId -> scrollToEventId(replyId) },
                                onReactToggle = { emoji -> onReactionToggle(message.eventId, emoji) },
                                onPreviewImage = { url, title -> openImageInLightbox(url, title) },
                                onPlayVideo = { playback -> activeVideo = playback },
                                onVotePoll = { selectedIds -> onVotePoll(message.eventId, selectedIds) },
                                onEndPoll = { onEndPoll(message.eventId) },
                                onCallBack = { isVideo -> onStartRoomCall(isVideo) },
                                onOpenUrl = { url -> handleInRoomUrlOrTarget(url) },
                                needsE2eeUnlock = e2eeStatus !is E2eeStatus.Unlocked,
                                onRetryDecryptLocked = onRetryDecryptLocked,
                                onOpenE2eeUnlock = { showE2eeUnlockSheet = true },
                            )
                        }
                    }
                }

                if (!isAtBottom && displayedMessages.size > 6) {
                    SmallFloatingActionButton(
                        onClick = {
                            scope.launch {
                                listState.animateScrollToItem(displayedMessages.size)
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(14.dp),
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Cuộn xuống cuối")
                    }
                }
            }

            // 3. Bottom Composer, Attachment Tools & Emoji/Sticker Panel (0dp gap above keyboard)
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(bottomUnionInsets),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // @Mention Autocomplete Popover
                    AnimatedVisibility(visible = mentionSuggestions.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 4.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 190.dp),
                                    contentPadding = PaddingValues(vertical = 4.dp),
                                ) {
                                    itemsIndexed(mentionSuggestions) { _, candidate ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { insertMentionCandidate(candidate) }
                                                .padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (candidate.isRoomMention) {
                                                Surface(
                                                    color = extendedColors.criticalPillBg,
                                                    shape = CircleShape,
                                                    modifier = Modifier.size(32.dp),
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.AlternateEmail,
                                                            contentDescription = null,
                                                            tint = Color.White,
                                                            modifier = Modifier.size(17.dp),
                                                        )
                                                    }
                                                }
                                            } else {
                                                LoChatAvatar(
                                                    title = candidate.displayName,
                                                    resolvedAvatarUrl = resolveMxc(candidate.avatarMxc, 72, 72),
                                                    size = 32.dp,
                                                )
                                            }
                                            Spacer(Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = if (candidate.isRoomMention) "@room" else candidate.displayName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (candidate.isRoomMention) {
                                                        extendedColors.criticalPillBg
                                                    } else {
                                                        loChatUsernameColor(candidate.userId, extendedColors.isDark)
                                                    },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                val subText = when {
                                                    candidate.isRoomMention -> "Thông báo toàn bộ phòng"
                                                    candidate.customUsername.isNotBlank() ->
                                                        "@${candidate.customUsername.removePrefix("@")}"
                                                    else -> ""
                                                }
                                                if (subText.isNotBlank()) {
                                                    Text(
                                                        text = subText,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (candidate.isRoomMention) {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        } else {
                                                            MaterialTheme.colorScheme.primary
                                                        },
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Reply / Edit Banner
                    if (editingMessage != null || replyingTo != null) {
                        val isEditMode = editingMessage != null
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (isEditMode) Icons.Rounded.Edit else Icons.AutoMirrored.Rounded.Reply,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isEditMode) "Chỉnh sửa tin nhắn" else "Trả lời ${replyingTo?.senderName.orEmpty()}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val bannerBody = when (val bc = (editingMessage ?: replyingTo)?.content) {
                                    is MessageContent.Text -> MatrixClientEngine.cleanBodyLinksAndMentions(bc.body) { uid ->
                                        members.firstOrNull { it.userId.equals(uid, ignoreCase = true) }?.displayName
                                            ?: uid.removePrefix("@").substringBefore(":")
                                    }
                                    is MessageContent.Notice -> bc.cardTitle ?: MatrixClientEngine.cleanBodyLinksAndMentions(bc.body)
                                    is MessageContent.Image -> "📷 ${bc.caption ?: bc.body}"
                                    is MessageContent.Sticker -> "✨ ${bc.body}"
                                    is MessageContent.Video -> "🎬 ${bc.caption ?: bc.body}"
                                    is MessageContent.Poll -> "📊 ${bc.question}"
                                    is MessageContent.Gallery -> "🖼️ ${bc.caption.ifBlank { "${bc.items.size} ảnh" }}"
                                    is MessageContent.FileAttachment -> "📎 ${bc.fileName}"
                                    else -> "Tin nhắn"
                                }
                                Text(
                                    text = bannerBody,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (isEditMode) {
                                        onCancelEdit()
                                        draftField = TextFieldValue("")
                                    } else {
                                        onReplySelect(null)
                                    }
                                },
                                modifier = Modifier.size(26.dp),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Hủy", modifier = Modifier.size(17.dp))
                            }
                        }
                    }

                    // Scheduled Messages Banner (when room has pending/retrying scheduled messages)
                    AnimatedVisibility(visible = scheduledMessages.isNotEmpty()) {
                        val nextScheduled = scheduledMessages.firstOrNull()
                        val nextTimeStr = remember(nextScheduled?.scheduledAtMs) {
                            nextScheduled?.let {
                                SimpleDateFormat("HH:mm dd/MM", Locale.getDefault()).format(Date(it.scheduledAtMs))
                            }.orEmpty()
                        }
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                                    .clickable { showScheduledQueueSheet = true }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${scheduledMessages.size} tin nhắn hẹn giờ • Tiếp theo: $nextTimeStr",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "Xem",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.18f))
                        }
                    }

                    // Expandable Quick Attachment Strip (+ button)
                    AnimatedVisibility(visible = showAttachmentTools) {
                        Column {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ComposerToolChip(
                                    icon = Icons.Rounded.Image,
                                    label = "Ảnh / Video",
                                    onClick = {
                                        mediaPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                        )
                                    },
                                )
                                ComposerToolChip(
                                    icon = Icons.Rounded.AttachFile,
                                    label = "Tệp tin",
                                    onClick = { filePickerLauncher.launch("*/*") },
                                )
                                ComposerToolChip(
                                    icon = Icons.Rounded.Poll,
                                    label = "Bình chọn",
                                    onClick = {
                                        showAttachmentTools = false
                                        showCreatePollSheet = true
                                    },
                                )
                                ComposerToolChip(
                                    icon = Icons.Rounded.AutoAwesome,
                                    label = "Sticker",
                                    onClick = {
                                        showAttachmentTools = false
                                        openPickerInStickerTab = true
                                        showEmojiPicker = true
                                        focusManager.clearFocus(force = true)
                                        keyboardController?.hide()
                                    },
                                )
                                ComposerToolChip(
                                    icon = Icons.Rounded.LocationOn,
                                    label = "Vị trí",
                                    onClick = {
                                        showAttachmentTools = false
                                        showLocationDialog = true
                                    },
                                )
                                if (editingMessage == null) {
                                    ComposerToolChip(
                                        icon = Icons.Rounded.Schedule,
                                        label = "Hẹn giờ",
                                        onClick = {
                                            showAttachmentTools = false
                                            showSchedulePickerSheet = true
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // Sleek Single-Row Composer Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        IconButton(
                            onClick = { showAttachmentTools = !showAttachmentTools },
                            modifier = Modifier
                                .padding(bottom = 3.dp)
                                .size(38.dp),
                        ) {
                            Icon(
                                imageVector = if (showAttachmentTools) Icons.Rounded.Close else Icons.Rounded.Add,
                                contentDescription = "Đính kèm & tiện ích",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }

                        IconButton(
                            onClick = {
                                mediaPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            modifier = Modifier
                                .padding(bottom = 3.dp)
                                .size(38.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = "Ảnh / Video",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(21.dp),
                            )
                        }

                        Spacer(Modifier.width(2.dp))

                        OutlinedTextField(
                            value = draftField,
                            onValueChange = { next ->
                                val wasEmpty = draftField.text.isEmpty()
                                draftField = next
                                if (wasEmpty && next.text.isNotEmpty()) onTypingChange(true)
                                if (!wasEmpty && next.text.isEmpty()) onTypingChange(false)
                            },
                            textStyle = MaterialTheme.typography.bodyMedium,
                            placeholder = {
                                Text(
                                    text = "Nhắn tin...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        val nextShow = !showEmojiPicker
                                        openPickerInStickerTab = false
                                        showEmojiPicker = nextShow
                                        if (nextShow) {
                                            showAttachmentTools = false
                                            focusManager.clearFocus(force = true)
                                            keyboardController?.hide()
                                        } else {
                                            runCatching { inputFocusRequester.requestFocus() }
                                            keyboardController?.show()
                                        }
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = if (showEmojiPicker) Icons.Rounded.Keyboard else Icons.Rounded.EmojiEmotions,
                                        contentDescription = "Emoji & Sticker",
                                        tint = if (showEmojiPicker) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            },
                            maxLines = 4,
                            shape = RoundedCornerShape(22.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f),
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f),
                                unfocusedBorderColor = Color.Transparent,
                                focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(inputFocusRequester)
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        showEmojiPicker = false
                                        showAttachmentTools = false
                                    }
                                },
                        )

                        Spacer(Modifier.width(6.dp))

                        val sendEnabled = draftField.text.trim().isNotEmpty()
                        Surface(
                            color = if (sendEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            contentColor = if (sendEnabled) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            },
                            shape = CircleShape,
                            modifier = Modifier
                                .padding(bottom = 3.dp)
                                .size(42.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    enabled = sendEnabled,
                                    onClick = {
                                        val toSend = draftField.text.trim()
                                        if (toSend.isNotEmpty()) {
                                            val mentionsSnapshot = activeMentions.toList()
                                            draftField = TextFieldValue("")
                                            activeMentions.clear()
                                            onTypingChange(false)
                                            onSendMessage(toSend, mentionsSnapshot)
                                        }
                                    },
                                    onLongClick = {
                                        if (editingMessage == null && draftField.text.trim().isNotEmpty()) {
                                            showSchedulePickerSheet = true
                                        }
                                    },
                                ),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (editingMessage != null) Icons.Rounded.Done else Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Gửi (Nhấn giữ để hẹn giờ)",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = showEmojiPicker) {
                        EmojiPickerPanel(
                            stickerPacks = stickerPacks,
                            isImportingStickers = isImportingStickers,
                            savedTelegramBotToken = savedTelegramBotToken,
                            initialModeSticker = openPickerInStickerTab,
                            onEmojiSelected = { emoji -> insertEmojiAtCursor(emoji) },
                            onStickerSelected = { item ->
                                onSendSticker(item)
                                showEmojiPicker = false
                            },
                            onOpenImportStickerDialog = onOpenStickerImportDialog,
                            onDeleteStickerPack = onDeleteStickerPack,
                            onBackspace = { deleteLastCharacterAtCursor() },
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(bottomUnionInsets)
                .padding(bottom = 64.dp),
        )
    }

    // Read Receipts Detail Sheet
    val readersTarget = inspectedReaders
    if (!readersTarget.isNullOrEmpty()) {
        ReadReceiptsDetailSheet(
            readers = readersTarget,
            resolveMxc = resolveMxc,
            onDismiss = { inspectedReaders = null },
        )
    }

    // Create Poll Sheet
    if (showCreatePollSheet) {
        CreatePollSheet(
            onDismiss = { showCreatePollSheet = false },
            onSubmitPoll = { q, opts, disclosed, maxSel, anon ->
                showCreatePollSheet = false
                onCreatePoll(q, opts, disclosed, maxSel, anon)
            },
        )
    }

    // Quick Share Location Dialog (real device GPS + manual fallback)
    if (showLocationDialog) {
        var locLabel by remember { mutableStateOf("") }
        var coordsInput by remember { mutableStateOf("") }
        var isFetchingLocation by remember { mutableStateOf(false) }
        var locationError by remember { mutableStateOf<String?>(null) }

        fun fetchGpsNow() {
            isFetchingLocation = true
            locationError = null
            requestCurrentDeviceCoordinates(
                context = context,
                onSuccess = { lat, lon ->
                    coordsInput = String.format(Locale.US, "%.6f, %.6f", lat, lon)
                    isFetchingLocation = false
                    locationError = null
                },
                onFailure = { errMsg ->
                    isFetchingLocation = false
                    locationError = errMsg
                },
            )
        }

        val locationPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
        ) { perms ->
            val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (granted) {
                fetchGpsNow()
            } else {
                isFetchingLocation = false
                locationError = "Chưa có quyền vị trí. Bạn có thể cấp quyền hoặc nhập tọa độ thủ công."
            }
        }

        LaunchedEffect(Unit) {
            if (hasLocationPermission(context)) {
                fetchGpsNow()
            }
        }

        val parsedCoords = remember(coordsInput) {
            val parts = coordsInput.split(',')
            val lat = parts.getOrNull(0)?.trim()?.toDoubleOrNull()
            val lon = parts.getOrNull(1)?.trim()?.toDoubleOrNull()
            if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                lat to lon
            } else {
                null
            }
        }

        AlertDialog(
            onDismissRequest = { showLocationDialog = false },
            title = { Text("Chia sẻ vị trí") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = locLabel,
                        onValueChange = { locLabel = it },
                        label = { Text("Tên địa điểm", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("Văn phòng / Điểm hẹn...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                    OutlinedTextField(
                        value = coordsInput,
                        onValueChange = {
                            coordsInput = it
                            locationError = null
                        },
                        label = { Text("Tọa độ (Vĩ độ, Kinh độ)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("Ví dụ: 10.7769, 106.7009", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                    OutlinedButton(
                        onClick = {
                            if (hasLocationPermission(context)) {
                                fetchGpsNow()
                            } else {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                    )
                                )
                            }
                        },
                        enabled = !isFetchingLocation,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        if (isFetchingLocation) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Đang lấy vị trí GPS...")
                        } else {
                            Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Lấy vị trí hiện tại")
                        }
                    }
                    if (!locationError.isNullOrBlank()) {
                        Text(
                            text = locationError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = parsedCoords != null,
                    onClick = {
                        val target = parsedCoords ?: return@Button
                        showLocationDialog = false
                        onSendLocation(locLabel.trim(), target.first, target.second)
                    },
                ) {
                    Text("Gửi vị trí")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLocationDialog = false }) { Text("Hủy") }
            },
        )
    }

    // Full-Screen Native Member Info Page (`mx_UserInfo`)
    val memberTarget = inspectedMember
    if (memberTarget != null) {
        val latestMember = members.firstOrNull { it.userId == memberTarget.userId } ?: memberTarget
        val sharedWithMember = remember(latestMember.userId, allRooms) {
            onGetSharedRooms(latestMember.userId)
        }
        NativeMemberInfoScreen(
            member = latestMember,
            isSelf = latestMember.userId == session?.userId,
            isDirectRoom = room?.isDirect == true,
            isRoomEncrypted = room?.isEncrypted == true,
            myPowerLevel = myPowerLevel,
            isIgnored = ignoredUserIds.contains(latestMember.userId),
            sharedRooms = sharedWithMember,
            roomMessages = messages,
            resolveMxc = resolveMxc,
            resolveMedia = resolveMedia,
            onFetchCustomUsername = onFetchCustomUsername,
            onFetchMemberDevices = onFetchMemberDevices,
            onPreviewImageUrl = { fullUrl, title ->
                openImageInLightbox(fullUrl, title)
            },
            onOpenRoom = { targetRoomId ->
                inspectedMember = null
                onOpenRoom(targetRoomId)
            },
            onMessageMember = {
                val m = latestMember
                inspectedMember = null
                onOpenDirectChat(m)
            },
            onVoiceCallMember = {
                val m = latestMember
                inspectedMember = null
                onStartMemberDirectCall(m, false)
            },
            onVideoCallMember = {
                val m = latestMember
                inspectedMember = null
                onStartMemberDirectCall(m, true)
            },
            onMentionMember = {
                val m = latestMember
                inspectedMember = null
                insertMentionCandidate(
                    MentionCandidate(
                        userId = m.userId,
                        displayName = m.displayName,
                        avatarMxc = m.avatarMxc,
                        customUsername = m.customUsername,
                    )
                )
            },
            onChangeRole = { newPl -> onSetMemberPowerLevel(latestMember, newPl) },
            onToggleIgnore = { onToggleIgnoreMember(latestMember) },
            onKickMember = {
                val m = latestMember
                inspectedMember = null
                onKickMember(m)
            },
            onBanMember = {
                val m = latestMember
                inspectedMember = null
                onBanMember(m)
            },
            onDismiss = { inspectedMember = null },
        )
    }

    // Long-press Message Actions Sheet
    val actionTarget = selectedActionMessage
    if (actionTarget != null) {
        val isPinned = room?.pinnedEventIds?.contains(actionTarget.eventId) == true
        ModalBottomSheet(
            onDismissRequest = { selectedActionMessage = null },
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    QuickReactions.forEach { emoji ->
                        val reacted = actionTarget.myReactionEventIds.containsKey(emoji)
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(
                                    if (reacted) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                )
                                .clickable {
                                    selectedActionMessage = null
                                    onReactionToggle(actionTarget.eventId, emoji)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = emoji, fontSize = 21.sp)
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                )

                ListItem(
                    leadingContent = { Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = null) },
                    headlineContent = { Text("Trả lời") },
                    modifier = Modifier.clickable {
                        selectedActionMessage = null
                        onReplySelect(actionTarget)
                    },
                )

                // 1-Tap Save Sticker or Image to Favorites Sticker Pack
                when (val sc = actionTarget.content) {
                    is MessageContent.Sticker -> {
                        ListItem(
                            leadingContent = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            headlineContent = { Text("Lưu vào kho Sticker yêu thích") },
                            modifier = Modifier.clickable {
                                selectedActionMessage = null
                                onSaveMessageMediaAsSticker(sc.body, sc.mxcUrl, null, sc.encryptedFile, sc.mimeType)
                            },
                        )
                    }
                    is MessageContent.Image -> {
                        ListItem(
                            leadingContent = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            headlineContent = { Text("Lưu ảnh làm Sticker yêu thích") },
                            modifier = Modifier.clickable {
                                selectedActionMessage = null
                                onSaveMessageMediaAsSticker(sc.body, sc.mxcUrl, null, sc.encryptedFile, sc.mimeType)
                            },
                        )
                    }
                    else -> Unit
                }

                if (!actionTarget.isOutgoing && room?.isDirect != true) {
                    ListItem(
                        leadingContent = { Icon(Icons.Rounded.AlternateEmail, contentDescription = null) },
                        headlineContent = { Text("Nhắc tên @${actionTarget.senderName}") },
                        modifier = Modifier.clickable {
                            selectedActionMessage = null
                            insertMentionCandidate(
                                MentionCandidate(
                                    userId = actionTarget.senderId,
                                    displayName = actionTarget.senderName,
                                    avatarMxc = actionTarget.senderAvatarMxc,
                                )
                            )
                        },
                    )
                }

                if (actionTarget.isOutgoing && actionTarget.content is MessageContent.Text) {
                    ListItem(
                        leadingContent = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        headlineContent = { Text("Chỉnh sửa tin nhắn") },
                        modifier = Modifier.clickable {
                            selectedActionMessage = null
                            onStartEdit(actionTarget)
                        },
                    )
                }

                val copyableBody = when (val cc = actionTarget.content) {
                    is MessageContent.Text -> cc.body
                    is MessageContent.Notice -> cc.body
                    is MessageContent.Poll -> cc.question
                    else -> null
                }
                if (!copyableBody.isNullOrBlank()) {
                    ListItem(
                        leadingContent = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                        headlineContent = { Text("Sao chép văn bản") },
                        modifier = Modifier.clickable {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("LoChat", copyableBody))
                            selectedActionMessage = null
                        },
                    )
                }

                if (actionTarget.content !is MessageContent.Redacted &&
                    actionTarget.content !is MessageContent.EncryptedLocked
                ) {
                    ListItem(
                        leadingContent = { Icon(Icons.AutoMirrored.Rounded.Forward, contentDescription = null) },
                        headlineContent = { Text("Chuyển tiếp trong LoChat") },
                        modifier = Modifier.clickable {
                            val target = actionTarget
                            selectedActionMessage = null
                            forwardingMessage = target
                        },
                    )

                    ListItem(
                        leadingContent = { Icon(Icons.Rounded.Share, contentDescription = null) },
                        headlineContent = { Text("Chia sẻ ra ngoài...") },
                        modifier = Modifier.clickable {
                            val target = actionTarget
                            selectedActionMessage = null
                            onShareExternally(target)
                        },
                    )

                    ListItem(
                        leadingContent = { Icon(Icons.Rounded.PushPin, contentDescription = null) },
                        headlineContent = { Text(if (isPinned) "Bỏ ghim tin nhắn" else "Ghim tin nhắn") },
                        modifier = Modifier.clickable {
                            selectedActionMessage = null
                            onTogglePin(actionTarget.eventId)
                        },
                    )
                }

                if ((actionTarget.isOutgoing || myPowerLevel >= 50) && actionTarget.content !is MessageContent.Redacted) {
                    ListItem(
                        leadingContent = {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        headlineContent = {
                            Text("Thu hồi tin nhắn", color = MaterialTheme.colorScheme.error)
                        },
                        modifier = Modifier.clickable {
                            selectedActionMessage = null
                            onUnsendMessage(actionTarget.eventId)
                        },
                    )
                }
            }
        }
    }

    val forwardTarget = forwardingMessage
    if (forwardTarget != null) {
        ForwardMessageSheet(
            rooms = allRooms,
            resolveMxc = resolveMxc,
            onDismiss = { forwardingMessage = null },
            onSelectRoom = { roomId ->
                forwardingMessage = null
                onForwardMessage(roomId, forwardTarget)
            },
        )
    }

    if (showRoomDetails && room != null) {
        RoomDetailsSheet(
            room = room,
            members = members,
            messages = messages,
            myUserId = session?.userId.orEmpty(),
            directorySearchResults = directorySearchResults,
            isSearchingDirectory = isSearchingDirectory,
            resolveMxc = resolveMxc,
            resolveMedia = resolveMedia,
            onDismiss = { showRoomDetails = false },
            onTriggerRoomSearch = { showInRoomSearch = true },
            onStartVoiceCall = { onStartRoomCall(false) },
            onStartVideoCall = { onStartRoomCall(true) },
            onToggleMuteRoom = onToggleMuteRoom,
            onUpdateRoomAvatar = onUpdateRoomAvatar,
            onMentionMember = { member ->
                showRoomDetails = false
                insertMentionCandidate(
                    MentionCandidate(
                        userId = member.userId,
                        displayName = member.displayName,
                        avatarMxc = member.avatarMxc,
                    )
                )
            },
            onMessageMember = { member ->
                showRoomDetails = false
                onOpenDirectChat(member)
            },
            onInspectMember = { member ->
                showRoomDetails = false
                inspectedMember = member
            },
            onKickMember = onKickMember,
            onJumpToMessage = { evId ->
                showRoomDetails = false
                scrollToEventId(evId)
            },
            onUnpinMessage = { evId -> onTogglePin(evId) },
            onSearchDirectory = onSearchDirectoryUsers,
            onInviteUser = onInviteUser,
            onUpdateRoomInfo = onUpdateRoomInfo,
            onPreviewImageUrl = { fullUrl, title -> openImageInLightbox(fullUrl, title) },
            onPlayVideoFromSheet = { title, mxc, enc, mime ->
                activeVideo = ActiveVideoPlayback(
                    title = title,
                    mxcUrl = mxc,
                    encryptedFile = enc,
                    mimeType = mime,
                )
            },
            onShareFileMessage = onShareExternally,
            onOpenExternalLink = { url -> handleInRoomUrlOrTarget(url) },
            onLeaveRoom = {
                showRoomDetails = false
                onLeaveRoom()
            },
        )
    }

    if (lightboxItems.isNotEmpty()) {
        ZoomableMediaLightbox(
            items = lightboxItems,
            initialIndex = lightboxInitialIdx,
            onSaveToGallery = onSaveLightboxToGallery,
            onSaveAsSticker = { item ->
                onSaveMessageMediaAsSticker(
                    item.title,
                    item.mxcUrl,
                    item.fullUrl,
                    item.encryptedFile,
                    item.mimeType,
                )
            },
            onShareItem = onShareLightboxItem,
            onDismiss = { lightboxItems = emptyList() },
        )
    }

    val videoTarget = activeVideo
    if (videoTarget != null) {
        InAppVideoPlayerDialog(
            playback = videoTarget,
            onPrepareVideoUri = onPrepareMediaUri,
            onDismiss = { activeVideo = null },
        )
    }

    if (showSchedulePickerSheet) {
        ScheduleMessagePickerSheet(
            initialText = draftField.text.trim(),
            onDismiss = { showSchedulePickerSheet = false },
            onConfirm = { msgText, scheduledAtMs ->
                val mentionsSnapshot = activeMentions.toList()
                if (draftField.text.trim() == msgText) {
                    draftField = TextFieldValue("")
                    activeMentions.clear()
                    onTypingChange(false)
                }
                showSchedulePickerSheet = false
                onScheduleMessage(msgText, mentionsSnapshot, scheduledAtMs)
            },
        )
    }

    val targetToReschedule = reschedulingTarget
    if (targetToReschedule != null) {
        ScheduleMessagePickerSheet(
            initialText = targetToReschedule.text,
            initialScheduledAtMs = targetToReschedule.scheduledAtMs,
            isRescheduleMode = true,
            onDismiss = { reschedulingTarget = null },
            onConfirm = { _, newTimeMs ->
                reschedulingTarget = null
                onRescheduleMessage(targetToReschedule.id, newTimeMs)
            },
        )
    }

    if (showScheduledQueueSheet) {
        RoomScheduledMessagesSheet(
            items = scheduledMessages,
            onDismiss = { showScheduledQueueSheet = false },
            onAddNew = {
                showScheduledQueueSheet = false
                showSchedulePickerSheet = true
            },
            onSendNow = { id ->
                onSendScheduledNow(id)
                if (scheduledMessages.size <= 1) showScheduledQueueSheet = false
            },
            onReschedule = { item ->
                showScheduledQueueSheet = false
                reschedulingTarget = item
            },
            onCancelItem = { id ->
                onCancelScheduledMessage(id)
                if (scheduledMessages.size <= 1) showScheduledQueueSheet = false
            },
        )
    }

    if (showE2eeUnlockSheet) {
        E2eeUnlockBottomSheet(
            e2eeStatus = e2eeStatus,
            onDismiss = { showE2eeUnlockSheet = false },
            onUnlock = { key ->
                onUnlockE2ee(key)
                showE2eeUnlockSheet = false
            },
        )
    }

    val activeDebugReport = e2eeDebugReport
    if (!activeDebugReport.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = onDismissE2eeDebugReport,
            title = { Text("Log Debug E2EE", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Bấm \"Sao chép log\" hoặc \"Chia sẻ\" rồi gửi lại đoạn log này:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text = activeDebugReport,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                ),
                                modifier = Modifier
                                    .verticalScroll(rememberScrollState())
                                    .padding(10.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("LoChat E2EE Debug Log", activeDebugReport))
                        Toast.makeText(context, "Đã sao chép log debug!", Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Text("Sao chép log")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "LoChat E2EE Debug Log")
                                putExtra(Intent.EXTRA_TEXT, activeDebugReport)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(shareIntent, "Gửi log debug E2EE"))
                            }
                        },
                    ) {
                        Text("Chia sẻ")
                    }
                    TextButton(onClick = onDismissE2eeDebugReport) {
                        Text("Đóng")
                    }
                }
            },
        )
    }
}

@Composable
private fun ComposerToolChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    AssistChip(
        onClick = onClick,
        leadingIcon = {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
        },
        label = { Text(label, maxLines = 1) },
        shape = RoundedCornerShape(12.dp),
    )
}

@Composable
private fun InAppVideoPlayerDialog(
    playback: ActiveVideoPlayback,
    onPrepareVideoUri: suspend (String, EncryptedFileInfo?, String, String?) -> Result<Uri>,
    onDismiss: () -> Unit,
) {
    var readyUri by remember(playback) { mutableStateOf<Uri?>(null) }
    var loadError by remember(playback) { mutableStateOf<String?>(null) }

    LaunchedEffect(playback) {
        readyUri = null
        loadError = null
        onPrepareVideoUri(
            playback.mxcUrl,
            playback.encryptedFile,
            playback.mimeType,
            playback.localPreviewUri,
        ).fold(
            onSuccess = { uri -> readyUri = uri },
            onFailure = { err -> loadError = err.message ?: "Không thể phát video này." },
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            val uri = readyUri
            val err = loadError
            when {
                uri != null -> {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                val controller = MediaController(ctx)
                                controller.setAnchorView(this)
                                setMediaController(controller)
                                setVideoURI(uri)
                                setOnPreparedListener { mp ->
                                    mp.isLooping = false
                                    start()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                err != null -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(text = err, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                else -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Color.White)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Đang tải video...",
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.5f), CircleShape),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Đóng video",
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun DateSeparatorChip(timestampMs: Long) {
    val label = remember(timestampMs) {
        val todayDay = localEpochDay(System.currentTimeMillis())
        val msgDay = localEpochDay(timestampMs)
        val dayDiff = todayDay - msgDay
        when {
            dayDiff == 0L -> "Hôm nay"
            dayDiff == 1L -> "Hôm qua"
            dayDiff in 2L..300L -> chatDateDayMonthFmt.get()!!.format(Date(timestampMs))
            else -> chatDateFullFmt.get()!!.format(Date(timestampMs))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun UnreadMessagesDividerChip() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
        )
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.padding(horizontal = 10.dp),
        ) {
            Text(
                text = "Tin nhắn chưa đọc",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun MessageBubbleRow(
    message: TimelineMessage,
    senderCustomHandle: String,
    members: List<RoomMember>,
    myUserId: String,
    myDisplayName: String,
    myPowerLevel: Int,
    isDirectRoom: Boolean,
    isPinned: Boolean,
    showSenderHeader: Boolean,
    showSenderAvatar: Boolean,
    resolveMxc: (String?, Int?, Int?) -> String?,
    resolveMedia: (String?, Int?, Int?, EncryptedFileInfo?, String?) -> String?,
    onFetchRemoteMediaBytes: suspend (String?, EncryptedFileInfo?, String) -> ByteArray?,
    onPrepareMediaUri: suspend (String, EncryptedFileInfo?, String, String?) -> Result<Uri>,
    onLongPress: () -> Unit,
    onInspectSender: () -> Unit,
    onClickReaders: () -> Unit,
    onClickMentionPill: (String) -> Unit,
    onJumpToReply: (String) -> Unit,
    onReactToggle: (String) -> Unit,
    onPreviewImage: (String, String) -> Unit,
    onPlayVideo: (ActiveVideoPlayback) -> Unit,
    onVotePoll: (List<String>) -> Unit,
    onEndPoll: () -> Unit,
    onCallBack: (Boolean) -> Unit,
    onOpenUrl: (String) -> Unit,
    needsE2eeUnlock: Boolean = false,
    onRetryDecryptLocked: () -> Unit = {},
    onOpenE2eeUnlock: () -> Unit = {},
) {
    val extendedColors = LocalLoChatColors.current

    val mentionsMeOrRoom = !message.isOutgoing && when (val tc = message.content) {
        is MessageContent.Text -> tc.mentionsRoom ||
            tc.mentionedUserIds.contains(myUserId) ||
            (myDisplayName.isNotBlank() && tc.body.contains("@$myDisplayName", ignoreCase = true))
        is MessageContent.Notice -> tc.mentionsRoom || tc.mentionedUserIds.contains(myUserId)
        else -> false
    }

    val isNoticeCard = message.content is MessageContent.Notice
    val isFramelessSticker = message.content is MessageContent.Sticker

    val bubbleColor = when {
        mentionsMeOrRoom -> extendedColors.highlightRowBg
        isNoticeCard -> MaterialTheme.colorScheme.surface
        message.isOutgoing -> extendedColors.selfBubble
        else -> extendedColors.peerBubble
    }

    val bubbleBorder = when {
        mentionsMeOrRoom -> BorderStroke(1.dp, extendedColors.criticalPillBg.copy(alpha = 0.45f))
        isNoticeCard -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
        else -> null
    }

    val bubbleShape = if (message.isOutgoing) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 5.dp)
    } else {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 5.dp, bottomEnd = 18.dp)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.isOutgoing) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!message.isOutgoing && !isDirectRoom) {
            if (showSenderAvatar) {
                LoChatAvatar(
                    title = message.senderName,
                    resolvedAvatarUrl = resolveMxc(message.senderAvatarMxc, 72, 72),
                    size = 30.dp,
                    modifier = Modifier.clickable { onInspectSender() },
                )
            } else {
                Spacer(Modifier.width(30.dp))
            }
            Spacer(Modifier.width(8.dp))
        }

        Column(
            horizontalAlignment = if (message.isOutgoing) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = if (isNoticeCard) 332.dp else 314.dp),
        ) {
            if (isFramelessSticker) {
                val st = message.content as MessageContent.Sticker
                val fullStickerUrl = resolveMedia(st.mxcUrl, null, null, st.encryptedFile, st.mimeType)
                    ?: resolveMedia(st.thumbnailMxcUrl, null, null, st.thumbnailEncryptedFile, st.mimeType)

                if (showSenderHeader) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .padding(bottom = 3.dp, start = 4.dp)
                            .clickable { onInspectSender() },
                    ) {
                        Text(
                            text = message.senderName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = loChatUsernameColor(message.senderId, extendedColors.isDark),
                        )
                        if (senderCustomHandle.isNotBlank() && !message.senderName.equals(senderCustomHandle, ignoreCase = true)) {
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = senderCustomHandle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(172.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .combinedClickable(
                            onClick = {
                                val lowerMime = st.mimeType.lowercase()
                                if (!lowerMime.contains("tgs") && !lowerMime.contains("webm") && !fullStickerUrl.isNullOrBlank()) {
                                    onPreviewImage(fullStickerUrl, st.body)
                                }
                            },
                            onLongClick = onLongPress,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    StickerVisual(
                        localFilePath = st.localPreviewUri,
                        remoteUrl = fullStickerUrl,
                        mimeType = st.mimeType,
                        contentDescription = st.body,
                        modifier = Modifier.fillMaxSize(),
                        onFetchRemoteBytes = {
                            onFetchRemoteMediaBytes(st.mxcUrl, st.encryptedFile, st.mimeType)
                        },
                        onPreparePlayableUri = {
                            onPrepareMediaUri(st.mxcUrl, st.encryptedFile, st.mimeType, st.localPreviewUri).getOrNull()
                        },
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.padding(top = 3.dp),
                ) {
                    MessageMetaTimestampRow(
                        message = message,
                        isPinned = isPinned,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            } else {
                val usesCustomTapGesture = message.content is MessageContent.Text || message.content is MessageContent.Notice
                Surface(
                    color = bubbleColor,
                    border = bubbleBorder,
                    shape = bubbleShape,
                    shadowElevation = 0.6.dp,
                    modifier = if (usesCustomTapGesture) {
                        Modifier
                    } else {
                        Modifier.combinedClickable(
                            onClick = {},
                            onLongClick = onLongPress,
                        )
                    },
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        if (showSenderHeader) {
                            val senderColor = loChatUsernameColor(message.senderId, extendedColors.isDark)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { onInspectSender() },
                            ) {
                                Text(
                                    text = message.senderName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = senderColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (senderCustomHandle.isNotBlank() && !message.senderName.equals(senderCustomHandle, ignoreCase = true)) {
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = senderCustomHandle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                        }

                        if (message.replyTo != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.11f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp)
                                    .clickable { onJumpToReply(message.replyTo.eventId) },
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(38.dp)
                                            .background(MaterialTheme.colorScheme.primary),
                                    )
                                    Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) {
                                        Text(
                                            text = message.replyTo.senderName,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        RichInteractiveTextBody(
                                            body = message.replyTo.body,
                                            formattedBody = message.replyTo.formattedBody,
                                            members = members,
                                            myUserId = myUserId,
                                            myDisplayName = myDisplayName,
                                            resolveMxc = resolveMxc,
                                            maxLines = 2,
                                            textStyle = MaterialTheme.typography.bodyMedium,
                                            onLongPress = onLongPress,
                                            onOpenUrl = onOpenUrl,
                                            onClickMentionPill = onClickMentionPill,
                                            onTapPlainText = { onJumpToReply(message.replyTo.eventId) },
                                        )
                                    }
                                }
                            }
                        }

                        when (val c = message.content) {
                            is MessageContent.Text -> {
                                RichInteractiveTextBody(
                                    body = c.body,
                                    formattedBody = c.formattedBody,
                                    members = members,
                                    myUserId = myUserId,
                                    myDisplayName = myDisplayName,
                                    resolveMxc = resolveMxc,
                                    onLongPress = onLongPress,
                                    onOpenUrl = onOpenUrl,
                                    onClickMentionPill = onClickMentionPill,
                                )
                                if (c.inlineImages.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    InlineHtmlImagesColumn(
                                        images = c.inlineImages,
                                        resolveMedia = resolveMedia,
                                        onPreviewImage = onPreviewImage,
                                    )
                                }
                            }

                            is MessageContent.Notice -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Campaign,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = c.cardTitle ?: "Thông báo",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                if (c.body.isNotBlank() || !c.formattedBody.isNullOrBlank()) {
                                    RichInteractiveTextBody(
                                        body = c.body,
                                        formattedBody = c.formattedBody,
                                        members = members,
                                        myUserId = myUserId,
                                        myDisplayName = myDisplayName,
                                        resolveMxc = resolveMxc,
                                        onLongPress = onLongPress,
                                        onOpenUrl = onOpenUrl,
                                        onClickMentionPill = onClickMentionPill,
                                    )
                                }

                                if (c.cardFields.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                            .padding(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        c.cardFields.forEach { (k, v) ->
                                            Row(modifier = Modifier.fillMaxWidth()) {
                                                if (k.isNotBlank()) {
                                                    Text(
                                                        text = "$k: ",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                }
                                                RichInteractiveTextBody(
                                                    body = v,
                                                    formattedBody = null,
                                                    members = members,
                                                    myUserId = myUserId,
                                                    myDisplayName = myDisplayName,
                                                    resolveMxc = resolveMxc,
                                                    textStyle = MaterialTheme.typography.bodySmall,
                                                    onLongPress = onLongPress,
                                                    onOpenUrl = onOpenUrl,
                                                    onClickMentionPill = onClickMentionPill,
                                                )
                                            }
                                        }
                                    }
                                }

                                if (!c.mxcUrl.isNullOrBlank()) {
                                    val disp = resolveMedia(c.mxcUrl, 1600, 1600, c.encryptedFile, c.mimeType)
                                    val full = resolveMedia(c.mxcUrl, null, null, c.encryptedFile, c.mimeType) ?: disp
                                    if (!disp.isNullOrBlank()) {
                                        Spacer(Modifier.height(8.dp))
                                        ChatImageBox(
                                            modelUrl = disp,
                                            contentDescription = c.cardTitle ?: "Hình ảnh thông báo",
                                            aspectRatio = 1.35f,
                                            onClick = { if (!full.isNullOrBlank()) onPreviewImage(full, c.cardTitle ?: "Thông báo") },
                                        )
                                    }
                                }

                                if (c.inlineImages.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    InlineHtmlImagesColumn(
                                        images = c.inlineImages,
                                        resolveMedia = resolveMedia,
                                        onPreviewImage = onPreviewImage,
                                    )
                                }
                            }

                            is MessageContent.Image -> {
                                val displayUrl = c.localPreviewUri
                                    ?: resolveMedia(c.mxcUrl, 1600, 1600, c.encryptedFile, c.mimeType)
                                    ?: resolveMedia(c.thumbnailMxcUrl, 1080, 1080, c.thumbnailEncryptedFile, c.mimeType)
                                val fullUrl = c.localPreviewUri
                                    ?: resolveMedia(c.mxcUrl, null, null, c.encryptedFile, c.mimeType)
                                    ?: displayUrl
                                val ratio = if (c.width != null && c.height != null && c.width > 0 && c.height > 0) {
                                    (c.width.toFloat() / c.height.toFloat()).coerceIn(0.65f, 1.9f)
                                } else {
                                    1.33f
                                }

                                if (displayUrl != null) {
                                    ChatImageBox(
                                        modelUrl = displayUrl,
                                        contentDescription = c.body,
                                        aspectRatio = ratio,
                                        onClick = {
                                            if (fullUrl != null) onPreviewImage(fullUrl, c.caption ?: c.body)
                                        },
                                    )
                                }
                                if (!c.caption.isNullOrBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    RichInteractiveTextBody(
                                        body = c.caption,
                                        formattedBody = null,
                                        members = members,
                                        myUserId = myUserId,
                                        myDisplayName = myDisplayName,
                                        resolveMxc = resolveMxc,
                                        onLongPress = onLongPress,
                                        onOpenUrl = onOpenUrl,
                                        onClickMentionPill = onClickMentionPill,
                                    )
                                }
                            }

                            is MessageContent.Video -> {
                                val thumbModel: Any? = c.localThumbnailBytes
                                    ?: resolveMedia(c.thumbnailMxcUrl, 640, 640, c.thumbnailEncryptedFile, c.thumbnailMimeType)
                                val ratio = if (c.width != null && c.height != null && c.width > 0 && c.height > 0) {
                                    (c.width.toFloat() / c.height.toFloat()).coerceIn(0.65f, 1.9f)
                                } else {
                                    1.5f
                                }

                                ChatVideoBox(
                                    thumbnailModel = thumbModel,
                                    title = c.body,
                                    durationMs = c.durationMs,
                                    aspectRatio = ratio,
                                    onClick = {
                                        onPlayVideo(
                                            ActiveVideoPlayback(
                                                title = c.body,
                                                mxcUrl = c.mxcUrl,
                                                encryptedFile = c.encryptedFile,
                                                mimeType = c.mimeType,
                                                localPreviewUri = c.localPreviewUri,
                                            )
                                        )
                                    },
                                )
                                if (!c.caption.isNullOrBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    RichInteractiveTextBody(
                                        body = c.caption,
                                        formattedBody = null,
                                        members = members,
                                        myUserId = myUserId,
                                        myDisplayName = myDisplayName,
                                        resolveMxc = resolveMxc,
                                        onLongPress = onLongPress,
                                        onOpenUrl = onOpenUrl,
                                        onClickMentionPill = onClickMentionPill,
                                    )
                                }
                            }

                            is MessageContent.Audio -> {
                                InlineAudioPlayerCard(
                                    audio = c,
                                    onPrepareAudioUri = onPrepareMediaUri,
                                )
                            }

                            is MessageContent.Location -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val targetUri = if (c.latitude != null && c.longitude != null) {
                                                "https://maps.google.com/?q=${c.latitude},${c.longitude}"
                                            } else {
                                                c.geoUri
                                            }
                                            onOpenUrl(targetUri)
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.LocationOn,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(26.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text(
                                                text = c.body,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = "Chạm để mở Bản đồ",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }

                            is MessageContent.Poll -> {
                                PollBubbleCard(
                                    poll = c,
                                    canEndPoll = message.isOutgoing || myPowerLevel >= 50,
                                    onSelectOption = onVotePoll,
                                    onEndPoll = onEndPoll,
                                )
                            }

                            is MessageContent.Gallery -> {
                                GalleryItemsGrid(
                                    items = c.items,
                                    resolveMedia = resolveMedia,
                                    onPreviewImage = onPreviewImage,
                                    onPlayVideo = onPlayVideo,
                                )
                                if (c.caption.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    RichInteractiveTextBody(
                                        body = c.caption,
                                        formattedBody = null,
                                        members = members,
                                        myUserId = myUserId,
                                        myDisplayName = myDisplayName,
                                        resolveMxc = resolveMxc,
                                        onLongPress = onLongPress,
                                        onOpenUrl = onOpenUrl,
                                        onClickMentionPill = onClickMentionPill,
                                    )
                                }
                            }

                            is MessageContent.FileAttachment -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clickable { onLongPress() }
                                        .padding(vertical = 4.dp),
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.size(38.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Description,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = c.fileName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (c.sizeBytes != null && c.sizeBytes > 0) {
                                            Text(
                                                text = formatByteSize(c.sizeBytes),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }

                            is MessageContent.CallEvent -> {
                                CallEventTimelineCard(
                                    callEvent = c,
                                    isOutgoing = message.isOutgoing,
                                    onCallBack = onCallBack,
                                )
                            }

                            is MessageContent.EncryptedLocked -> {
                                val showUnlockLink = needsE2eeUnlock ||
                                    c.failureHint?.contains("Recovery Key", ignoreCase = true) == true
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = if (c.isUnrecoverableHistory) {
                                                "Không thể giải mã tin nhắn cũ (thiếu khóa)"
                                            } else {
                                                "Tin nhắn đang đồng bộ..."
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontStyle = FontStyle.Italic,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "Thử lại",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { onRetryDecryptLocked() }
                                                .padding(horizontal = 4.dp, vertical = 2.dp),
                                        )
                                        if (showUnlockLink) {
                                            Text(
                                                text = "Mở khóa E2EE",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .clickable { onOpenE2eeUnlock() }
                                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    if (!c.failureHint.isNullOrBlank()) {
                                        Text(
                                            text = c.failureHint,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                        )
                                    }
                                }
                            }

                            is MessageContent.Sticker -> Unit

                            MessageContent.Redacted -> {
                                Text(
                                    text = "Tin nhắn đã thu hồi",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Spacer(Modifier.height(2.dp))
                        MessageMetaTimestampRow(
                            message = message,
                            isPinned = isPinned,
                            modifier = Modifier.align(Alignment.End),
                        )
                    }
                }
            }

            if (message.reactions.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 3.dp),
                ) {
                    message.reactions.forEach { (emoji, users) ->
                        val iReacted = message.myReactionEventIds.containsKey(emoji)
                        Surface(
                            color = if (iReacted) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (iReacted) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                },
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.clickable { onReactToggle(emoji) },
                        ) {
                            Text(
                                text = "$emoji ${users.size}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (iReacted) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (iReacted) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }

            // Read Receipt User Icons (`m.receipt` — `.mx_ReadReceiptGroup`)
            if (message.readBy.isNotEmpty()) {
                ReadReceiptsRow(
                    readers = message.readBy,
                    resolveMxc = resolveMxc,
                    onClickReaders = onClickReaders,
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }
    }
}

@Composable
private fun RichInteractiveTextBody(
    body: String,
    formattedBody: String?,
    members: List<RoomMember>,
    myUserId: String,
    myDisplayName: String,
    resolveMxc: (String?, Int?, Int?) -> String?,
    maxLines: Int = Int.MAX_VALUE,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    onLongPress: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onClickMentionPill: (String) -> Unit,
    onTapPlainText: (() -> Unit)? = null,
) {
    val extendedColors = LocalLoChatColors.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val codeSurface = MaterialTheme.colorScheme.surfaceVariant
    val annotated = remember(body, formattedBody, members, myUserId, myDisplayName, extendedColors.isDark) {
        buildRichMessageText(
            body = body,
            formattedBody = formattedBody,
            myUserId = myUserId,
            myDisplayName = myDisplayName,
            isDark = extendedColors.isDark,
            criticalPillBg = extendedColors.criticalPillBg,
            criticalPillFg = extendedColors.criticalPillFg,
            linkColor = primaryColor,
            codeBg = codeSurface,
            members = members,
            enableInlineAvatars = true,
        )
    }
    if (annotated.text.isEmpty()) return
    val inlineContentMap = rememberMentionInlineContent(
        annotated = annotated,
        members = members,
        resolveMxc = resolveMxc,
    )
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = annotated,
        inlineContent = inlineContentMap,
        style = textStyle.copy(
            color = MaterialTheme.colorScheme.onSurface,
        ),
        maxLines = maxLines,
        overflow = if (maxLines < Int.MAX_VALUE) TextOverflow.Ellipsis else TextOverflow.Clip,
        onTextLayout = { textLayout = it },
        modifier = Modifier.pointerInput(annotated) {
            detectTapGestures(
                onLongPress = { onLongPress() },
                onTap = { pos ->
                    val layout = textLayout
                    if (layout != null && pos.y >= 0f && pos.y <= layout.size.height) {
                        val rawOffset = layout.getOffsetForPosition(pos)
                        val line = layout.getLineForOffset(rawOffset.coerceIn(0, annotated.length))
                        val withinLineX = pos.x >= layout.getLineLeft(line) - 6f &&
                            pos.x <= layout.getLineRight(line) + 6f
                        if (withinLineX) {
                            val mentionHit = annotated.getStringAnnotations("MENTION", rawOffset, rawOffset)
                                .firstOrNull { rawOffset < it.end }
                                ?: if (rawOffset > 0) {
                                    annotated.getStringAnnotations("MENTION", rawOffset - 1, rawOffset)
                                        .firstOrNull { (rawOffset - 1) >= it.start && (rawOffset - 1) < it.end }
                                } else null
                            if (mentionHit != null) {
                                onClickMentionPill(mentionHit.item)
                                return@detectTapGestures
                            }

                            val urlHit = annotated.getStringAnnotations("URL", rawOffset, rawOffset)
                                .firstOrNull { rawOffset < it.end }
                                ?: if (rawOffset > 0) {
                                    annotated.getStringAnnotations("URL", rawOffset - 1, rawOffset)
                                        .firstOrNull { (rawOffset - 1) >= it.start && (rawOffset - 1) < it.end }
                                } else null
                            if (urlHit != null) {
                                onOpenUrl(urlHit.item)
                                return@detectTapGestures
                            }
                        }
                    }
                    onTapPlainText?.invoke()
                },
            )
        },
    )
}

@Composable
private fun InlineHtmlImagesColumn(
    images: List<InlineHtmlImage>,
    resolveMedia: (String?, Int?, Int?, EncryptedFileInfo?, String?) -> String?,
    onPreviewImage: (String, String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        images.forEach { img ->
            val previewUrl = img.mxcUrl?.let { resolveMedia(it, 1600, 1600, img.encryptedFile, img.mimeType) }
                ?: img.httpUrl
            val fullUrl = img.mxcUrl?.let { resolveMedia(it, null, null, img.encryptedFile, img.mimeType) }
                ?: img.httpUrl
                ?: previewUrl
            val ratio = if (img.width != null && img.height != null && img.width > 0 && img.height > 0) {
                (img.width.toFloat() / img.height.toFloat()).coerceIn(0.65f, 2.0f)
            } else {
                1.4f
            }
            if (!previewUrl.isNullOrBlank()) {
                ChatImageBox(
                    modelUrl = previewUrl,
                    contentDescription = img.alt.ifBlank { "Hình ảnh thông báo" },
                    aspectRatio = ratio,
                    onClick = {
                        if (!fullUrl.isNullOrBlank()) {
                            onPreviewImage(fullUrl, img.alt.ifBlank { "Hình ảnh thông báo" })
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun MessageMetaTimestampRow(
    message: TimelineMessage,
    isPinned: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isPinned) {
            Icon(
                imageVector = Icons.Rounded.PushPin,
                contentDescription = "Đã ghim",
                modifier = Modifier.size(11.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(3.dp))
        }
        if (message.content is MessageContent.Text && message.content.isEdited) {
            Text(
                text = "đã sửa • ",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            )
        }
        val timeLabel = remember(message.timestamp) {
            chatTimeHhMmFmt.get()!!.format(Date(message.timestamp))
        }
        Text(
            text = timeLabel,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
        )
        if (message.isOutgoing) {
            Spacer(Modifier.width(4.dp))
            when (message.sendStatus) {
                SendStatus.SENDING -> Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = "Đang gửi",
                    modifier = Modifier.size(13.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SendStatus.SENT -> {
                    val isRead = message.isReadByOthers || message.readBy.isNotEmpty()
                    Icon(
                        imageVector = if (isRead) Icons.Rounded.DoneAll else Icons.Rounded.Done,
                        contentDescription = if (isRead) "Đã xem" else "Đã gửi",
                        modifier = Modifier.size(14.dp),
                        tint = if (isRead) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                        },
                    )
                }
                SendStatus.FAILED -> Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Gửi lỗi",
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun ChatVideoBox(
    thumbnailModel: Any?,
    title: String,
    durationMs: Long?,
    aspectRatio: Float,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .heightIn(min = 130.dp, max = 260.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF142124))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (thumbnailModel != null) {
            val ctx = LocalContext.current
            val req = remember(thumbnailModel) {
                ImageRequest.Builder(ctx)
                    .data(thumbnailModel)
                    .crossfade(120)
                    .build()
            }
            AsyncImage(
                model = req,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.22f)),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Videocam,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.35f),
                modifier = Modifier.size(42.dp),
            )
        }

        Surface(
            color = Color.Black.copy(alpha = 0.62f),
            shape = CircleShape,
            modifier = Modifier.size(50.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Phát video",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
        }

        if (durationMs != null && durationMs > 0L) {
            Surface(
                color = Color.Black.copy(alpha = 0.68f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp),
            ) {
                Text(
                    text = formatDurationMs(durationMs),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun ChatImageBox(
    modelUrl: String,
    contentDescription: String,
    aspectRatio: Float,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val request = remember(modelUrl) {
        ImageRequest.Builder(context)
            .data(modelUrl)
            .crossfade(150)
            .build()
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .heightIn(min = 120.dp, max = 260.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f))
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Medium,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun GalleryItemsGrid(
    items: List<MediaGalleryItem>,
    resolveMedia: (String?, Int?, Int?, EncryptedFileInfo?, String?) -> String?,
    onPreviewImage: (String, String) -> Unit,
    onPlayVideo: (ActiveVideoPlayback) -> Unit,
) {
    if (items.size == 1) {
        val single = items[0]
        val ratio = if (single.width != null && single.height != null && single.width > 0 && single.height > 0) {
            (single.width.toFloat() / single.height.toFloat()).coerceIn(0.65f, 1.9f)
        } else {
            1.33f
        }
        if (single.itemType == "m.video" || single.mimeType.startsWith("video/")) {
            val thumbUrl = resolveMedia(single.thumbnailMxcUrl, 600, 600, single.thumbnailEncryptedFile, "image/jpeg")
            ChatVideoBox(
                thumbnailModel = thumbUrl,
                title = single.body,
                durationMs = single.durationMs,
                aspectRatio = ratio,
                onClick = {
                    onPlayVideo(
                        ActiveVideoPlayback(
                            title = single.body,
                            mxcUrl = single.mxcUrl,
                            encryptedFile = single.encryptedFile,
                            mimeType = single.mimeType,
                        )
                    )
                },
            )
        } else {
            val thumbOrFull = resolveMedia(single.mxcUrl, 1600, 1600, single.encryptedFile, single.mimeType)
                ?: resolveMedia(single.thumbnailMxcUrl, 1080, 1080, single.thumbnailEncryptedFile, single.mimeType)
            val fullUrl = resolveMedia(single.mxcUrl, null, null, single.encryptedFile, single.mimeType) ?: thumbOrFull
            if (thumbOrFull != null) {
                ChatImageBox(
                    modelUrl = thumbOrFull,
                    contentDescription = single.body,
                    aspectRatio = ratio,
                    onClick = { if (fullUrl != null) onPreviewImage(fullUrl, single.body) },
                )
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.chunked(2).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                rowItems.forEach { item ->
                    val isVideoItem = item.itemType == "m.video" || item.mimeType.startsWith("video/")
                    Box(modifier = Modifier.weight(1f)) {
                        if (isVideoItem) {
                            val thumbUrl = resolveMedia(item.thumbnailMxcUrl, 400, 400, item.thumbnailEncryptedFile, "image/jpeg")
                            ChatVideoBox(
                                thumbnailModel = thumbUrl,
                                title = item.body,
                                durationMs = item.durationMs,
                                aspectRatio = 1f,
                                onClick = {
                                    onPlayVideo(
                                        ActiveVideoPlayback(
                                            title = item.body,
                                            mxcUrl = item.mxcUrl,
                                            encryptedFile = item.encryptedFile,
                                            mimeType = item.mimeType,
                                        )
                                    )
                                },
                            )
                        } else {
                            val thumbUrl = resolveMedia(item.mxcUrl, 1080, 1080, item.encryptedFile, item.mimeType)
                                ?: resolveMedia(item.thumbnailMxcUrl, 800, 800, item.thumbnailEncryptedFile, item.mimeType)
                            val fullUrl = resolveMedia(item.mxcUrl, null, null, item.encryptedFile, item.mimeType) ?: thumbUrl
                            if (thumbUrl != null) {
                                ChatImageBox(
                                    modelUrl = thumbUrl,
                                    contentDescription = item.body,
                                    aspectRatio = 1f,
                                    onClick = { if (fullUrl != null) onPreviewImage(fullUrl, item.body) },
                                )
                            }
                        }
                    }
                }
                if (rowItems.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

private fun extractMentionTokenAtCursor(text: String, cursorPos: Int): Pair<Int, String>? {
    if (text.isEmpty() || cursorPos <= 0 || cursorPos > text.length) return null
    val beforeCursor = text.substring(0, cursorPos)
    val atIdx = beforeCursor.lastIndexOf('@')
    if (atIdx < 0) return null
    if (atIdx > 0 && !beforeCursor[atIdx - 1].isWhitespace()) return null
    val query = beforeCursor.substring(atIdx + 1)
    if (query.contains('\n') || query.length > 28) return null
    return atIdx to query
}

private fun isSameDay(ts1: Long, ts2: Long): Boolean = localEpochDay(ts1) == localEpochDay(ts2)

private fun formatDurationMs(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(1L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

private fun formatByteSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

private fun Boolean?.orFalse(): Boolean = this == true

private fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private fun requestCurrentDeviceCoordinates(
    context: Context,
    onSuccess: (Double, Double) -> Unit,
    onFailure: (String) -> Unit,
) {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    if (lm == null) {
        onFailure("Thiết bị không hỗ trợ dịch vụ vị trí.")
        return
    }
    if (!hasLocationPermission(context)) {
        onFailure("Chưa được cấp quyền truy cập vị trí.")
        return
    }

    val candidateProviders = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add("fused")
        add(LocationManager.GPS_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
        add(LocationManager.PASSIVE_PROVIDER)
    }.filter { p -> runCatching { lm.isProviderEnabled(p) }.getOrDefault(false) }

    var bestLast: Location? = null
    for (p in candidateProviders) {
        val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
        if (bestLast == null || loc.time > bestLast.time) {
            bestLast = loc
        }
    }
    val nowMs = System.currentTimeMillis()
    if (bestLast != null && (nowMs - bestLast.time) < 120_000L) {
        onSuccess(bestLast.latitude, bestLast.longitude)
        return
    }

    val primaryProvider = candidateProviders.firstOrNull { it != LocationManager.PASSIVE_PROVIDER }
        ?: candidateProviders.firstOrNull()
    if (primaryProvider == null) {
        if (bestLast != null) {
            onSuccess(bestLast.latitude, bestLast.longitude)
        } else {
            onFailure("Vui lòng bật GPS / Vị trí trên thiết bị rồi thử lại.")
        }
        return
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        runCatching {
            lm.getCurrentLocation(
                primaryProvider,
                null,
                ContextCompat.getMainExecutor(context),
            ) { loc ->
                val resolved = loc ?: bestLast
                if (resolved != null) {
                    onSuccess(resolved.latitude, resolved.longitude)
                } else {
                    onFailure("Không lấy được tọa độ GPS hiện tại.")
                }
            }
        }.onFailure {
            if (bestLast != null) {
                onSuccess(bestLast.latitude, bestLast.longitude)
            } else {
                onFailure("Không lấy được tọa độ GPS hiện tại.")
            }
        }
    } else {
        if (bestLast != null) {
            onSuccess(bestLast.latitude, bestLast.longitude)
        } else {
            runCatching {
                lm.requestSingleUpdate(
                    primaryProvider,
                    object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            onSuccess(location.latitude, location.longitude)
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                        override fun onProviderEnabled(provider: String) = Unit
                        override fun onProviderDisabled(provider: String) {
                            onFailure("GPS đã bị tắt.")
                        }
                    },
                    context.mainLooper,
                )
            }.onFailure {
                onFailure("Không lấy được tọa độ GPS hiện tại.")
            }
        }
    }
}
