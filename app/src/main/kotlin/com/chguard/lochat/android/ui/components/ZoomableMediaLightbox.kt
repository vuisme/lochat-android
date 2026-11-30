package com.chguard.lochat.android.ui.components

import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Poll
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.SubcomposeAsyncImage
import com.chguard.lochat.android.data.model.EncryptedFileInfo
import com.chguard.lochat.android.data.model.MessageContent
import com.chguard.lochat.android.data.model.ReadReceiptUser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class LightboxMediaItem(
    val id: String,
    val title: String,
    val senderName: String = "",
    val timestamp: Long = 0L,
    val fullUrl: String,
    val mxcUrl: String? = null,
    val encryptedFile: EncryptedFileInfo? = null,
    val mimeType: String = "image/jpeg",
)

/**
 * Fullscreen Gesture-Optimized Image & Gallery Lightbox matching LoChat Desktop `cx_GalleryViewer`:
 * - Multi-page HorizontalPager across room/album photos
 * - Pinch-to-zoom (1x..5x) + Double-tap focal zoom (1x <-> 2.6x) + Bounded pan
 * - Vertical swipe-down to dismiss smoothly when at 1x scale
 * - Single tap toggles HUD controls (never closes accidentally)
 * - Rotate 90°, Save to Device Gallery, Save to Sticker Store, and External Share
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ZoomableMediaLightbox(
    items: List<LightboxMediaItem>,
    initialIndex: Int,
    onSaveToGallery: (LightboxMediaItem) -> Unit,
    onSaveAsSticker: (LightboxMediaItem) -> Unit,
    onShareItem: (LightboxMediaItem) -> Unit,
    onDismiss: () -> Unit,
) {
    if (items.isEmpty()) return
    val safeInitial = initialIndex.coerceIn(0, items.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { items.size })
    var showChrome by remember { mutableStateOf(true) }
    var currentPageZoomed by remember { mutableStateOf(false) }
    var dismissDragY by remember { mutableFloatStateOf(0f) }
    var rotationQuarter by remember(pagerState.currentPage) { mutableIntStateOf(0) }

    val backgroundAlpha = (1f - (abs(dismissDragY) / 900f)).coerceIn(0.25f, 0.98f)
    val activeItem = items[pagerState.currentPage.coerceIn(0, items.lastIndex)]

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = backgroundAlpha)),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !currentPageZoomed && abs(dismissDragY) < 12f,
                modifier = Modifier.fillMaxSize(),
            ) { pageIndex ->
                val item = items[pageIndex]
                ZoomableImageStage(
                    item = item,
                    rotationDegrees = if (pageIndex == pagerState.currentPage) rotationQuarter * 90f else 0f,
                    onZoomStateChanged = { zoomed ->
                        if (pageIndex == pagerState.currentPage) {
                            currentPageZoomed = zoomed
                        }
                    },
                    onSingleTap = { showChrome = !showChrome },
                    onVerticalDismissDrag = { dy -> dismissDragY = dy },
                    onDismiss = onDismiss,
                )
            }

            if (showChrome) {
                // Top HUD Bar (cutout-safe on Xiaomi / notched phones in portrait & landscape)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .windowInsetsPadding(
                            androidx.compose.foundation.layout.WindowInsets.statusBars
                                .union(androidx.compose.foundation.layout.WindowInsets.displayCutout)
                                .only(
                                    androidx.compose.foundation.layout.WindowInsetsSides.Top +
                                        androidx.compose.foundation.layout.WindowInsetsSides.Horizontal
                                )
                        )
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Đóng", tint = Color.White)
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (items.size > 1) {
                                "${pagerState.currentPage + 1} / ${items.size}" +
                                    if (activeItem.senderName.isNotBlank()) " • ${activeItem.senderName}" else ""
                            } else {
                                activeItem.senderName.ifBlank { activeItem.title.ifBlank { "Hình ảnh" } }
                            },
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (activeItem.timestamp > 0L) {
                            Text(
                                text = SimpleDateFormat("HH:mm • dd/MM/yyyy", Locale.getDefault())
                                    .format(Date(activeItem.timestamp)),
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }

                    IconButton(onClick = { rotationQuarter = (rotationQuarter + 1) % 4 }) {
                        Icon(Icons.Rounded.RotateRight, contentDescription = "Xoay ảnh", tint = Color.White)
                    }

                    IconButton(onClick = { onSaveAsSticker(activeItem) }) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = "Lưu làm Sticker", tint = Color.White)
                    }

                    IconButton(onClick = { onSaveToGallery(activeItem) }) {
                        Icon(Icons.Rounded.Download, contentDescription = "Lưu về máy", tint = Color.White)
                    }

                    IconButton(onClick = { onShareItem(activeItem) }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Chia sẻ", tint = Color.White)
                    }
                }

                // Bottom caption bar if meaningful
                if (activeItem.title.isNotBlank() &&
                    !activeItem.title.equals("Hình ảnh", ignoreCase = true) &&
                    !activeItem.title.startsWith("tep_", ignoreCase = true)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(Color.Black.copy(alpha = 0.52f))
                            .windowInsetsPadding(
                                androidx.compose.foundation.layout.WindowInsets.navigationBars
                                    .union(androidx.compose.foundation.layout.WindowInsets.displayCutout)
                                    .only(
                                        androidx.compose.foundation.layout.WindowInsetsSides.Bottom +
                                            androidx.compose.foundation.layout.WindowInsetsSides.Horizontal
                                    )
                            )
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = activeItem.title,
                            color = Color.White.copy(alpha = 0.9f),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImageStage(
    item: LightboxMediaItem,
    rotationDegrees: Float,
    onZoomStateChanged: (Boolean) -> Unit,
    onSingleTap: () -> Unit,
    onVerticalDismissDrag: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    var dragDismissY by remember(item.id) { mutableFloatStateOf(0f) }
    var stageSize by remember { mutableStateOf(IntSize.Zero) }

    val animatedScale by animateFloatAsState(
        targetValue = scale,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "lightbox_zoom",
    )

    LaunchedEffect(scale > 1.03f) {
        onZoomStateChanged(scale > 1.03f)
    }

    fun clampOffset(raw: Offset, targetScale: Float): Offset {
        if (targetScale <= 1.01f || stageSize.width == 0 || stageSize.height == 0) return Offset.Zero
        val maxX = (stageSize.width * (targetScale - 1f)) / 2f
        val maxY = (stageSize.height * (targetScale - 1f)) / 2f
        return Offset(
            x = raw.x.coerceIn(-maxX, maxX),
            y = raw.y.coerceIn(-maxY, maxY),
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { stageSize = it }
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapPos ->
                        if (scale > 1.08f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val nextScale = 2.65f
                            val center = Offset(stageSize.width / 2f, stageSize.height / 2f)
                            val focusShift = (center - tapPos) * (nextScale - 1f)
                            scale = nextScale
                            offset = clampOffset(focusShift, nextScale)
                        }
                    },
                )
            }
            .pointerInput(item.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var verticalDragMode = false
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2) {
                            verticalDragMode = false
                            dragDismissY = 0f
                            onVerticalDismissDrag(0f)
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = false)
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                val prevScale = scale
                                val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                                val center = Offset(stageSize.width / 2f, stageSize.height / 2f)
                                val centroidOffset = if (centroid != Offset.Unspecified) centroid - center else Offset.Zero
                                val adjustedOffset = (offset + panChange) * (newScale / prevScale) -
                                    centroidOffset * (newScale / prevScale - 1f)
                                scale = newScale
                                offset = clampOffset(adjustedOffset, newScale)
                                event.changes.forEach { ch ->
                                    if (ch.positionChanged()) ch.consume()
                                }
                            }
                        } else if (pressedCount == 1) {
                            val pan = event.calculatePan()
                            if (scale > 1.03f) {
                                val nextOffset = clampOffset(offset + pan, scale)
                                val consumedX = abs(nextOffset.x - offset.x) > 0.5f
                                val consumedY = abs(nextOffset.y - offset.y) > 0.5f
                                offset = nextOffset
                                if (consumedX || consumedY) {
                                    event.changes.forEach { ch ->
                                        if (ch.positionChanged()) ch.consume()
                                    }
                                }
                            } else {
                                // At 1x scale: allow vertical swipe-down to close while leaving horizontal swipe for Pager
                                if (!verticalDragMode && abs(pan.y) > 10f && abs(pan.y) > abs(pan.x) * 1.35f) {
                                    verticalDragMode = true
                                }
                                if (verticalDragMode) {
                                    dragDismissY += pan.y
                                    onVerticalDismissDrag(dragDismissY)
                                    event.changes.forEach { ch ->
                                        if (ch.positionChanged()) ch.consume()
                                    }
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (scale < 1.03f) {
                        scale = 1f
                        offset = Offset.Zero
                    }
                    if (abs(dragDismissY) > 240f) {
                        onVerticalDismissDrag(0f)
                        onDismiss()
                    } else if (dragDismissY != 0f) {
                        dragDismissY = 0f
                        onVerticalDismissDrag(0f)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        SubcomposeAsyncImage(
            model = item.fullUrl,
            contentDescription = item.title,
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.High,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = animatedScale
                    scaleY = animatedScale
                    translationX = offset.x
                    translationY = offset.y + dragDismissY
                    rotationZ = rotationDegrees
                },
            loading = {
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                }
            },
        )
    }
}

/**
 * Tactile Swipe-to-Reply wrapper around timeline message bubbles (swipe left to quote-reply).
 */
@Composable
fun SwipeToReplyBox(
    enabled: Boolean,
    onSwipeReply: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val triggerPx = with(density) { 56.dp.toPx() }
    val maxDragPx = with(density) { 82.dp.toPx() }
    val offsetX = remember { Animatable(0f) }
    var thresholdReached by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val shouldReply = abs(offsetX.value) >= triggerPx
                        thresholdReached = false
                        scope.launch {
                            offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                        }
                        if (shouldReply) {
                            onSwipeReply()
                        }
                    },
                    onDragCancel = {
                        thresholdReached = false
                        scope.launch { offsetX.animateTo(0f) }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        val next = (offsetX.value + dragAmount).coerceIn(-maxDragPx, 0f)
                        if (next != offsetX.value) {
                            change.consume()
                            scope.launch { offsetX.snapTo(next) }
                            val nowOver = abs(next) >= triggerPx
                            if (nowOver && !thresholdReached) {
                                thresholdReached = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            } else if (!nowOver && thresholdReached) {
                                thresholdReached = false
                            }
                        }
                    },
                )
            },
    ) {
        if (offsetX.value < -6f) {
            val progress = (abs(offsetX.value) / triggerPx).coerceIn(0f, 1f)
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = progress),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp)
                    .size((24f + 8f * progress).dp)
                    .alpha(progress),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Reply,
                        contentDescription = "Trả lời",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        Box(
            modifier = Modifier.offset { IntOffset(offsetX.value.roundToInt(), 0) },
        ) {
            content()
        }
    }
}

/**
 * Compact stacked Read Receipt user avatars (`m.receipt`) shown beneath read messages,
 * matching LoChat Desktop `.mx_ReadReceiptGroup`.
 */
@Composable
fun ReadReceiptsRow(
    readers: List<ReadReceiptUser>,
    resolveMxc: (String?, Int?, Int?) -> String?,
    onClickReaders: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (readers.isEmpty()) return
    val visible = readers.take(5)
    val overflow = readers.size - visible.size

    Row(
        modifier = modifier
            .padding(top = 3.dp, end = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClickReaders)
            .padding(horizontal = 2.dp, vertical = 1.dp),
        horizontalArrangement = Arrangement.spacedBy((-4).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        visible.forEach { reader ->
            Box(
                modifier = Modifier
                    .size(17.dp)
                    .clip(CircleShape)
                    .border(1.2.dp, MaterialTheme.colorScheme.background, CircleShape),
            ) {
                LoChatAvatar(
                    title = reader.displayName,
                    resolvedAvatarUrl = resolveMxc(reader.avatarMxc, 48, 48),
                    size = 17.dp,
                )
            }
        }
        if (overflow > 0) {
            Spacer(Modifier.width(6.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    text = "+$overflow",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadReceiptsDetailSheet(
    readers: List<ReadReceiptUser>,
    resolveMxc: (String?, Int?, Int?) -> String?,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "Đã xem (${readers.size})",
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(readers, key = { it.userId }) { r ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LoChatAvatar(
                            title = r.displayName,
                            resolvedAvatarUrl = resolveMxc(r.avatarMxc, 80, 80),
                            size = 38.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = r.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (r.customUsername.isNotBlank()) {
                                Text(
                                    text = "@${r.customUsername.removePrefix("@")}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (r.timestamp > 0L) {
                            Text(
                                text = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault()).format(Date(r.timestamp)),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Interactive Poll Bubble (`org.matrix.msc3381.poll.start` / `m.poll.start`).
 */
@Composable
fun PollBubbleCard(
    poll: MessageContent.Poll,
    canEndPoll: Boolean,
    onSelectOption: (List<String>) -> Unit,
    onEndPoll: () -> Unit,
) {
    val showResults = poll.isEnded || poll.isDisclosed
    val totalOptionVotes = poll.votesByOptionId.values.sumOf { it.size }.coerceAtLeast(1)
    val maxVotes = poll.votesByOptionId.values.maxOfOrNull { it.size } ?: 0

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Poll,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = buildString {
                    append(if (poll.isEnded) "Bình chọn đã kết thúc" else "Bình chọn")
                    if (poll.isAnonymous) append(" • Ẩn danh")
                    if (poll.maxSelections > 1) append(" • Chọn tối đa ${poll.maxSelections}")
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = poll.question,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Spacer(Modifier.height(10.dp))

        poll.options.forEach { opt ->
            val voters = poll.votesByOptionId[opt.id].orEmpty()
            val voteCount = voters.size
            val isSelected = poll.mySelectedOptionIds.contains(opt.id)
            val isLeader = showResults && maxVotes > 0 && voteCount == maxVotes
            val ratio = if (showResults && poll.totalVoters > 0) {
                (voteCount.toFloat() / totalOptionVotes.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val animatedRatio by animateFloatAsState(targetValue = ratio, label = "poll_bar_${opt.id}")

            Surface(
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                },
                border = BorderStroke(
                    width = if (isSelected) 1.4.dp else 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                    },
                ),
                shape = RoundedCornerShape(11.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clickable(enabled = !poll.isEnded) {
                        val nextSelection = if (poll.maxSelections <= 1) {
                            if (isSelected) emptyList() else listOf(opt.id)
                        } else {
                            val current = poll.mySelectedOptionIds.toMutableList()
                            if (isSelected) {
                                current.remove(opt.id)
                            } else if (current.size < poll.maxSelections) {
                                current.add(opt.id)
                            }
                            current
                        }
                        onSelectOption(nextSelection)
                    },
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = opt.text,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isSelected || isLeader) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        if (showResults) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "$voteCount (${(ratio * 100).roundToInt()}%)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isLeader) FontWeight.Bold else FontWeight.Medium,
                                color = if (isLeader) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (showResults) {
                        Spacer(Modifier.height(5.dp))
                        LinearProgressIndicator(
                            progress = { animatedRatio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = if (isLeader || isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                            },
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                        )
                        if (!poll.isAnonymous && voters.isNotEmpty()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = voters.take(4).joinToString(", ") +
                                    if (voters.size > 4) " (+${voters.size - 4})" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (showResults) {
                    "Tổng cộng ${poll.totalVoters} người bình chọn"
                } else {
                    "Kết quả sẽ hiển thị khi kết thúc (${poll.totalVoters} phiếu)"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (canEndPoll && !poll.isEnded) {
                TextButton(
                    onClick = onEndPoll,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("Kết thúc", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreatePollSheet(
    onDismiss: () -> Unit,
    onSubmitPoll: (question: String, options: List<String>, isDisclosed: Boolean, maxSelections: Int, isAnonymous: Boolean) -> Unit,
) {
    var question by remember { mutableStateOf("") }
    val options = remember { mutableStateListOf("", "") }
    var isDisclosed by remember { mutableStateOf(true) }
    var allowMultiSelect by remember { mutableStateOf(false) }
    var isAnonymous by remember { mutableStateOf(false) }

    val validOptions = options.map { it.trim() }.filter { it.isNotEmpty() }
    val canSubmit = question.trim().isNotEmpty() && validOptions.size >= 2

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .imePadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Poll, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Tạo bình chọn mới", style = MaterialTheme.typography.titleLarge)
            }

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = question,
                onValueChange = { question = it },
                label = { Text("Câu hỏi bình chọn", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                placeholder = { Text("Nhập nội dung câu hỏi...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                maxLines = 2,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(12.dp))

            Text(
                text = "Các phương án lựa chọn",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(6.dp))

            options.forEachIndexed { idx, value ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                ) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { options[idx] = it },
                        placeholder = {
                            Text("Lựa chọn ${idx + 1}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    )
                    if (options.size > 2) {
                        IconButton(onClick = { options.removeAt(idx) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Xóa lựa chọn",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (options.size < 10) {
                OutlinedButton(
                    onClick = { options.add("") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Thêm lựa chọn")
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            Spacer(Modifier.height(8.dp))

            PollSwitchItem(
                title = "Hiển thị kết quả ngay",
                checked = isDisclosed,
                onCheckedChange = { isDisclosed = it },
            )
            PollSwitchItem(
                title = "Cho phép chọn nhiều đáp án",
                checked = allowMultiSelect,
                onCheckedChange = { allowMultiSelect = it },
            )
            PollSwitchItem(
                title = "Bỏ phiếu ẩn danh",
                checked = isAnonymous,
                onCheckedChange = { isAnonymous = it },
            )

            Spacer(Modifier.height(14.dp))

            Button(
                onClick = {
                    onSubmitPoll(
                        question.trim(),
                        validOptions,
                        isDisclosed,
                        if (allowMultiSelect) validOptions.size.coerceAtLeast(2) else 1,
                        isAnonymous,
                    )
                },
                enabled = canSubmit,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text("Đăng bình chọn")
            }
        }
    }
}

@Composable
private fun PollSwitchItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * Inline Audio / Voice Note player right inside the chat timeline.
 */
@Composable
fun InlineAudioPlayerCard(
    audio: MessageContent.Audio,
    onPrepareAudioUri: suspend (String, EncryptedFileInfo?, String, String?) -> Result<Uri>,
) {
    val scope = rememberCoroutineScope()
    var isPlaying by remember(audio.mxcUrl) { mutableStateOf(false) }
    var isLoading by remember(audio.mxcUrl) { mutableStateOf(false) }
    var progress by remember(audio.mxcUrl) { mutableFloatStateOf(0f) }
    val playerHolder = remember(audio.mxcUrl) { arrayOfNulls<MediaPlayer>(1) }

    DisposableEffect(audio.mxcUrl) {
        onDispose {
            runCatching {
                playerHolder[0]?.stop()
                playerHolder[0]?.release()
            }
            playerHolder[0] = null
        }
    }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            val mp = playerHolder[0]
            if (mp != null && mp.isPlaying && mp.duration > 0) {
                progress = (mp.currentPosition.toFloat() / mp.duration.toFloat()).coerceIn(0f, 1f)
            }
            delay(200L)
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primary,
            shape = CircleShape,
            modifier = Modifier
                .size(38.dp)
                .clickable(enabled = !isLoading) {
                    val existing = playerHolder[0]
                    if (existing != null) {
                        if (existing.isPlaying) {
                            existing.pause()
                            isPlaying = false
                        } else {
                            existing.start()
                            isPlaying = true
                        }
                    } else {
                        scope.launch {
                            isLoading = true
                            onPrepareAudioUri(audio.mxcUrl, audio.encryptedFile, audio.mimeType, audio.localPreviewUri)
                                .onSuccess { localUri ->
                                    runCatching {
                                        val mp = MediaPlayer().apply {
                                            setDataSource(localUri.path ?: localUri.toString())
                                            setOnCompletionListener {
                                                isPlaying = false
                                                progress = 0f
                                            }
                                            prepare()
                                            start()
                                        }
                                        playerHolder[0] = mp
                                        isPlaying = true
                                    }
                                }
                            isLoading = false
                        }
                    }
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Phát âm thanh",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = audio.body,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(5.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(3.dp)),
            )
            audio.durationMs?.takeIf { it > 0 }?.let { dur ->
                val sec = (dur / 1000L).coerceAtLeast(1L)
                Text(
                    text = String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}
