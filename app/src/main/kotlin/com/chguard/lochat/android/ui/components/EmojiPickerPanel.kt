package com.chguard.lochat.android.ui.components

import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface as AndroidSurface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.chguard.lochat.android.data.StickerStoreManager
import com.chguard.lochat.android.data.model.RoomMember
import com.chguard.lochat.android.data.model.StickerItem
import com.chguard.lochat.android.data.model.StickerPack
import com.chguard.lochat.android.data.network.MatrixClientEngine
import com.chguard.lochat.android.ui.theme.loChatUsernameColor
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class EmojiCategory(
    val icon: String,
    val label: String,
    val emojis: List<String>,
)

val LoChatEmojiCategories: List<EmojiCategory> = listOf(
    EmojiCategory(
        icon = "⭐",
        label = "Phổ biến",
        emojis = listOf(
            "👍", "❤️", "😂", "🥰", "😍", "🙏", "🔥", "🎉",
            "😊", "😭", "😅", "🤣", "🤔", "👀", "💯", "✅",
            "🤝", "🚀", "👏", "🙌", "😎", "🥳", "😢", "😡",
            "💪", "✨", "🫡", "🤗", "😴", "🤯", "💔", "👌",
        ),
    ),
    EmojiCategory(
        icon = "😀",
        label = "Cảm xúc",
        emojis = listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂",
            "🙂", "🙃", "😉", "😊", "😇", "🥰", "😍", "🤩",
            "😘", "😗", "😚", "😙", "😋", "😛", "😜", "🤪",
            "😝", "🤑", "🤗", "🤭", "🤫", "🤔", "🫡", "🤐",
            "🤨", "😐", "😑", "😶", "😏", "😒", "🙄", "😬",
            "😮‍💨", "🤥", "😌", "😔", "😪", "🤤", "😴", "😷",
            "🤒", "🤕", "🤢", "🤮", "🤧", "🥵", "🥶", "🥴",
            "😵", "🤯", "🤠", "🥳", "🥸", "😎", "🤓", "🧐",
            "😕", "😟", "🙁", "😮", "😯", "😲", "😳", "🥺",
            "🥹", "😦", "😧", "😨", "😰", "😥", "😢", "😭",
            "😱", "😖", "😣", "😞", "😓", "😩", "😫", "🥱",
            "😤", "😡", "😠", "🤬", "😈", "💀", "🤡", "👻",
        ),
    ),
    EmojiCategory(
        icon = "👋",
        label = "Cử chỉ",
        emojis = listOf(
            "👋", "🤚", "🖐️", "✋", "🖖", "👌", "🤌", "🤏",
            "✌️", "🤞", "🫰", "🤟", "🤘", "🤙", "👈", "👉",
            "👆", "👇", "☝️", "👍", "👎", "✊", "👊", "🤛",
            "🤜", "👏", "🙌", "🫶", "👐", "🤲", "🤝", "🙏",
            "✍️", "💅", "🤳", "💪", "🦵", "🦶", "👂", "👃",
            "🧠", "🫀", "👀", "👁️", "👅", "👄", "👶", "🧑",
            "👨", "👩", "🧓", "🙇", "🙋", "🙅", "🙆", "🤷",
        ),
    ),
    EmojiCategory(
        icon = "❤️",
        label = "Biểu tượng",
        emojis = listOf(
            "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍",
            "🤎", "💔", "❣️", "💕", "💞", "💓", "💗", "💖",
            "💘", "💝", "💟", "🔥", "✨", "🌟", "💫", "💥",
            "💢", "💦", "💨", "💤", "💯", "✅", "☑️", "✔️",
            "❌", "❎", "➕", "➖", "➗", "⚠️", "🚫", "❓",
            "❗", "‼️", "🔔", "🔕", "💬", "💭", "🗯️", "♻️",
        ),
    ),
    EmojiCategory(
        icon = "💼",
        label = "Công việc",
        emojis = listOf(
            "📌", "📍", "📎", "🖇️", "📏", "📐", "✂️", "🗂️",
            "📁", "📂", "📅", "📆", "📇", "📈", "📉", "📊",
            "📋", "📝", "✏️", "🖊️", "💻", "🖥️", "⌨️", "🖱️",
            "📱", "☎️", "📞", "🔋", "🔌", "💡", "🔦", "🕯️",
            "💰", "💵", "💳", "💎", "⚖️", "🛠️", "🔧", "🔨",
            "⚙️", "🔒", "🔓", "🔑", "🏆", "🥇", "🎯", "🚀",
        ),
    ),
    EmojiCategory(
        icon = "☕",
        label = "Đời sống",
        emojis = listOf(
            "☕", "🍵", "🧋", "🧃", "🍺", "🍻", "🥂", "🍷",
            "🍜", "🍲", "🍱", "🍣", "🍕", "🍔", "🍟", "🌭",
            "🥪", "🌮", "🥗", "🎂", "🍰", "🧁", "🍩", "🍪",
            "🍎", "🍉", "🍊", "🍓", "🍒", "🍑", "🥭", "🍍",
            "🌸", "🌹", "🌺", "🌻", "🍀", "🌿", "☀️", "🌙",
            "⭐", "🌈", "🌧️", "⚡", "❄️", "🐶", "🐱", "🐼",
        ),
    ),
)

/**
 * Unified Emoji & Sticker Panel with built-in packs, Favorites, and manual Telegram / ZIP / Image pack importer.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EmojiPickerPanel(
    stickerPacks: List<StickerPack>,
    isImportingStickers: Boolean,
    savedTelegramBotToken: String,
    initialModeSticker: Boolean = false,
    onEmojiSelected: (String) -> Unit,
    onStickerSelected: (StickerItem) -> Unit,
    onOpenImportStickerDialog: () -> Unit,
    onDeleteStickerPack: (String) -> Unit,
    onBackspace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var stickerMode by rememberSaveable(initialModeSticker) { mutableStateOf(initialModeSticker) }
    var selectedEmojiTab by remember { mutableIntStateOf(0) }
    var selectedPackIndex by remember { mutableIntStateOf(0) }
    var packPendingDelete by remember { mutableStateOf<StickerPack?>(null) }
    var lastAutoFocusedInstallingId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(stickerPacks) {
        val installingIdx = stickerPacks.indexOfFirst { it.isInstalling }
        if (installingIdx >= 0) {
            val installingId = stickerPacks[installingIdx].id
            if (installingId != lastAutoFocusedInstallingId) {
                selectedPackIndex = installingIdx
                lastAutoFocusedInstallingId = installingId
                stickerMode = true
            }
        } else if (lastAutoFocusedInstallingId != null) {
            lastAutoFocusedInstallingId = null
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(282.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            // Mode Switcher Row: [Emoji] [Sticker] ... [Add Pack / Backspace]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = !stickerMode,
                    onClick = { stickerMode = false },
                    leadingIcon = {
                        Icon(Icons.Rounded.EmojiEmotions, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Emoji", maxLines = 1) },
                )
                Spacer(Modifier.width(8.dp))
                FilterChip(
                    selected = stickerMode,
                    onClick = { stickerMode = true },
                    leadingIcon = {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Sticker", maxLines = 1) },
                )

                Spacer(Modifier.weight(1f))

                if (stickerMode) {
                    OutlinedButton(
                        onClick = onOpenImportStickerDialog,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        if (isImportingStickers) {
                            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp)
                            Spacer(Modifier.width(5.dp))
                            Text("Thêm", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        } else {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Thêm kho Telegram", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                } else {
                    IconButton(
                        onClick = onBackspace,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Backspace,
                            contentDescription = "Xóa ký tự",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f))

            if (!stickerMode) {
                val currentCategory = LoChatEmojiCategories[selectedEmojiTab.coerceIn(0, LoChatEmojiCategories.lastIndex)]
                ScrollableTabRow(
                    selectedTabIndex = selectedEmojiTab,
                    edgePadding = 8.dp,
                    containerColor = Color.Transparent,
                    divider = {},
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    LoChatEmojiCategories.forEachIndexed { idx, cat ->
                        Tab(
                            selected = selectedEmojiTab == idx,
                            onClick = { selectedEmojiTab = idx },
                            text = {
                                Text(
                                    text = "${cat.icon} ${cat.label}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selectedEmojiTab == idx) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                }

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 42.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(currentCategory.emojis) { emoji ->
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .clickable { onEmojiSelected(emoji) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = emoji, fontSize = 23.sp)
                        }
                    }
                }
            } else {
                val availablePacks = stickerPacks.ifEmpty { emptyList() }
                val safePackIdx = selectedPackIndex.coerceIn(0, (availablePacks.size - 1).coerceAtLeast(0))
                val activePack = availablePacks.getOrNull(safePackIdx)

                if (availablePacks.isNotEmpty()) {
                    ScrollableTabRow(
                        selectedTabIndex = safePackIdx,
                        edgePadding = 8.dp,
                        containerColor = Color.Transparent,
                        divider = {},
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        availablePacks.forEachIndexed { idx, pack ->
                            Tab(
                                selected = safePackIdx == idx,
                                onClick = { selectedPackIndex = idx },
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (pack.isInstalling) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(12.dp),
                                                strokeWidth = 1.8.dp,
                                            )
                                            Spacer(Modifier.width(5.dp))
                                        }
                                        val tabText = when {
                                            pack.isFavorites -> "⭐ ${pack.title}"
                                            pack.isInstalling && pack.totalCount > 0 -> "${pack.title} (${pack.installedCount}/${pack.totalCount})"
                                            pack.isInstalling -> "${pack.title}…"
                                            else -> pack.title
                                        }
                                        Text(
                                            text = tabText,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (safePackIdx == idx || pack.isInstalling) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (!pack.isBuiltIn && !pack.isFavorites && !pack.isInstalling && safePackIdx == idx) {
                                            Spacer(Modifier.width(4.dp))
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "Xóa gói",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clickable { packPendingDelete = pack },
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    if (activePack?.isInstalling == true) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(13.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Text(
                                        text = "Đang cài \"${activePack.title}\"",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = if (activePack.totalCount > 0) {
                                            "${activePack.installedCount}/${activePack.totalCount}"
                                        } else {
                                            "Đang kết nối…"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                if (activePack.totalCount > 0) {
                                    val fraction = (activePack.installedCount.toFloat() / activePack.totalCount.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    LinearProgressIndicator(
                                        progress = { fraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(999.dp)),
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(999.dp)),
                                    )
                                }
                            }
                        }
                    }

                    if (activePack == null || (activePack.items.isEmpty() && !activePack.isInstalling)) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (activePack?.isFavorites == true) {
                                    "Chưa có Sticker yêu thích. Nhấn giữ vào ảnh hoặc sticker trong phòng chat để lưu nhanh."
                                } else {
                                    "Chưa có sticker trong gói này. Bấm 'Thêm kho Telegram' để nhập thêm."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (activePack.items.isEmpty() && activePack.isInstalling) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Đang tải sticker ở nền — bạn có thể đóng bảng này để nhắn tin bình thường.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 76.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(activePack.items, key = { it.id }) { item ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .size(76.dp)
                                        .combinedClickable(
                                            onClick = { onStickerSelected(item) },
                                            onLongClick = {},
                                        ),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(4.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        StickerVisual(
                                            localFilePath = item.localFilePath,
                                            remoteUrl = item.remoteUrl,
                                            mimeType = item.mimeType,
                                            contentDescription = item.label,
                                            modifier = Modifier.fillMaxSize(),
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

    val deleting = packPendingDelete
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { packPendingDelete = null },
            title = { Text("Xóa gói Sticker?") },
            text = { Text("Bạn muốn xóa gói \"${deleting.title}\" khỏi thiết bị?") },
            confirmButton = {
                Button(onClick = {
                    val id = deleting.id
                    packPendingDelete = null
                    selectedPackIndex = 0
                    onDeleteStickerPack(id)
                }) {
                    Text("Xóa")
                }
            },
            dismissButton = {
                TextButton(onClick = { packPendingDelete = null }) { Text("Hủy") }
            },
        )
    }
}

/**
 * Dialog to import a Sticker Pack either via Telegram Link (`t.me/addstickers/...`)
 * or manually from local `.webp` / `.png` / `.gif` images or `.zip` sticker archives.
 */
@Composable
fun StickerPackImportDialog(
    savedBotToken: String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onPreviewTelegramPack: suspend (linkOrSlug: String, botToken: String) -> Result<StickerStoreManager.TelegramStickerPackPreview>,
    onImportTelegram: (linkOrSlug: String, botToken: String) -> Unit,
    onImportLocalFiles: (packTitle: String, uris: List<Uri>) -> Unit,
) {
    var modeTab by remember { mutableIntStateOf(0) }
    var telegramInput by remember { mutableStateOf("") }
    var botTokenInput by remember(savedBotToken) { mutableStateOf(savedBotToken) }
    var showTokenEditor by remember(savedBotToken) { mutableStateOf(savedBotToken.isBlank()) }
    var customTitle by remember { mutableStateOf("") }
    var pickedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var isCheckingPreview by remember { mutableStateOf(false) }
    var packPreview by remember { mutableStateOf<StickerStoreManager.TelegramStickerPackPreview?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(modeTab, telegramInput, botTokenInput) {
        val raw = telegramInput.trim()
        if (modeTab != 0 || raw.length < 3) {
            isCheckingPreview = false
            packPreview = null
            previewError = null
            return@LaunchedEffect
        }
        isCheckingPreview = true
        previewError = null
        delay(420)
        onPreviewTelegramPack(raw, botTokenInput.trim()).fold(
            onSuccess = {
                packPreview = it
                previewError = null
            },
            onFailure = { err ->
                packPreview = null
                previewError = err.message
            },
        )
        isCheckingPreview = false
    }

    val multiFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            pickedUris = uris
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Thêm Sticker",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf("Telegram", "ZIP / Ảnh").forEachIndexed { idx, label ->
                        val selected = modeTab == idx
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                            shape = RoundedCornerShape(8.dp),
                            tonalElevation = if (selected) 1.dp else 0.dp,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { modeTab = idx },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                if (modeTab == 0) {
                    OutlinedTextField(
                        value = telegramInput,
                        onValueChange = { telegramInput = it },
                        label = { Text("Link hoặc tên gói", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("t.me/addstickers/Animals", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    val preview = packPreview
                    val errText = previewError
                    if (isCheckingPreview || preview != null || !errText.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            when {
                                isCheckingPreview -> {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
                                        Text(
                                            text = "Đang kiểm tra loại sticker…",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                preview != null -> {
                                    val (badgeText, badgeContainer, badgeContent) = when (preview.kind) {
                                        StickerStoreManager.TelegramStickerPackKind.TGS_ANIMATED -> Triple(
                                            "Động 60fps (.tgs)",
                                            MaterialTheme.colorScheme.primaryContainer,
                                            MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        StickerStoreManager.TelegramStickerPackKind.WEBM_VIDEO -> Triple(
                                            "Video (.webm → GIF)",
                                            MaterialTheme.colorScheme.tertiaryContainer,
                                            MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                        StickerStoreManager.TelegramStickerPackKind.STATIC_WEBP -> Triple(
                                            "Ảnh tĩnh (.webp)",
                                            MaterialTheme.colorScheme.secondaryContainer,
                                            MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                        StickerStoreManager.TelegramStickerPackKind.MIXED -> Triple(
                                            "Hỗn hợp (${preview.tgsCount} .tgs · ${preview.webmCount} .webm · ${preview.staticCount} tĩnh)",
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                                            MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        StickerStoreManager.TelegramStickerPackKind.PUBLIC_PREVIEW -> Triple(
                                            "Nhập Bot Token để xem rõ .tgs / .webm",
                                            MaterialTheme.colorScheme.surfaceVariant,
                                            MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = preview.title,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (preview.totalCount > 0) {
                                                Text(
                                                    text = "${preview.totalCount} sticker",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        Surface(
                                            color = badgeContainer,
                                            shape = RoundedCornerShape(6.dp),
                                        ) {
                                            Text(
                                                text = badgeText,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Medium,
                                                color = badgeContent,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                !errText.isNullOrBlank() -> {
                                    Text(
                                        text = errText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (showTokenEditor) {
                        OutlinedTextField(
                            value = botTokenInput,
                            onValueChange = { botTokenInput = it },
                            label = { Text("Bot Token (@BotFather)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            placeholder = { Text("123456:ABC-... (nhập 1 lần)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (savedBotToken.isBlank()) {
                            Text(
                                text = "Tự lưu bảo mật cho các lần tải trọn gói động .tgs / .webm sau.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Bot Token đã lưu sẵn",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "Đổi",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { showTokenEditor = true }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = customTitle,
                        onValueChange = { customTitle = it },
                        label = { Text("Tên gói Sticker", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text("Ví dụ: Meme Công Sở", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedButton(
                        onClick = {
                            multiFilePicker.launch(
                                arrayOf(
                                    "image/*",
                                    "video/webm",
                                    "application/zip",
                                    "application/x-zip-compressed",
                                    "application/gzip",
                                    "application/json",
                                )
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (pickedUris.isEmpty()) {
                                "Chọn .tgs / .webm / .webp / .gif / .zip"
                            } else {
                                "Đã chọn ${pickedUris.size} tệp"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (modeTab == 0) {
                        onImportTelegram(telegramInput.trim(), botTokenInput.trim())
                    } else {
                        onImportLocalFiles(customTitle.trim(), pickedUris)
                    }
                },
                enabled = if (modeTab == 0) telegramInput.isNotBlank() else pickedUris.isNotEmpty(),
            ) {
                Text(if (isBusy) "Thêm nền" else "Thêm gói")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        },
    )
}

/**
 * Universal High-DPI & Animated Sticker Renderer matching LoChat Desktop (`mx_MStickerBody`):
 * - `image/tgs` / `.tgs` / `.json`: 60fps vector Lottie animation (`LottieAnimation`)
 * - `video/webm` / `.webm`: Muted looping hardware `TextureView` video sticker
 * - `image/webp` / `image/gif` / `image/png`: Full-resolution `AsyncImage` with `FilterQuality.High`
 */
@Composable
fun StickerVisual(
    localFilePath: String?,
    remoteUrl: String?,
    mimeType: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    onFetchRemoteBytes: (suspend () -> ByteArray?)? = null,
    onPreparePlayableUri: (suspend () -> Uri?)? = null,
) {
    val lowerMime = mimeType.lowercase()
    val lowerLocal = localFilePath?.lowercase().orEmpty()
    val isTgsLottie = lowerMime.contains("tgs") ||
        lowerMime.contains("json") ||
        lowerLocal.endsWith(".json") ||
        lowerLocal.endsWith(".tgs")
    val isWebmVideo = lowerMime.contains("webm") || lowerLocal.endsWith(".webm")

    when {
        isTgsLottie -> {
            val lottieJson by produceState<String?>(initialValue = null, localFilePath, remoteUrl) {
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        val rawBytes: ByteArray? = when {
                            !localFilePath.isNullOrBlank() && File(localFilePath).exists() ->
                                File(localFilePath).readBytes()
                            onFetchRemoteBytes != null -> onFetchRemoteBytes()
                            else -> null
                        }
                        if (rawBytes == null || rawBytes.isEmpty()) return@runCatching null
                        val unpacked = if (rawBytes.size >= 2 &&
                            rawBytes[0] == 0x1F.toByte() &&
                            rawBytes[1] == 0x8B.toByte()
                        ) {
                            GZIPInputStream(ByteArrayInputStream(rawBytes)).use { it.readBytes() }
                        } else {
                            rawBytes
                        }
                        String(unpacked, Charsets.UTF_8).trim().takeIf { it.startsWith("{") }
                    }.getOrNull()
                }
            }

            val jsonSpec = lottieJson
            if (!jsonSpec.isNullOrBlank()) {
                val composition by rememberLottieComposition(LottieCompositionSpec.JsonString(jsonSpec))
                LottieAnimation(
                    composition = composition,
                    iterations = LottieConstants.IterateForever,
                    modifier = modifier,
                )
            } else {
                Box(modifier = modifier, contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }
        }

        isWebmVideo -> {
            val videoUri by produceState<Uri?>(initialValue = null, localFilePath, remoteUrl) {
                value = when {
                    !localFilePath.isNullOrBlank() && File(localFilePath).exists() ->
                        Uri.fromFile(File(localFilePath))
                    onPreparePlayableUri != null -> onPreparePlayableUri()
                    !remoteUrl.isNullOrBlank() -> Uri.parse(remoteUrl)
                    else -> null
                }
            }
            val activeUri = videoUri
            if (activeUri != null) {
                LoopingStickerVideoView(uri = activeUri, modifier = modifier)
            } else {
                Box(modifier = modifier, contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            }
        }

        else -> {
            val model: Any? = localFilePath?.takeIf { it.isNotBlank() }?.let {
                if (it.startsWith("/")) File(it) else it
            } ?: remoteUrl
            AsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun LoopingStickerVideoView(
    uri: Uri,
    modifier: Modifier = Modifier,
) {
    val playerHolder = remember(uri) { arrayOfNulls<MediaPlayer>(1) }
    DisposableEffect(uri) {
        onDispose {
            runCatching {
                playerHolder[0]?.stop()
                playerHolder[0]?.release()
            }
            playerHolder[0] = null
        }
    }

    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = false
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        runCatching {
                            val mp = MediaPlayer()
                            playerHolder[0] = mp
                            mp.setSurface(AndroidSurface(st))
                            mp.setDataSource(ctx, uri)
                            mp.isLooping = true
                            mp.setVolume(0f, 0f)
                            mp.setOnPreparedListener { prepared -> prepared.start() }
                            mp.prepareAsync()
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        runCatching {
                            playerHolder[0]?.stop()
                            playerHolder[0]?.release()
                        }
                        playerHolder[0] = null
                        return true
                    }
                }
            }
        },
        modifier = modifier,
    )
}

const val MENTION_INLINE_AVATAR_PREFIX = "mention_av:"

/**
 * Builds the `InlineTextContent` map that renders a crisp mini circular `LoChatAvatar` inside every
 * `@Mention` pill right before the user's name — matching official LoChat Desktop `.mx_UserPill`.
 */
@Composable
fun rememberMentionInlineContent(
    annotated: AnnotatedString,
    members: List<RoomMember>,
    resolveMxc: (String?, Int?, Int?) -> String?,
): Map<String, InlineTextContent> {
    return remember(annotated, members) {
        val out = LinkedHashMap<String, InlineTextContent>()
        annotated.getStringAnnotations(0, annotated.length).forEach { ann ->
            if (ann.tag == "INLINE_AVATAR_META") {
                // Format: key|title|avatarMxc
                val parts = ann.item.split('|', limit = 3)
                val inlineId = parts.getOrNull(0) ?: return@forEach
                val title = parts.getOrNull(1).orEmpty().ifBlank { "?" }
                val avatarMxc = parts.getOrNull(2).orEmpty()
                if (!out.containsKey(inlineId)) {
                    out[inlineId] = InlineTextContent(
                        placeholder = Placeholder(
                            width = 16.sp,
                            height = 16.sp,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                        )
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            LoChatAvatar(
                                title = title,
                                resolvedAvatarUrl = resolveMxc(avatarMxc.ifBlank { null }, 48, 48),
                                size = 14.dp,
                            )
                        }
                    }
                }
            }
        }
        out
    }
}

/**
 * Renders Matrix message text + full HTML `formatted_body` matching official LoChat Desktop CSS rules:
 * - Recognizes ALL LoChat (`https://app.lochat.com/#/user/@...`, `/#/room/...`) & `matrix.to` permalinks
 * - `@room` (`.mx_AtRoomPill`) & `@me` (`.mx_UserPill_me`): Critical Red background (`#E02D3C`) + white bold text
 * - `@OtherUser` (`.mx_UserPill`): Mini circular avatar + deterministic 6-color LoChat pill (zero underline!)
 *   + clickable `MENTION` annotation that opens the user's profile sheet.
 */
fun buildRichMessageText(
    body: String,
    formattedBody: String?,
    myUserId: String,
    myDisplayName: String,
    isDark: Boolean,
    criticalPillBg: Color,
    criticalPillFg: Color,
    linkColor: Color,
    codeBg: Color,
    members: List<RoomMember> = emptyList(),
    enableInlineAvatars: Boolean = true,
): AnnotatedString {
    if (!formattedBody.isNullOrBlank()) {
        val parsed = parseMatrixFormattedHtml(
            html = formattedBody,
            myUserId = myUserId,
            myDisplayName = myDisplayName,
            isDark = isDark,
            criticalPillBg = criticalPillBg,
            criticalPillFg = criticalPillFg,
            linkColor = linkColor,
            codeBg = codeBg,
            members = members,
            enableInlineAvatars = enableInlineAvatars,
        )
        if (parsed.text.isNotBlank()) {
            return parsed
        }
    }

    val cleanedBody = MatrixClientEngine.cleanBodyLinksAndMentions(body) { uid ->
        val m = members.firstOrNull { it.userId.equals(uid, ignoreCase = true) }
        when {
            m != null && m.displayName.isNotBlank() && m.displayName != m.randomLocalpart -> m.displayName
            m != null && m.customHandle.isNotBlank() -> m.customHandle.removePrefix("@")
            m != null -> m.displayName
            else -> uid.removePrefix("@").substringBefore(":")
        }
    }

    return buildAnnotatedString {
        appendPlainSegmentWithTokens(
            text = cleanedBody,
            myUserId = myUserId,
            myDisplayName = myDisplayName,
            isDark = isDark,
            criticalPillBg = criticalPillBg,
            criticalPillFg = criticalPillFg,
            linkColor = linkColor,
            members = members,
            enableInlineAvatars = enableInlineAvatars,
        )
    }
}

private fun resolveMentionMember(
    rawTargetOrName: String,
    fallbackLabel: String,
    members: List<RoomMember>,
): Triple<String, String, String> {
    val cleanToken = rawTargetOrName.trim()
    val bare = cleanToken.removePrefix("@")
    val matched = members.firstOrNull { m ->
        m.userId.equals(cleanToken, ignoreCase = true) ||
            m.displayName.equals(bare, ignoreCase = true) ||
            (m.customUsername.isNotBlank() && m.customUsername.removePrefix("@").equals(bare, ignoreCase = true)) ||
            m.randomLocalpart.equals(bare, ignoreCase = true)
    }
    if (matched != null) {
        val label = when {
            matched.displayName.isNotBlank() && matched.displayName != matched.randomLocalpart -> matched.displayName
            matched.customHandle.isNotBlank() -> matched.customHandle.removePrefix("@")
            fallbackLabel.isNotBlank() && !fallbackLabel.startsWith("@00") && !fallbackLabel.startsWith("http", true) ->
                fallbackLabel.removePrefix("@")
            else -> matched.displayName
        }
        return Triple(matched.userId, label, matched.avatarMxc)
    }
    val cleanLabel = when {
        fallbackLabel.isNotBlank() && !fallbackLabel.startsWith("http", true) -> fallbackLabel.removePrefix("@")
        cleanToken.startsWith("@") && cleanToken.contains(":") -> cleanToken.removePrefix("@").substringBefore(":")
        else -> bare
    }
    return Triple(cleanToken, cleanLabel, "")
}

private fun AnnotatedString.Builder.appendUserMentionPill(
    mentionAnnotationTarget: String,
    displayLabel: String,
    avatarMxc: String,
    colorSeed: String,
    isSelf: Boolean,
    isDark: Boolean,
    criticalPillBg: Color,
    criticalPillFg: Color,
    enableInlineAvatars: Boolean,
) {
    val inlineId = "$MENTION_INLINE_AVATAR_PREFIX${mentionAnnotationTarget.hashCode()}"
    pushStringAnnotation(tag = "MENTION", annotation = mentionAnnotationTarget)
    if (enableInlineAvatars) {
        pushStringAnnotation(
            tag = "INLINE_AVATAR_META",
            annotation = "$inlineId|${displayLabel.replace('|', ' ')}|$avatarMxc",
        )
    }
    if (isSelf) {
        pushStyle(
            SpanStyle(
                background = criticalPillBg,
                color = criticalPillFg,
                fontWeight = FontWeight.Bold,
                textDecoration = TextDecoration.None,
            )
        )
    } else {
        val userColor = loChatUsernameColor(colorSeed, isDark)
        pushStyle(
            SpanStyle(
                background = userColor.copy(alpha = if (isDark) 0.24f else 0.15f),
                color = userColor,
                fontWeight = FontWeight.SemiBold,
                textDecoration = TextDecoration.None,
            )
        )
    }
    append(" ")
    if (enableInlineAvatars) {
        appendInlineContent(id = inlineId, alternateText = "@")
        append(" ${displayLabel.removePrefix("@")} ")
    } else {
        append("@${displayLabel.removePrefix("@")} ")
    }
    pop() // SpanStyle
    if (enableInlineAvatars) {
        pop() // INLINE_AVATAR_META
    }
    pop() // MENTION
}

private val KnownBareDomainTlds = setOf(
    // Global gTLDs & tech/business/media TLDs
    "com", "net", "org", "edu", "gov", "mil", "int", "io", "ai", "co", "me", "app", "dev",
    "online", "xyz", "vip", "top", "club", "pro", "site", "live", "fun", "store", "shop",
    "tech", "cloud", "work", "space", "website", "link", "click", "page", "blog", "news",
    "media", "world", "today", "digital", "network", "group", "team", "zone", "center",
    "solutions", "services", "systems", "company", "agency", "studio", "design", "money",
    "finance", "trade", "bet", "win", "game", "games", "play", "gg", "tv", "cc", "bot",
    "chat", "im", "ly", "gl", "be", "to", "sh", "so", "is", "it", "info", "biz", "name",
    "mobi", "tel", "asia", "one", "plus", "run", "lol", "wtf", "rocks", "social", "community",
    "support", "help", "care", "Life", "life", "style", "fashion", "art", "music", "video",
    "photos", "pics", "gallery", "stream", "watch", "tube", "press", "pub", "wiki", "guide",
    "docs", "tools", "software", "codes", "host", "domains", "email", "mail", "market",
    "deals", "sale", "cash", "pay", "bank", "exchange", "capital", "fund", "ventures",
    "ltd", "inc", "corp", "llc", "gmbh", "global", "international", "express", "delivery",
    // Country code TLDs
    "vn", "us", "uk", "ca", "au", "nz", "de", "fr", "es", "pt", "nl", "ch", "at", "se",
    "no", "dk", "fi", "pl", "cz", "hu", "ro", "bg", "gr", "tr", "ru", "ua", "by", "kz",
    "cn", "jp", "kr", "tw", "hk", "mo", "sg", "my", "th", "id", "ph", "kh", "la", "mm",
    "in", "pk", "bd", "lk", "np", "ae", "sa", "il", "qa", "kw", "eg", "za", "ng", "ke",
    "br", "mx", "ar", "cl", "co", "pe", "ve", "ws", "fm", "am", "pm", "re", "yt", "vc",
    "tk", "ml", "ga", "cf", "gq", "su", "eu",
)

private val ExcludedFileExtensions = setOf(
    "png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "ico", "heic", "avif",
    "mp4", "m4v", "mov", "webm", "mkv", "avi", "3gp", "flv", "wmv",
    "mp3", "wav", "ogg", "m4a", "aac", "flac", "opus",
    "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "rtf",
    "zip", "rar", "7z", "tar", "gz", "bz2", "tgs",
    "json", "xml", "yaml", "yml", "ini", "cfg", "log",
    "apk", "aab", "ipa", "exe", "msi", "dmg", "deb", "rpm",
    "kt", "kts", "java", "js", "jsx", "ts", "tsx", "py", "rb", "go", "rs", "cpp", "c", "h", "cs", "php",
)

private val PlainTokenRegex = Regex(
    buildString {
        // 1: Markdown link [Label](url)
        append("""\[([^\]\n]{1,120})]\(((?:https?|ftp|lochat|tg)://[^\s<>()]+(?:\([^\s<>()]*\)[^\s<>()]*)*)\)""")
        append("|")
        // 2: Explicit scheme URL (http, https, ftp, lochat, tg, mailto, tel)
        append("""((?:https?|ftp|lochat|tg)://[^\s<>"]+|mailto:[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}|tel:\+?[0-9][0-9-]{6,16})""")
        append("|")
        // 3: www. URLs
        append("""(\bwww\.[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)+(?::\d{2,5})?(?:/[^\s<>"]*)?)""")
        append("|")
        // 4: Email address (prevents @domain inside email from becoming a @mention pill!)
        append("""([a-zA-Z0-9._%+-]+@[a-zA-Z0-9-]+(?:\.[a-zA-Z0-9-]+)*\.[a-zA-Z]{2,18}\b)""")
        append("|")
        // 5: IPv4 URL with :port or /path
        append("""(\b(?:\d{1,3}\.){3}\d{1,3}(?::\d{2,5}(?:/[^\s<>"]*)?|/[^\s<>"]+))""")
        append("|")
        // 6: Bare domain URL (domain.tld, sub.domain.tld:port/path?query#hash)
        append("""((?<![@/.\p{L}\p{N}_-])(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\.)+([a-zA-Z]{2,18})(?::\d{2,5})?(?:/[^\s<>"]*)?)""")
        append("|")
        // 7: @room
        append("""(@room\b)""")
        append("|")
        // 8: @user mention (only when NOT preceded by email/word character)
        append("""((?<![\p{L}\p{N}._%+-])@[\p{L}\p{N}._-]+(?:\s+[\p{L}\p{N}._-]+){0,2})""")
    },
    RegexOption.IGNORE_CASE,
)

private fun splitTrailingUrlPunctuation(raw: String): Pair<String, String> {
    var end = raw.length
    while (end > 0) {
        val ch = raw[end - 1]
        val shouldTrim = when (ch) {
            '.', ',', ';', ':', '!', '?', '\'', '"', '”', '’', '»', '>' -> true
            ')' -> {
                val sub = raw.substring(0, end)
                sub.count { it == ')' } > sub.count { it == '(' }
            }
            ']' -> {
                val sub = raw.substring(0, end)
                sub.count { it == ']' } > sub.count { it == '[' }
            }
            '}' -> {
                val sub = raw.substring(0, end)
                sub.count { it == '}' } > sub.count { it == '{' }
            }
            else -> false
        }
        if (shouldTrim) {
            end--
        } else {
            break
        }
    }
    return raw.substring(0, end) to raw.substring(end)
}

private fun isValidBareDomainCandidate(fullMatch: String, tldRaw: String): Boolean {
    val tld = tldRaw.lowercase()
    val hasPathOrPort = fullMatch.contains('/') || fullMatch.contains(':')
    if (ExcludedFileExtensions.contains(tld) && !hasPathOrPort) return false
    if (KnownBareDomainTlds.contains(tld)) return true
    // Also accept any 2-12 letter ASCII TLD when explicitly followed by `:port` or `/path`
    return hasPathOrPort && tld.length in 2..12
}

private fun AnnotatedString.Builder.appendClickableUrlSpan(
    displayLabel: String,
    rawHref: String,
    myUserId: String,
    isDark: Boolean,
    criticalPillBg: Color,
    criticalPillFg: Color,
    linkColor: Color,
    members: List<RoomMember>,
    enableInlineAvatars: Boolean,
) {
    val normalizedHref = when {
        rawHref.startsWith("http://", true) ||
            rawHref.startsWith("https://", true) ||
            rawHref.startsWith("mailto:", true) ||
            rawHref.startsWith("tel:", true) ||
            rawHref.startsWith("ftp://", true) ||
            rawHref.startsWith("lochat://", true) ||
            rawHref.startsWith("tg://", true) -> rawHref
        else -> "https://$rawHref"
    }
    val lochatEntity = MatrixClientEngine.extractLoChatOrMatrixTarget(normalizedHref)
    if (lochatEntity != null && lochatEntity.startsWith("@")) {
        val fallback = if (!displayLabel.startsWith("http", true)) displayLabel else ""
        val (resolvedUid, dispLabel, avMxc) = resolveMentionMember(lochatEntity, fallback, members)
        val isSelf = resolvedUid.equals(myUserId, ignoreCase = true)
        appendUserMentionPill(
            mentionAnnotationTarget = resolvedUid,
            displayLabel = dispLabel,
            avatarMxc = avMxc,
            colorSeed = resolvedUid,
            isSelf = isSelf,
            isDark = isDark,
            criticalPillBg = criticalPillBg,
            criticalPillFg = criticalPillFg,
            enableInlineAvatars = enableInlineAvatars,
        )
    } else {
        pushStringAnnotation(tag = "URL", annotation = normalizedHref)
        pushStyle(
            SpanStyle(
                color = linkColor,
                textDecoration = TextDecoration.Underline,
                fontWeight = FontWeight.Medium,
            )
        )
        append(displayLabel)
        pop()
        pop()
    }
}

private fun AnnotatedString.Builder.appendPlainSegmentWithTokens(
    text: String,
    myUserId: String,
    myDisplayName: String,
    isDark: Boolean,
    criticalPillBg: Color,
    criticalPillFg: Color,
    linkColor: Color,
    members: List<RoomMember>,
    enableInlineAvatars: Boolean,
) {
    var cursor = 0
    for (match in PlainTokenRegex.findAll(text)) {
        if (match.range.first < cursor) continue
        if (match.range.first > cursor) {
            append(text.substring(cursor, match.range.first))
        }

        val mdLabel = match.groups[1]?.value
        val mdUrl = match.groups[2]?.value
        val explicitUrl = match.groups[3]?.value
        val wwwUrl = match.groups[4]?.value
        val emailAddr = match.groups[5]?.value
        val ipv4Url = match.groups[6]?.value
        val bareDomainUrl = match.groups[7]?.value
        val bareDomainTld = match.groups[8]?.value
        val atRoomGroup = match.groups[9]?.value
        val rawMentionGroup = match.groups[10]?.value

        when {
            mdLabel != null && mdUrl != null -> {
                appendClickableUrlSpan(
                    displayLabel = mdLabel,
                    rawHref = mdUrl,
                    myUserId = myUserId,
                    isDark = isDark,
                    criticalPillBg = criticalPillBg,
                    criticalPillFg = criticalPillFg,
                    linkColor = linkColor,
                    members = members,
                    enableInlineAvatars = enableInlineAvatars,
                )
                cursor = match.range.last + 1
            }

            explicitUrl != null || wwwUrl != null || ipv4Url != null -> {
                val raw = explicitUrl ?: wwwUrl ?: ipv4Url!!
                val (cleanUrl, trailing) = splitTrailingUrlPunctuation(raw)
                if (cleanUrl.isNotEmpty()) {
                    val normalizedHref = if (ipv4Url != null && !cleanUrl.contains("://")) {
                        "http://$cleanUrl"
                    } else {
                        cleanUrl
                    }
                    appendClickableUrlSpan(
                        displayLabel = cleanUrl,
                        rawHref = normalizedHref,
                        myUserId = myUserId,
                        isDark = isDark,
                        criticalPillBg = criticalPillBg,
                        criticalPillFg = criticalPillFg,
                        linkColor = linkColor,
                        members = members,
                        enableInlineAvatars = enableInlineAvatars,
                    )
                    if (trailing.isNotEmpty()) append(trailing)
                } else {
                    append(raw)
                }
                cursor = match.range.last + 1
            }

            emailAddr != null -> {
                val (cleanMail, trailing) = splitTrailingUrlPunctuation(emailAddr)
                pushStringAnnotation(tag = "URL", annotation = "mailto:$cleanMail")
                pushStyle(
                    SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline,
                        fontWeight = FontWeight.Medium,
                    )
                )
                append(cleanMail)
                pop()
                pop()
                if (trailing.isNotEmpty()) append(trailing)
                cursor = match.range.last + 1
            }

            bareDomainUrl != null && bareDomainTld != null -> {
                val (cleanDomain, trailing) = splitTrailingUrlPunctuation(bareDomainUrl)
                val effectiveTld = cleanDomain.substringBefore('/').substringBefore(':').substringAfterLast('.', "")
                if (cleanDomain.isNotEmpty() && isValidBareDomainCandidate(cleanDomain, effectiveTld)) {
                    appendClickableUrlSpan(
                        displayLabel = cleanDomain,
                        rawHref = "https://$cleanDomain",
                        myUserId = myUserId,
                        isDark = isDark,
                        criticalPillBg = criticalPillBg,
                        criticalPillFg = criticalPillFg,
                        linkColor = linkColor,
                        members = members,
                        enableInlineAvatars = enableInlineAvatars,
                    )
                    if (trailing.isNotEmpty()) append(trailing)
                } else {
                    append(bareDomainUrl)
                }
                cursor = match.range.last + 1
            }

            atRoomGroup != null -> {
                pushStyle(
                    SpanStyle(
                        background = criticalPillBg,
                        color = criticalPillFg,
                        fontWeight = FontWeight.Bold,
                    )
                )
                append(" @room ")
                pop()
                cursor = match.range.last + 1
            }

            rawMentionGroup != null -> {
                val afterAt = rawMentionGroup.removePrefix("@")
                val multiWordMember = members
                    .filter { it.displayName.contains(' ') && afterAt.startsWith(it.displayName, ignoreCase = true) }
                    .maxByOrNull { it.displayName.length }
                val effectiveMentionText = if (multiWordMember != null) {
                    "@${afterAt.substring(0, multiWordMember.displayName.length)}"
                } else {
                    "@${afterAt.substringBefore(' ')}"
                }
                val bareName = effectiveMentionText.removePrefix("@")
                val (resolvedUid, dispLabel, avMxc) = resolveMentionMember(effectiveMentionText, bareName, members)
                val myLocalpart = myUserId.removePrefix("@").substringBefore(":")
                val isSelf = resolvedUid.equals(myUserId, ignoreCase = true) ||
                    (myDisplayName.isNotBlank() && bareName.equals(myDisplayName, ignoreCase = true)) ||
                    (myLocalpart.isNotBlank() && bareName.equals(myLocalpart, ignoreCase = true))

                appendUserMentionPill(
                    mentionAnnotationTarget = resolvedUid,
                    displayLabel = dispLabel,
                    avatarMxc = avMxc,
                    colorSeed = resolvedUid,
                    isSelf = isSelf,
                    isDark = isDark,
                    criticalPillBg = criticalPillBg,
                    criticalPillFg = criticalPillFg,
                    enableInlineAvatars = enableInlineAvatars,
                )
                cursor = match.range.first + effectiveMentionText.length
            }
        }
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}

private fun parseHexColorOrNull(raw: String?): Color? {
    if (raw.isNullOrBlank()) return null
    val clean = raw.trim().removePrefix("#")
    if (clean.length != 6) return null
    val rgb = clean.toLongOrNull(16) ?: return null
    return Color(0xFF000000L or rgb)
}

private val HtmlTagTokenRegex = Regex("""<(/?)([a-zA-Z][a-zA-Z0-9]*)\b([^>]*)>""")
private val HtmlHrefExtractRegex = Regex("""\bhref\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>"']+))""", RegexOption.IGNORE_CASE)
private val HtmlFgColorAttrRegex = Regex("""(?:data-mx-color|(?:^|\s)color)\s*=\s*["']?(#[0-9a-fA-F]{6})["']?""", RegexOption.IGNORE_CASE)
private val HtmlBgColorAttrRegex = Regex("""data-mx-bg-color\s*=\s*["']?(#[0-9a-fA-F]{6})["']?""", RegexOption.IGNORE_CASE)
private val HtmlInlineStyleColorRegex = Regex("""(?<!background-)color\s*:\s*(#[0-9a-fA-F]{6})""", RegexOption.IGNORE_CASE)
private val HtmlInlineStyleBgRegex = Regex("""background(?:-color)?\s*:\s*(#[0-9a-fA-F]{6})""", RegexOption.IGNORE_CASE)

private data class OpenHtmlTagFrame(
    val tag: String,
    val pushedStyles: Int,
    val pushedAnnotations: Int,
    val suffixText: String = "",
    val isAnchor: Boolean = false,
)

/**
 * Stack-based Streaming HTML Renderer & Auto-Linkifier:
 * Preserves nested inline styles (`<b><a href="...">...</a></b>`, `<span color>https://...</span>`,
 * `<strong>domain.xyz/path</strong>`, `<code>https://...</code>`) so NO link inside formatted HTML
 * or notification cards is ever swallowed as plain text.
 */
private fun parseMatrixFormattedHtml(
    html: String,
    myUserId: String,
    myDisplayName: String,
    isDark: Boolean,
    criticalPillBg: Color,
    criticalPillFg: Color,
    linkColor: Color,
    codeBg: Color,
    members: List<RoomMember>,
    enableInlineAvatars: Boolean,
): AnnotatedString {
    val preNormalized = html
        .replace(Regex("<mx-reply>[\\s\\S]*?</mx-reply>", RegexOption.IGNORE_CASE), "")
        .replace(Regex("<img\\b[^>]*/?>", RegexOption.IGNORE_CASE), "")
        .replace(Regex("<hr\\s*/?>", RegexOption.IGNORE_CASE), "\n──────────\n")
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<li[^>]*>", RegexOption.IGNORE_CASE), "\n• ")
        .replace(Regex("</li>", RegexOption.IGNORE_CASE), "")
        .replace(Regex("</?(ul|ol)[^>]*>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<blockquote[^>]*>", RegexOption.IGNORE_CASE), "\n▎ ")
        .replace(Regex("</blockquote>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</tr>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</t[dh]>\\s*<t[dh][^>]*>", RegexOption.IGNORE_CASE), "  |  ")
        .replace(Regex("</?(table|thead|tbody|tr|td|th)[^>]*>", RegexOption.IGNORE_CASE), "")
        .replace(Regex("</(p|div)>\\s*<(p|div)[^>]*>", RegexOption.IGNORE_CASE), "\n\n")
        .replace(Regex("</?(p|div)[^>]*>", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()

    return buildAnnotatedString {
        val stack = ArrayDeque<OpenHtmlTagFrame>()
        var cursor = 0

        fun emitTextSegment(rawSeg: String) {
            if (rawSeg.isEmpty()) return
            val decoded = decodeHtmlEntities(rawSeg)
            val insideAnchor = stack.any { it.isAnchor }
            if (insideAnchor) {
                append(decoded)
            } else {
                appendPlainSegmentWithTokens(
                    text = decoded,
                    myUserId = myUserId,
                    myDisplayName = myDisplayName,
                    isDark = isDark,
                    criticalPillBg = criticalPillBg,
                    criticalPillFg = criticalPillFg,
                    linkColor = linkColor,
                    members = members,
                    enableInlineAvatars = enableInlineAvatars,
                )
            }
        }

        val matches = HtmlTagTokenRegex.findAll(preNormalized).toList()
        var idx = 0
        while (idx < matches.size) {
            val m = matches[idx]
            if (m.range.first > cursor) {
                emitTextSegment(preNormalized.substring(cursor, m.range.first))
            }

            val isClosing = m.groupValues[1] == "/"
            val tagName = m.groupValues[2].lowercase()
            val attrs = m.groupValues[3]
            val selfClosing = attrs.trimEnd().endsWith("/")

            if (!isClosing && tagName == "a") {
                val hrefMatch = HtmlHrefExtractRegex.find(attrs)
                val rawHref = (hrefMatch?.groups?.get(1)?.value
                    ?: hrefMatch?.groups?.get(2)?.value
                    ?: hrefMatch?.groups?.get(3)?.value)
                    ?.let { decodeHtmlEntities(it).trim() }
                    .orEmpty()

                // Look ahead for matching </a> to inspect visible label for @mention / @room pills
                val closeTagRegex = Regex("</a\\s*>", RegexOption.IGNORE_CASE)
                val closeMatch = closeTagRegex.find(preNormalized, m.range.last + 1)
                if (closeMatch != null && rawHref.isNotEmpty()) {
                    val innerRaw = preNormalized.substring(m.range.last + 1, closeMatch.range.first)
                    val cleanLabel = decodeHtmlEntities(stripRemainingHtmlTags(innerRaw)).trim()
                    val lochatTarget = MatrixClientEngine.extractLoChatOrMatrixTarget(rawHref)

                    when {
                        cleanLabel.equals("@room", ignoreCase = true) -> {
                            pushStyle(
                                SpanStyle(
                                    background = criticalPillBg,
                                    color = criticalPillFg,
                                    fontWeight = FontWeight.Bold,
                                    textDecoration = TextDecoration.None,
                                )
                            )
                            append(" @room ")
                            pop()
                        }

                        lochatTarget != null && lochatTarget.startsWith("@") -> {
                            val (resolvedUid, dispLabel, avMxc) = resolveMentionMember(lochatTarget, cleanLabel, members)
                            val isSelf = resolvedUid.equals(myUserId, ignoreCase = true)
                            appendUserMentionPill(
                                mentionAnnotationTarget = resolvedUid,
                                displayLabel = dispLabel,
                                avatarMxc = avMxc,
                                colorSeed = resolvedUid,
                                isSelf = isSelf,
                                isDark = isDark,
                                criticalPillBg = criticalPillBg,
                                criticalPillFg = criticalPillFg,
                                enableInlineAvatars = enableInlineAvatars,
                            )
                        }

                        lochatTarget != null -> {
                            val roomColor = loChatUsernameColor(lochatTarget, isDark)
                            pushStringAnnotation(tag = "URL", annotation = rawHref)
                            pushStyle(
                                SpanStyle(
                                    background = roomColor.copy(alpha = if (isDark) 0.22f else 0.14f),
                                    color = roomColor,
                                    fontWeight = FontWeight.SemiBold,
                                    textDecoration = TextDecoration.None,
                                )
                            )
                            append(" ${cleanLabel.ifBlank { lochatTarget }} ")
                            pop()
                            pop()
                        }

                        else -> {
                            val fullHref = when {
                                rawHref.startsWith("http://", true) ||
                                    rawHref.startsWith("https://", true) ||
                                    rawHref.startsWith("mailto:", true) ||
                                    rawHref.startsWith("tel:", true) ||
                                    rawHref.startsWith("lochat://", true) ||
                                    rawHref.startsWith("tg://", true) -> rawHref
                                else -> "https://$rawHref"
                            }
                            pushStringAnnotation(tag = "URL", annotation = fullHref)
                            pushStyle(
                                SpanStyle(
                                    color = linkColor,
                                    textDecoration = TextDecoration.Underline,
                                    fontWeight = FontWeight.Medium,
                                )
                            )
                            append(cleanLabel.ifBlank { rawHref })
                            pop()
                            pop()
                        }
                    }

                    cursor = closeMatch.range.last + 1
                    while (idx < matches.size && matches[idx].range.first < cursor) {
                        idx++
                    }
                    continue
                }
            }

            if (!isClosing && !selfClosing) {
                var pushedStyles = 0
                var suffix = ""
                when (tagName) {
                    "b", "strong" -> {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                        pushedStyles = 1
                    }
                    "i", "em" -> {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        pushedStyles = 1
                    }
                    "u", "ins" -> {
                        pushStyle(SpanStyle(textDecoration = TextDecoration.Underline))
                        pushedStyles = 1
                    }
                    "s", "del", "strike" -> {
                        pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                        pushedStyles = 1
                    }
                    "h1", "h2", "h3", "h4", "h5", "h6" -> {
                        val sizeSp = when (tagName) {
                            "h1" -> 19.sp
                            "h2" -> 17.sp
                            else -> 16.sp
                        }
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = sizeSp))
                        pushedStyles = 1
                        suffix = "\n"
                    }
                    "pre" -> {
                        append("\n")
                        pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg, fontSize = 13.sp))
                        pushedStyles = 1
                        suffix = "\n"
                    }
                    "code" -> {
                        pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg))
                        pushedStyles = 1
                    }
                    "font", "span" -> {
                        val fgHex = HtmlFgColorAttrRegex.find(attrs)?.groupValues?.getOrNull(1)
                            ?: HtmlInlineStyleColorRegex.find(attrs)?.groupValues?.getOrNull(1)
                        val bgHex = HtmlBgColorAttrRegex.find(attrs)?.groupValues?.getOrNull(1)
                            ?: HtmlInlineStyleBgRegex.find(attrs)?.groupValues?.getOrNull(1)
                        val fg = parseHexColorOrNull(fgHex)
                        val bg = parseHexColorOrNull(bgHex)
                        if (fg != null || bg != null) {
                            pushStyle(SpanStyle(color = fg ?: Color.Unspecified, background = bg ?: Color.Unspecified))
                            pushedStyles = 1
                        }
                    }
                }
                stack.addLast(
                    OpenHtmlTagFrame(
                        tag = tagName,
                        pushedStyles = pushedStyles,
                        pushedAnnotations = 0,
                        suffixText = suffix,
                    )
                )
            } else if (isClosing) {
                val matchIdx = stack.indexOfLast { it.tag == tagName }
                if (matchIdx >= 0) {
                    while (stack.size > matchIdx) {
                        val top = stack.removeLast()
                        if (top.suffixText.isNotEmpty()) append(top.suffixText)
                        repeat(top.pushedStyles) { pop() }
                        repeat(top.pushedAnnotations) { pop() }
                    }
                }
            }

            cursor = m.range.last + 1
            idx++
        }

        if (cursor < preNormalized.length) {
            emitTextSegment(preNormalized.substring(cursor))
        }

        while (stack.isNotEmpty()) {
            val top = stack.removeLast()
            if (top.suffixText.isNotEmpty()) append(top.suffixText)
            repeat(top.pushedStyles) { pop() }
            repeat(top.pushedAnnotations) { pop() }
        }
    }
}

private fun stripRemainingHtmlTags(input: String): String =
    input.replace(Regex("<[^>]+>"), "")

private fun decodeHtmlEntities(input: String): String = input
    .replace("&amp;", "&")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&#x27;", "'")
    .replace("&nbsp;", " ")
