package com.chguard.lochat.android.ui.components

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.chguard.lochat.android.BuildConfig
import com.chguard.lochat.android.data.model.AccentPreset
import com.chguard.lochat.android.data.model.AppSettings
import com.chguard.lochat.android.data.model.LoggedDeviceInfo
import com.chguard.lochat.android.data.model.RoomSummary
import com.chguard.lochat.android.data.model.ThemeMode
import com.chguard.lochat.android.data.model.UserSession
import com.chguard.lochat.android.data.model.resolvePresenceUi
import com.chguard.lochat.android.service.AppReleaseInfo
import com.chguard.lochat.android.service.AppUpdateState
import com.chguard.lochat.android.service.LoChatBatteryHelper
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.EnumMap
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Full LoChat Settings & Profile Sheet:
 * - Avatar photo upload
 * - Display name editing
 * - My QR Code, QR Scanner, Share Profile
 * - Theme mode (System/Light/Dark) & Accent Color swatches
 * - Native Notification & Background Sync toggles
 * - Active Logged-in Devices viewer & History Backup sync
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsProfileSheet(
    session: UserSession,
    settings: AppSettings,
    loggedDevices: List<LoggedDeviceInfo>,
    isUpdatingProfile: Boolean,
    appUpdateState: AppUpdateState = AppUpdateState.Idle,
    resolveMxc: (String?, Int?, Int?) -> String?,
    onDismiss: () -> Unit,
    onUpdateDisplayName: (String) -> Unit,
    onUpdateCustomUsername: (String) -> Unit = {},
    onPickAvatarUri: (Uri) -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onOpenMyQr: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenBackupSync: () -> Unit,
    onOpenStickerManager: () -> Unit = {},
    onCheckForUpdates: () -> Unit = {},
    onRefreshDevices: () -> Unit,
    onLogout: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showEditNameDialog by remember { mutableStateOf(false) }
    var showEditUsernameDialog by remember { mutableStateOf(false) }
    var showDevicesSection by remember { mutableStateOf(false) }

    fun checkSysNotifEnabled(): Boolean {
        val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            enabled && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            enabled
        }
    }

    var sysNotifGranted by remember { mutableStateOf(checkSysNotifEnabled()) }
    var batteryUnrestricted by remember {
        mutableStateOf(LoChatBatteryHelper.isIgnoringBatteryOptimizations(context))
    }
    var fullScreenCallAllowed by remember {
        mutableStateOf(LoChatBatteryHelper.canUseFullScreenCallIntent(context))
    }
    var keepAliveChannelHidden by remember {
        mutableStateOf(LoChatBatteryHelper.isKeepAliveChannelHidden(context))
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) {
                sysNotifGranted = checkSysNotifEnabled()
                batteryUnrestricted = LoChatBatteryHelper.isIgnoringBatteryOptimizations(context)
                fullScreenCallAllowed = LoChatBatteryHelper.canUseFullScreenCallIntent(context)
                keepAliveChannelHidden = LoChatBatteryHelper.isKeepAliveChannelHidden(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val avatarPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) onPickAvatarUri(uri)
    }

    LaunchedEffect(showDevicesSection) {
        if (showDevicesSection) onRefreshDevices()
    }

    val displayName = session.displayName.ifBlank {
        session.customHandle.ifBlank { session.userId.removePrefix("@").substringBefore(":") }
    }
    val profilePermalink = "https://app.lochat.com/#/user/${session.userId}"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Avatar with Camera Edit Overlay
            Box(
                modifier = Modifier
                    .size(86.dp)
                    .clickable(enabled = !isUpdatingProfile) {
                        avatarPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
            ) {
                LoChatAvatar(
                    title = displayName,
                    resolvedAvatarUrl = resolveMxc(session.avatarMxc, 200, 200),
                    size = 86.dp,
                )
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = CircleShape,
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(28.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isUpdatingProfile) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = "Đổi ảnh đại diện",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showEditNameDialog = true }
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Đổi tên hiển thị",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showEditUsernameDialog = true }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = session.customHandle.ifBlank { "Đặt ID cá nhân (@id)" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(5.dp))
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Đổi ID người dùng",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Matrix ID", session.userId))
                    }
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "ID gốc: ${session.userId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Sao chép ID gốc",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(12.dp),
                )
            }

            Spacer(Modifier.height(14.dp))

            // Quick Profile Actions: My QR | Scan QR | Share Profile
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onOpenMyQr,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Mã QR", style = MaterialTheme.typography.labelMedium)
                }

                OutlinedButton(
                    onClick = onOpenQrScanner,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Quét QR", style = MaterialTheme.typography.labelMedium)
                }

                OutlinedButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "Kết nối với $displayName trên LoChat: $profilePermalink")
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Chia sẻ hồ sơ LoChat"))
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Chia sẻ", style = MaterialTheme.typography.labelMedium)
                }
            }

            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            Spacer(Modifier.height(14.dp))

            // Section 1: Appearance & Theme
            SectionHeaderRow(icon = Icons.Rounded.Palette, title = "Giao diện & Màu sắc")
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.themeMode == mode,
                        onClick = { onUpdateSettings(settings.copy(themeMode = mode)) },
                        label = { Text(mode.label) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Màu chủ đạo",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AccentPreset.entries.forEach { preset ->
                        val swatchColor = Color(preset.primaryHex)
                        val isSelected = settings.accentPreset == preset
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape,
                                )
                                .clickable { onUpdateSettings(settings.copy(accentPreset = preset)) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = preset.label,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            Spacer(Modifier.height(14.dp))

            // Section 2: Notifications & Background Service
            SectionHeaderRow(icon = Icons.Rounded.Notifications, title = "Thông báo hệ thống")
            Spacer(Modifier.height(6.dp))

            SettingToggleRow(
                title = "Thông báo tin nhắn đến",
                subtitle = "Hiển thị thông báo nổi & trả lời nhanh trên Android",
                checked = settings.notificationsEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(notificationsEnabled = it)) },
            )

            SettingToggleRow(
                title = "Nhận tin nhắn chạy nền",
                subtitle = "Đồng bộ ngầm tự động, không hiện thanh thông báo treo",
                checked = settings.backgroundSyncEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(backgroundSyncEnabled = it)) },
            )

            SettingToggleRow(
                title = "Giữ kết nối tuyệt đối (Samsung / Tiết kiệm pin)",
                subtitle = "Chỉ bật khi máy đóng băng ứng dụng ngầm. Có thể ẩn thông báo riêng của kênh này bên dưới.",
                checked = settings.aggressiveKeepAliveService,
                onCheckedChange = {
                    onUpdateSettings(
                        settings.copy(
                            aggressiveKeepAliveService = it,
                            backgroundSyncEnabled = if (it) true else settings.backgroundSyncEnabled,
                        )
                    )
                },
            )

            if (settings.aggressiveKeepAliveService) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { LoChatBatteryHelper.openKeepAliveChannelSettings(context) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Notifications,
                        contentDescription = null,
                        tint = if (keepAliveChannelHidden) Color(0xFF16A34A) else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (keepAliveChannelHidden) {
                            "Thông báo 'Đang giữ kết nối': Đã ẩn (Vẫn giữ kết nối nền)"
                        } else {
                            "Ẩn thông báo 'Đang giữ kết nối' (Tắt riêng kênh này)"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            OutlinedButton(
                onClick = { LoChatBatteryHelper.requestIgnoreBatteryOptimizations(context) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.BatteryChargingFull,
                    contentDescription = null,
                    tint = if (batteryUnrestricted) Color(0xFF16A34A) else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (batteryUnrestricted) {
                        "Pin chạy nền: Không hạn chế (Đã tối ưu)"
                    } else {
                        "Mở khóa Pin chạy nền (Samsung / Android)"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!fullScreenCallAllowed) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { LoChatBatteryHelper.openFullScreenIntentSettings(context) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Notifications,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Bật hiện cuộc gọi toàn màn hình khóa (Samsung/Android)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (!sysNotifGranted) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { LoChatBatteryHelper.openAppNotificationSettings(context) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Notifications,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Quyền thông báo đang tắt — Bấm để cấp quyền",
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            OutlinedButton(
                onClick = onOpenStickerManager,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Kho Sticker & Nhập từ Telegram", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            Spacer(Modifier.height(14.dp))

            // Section 3: Devices & Backup
            SectionHeaderRow(icon = Icons.Rounded.Devices, title = "Thiết bị & Đồng bộ")
            Spacer(Modifier.height(8.dp))

            OutlinedButton(
                onClick = { showDevicesSection = !showDevicesSection },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Rounded.Devices, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (showDevicesSection) "Ẩn danh sách thiết bị" else "Xem thiết bị đang đăng nhập")
            }

            if (showDevicesSection) {
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (loggedDevices.isEmpty()) {
                        Text(
                            text = "Đang tải danh sách thiết bị...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        loggedDevices.forEach { dev ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (dev.isCurrentDevice) "${dev.displayName} (Thiết bị này)" else dev.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (dev.isCurrentDevice) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (dev.isCurrentDevice) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                    val timeStr = if (dev.lastSeenTs > 0L) {
                                        SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(dev.lastSeenTs))
                                    } else ""
                                    Text(
                                        text = listOfNotNull(
                                            dev.deviceId,
                                            dev.lastSeenIp.takeIf { it.isNotBlank() },
                                            timeStr.takeIf { it.isNotBlank() },
                                        ).joinToString(" • "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            OutlinedButton(
                onClick = onOpenBackupSync,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Đồng bộ lịch sử sao lưu (Recovery Key)")
            }

            Spacer(Modifier.height(8.dp))

            SettingToggleRow(
                title = "Chế độ Debug E2EE (Xuất log)",
                subtitle = "Khi bật, bấm 'Thử lại' trên tin nhắn đang đồng bộ sẽ mở bảng log để sao chép hoặc chia sẻ",
                checked = settings.e2eeDebugLogEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(e2eeDebugLogEnabled = it)) },
            )

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = onCheckForUpdates,
                enabled = appUpdateState !is AppUpdateState.Checking && appUpdateState !is AppUpdateState.Downloading,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                if (appUpdateState is AppUpdateState.Checking) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Đang kiểm tra cập nhật (v${BuildConfig.VERSION_NAME})...")
                } else {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = if (appUpdateState is AppUpdateState.Available) Color(0xFF16A34A) else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    val updateLabel = when (appUpdateState) {
                        is AppUpdateState.Available -> "Có bản mới v${appUpdateState.release.versionName} • Bấm cập nhật"
                        is AppUpdateState.UpToDate -> "Đang ở bản mới nhất (v${BuildConfig.VERSION_NAME})"
                        is AppUpdateState.ReadyToInstall -> "Bản mới v${appUpdateState.release.versionName} sẵn sàng cài đặt"
                        else -> "Kiểm tra cập nhật (v${BuildConfig.VERSION_NAME})"
                    }
                    Text(
                        text = updateLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Button(
                onClick = onLogout,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Đăng xuất tài khoản")
            }
        }
    }

    if (showEditNameDialog) {
        var nameInput by remember { mutableStateOf(displayName) }
        AlertDialog(
            onDismissRequest = { showEditNameDialog = false },
            title = { Text("Đổi tên hiển thị") },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Tên hiển thị", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEditNameDialog = false
                        onUpdateDisplayName(nameInput.trim())
                    },
                    enabled = nameInput.isNotBlank(),
                ) {
                    Text("Lưu thay đổi")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditNameDialog = false }) { Text("Hủy") }
            },
        )
    }

    if (showEditUsernameDialog) {
        var usernameInput by remember { mutableStateOf(session.customUsername.removePrefix("@")) }
        AlertDialog(
            onDismissRequest = { showEditUsernameDialog = false },
            title = { Text("Đặt ID người dùng") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = usernameInput,
                        onValueChange = { usernameInput = it.removePrefix("@") },
                        label = { Text("ID cá nhân (@username)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("vi_du_id", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        prefix = { Text("@") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "ID này sẽ được ưu tiên hiển thị trong mọi phòng và danh sách thành viên thay cho mã ngẫu nhiên.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEditUsernameDialog = false
                        onUpdateCustomUsername(usernameInput.trim())
                    },
                    enabled = usernameInput.trim().length >= 3,
                ) {
                    Text("Lưu ID")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditUsernameDialog = false }) { Text("Hủy") }
            },
        )
    }
}

@Composable
private fun SectionHeaderRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * Generates and displays the user's personal LoChat QR Code (`https://matrix.to/#/@userId`)
 * with one-tap PNG Share via FileProvider and Clipboard copy.
 */
@Composable
fun MyQrCodeDialog(
    session: UserSession,
    resolveMxc: (String?, Int?, Int?) -> String?,
    onOpenScanner: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val displayName = session.displayName.ifBlank {
        session.customHandle.ifBlank { session.userId.removePrefix("@").substringBefore(":") }
    }
    val qrPayload = "https://app.lochat.com/#/user/${session.userId}"
    val qrBitmap = remember(qrPayload) { generateQrBitmap(qrPayload, 640) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LoChatAvatar(
                    title = displayName,
                    resolvedAvatarUrl = resolveMxc(session.avatarMxc, 140, 140),
                    size = 58.dp,
                )
                Spacer(Modifier.height(10.dp))
                Text(text = displayName, style = MaterialTheme.typography.titleLarge)
                if (session.customHandle.isNotBlank()) {
                    Text(
                        text = session.customHandle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Spacer(Modifier.height(16.dp))

                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(18.dp),
                    shadowElevation = 2.dp,
                    modifier = Modifier.size(230.dp),
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "Mã QR LoChat",
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Quét mã QR này trên LoChat để kết bạn và nhắn tin trực tiếp",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("LoChat Link", qrPayload))
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Sao chép")
                    }

                    Button(
                        onClick = {
                            if (qrBitmap != null) {
                                shareQrBitmap(context, qrBitmap, displayName, qrPayload)
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Chia sẻ QR")
                    }
                }

                Spacer(Modifier.height(8.dp))

                TextButton(
                    onClick = {
                        onDismiss()
                        onOpenScanner()
                    }
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Mở máy ảnh quét mã QR")
                }
            }
        }
    }
}

/**
 * Fullscreen Live CameraX + Gallery Image QR Code Scanner.
 */
@Composable
fun QrScannerDialog(
    onQrScanned: (String) -> Unit,
    onOpenMyQr: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var scanError by remember { mutableStateOf<String?>(null) }
    var hasDeliveredResult by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val photoQrLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val decoded = decodeQrFromImageUri(context, uri)
            if (!decoded.isNullOrBlank()) {
                hasDeliveredResult = true
                onQrScanned(decoded)
            } else {
                scanError = "Không tìm thấy mã QR hợp lệ trong bức ảnh đã chọn."
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            if (hasCameraPermission) {
                val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
                DisposableEffect(Unit) {
                    onDispose { analysisExecutor.shutdown() }
                }

                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        }
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        cameraProviderFuture.addListener(
                            {
                                runCatching {
                                    val cameraProvider = cameraProviderFuture.get()
                                    val preview = Preview.Builder().build().also {
                                        it.surfaceProvider = previewView.surfaceProvider
                                    }
                                    val reader = MultiFormatReader().apply {
                                        setHints(
                                            mapOf(
                                                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                                                DecodeHintType.TRY_HARDER to true,
                                            )
                                        )
                                    }
                                    val analysis = ImageAnalysis.Builder()
                                        .setTargetResolution(Size(1280, 720))
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .build()

                                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                        if (!hasDeliveredResult) {
                                            runCatching {
                                                val plane = imageProxy.planes.firstOrNull()
                                                if (plane != null) {
                                                    val buffer = plane.buffer
                                                    val data = ByteArray(buffer.remaining())
                                                    buffer.get(data)
                                                    val source = PlanarYUVLuminanceSource(
                                                        data,
                                                        imageProxy.width,
                                                        imageProxy.height,
                                                        0,
                                                        0,
                                                        imageProxy.width,
                                                        imageProxy.height,
                                                        false,
                                                    )
                                                    val binary = BinaryBitmap(HybridBinarizer(source))
                                                    val res = reader.decodeWithState(binary)
                                                    val text = res.text?.trim()
                                                    if (!text.isNullOrEmpty() && !hasDeliveredResult) {
                                                        hasDeliveredResult = true
                                                        previewView.post { onQrScanned(text) }
                                                    }
                                                }
                                            }
                                            reader.reset()
                                        }
                                        imageProxy.close()
                                    }

                                    cameraProvider.unbindAll()
                                    cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        analysis,
                                    )
                                }
                            },
                            ContextCompat.getMainExecutor(ctx),
                        )
                        previewView
                    },
                    modifier = Modifier.fillMaxSize(),
                )

                // Viewfinder Reticle Overlay
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(250.dp)
                        .border(2.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(24.dp)),
                )
            } else {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(56.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Cấp quyền Máy ảnh để quét mã QR trực tiếp hoặc chọn ảnh có mã QR từ thư viện.",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text("Cấp quyền Máy ảnh")
                    }
                }
            }

            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Quét mã QR",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.45f), CircleShape),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Đóng", tint = Color.White)
                }
            }

            // Bottom Action Controls (Pick from Gallery + Show My QR)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!scanError.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.padding(bottom = 12.dp),
                    ) {
                        Text(
                            text = scanError!!,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = {
                            scanError = null
                            photoQrLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White.copy(alpha = 0.2f),
                            contentColor = Color.White,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Chọn ảnh QR")
                    }

                    Button(
                        onClick = {
                            onDismiss()
                            onOpenMyQr()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("QR của tôi")
                    }
                }
            }
        }
    }
}

/**
 * Sheet shown when user shares text, links, photos, or videos from an external Android app into LoChat.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IncomingShareTargetSheet(
    sharedText: String?,
    sharedUris: List<Uri>,
    rooms: List<RoomSummary>,
    resolveMxc: (String?, Int?, Int?) -> String?,
    onSelectRoom: (String) -> Unit,
    onDismiss: () -> Unit,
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
            Text("Chia sẻ vào LoChat", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            val summaryDesc = when {
                sharedUris.isNotEmpty() -> "Đang chia sẻ ${sharedUris.size} tệp / phương tiện"
                !sharedText.isNullOrBlank() -> sharedText
                else -> "Chọn cuộc trò chuyện nhận"
            }
            Text(
                text = summaryDesc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("Tìm cuộc trò chuyện...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
                items(candidates, key = { it.roomId }) { room ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectRoom(room.roomId) }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LoChatAvatar(
                            title = room.name,
                            resolvedAvatarUrl = resolveMxc(room.avatarMxc, 96, 96),
                            size = 42.dp,
                            showOnlineIndicator = room.isDirect && resolvePresenceUi(
                                room.partnerPresence,
                                room.partnerLastActiveAgoMs,
                                room.partnerPresenceUpdatedAtMs,
                                room.partnerLastActivityMs,
                            ).isOnline,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = room.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

internal fun generateQrBitmap(content: String, sizePx: Int): Bitmap? {
    return runCatching {
        val hints = EnumMap<EncodeHintType, Any>(EncodeHintType::class.java).apply {
            put(EncodeHintType.CHARACTER_SET, "UTF-8")
            put(EncodeHintType.MARGIN, 1)
        }
        val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(sizePx * sizePx)
        val darkPixel = android.graphics.Color.rgb(16, 29, 38)
        val lightPixel = android.graphics.Color.WHITE
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (bitMatrix.get(x, y)) darkPixel else lightPixel
            }
        }
        Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }.getOrNull()
}

private fun decodeQrFromImageUri(context: Context, uri: Uri): String? {
    return runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val width = bmp.width
        val height = bmp.height
        val pixels = IntArray(width * height)
        bmp.getPixels(pixels, 0, width, 0, 0, width, height)
        bmp.recycle()

        val source = RGBLuminanceSource(width, height, pixels)
        val binary = BinaryBitmap(HybridBinarizer(source))
        val reader = MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                )
            )
        }
        reader.decode(binary).text?.trim()
    }.getOrNull()
}

private fun shareQrBitmap(
    context: Context,
    bitmap: Bitmap,
    displayName: String,
    link: String,
) {
    runCatching {
        val dir = File(context.cacheDir, "lochat_qr").apply { mkdirs() }
        val file = File(dir, "lochat_qr_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "Quét mã QR để nhắn tin với $displayName trên LoChat: $link")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Chia sẻ mã QR LoChat"))
    }
}

@Composable
fun AppUpdateDialog(
    state: AppUpdateState,
    onDownload: (AppReleaseInfo) -> Unit,
    onInstall: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val activeRelease = when (state) {
        is AppUpdateState.Available -> state.release
        is AppUpdateState.Downloading -> state.release
        is AppUpdateState.ReadyToInstall -> state.release
        else -> null
    }
    if (activeRelease == null && state !is AppUpdateState.Error) return

    AlertDialog(
        onDismissRequest = {
            if (state !is AppUpdateState.Downloading) onDismiss()
        },
        icon = {
            Icon(
                imageVector = Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text = when (state) {
                    is AppUpdateState.ReadyToInstall -> "Sẵn sàng cài đặt v${state.release.versionName}"
                    is AppUpdateState.Downloading -> "Đang tải bản cập nhật"
                    is AppUpdateState.Error -> "Kiểm tra cập nhật"
                    else -> "Có bản cập nhật mới v${activeRelease?.versionName.orEmpty()}"
                },
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (state) {
                    is AppUpdateState.Available -> {
                        val sizeMb = if (state.release.apkSizeBytes > 0L) {
                            String.format(Locale.US, " • %.1f MB", state.release.apkSizeBytes / (1024.0 * 1024.0))
                        } else {
                            ""
                        }
                        Text(
                            text = "Phiên bản hiện tại: v${BuildConfig.VERSION_NAME} → Mới: v${state.release.versionName}$sizeMb",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (state.release.releaseNotes.isNotBlank()) {
                            Text(
                                text = state.release.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 180.dp)
                                    .verticalScroll(rememberScrollState()),
                            )
                        }
                    }
                    is AppUpdateState.Downloading -> {
                        val dlMb = state.downloadedBytes / (1024.0 * 1024.0)
                        val totMb = state.totalBytes / (1024.0 * 1024.0)
                        if (state.totalBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { state.progress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f / %.1f MB (%d%%)", dlMb, totMb, (state.progress * 100).toInt()),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = String.format(Locale.US, "Đã tải %.1f MB...", dlMb),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    is AppUpdateState.ReadyToInstall -> {
                        Text(
                            text = "Đã tải xong LoChat v${state.release.versionName}. Bấm 'Cài đặt ngay' để cập nhật lên phiên bản mới.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    is AppUpdateState.Error -> {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    else -> Unit
                }
            }
        },
        confirmButton = {
            when (state) {
                is AppUpdateState.Available -> Button(onClick = { onDownload(state.release) }) {
                    Text("Tải & Cập nhật")
                }
                is AppUpdateState.ReadyToInstall -> Button(onClick = { onInstall(state.apkFilePath) }) {
                    Text("Cài đặt ngay")
                }
                is AppUpdateState.Error -> TextButton(onClick = onDismiss) {
                    Text("Đóng")
                }
                else -> Unit
            }
        },
        dismissButton = {
            if (state is AppUpdateState.Available || state is AppUpdateState.ReadyToInstall) {
                TextButton(onClick = onDismiss) {
                    Text("Để sau")
                }
            }
        },
    )
}
