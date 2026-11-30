package com.chguard.lochat.android.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chguard.lochat.android.R
import com.chguard.lochat.android.data.model.AppSettings
import com.chguard.lochat.android.data.model.E2eeStatus
import com.chguard.lochat.android.data.model.LoggedDeviceInfo
import com.chguard.lochat.android.data.model.RoomMember
import com.chguard.lochat.android.data.model.RoomSummary
import com.chguard.lochat.android.data.model.SyncStatus
import com.chguard.lochat.android.data.model.UserSession
import com.chguard.lochat.android.data.model.resolvePresenceUi
import com.chguard.lochat.android.service.AppUpdateState
import kotlinx.coroutines.delay
import com.chguard.lochat.android.service.LoChatBatteryHelper
import com.chguard.lochat.android.ui.RoomFilterTab
import com.chguard.lochat.android.ui.components.CreateChatSheet
import com.chguard.lochat.android.ui.components.E2eeUnlockBottomSheet
import com.chguard.lochat.android.ui.components.LoChatAvatar
import com.chguard.lochat.android.ui.components.MyQrCodeDialog
import com.chguard.lochat.android.ui.components.QrScannerDialog
import com.chguard.lochat.android.ui.components.SettingsProfileSheet
import com.chguard.lochat.android.ui.components.SyncStatusBanner
import com.chguard.lochat.android.ui.theme.LocalLoChatColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomListScreen(
    session: UserSession?,
    appSettings: AppSettings,
    loggedDevices: List<LoggedDeviceInfo>,
    isUpdatingProfile: Boolean,
    appUpdateState: AppUpdateState = AppUpdateState.Idle,
    rooms: List<RoomSummary>,
    searchQuery: String,
    activeFilter: RoomFilterTab,
    syncStatus: SyncStatus,
    e2eeStatus: E2eeStatus,
    userSearchResults: List<RoomMember>,
    isSearchingUsers: Boolean,
    snackbarHostState: SnackbarHostState,
    resolveMxc: (String?, Int?, Int?) -> String?,
    onSearchChange: (String) -> Unit,
    onFilterChange: (RoomFilterTab) -> Unit,
    onRoomClick: (String) -> Unit,
    onMarkRoomRead: (String) -> Unit,
    onToggleMuteRoom: (String) -> Unit,
    onLeaveRoom: (String) -> Unit,
    onAcceptInvite: (String) -> Unit,
    onSearchDirectoryUsers: (String) -> Unit,
    onCreateRoom: (String, String, List<String>, Boolean) -> Unit,
    onUpdateDisplayName: (String) -> Unit,
    onUpdateCustomUsername: (String) -> Unit = {},
    onPickAvatarUri: (Uri) -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onOpenStickerImporter: () -> Unit,
    onCheckForUpdates: () -> Unit = {},
    onRefreshDevices: () -> Unit,
    onQrScanned: (String) -> Unit,
    onUnlockE2ee: (String) -> Unit,
    onLogout: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showBackupSheet by rememberSaveable { mutableStateOf(false) }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var showCreateSheet by rememberSaveable { mutableStateOf(false) }
    var showMyQrDialog by rememberSaveable { mutableStateOf(false) }
    var showQrScanner by rememberSaveable { mutableStateOf(false) }

    fun checkNotifGranted(): Boolean {
        val sysEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            sysEnabled && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            sysEnabled
        }
    }

    var hasNotifPermission by remember { mutableStateOf(checkNotifGranted()) }
    var isUnrestrictedBattery by remember {
        mutableStateOf(LoChatBatteryHelper.isIgnoringBatteryOptimizations(context))
    }
    var presenceNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            presenceNowMs = System.currentTimeMillis()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotifPermission = checkNotifGranted()
                isUnrestrictedBattery = LoChatBatteryHelper.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val trimmedQuery = searchQuery.trim()
    val filteredRooms = remember(rooms, trimmedQuery, activeFilter) {
        rooms.filter { room ->
            val matchesSearch = trimmedQuery.isEmpty() ||
                room.name.contains(trimmedQuery, ignoreCase = true) ||
                room.lastMessagePreview.contains(trimmedQuery, ignoreCase = true)
            val matchesTab = when (activeFilter) {
                RoomFilterTab.ALL -> true
                RoomFilterTab.DIRECT -> room.isDirect
                RoomFilterTab.GROUPS -> !room.isDirect
                RoomFilterTab.UNREAD -> room.unreadCount > 0 || room.isInvite
            }
            matchesSearch && matchesTab
        }
    }

    Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                windowInsets = androidx.compose.foundation.layout.WindowInsets.statusBars
                    .union(androidx.compose.foundation.layout.WindowInsets.displayCutout)
                    .only(
                        androidx.compose.foundation.layout.WindowInsetsSides.Top +
                            androidx.compose.foundation.layout.WindowInsetsSides.Horizontal
                    ),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.lochat_logo),
                            contentDescription = "LỏChat",
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        )
                        Spacer(Modifier.width(9.dp))
                        Text(
                            text = "LỏChat",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showQrScanner = true }) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = "Quét mã QR",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = { showSettingsSheet = true }) {
                        if (session != null) {
                            LoChatAvatar(
                                title = session.displayName.ifBlank { session.userId },
                                resolvedAvatarUrl = resolveMxc(session.avatarMxc, 96, 96),
                                size = 34.dp,
                                showOnlineIndicator = syncStatus == SyncStatus.LIVE,
                            )
                        } else {
                            Icon(Icons.Rounded.Settings, contentDescription = "Cài đặt")
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateSheet = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp),
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = "Trò chuyện mới")
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
        ) {
            SyncStatusBanner(syncStatus)

            if (appSettings.notificationsEnabled && !hasNotifPermission) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Quyền thông báo đang bị chặn",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Text(
                                text = "Cấp quyền để nhận tin nhắn & cuộc gọi đến khi thoát ứng dụng.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { LoChatBatteryHelper.openAppNotificationSettings(context) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = Color.White,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Text("Bật ngay", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            } else if (appSettings.backgroundSyncEnabled && !isUnrestrictedBattery && !appSettings.batteryBannerDismissed) {
                val isSamsung = remember { LoChatBatteryHelper.isSamsungDevice() }
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BatteryAlert,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isSamsung) {
                                    "Tối ưu pin Samsung có thể chặn thông báo nền"
                                } else {
                                    "Pin chạy nền đang bị giới hạn"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                text = if (isSamsung) {
                                    "Chọn 'Cho phép' để One UI không đưa LỏChat vào Ngủ sâu khi thoát ra ngoài."
                                } else {
                                    "Cho phép chạy nền không hạn chế để nhận thông báo tức thì khi khóa máy."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.88f),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Button(
                            onClick = { LoChatBatteryHelper.requestIgnoreBatteryOptimizations(context) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Text("Mở khóa", style = MaterialTheme.typography.labelMedium)
                        }
                        IconButton(
                            onClick = { onUpdateSettings(appSettings.copy(batteryBannerDismissed = true)) },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Ẩn",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f),
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = {
                    Text(
                        text = "Tìm cuộc trò chuyện...",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Xóa")
                        }
                    }
                } else null,
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedBorderColor = Color.Transparent,
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = activeFilter == RoomFilterTab.ALL,
                    onClick = { onFilterChange(RoomFilterTab.ALL) },
                    label = { Text("Tất cả") },
                )
                FilterChip(
                    selected = activeFilter == RoomFilterTab.DIRECT,
                    onClick = { onFilterChange(RoomFilterTab.DIRECT) },
                    label = { Text("Cá nhân") },
                )
                FilterChip(
                    selected = activeFilter == RoomFilterTab.GROUPS,
                    onClick = { onFilterChange(RoomFilterTab.GROUPS) },
                    label = { Text("Nhóm") },
                )
                val totalUnread = rooms.count { it.unreadCount > 0 || it.isInvite }
                FilterChip(
                    selected = activeFilter == RoomFilterTab.UNREAD,
                    onClick = { onFilterChange(RoomFilterTab.UNREAD) },
                    label = {
                        Text(if (totalUnread > 0) "Chưa đọc ($totalUnread)" else "Chưa đọc")
                    },
                )
            }

            if (filteredRooms.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChatBubbleOutline,
                            contentDescription = null,
                            modifier = Modifier.size(46.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (syncStatus == SyncStatus.INITIAL_SYNCING) {
                                "Đang tải danh sách trò chuyện..."
                            } else {
                                "Không tìm thấy cuộc trò chuyện nào"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp),
                ) {
                    items(
                        items = filteredRooms,
                        key = { it.roomId },
                        contentType = { if (it.isInvite) "invite" else "room" },
                    ) { room ->
                        RoomListItem(
                            room = room,
                            avatarUrl = resolveMxc(room.avatarMxc, 128, 128),
                            presenceNowMs = presenceNowMs,
                            onClick = { onRoomClick(room.roomId) },
                            onMarkRead = { onMarkRoomRead(room.roomId) },
                            onToggleMute = { onToggleMuteRoom(room.roomId) },
                            onLeave = { onLeaveRoom(room.roomId) },
                            onAcceptInvite = { onAcceptInvite(room.roomId) },
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 80.dp, end = 16.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                        )
                    }
                }
            }
        }
    }

    if (showCreateSheet) {
        CreateChatSheet(
            searchResults = userSearchResults,
            isSearching = isSearchingUsers,
            resolveMxc = resolveMxc,
            onQueryChange = onSearchDirectoryUsers,
            onDismiss = { showCreateSheet = false },
            onCreate = { name, topic, inviteIds, isDirect ->
                showCreateSheet = false
                onCreateRoom(name, topic, inviteIds, isDirect)
            },
        )
    }

    if (showSettingsSheet && session != null) {
        SettingsProfileSheet(
            session = session,
            settings = appSettings,
            loggedDevices = loggedDevices,
            isUpdatingProfile = isUpdatingProfile,
            appUpdateState = appUpdateState,
            resolveMxc = resolveMxc,
            onDismiss = { showSettingsSheet = false },
            onUpdateDisplayName = onUpdateDisplayName,
            onUpdateCustomUsername = onUpdateCustomUsername,
            onPickAvatarUri = onPickAvatarUri,
            onUpdateSettings = onUpdateSettings,
            onOpenMyQr = {
                showSettingsSheet = false
                showMyQrDialog = true
            },
            onOpenQrScanner = {
                showSettingsSheet = false
                showQrScanner = true
            },
            onOpenBackupSync = {
                showSettingsSheet = false
                showBackupSheet = true
            },
            onOpenStickerManager = {
                showSettingsSheet = false
                onOpenStickerImporter()
            },
            onCheckForUpdates = onCheckForUpdates,
            onRefreshDevices = onRefreshDevices,
            onLogout = {
                showSettingsSheet = false
                onLogout()
            },
        )
    }

    if (showMyQrDialog && session != null) {
        MyQrCodeDialog(
            session = session,
            resolveMxc = resolveMxc,
            onOpenScanner = { showQrScanner = true },
            onDismiss = { showMyQrDialog = false },
        )
    }

    if (showQrScanner) {
        QrScannerDialog(
            onQrScanned = { raw ->
                showQrScanner = false
                onQrScanned(raw)
            },
            onOpenMyQr = { showMyQrDialog = true },
            onDismiss = { showQrScanner = false },
        )
    }

    if (showBackupSheet) {
        E2eeUnlockBottomSheet(
            e2eeStatus = e2eeStatus,
            onDismiss = { showBackupSheet = false },
            onUnlock = { key ->
                onUnlockE2ee(key)
                showBackupSheet = false
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RoomListItem(
    room: RoomSummary,
    avatarUrl: String?,
    presenceNowMs: Long = System.currentTimeMillis(),
    onClick: () -> Unit,
    onMarkRead: () -> Unit,
    onToggleMute: () -> Unit,
    onLeave: () -> Unit,
    onAcceptInvite: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    val criticalBg = LocalLoChatColors.current.criticalPillBg
    val partnerOnline = room.isDirect &&
        !room.isInvite &&
        resolvePresenceUi(
            serverPresence = room.partnerPresence,
            serverLastActiveAgoMs = room.partnerLastActiveAgoMs,
            serverUpdatedAtMs = room.partnerPresenceUpdatedAtMs,
            lastActivityMs = room.partnerLastActivityMs,
            nowMs = presenceNowMs,
        ).isOnline

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { showMenu = true },
                )
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LoChatAvatar(
                title = room.name,
                resolvedAvatarUrl = avatarUrl,
                size = 52.dp,
                showOnlineIndicator = partnerOnline,
            )

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = room.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (room.unreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (room.isMuted) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.NotificationsOff,
                            contentDescription = "Đã tắt thông báo",
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                    }
                    if (room.pinnedEventIds.isNotEmpty()) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.PushPin,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }
                    if (room.lastEventTimestamp > 0L) {
                        val relTime = remember(room.lastEventTimestamp) {
                            formatRelativeRoomTime(room.lastEventTimestamp)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = relTime,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (room.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (room.unreadCount > 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }

                Spacer(Modifier.height(3.dp))

                if (room.isInvite) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Lời mời trò chuyện mới",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = onAcceptInvite,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Text("Tham gia", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val subtitle = when {
                            room.typingUsers.isNotEmpty() ->
                                "${room.typingUsers.joinToString(", ")} đang nhập..."
                            room.lastMessagePreview.isNotBlank() -> {
                                if (!room.isDirect && room.lastMessageSender.isNotBlank()) {
                                    "${room.lastMessageSender}: ${room.lastMessagePreview}"
                                } else if (room.isDirect && room.lastMessageSender == "Bạn") {
                                    "Bạn: ${room.lastMessagePreview}"
                                } else {
                                    room.lastMessagePreview
                                }
                            }
                            room.topic.isNotBlank() -> room.topic
                            else -> "Bắt đầu cuộc trò chuyện"
                        }

                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = if (room.typingUsers.isNotEmpty()) FontStyle.Italic else FontStyle.Normal,
                            fontWeight = if (room.unreadCount > 0) FontWeight.Medium else FontWeight.Normal,
                            color = when {
                                room.typingUsers.isNotEmpty() -> MaterialTheme.colorScheme.primary
                                room.unreadCount > 0 -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )

                        if (room.highlightCount > 0) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                color = criticalBg,
                                shape = CircleShape,
                                modifier = Modifier.size(20.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.AlternateEmail,
                                        contentDescription = "Được nhắc tên",
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                        }

                        if (room.unreadCount > 0) {
                            Spacer(Modifier.width(6.dp))
                            Badge(
                                containerColor = if (room.highlightCount > 0) criticalBg else MaterialTheme.colorScheme.primary,
                                contentColor = Color.White,
                                modifier = Modifier.background(Color.Transparent, CircleShape),
                            ) {
                                Text(
                                    text = if (room.unreadCount > 99) "99+" else room.unreadCount.toString(),
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
        ) {
            if (room.unreadCount > 0) {
                DropdownMenuItem(
                    leadingIcon = { Icon(Icons.Rounded.DoneAll, contentDescription = null) },
                    text = { Text("Đánh dấu đã đọc") },
                    onClick = {
                        showMenu = false
                        onMarkRead()
                    },
                )
            }
            DropdownMenuItem(
                leadingIcon = {
                    Icon(
                        if (room.isMuted) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                        contentDescription = null,
                    )
                },
                text = { Text(if (room.isMuted) "Bật thông báo phòng" else "Tắt thông báo phòng") },
                onClick = {
                    showMenu = false
                    onToggleMute()
                },
            )
            DropdownMenuItem(
                leadingIcon = {
                    Icon(
                        Icons.AutoMirrored.Rounded.ExitToApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                text = {
                    Text(
                        if (room.isDirect) "Xóa cuộc trò chuyện" else "Rời khỏi nhóm",
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                onClick = {
                    showMenu = false
                    onLeave()
                },
            )
        }
    }
}

private val roomTimeHhMmFmt = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
}
private val roomDateDmFmt = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("dd/MM", Locale.getDefault())
}
private val roomDateDmyFmt = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("dd/MM/yy", Locale.getDefault())
}

private fun formatRelativeRoomTime(timestampMs: Long): String {
    val nowMs = System.currentTimeMillis()
    val diffMs = nowMs - timestampMs
    if (diffMs in 0..59_999) return "Vừa xong"

    val tz = java.util.TimeZone.getDefault()
    val nowDay = (nowMs + tz.getOffset(nowMs)) / 86_400_000L
    val msgDay = (timestampMs + tz.getOffset(timestampMs)) / 86_400_000L
    val dayDiff = nowDay - msgDay

    return when {
        dayDiff == 0L -> roomTimeHhMmFmt.get()!!.format(Date(timestampMs))
        dayDiff == 1L -> "Hôm qua"
        dayDiff in 2L..6L -> {
            // 1970-01-01 (day 0) was Thursday (4)
            when (((msgDay + 4) % 7 + 7) % 7) {
                1L -> "Thứ 2"
                2L -> "Thứ 3"
                3L -> "Thứ 4"
                4L -> "Thứ 5"
                5L -> "Thứ 6"
                6L -> "Thứ 7"
                else -> "CN"
            }
        }
        dayDiff in 7L..330L -> roomDateDmFmt.get()!!.format(Date(timestampMs))
        else -> roomDateDmyFmt.get()!!.format(Date(timestampMs))
    }
}
