package com.chguard.lochat.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.chguard.lochat.android.data.model.E2eeStatus
import com.chguard.lochat.android.data.model.RoomMember
import com.chguard.lochat.android.data.model.SyncStatus
import com.chguard.lochat.android.ui.theme.LocalLoChatColors
import kotlin.math.abs

private val AvatarPalette = listOf(
    Color(0xFF008B82),
    Color(0xFF1F6FEB),
    Color(0xFF7A4CE0),
    Color(0xFFC24682),
    Color(0xFFD96B27),
    Color(0xFF2B7A4B),
)

@Composable
fun LoChatAvatar(
    title: String,
    resolvedAvatarUrl: String?,
    size: Dp = 46.dp,
    showOnlineIndicator: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val (initials, bgColor) = remember(title) {
        val cleanTitle = title.trim().removePrefix("@")
        val init = cleanTitle
            .split(" ", ".", "_", "-")
            .filter { it.isNotBlank() }
            .let { parts ->
                if (parts.size >= 2) {
                    "${parts.first().first().uppercaseChar()}${parts.last().first().uppercaseChar()}"
                } else {
                    cleanTitle.take(2).uppercase()
                }
            }
            .ifBlank { "?" }
        val color = AvatarPalette[abs(cleanTitle.hashCode()) % AvatarPalette.size]
        init to color
    }
    val onlineColor = LocalLoChatColors.current.onlineBadge

    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(CircleShape)
                .background(bgColor),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initials,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = (size.value * 0.35f).sp,
            )
            if (!resolvedAvatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = resolvedAvatarUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .clip(CircleShape),
                )
            }
        }

        if (showOnlineIndicator) {
            val dotSize = (size.value * 0.27f).coerceIn(10f, 15f).dp
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(onlineColor)
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
            )
        }
    }
}

@Composable
fun SyncStatusBanner(status: SyncStatus) {
    when (status) {
        SyncStatus.OFFLINE_RETRYING -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WifiOff,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Đang chờ mạng — tự động kết nối lại...",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
        SyncStatus.AUTH_EXPIRED -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
        else -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun E2eeUnlockBottomSheet(
    e2eeStatus: E2eeStatus,
    onDismiss: () -> Unit,
    onUnlock: (String) -> Unit,
) {
    var recoveryKey by rememberSaveable { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
                .imePadding(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (e2eeStatus is E2eeStatus.Unlocked) Icons.Rounded.CheckCircle else Icons.Rounded.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Đồng bộ lịch sử tin nhắn",
                    style = MaterialTheme.typography.titleLarge,
                )
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = when (e2eeStatus) {
                    is E2eeStatus.Unlocked ->
                        "Thiết bị đã đồng bộ và xác thực đầy đủ. Bạn chỉ cần nhập lại mã khôi phục nếu vừa tạo bản sao lưu mới."
                    is E2eeStatus.Error -> e2eeStatus.message
                    else ->
                        "Nhập mã khôi phục tài khoản (Recovery Key từ LoChat Desktop) để tải lại lịch sử trò chuyện trước đây."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (e2eeStatus is E2eeStatus.Error) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )

            Spacer(Modifier.height(14.dp))

            OutlinedTextField(
                value = recoveryKey,
                onValueChange = { recoveryKey = it },
                label = { Text("Mã khôi phục (Es...)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = false,
                minLines = 2,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )

            Spacer(Modifier.height(16.dp))

            Button(
                onClick = { onUnlock(recoveryKey.trim()) },
                enabled = recoveryKey.isNotBlank() && e2eeStatus !is E2eeStatus.Unlocking,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                if (e2eeStatus is E2eeStatus.Unlocking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Đang đồng bộ...")
                } else {
                    Text("Đồng bộ ngay")
                }
            }
        }
    }
}

/**
 * User-friendly New Direct Chat / Group Chat sheet with live LoChat User Directory search.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreateChatSheet(
    searchResults: List<RoomMember>,
    isSearching: Boolean,
    resolveMxc: (String?, Int?, Int?) -> String?,
    onQueryChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onCreate: (name: String, topic: String, inviteUserIds: List<String>, isDirect: Boolean) -> Unit,
) {
    var isDirect by rememberSaveable { mutableStateOf(true) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var roomName by rememberSaveable { mutableStateOf("") }
    var topic by rememberSaveable { mutableStateOf("") }
    val selectedUsers = remember { mutableStateListOf<RoomMember>() }

    LaunchedEffect(Unit) {
        onQueryChange("")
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
            Text(
                text = if (isDirect) "Trò chuyện mới" else "Tạo nhóm trò chuyện",
                style = MaterialTheme.typography.titleLarge,
            )

            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = isDirect,
                    onClick = {
                        isDirect = true
                        if (selectedUsers.size > 1) {
                            val first = selectedUsers.first()
                            selectedUsers.clear()
                            selectedUsers.add(first)
                        }
                    },
                    label = { Text("Nhắn cá nhân") },
                )
                FilterChip(
                    selected = !isDirect,
                    onClick = { isDirect = false },
                    leadingIcon = {
                        Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Tạo nhóm") },
                )
            }

            if (!isDirect) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = roomName,
                    onValueChange = { roomName = it },
                    label = { Text("Tên nhóm", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = topic,
                    onValueChange = { topic = it },
                    label = { Text("Mô tả nhóm", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                )
            }

            if (selectedUsers.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    selectedUsers.forEach { member ->
                        InputChip(
                            selected = true,
                            onClick = { selectedUsers.remove(member) },
                            label = { Text(member.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingIcon = {
                                Icon(Icons.Rounded.Close, contentDescription = "Bỏ chọn", modifier = Modifier.size(15.dp))
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = {
                    searchQuery = it
                    onQueryChange(it.trim())
                },
                placeholder = { Text("Tìm tên hoặc @tài_khoản...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.PersonSearch, contentDescription = null) },
                trailingIcon = if (isSearching) {
                    {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                } else if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = {
                            searchQuery = ""
                            onQueryChange("")
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Xóa")
                        }
                    }
                } else null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 260.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                if (searchQuery.trim().startsWith("@") &&
                    searchResults.none { it.userId.equals(searchQuery.trim(), ignoreCase = true) }
                ) {
                    val manualId = searchQuery.trim()
                    item(key = "manual_id_$manualId") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (isDirect) {
                                        onCreate("", "", listOf(manualId), true)
                                    } else {
                                        if (selectedUsers.none { it.userId == manualId }) {
                                            selectedUsers.add(RoomMember(userId = manualId, displayName = manualId))
                                        }
                                        searchQuery = ""
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LoChatAvatar(title = manualId, resolvedAvatarUrl = null, size = 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Nhắn tới $manualId", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Kết nối trực tiếp qua tài khoản LoChat",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                items(searchResults, key = { it.userId }) { user ->
                    val isSelected = selectedUsers.any { it.userId == user.userId }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                if (isDirect) {
                                    onCreate("", "", listOf(user.userId), true)
                                } else {
                                    if (isSelected) {
                                        selectedUsers.removeAll { it.userId == user.userId }
                                    } else {
                                        selectedUsers.add(user)
                                    }
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LoChatAvatar(
                            title = user.displayName,
                            resolvedAvatarUrl = resolveMxc(user.avatarMxc, 96, 96),
                            size = 42.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = user.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (user.customHandle.isNotBlank()) {
                                Text(
                                    text = user.customHandle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (!isDirect && isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Đã chọn",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 62.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                    )
                }
            }

            if (!isDirect) {
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        onCreate(
                            roomName.trim(),
                            topic.trim(),
                            selectedUsers.map { it.userId },
                            false,
                        )
                    },
                    enabled = roomName.trim().isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(
                        if (selectedUsers.isEmpty()) "Tạo nhóm mới"
                        else "Tạo nhóm (${selectedUsers.size} thành viên)"
                    )
                }
            }
        }
    }
}
