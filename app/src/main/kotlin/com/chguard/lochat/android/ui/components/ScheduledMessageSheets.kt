package com.chguard.lochat.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chguard.lochat.android.data.model.ScheduledMessageItem
import com.chguard.lochat.android.data.model.ScheduledMessageStatus
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private data class QuickDayOption(
    val dayOfWeekLabel: String,
    val dayNumber: String,
    val monthLabel: String,
    val year: Int,
    val monthZeroBased: Int,
    val dayOfMonth: Int,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleMessagePickerSheet(
    initialText: String,
    initialScheduledAtMs: Long? = null,
    isRescheduleMode: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (messageText: String, scheduledAtMs: Long) -> Unit,
) {
    val defaultTimeMs = remember(initialScheduledAtMs) {
        val now = System.currentTimeMillis()
        if (initialScheduledAtMs != null && initialScheduledAtMs > now + 30_000L) {
            initialScheduledAtMs
        } else {
            Calendar.getInstance().apply {
                add(Calendar.MINUTE, 15)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }
    }

    var textInput by remember { mutableStateOf(initialText) }
    var selectedAtMs by remember { mutableLongStateOf(defaultTimeMs) }
    var selectedPresetIdx by remember { mutableStateOf<Int?>(if (initialScheduledAtMs == null) 1 else null) }
    var showFullCalendarDialog by remember { mutableStateOf(false) }

    val dateTimeFmt = remember { SimpleDateFormat("HH:mm • dd/MM/yyyy", Locale.getDefault()) }
    val dateShortFmt = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()) }

    val dayOptions = remember {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        List(14) { offset ->
            val y = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH)
            val d = cal.get(Calendar.DAY_OF_MONTH)
            val dowLabel = when (offset) {
                0 -> "H.nay"
                1 -> "N.mai"
                else -> when (cal.get(Calendar.DAY_OF_WEEK)) {
                    Calendar.MONDAY -> "T2"
                    Calendar.TUESDAY -> "T3"
                    Calendar.WEDNESDAY -> "T4"
                    Calendar.THURSDAY -> "T5"
                    Calendar.FRIDAY -> "T6"
                    Calendar.SATURDAY -> "T7"
                    else -> "CN"
                }
            }
            val opt = QuickDayOption(
                dayOfWeekLabel = dowLabel,
                dayNumber = d.toString().padStart(2, '0'),
                monthLabel = "Th${m + 1}",
                year = y,
                monthZeroBased = m,
                dayOfMonth = d,
            )
            cal.add(Calendar.DAY_OF_YEAR, 1)
            opt
        }
    }

    val selCal = remember(selectedAtMs) {
        Calendar.getInstance().apply { timeInMillis = selectedAtMs }
    }
    val selYear = selCal.get(Calendar.YEAR)
    val selMonth = selCal.get(Calendar.MONTH)
    val selDay = selCal.get(Calendar.DAY_OF_MONTH)
    val selHour = selCal.get(Calendar.HOUR_OF_DAY)
    val selMinute = selCal.get(Calendar.MINUTE)

    val selectedDayInStrip = remember(selYear, selMonth, selDay, dayOptions) {
        dayOptions.any { it.year == selYear && it.monthZeroBased == selMonth && it.dayOfMonth == selDay }
    }

    fun applyDate(y: Int, mZeroBased: Int, d: Int) {
        val next = Calendar.getInstance().apply {
            timeInMillis = selectedAtMs
            set(Calendar.YEAR, y)
            set(Calendar.MONTH, mZeroBased)
            set(Calendar.DAY_OF_MONTH, d)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        selectedPresetIdx = null
        selectedAtMs = next.timeInMillis
    }

    fun applyTime(h: Int, m: Int) {
        val next = Calendar.getInstance().apply {
            timeInMillis = selectedAtMs
            set(Calendar.HOUR_OF_DAY, h)
            set(Calendar.MINUTE, m)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        selectedPresetIdx = null
        selectedAtMs = next.timeInMillis
    }

    val nowMs = System.currentTimeMillis()
    val diffSec = ((selectedAtMs - nowMs) / 1000L).coerceAtLeast(0L)
    val isFutureValid = selectedAtMs > nowMs + 10_000L
    val canConfirm = isFutureValid && (isRescheduleMode || textInput.trim().isNotEmpty())

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isRescheduleMode) "Đổi giờ gửi tin nhắn" else "Hẹn giờ gửi tin nhắn",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (!isRescheduleMode) {
                OutlinedTextField(
                    value = textInput,
                    onValueChange = { textInput = it },
                    label = { Text("Nội dung tin nhắn") },
                    placeholder = { Text("Nhập tin nhắn cần hẹn giờ gửi...") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = textInput,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            Text(
                text = "Chọn nhanh",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val presets = listOf(
                    "+5 phút" to {
                        Calendar.getInstance().apply {
                            add(Calendar.MINUTE, 5)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                    },
                    "+15 phút" to {
                        Calendar.getInstance().apply {
                            add(Calendar.MINUTE, 15)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                    },
                    "+1 giờ" to {
                        Calendar.getInstance().apply {
                            add(Calendar.HOUR_OF_DAY, 1)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                    },
                    "Tối nay 20:00" to {
                        Calendar.getInstance().apply {
                            set(Calendar.HOUR_OF_DAY, 20)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                            if (timeInMillis <= System.currentTimeMillis() + 60_000L) {
                                add(Calendar.DAY_OF_YEAR, 1)
                            }
                        }.timeInMillis
                    },
                    "Sáng mai 08:00" to {
                        Calendar.getInstance().apply {
                            add(Calendar.DAY_OF_YEAR, 1)
                            set(Calendar.HOUR_OF_DAY, 8)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                    },
                )

                presets.forEachIndexed { idx, (label, provider) ->
                    FilterChip(
                        selected = selectedPresetIdx == idx,
                        onClick = {
                            selectedPresetIdx = idx
                            selectedAtMs = provider()
                        },
                        label = { Text(label) },
                    )
                }
            }

            // Modern 14-day horizontal date strip + M3 Calendar dialog button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (selectedDayInStrip) "Chọn ngày" else "Ngày: ${dateShortFmt.format(Date(selectedAtMs))}",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selectedDayInStrip) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    fontWeight = if (selectedDayInStrip) FontWeight.Medium else FontWeight.SemiBold,
                )
                TextButton(
                    onClick = { showFullCalendarDialog = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Chọn từ lịch")
                }
            }

            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(dayOptions, key = { "${it.year}_${it.monthZeroBased}_${it.dayOfMonth}" }) { day ->
                    val isSelected = day.year == selYear &&
                        day.monthZeroBased == selMonth &&
                        day.dayOfMonth == selDay
                    Surface(
                        onClick = { applyDate(day.year, day.monthZeroBased, day.dayOfMonth) },
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        shape = RoundedCornerShape(14.dp),
                        border = if (isSelected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.16f)),
                        modifier = Modifier.width(58.dp),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                        ) {
                            Text(
                                text = day.dayOfWeekLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            Text(
                                text = day.dayNumber,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = day.monthLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Modern Compose Wheel / Drum Time Picker
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Giờ & Phút",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 15, 30, 45).forEach { qMin ->
                        val active = selMinute == qMin
                        Surface(
                            onClick = { applyTime(selHour, qMin) },
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = ":${qMin.toString().padStart(2, '0')}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.14f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // Centered frosted highlight bar
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                    ) {}

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        WheelNumberPicker(
                            range = 0..23,
                            selectedValue = selHour,
                            onValueSelected = { h -> applyTime(h, selMinute) },
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = ":",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                        WheelNumberPicker(
                            range = 0..59,
                            selectedValue = selMinute,
                            onValueSelected = { m -> applyTime(selHour, m) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Surface(
                color = if (isFutureValid) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = if (isFutureValid) {
                                "Sẽ gửi lúc ${dateTimeFmt.format(Date(selectedAtMs))} (${formatCountdownText(diffSec)})"
                            } else {
                                "Thời gian đã qua — chọn giờ trong tương lai"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isFutureValid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = "Tự động mã hóa E2EE và gửi kể cả khi thoát app hoặc khóa màn hình (máy cần bật & có mạng).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!isFutureValid) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            onClick = {
                                selectedPresetIdx = 0
                                selectedAtMs = Calendar.getInstance().apply {
                                    add(Calendar.MINUTE, 5)
                                    set(Calendar.SECOND, 0)
                                    set(Calendar.MILLISECOND, 0)
                                }.timeInMillis
                            },
                            color = MaterialTheme.colorScheme.error,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = "Đặt +5p",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Hủy")
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { onConfirm(textInput.trim(), selectedAtMs) },
                    enabled = canConfirm,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (isRescheduleMode) {
                            "Cập nhật • ${selHour.toString().padStart(2, '0')}:${selMinute.toString().padStart(2, '0')}"
                        } else {
                            "Đặt lịch gửi • ${selHour.toString().padStart(2, '0')}:${selMinute.toString().padStart(2, '0')}"
                        }
                    )
                }
            }
        }
    }

    if (showFullCalendarDialog) {
        val todayUtcMidnight = remember {
            val local = Calendar.getInstance()
            Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
            }.timeInMillis
        }
        val initialUtcMidnight = remember(selYear, selMonth, selDay) {
            Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(selYear, selMonth, selDay)
            }.timeInMillis
        }
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialUtcMidnight,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= todayUtcMidnight
            },
        )
        DatePickerDialog(
            onDismissRequest = { showFullCalendarDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { utcMs ->
                            val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                                timeInMillis = utcMs
                            }
                            applyDate(
                                utcCal.get(Calendar.YEAR),
                                utcCal.get(Calendar.MONTH),
                                utcCal.get(Calendar.DAY_OF_MONTH),
                            )
                        }
                        showFullCalendarDialog = false
                    },
                ) {
                    Text("Chọn")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFullCalendarDialog = false }) {
                    Text("Đóng")
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
private fun WheelNumberPicker(
    range: IntRange,
    selectedValue: Int,
    onValueSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val count = range.last - range.first + 1
    val itemHeight = 44.dp
    val initialIndex = (selectedValue - range.first).coerceIn(0, count - 1)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val currentSelected by rememberUpdatedState(selectedValue)
    val currentOnValueSelected by rememberUpdatedState(onValueSelected)

    val centeredIdx by remember(count) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val viewportCenter = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
            layout.visibleItemsInfo
                .filter { it.index in 1..count }
                .minByOrNull { abs((it.offset + it.size / 2) - viewportCenter) }
                ?.let { it.index - 1 }
                ?: initialIndex
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { centeredIdx }
            .distinctUntilChanged()
            .collect { idx ->
                val targetVal = range.first + idx
                if (targetVal != currentSelected) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnValueSelected(targetVal)
                }
            }
    }

    LaunchedEffect(selectedValue) {
        val targetIdx = (selectedValue - range.first).coerceIn(0, count - 1)
        if (!listState.isScrollInProgress && centeredIdx != targetIdx) {
            listState.animateScrollToItem(targetIdx)
        }
    }

    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        modifier = modifier.height(itemHeight * 3),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item(key = "top_pad") {
            Spacer(Modifier.height(itemHeight))
        }
        items(count = count, key = { it }) { idx ->
            val num = range.first + idx
            val isCentered = idx == centeredIdx
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        if (!isCentered) {
                            coroutineScope.launch { listState.animateScrollToItem(idx) }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = num.toString().padStart(2, '0'),
                    style = if (isCentered) {
                        MaterialTheme.typography.headlineMedium
                    } else {
                        MaterialTheme.typography.titleLarge
                    },
                    fontWeight = if (isCentered) FontWeight.Bold else FontWeight.Medium,
                    color = if (isCentered) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.alpha(if (isCentered) 1f else 0.35f),
                )
            }
        }
        item(key = "bottom_pad") {
            Spacer(Modifier.height(itemHeight))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomScheduledMessagesSheet(
    items: List<ScheduledMessageItem>,
    onDismiss: () -> Unit,
    onAddNew: () -> Unit,
    onSendNow: (String) -> Unit,
    onReschedule: (ScheduledMessageItem) -> Unit,
    onCancelItem: (String) -> Unit,
) {
    val dateTimeFmt = remember { SimpleDateFormat("HH:mm • dd/MM/yyyy", Locale.getDefault()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Tin nhắn hẹn giờ (${items.size})",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                TextButton(onClick = onAddNew) {
                    Text("+ Thêm mới")
                }
            }

            if (items.isEmpty()) {
                Text(
                    text = "Chưa có tin nhắn nào đang hẹn giờ trong phòng này.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items, key = { it.id }) { item ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = dateTimeFmt.format(Date(item.scheduledAtMs)),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    val (statusLabel, statusBg, statusFg) = when (item.status) {
                                        ScheduledMessageStatus.PENDING -> Triple(
                                            "Đang chờ",
                                            MaterialTheme.colorScheme.primaryContainer,
                                            MaterialTheme.colorScheme.primary,
                                        )
                                        ScheduledMessageStatus.SENDING -> Triple(
                                            "Đang gửi...",
                                            MaterialTheme.colorScheme.secondaryContainer,
                                            MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                        ScheduledMessageStatus.FAILED -> Triple(
                                            "Chờ mạng",
                                            MaterialTheme.colorScheme.errorContainer,
                                            MaterialTheme.colorScheme.error,
                                        )
                                    }
                                    Text(
                                        text = statusLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = statusFg,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(statusBg)
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }

                                if (!item.replyToSenderName.isNullOrBlank()) {
                                    Text(
                                        text = "↩ Trả lời ${item.replyToSenderName}: ${item.replyToBody.orEmpty()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                Text(
                                    text = item.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )

                                if (!item.lastError.isNullOrBlank()) {
                                    Text(
                                        text = item.lastError,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    TextButton(
                                        onClick = { onSendNow(item.id) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        enabled = item.status != ScheduledMessageStatus.SENDING,
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.Send,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Gửi ngay")
                                    }
                                    TextButton(
                                        onClick = { onReschedule(item) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        enabled = item.status != ScheduledMessageStatus.SENDING,
                                    ) {
                                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Đổi giờ")
                                    }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(
                                        onClick = { onCancelItem(item.id) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Hủy", color = MaterialTheme.colorScheme.error)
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

private fun formatCountdownText(diffSec: Long): String {
    if (diffSec < 60L) return "sau ${diffSec.coerceAtLeast(1L)} giây"
    val totalMin = diffSec / 60L
    if (totalMin < 60L) return "sau $totalMin phút"
    val hours = totalMin / 60L
    val mins = totalMin % 60L
    if (hours < 24L) {
        return if (mins > 0L) "sau $hours giờ $mins phút" else "sau $hours giờ"
    }
    val days = hours / 24L
    val remHours = hours % 24L
    return if (remHours > 0L) "sau $days ngày $remHours giờ" else "sau $days ngày"
}
