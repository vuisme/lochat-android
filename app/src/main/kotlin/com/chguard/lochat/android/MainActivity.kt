package com.chguard.lochat.android

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chguard.lochat.android.data.model.ActiveCallSession
import com.chguard.lochat.android.data.model.CallLifecycleState
import com.chguard.lochat.android.notifications.LoChatNotificationManager
import com.chguard.lochat.android.notifications.NotificationActionReceiver
import com.chguard.lochat.android.service.AppUpdateState
import com.chguard.lochat.android.service.LoChatBatteryHelper
import com.chguard.lochat.android.service.LoChatSyncService
import com.chguard.lochat.android.ui.LoChatViewModel
import com.chguard.lochat.android.ui.components.AppUpdateDialog
import com.chguard.lochat.android.ui.components.IncomingShareTargetSheet
import com.chguard.lochat.android.ui.components.StickerPackImportDialog
import com.chguard.lochat.android.ui.components.VoipCallOverlayScreen
import com.chguard.lochat.android.ui.screens.AuthScreen
import com.chguard.lochat.android.ui.screens.ChatRoomScreen
import com.chguard.lochat.android.ui.screens.RoomListScreen
import com.chguard.lochat.android.ui.theme.LoChatTheme

private data class PendingIncomingShare(
    val text: String?,
    val uris: List<Uri>,
)

class MainActivity : ComponentActivity() {

    var isInPipState by mutableStateOf(false)
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureDisplayCutoutSupport()

        val appContainer = (application as LoChatApp).container

        setContent {
            val vm: LoChatViewModel = viewModel(factory = LoChatViewModel.factory(appContainer))
            val appSettings by vm.appSettings.collectAsStateWithLifecycle()

            LoChatTheme(
                themeMode = appSettings.themeMode,
                accentPreset = appSettings.accentPreset,
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    LoChatRootApp(
                        activity = this@MainActivity,
                        isInPipMode = isInPipState,
                        vm = vm,
                    )
                }
            }
        }
    }

    private fun configureDisplayCutoutSupport() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipState = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val container = (application as? LoChatApp)?.container ?: return
        val call = container.matrixEngine.activeCall.value ?: return
        if (isCallEligibleForPip(call) && !isInPictureInPictureMode) {
            enterCallPictureInPicture(call, container.isCallMicMuted.value)
        }
    }

    fun updateCallPipParameters(call: ActiveCallSession?, isMicMuted: Boolean) {
        runCatching {
            setPictureInPictureParams(buildCallPipParams(call, isMicMuted))
        }
    }

    fun enterCallPictureInPicture(call: ActiveCallSession?, isMicMuted: Boolean): Boolean {
        if (call == null || !isCallEligibleForPip(call) || isInPictureInPictureMode) return false
        return runCatching {
            enterPictureInPictureMode(buildCallPipParams(call, isMicMuted))
        }.getOrDefault(false)
    }

    private fun isCallEligibleForPip(call: ActiveCallSession?): Boolean {
        if (call == null) return false
        return call.state == CallLifecycleState.OUTGOING_RINGING ||
            call.state == CallLifecycleState.CONNECTING ||
            call.state == CallLifecycleState.CONNECTED
    }

    private fun buildCallPipParams(call: ActiveCallSession?, isMicMuted: Boolean): PictureInPictureParams {
        val eligible = isCallEligibleForPip(call)
        val ratio = if (call?.isVideo == true) Rational(9, 16) else Rational(4, 5)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(ratio)

        if (eligible && call != null) {
            val muteIntent = Intent(this, NotificationActionReceiver::class.java).apply {
                action = LoChatNotificationManager.ACTION_CALL_TOGGLE_MUTE
                putExtra(LoChatNotificationManager.EXTRA_CALL_ID, call.callId)
            }
            val mutePi = PendingIntent.getBroadcast(
                this,
                9101,
                muteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val muteTitle = if (isMicMuted) "Bật Mic" else "Tắt Mic"
            val muteIcon = Icon.createWithResource(
                this,
                if (isMicMuted) android.R.drawable.ic_lock_silent_mode else android.R.drawable.ic_btn_speak_now,
            )
            val muteAction = RemoteAction(muteIcon, muteTitle, muteTitle, mutePi)

            val hangupIntent = Intent(this, NotificationActionReceiver::class.java).apply {
                action = LoChatNotificationManager.ACTION_CALL_HANGUP
                putExtra(LoChatNotificationManager.EXTRA_CALL_ID, call.callId)
            }
            val hangupPi = PendingIntent.getBroadcast(
                this,
                9102,
                hangupIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val hangupIcon = Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel)
            val hangupAction = RemoteAction(hangupIcon, "Kết thúc", "Kết thúc cuộc gọi", hangupPi)

            builder.setActions(listOf(muteAction, hangupAction))
        } else {
            builder.setActions(emptyList())
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(eligible)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }
}

@Composable
private fun LoChatRootApp(
    activity: MainActivity,
    isInPipMode: Boolean,
    vm: LoChatViewModel,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val authUi by vm.authUi.collectAsStateWithLifecycle()
    val isLoggedIn by vm.isLoggedIn.collectAsStateWithLifecycle()
    val userSession by vm.userSession.collectAsStateWithLifecycle()
    val appSettings by vm.appSettings.collectAsStateWithLifecycle()
    val loggedDevices by vm.loggedDevices.collectAsStateWithLifecycle()
    val isUpdatingProfile by vm.isUpdatingProfile.collectAsStateWithLifecycle()
    val selectedRoomId by vm.selectedRoomId.collectAsStateWithLifecycle()
    val roomUnreadAnchor by vm.roomUnreadAnchor.collectAsStateWithLifecycle()
    val rooms by vm.rooms.collectAsStateWithLifecycle()
    val timelines by vm.timelines.collectAsStateWithLifecycle()
    val roomMembersMap by vm.roomMembers.collectAsStateWithLifecycle()
    val activeCall by vm.activeCall.collectAsStateWithLifecycle()
    val isCallMicMuted by vm.isCallMicMuted.collectAsStateWithLifecycle()
    val ignoredUsers by vm.ignoredUsers.collectAsStateWithLifecycle()
    val stickerPacks by vm.stickerPacks.collectAsStateWithLifecycle()
    val telegramBotToken by vm.telegramBotToken.collectAsStateWithLifecycle()
    val isImportingStickers by vm.isImportingStickers.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val activeFilter by vm.activeFilter.collectAsStateWithLifecycle()
    val replyingTo by vm.replyingTo.collectAsStateWithLifecycle()
    val editingMessage by vm.editingMessage.collectAsStateWithLifecycle()
    val userSearchResults by vm.userSearchResults.collectAsStateWithLifecycle()
    val isSearchingUsers by vm.isSearchingUsers.collectAsStateWithLifecycle()
    val syncStatus by vm.syncStatus.collectAsStateWithLifecycle()
    val e2eeStatus by vm.e2eeStatus.collectAsStateWithLifecycle()
    val snackbarMessage by vm.snackbarMessage.collectAsStateWithLifecycle()
    val scheduledMessages by vm.scheduledMessages.collectAsStateWithLifecycle()
    val e2eeDebugReport by vm.e2eeDebugReport.collectAsStateWithLifecycle()
    val appUpdateState by vm.appUpdateState.collectAsStateWithLifecycle()

    var pendingShare by remember { mutableStateOf<PendingIncomingShare?>(null) }
    var showStickerImportDialog by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Sync Picture-in-Picture auto-enter & lockscreen wake behavior with active call state
    LaunchedEffect(activeCall, isCallMicMuted) {
        activity.updateCallPipParameters(activeCall, isCallMicMuted)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            val hasCall = activeCall != null && activeCall?.state != CallLifecycleState.ENDED
            activity.setShowWhenLocked(hasCall)
            activity.setTurnScreenOn(activeCall?.state == CallLifecycleState.INCOMING_RINGING)
        }
    }

    // Track foreground visibility (note: entering PiP pauses Activity -> ON_STOP only when hidden, keep foreground true in PiP)
    DisposableEffect(lifecycleOwner, isInPipMode) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> vm.onAppForegroundChanged(context, true)
                Lifecycle.Event.ON_STOP -> if (!activity.isInPictureInPictureMode) {
                    vm.onAppForegroundChanged(context, false)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var promptedBatteryThisSession by rememberSaveable { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        if (appSettings.backgroundSyncEnabled) {
            LoChatSyncService.start(context)
            if (!promptedBatteryThisSession &&
                !appSettings.batteryBannerDismissed &&
                !LoChatBatteryHelper.isIgnoringBatteryOptimizations(context)
            ) {
                promptedBatteryThisSession = true
                LoChatBatteryHelper.requestIgnoreBatteryOptimizations(context)
            }
        }
    }

    LaunchedEffect(isLoggedIn, appSettings.backgroundSyncEnabled, appSettings.aggressiveKeepAliveService) {
        if (isLoggedIn) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (appSettings.backgroundSyncEnabled) {
                LoChatSyncService.start(context)
                if (!promptedBatteryThisSession &&
                    !appSettings.batteryBannerDismissed &&
                    !LoChatBatteryHelper.isIgnoringBatteryOptimizations(context)
                ) {
                    promptedBatteryThisSession = true
                    LoChatBatteryHelper.requestIgnoreBatteryOptimizations(context)
                }
            } else {
                LoChatSyncService.stop(context)
            }
        }
    }

    fun consumeIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == LoChatNotificationManager.ACTION_CALL_ANSWER) {
            val withVideo = intent.getBooleanExtra(LoChatNotificationManager.EXTRA_CALL_WITH_VIDEO, false)
            val openRoom = intent.getStringExtra(LoChatNotificationManager.EXTRA_OPEN_ROOM_ID)
            intent.action = Intent.ACTION_MAIN
            if (!openRoom.isNullOrBlank()) {
                vm.openRoom(openRoom)
            }
            vm.acceptIncomingCall(withVideo)
            return
        }

        val openRoomId = intent.getStringExtra(LoChatNotificationManager.EXTRA_OPEN_ROOM_ID)
        if (!openRoomId.isNullOrBlank()) {
            intent.removeExtra(LoChatNotificationManager.EXTRA_OPEN_ROOM_ID)
            vm.openRoom(openRoomId)
            return
        }

        when (intent.action) {
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val streamUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                if (!text.isNullOrBlank() || streamUri != null) {
                    pendingShare = PendingIncomingShare(
                        text = text,
                        uris = listOfNotNull(streamUri),
                    )
                    intent.action = Intent.ACTION_MAIN
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    .orEmpty()
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (uris.isNotEmpty() || !text.isNullOrBlank()) {
                    pendingShare = PendingIncomingShare(text = text, uris = uris)
                    intent.action = Intent.ACTION_MAIN
                }
            }
            Intent.ACTION_VIEW -> {
                val dataStr = intent.dataString
                if (!dataStr.isNullOrBlank()) {
                    intent.data = null
                    vm.handleLinkOrScannedTarget(context, dataStr)
                }
            }
        }
    }

    LaunchedEffect(isLoggedIn) {
        if (isLoggedIn) {
            consumeIncomingIntent(activity.intent)
        }
    }

    DisposableEffect(activity, isLoggedIn) {
        val listener = Consumer<Intent> { newIntent ->
            if (isLoggedIn) {
                consumeIncomingIntent(newIntent)
            }
        }
        activity.addOnNewIntentListener(listener)
        onDispose { activity.removeOnNewIntentListener(listener) }
    }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.dismissSnackbar()
        }
    }

    if (authUi.isCheckingSavedSession) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (!isInPipMode || activeCall == null) {
            Crossfade(targetState = isLoggedIn, label = "root_session_transition") { loggedIn ->
                if (!loggedIn) {
                    AuthScreen(
                        uiState = authUi,
                        onWorkspaceChange = vm::updateWorkspaceUrl,
                        onPlatformModeChange = vm::updatePlatformMode,
                        onEntryModeChange = vm::updateEntryMode,
                        onEmailChange = vm::updateEmail,
                        onPhoneCountryChange = vm::updatePhoneCountry,
                        onPhoneChange = vm::updatePhone,
                        onDirectUsernameChange = vm::updateDirectUsername,
                        onDirectPasswordChange = vm::updateDirectPassword,
                        onDirectTokenChange = vm::updateDirectAccessToken,
                        onSubmitInitial = vm::submitInitialAuth,
                        onStepInputChange = vm::updateStepInput,
                        onSubmitStep = vm::submitCurrentFlowStep,
                        onForgotPassword = vm::triggerForgotPassword,
                        onResendOtp = vm::resendOtp,
                        onSkipRecoveryKey = vm::skipRecoveryKeyDuringLogin,
                        onBackToStart = vm::resetAuthFlowToStart,
                    )
                } else {
                    val activeRoomId = selectedRoomId
                    val currentSess = userSession ?: vm.currentUserSession()
                    if (activeRoomId == null) {
                        RoomListScreen(
                            session = currentSess,
                            appSettings = appSettings,
                            loggedDevices = loggedDevices,
                            isUpdatingProfile = isUpdatingProfile,
                            appUpdateState = appUpdateState,
                            rooms = rooms,
                            searchQuery = searchQuery,
                            activeFilter = activeFilter,
                            syncStatus = syncStatus,
                            e2eeStatus = e2eeStatus,
                            userSearchResults = userSearchResults,
                            isSearchingUsers = isSearchingUsers,
                            snackbarHostState = snackbarHostState,
                            resolveMxc = vm::resolveMxc,
                            onSearchChange = vm::updateSearchQuery,
                            onFilterChange = vm::updateFilterTab,
                            onRoomClick = vm::openRoom,
                            onMarkRoomRead = vm::markRoomRead,
                            onToggleMuteRoom = vm::toggleMuteRoom,
                            onLeaveRoom = vm::leaveRoom,
                            onAcceptInvite = vm::acceptRoomInvite,
                            onSearchDirectoryUsers = vm::searchDirectoryUsers,
                            onCreateRoom = vm::createNewChat,
                            onUpdateDisplayName = vm::updateMyDisplayName,
                            onUpdateCustomUsername = vm::updateMyCustomUsername,
                            onPickAvatarUri = { uri -> vm.updateMyAvatar(context, uri) },
                            onUpdateSettings = { next -> vm.updateAppSettings(context, next) },
                            onOpenStickerImporter = { showStickerImportDialog = true },
                            onCheckForUpdates = { vm.checkForAppUpdates(force = true) },
                            onRefreshDevices = vm::refreshLoggedDevices,
                            onQrScanned = { raw -> vm.handleLinkOrScannedTarget(context, raw) },
                            onUnlockE2ee = { key -> vm.unlockE2eeBackup(key) },
                            onLogout = { vm.logout(context) },
                        )
                    } else {
                        val activeRoom = rooms.firstOrNull { it.roomId == activeRoomId }
                        val roomMessages = timelines[activeRoomId].orEmpty()
                        val roomMembers = roomMembersMap[activeRoomId].orEmpty()
                        val roomScheduled = remember(scheduledMessages, activeRoomId) {
                            scheduledMessages.filter { it.roomId == activeRoomId }
                        }

                        ChatRoomScreen(
                            session = currentSess,
                            room = activeRoom,
                            allRooms = rooms,
                            members = roomMembers,
                            messages = roomMessages,
                            scheduledMessages = roomScheduled,
                            ignoredUserIds = ignoredUsers,
                            initialUnreadEventId = roomUnreadAnchor?.takeIf { it.first == activeRoomId }?.second,
                            stickerPacks = stickerPacks,
                            savedTelegramBotToken = telegramBotToken,
                            isImportingStickers = isImportingStickers,
                            directorySearchResults = userSearchResults,
                            isSearchingDirectory = isSearchingUsers,
                            replyingTo = replyingTo,
                            editingMessage = editingMessage,
                            snackbarHostState = snackbarHostState,
                            resolveMxc = vm::resolveMxc,
                            resolveMedia = vm::resolveMedia,
                            onFetchCustomUsername = vm::ensureMemberCustomUsername,
                            onFetchMemberDevices = vm::fetchMemberDevicesSecurity,
                            onGetSharedRooms = vm::getSharedRoomsWithUser,
                            onFetchRemoteMediaBytes = vm::fetchMediaBytes,
                            onPrepareMediaUri = { mxc, enc, mime, preview ->
                                vm.preparePlayableVideoUri(context, mxc, enc, mime, preview)
                            },
                            onBack = vm::closeRoom,
                            onOpenRoom = vm::openRoom,
                            onStartRoomCall = { isVideo -> vm.startRoomCall(activeRoomId, isVideo) },
                            onStartMemberDirectCall = vm::startDirectCallWithMember,
                            onSetMemberPowerLevel = { member, level ->
                                vm.setMemberPowerLevel(activeRoomId, member, level)
                            },
                            onBanMember = { member -> vm.banMemberFromRoom(activeRoomId, member) },
                            onToggleIgnoreMember = vm::toggleIgnoreUser,
                            onSendMessage = { text, mentions -> vm.sendMessage(activeRoomId, text, mentions) },
                            onSendSticker = { item -> vm.sendStickerToRoom(activeRoomId, item) },
                            onOpenStickerImportDialog = { showStickerImportDialog = true },
                            onDeleteStickerPack = vm::deleteStickerPack,
                            onSaveMessageMediaAsSticker = vm::saveTimelineMediaAsSticker,
                            onSaveLightboxToGallery = { item -> vm.saveLightboxImageToGallery(context, item) },
                            onShareLightboxItem = { item -> vm.shareLightboxItem(context, item) },
                            onCreatePoll = { q, opts, disc, maxSel, anon ->
                                vm.createPoll(activeRoomId, q, opts, disc, maxSel, anon)
                            },
                            onVotePoll = { pollId, selIds -> vm.votePoll(activeRoomId, pollId, selIds) },
                            onEndPoll = { pollId -> vm.endPoll(activeRoomId, pollId) },
                            onSendLocation = { label, lat, lon -> vm.sendLocation(activeRoomId, label, lat, lon) },
                            onTypingChange = { typing -> vm.sendTypingIndicator(activeRoomId, typing) },
                            onAttachUri = { uri -> vm.sendAttachmentUri(context, activeRoomId, uri) },
                            onReplySelect = vm::setReplyTarget,
                            onStartEdit = vm::startEditMessage,
                            onCancelEdit = vm::cancelEditMessage,
                            onReactionToggle = { evId, emoji -> vm.toggleReaction(activeRoomId, evId, emoji) },
                            onTogglePin = { evId -> vm.togglePinMessage(activeRoomId, evId) },
                            onUnsendMessage = { evId -> vm.unsendMessage(activeRoomId, evId) },
                            onForwardMessage = vm::forwardMessage,
                            onShareExternally = { msg -> vm.shareMessageExternally(context, msg) },
                            onOpenUrlOrTarget = { target -> vm.handleLinkOrScannedTarget(context, target) },
                            onToggleMuteRoom = { vm.toggleMuteRoom(activeRoomId) },
                            onUpdateRoomAvatar = { uri -> vm.updateRoomAvatar(context, activeRoomId, uri) },
                            onSearchDirectoryUsers = vm::searchDirectoryUsers,
                            onInviteUser = { uid -> vm.inviteMemberToRoom(activeRoomId, uid) },
                            onKickMember = { member -> vm.kickMemberFromRoom(activeRoomId, member) },
                            onUpdateRoomInfo = { name, topic -> vm.updateRoomMetadata(activeRoomId, name, topic) },
                            onLeaveRoom = { vm.leaveRoom(activeRoomId) },
                            onOpenDirectChat = vm::openDirectChatWithMember,
                            onLoadOlder = { done -> vm.loadMoreHistory(activeRoomId, done) },
                            e2eeStatus = e2eeStatus,
                            e2eeDebugReport = e2eeDebugReport,
                            onDismissE2eeDebugReport = vm::dismissE2eeDebugReport,
                            onRetryDecryptLocked = { vm.retryDecryptLockedMessages(activeRoomId) },
                            onUnlockE2ee = { key -> vm.unlockE2eeBackup(key) },
                            onScheduleMessage = { text, mentions, scheduledAtMs ->
                                vm.scheduleMessage(activeRoomId, text, mentions, scheduledAtMs)
                            },
                            onCancelScheduledMessage = vm::cancelScheduledMessage,
                            onRescheduleMessage = vm::rescheduleMessage,
                            onSendScheduledNow = vm::sendScheduledMessageNow,
                        )
                    }

                    if (showStickerImportDialog) {
                        StickerPackImportDialog(
                            savedBotToken = telegramBotToken,
                            isBusy = isImportingStickers,
                            onDismiss = { showStickerImportDialog = false },
                            onPreviewTelegramPack = { link, token ->
                                vm.previewTelegramStickerPack(link, token)
                            },
                            onImportTelegram = { link, token ->
                                showStickerImportDialog = false
                                vm.importTelegramStickerPack(link, token)
                            },
                            onImportLocalFiles = { title, uris ->
                                showStickerImportDialog = false
                                vm.importLocalStickerPack(title, uris)
                            },
                        )
                    }

                    val sharePayload = pendingShare
                    if (sharePayload != null) {
                        IncomingShareTargetSheet(
                            sharedText = sharePayload.text,
                            sharedUris = sharePayload.uris,
                            rooms = rooms,
                            resolveMxc = vm::resolveMxc,
                            onSelectRoom = { roomId ->
                                pendingShare = null
                                vm.sendIncomingSharedToRoom(
                                    context = context,
                                    roomId = roomId,
                                    sharedText = sharePayload.text,
                                    sharedUris = sharePayload.uris,
                                )
                            },
                            onDismiss = { pendingShare = null },
                        )
                    }
                }
            }
        }

        val currentCall = activeCall
        if (currentCall != null) {
            VoipCallOverlayScreen(
                call = currentCall,
                isInPipMode = isInPipMode,
                externalMicMuted = isCallMicMuted,
                resolveMxc = vm::resolveMxc,
                onRequestEnterPip = {
                    activity.enterCallPictureInPicture(currentCall, isCallMicMuted)
                },
                onLocalOfferReady = vm::onLocalCallOfferReady,
                onAcceptIncoming = vm::acceptIncomingCall,
                onLocalAnswerReady = vm::onLocalCallAnswerReady,
                onLocalNegotiateAnswerReady = vm::onLocalCallNegotiateAnswerReady,
                onMuteStateChanged = vm::onLocalCallMuteChanged,
                onLocalIceCandidate = vm::onLocalIceCandidate,
                onCallConnected = vm::onCallIceConnected,
                onHangupOrReject = vm::endOrRejectActiveCall,
                onDismissEnded = vm::dismissEndedCall,
            )
        }

        if (appUpdateState is AppUpdateState.Available ||
            appUpdateState is AppUpdateState.Downloading ||
            appUpdateState is AppUpdateState.ReadyToInstall ||
            appUpdateState is AppUpdateState.Error
        ) {
            AppUpdateDialog(
                state = appUpdateState,
                onDownload = vm::downloadAppUpdate,
                onInstall = { path -> vm.installDownloadedUpdate(context, path) },
                onDismiss = vm::dismissAppUpdate,
            )
        }
    }
}
