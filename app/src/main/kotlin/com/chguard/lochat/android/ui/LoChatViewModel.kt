package com.chguard.lochat.android.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.chguard.lochat.android.AppContainer
import com.chguard.lochat.android.data.model.ActiveCallSession
import com.chguard.lochat.android.data.model.AppSettings
import com.chguard.lochat.android.data.model.AuthFlowState
import com.chguard.lochat.android.data.model.E2eeStatus
import com.chguard.lochat.android.data.model.EncryptedFileInfo
import com.chguard.lochat.android.data.model.LoggedDeviceInfo
import com.chguard.lochat.android.data.model.LoginFlowStep
import com.chguard.lochat.android.data.model.MentionCandidate
import com.chguard.lochat.android.data.model.MessageContent
import com.chguard.lochat.android.data.model.PlatformProfile
import com.chguard.lochat.android.data.model.RoomMember
import com.chguard.lochat.android.data.model.RoomSummary
import com.chguard.lochat.android.data.model.ScheduledMention
import com.chguard.lochat.android.data.model.ScheduledMessageItem
import com.chguard.lochat.android.data.model.StickerItem
import com.chguard.lochat.android.data.model.StickerPack
import com.chguard.lochat.android.data.model.SyncStatus
import com.chguard.lochat.android.data.model.TimelineMessage
import com.chguard.lochat.android.data.model.UserDeviceSecurityInfo
import com.chguard.lochat.android.data.model.UserSession
import com.chguard.lochat.android.data.model.WellKnownConfig
import com.chguard.lochat.android.data.network.LoChatAuthException
import com.chguard.lochat.android.data.network.MatrixClientEngine
import com.chguard.lochat.android.service.AppReleaseInfo
import com.chguard.lochat.android.service.AppUpdateState
import com.chguard.lochat.android.service.LoChatSyncService
import com.chguard.lochat.android.ui.components.LightboxMediaItem
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLDecoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

enum class AuthEntryMode {
    EMAIL,
    PHONE,
    DIRECT_TOKEN_OR_MATRIX,
}

enum class RoomFilterTab {
    ALL,
    DIRECT,
    GROUPS,
    UNREAD,
}

data class AuthUiState(
    val isCheckingSavedSession: Boolean = true,
    val workspaceUrl: String = "https://lochat.com",
    val wellKnown: WellKnownConfig = WellKnownConfig(),
    val platformMode: PlatformProfile = PlatformProfile.AUTO,
    val activePlatform: PlatformProfile = PlatformProfile.WINDOWS,
    val entryMode: AuthEntryMode = AuthEntryMode.EMAIL,
    val emailInput: String = "",
    val phoneCountryIso: String = "VN",
    val phoneInput: String = "",
    val directUsername: String = "",
    val directPassword: String = "",
    val directAccessToken: String = "",
    val activeFlow: AuthFlowState? = null,
    val preExchangedSession: UserSession? = null,
    val stepInput: String = "",
    val otpCountdownSeconds: Int = 0,
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
)

class LoChatViewModel(
    private val container: AppContainer,
) : ViewModel() {

    private val _authUi = MutableStateFlow(AuthUiState())
    val authUi: StateFlow<AuthUiState> = _authUi.asStateFlow()

    private val _isLoggedIn = MutableStateFlow(false)
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    private val _userSession = MutableStateFlow<UserSession?>(null)
    val userSession: StateFlow<UserSession?> = _userSession.asStateFlow()

    private val _appSettings = MutableStateFlow(AppSettings())
    val appSettings: StateFlow<AppSettings> = _appSettings.asStateFlow()

    private val _loggedDevices = MutableStateFlow<List<LoggedDeviceInfo>>(emptyList())
    val loggedDevices: StateFlow<List<LoggedDeviceInfo>> = _loggedDevices.asStateFlow()

    private val _isUpdatingProfile = MutableStateFlow(false)
    val isUpdatingProfile: StateFlow<Boolean> = _isUpdatingProfile.asStateFlow()

    private val _selectedRoomId = MutableStateFlow<String?>(null)
    val selectedRoomId: StateFlow<String?> = _selectedRoomId.asStateFlow()

    private val _roomUnreadAnchor = MutableStateFlow<Pair<String, String?>?>(null)
    val roomUnreadAnchor: StateFlow<Pair<String, String?>?> = _roomUnreadAnchor.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _activeFilter = MutableStateFlow(RoomFilterTab.ALL)
    val activeFilter: StateFlow<RoomFilterTab> = _activeFilter.asStateFlow()

    private val _replyingTo = MutableStateFlow<TimelineMessage?>(null)
    val replyingTo: StateFlow<TimelineMessage?> = _replyingTo.asStateFlow()

    private val _editingMessage = MutableStateFlow<TimelineMessage?>(null)
    val editingMessage: StateFlow<TimelineMessage?> = _editingMessage.asStateFlow()

    private val _userSearchResults = MutableStateFlow<List<RoomMember>>(emptyList())
    val userSearchResults: StateFlow<List<RoomMember>> = _userSearchResults.asStateFlow()

    private val _isSearchingUsers = MutableStateFlow(false)
    val isSearchingUsers: StateFlow<Boolean> = _isSearchingUsers.asStateFlow()

    private val _isImportingStickers = MutableStateFlow(false)
    val isImportingStickers: StateFlow<Boolean> = _isImportingStickers.asStateFlow()
    private val activeStickerImportCount = java.util.concurrent.atomic.AtomicInteger(0)

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _e2eeDebugReport = MutableStateFlow<String?>(null)
    val e2eeDebugReport: StateFlow<String?> = _e2eeDebugReport.asStateFlow()

    fun dismissE2eeDebugReport() {
        _e2eeDebugReport.value = null
    }

    val rooms: StateFlow<List<RoomSummary>> = container.matrixEngine.rooms
    val timelines: StateFlow<Map<String, List<TimelineMessage>>> = container.matrixEngine.timelines
    val roomMembers: StateFlow<Map<String, List<RoomMember>>> = container.matrixEngine.roomMembers
    val activeCall: StateFlow<ActiveCallSession?> = container.matrixEngine.activeCall
    val isCallMicMuted: StateFlow<Boolean> = container.isCallMicMuted
    val ignoredUsers: StateFlow<Set<String>> = container.matrixEngine.ignoredUsers
    val syncStatus: StateFlow<SyncStatus> = container.matrixEngine.syncStatus
    val e2eeStatus: StateFlow<E2eeStatus> = container.matrixEngine.e2eeStatus
    val stickerPacks: StateFlow<List<StickerPack>> = container.stickerStore.packs
    val telegramBotToken: StateFlow<String> = container.stickerStore.telegramBotToken
    val scheduledMessages: StateFlow<List<ScheduledMessageItem>> = container.scheduledMessageManager.scheduledMessages
    val appUpdateState: StateFlow<AppUpdateState> = container.appUpdateManager.state

    private var isAppInForeground: Boolean = true
    private var otpTimerJob: Job? = null
    private var directorySearchJob: Job? = null

    init {
        viewModelScope.launch {
            launch { container.stickerStore.initialize() }
            launch {
                delay(2500L)
                container.appUpdateManager.checkForUpdates(force = false)
            }
            val loadedSettings = container.sessionStore.loadAppSettings()
            _appSettings.value = loadedSettings
            container.cachedAppSettings = loadedSettings
            container.notificationsEnabled = loadedSettings.notificationsEnabled
            val muted = container.sessionStore.loadMutedRooms()
            container.mutedRoomIds = muted
            container.matrixEngine.updateMutedRooms(muted)

            val (savedMode, savedEffective) = container.sessionStore.loadPlatformPrefs()
            container.platformController.applyMode(savedMode)
            if (savedMode == PlatformProfile.AUTO) {
                container.platformController.lockEffectiveProfile(savedEffective)
            }
            val saved = container.sessionStore.loadSession()
            if (saved != null) {
                val sessionPlatform = PlatformProfile.fromConcreteWire(saved.platformProfile)
                container.platformController.lockEffectiveProfile(sessionPlatform)
                _userSession.value = saved
                _isLoggedIn.value = true
                container.matrixEngine.startWithSession(saved)
                // Refresh session flow after profile probe completes
                launch {
                    delay(2000L)
                    container.matrixEngine.currentSession?.let { _userSession.value = it }
                }
            }
            _authUi.update {
                it.copy(
                    isCheckingSavedSession = false,
                    platformMode = container.platformController.selectedMode,
                    activePlatform = container.platformController.effectiveProfile,
                )
            }
        }
    }

    fun onAppForegroundChanged(context: Context, inForeground: Boolean) {
        isAppInForeground = inForeground
        container.setAppInForeground(inForeground)
        container.matrixEngine.activeForegroundRoomId = if (inForeground) _selectedRoomId.value else null
        if (inForeground && _isLoggedIn.value) {
            viewModelScope.launch {
                container.scheduledMessageManager.refreshFromStore()
                container.scheduledMessageManager.reconcileWithTimelines(container.matrixEngine.timelines.value)
            }
        }
        if (!inForeground && _isLoggedIn.value && _appSettings.value.backgroundSyncEnabled) {
            LoChatSyncService.scheduleBackgroundCatchup(context)
        }
    }

    fun currentUserSession(): UserSession? = _userSession.value ?: container.matrixEngine.currentSession

    fun resolveMxc(mxc: String?, width: Int? = null, height: Int? = null): String? =
        container.matrixEngine.resolveMxcUrl(mxc, width, height)

    fun resolveMedia(
        mxc: String?,
        width: Int? = null,
        height: Int? = null,
        encryptedFile: EncryptedFileInfo? = null,
        mimeType: String? = null,
    ): String? = container.matrixEngine.resolveMediaUrl(
        mxcUri = mxc,
        width = width,
        height = height,
        encryptedFile = encryptedFile,
        mimeType = mimeType,
    )

    fun dismissSnackbar() {
        _snackbarMessage.value = null
    }

    // --- Settings, Profile (Avatar & Display Name), Devices ---

    fun updateAppSettings(context: Context, next: AppSettings) {
        _appSettings.value = next
        container.cachedAppSettings = next
        container.notificationsEnabled = next.notificationsEnabled
        viewModelScope.launch {
            container.sessionStore.saveAppSettings(next)
            if (_isLoggedIn.value && next.backgroundSyncEnabled) {
                LoChatSyncService.start(context, next)
            } else {
                LoChatSyncService.stop(context)
            }
        }
    }

    fun updateMyDisplayName(newName: String) {
        if (_isUpdatingProfile.value) return
        viewModelScope.launch {
            _isUpdatingProfile.value = true
            container.matrixEngine.updateMyDisplayName(newName).fold(
                onSuccess = { updated ->
                    _userSession.value = updated
                    _snackbarMessage.value = "Đã cập nhật tên hiển thị."
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.message ?: "Không thể đổi tên hiển thị."
                },
            )
            _isUpdatingProfile.value = false
        }
    }

    fun updateMyCustomUsername(newUsername: String) {
        if (_isUpdatingProfile.value) return
        viewModelScope.launch {
            _isUpdatingProfile.value = true
            container.matrixEngine.updateMyCustomUsername(newUsername).fold(
                onSuccess = { updated ->
                    _userSession.value = updated
                    _snackbarMessage.value = "Đã cập nhật ID cá nhân: ${updated.customHandle}."
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.message ?: "Không thể cập nhật ID người dùng."
                },
            )
            _isUpdatingProfile.value = false
        }
    }

    suspend fun ensureMemberCustomUsername(userId: String): String {
        viewModelScope.launch {
            container.matrixEngine.fetchUserPresence(userId)
        }
        return container.matrixEngine.fetchUserCustomUsername(userId)
    }

    suspend fun fetchMediaBytes(
        mxcUrl: String?,
        encryptedFile: EncryptedFileInfo?,
        mimeType: String,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val resolved = resolveMedia(mxcUrl, null, null, encryptedFile, mimeType)
            ?: return@withContext null
        runCatching {
            val req = Request.Builder().url(resolved).get().build()
            container.mediaHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.bytes()
            }
        }.getOrNull()
    }

    fun updateMyAvatar(context: Context, uri: Uri) {
        if (_isUpdatingProfile.value) return
        viewModelScope.launch {
            _isUpdatingProfile.value = true
            val prepared = withContext(Dispatchers.IO) {
                runCatching {
                    val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Không đọc được ảnh đã chọn.")
                    val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                        ?: error("Định dạng ảnh không hợp lệ.")
                    val maxSide = maxOf(decoded.width, decoded.height)
                    val scaled: Bitmap = if (maxSide > 512) {
                        val ratio = 512f / maxSide.toFloat()
                        Bitmap.createScaledBitmap(
                            decoded,
                            (decoded.width * ratio).toInt().coerceAtLeast(1),
                            (decoded.height * ratio).toInt().coerceAtLeast(1),
                            true,
                        )
                    } else {
                        decoded
                    }
                    val bos = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 88, bos)
                    if (scaled !== decoded) scaled.recycle()
                    decoded.recycle()
                    bos.toByteArray()
                }
            }

            prepared.fold(
                onSuccess = { jpegBytes ->
                    container.matrixEngine.updateMyAvatar("image/jpeg", jpegBytes).fold(
                        onSuccess = { updated ->
                            _userSession.value = updated
                            _snackbarMessage.value = "Đã cập nhật ảnh đại diện."
                        },
                        onFailure = { err ->
                            _snackbarMessage.value = err.message ?: "Cập nhật ảnh đại diện thất bại."
                        },
                    )
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.message ?: "Không thể xử lý ảnh đại diện."
                },
            )
            _isUpdatingProfile.value = false
        }
    }

    fun refreshLoggedDevices() {
        viewModelScope.launch {
            container.matrixEngine.fetchLoggedDevices().onSuccess { list ->
                _loggedDevices.value = list
            }
        }
    }

    // --- QR Code / Deep Link / Link Routing & External Share ---

    fun handleLinkOrScannedTarget(context: Context, rawValue: String) {
        val text = rawValue.trim()
        if (text.isEmpty()) return

        // 1. LoChat (`app.lochat.com/#/user/@...`, `/#/room/...`) or `matrix.to/#/...` permalink
        val extractedTarget = MatrixClientEngine.extractLoChatOrMatrixTarget(text)
        if (!extractedTarget.isNullOrBlank()) {
            when {
                extractedTarget.startsWith("@") -> {
                    createNewChat("", "", listOf(extractedTarget), isDirect = true)
                    return
                }
                extractedTarget.startsWith("!") || extractedTarget.startsWith("#") -> {
                    joinAndOpenRoom(extractedTarget)
                    return
                }
            }
        }

        if (text.startsWith("@") && text.length > 2) {
            createNewChat("", "", listOf(text), isDirect = true)
            return
        }

        if ((text.startsWith("!") || text.startsWith("#")) && text.contains(":")) {
            joinAndOpenRoom(text)
            return
        }

        if (text.startsWith("lochat://login/", ignoreCase = true) || text.contains("://login/")) {
            _snackbarMessage.value = "Đã nhận diện mã QR đăng nhập LoChat Desktop."
            return
        }

        val normalizedLink = when {
            text.startsWith("http://", ignoreCase = true) -> "http://" + text.substring(7)
            text.startsWith("https://", ignoreCase = true) -> "https://" + text.substring(8)
            text.startsWith("mailto:", ignoreCase = true) ||
                text.startsWith("tel:", ignoreCase = true) ||
                text.startsWith("tg://", ignoreCase = true) ||
                text.startsWith("lochat://", ignoreCase = true) -> text
            text.contains('.') && !text.contains(' ') -> "https://$text"
            else -> null
        }

        if (normalizedLink != null) {
            runCatching {
                val safeUri = Uri.parse(normalizedLink.replace(" ", "%20"))
                val browseIntent = Intent(Intent.ACTION_VIEW, safeUri).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(browseIntent)
            }.onFailure {
                _snackbarMessage.value = "Không mở được liên kết: $text"
            }
            return
        }

        _snackbarMessage.value = "Nội dung mã QR: $text"
    }

    private fun joinAndOpenRoom(roomIdOrAlias: String) {
        viewModelScope.launch {
            container.matrixEngine.joinRoomByIdOrAlias(roomIdOrAlias).fold(
                onSuccess = { joinedRoomId -> openRoom(joinedRoomId) },
                onFailure = { err -> _snackbarMessage.value = err.message ?: "Không thể mở phòng này." },
            )
        }
    }

    /**
     * Shares any message (text, encrypted image, encrypted video, or file) out to other Android apps.
     */
    fun shareMessageExternally(context: Context, message: TimelineMessage) {
        viewModelScope.launch {
            when (val c = message.content) {
                is MessageContent.Text -> {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, c.body)
                    }
                    context.startActivity(Intent.createChooser(intent, "Chia sẻ tin nhắn"))
                }
                is MessageContent.Notice -> {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, c.body)
                    }
                    context.startActivity(Intent.createChooser(intent, "Chia sẻ tin nhắn"))
                }
                is MessageContent.Image -> {
                    shareRemoteMediaExternally(context, c.mxcUrl, c.encryptedFile, c.mimeType, c.body)
                }
                is MessageContent.Video -> {
                    shareRemoteMediaExternally(context, c.mxcUrl, c.encryptedFile, c.mimeType, c.body)
                }
                is MessageContent.Gallery -> {
                    val first = c.items.firstOrNull() ?: return@launch
                    shareRemoteMediaExternally(context, first.mxcUrl, first.encryptedFile, first.mimeType, first.body)
                }
                is MessageContent.FileAttachment -> {
                    shareRemoteMediaExternally(context, c.mxcUrl, c.encryptedFile, c.mimeType, c.fileName)
                }
                is MessageContent.Sticker -> {
                    val ext = when {
                        c.mimeType.contains("tgs", ignoreCase = true) || c.mimeType.contains("json", ignoreCase = true) -> "json"
                        c.mimeType.contains("gif", ignoreCase = true) -> "gif"
                        c.mimeType.contains("png", ignoreCase = true) -> "png"
                        c.mimeType.contains("jpeg", ignoreCase = true) || c.mimeType.contains("jpg", ignoreCase = true) -> "jpg"
                        else -> "webp"
                    }
                    shareRemoteMediaExternally(context, c.mxcUrl, c.encryptedFile, c.mimeType, "${c.body}.$ext")
                }
                is MessageContent.Audio -> {
                    shareRemoteMediaExternally(context, c.mxcUrl, c.encryptedFile, c.mimeType, c.body)
                }
                is MessageContent.Poll -> {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "📊 ${c.question}\n" + c.options.joinToString("\n") { "• ${it.text}" })
                    }
                    context.startActivity(Intent.createChooser(intent, "Chia sẻ bình chọn"))
                }
                is MessageContent.Location -> {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "${c.body}: ${c.geoUri}")
                    }
                    context.startActivity(Intent.createChooser(intent, "Chia sẻ vị trí"))
                }
                else -> Unit
            }
        }
    }

    private suspend fun shareRemoteMediaExternally(
        context: Context,
        mxcUrl: String,
        encryptedFile: EncryptedFileInfo?,
        mimeType: String,
        fileName: String,
    ) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val resolved = resolveMedia(mxcUrl, null, null, encryptedFile, mimeType)
                    ?: error("Không tìm thấy dữ liệu tệp.")
                val req = Request.Builder().url(resolved).get().build()
                val bytes = container.mediaHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Không tải được tệp để chia sẻ (HTTP ${resp.code}).")
                    resp.body?.bytes() ?: error("Tệp trống.")
                }
                val safeName = fileName.replace(Regex("""[^\p{L}\p{N}._-]"""), "_").ifBlank { "lochat_media" }
                val dir = File(context.cacheDir, "lochat_shared_media").apply { mkdirs() }
                val outFile = File(dir, "${System.currentTimeMillis()}_$safeName")
                outFile.writeBytes(bytes)
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            }
        }

        result.fold(
            onSuccess = { contentUri ->
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType.ifBlank { "*/*" }
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Chia sẻ tệp"))
            },
            onFailure = { err ->
                _snackbarMessage.value = err.message ?: "Không thể chia sẻ tệp này."
            },
        )
    }

    fun sendIncomingSharedToRoom(
        context: Context,
        roomId: String,
        sharedText: String?,
        sharedUris: List<Uri>,
    ) {
        openRoom(roomId)
        if (!sharedText.isNullOrBlank()) {
            sendMessage(roomId, sharedText)
        }
        sharedUris.forEach { uri ->
            sendAttachmentUri(context, roomId, uri)
        }
    }

    // --- Auth actions ---

    fun updateWorkspaceUrl(url: String) {
        _authUi.update { it.copy(workspaceUrl = url, errorMessage = null) }
    }

    fun updatePlatformMode(mode: PlatformProfile) {
        container.platformController.applyMode(mode)
        val effective = container.platformController.effectiveProfile
        _authUi.update {
            it.copy(
                platformMode = mode,
                activePlatform = effective,
                errorMessage = null,
            )
        }
        viewModelScope.launch {
            container.sessionStore.savePlatformPrefs(mode, effective)
        }
    }

    fun updateEntryMode(mode: AuthEntryMode) {
        _authUi.update { it.copy(entryMode = mode, errorMessage = null) }
    }

    fun updateEmail(value: String) {
        _authUi.update { it.copy(emailInput = value, errorMessage = null) }
    }

    fun updatePhoneCountry(iso: String) {
        _authUi.update { it.copy(phoneCountryIso = iso.uppercase(), errorMessage = null) }
    }

    fun updatePhone(value: String) {
        _authUi.update { it.copy(phoneInput = value, errorMessage = null) }
    }

    fun updateDirectUsername(value: String) {
        _authUi.update { it.copy(directUsername = value, errorMessage = null) }
    }

    fun updateDirectPassword(value: String) {
        _authUi.update { it.copy(directPassword = value, errorMessage = null) }
    }

    fun updateDirectAccessToken(value: String) {
        _authUi.update { it.copy(directAccessToken = value, errorMessage = null) }
    }

    fun updateStepInput(value: String) {
        _authUi.update { it.copy(stepInput = value, errorMessage = null) }
    }

    fun resetAuthFlowToStart() {
        otpTimerJob?.cancel()
        _authUi.update {
            it.copy(
                activeFlow = null,
                preExchangedSession = null,
                stepInput = "",
                otpCountdownSeconds = 0,
                isBusy = false,
                errorMessage = null,
            )
        }
    }

    fun submitInitialAuth() {
        val state = _authUi.value
        if (state.isBusy) return

        viewModelScope.launch {
            _authUi.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching {
                val wk = container.authClient.discoverWorkspace(state.workspaceUrl.trim())
                _authUi.update { it.copy(wellKnown = wk) }

                when (state.entryMode) {
                    AuthEntryMode.EMAIL -> {
                        val cleanEmail = state.emailInput.trim()
                        require(cleanEmail.contains("@")) { "Vui lòng nhập địa chỉ email hợp lệ." }
                        val flow = container.authClient.startEmailLogin(cleanEmail, wk)
                        handleFlowTransition(flow, pendingRecoveryKey = null)
                    }
                    AuthEntryMode.PHONE -> {
                        val cleanPhone = state.phoneInput.trim()
                        require(cleanPhone.length >= 7) { "Vui lòng nhập số điện thoại hợp lệ." }
                        val flow = container.authClient.startPhoneLogin(state.phoneCountryIso.trim(), cleanPhone, wk)
                        handleFlowTransition(flow, pendingRecoveryKey = null)
                    }
                    AuthEntryMode.DIRECT_TOKEN_OR_MATRIX -> {
                        val cleanToken = state.directAccessToken.trim()
                        if (cleanToken.isNotEmpty()) {
                            val session = container.authClient.loginWithAccessToken(
                                homeserverUrl = wk.homeserverBaseUrl,
                                authUrl = wk.authBaseUrl,
                                accessToken = cleanToken
                            )
                            completeSessionLogin(session, recoveryKey = null)
                        } else {
                            val cleanUser = state.directUsername.trim()
                            require(cleanUser.isNotEmpty() && state.directPassword.isNotBlank()) {
                                "Nhập Access Token hoặc tài khoản & mật khẩu Matrix."
                            }
                            val session = container.authClient.loginDirectMatrixPassword(
                                homeserverUrl = wk.homeserverBaseUrl,
                                authUrl = wk.authBaseUrl,
                                usernameOrUserId = cleanUser,
                                password = state.directPassword
                            )
                            completeSessionLogin(session, recoveryKey = null)
                        }
                    }
                }
            }.onFailure { err ->
                _authUi.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = err.message ?: "Không thể kết nối máy chủ đăng nhập."
                    )
                }
            }
        }
    }

    fun submitCurrentFlowStep() {
        val state = _authUi.value
        val flow = state.activeFlow ?: return
        if (state.isBusy) return
        val inputVal = state.stepInput.trim()

        if (inputVal.isEmpty()) {
            _authUi.update { it.copy(errorMessage = "Vui lòng nhập thông tin xác thực để tiếp tục.") }
            return
        }

        viewModelScope.launch {
            _authUi.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching {
                val submitStep = when (flow.nextStep) {
                    LoginFlowStep.REQUEST_OTP, LoginFlowStep.VERIFY_OTP -> LoginFlowStep.VERIFY_OTP
                    LoginFlowStep.RESET_KEYS, LoginFlowStep.VERIFY_RESET_KEYS -> LoginFlowStep.VERIFY_RESET_KEYS
                    LoginFlowStep.RESET_PASSWORD, LoginFlowStep.VERIFY_RESET_PASSWORD -> LoginFlowStep.VERIFY_RESET_PASSWORD
                    LoginFlowStep.RESTORE_KEYS, LoginFlowStep.VERIFY_KEYS -> LoginFlowStep.VERIFY_KEYS
                    LoginFlowStep.SETUP_TWO_FACTOR, LoginFlowStep.VERIFY_TWO_FACTOR -> LoginFlowStep.VERIFY_TWO_FACTOR
                    LoginFlowStep.SETUP_YUBIKEY, LoginFlowStep.VERIFY_YUBIKEY -> LoginFlowStep.VERIFY_YUBIKEY
                    else -> flow.nextStep
                }

                if ((flow.nextStep == LoginFlowStep.RESTORE_KEYS || flow.nextStep == LoginFlowStep.VERIFY_KEYS) &&
                    (!flow.loginToken.isNullOrBlank() || state.preExchangedSession != null)
                ) {
                    container.cryptoEngine.decodeRecoveryKey(inputVal)

                    val session = state.preExchangedSession
                        ?: container.authClient.exchangeMatrixLoginToken(
                            homeserverUrl = flow.homeserverUrl,
                            authUrl = flow.authUrl,
                            loginToken = flow.loginToken.orEmpty(),
                            fallbackDisplayName = flow.displayName
                        )
                    completeSessionLogin(session, recoveryKey = inputVal)
                    return@runCatching
                }

                val nextFlow = container.authClient.submitStepValue(submitStep, inputVal, flow)
                val maybeRecoveryKey = if (submitStep == LoginFlowStep.VERIFY_KEYS) inputVal else null
                handleFlowTransition(nextFlow, pendingRecoveryKey = maybeRecoveryKey)
            }.onFailure { err ->
                val authErr = err as? LoChatAuthException
                if (authErr?.errcode == "M_SESSION_NOT_EXISTS_OR_EXPIRED") {
                    resetAuthFlowToStart()
                }
                _authUi.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = err.message ?: "Xác thực bước đăng nhập thất bại."
                    )
                }
            }
        }
    }

    fun triggerForgotPassword() {
        val state = _authUi.value
        val flow = state.activeFlow ?: return
        if (state.isBusy) return

        viewModelScope.launch {
            _authUi.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching {
                val updated = container.authClient.requestOtpForFlow(LoginFlowStep.RESET_PASSWORD, flow)
                startOtpCountdown(updated.retryAfterSeconds)
                _authUi.update {
                    it.copy(
                        activeFlow = updated.copy(nextStep = LoginFlowStep.VERIFY_RESET_PASSWORD),
                        stepInput = "",
                        isBusy = false,
                    )
                }
            }.onFailure { err ->
                _authUi.update { it.copy(isBusy = false, errorMessage = err.message) }
            }
        }
    }

    fun resendOtp() {
        val state = _authUi.value
        val flow = state.activeFlow ?: return
        if (state.isBusy || state.otpCountdownSeconds > 0) return

        viewModelScope.launch {
            _authUi.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching {
                val reqStep = if (flow.nextStep == LoginFlowStep.VERIFY_RESET_PASSWORD) {
                    LoginFlowStep.RESET_PASSWORD
                } else {
                    LoginFlowStep.REQUEST_OTP
                }
                val updated = container.authClient.requestOtpForFlow(reqStep, flow)
                startOtpCountdown(updated.retryAfterSeconds)
                _authUi.update {
                    it.copy(
                        activeFlow = updated.copy(nextStep = flow.nextStep),
                        isBusy = false,
                    )
                }
            }.onFailure { err ->
                _authUi.update { it.copy(isBusy = false, errorMessage = err.message) }
            }
        }
    }

    fun skipRecoveryKeyDuringLogin() {
        val state = _authUi.value
        val flow = state.activeFlow ?: return
        val token = flow.loginToken
        if (token.isNullOrBlank() && state.preExchangedSession == null) return
        viewModelScope.launch {
            _authUi.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching {
                val session = state.preExchangedSession
                    ?: container.authClient.exchangeMatrixLoginToken(
                        homeserverUrl = flow.homeserverUrl,
                        authUrl = flow.authUrl,
                        loginToken = token.orEmpty(),
                        fallbackDisplayName = flow.displayName
                    )
                completeSessionLogin(session, recoveryKey = null)
            }.onFailure { err ->
                _authUi.update { it.copy(isBusy = false, errorMessage = err.message) }
            }
        }
    }

    private suspend fun handleFlowTransition(flow: AuthFlowState, pendingRecoveryKey: String?) {
        container.sessionStore.savePlatformPrefs(
            mode = container.platformController.selectedMode,
            effective = flow.resolvedPlatform,
        )
        _authUi.update { it.copy(activePlatform = flow.resolvedPlatform) }

        if (flow.nextStep == LoginFlowStep.REQUEST_OTP) {
            val otpSentFlow = container.authClient.requestOtpForFlow(LoginFlowStep.REQUEST_OTP, flow)
            startOtpCountdown(otpSentFlow.retryAfterSeconds)
            _authUi.update {
                it.copy(
                    activeFlow = otpSentFlow.copy(nextStep = LoginFlowStep.VERIFY_OTP),
                    stepInput = "",
                    isBusy = false,
                    errorMessage = null,
                )
            }
            return
        }

        if (!flow.loginToken.isNullOrBlank() &&
            (flow.nextStep == LoginFlowStep.DONE ||
                flow.nextStep == LoginFlowStep.BACKUP_KEYS ||
                flow.nextStep == LoginFlowStep.UNKNOWN)
        ) {
            val session = _authUi.value.preExchangedSession
                ?: container.authClient.exchangeMatrixLoginToken(
                    homeserverUrl = flow.homeserverUrl,
                    authUrl = flow.authUrl,
                    loginToken = flow.loginToken,
                    fallbackDisplayName = flow.displayName
                )
            completeSessionLogin(session, recoveryKey = pendingRecoveryKey)
            return
        }

        val eagerSession = if (
            !flow.loginToken.isNullOrBlank() &&
            (flow.nextStep == LoginFlowStep.RESTORE_KEYS || flow.nextStep == LoginFlowStep.VERIFY_KEYS)
        ) {
            container.authClient.exchangeMatrixLoginToken(
                homeserverUrl = flow.homeserverUrl,
                authUrl = flow.authUrl,
                loginToken = flow.loginToken,
                fallbackDisplayName = flow.displayName,
            )
        } else {
            _authUi.value.preExchangedSession
        }

        _authUi.update {
            it.copy(
                activeFlow = flow,
                preExchangedSession = eagerSession,
                stepInput = "",
                isBusy = false,
                errorMessage = null,
            )
        }
    }

    private suspend fun completeSessionLogin(session: UserSession, recoveryKey: String?) {
        val resolvedProfile = PlatformProfile.fromConcreteWire(session.platformProfile)
        container.platformController.lockEffectiveProfile(resolvedProfile)
        container.sessionStore.savePlatformPrefs(
            mode = container.platformController.selectedMode,
            effective = resolvedProfile,
        )
        container.sessionStore.saveSession(session)
        if (!recoveryKey.isNullOrBlank()) {
            container.sessionStore.saveRecoveryKey(recoveryKey)
        }
        _userSession.value = session
        _isLoggedIn.value = true
        _authUi.update {
            it.copy(
                activeFlow = null,
                preExchangedSession = null,
                stepInput = "",
                directPassword = "",
                directAccessToken = "",
                isBusy = false,
                errorMessage = null,
            )
        }
        container.matrixEngine.startWithSession(session)
        viewModelScope.launch {
            delay(2000L)
            container.matrixEngine.currentSession?.let { _userSession.value = it }
        }
    }

    private fun startOtpCountdown(seconds: Int) {
        otpTimerJob?.cancel()
        otpTimerJob = viewModelScope.launch {
            var rem = seconds.coerceAtLeast(1)
            _authUi.update { it.copy(otpCountdownSeconds = rem) }
            while (rem > 0) {
                delay(1000L)
                rem--
                _authUi.update { it.copy(otpCountdownSeconds = rem) }
            }
        }
    }

    // --- Room & Messaging Actions ---

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateFilterTab(tab: RoomFilterTab) {
        _activeFilter.value = tab
    }

    fun openRoom(roomId: String) {
        val currentMsgs = timelines.value[roomId].orEmpty()
        val unreadCnt = rooms.value.firstOrNull { it.roomId == roomId }?.unreadCount ?: 0
        val syncAnchorId: String? = if (unreadCnt > 0 && currentMsgs.isNotEmpty()) {
            var rem = unreadCnt
            var found: String? = null
            for (i in currentMsgs.indices.reversed()) {
                val m = currentMsgs[i]
                if (!m.isOutgoing && !m.eventId.startsWith("local:")) {
                    rem--
                    if (rem <= 0) {
                        found = m.eventId
                        break
                    }
                }
            }
            found ?: currentMsgs.getOrNull((currentMsgs.size - unreadCnt).coerceIn(0, currentMsgs.lastIndex))?.eventId
        } else {
            null
        }
        _roomUnreadAnchor.value = roomId to syncAnchorId
        _selectedRoomId.value = roomId
        container.matrixEngine.activeForegroundRoomId = if (isAppInForeground) roomId else null
        container.notificationManager.clearRoomNotification(roomId)
        _replyingTo.value = null
        _editingMessage.value = null
        viewModelScope.launch {
            if (syncAnchorId == null && unreadCnt > 0) {
                val engineAnchor = container.matrixEngine.peekFirstUnreadEventId(roomId)
                if (!engineAnchor.isNullOrBlank()) {
                    _roomUnreadAnchor.value = roomId to engineAnchor
                }
            }
            container.matrixEngine.markRoomRead(roomId)
            container.matrixEngine.ensureRoomMembersHydrated(roomId)
            launch { container.matrixEngine.refreshRoomPartnerPresence(roomId) }
            container.matrixEngine.retryDecryptRoomLockedMessages(roomId, forceUnwedgeOlm = false)
        }
    }

    fun retryDecryptLockedMessages(roomId: String) {
        viewModelScope.launch {
            val debugEnabled = _appSettings.value.e2eeDebugLogEnabled
            if (debugEnabled) {
                _snackbarMessage.value = "Đang thử giải mã lại & thu thập log debug..."
            }
            val summary = container.matrixEngine.retryDecryptRoomLockedMessages(
                roomId = roomId,
                forceUnwedgeOlm = true,
                collectDebugReport = debugEnabled,
            )
            _snackbarMessage.value = summary.diagnosticSummary
            if (debugEnabled && summary.debugReport.isNotBlank()) {
                _e2eeDebugReport.value = summary.debugReport
            }
        }
    }

    fun closeRoom() {
        _selectedRoomId.value = null
        _roomUnreadAnchor.value = null
        container.matrixEngine.activeForegroundRoomId = null
        _replyingTo.value = null
        _editingMessage.value = null
    }

    fun markRoomRead(roomId: String) {
        viewModelScope.launch {
            container.matrixEngine.markRoomRead(roomId)
        }
    }

    fun setReplyTarget(message: TimelineMessage?) {
        _editingMessage.value = null
        _replyingTo.value = message
    }

    fun startEditMessage(message: TimelineMessage) {
        _replyingTo.value = null
        _editingMessage.value = message
    }

    fun cancelEditMessage() {
        _editingMessage.value = null
    }

    fun sendMessage(
        roomId: String,
        text: String,
        mentions: List<MentionCandidate> = emptyList(),
    ) {
        val editing = _editingMessage.value
        if (editing != null) {
            _editingMessage.value = null
            viewModelScope.launch {
                container.matrixEngine.editTextMessage(
                    roomId = roomId,
                    targetEventId = editing.eventId,
                    newText = text,
                    mentions = mentions,
                ).onFailure { err ->
                    _snackbarMessage.value = err.message ?: "Không thể lưu chỉnh sửa."
                }
            }
            return
        }

        val reply = _replyingTo.value
        _replyingTo.value = null
        viewModelScope.launch {
            container.matrixEngine.sendTextMessage(
                roomId = roomId,
                text = text,
                replyTo = reply,
                mentions = mentions,
            )
            container.matrixEngine.markRoomRead(roomId)
        }
    }

    fun sendTypingIndicator(roomId: String, isTyping: Boolean) {
        viewModelScope.launch {
            container.matrixEngine.sendTyping(roomId, isTyping)
        }
    }

    private data class PreparedAttachment(
        val fileName: String,
        val mimeType: String,
        val bytes: ByteArray,
        val width: Int?,
        val height: Int?,
        val durationMs: Long? = null,
        val thumbnailBytes: ByteArray? = null,
        val thumbnailWidth: Int? = null,
        val thumbnailHeight: Int? = null,
    )

    private fun inferMimeType(rawMime: String?, fileName: String): String {
        if (!rawMime.isNullOrBlank() && rawMime != "application/octet-stream") return rawMime
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "mp4", "m4v" -> "video/mp4"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "3gp" -> "video/3gpp"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> rawMime ?: "application/octet-stream"
        }
    }

    fun sendAttachmentUri(context: Context, roomId: String, uri: Uri) {
        viewModelScope.launch {
            val filePayload = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = context.contentResolver
                    var fileName = "tep_${System.currentTimeMillis()}"
                    resolver.query(uri, null, null, null, null)?.use { cursor ->
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0 && cursor.moveToFirst()) {
                            fileName = cursor.getString(nameIdx) ?: fileName
                        }
                    }
                    val mimeType = inferMimeType(resolver.getType(uri), fileName)
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Không đọc được tệp đã chọn.")

                    var mediaWidth: Int? = null
                    var mediaHeight: Int? = null
                    var durationMs: Long? = null
                    var thumbBytes: ByteArray? = null
                    var thumbW: Int? = null
                    var thumbH: Int? = null

                    if (mimeType.startsWith("image/")) {
                        runCatching {
                            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                            if (opts.outWidth > 0 && opts.outHeight > 0) {
                                mediaWidth = opts.outWidth
                                mediaHeight = opts.outHeight
                            }
                        }
                    } else if (mimeType.startsWith("video/")) {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, uri)
                            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                                ?.toLongOrNull()
                            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                                ?.toIntOrNull()
                            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                                ?.toIntOrNull()
                            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                                ?.toIntOrNull() ?: 0
                            if (rawW != null && rawH != null && rawW > 0 && rawH > 0) {
                                if (rotation == 90 || rotation == 270) {
                                    mediaWidth = rawH
                                    mediaHeight = rawW
                                } else {
                                    mediaWidth = rawW
                                    mediaHeight = rawH
                                }
                            }
                            val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            if (frame != null) {
                                val maxSide = maxOf(frame.width, frame.height)
                                val scaled: Bitmap = if (maxSide > 640) {
                                    val scale = 640f / maxSide.toFloat()
                                    Bitmap.createScaledBitmap(
                                        frame,
                                        (frame.width * scale).toInt().coerceAtLeast(1),
                                        (frame.height * scale).toInt().coerceAtLeast(1),
                                        true,
                                    )
                                } else {
                                    frame
                                }
                                thumbW = scaled.width
                                thumbH = scaled.height
                                val bos = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 82, bos)
                                thumbBytes = bos.toByteArray()
                                if (scaled !== frame) scaled.recycle()
                                frame.recycle()
                            }
                        } catch (_: Throwable) {
                        } finally {
                            runCatching { retriever.release() }
                        }
                    }

                    PreparedAttachment(
                        fileName = fileName,
                        mimeType = mimeType,
                        bytes = bytes,
                        width = mediaWidth,
                        height = mediaHeight,
                        durationMs = durationMs,
                        thumbnailBytes = thumbBytes,
                        thumbnailWidth = thumbW,
                        thumbnailHeight = thumbH,
                    )
                }
            }

            filePayload.fold(
                onSuccess = { att ->
                    container.matrixEngine.sendAttachment(
                        roomId = roomId,
                        fileName = att.fileName,
                        mimeType = att.mimeType,
                        bytes = att.bytes,
                        mediaWidth = att.width,
                        mediaHeight = att.height,
                        videoDurationMs = att.durationMs,
                        videoThumbnailBytes = att.thumbnailBytes,
                        videoThumbnailWidth = att.thumbnailWidth,
                        videoThumbnailHeight = att.thumbnailHeight,
                        localPreviewUri = uri.toString(),
                    ).onFailure { err ->
                        _snackbarMessage.value = err.message ?: "Gửi tệp thất bại."
                    }
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.message ?: "Không mở được tệp."
                }
            )
        }
    }

    suspend fun preparePlayableVideoUri(
        context: Context,
        mxcUrl: String,
        encryptedFile: EncryptedFileInfo?,
        mimeType: String,
        localPreviewUri: String?,
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            if (!localPreviewUri.isNullOrBlank()) {
                return@runCatching Uri.parse(localPreviewUri)
            }
            val resolvedUrl = resolveMedia(mxcUrl, null, null, encryptedFile, mimeType)
                ?: error("Không tìm thấy đường dẫn phát video.")
            val ext = when {
                mimeType.contains("webm", ignoreCase = true) -> "webm"
                mimeType.contains("quicktime", ignoreCase = true) -> "mov"
                mimeType.contains("matroska", ignoreCase = true) -> "mkv"
                mimeType.contains("ogg", ignoreCase = true) -> "ogg"
                mimeType.contains("mpeg", ignoreCase = true) || mimeType.contains("mp3", ignoreCase = true) -> "mp3"
                mimeType.contains("mp4", ignoreCase = true) || mimeType.contains("aac", ignoreCase = true) -> "m4a"
                else -> "mp4"
            }
            val digestHex = MessageDigest.getInstance("SHA-256")
                .digest(mxcUrl.ifBlank { resolvedUrl }.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
                .take(28)

            val cacheDir = File(context.cacheDir, "lochat_playable_videos").apply { mkdirs() }
            val targetFile = File(cacheDir, "$digestHex.$ext")
            if (targetFile.exists() && targetFile.length() > 0L) {
                return@runCatching Uri.fromFile(targetFile)
            }

            val req = Request.Builder().url(resolvedUrl).get().build()
            container.mediaHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Không tải được video (HTTP ${resp.code}).")
                }
                val bytes = resp.body?.bytes() ?: error("Dữ liệu video trống.")
                val tmpFile = File(cacheDir, "$digestHex.tmp")
                tmpFile.writeBytes(bytes)
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
            }
            Uri.fromFile(targetFile)
        }
    }

    fun toggleReaction(roomId: String, eventId: String, emoji: String) {
        viewModelScope.launch {
            container.matrixEngine.toggleReaction(roomId, eventId, emoji)
        }
    }

    fun togglePinMessage(roomId: String, eventId: String) {
        viewModelScope.launch {
            container.matrixEngine.togglePinMessage(roomId, eventId).onFailure { err ->
                _snackbarMessage.value = err.message ?: "Không thể ghim tin nhắn."
            }
        }
    }

    fun unsendMessage(roomId: String, eventId: String) {
        viewModelScope.launch {
            container.matrixEngine.redactMessage(roomId, eventId).onFailure { err ->
                _snackbarMessage.value = err.message ?: "Không thể thu hồi tin nhắn."
            }
        }
    }

    fun forwardMessage(targetRoomId: String, message: TimelineMessage) {
        viewModelScope.launch {
            container.matrixEngine.forwardMessage(targetRoomId, message).fold(
                onSuccess = { _snackbarMessage.value = "Đã chuyển tiếp tin nhắn." },
                onFailure = { err -> _snackbarMessage.value = err.message ?: "Chuyển tiếp thất bại." }
            )
        }
    }

    fun loadMoreHistory(roomId: String, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val loadedAny = container.matrixEngine.loadOlderMessages(roomId)
            onComplete(loadedAny)
        }
    }

    fun acceptRoomInvite(roomId: String) {
        viewModelScope.launch {
            container.matrixEngine.acceptInvite(roomId).onFailure { err ->
                _snackbarMessage.value = err.message ?: "Không thể tham gia phòng."
            }
        }
    }

    fun searchDirectoryUsers(query: String) {
        directorySearchJob?.cancel()
        directorySearchJob = viewModelScope.launch {
            if (query.isNotBlank()) delay(220L)
            _isSearchingUsers.value = true
            val found = runCatching { container.matrixEngine.searchUsers(query) }.getOrDefault(emptyList())
            _userSearchResults.value = found
            _isSearchingUsers.value = false
        }
    }

    fun createNewChat(
        name: String,
        topic: String,
        inviteUserIds: List<String>,
        isDirect: Boolean,
    ) {
        viewModelScope.launch {
            container.matrixEngine.createRoom(name, topic, inviteUserIds, isDirect).fold(
                onSuccess = { roomId -> openRoom(roomId) },
                onFailure = { err ->
                    _snackbarMessage.value = err.message ?: "Không thể tạo cuộc trò chuyện."
                }
            )
        }
    }

    fun openDirectChatWithMember(member: RoomMember) {
        createNewChat(
            name = "",
            topic = "",
            inviteUserIds = listOf(member.userId),
            isDirect = true,
        )
    }

    fun inviteMemberToRoom(roomId: String, userId: String) {
        viewModelScope.launch {
            container.matrixEngine.inviteUserToRoom(roomId, userId).fold(
                onSuccess = { _snackbarMessage.value = "Đã gửi lời mời thành viên." },
                onFailure = { err -> _snackbarMessage.value = err.message ?: "Không thể mời thành viên." }
            )
        }
    }

    fun updateRoomMetadata(roomId: String, name: String, topic: String) {
        viewModelScope.launch {
            container.matrixEngine.updateRoomMetadata(roomId, name, topic).onFailure { err ->
                _snackbarMessage.value = err.message ?: "Không thể cập nhật thông tin nhóm."
            }
        }
    }

    fun leaveRoom(roomId: String) {
        viewModelScope.launch {
            if (_selectedRoomId.value == roomId) {
                closeRoom()
            }
            container.matrixEngine.leaveRoom(roomId).onFailure { err ->
                _snackbarMessage.value = err.message ?: "Không thể rời khỏi phòng."
            }
        }
    }

    // --- Stickers, Polls, Lightbox Save, Mute & Advanced Room Actions ---

    fun toggleMuteRoom(roomId: String) {
        viewModelScope.launch {
            val current = container.mutedRoomIds.toMutableSet()
            val nowMuted = if (current.contains(roomId)) {
                current.remove(roomId)
                false
            } else {
                current.add(roomId)
                true
            }
            container.mutedRoomIds = current
            container.sessionStore.saveMutedRooms(current)
            container.matrixEngine.updateMutedRooms(current)
            _snackbarMessage.value = if (nowMuted) "Đã tắt thông báo phòng này." else "Đã bật thông báo phòng này."
        }
    }

    fun sendStickerToRoom(roomId: String, item: StickerItem) {
        viewModelScope.launch {
            val session = currentUserSession() ?: return@launch
            val bytesResult = withContext(Dispatchers.IO) {
                runCatching {
                    when {
                        !item.localFilePath.isNullOrBlank() -> File(item.localFilePath).readBytes()
                        !item.remoteUrl.isNullOrBlank() -> {
                            val req = Request.Builder().url(item.remoteUrl).get().build()
                            container.mediaHttpClient.newCall(req).execute().use { r ->
                                if (!r.isSuccessful) error("Không tải được dữ liệu sticker.")
                                r.body?.bytes() ?: error("Dữ liệu sticker trống.")
                            }
                        }
                        else -> error("Không tìm thấy tệp sticker.")
                    }
                }
            }

            bytesResult.fold(
                onSuccess = { rawBytes ->
                    val prepared = container.stickerStore.prepareStickerForSend(item, rawBytes)
                    val cachedMxc = if (prepared.canReuseItemMxc) {
                        item.mxcUrl ?: container.stickerStore.getCachedMxcForBytes(prepared.bytes, session.homeserverUrl)
                    } else {
                        container.stickerStore.getCachedMxcForBytes(prepared.bytes, session.homeserverUrl)
                    }
                    val cachedThumbMxc = prepared.thumbnailBytes?.let {
                        container.stickerStore.getCachedMxcForBytes(it, session.homeserverUrl)
                    }
                    container.matrixEngine.sendSticker(
                        roomId = roomId,
                        label = item.label,
                        mimeType = prepared.mimeType,
                        bytes = prepared.bytes,
                        width = prepared.width,
                        height = prepared.height,
                        cachedPlainMxc = cachedMxc,
                        localPreviewUri = prepared.localPreviewPath ?: item.localFilePath,
                        onCachePlainMxc = { uploadedMxc ->
                            container.stickerStore.cacheMxcForBytes(prepared.bytes, session.homeserverUrl, uploadedMxc)
                        },
                        thumbnailBytes = prepared.thumbnailBytes,
                        thumbnailMimeType = prepared.thumbnailMimeType,
                        cachedPlainThumbnailMxc = cachedThumbMxc,
                        onCachePlainThumbnailMxc = { uploadedThumbMxc ->
                            prepared.thumbnailBytes?.let { thumbBytes ->
                                container.stickerStore.cacheMxcForBytes(thumbBytes, session.homeserverUrl, uploadedThumbMxc)
                            }
                        },
                    ).onFailure { err ->
                        _snackbarMessage.value = err.message ?: "Gửi sticker thất bại."
                    }
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.message ?: "Không đọc được sticker."
                },
            )
        }
    }

    suspend fun previewTelegramStickerPack(
        linkOrSlug: String,
        botToken: String,
    ): Result<com.chguard.lochat.android.data.StickerStoreManager.TelegramStickerPackPreview> =
        container.stickerStore.previewTelegramStickerPack(linkOrSlug.trim(), botToken.trim())

    fun importTelegramStickerPack(
        linkOrSlug: String,
        botToken: String,
        onComplete: () -> Unit = {},
    ) {
        activeStickerImportCount.incrementAndGet()
        _isImportingStickers.value = true
        viewModelScope.launch {
            try {
                container.stickerStore.importTelegramStickerPack(linkOrSlug.trim(), botToken.trim()).fold(
                    onSuccess = { pack ->
                        _snackbarMessage.value = "Đã thêm gói \"${pack.title}\" (${pack.items.size} sticker)."
                        onComplete()
                    },
                    onFailure = { err ->
                        _snackbarMessage.value = err.message ?: "Nhập gói Telegram thất bại."
                    },
                )
            } finally {
                _isImportingStickers.value = activeStickerImportCount.decrementAndGet() > 0
            }
        }
    }

    fun importLocalStickerPack(
        title: String,
        uris: List<Uri>,
        onComplete: () -> Unit = {},
    ) {
        activeStickerImportCount.incrementAndGet()
        _isImportingStickers.value = true
        viewModelScope.launch {
            try {
                container.stickerStore.importManualPackFromUris(title.trim(), uris).fold(
                    onSuccess = { pack ->
                        _snackbarMessage.value = "Đã tạo gói \"${pack.title}\" (${pack.items.size} sticker)."
                        onComplete()
                    },
                    onFailure = { err ->
                        _snackbarMessage.value = err.message ?: "Không thể tạo gói sticker."
                    },
                )
            } finally {
                _isImportingStickers.value = activeStickerImportCount.decrementAndGet() > 0
            }
        }
    }

    fun deleteStickerPack(packId: String) {
        viewModelScope.launch {
            container.stickerStore.removeStickerPack(packId)
            _snackbarMessage.value = "Đã xóa gói sticker."
        }
    }

    fun saveTimelineMediaAsSticker(
        label: String,
        mxcUrl: String?,
        directUrl: String?,
        encryptedFile: EncryptedFileInfo?,
        mimeType: String,
    ) {
        viewModelScope.launch {
            val fetched = withContext(Dispatchers.IO) {
                runCatching {
                    val url = if (!mxcUrl.isNullOrBlank()) {
                        resolveMedia(mxcUrl, null, null, encryptedFile, mimeType)
                    } else {
                        directUrl
                    } ?: error("Không tìm thấy đường dẫn ảnh.")
                    val req = Request.Builder().url(url).get().build()
                    container.mediaHttpClient.newCall(req).execute().use { r ->
                        if (!r.isSuccessful) error("Không tải được ảnh (HTTP ${r.code}).")
                        r.body?.bytes() ?: error("Ảnh trống.")
                    }
                }
            }
            fetched.fold(
                onSuccess = { bytes ->
                    container.stickerStore.addFavoriteSticker(
                        label = label,
                        mimeType = mimeType,
                        bytes = bytes,
                        mxcUrl = if (encryptedFile == null) mxcUrl else null,
                    ).fold(
                        onSuccess = { _snackbarMessage.value = "Đã lưu vào kho Sticker Yêu thích." },
                        onFailure = { e -> _snackbarMessage.value = e.message ?: "Lưu sticker thất bại." },
                    )
                },
                onFailure = { e -> _snackbarMessage.value = e.message ?: "Không lưu được sticker." },
            )
        }
    }

    fun saveLightboxImageToGallery(context: Context, item: LightboxMediaItem) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val targetUrl = if (!item.mxcUrl.isNullOrBlank()) {
                        resolveMedia(item.mxcUrl, null, null, item.encryptedFile, item.mimeType)
                    } else {
                        item.fullUrl
                    } ?: item.fullUrl
                    val bytes = container.mediaHttpClient.newCall(Request.Builder().url(targetUrl).get().build()).execute().use { r ->
                        if (!r.isSuccessful) error("Tải ảnh thất bại (HTTP ${r.code}).")
                        r.body?.bytes() ?: error("Dữ liệu ảnh trống.")
                    }
                    val ext = when {
                        item.mimeType.contains("png", true) -> "png"
                        item.mimeType.contains("webp", true) -> "webp"
                        item.mimeType.contains("gif", true) -> "gif"
                        else -> "jpg"
                    }
                    val fileName = "LoChat_${System.currentTimeMillis()}.$ext"
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Images.Media.MIME_TYPE, item.mimeType.ifBlank { "image/jpeg" })
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LoChat")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("Không tạo được tệp trong Thư viện.")
                    resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        values.clear()
                        values.put(MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                    }
                }
            }
            saved.fold(
                onSuccess = { _snackbarMessage.value = "Đã lưu ảnh vào Thư viện máy." },
                onFailure = { e -> _snackbarMessage.value = e.message ?: "Không thể lưu ảnh." },
            )
        }
    }

    fun shareLightboxItem(context: Context, item: LightboxMediaItem) {
        viewModelScope.launch {
            if (!item.mxcUrl.isNullOrBlank()) {
                shareRemoteMediaExternally(context, item.mxcUrl, item.encryptedFile, item.mimeType, item.title)
            } else {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, item.fullUrl)
                }
                context.startActivity(Intent.createChooser(intent, "Chia sẻ hình ảnh"))
            }
        }
    }

    fun createPoll(
        roomId: String,
        question: String,
        options: List<String>,
        isDisclosed: Boolean,
        maxSelections: Int,
        isAnonymous: Boolean,
    ) {
        viewModelScope.launch {
            container.matrixEngine.sendPollStart(
                roomId = roomId,
                question = question,
                options = options,
                isDisclosed = isDisclosed,
                maxSelections = maxSelections,
                isAnonymous = isAnonymous,
            ).onFailure { err ->
                _snackbarMessage.value = err.message ?: "Không thể tạo bình chọn."
            }
        }
    }

    fun votePoll(roomId: String, pollEventId: String, selectedOptionIds: List<String>) {
        viewModelScope.launch {
            container.matrixEngine.sendPollVote(roomId, pollEventId, selectedOptionIds).onFailure { err ->
                _snackbarMessage.value = err.message ?: "Không gửi được phiếu bầu."
            }
        }
    }

    fun endPoll(roomId: String, pollEventId: String) {
        viewModelScope.launch {
            container.matrixEngine.endPoll(roomId, pollEventId).onFailure { err ->
                _snackbarMessage.value = err.message ?: "Không thể kết thúc bình chọn."
            }
        }
    }

    fun sendLocation(roomId: String, label: String, lat: Double, lon: Double) {
        viewModelScope.launch {
            container.matrixEngine.sendLocationMessage(roomId, label, lat, lon).onFailure { err ->
                _snackbarMessage.value = err.message ?: "Không thể gửi vị trí."
            }
        }
    }

    fun updateRoomAvatar(context: Context, roomId: String, uri: Uri) {
        viewModelScope.launch {
            val prepared = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Không đọc được ảnh đã chọn.")
                    val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: error("Ảnh không hợp lệ.")
                    val maxSide = maxOf(decoded.width, decoded.height)
                    val scaled = if (maxSide > 512) {
                        val r = 512f / maxSide.toFloat()
                        Bitmap.createScaledBitmap(
                            decoded,
                            (decoded.width * r).toInt().coerceAtLeast(1),
                            (decoded.height * r).toInt().coerceAtLeast(1),
                            true,
                        )
                    } else decoded
                    val bos = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 86, bos)
                    if (scaled !== decoded) scaled.recycle()
                    decoded.recycle()
                    bos.toByteArray()
                }
            }
            prepared.fold(
                onSuccess = { jpg ->
                    container.matrixEngine.updateRoomAvatar(roomId, "image/jpeg", jpg).fold(
                        onSuccess = { _snackbarMessage.value = "Đã cập nhật ảnh đại diện nhóm." },
                        onFailure = { e -> _snackbarMessage.value = e.message ?: "Không đủ quyền đổi ảnh nhóm." },
                    )
                },
                onFailure = { e -> _snackbarMessage.value = e.message ?: "Lỗi xử lý ảnh." },
            )
        }
    }

    fun kickMemberFromRoom(roomId: String, member: RoomMember) {
        viewModelScope.launch {
            container.matrixEngine.kickMemberFromRoom(roomId, member.userId).fold(
                onSuccess = { _snackbarMessage.value = "Đã mời ${member.displayName} ra khỏi nhóm." },
                onFailure = { e -> _snackbarMessage.value = e.message ?: "Không thể xóa thành viên." },
            )
        }
    }

    // --- VoIP Calls (1:1 WebRTC + Group Jitsi) & Native Member Info Actions ---

    fun startRoomCall(roomId: String, isVideo: Boolean) {
        viewModelScope.launch {
            container.matrixEngine.startCall(roomId, isVideo).onFailure { err ->
                _snackbarMessage.value = err.message ?: "Không thể bắt đầu cuộc gọi."
            }
        }
    }

    fun startDirectCallWithMember(member: RoomMember, isVideo: Boolean) {
        viewModelScope.launch {
            container.matrixEngine.createRoom(
                name = "",
                topic = "",
                inviteUserIds = listOf(member.userId),
                isDirect = true,
            ).fold(
                onSuccess = { dmRoomId ->
                    openRoom(dmRoomId)
                    container.matrixEngine.startCall(dmRoomId, isVideo).onFailure { err ->
                        _snackbarMessage.value = err.message ?: "Không thể bắt đầu cuộc gọi."
                    }
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.message ?: "Không thể tạo phòng gọi riêng."
                },
            )
        }
    }

    fun onLocalCallOfferReady(
        callId: String,
        roomId: String,
        sdpOffer: String,
        streamId: String,
        isVideo: Boolean,
    ) {
        viewModelScope.launch {
            container.matrixEngine.sendCallInviteOffer(callId, roomId, sdpOffer, streamId, isVideo)
        }
    }

    fun acceptIncomingCall(withVideo: Boolean) {
        viewModelScope.launch {
            container.matrixEngine.acceptIncomingCall(withVideo)
        }
    }

    fun onLocalCallAnswerReady(
        callId: String,
        roomId: String,
        sdpAnswer: String,
        streamId: String,
        isVideo: Boolean,
    ) {
        viewModelScope.launch {
            container.matrixEngine.sendCallAnswerSdp(callId, roomId, sdpAnswer, streamId, isVideo)
        }
    }

    fun onLocalCallNegotiateAnswerReady(
        callId: String,
        roomId: String,
        sdpAnswer: String,
        streamId: String,
        isVideo: Boolean,
    ) {
        viewModelScope.launch {
            container.matrixEngine.sendCallNegotiateAnswerSdp(callId, roomId, sdpAnswer, streamId, isVideo)
        }
    }

    fun onLocalCallMuteChanged(
        callId: String,
        roomId: String,
        streamId: String,
        audioMuted: Boolean,
        videoMuted: Boolean,
    ) {
        container.setCallMicMuted(audioMuted)
        viewModelScope.launch {
            container.matrixEngine.sendCallStreamMetadataUpdate(callId, roomId, streamId, audioMuted, videoMuted)
        }
    }

    fun onLocalIceCandidate(
        callId: String,
        roomId: String,
        candidate: String,
        sdpMid: String?,
        sdpMLineIndex: Int,
    ) {
        viewModelScope.launch {
            container.matrixEngine.sendLocalIceCandidate(callId, roomId, candidate, sdpMid, sdpMLineIndex)
        }
    }

    fun onCallIceConnected(callId: String) {
        container.matrixEngine.markCallConnected(callId)
    }

    fun endOrRejectActiveCall() {
        viewModelScope.launch {
            container.matrixEngine.endOrRejectCall()
        }
    }

    fun dismissEndedCall() {
        container.matrixEngine.dismissEndedCall()
    }

    fun getSharedRoomsWithUser(userId: String): List<RoomSummary> =
        container.matrixEngine.getSharedRoomsWithUser(userId)

    suspend fun fetchMemberDevicesSecurity(userId: String): List<UserDeviceSecurityInfo> =
        container.matrixEngine.fetchUserDevicesSecurity(userId)

    fun setMemberPowerLevel(roomId: String, member: RoomMember, newLevel: Int) {
        viewModelScope.launch {
            container.matrixEngine.setMemberPowerLevel(roomId, member.userId, newLevel).fold(
                onSuccess = { _snackbarMessage.value = "Đã cập nhật vai trò của ${member.displayName}." },
                onFailure = { e -> _snackbarMessage.value = e.message ?: "Không thể đổi vai trò." },
            )
        }
    }

    fun banMemberFromRoom(roomId: String, member: RoomMember) {
        viewModelScope.launch {
            container.matrixEngine.banMemberFromRoom(roomId, member.userId).fold(
                onSuccess = { _snackbarMessage.value = "Đã cấm ${member.displayName} khỏi nhóm." },
                onFailure = { e -> _snackbarMessage.value = e.message ?: "Không thể cấm thành viên." },
            )
        }
    }

    fun toggleIgnoreUser(member: RoomMember) {
        val currentlyIgnored = ignoredUsers.value.contains(member.userId)
        viewModelScope.launch {
            container.matrixEngine.setUserIgnored(member.userId, !currentlyIgnored).fold(
                onSuccess = {
                    _snackbarMessage.value = if (!currentlyIgnored) {
                        "Đã chặn ${member.displayName}."
                    } else {
                        "Đã bỏ chặn ${member.displayName}."
                    }
                },
                onFailure = { e -> _snackbarMessage.value = e.message ?: "Không thể cập nhật trạng thái chặn." },
            )
        }
    }

    fun unlockE2eeBackup(recoveryKey: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            container.matrixEngine.unlockE2eeWithRecoveryKey(recoveryKey).fold(
                onSuccess = { onSuccess() },
                onFailure = { err ->
                    _snackbarMessage.value = err.message ?: "Mã khôi phục không hợp lệ."
                }
            )
        }
    }

    fun scheduleMessage(
        roomId: String,
        text: String,
        mentions: List<MentionCandidate> = emptyList(),
        scheduledAtMs: Long,
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val replyTarget = _replyingTo.value
        _replyingTo.value = null
        val roomName = rooms.value.firstOrNull { it.roomId == roomId }?.name.orEmpty()
        val item = ScheduledMessageItem(
            id = UUID.randomUUID().toString(),
            roomId = roomId,
            roomName = roomName,
            text = clean,
            mentions = mentions.map {
                ScheduledMention(
                    userId = it.userId,
                    displayName = it.displayName,
                    isRoomMention = it.isRoomMention,
                )
            },
            replyToEventId = replyTarget?.eventId,
            replyToSenderName = replyTarget?.senderName,
            replyToBody = replyTarget?.let {
                MatrixClientEngine.cleanBodyLinksAndMentions(it.content.let { mc ->
                    when (mc) {
                        is MessageContent.Text -> mc.body
                        is MessageContent.Notice -> mc.cardTitle ?: mc.body
                        is MessageContent.Poll -> mc.question
                        else -> "Tin nhắn"
                    }
                })
            },
            scheduledAtMs = scheduledAtMs,
        )
        viewModelScope.launch {
            container.scheduledMessageManager.schedule(item)
            val label = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault()).format(Date(scheduledAtMs))
            _snackbarMessage.value = "Đã hẹn giờ gửi lúc $label"
        }
    }

    fun cancelScheduledMessage(id: String) {
        viewModelScope.launch {
            container.scheduledMessageManager.cancel(id)
            _snackbarMessage.value = "Đã hủy tin nhắn hẹn giờ."
        }
    }

    fun rescheduleMessage(id: String, newScheduledAtMs: Long) {
        viewModelScope.launch {
            container.scheduledMessageManager.reschedule(id, newScheduledAtMs)
            val label = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault()).format(Date(newScheduledAtMs))
            _snackbarMessage.value = "Đã đổi lịch gửi sang $label"
        }
    }

    fun sendScheduledMessageNow(id: String) {
        viewModelScope.launch {
            container.scheduledMessageManager.sendNow(id).onFailure { err ->
                _snackbarMessage.value = err.message ?: "Không thể gửi ngay lúc này."
            }
        }
    }

    fun checkForAppUpdates(force: Boolean = true) {
        viewModelScope.launch {
            container.appUpdateManager.checkForUpdates(force = force)
            if (force && container.appUpdateManager.state.value is AppUpdateState.UpToDate) {
                _snackbarMessage.value = "Bạn đang sử dụng phiên bản mới nhất."
            }
        }
    }

    fun downloadAppUpdate(release: AppReleaseInfo) {
        viewModelScope.launch {
            container.appUpdateManager.downloadUpdate(release)
        }
    }

    fun installDownloadedUpdate(context: Context, apkFilePath: String) {
        val launched = container.appUpdateManager.triggerInstall(context, apkFilePath)
        if (!launched && container.appUpdateManager.state.value is AppUpdateState.ReadyToInstall) {
            _snackbarMessage.value = "Vui lòng bật 'Cho phép từ nguồn này' rồi quay lại bấm Cài đặt ngay."
        }
    }

    fun dismissAppUpdate() {
        container.appUpdateManager.dismiss()
    }

    fun logout(context: Context) {
        viewModelScope.launch {
            LoChatSyncService.stop(context)
            container.scheduledMessageManager.clearAll()
            _selectedRoomId.value = null
            _userSession.value = null
            _isLoggedIn.value = false
            container.matrixEngine.logoutRemoteAndClear()
            resetAuthFlowToStart()
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return LoChatViewModel(container) as T
                }
            }
    }
}
