package com.chguard.lochat.android.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Poll
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.chguard.lochat.android.data.model.EncryptedFileInfo
import com.chguard.lochat.android.data.model.MessageContent
import com.chguard.lochat.android.data.model.RoomMember
import com.chguard.lochat.android.data.model.RoomSummary
import com.chguard.lochat.android.data.model.TimelineMessage
import com.chguard.lochat.android.data.model.resolvePresenceUi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class RoomMediaGridEntry(
    val key: String,
    val eventId: String,
    val title: String,
    val senderName: String,
    val timestamp: Long,
    val previewUrl: String,
    val fullUrl: String,
    val isVideo: Boolean = false,
    val mxcUrl: String? = null,
    val encryptedFile: EncryptedFileInfo? = null,
    val mimeType: String = "image/jpeg",
    val durationMs: Long? = null,
)

private data class SharedLinkEntry(
    val key: String,
    val eventId: String,
    val url: String,
    val senderName: String,
    val timestamp: Long,
)

private val RoomUrlExtractRegex = Regex(
    """(?:https?://|www\.)[^\s<>"]+|\b(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\.)+(?:com|vn|net|org|io|online|app|dev|me|edu|gov|xyz|vip|top|club|pro|site|live|fun|store|shop|tech|cloud|work|space|link|click|page|info|biz|asia|co|cc|tv|gg|ai|bot|chat|im|ly|to|sh|so|us|uk|sg|jp|kr|cn|ru|de|fr|au|ca|id|th|ph|my|tw|hk)(?::\d{2,5})?(?:/[^\s<>"]*)?""",
    RegexOption.IGNORE_CASE,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomDetailsSheet(
    room: RoomSummary,
    members: List<RoomMember>,
    messages: List<TimelineMessage>,
    myUserId: String,
    directorySearchResults: List<RoomMember>,
    isSearchingDirectory: Boolean,
    resolveMxc: (String?, Int?, Int?) -> String?,
    resolveMedia: (String?, Int?, Int?, EncryptedFileInfo?, String?) -> String?,
    onDismiss: () -> Unit,
    onTriggerRoomSearch: () -> Unit,
    onStartVoiceCall: () -> Unit = {},
    onStartVideoCall: () -> Unit = {},
    onToggleMuteRoom: () -> Unit,
    onUpdateRoomAvatar: (Uri) -> Unit,
    onMentionMember: (RoomMember) -> Unit,
    onMessageMember: (RoomMember) -> Unit,
    onInspectMember: (RoomMember) -> Unit = {},
    onKickMember: (RoomMember) -> Unit,
    onJumpToMessage: (String) -> Unit,
    onUnpinMessage: (String) -> Unit,
    onSearchDirectory: (String) -> Unit,
    onInviteUser: (String) -> Unit,
    onUpdateRoomInfo: (String, String) -> Unit,
    onPreviewImageUrl: (String, String) -> Unit,
    onPlayVideoFromSheet: (String, String, EncryptedFileInfo?, String) -> Unit,
    onShareFileMessage: (TimelineMessage) -> Unit,
    onOpenExternalLink: (String) -> Unit,
    onLeaveRoom: () -> Unit,
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var memberFilter by remember { mutableStateOf("") }
    var showEditDialog by remember { mutableStateOf(false) }
    var showInviteDialog by remember { mutableStateOf(false) }
    var showRoomQrDialog by remember { mutableStateOf(false) }
    var showLeaveConfirm by remember { mutableStateOf(false) }
    var topicExpanded by remember { mutableStateOf(false) }

    val myPowerLevel = remember(members, myUserId) {
        members.firstOrNull { it.userId == myUserId }?.powerLevel ?: 0
    }
    val canModerate = !room.isDirect && myPowerLevel >= 50

    val roomAvatarLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) onUpdateRoomAvatar(uri)
    }

    val sharedMedia = remember(messages) {
        val list = ArrayList<RoomMediaGridEntry>()
        messages.asReversed().forEach { msg ->
            when (val c = msg.content) {
                is MessageContent.Image -> {
                    val prev = resolveMedia(c.mxcUrl, 400, 400, c.encryptedFile, c.mimeType)
                    val full = resolveMedia(c.mxcUrl, null, null, c.encryptedFile, c.mimeType) ?: prev
                    if (prev != null && full != null) {
                        list.add(
                            RoomMediaGridEntry(
                                key = msg.eventId,
                                eventId = msg.eventId,
                                title = c.body,
                                senderName = msg.senderName,
                                timestamp = msg.timestamp,
                                previewUrl = prev,
                                fullUrl = full,
                                mxcUrl = c.mxcUrl,
                                encryptedFile = c.encryptedFile,
                                mimeType = c.mimeType,
                            )
                        )
                    }
                }
                is MessageContent.Video -> {
                    val prev = resolveMedia(c.thumbnailMxcUrl, 400, 400, c.thumbnailEncryptedFile, c.thumbnailMimeType)
                        ?: ""
                    list.add(
                        RoomMediaGridEntry(
                            key = msg.eventId,
                            eventId = msg.eventId,
                            title = c.body,
                            senderName = msg.senderName,
                            timestamp = msg.timestamp,
                            previewUrl = prev,
                            fullUrl = prev,
                            isVideo = true,
                            mxcUrl = c.mxcUrl,
                            encryptedFile = c.encryptedFile,
                            mimeType = c.mimeType,
                            durationMs = c.durationMs,
                        )
                    )
                }
                is MessageContent.Gallery -> {
                    c.items.forEachIndexed { idx, item ->
                        val isVid = item.itemType == "m.video" || item.mimeType.startsWith("video/")
                        val prev = resolveMedia(item.thumbnailMxcUrl, 400, 400, item.thumbnailEncryptedFile, item.mimeType)
                            ?: if (!isVid) resolveMedia(item.mxcUrl, 400, 400, item.encryptedFile, item.mimeType) else ""
                        val full = if (!isVid) {
                            resolveMedia(item.mxcUrl, null, null, item.encryptedFile, item.mimeType) ?: prev
                        } else prev
                        if (prev != null && full != null) {
                            list.add(
                                RoomMediaGridEntry(
                                    key = "${msg.eventId}_$idx",
                                    eventId = msg.eventId,
                                    title = item.body,
                                    senderName = msg.senderName,
                                    timestamp = msg.timestamp,
                                    previewUrl = prev,
                                    fullUrl = full,
                                    isVideo = isVid,
                                    mxcUrl = item.mxcUrl,
                                    encryptedFile = item.encryptedFile,
                                    mimeType = item.mimeType,
                                    durationMs = item.durationMs,
                                )
                            )
                        }
                    }
                }
                is MessageContent.Notice -> {
                    c.inlineImages.forEachIndexed { idx, img ->
                        val resolved = img.mxcUrl?.let { resolveMedia(it, 600, 600, img.encryptedFile, img.mimeType) }
                            ?: img.httpUrl
                        val full = img.mxcUrl?.let { resolveMedia(it, null, null, img.encryptedFile, img.mimeType) }
                            ?: img.httpUrl
                        if (resolved != null && full != null) {
                            list.add(
                                RoomMediaGridEntry(
                                    key = "${msg.eventId}_ni_$idx",
                                    eventId = msg.eventId,
                                    title = img.alt.ifBlank { "Ảnh thông báo" },
                                    senderName = msg.senderName,
                                    timestamp = msg.timestamp,
                                    previewUrl = resolved,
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

    val sharedFiles = remember(messages) {
        messages.asReversed().filter {
            it.content is MessageContent.FileAttachment || it.content is MessageContent.Audio
        }
    }

    val sharedLinks = remember(messages) {
        val out = ArrayList<SharedLinkEntry>()
        val seen = HashSet<String>()
        messages.asReversed().forEach { msg ->
            val raw = when (val c = msg.content) {
                is MessageContent.Text -> "${c.body} ${c.formattedBody.orEmpty()}"
                is MessageContent.Notice -> "${c.body} ${c.formattedBody.orEmpty()}"
                else -> ""
            }
            if (raw.isNotBlank()) {
                RoomUrlExtractRegex.findAll(raw).forEachIndexed { i, m ->
                    val url = m.value.trimEnd('.', ',', ')', ']')
                    if (com.chguard.lochat.android.data.network.MatrixClientEngine.extractLoChatOrMatrixTarget(url)?.startsWith("@") != true &&
                        seen.add("${msg.eventId}|$url")
                    ) {
                        out.add(SharedLinkEntry("${msg.eventId}_l$i", msg.eventId, url, msg.senderName, msg.timestamp))
                    }
                }
            }
        }
        out
    }

    val pinnedMessages = remember(room.pinnedEventIds, messages) {
        val map = messages.associateBy { it.eventId }
        room.pinnedEventIds.mapNotNull { map[it] }
    }

    val roomPolls = remember(messages) {
        messages.asReversed().filter { it.content is MessageContent.Poll }
    }

    val roomPermalink = remember(room.roomId, room.canonicalAlias) {
        val target = room.canonicalAlias.ifBlank { room.roomId }
        "https://app.lochat.com/#/room/$target"
    }

    val dmPartnerMember = remember(room.isDirect, room.dmPartnerId, members, myUserId) {
        if (!room.isDirect) null
        else members.firstOrNull { it.userId == room.dmPartnerId }
            ?: members.firstOrNull { it.userId != myUserId }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Room Avatar (tappable for group avatar upload)
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clickable(enabled = !room.isDirect) {
                        roomAvatarLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
            ) {
                LoChatAvatar(
                    title = room.name,
                    resolvedAvatarUrl = resolveMxc(room.avatarMxc, 180, 180),
                    size = 72.dp,
                    showOnlineIndicator = room.isDirect && resolvePresenceUi(
                        room.partnerPresence,
                        room.partnerLastActiveAgoMs,
                        room.partnerPresenceUpdatedAtMs,
                        room.partnerLastActivityMs,
                    ).isOnline,
                )
                if (!room.isDirect) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(24.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = "Đổi ảnh nhóm",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            ) {
                Text(
                    text = room.name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!room.isDirect) {
                    IconButton(
                        onClick = { showEditDialog = true },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Sửa tên & mô tả",
                            modifier = Modifier.size(17.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (dmPartnerMember != null && dmPartnerMember.customHandle.isNotBlank()) {
                Text(
                    text = dmPartnerMember.customHandle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clickable { onInspectMember(dmPartnerMember) },
                )
            }

            // Status Badges (E2EE, Public/Alias)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                if (room.isEncrypted) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Mã hóa đầu cuối",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                if (room.isPublic || room.canonicalAlias.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = room.canonicalAlias.ifBlank { "Công khai" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (room.topic.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = room.topic,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = if (topicExpanded) 8 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 28.dp)
                        .clickable { topicExpanded = !topicExpanded },
                )
            }

            Spacer(Modifier.height(14.dp))

            // Quick Action Buttons Row (Telegram / LoChat style)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                QuickRoomActionItem(
                    icon = Icons.Rounded.Call,
                    label = "Gọi thoại",
                    onClick = {
                        onDismiss()
                        onStartVoiceCall()
                    },
                )
                QuickRoomActionItem(
                    icon = Icons.Rounded.Videocam,
                    label = "Gọi Video",
                    onClick = {
                        onDismiss()
                        onStartVideoCall()
                    },
                )
                QuickRoomActionItem(
                    icon = Icons.Rounded.Search,
                    label = "Tìm tin",
                    onClick = {
                        onDismiss()
                        onTriggerRoomSearch()
                    },
                )
                QuickRoomActionItem(
                    icon = if (room.isMuted) Icons.Rounded.NotificationsOff else Icons.Rounded.NotificationsActive,
                    label = if (room.isMuted) "Đã tắt âm" else "Thông báo",
                    onClick = onToggleMuteRoom,
                )
                if (!room.isDirect) {
                    QuickRoomActionItem(
                        icon = Icons.Rounded.PersonAdd,
                        label = "Thêm",
                        onClick = {
                            onSearchDirectory("")
                            showInviteDialog = true
                        },
                    )
                } else {
                    QuickRoomActionItem(
                        icon = Icons.Rounded.QrCode2,
                        label = "QR",
                        onClick = { showRoomQrDialog = true },
                    )
                }
                QuickRoomActionItem(
                    icon = Icons.AutoMirrored.Rounded.ExitToApp,
                    label = if (room.isDirect) "Xóa chat" else "Rời nhóm",
                    tint = MaterialTheme.colorScheme.error,
                    onClick = { showLeaveConfirm = true },
                )
            }

            Spacer(Modifier.height(12.dp))

            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 12.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Thành viên (${members.size.coerceAtLeast(room.memberCount)})", maxLines = 1) },
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Ảnh & Video (${sharedMedia.size})", maxLines = 1) },
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Tệp (${sharedFiles.size})", maxLines = 1) },
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    text = { Text("Link (${sharedLinks.size})", maxLines = 1) },
                )
                Tab(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    text = { Text("Ghim & Poll (${pinnedMessages.size + roomPolls.size})", maxLines = 1) },
                )
            }

            when (selectedTab) {
                0 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 200.dp, max = 330.dp),
                    ) {
                        if (members.size > 5) {
                            OutlinedTextField(
                                value = memberFilter,
                                onValueChange = { memberFilter = it },
                                placeholder = { Text("Lọc thành viên...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                trailingIcon = if (memberFilter.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { memberFilter = "" }, modifier = Modifier.size(26.dp)) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Xóa", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }

                        val filteredMembers = remember(members, memberFilter) {
                            val q = memberFilter.trim().removePrefix("@")
                            if (q.isEmpty()) members
                            else members.filter {
                                it.displayName.contains(q, ignoreCase = true) ||
                                    it.customUsername.contains(q, ignoreCase = true) ||
                                    it.userId.contains(q, ignoreCase = true)
                            }
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 6.dp),
                        ) {
                            items(filteredMembers, key = { it.userId }) { member ->
                                val isMe = member.userId == myUserId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onInspectMember(member) }
                                        .padding(horizontal = 18.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    LoChatAvatar(
                                        title = member.displayName,
                                        resolvedAvatarUrl = resolveMxc(member.avatarMxc, 96, 96),
                                        size = 40.dp,
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = if (isMe) "${member.displayName} (Bạn)" else member.displayName,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (member.powerLevel >= 50) {
                                                Spacer(Modifier.width(6.dp))
                                                Surface(
                                                    color = MaterialTheme.colorScheme.primaryContainer,
                                                    shape = RoundedCornerShape(6.dp),
                                                ) {
                                                    Text(
                                                        text = if (member.powerLevel >= 100) "Quản trị" else "Điều phối",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        }
                                        if (member.customHandle.isNotBlank()) {
                                            Text(
                                                text = member.customHandle,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }

                                    if (!isMe) {
                                        IconButton(onClick = { onMentionMember(member) }, modifier = Modifier.size(34.dp)) {
                                            Icon(
                                                imageVector = Icons.Rounded.AlternateEmail,
                                                contentDescription = "Tag tên",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        if (!room.isDirect) {
                                            IconButton(onClick = { onMessageMember(member) }, modifier = Modifier.size(34.dp)) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ChatBubbleOutline,
                                                    contentDescription = "Nhắn riêng",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                        if (canModerate && member.powerLevel < myPowerLevel) {
                                            IconButton(onClick = { onKickMember(member) }, modifier = Modifier.size(34.dp)) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PersonRemove,
                                                    contentDescription = "Mời ra khỏi nhóm",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    if (sharedMedia.isEmpty()) {
                        EmptyRoomTabPlaceholder("Chưa có hình ảnh hoặc video nào trong phòng")
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 200.dp, max = 330.dp),
                        ) {
                            items(sharedMedia, key = { it.key }) { media ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF182228))
                                        .clickable {
                                            if (media.isVideo && !media.mxcUrl.isNullOrBlank()) {
                                                onPlayVideoFromSheet(
                                                    media.title,
                                                    media.mxcUrl,
                                                    media.encryptedFile,
                                                    media.mimeType,
                                                )
                                            } else if (media.fullUrl.isNotBlank()) {
                                                onPreviewImageUrl(media.fullUrl, media.title)
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (media.previewUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = media.previewUrl,
                                            contentDescription = media.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    if (media.isVideo) {
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.6f),
                                            shape = CircleShape,
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PlayArrow,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    if (sharedFiles.isEmpty()) {
                        EmptyRoomTabPlaceholder("Chưa có tệp đính kèm nào được chia sẻ")
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 200.dp, max = 330.dp),
                        ) {
                            items(sharedFiles, key = { it.eventId }) { msg ->
                                val fName = when (val c = msg.content) {
                                    is MessageContent.FileAttachment -> c.fileName
                                    is MessageContent.Audio -> c.body
                                    else -> "Tệp"
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpToMessage(msg.eventId) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Description,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = fName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${msg.senderName} • ${
                                                    SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(msg.timestamp))
                                                }",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        IconButton(onClick = { onShareFileMessage(msg) }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Share,
                                                contentDescription = "Chia sẻ tệp",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    if (sharedLinks.isEmpty()) {
                        EmptyRoomTabPlaceholder("Chưa có liên kết nào được chia sẻ")
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 200.dp, max = 330.dp),
                        ) {
                            items(sharedLinks, key = { it.key }) { item ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenExternalLink(item.url) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Link,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.url,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${item.senderName} • ${
                                                    SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(item.timestamp))
                                                }",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                4 -> {
                    if (pinnedMessages.isEmpty() && roomPolls.isEmpty()) {
                        EmptyRoomTabPlaceholder("Chưa có tin nhắn ghim hoặc bình chọn nào")
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 200.dp, max = 330.dp),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(pinnedMessages, key = { "pin_${it.eventId}" }) { pMsg ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpToMessage(pMsg.eventId) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PushPin,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = pMsg.senderName,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = when (val pc = pMsg.content) {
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
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        TextButton(onClick = { onUnpinMessage(pMsg.eventId) }) {
                                            Text("Bỏ ghim")
                                        }
                                    }
                                }
                            }

                            items(roomPolls, key = { "poll_${it.eventId}" }) { pollMsg ->
                                val poll = pollMsg.content as MessageContent.Poll
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpToMessage(pollMsg.eventId) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Poll,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = poll.question,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${poll.totalVoters} người bầu • ${if (poll.isEnded) "Đã đóng" else "Đang mở"}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog) {
        var nameInput by remember { mutableStateOf(room.name) }
        var topicInput by remember { mutableStateOf(room.topic) }
        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            title = { Text("Thông tin nhóm") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Tên nhóm", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                    OutlinedTextField(
                        value = topicInput,
                        onValueChange = { topicInput = it },
                        label = { Text("Mô tả nhóm", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEditDialog = false
                        onUpdateRoomInfo(nameInput.trim(), topicInput.trim())
                    },
                    enabled = nameInput.trim().isNotEmpty(),
                ) {
                    Text("Lưu")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) { Text("Hủy") }
            },
        )
    }

    if (showInviteDialog) {
        var query by remember { mutableStateOf("") }
        LaunchedEffect(Unit) { onSearchDirectory("") }

        AlertDialog(
            onDismissRequest = { showInviteDialog = false },
            title = { Text("Thêm thành viên") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = {
                            query = it
                            onSearchDirectory(it.trim())
                        },
                        placeholder = { Text("Tên hoặc @tài_khoản...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Rounded.PersonSearch, contentDescription = null) },
                        trailingIcon = if (isSearchingDirectory) {
                            { CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp) }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    val candidates = remember(directorySearchResults, members) {
                        val existingIds = members.map { it.userId }.toSet()
                        directorySearchResults.filterNot { existingIds.contains(it.userId) }
                    }

                    LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                        items(candidates, key = { it.userId }) { user ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        showInviteDialog = false
                                        onInviteUser(user.userId)
                                    }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LoChatAvatar(
                                    title = user.displayName,
                                    resolvedAvatarUrl = resolveMxc(user.avatarMxc, 80, 80),
                                    size = 36.dp,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(user.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (user.customHandle.isNotBlank()) {
                                        Text(user.customHandle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showInviteDialog = false
                        onInviteUser(query.trim())
                    },
                    enabled = query.trim().isNotEmpty(),
                ) {
                    Text("Mời")
                }
            },
            dismissButton = {
                TextButton(onClick = { showInviteDialog = false }) { Text("Đóng") }
            },
        )
    }

    if (showRoomQrDialog) {
        val qrBitmap = remember(roomPermalink) { generateQrBitmap(roomPermalink, 560) }
        AlertDialog(
            onDismissRequest = { showRoomQrDialog = false },
            title = { Text(room.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (qrBitmap != null) {
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.size(200.dp),
                        ) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = "QR phòng",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(10.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = roomPermalink,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "Tham gia \"${room.name}\" trên LoChat: $roomPermalink")
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Chia sẻ liên kết phòng"))
                }) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Chia sẻ")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("LoChat Room", roomPermalink))
                    showRoomQrDialog = false
                }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Sao chép")
                }
            },
        )
    }

    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            title = { Text(if (room.isDirect) "Xóa cuộc trò chuyện?" else "Rời khỏi nhóm?") },
            text = { Text("Bạn có chắc chắn muốn rời khỏi \"${room.name}\"?") },
            confirmButton = {
                Button(
                    onClick = {
                        showLeaveConfirm = false
                        onLeaveRoom()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Xác nhận")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveConfirm = false }) { Text("Hủy") }
            },
        )
    }
}

@Composable
private fun QuickRoomActionItem(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        FilledTonalIconButton(
            onClick = onClick,
            modifier = Modifier.size(42.dp),
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptyRoomTabPlaceholder(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForwardMessageSheet(
    rooms: List<RoomSummary>,
    resolveMxc: (String?, Int?, Int?) -> String?,
    onDismiss: () -> Unit,
    onSelectRoom: (String) -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    val candidates = remember(rooms, filter) {
        val q = filter.trim()
        rooms.filter { !it.isInvite && (q.isEmpty() || it.name.contains(q, ignoreCase = true)) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .imePadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Forward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text("Chuyển tiếp đến", style = MaterialTheme.typography.titleLarge)
            }

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("Tìm người nhận hoặc nhóm...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 340.dp),
            ) {
                items(candidates, key = { it.roomId }) { target ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectRoom(target.roomId) }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LoChatAvatar(
                            title = target.name,
                            resolvedAvatarUrl = resolveMxc(target.avatarMxc, 96, 96),
                            size = 42.dp,
                            showOnlineIndicator = target.isDirect && resolvePresenceUi(
                                target.partnerPresence,
                                target.partnerLastActiveAgoMs,
                                target.partnerPresenceUpdatedAtMs,
                                target.partnerLastActivityMs,
                            ).isOnline,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = target.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (target.isDirect) "Trò chuyện cá nhân" else "${target.memberCount} thành viên",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 62.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                    )
                }
            }
        }
    }
}

/**
 * Rich Member Profile BottomSheet opened when tapping a member row, sender avatar/name, or `@Mention` pill:
 * - Highlights user-defined Custom ID (`@username`) first
 * - Shows original Matrix ID (`@00xxxx:lochat.com`) ONLY here as supplementary info with 1-tap Copy
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemberProfileSheet(
    member: RoomMember,
    isSelf: Boolean,
    resolveMxc: (String?, Int?, Int?) -> String?,
    onFetchCustomUsername: suspend (String) -> String,
    onPreviewAvatar: (String, String) -> Unit,
    onMentionMember: () -> Unit,
    onMessageMember: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var liveCustomUsername by remember(member.userId, member.customUsername) {
        mutableStateOf(member.customUsername)
    }

    LaunchedEffect(member.userId) {
        if (liveCustomUsername.isBlank()) {
            val fetched = onFetchCustomUsername(member.userId)
            if (fetched.isNotBlank()) {
                liveCustomUsername = fetched
            }
        }
    }

    val effectiveCustomHandle = if (liveCustomUsername.isNotBlank()) {
        "@${liveCustomUsername.removePrefix("@")}"
    } else {
        ""
    }
    val avatarPreview = resolveMxc(member.avatarMxc, 240, 240)
    val avatarFull = resolveMxc(member.avatarMxc, null, null) ?: avatarPreview

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LoChatAvatar(
                title = member.displayName,
                resolvedAvatarUrl = avatarPreview,
                size = 84.dp,
                modifier = if (!avatarFull.isNullOrBlank()) {
                    Modifier.clickable { onPreviewAvatar(avatarFull, member.displayName) }
                } else {
                    Modifier
                },
            )

            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (isSelf) "${member.displayName} (Bạn)" else member.displayName,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                if (member.powerLevel >= 50) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = if (member.powerLevel >= 100) "Quản trị" else "Điều phối",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Primary Custom ID Card
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = effectiveCustomHandle.isNotBlank()) {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Custom ID", effectiveCustomHandle))
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ID người dùng",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = effectiveCustomHandle.ifBlank { "Chưa đặt ID cá nhân" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (effectiveCustomHandle.isNotBlank()) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    if (effectiveCustomHandle.isNotBlank()) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Sao chép ID",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Supplementary Original Matrix ID Card (shown ONLY inside Member Profile Sheet!)
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Matrix ID", member.userId))
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ID gốc hệ thống",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = member.userId,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Sao chép ID gốc",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }

            if (!isSelf) {
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onMentionMember,
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(13.dp),
                    ) {
                        Icon(Icons.Rounded.AlternateEmail, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Nhắc tên")
                    }
                    Button(
                        onClick = onMessageMember,
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(13.dp),
                    ) {
                        Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Nhắn riêng")
                    }
                }
            }
        }
    }
}
