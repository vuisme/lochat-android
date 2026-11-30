package com.chguard.lochat.android.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PhoneCallback
import androidx.compose.material.icons.automirrored.rounded.PhoneForwarded
import androidx.compose.material.icons.automirrored.rounded.PhoneMissed
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil3.compose.AsyncImage
import com.chguard.lochat.android.data.model.ActiveCallSession
import com.chguard.lochat.android.data.model.CallDirection
import com.chguard.lochat.android.data.model.CallHistoryOutcome
import com.chguard.lochat.android.data.model.CallLifecycleState
import com.chguard.lochat.android.data.model.EncryptedFileInfo
import com.chguard.lochat.android.data.model.MessageContent
import com.chguard.lochat.android.data.model.PresenceState
import com.chguard.lochat.android.data.model.RoomMember
import com.chguard.lochat.android.data.model.RoomSummary
import com.chguard.lochat.android.data.model.TimelineMessage
import com.chguard.lochat.android.data.model.TurnServerConfig
import com.chguard.lochat.android.data.model.UserDeviceSecurityInfo
import com.chguard.lochat.android.data.model.resolvePresenceUi
import com.chguard.lochat.android.ui.theme.LocalLoChatColors
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/**
 * Full-screen real-time Voice Call & Video Call Overlay:
 * - 1-on-1 Encrypted Matrix VoIP (`m.call.invite` / `m.call.answer` / `m.call.candidates` / `m.call.hangup`)
 *   backed by Chromium hardware WebRTC (`RTCPeerConnection` + TURN + Opus/VP8/H264) for 100% SDP parity with LoChat Desktop.
 * - Group Room Conference Calls via Jitsi (`meet.element.io`) embedded directly in-app.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun VoipCallOverlayScreen(
    call: ActiveCallSession,
    isInPipMode: Boolean = false,
    externalMicMuted: Boolean = false,
    resolveMxc: (String?, Int?, Int?) -> String?,
    onRequestEnterPip: () -> Unit = {},
    onLocalOfferReady: (callId: String, roomId: String, sdpOffer: String, streamId: String, isVideo: Boolean) -> Unit,
    onAcceptIncoming: (withVideo: Boolean) -> Unit,
    onLocalAnswerReady: (callId: String, roomId: String, sdpAnswer: String, streamId: String, isVideo: Boolean) -> Unit,
    onLocalNegotiateAnswerReady: (callId: String, roomId: String, sdpAnswer: String, streamId: String, isVideo: Boolean) -> Unit,
    onMuteStateChanged: (callId: String, roomId: String, streamId: String, audioMuted: Boolean, videoMuted: Boolean) -> Unit,
    onLocalIceCandidate: (callId: String, roomId: String, candidate: String, sdpMid: String?, sdpMLineIndex: Int) -> Unit,
    onCallConnected: (callId: String) -> Unit,
    onHangupOrReject: () -> Unit,
    onDismissEnded: () -> Unit,
) {
    val context = LocalContext.current
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    var micMuted by remember(call.callId) { mutableStateOf(externalMicMuted) }
    var cameraEnabled by remember(call.callId) { mutableStateOf(call.isVideo) }
    var speakerOn by remember(call.callId) { mutableStateOf(call.isVideo) }
    var elapsedSec by remember(call.callId) { mutableLongStateOf(0L) }
    var webViewRef by remember(call.callId) { mutableStateOf<WebView?>(null) }
    var pageReady by remember(call.callId) { mutableStateOf(false) }
    var hasRemoteVideo by remember(call.callId) { mutableStateOf(false) }
    var localStreamId by remember(call.callId) { mutableStateOf("") }
    var lastAppliedAnswerRev by remember(call.callId) { mutableIntStateOf(0) }
    var lastAppliedNegotiateRev by remember(call.callId) { mutableIntStateOf(0) }
    var deliveredCandidateCount by remember(call.callId) { mutableIntStateOf(0) }

    val topSafeCutoutInsets = WindowInsets.statusBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    val bottomSafeCutoutInsets = WindowInsets.navigationBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    val safeTopInsetDp = WindowInsets.statusBars
        .union(WindowInsets.displayCutout)
        .asPaddingValues()
        .calculateTopPadding()
        .value
        .toInt()
        .coerceAtLeast(28)

    // Sync mic mute state when toggled from PiP RemoteAction or Ongoing Call Notification
    LaunchedEffect(externalMicMuted, webViewRef, pageReady) {
        if (micMuted != externalMicMuted) {
            micMuted = externalMicMuted
        }
        val wv = webViewRef
        if (wv != null && pageReady) {
            wv.post {
                wv.evaluateJavascript("window.lochatSetAudioMuted && window.lochatSetAudioMuted($externalMicMuted);", null)
            }
            if (localStreamId.isNotBlank()) {
                onMuteStateChanged(call.callId, call.roomId, localStreamId, externalMicMuted, !cameraEnabled)
            }
        }
    }

    // Sync WebView local video preview size when entering/exiting Picture-in-Picture
    LaunchedEffect(isInPipMode, webViewRef, pageReady) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (!pageReady) return@LaunchedEffect
        wv.post {
            wv.evaluateJavascript("window.lochatSetPipMode && window.lochatSetPipMode($isInPipMode);", null)
        }
    }

    BackHandler(enabled = !isInPipMode) {
        if (call.state == CallLifecycleState.OUTGOING_RINGING ||
            call.state == CallLifecycleState.CONNECTING ||
            call.state == CallLifecycleState.CONNECTED
        ) {
            onRequestEnterPip()
        }
    }

    var hasMediaPermissions by remember(call.callId, call.isVideo) {
        val micOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val camOk = !call.isVideo || ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        mutableStateOf(micOk && camOk)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val micGranted = result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val camGranted = !call.isVideo || result[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasMediaPermissions = micGranted && camGranted
    }

    val shouldStartRtc = hasMediaPermissions && (
        call.isGroupJitsi ||
            call.direction == CallDirection.OUTGOING ||
            call.state == CallLifecycleState.CONNECTING ||
            call.state == CallLifecycleState.CONNECTED
        )

    LaunchedEffect(call.callId, call.state, call.isVideo) {
        if (!hasMediaPermissions && call.state != CallLifecycleState.INCOMING_RINGING && call.state != CallLifecycleState.ENDED) {
            val perms = if (call.isVideo) {
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            } else {
                arrayOf(Manifest.permission.RECORD_AUDIO)
            }
            permissionLauncher.launch(perms)
        }
    }

    // Configure Android AudioManager for low-latency VoIP echo cancellation + speaker/earpiece routing
    DisposableEffect(call.callId) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val prevMode = audioManager?.mode ?: AudioManager.MODE_NORMAL
        val prevSpeaker = audioManager?.isSpeakerphoneOn ?: false
        runCatching {
            audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            audioManager?.isSpeakerphoneOn = call.isVideo
        }
        onDispose {
            runCatching {
                webViewRef?.evaluateJavascript("window.lochatCleanup && window.lochatCleanup();", null)
                webViewRef?.destroy()
            }
            runCatching {
                @Suppress("DEPRECATION")
                audioManager?.isSpeakerphoneOn = prevSpeaker
                audioManager?.mode = prevMode
            }
        }
    }

    LaunchedEffect(speakerOn) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        runCatching {
            @Suppress("DEPRECATION")
            audioManager?.isSpeakerphoneOn = speakerOn
        }
    }

    // Incoming In-App Ringtone & Vibration while app is actively visible in foreground
    // (When minimized or locked, `LoChatNotificationManager.CHANNEL_INCOMING_CALLS` handles system ringtone & banner)
    DisposableEffect(call.callId, call.state) {
        var ringtone: Ringtone? = null
        val vibrator = context.getSystemService(Vibrator::class.java)
        val appInFg = (context.applicationContext as? com.chguard.lochat.android.LoChatApp)?.container?.isAppInForeground == true
        val pm = context.getSystemService(android.os.PowerManager::class.java)
        val km = context.getSystemService(android.app.KeyguardManager::class.java)
        val screenUnlocked = pm?.isInteractive != false && km?.isKeyguardLocked != true
        if (call.state == CallLifecycleState.INCOMING_RINGING && appInFg && screenUnlocked) {
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ringtone = RingtoneManager.getRingtone(context, uri)?.apply { play() }
                vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 650L, 550L), 0))
            }
        }
        onDispose {
            runCatching { ringtone?.stop() }
            runCatching { vibrator?.cancel() }
        }
    }

    // Live Call Duration Timer + Auto-Dismiss when ENDED
    LaunchedEffect(call.state, call.connectedAtMs) {
        when (call.state) {
            CallLifecycleState.CONNECTED -> {
                val baseMs = call.connectedAtMs ?: System.currentTimeMillis()
                while (true) {
                    elapsedSec = ((System.currentTimeMillis() - baseMs) / 1000L).coerceAtLeast(0L)
                    delay(1000L)
                }
            }
            CallLifecycleState.ENDED -> {
                delay(1600L)
                onDismissEnded()
            }
            else -> Unit
        }
    }

    // Push remote SDP answer (initial or renegotiated) ONLY after WebView JS bridge is ready
    LaunchedEffect(webViewRef, pageReady, call.answerRevision, call.remoteAnswerSdp) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (!pageReady) return@LaunchedEffect
        val ans = call.remoteAnswerSdp
        if (call.answerRevision > lastAppliedAnswerRev && !ans.isNullOrBlank()) {
            lastAppliedAnswerRev = call.answerRevision
            val escaped = JsonPrimitive(ans).toString()
            wv.post {
                wv.evaluateJavascript("window.lochatApplyAnswer && window.lochatApplyAnswer($escaped);", null)
            }
        }
    }

    // Push remote renegotiation SDP offer (`m.call.negotiate`) when peer adds/upgrades camera feed
    LaunchedEffect(webViewRef, pageReady, call.negotiateOfferRevision, call.remoteNegotiateOfferSdp) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (!pageReady) return@LaunchedEffect
        val negOffer = call.remoteNegotiateOfferSdp
        if (call.negotiateOfferRevision > lastAppliedNegotiateRev && !negOffer.isNullOrBlank()) {
            lastAppliedNegotiateRev = call.negotiateOfferRevision
            val escaped = JsonPrimitive(negOffer).toString()
            wv.post {
                wv.evaluateJavascript("window.lochatHandleNegotiateOffer && window.lochatHandleNegotiateOffer($escaped);", null)
            }
        }
    }

    // Push trickle ICE candidates ONLY after WebView JS bridge is ready
    LaunchedEffect(webViewRef, pageReady, call.remoteCandidates.size) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (!pageReady) return@LaunchedEffect
        if (call.remoteCandidates.size > deliveredCandidateCount) {
            val newOnes = call.remoteCandidates.subList(deliveredCandidateCount, call.remoteCandidates.size)
            deliveredCandidateCount = call.remoteCandidates.size
            wv.post {
                newOnes.forEach { cand ->
                    val candJson = buildJsonObject {
                        put("candidate", JsonPrimitive(cand.candidate))
                        if (cand.sdpMid != null) put("sdpMid", JsonPrimitive(cand.sdpMid))
                        put("sdpMLineIndex", JsonPrimitive(cand.sdpMLineIndex))
                    }.toString()
                    wv.evaluateJavascript("window.lochatAddIce && window.lochatAddIce($candJson);", null)
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0E1824), Color(0xFF142738), Color(0xFF091018))
                )
            ),
    ) {
        // 1. Hardware WebRTC / Group Jitsi Media Stage
        if (shouldStartRtc) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        setBackgroundColor(android.graphics.Color.parseColor("#0E1824"))
                        setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            userAgentString = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onPermissionRequest(request: PermissionRequest?) {
                                request?.grant(request.resources)
                            }

                            override fun getDefaultVideoPoster(): android.graphics.Bitmap {
                                return android.graphics.Bitmap.createBitmap(
                                    1,
                                    1,
                                    android.graphics.Bitmap.Config.ARGB_8888,
                                )
                            }

                            override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
                                if (consoleMessage != null) {
                                    android.util.Log.d(
                                        "LoChatVoIP",
                                        "[JS:${consoleMessage.lineNumber()}] ${consoleMessage.message()}",
                                    )
                                }
                                return true
                            }
                        }
                        webViewClient = WebViewClient()

                        if (call.isGroupJitsi && !call.jitsiUrl.isNullOrBlank()) {
                            loadUrl(call.jitsiUrl)
                        } else {
                            val initialCandsSnapshot = call.remoteCandidates.toList()
                            deliveredCandidateCount = initialCandsSnapshot.size
                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun onBridgeReady() {
                                        mainHandler.post { pageReady = true }
                                    }

                                    @JavascriptInterface
                                    fun onLocalOffer(sdp: String, streamId: String) {
                                        mainHandler.post {
                                            localStreamId = streamId
                                            onLocalOfferReady(call.callId, call.roomId, sdp, streamId, cameraEnabled)
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onLocalAnswer(sdp: String, streamId: String) {
                                        mainHandler.post {
                                            localStreamId = streamId
                                            onLocalAnswerReady(call.callId, call.roomId, sdp, streamId, cameraEnabled)
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onLocalNegotiateAnswer(sdp: String, streamId: String) {
                                        mainHandler.post {
                                            if (streamId.isNotBlank()) localStreamId = streamId
                                            onLocalNegotiateAnswerReady(
                                                call.callId,
                                                call.roomId,
                                                sdp,
                                                streamId.ifBlank { localStreamId },
                                                cameraEnabled,
                                            )
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onIceCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
                                        mainHandler.post {
                                            onLocalIceCandidate(call.callId, call.roomId, candidate, sdpMid, sdpMLineIndex)
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onConnected() {
                                        mainHandler.post { onCallConnected(call.callId) }
                                    }

                                    @JavascriptInterface
                                    fun onRemoteVideoReady() {
                                        mainHandler.post {
                                            hasRemoteVideo = true
                                            onCallConnected(call.callId)
                                        }
                                    }
                                },
                                "LoChatBridge"
                            )
                            val html = buildWebRtcStageHtml(
                                isOutgoing = call.direction == CallDirection.OUTGOING,
                                isVideo = cameraEnabled,
                                safeTopOffsetPx = safeTopInsetDp + 68,
                                remoteOfferSdp = call.remoteOfferSdp,
                                turnServers = call.turnServers,
                                initialCandidates = initialCandsSnapshot.map { c ->
                                    buildJsonObject {
                                        put("candidate", JsonPrimitive(c.candidate))
                                        if (c.sdpMid != null) put("sdpMid", JsonPrimitive(c.sdpMid))
                                        put("sdpMLineIndex", JsonPrimitive(c.sdpMLineIndex))
                                    }
                                },
                            )
                            loadDataWithBaseURL(
                                "https://app.lochat.com/",
                                html,
                                "text/html",
                                "UTF-8",
                                null,
                            )
                        }
                        webViewRef = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Compact Picture-in-Picture (PiP) Overlay when user leaves app during an active call
        if (isInPipMode) {
            val showingLiveVideo = (hasRemoteVideo && !call.remoteVideoMuted) || call.isGroupJitsi
            if (!showingLiveVideo) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LoChatAvatar(
                        title = call.peerName,
                        resolvedAvatarUrl = resolveMxc(call.peerAvatarMxc, 128, 128),
                        size = 48.dp,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = call.peerName,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (call.state == CallLifecycleState.CONNECTED) {
                            formatCallSeconds(elapsedSec)
                        } else {
                            "Đang gọi..."
                        },
                        color = Color(0xFF4ADE80),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            return@Box
        }

        // 2. Group Jitsi Top Exit Bar (Jitsi provides its own inner controls)
        if (call.isGroupJitsi) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .windowInsetsPadding(topSafeCutoutInsets)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = call.roomName,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Cuộc gọi nhóm LỏChat • ${formatCallSeconds(elapsedSec)}",
                        color = Color.White.copy(alpha = 0.78f),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                IconButton(onClick = onRequestEnterPip) {
                    Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = "Thu nhỏ PiP", tint = Color.White)
                }
                Spacer(Modifier.width(4.dp))
                Button(
                    onClick = onHangupOrReject,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE02D3C)),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.CallEnd, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Rời cuộc gọi", color = Color.White)
                }
            }
            return@Box
        }

        // 3. 1-on-1 Voice / Video Caller Identity Header (cutout-safe on Xiaomi notch)
        val canEnterPip = call.state == CallLifecycleState.OUTGOING_RINGING ||
            call.state == CallLifecycleState.CONNECTING ||
            call.state == CallLifecycleState.CONNECTED
        val compactHeader = (hasRemoteVideo && !call.remoteVideoMuted) ||
            (call.isVideo && call.state == CallLifecycleState.CONNECTED && !call.remoteVideoMuted)
        val statusLabel = when (call.state) {
            CallLifecycleState.INCOMING_RINGING ->
                if (call.isVideo) "Cuộc gọi Video đến..." else "Cuộc gọi Thoại đến..."
            CallLifecycleState.OUTGOING_RINGING -> "Đang đổ chuông..."
            CallLifecycleState.CONNECTING -> "Đang kết nối mã hóa E2EE..."
            CallLifecycleState.CONNECTED -> if (call.isVideo && call.remoteVideoMuted) {
                "${formatCallSeconds(elapsedSec)} • Đối phương tắt camera"
            } else {
                formatCallSeconds(elapsedSec)
            }
            CallLifecycleState.ENDED -> call.endReason ?: "Cuộc gọi đã kết thúc"
        }

        if (compactHeader) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.44f))
                    .windowInsetsPadding(topSafeCutoutInsets)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LoChatAvatar(
                    title = call.peerName,
                    resolvedAvatarUrl = resolveMxc(call.peerAvatarMxc, 128, 128),
                    size = 40.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = call.peerName,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "🔒 $statusLabel",
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                if (canEnterPip) {
                    IconButton(onClick = onRequestEnterPip) {
                        Icon(
                            imageVector = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = "Thu nhỏ PiP",
                            tint = Color.White,
                        )
                    }
                }
            }
        } else {
            if (canEnterPip) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(topSafeCutoutInsets)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    IconButton(
                        onClick = onRequestEnterPip,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = "Thu nhỏ PiP",
                            tint = Color.White,
                        )
                    }
                }
            }

            val infinitePulse = rememberInfiniteTransition(label = "call_pulse")
            val pulseScale by infinitePulse.animateFloat(
                initialValue = 1f,
                targetValue = if (call.state == CallLifecycleState.CONNECTED) 1.03f else 1.14f,
                animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
                label = "avatar_pulse",
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(topSafeCutoutInsets)
                    .padding(top = 68.dp, start = 24.dp, end = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(134.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(Color(0xFF2191FF).copy(alpha = 0.18f)),
                    )
                    LoChatAvatar(
                        title = call.peerName,
                        resolvedAvatarUrl = resolveMxc(call.peerAvatarMxc, 256, 256),
                        size = 112.dp,
                    )
                }

                Spacer(Modifier.height(20.dp))

                Text(
                    text = call.peerName,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(8.dp))

                Surface(
                    color = Color.White.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = Color(0xFF4ADE80),
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = statusLabel,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // 4. Bottom Call Controls Dock (cutout-safe)
        Surface(
            color = Color(0xFF101B27).copy(alpha = 0.86f),
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(bottomSafeCutoutInsets)
                .padding(horizontal = 20.dp, vertical = 24.dp),
        ) {
            if (call.state == CallLifecycleState.INCOMING_RINGING) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp, horizontal = 24.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CallControlCircleButton(
                        icon = Icons.Rounded.CallEnd,
                        label = "Từ chối",
                        containerColor = Color(0xFFE02D3C),
                        contentColor = Color.White,
                        sizeDp = 64,
                        onClick = onHangupOrReject,
                    )

                    CallControlCircleButton(
                        icon = Icons.Rounded.Call,
                        label = "Nghe thoại",
                        containerColor = Color(0xFF16A34A),
                        contentColor = Color.White,
                        sizeDp = 64,
                        onClick = {
                            val micOk = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED
                            if (!micOk) {
                                permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                            }
                            cameraEnabled = false
                            speakerOn = false
                            onAcceptIncoming(false)
                        },
                    )

                    if (call.isVideo) {
                        CallControlCircleButton(
                            icon = Icons.Rounded.Videocam,
                            label = "Nghe Video",
                            containerColor = Color(0xFF2191FF),
                            contentColor = Color.White,
                            sizeDp = 64,
                            onClick = {
                                val perms = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                                permissionLauncher.launch(perms)
                                cameraEnabled = true
                                speakerOn = true
                                onAcceptIncoming(true)
                            },
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp, horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CallControlCircleButton(
                        icon = if (micMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        label = if (micMuted) "Đã tắt Mic" else "Mic",
                        containerColor = if (micMuted) Color.White else Color.White.copy(alpha = 0.16f),
                        contentColor = if (micMuted) Color(0xFF0E1824) else Color.White,
                        onClick = {
                            val nextMuted = !micMuted
                            micMuted = nextMuted
                            webViewRef?.evaluateJavascript("window.lochatSetAudioMuted && window.lochatSetAudioMuted($nextMuted);", null)
                            onMuteStateChanged(call.callId, call.roomId, localStreamId, nextMuted, !cameraEnabled)
                        },
                    )

                    CallControlCircleButton(
                        icon = if (speakerOn) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.PhoneInTalk,
                        label = if (speakerOn) "Loa ngoài" else "Loa trong",
                        containerColor = if (speakerOn) Color.White else Color.White.copy(alpha = 0.16f),
                        contentColor = if (speakerOn) Color(0xFF0E1824) else Color.White,
                        onClick = { speakerOn = !speakerOn },
                    )

                    if (call.isVideo || hasRemoteVideo) {
                        CallControlCircleButton(
                            icon = if (cameraEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                            label = if (cameraEnabled) "Camera" else "Tắt Cam",
                            containerColor = if (!cameraEnabled) Color.White else Color.White.copy(alpha = 0.16f),
                            contentColor = if (!cameraEnabled) Color(0xFF0E1824) else Color.White,
                            onClick = {
                                val nextCam = !cameraEnabled
                                cameraEnabled = nextCam
                                webViewRef?.evaluateJavascript(
                                    "window.lochatSetVideoEnabled && window.lochatSetVideoEnabled($nextCam);",
                                    null,
                                )
                                onMuteStateChanged(call.callId, call.roomId, localStreamId, micMuted, !nextCam)
                            },
                        )

                        CallControlCircleButton(
                            icon = Icons.Rounded.Cameraswitch,
                            label = "Đổi Cam",
                            containerColor = Color.White.copy(alpha = 0.16f),
                            contentColor = Color.White,
                            onClick = {
                                webViewRef?.evaluateJavascript("window.lochatSwitchCamera && window.lochatSwitchCamera();", null)
                            },
                        )
                    }

                    CallControlCircleButton(
                        icon = Icons.Rounded.CallEnd,
                        label = "Kết thúc",
                        containerColor = Color(0xFFE02D3C),
                        contentColor = Color.White,
                        sizeDp = 56,
                        onClick = onHangupOrReject,
                    )
                }
            }
        }
    }
}

@Composable
private fun CallControlCircleButton(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    sizeDp: Int = 50,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(
            onClick = onClick,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = containerColor,
                contentColor = contentColor,
            ),
            shape = CircleShape,
            modifier = Modifier.size(sizeDp.dp),
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size((sizeDp * 0.46f).dp))
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

private fun formatCallSeconds(sec: Long): String {
    val m = sec / 60L
    val s = sec % 60L
    return String.format(Locale.US, "%02d:%02d", m, s)
}

private fun buildWebRtcStageHtml(
    isOutgoing: Boolean,
    isVideo: Boolean,
    safeTopOffsetPx: Int,
    remoteOfferSdp: String?,
    turnServers: List<TurnServerConfig>,
    initialCandidates: List<kotlinx.serialization.json.JsonObject>,
): String {
    val iceServersJson = buildJsonArray {
        turnServers.forEach { ts ->
            add(
                buildJsonObject {
                    put("urls", buildJsonArray { ts.urls.forEach { u -> add(JsonPrimitive(u)) } })
                    if (ts.username.isNotBlank()) put("username", JsonPrimitive(ts.username))
                    if (ts.credential.isNotBlank()) put("credential", JsonPrimitive(ts.credential))
                }
            )
        }
    }.toString()
    val offerJson = if (!remoteOfferSdp.isNullOrBlank()) JsonPrimitive(remoteOfferSdp).toString() else "null"
    val initialCandsJson = buildJsonArray { initialCandidates.forEach { add(it) } }.toString()

    return """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover"/>
<style>
  html, body { margin:0; padding:0; width:100%; height:100%; background:#0E1824; overflow:hidden; }
  #remoteCanvas {
    position:fixed; left:0; top:0; width:100vw; height:100vh;
    background:#0E1824; opacity:0; transition:opacity 0.15s ease; z-index:1;
  }
  #remoteVideo {
    position:fixed; left:0; top:0; width:100%; height:100%;
    object-fit:cover; border-radius:12px; border:1px solid rgba(255,255,255,0.03);
    background:transparent; transform:scaleX(1.0001); z-index:2;
  }
  #remoteAudio { display:none; }
  #localVideo {
    position:fixed;
    right:calc(env(safe-area-inset-right, 0px) + 16px);
    top:${safeTopOffsetPx}px;
    width:106px; height:148px;
    object-fit:cover; border-radius:14px; border:2px solid rgba(255,255,255,0.45);
    background:#101820; transform:scaleX(-1); z-index:10;
    transition:all 0.18s ease;
    display:${if (isVideo) "block" else "none"};
  }
  #localVideo.pip {
    right:6px; bottom:6px; top:auto;
    width:38px; height:54px;
    border-radius:8px; border-width:1px;
  }
</style>
</head>
<body>
  <canvas id="remoteCanvas"></canvas>
  <video id="remoteVideo" autoplay muted playsinline></video>
  <audio id="remoteAudio" autoplay playsinline></audio>
  <video id="localVideo" autoplay muted playsinline></video>
  <script>
    let pc = null;
    let localStream = null;
    let facing = "user";
    let remoteDescSet = false;
    let localDescEmitted = false;
    let canvasStarted = false;
    let loggedFirstPaint = false;
    let forceCover = false;
    const remoteVideoStream = new MediaStream();
    const remoteAudioStream = new MediaStream();
    const queuedIce = $initialCandsJson;

    const rv = document.getElementById("remoteVideo");
    const rc = document.getElementById("remoteCanvas");
    const rctx = rc.getContext("2d", { alpha: false });
    const ra = document.getElementById("remoteAudio");
    const lv = document.getElementById("localVideo");

    rc.addEventListener("click", () => { forceCover = !forceCover; });

    function syncCanvasSize() {
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      const w = Math.max(1, Math.floor(window.innerWidth * dpr));
      const h = Math.max(1, Math.floor(window.innerHeight * dpr));
      if (rc.width !== w || rc.height !== h) {
        rc.width = w;
        rc.height = h;
      }
    }
    window.addEventListener("resize", syncCanvasSize);
    syncCanvasSize();

    function renderRemoteFrame() {
      const vw = rv.videoWidth || 0;
      const vh = rv.videoHeight || 0;
      if (vw > 0 && vh > 0 && rv.readyState >= 2) {
        syncCanvasSize();
        const cw = rc.width;
        const ch = rc.height;
        rctx.fillStyle = "#0E1824";
        rctx.fillRect(0, 0, cw, ch);
        const useContain = !forceCover && (vw > vh * 1.15) && (ch > cw);
        const scale = useContain ? Math.min(cw / vw, ch / vh) : Math.max(cw / vw, ch / vh);
        const dw = vw * scale;
        const dh = vh * scale;
        const dx = (cw - dw) * 0.5;
        const dy = (ch - dh) * 0.5;
        try {
          rctx.drawImage(rv, dx, dy, dw, dh);
          if (!loggedFirstPaint) {
            loggedFirstPaint = true;
            rc.style.opacity = "1";
            console.log("remoteCanvas painted first frame " + vw + "x" + vh + " -> " + cw + "x" + ch);
            if (window.LoChatBridge) window.LoChatBridge.onRemoteVideoReady();
          }
        } catch (e) {
          console.warn("drawImage err", e);
        }
      }
      requestAnimationFrame(renderRemoteFrame);
    }

    function ensureCanvasLoop() {
      if (canvasStarted) return;
      canvasStarted = true;
      requestAnimationFrame(renderRemoteFrame);
    }

    rv.onloadeddata = () => {
      console.log("remoteVideo onloadeddata " + rv.videoWidth + "x" + rv.videoHeight);
      ensureCanvasLoop();
      if (rv.videoWidth > 0 && window.LoChatBridge) window.LoChatBridge.onRemoteVideoReady();
    };
    rv.onresize = () => {
      console.log("remoteVideo onresize " + rv.videoWidth + "x" + rv.videoHeight);
      ensureCanvasLoop();
      if (rv.videoWidth > 0 && window.LoChatBridge) window.LoChatBridge.onRemoteVideoReady();
    };
    rv.onplaying = () => {
      console.log("remoteVideo onplaying");
      ensureCanvasLoop();
      if (window.LoChatBridge) window.LoChatBridge.onRemoteVideoReady();
    };

    function waitIceBrief(timeoutMs) {
      if (!pc || pc.iceGatheringState === "complete") return Promise.resolve();
      return new Promise((resolve) => {
        let done = false;
        const finish = () => {
          if (done) return;
          done = true;
          pc.removeEventListener("icegatheringstatechange", check);
          resolve();
        };
        const check = () => {
          if (pc.iceGatheringState === "complete") finish();
        };
        pc.addEventListener("icegatheringstatechange", check);
        setTimeout(finish, timeoutMs);
      });
    }

    async function flushQueuedIce() {
      if (!pc || !remoteDescSet) return;
      while (queuedIce.length > 0) {
        const c = queuedIce.shift();
        try { await pc.addIceCandidate(new RTCIceCandidate(c)); } catch (e) {
          console.warn("addIceCandidate err", e);
        }
      }
    }

    window.lochatAddIce = async function(candObj) {
      if (!pc || !remoteDescSet) {
        queuedIce.push(candObj);
        return;
      }
      try { await pc.addIceCandidate(new RTCIceCandidate(candObj)); } catch (e) {
        console.warn("addIceCandidate live err", e);
      }
    };

    window.lochatApplyAnswer = async function(sdp) {
      if (!pc) return;
      try {
        console.log("Applying remote answer SDP");
        await pc.setRemoteDescription(new RTCSessionDescription({ type: "answer", sdp: sdp }));
        remoteDescSet = true;
        await flushQueuedIce();
        rv.play().catch(() => {});
        ra.play().catch(() => {});
      } catch (e) {
        console.error("setRemoteDescription(answer) err", e);
      }
    };

    window.lochatHandleNegotiateOffer = async function(sdp) {
      if (!pc) return;
      try {
        console.log("Handling incoming m.call.negotiate offer");
        await pc.setRemoteDescription(new RTCSessionDescription({ type: "offer", sdp: sdp }));
        remoteDescSet = true;
        await flushQueuedIce();
        const ans = await pc.createAnswer();
        await pc.setLocalDescription(ans);
        await waitIceBrief(220);
        const finalSdp = (pc.localDescription && pc.localDescription.sdp) ? pc.localDescription.sdp : ans.sdp;
        const sid = localStream ? localStream.id : "";
        if (window.LoChatBridge) window.LoChatBridge.onLocalNegotiateAnswer(finalSdp, sid);
        rv.play().catch(() => {});
        ra.play().catch(() => {});
      } catch (e) {
        console.error("handleNegotiateOffer err", e);
      }
    };

    window.lochatSetAudioMuted = function(muted) {
      if (!localStream) return;
      localStream.getAudioTracks().forEach(t => { t.enabled = !muted; });
    };

    window.lochatSetVideoEnabled = function(enabled) {
      if (!localStream) return;
      localStream.getVideoTracks().forEach(t => { t.enabled = enabled; });
      lv.style.display = enabled ? "block" : "none";
    };

    window.lochatSetPipMode = function(inPip) {
      if (inPip) {
        lv.classList.add("pip");
      } else {
        lv.classList.remove("pip");
      }
      syncCanvasSize();
    };

    window.lochatSwitchCamera = async function() {
      if (!localStream) return;
      facing = (facing === "user") ? "environment" : "user";
      try {
        const nextStream = await navigator.mediaDevices.getUserMedia({
          audio: false,
          video: { facingMode: { ideal: facing }, width: { ideal: 1280 }, height: { ideal: 720 } }
        });
        const newVideoTrack = nextStream.getVideoTracks()[0];
        if (newVideoTrack && pc) {
          const sender = pc.getSenders().find(s => s.track && s.track.kind === "video");
          if (sender) await sender.replaceTrack(newVideoTrack);
          localStream.getVideoTracks().forEach(old => { old.stop(); localStream.removeTrack(old); });
          localStream.addTrack(newVideoTrack);
          lv.srcObject = localStream;
          lv.style.transform = (facing === "user") ? "scaleX(-1)" : "none";
        }
      } catch (e) {
        console.warn("switchCamera err", e);
      }
    };

    window.lochatCleanup = function() {
      try {
        if (localStream) localStream.getTracks().forEach(t => t.stop());
        if (pc) pc.close();
      } catch (e) {}
    };

    if (window.LoChatBridge && window.LoChatBridge.onBridgeReady) {
      window.LoChatBridge.onBridgeReady();
    }

    (async function start() {
      pc = new RTCPeerConnection({
        iceServers: $iceServersJson,
        bundlePolicy: "max-bundle",
        iceCandidatePoolSize: 4
      });

      pc.onicecandidate = (ev) => {
        if (ev.candidate && ev.candidate.candidate && localDescEmitted && window.LoChatBridge) {
          window.LoChatBridge.onIceCandidate(
            ev.candidate.candidate,
            ev.candidate.sdpMid || "",
            ev.candidate.sdpMLineIndex || 0
          );
        }
      };

      pc.ontrack = (ev) => {
        console.log("pc.ontrack kind=" + ev.track.kind + " muted=" + ev.track.muted + " streams=" + (ev.streams ? ev.streams.length : 0));
        if (ev.track.kind === "video") {
          remoteVideoStream.getVideoTracks().forEach(old => {
            if (old.id !== ev.track.id) remoteVideoStream.removeTrack(old);
          });
          if (!remoteVideoStream.getTracks().some(t => t.id === ev.track.id)) {
            remoteVideoStream.addTrack(ev.track);
          }
          const updateFit = () => {
            const vw = rv.videoWidth || 0;
            const vh = rv.videoHeight || 0;
            if (vw > 0 && vh > 0) {
              rv.style.objectFit = (!forceCover && vw > vh * 1.15 && window.innerHeight > window.innerWidth) ? "contain" : "cover";
            }
          };
          rv.addEventListener("resize", updateFit);
          rv.addEventListener("click", () => { forceCover = !forceCover; updateFit(); });
          const bindRemoteVideo = () => {
            if (rv.srcObject !== remoteVideoStream) {
              rv.srcObject = remoteVideoStream;
            }
            rv.muted = true;
            if (rv.paused) {
              rv.play().catch(err => console.warn("rv.play err", err));
            }
            ensureCanvasLoop();
            if (!ev.track.muted && window.LoChatBridge) {
              window.LoChatBridge.onRemoteVideoReady();
            }
          };
          bindRemoteVideo();
          ev.track.onunmute = () => {
            console.log("remote video track onunmute!");
            rv.muted = true;
            if (rv.paused) {
              rv.play().catch(err => console.warn("rv.play unmute err", err));
            }
            ensureCanvasLoop();
            if (window.LoChatBridge) window.LoChatBridge.onRemoteVideoReady();
          };
        } else if (ev.track.kind === "audio") {
          remoteAudioStream.getAudioTracks().forEach(old => {
            if (old.id !== ev.track.id) remoteAudioStream.removeTrack(old);
          });
          if (!remoteAudioStream.getTracks().some(t => t.id === ev.track.id)) {
            remoteAudioStream.addTrack(ev.track);
          }
          const bindRemoteAudio = () => {
            if (ra.srcObject !== remoteAudioStream) {
              ra.srcObject = remoteAudioStream;
            }
            ra.play().catch(err => console.warn("ra.play err", err));
          };
          bindRemoteAudio();
          ev.track.onunmute = bindRemoteAudio;
        }
      };

      const checkConnected = () => {
        const ice = pc.iceConnectionState;
        const conn = pc.connectionState;
        console.log("state ice=" + ice + " conn=" + conn);
        if (ice === "connected" || ice === "completed" || conn === "connected") {
          rv.play().catch(() => {});
          ra.play().catch(() => {});
          if (window.LoChatBridge) window.LoChatBridge.onConnected();
        }
      };
      pc.oniceconnectionstatechange = checkConnected;
      pc.onconnectionstatechange = checkConnected;

      try {
        localStream = await navigator.mediaDevices.getUserMedia({
          audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
          video: $isVideo ? { facingMode: "user", width: { ideal: 1280 }, height: { ideal: 720 } } : false
        });
      } catch (err) {
        console.warn("getUserMedia primary err, falling back to audio", err);
        try {
          localStream = await navigator.mediaDevices.getUserMedia({ audio: true, video: false });
        } catch (err2) {
          localStream = new MediaStream();
        }
      }

      if ($isOutgoing) {
        localStream.getTracks().forEach(track => pc.addTrack(track, localStream));
        if ($isVideo && localStream.getVideoTracks().length > 0) {
          lv.srcObject = localStream;
        }
        const offer = await pc.createOffer({
          offerToReceiveAudio: true,
          offerToReceiveVideo: true
        });
        await pc.setLocalDescription(offer);
        await waitIceBrief(350);
        localDescEmitted = true;
        const finalOfferSdp = (pc.localDescription && pc.localDescription.sdp) ? pc.localDescription.sdp : offer.sdp;
        if (window.LoChatBridge) window.LoChatBridge.onLocalOffer(finalOfferSdp, localStream.id);
      } else {
        const remoteOffer = $offerJson;
        if (remoteOffer) {
          // Set remote offer FIRST so Unified Plan transceivers bind cleanly in matching m-line order!
          await pc.setRemoteDescription(new RTCSessionDescription({ type: "offer", sdp: remoteOffer }));
          remoteDescSet = true;
          localStream.getTracks().forEach(track => pc.addTrack(track, localStream));
          if ($isVideo && localStream.getVideoTracks().length > 0) {
            lv.srcObject = localStream;
          }
          await flushQueuedIce();
          const answer = await pc.createAnswer();
          await pc.setLocalDescription(answer);
          await waitIceBrief(350);
          localDescEmitted = true;
          const finalAnswerSdp = (pc.localDescription && pc.localDescription.sdp) ? pc.localDescription.sdp : answer.sdp;
          if (window.LoChatBridge) window.LoChatBridge.onLocalAnswer(finalAnswerSdp, localStream.id);
          rv.play().catch(() => {});
          ra.play().catch(() => {});
        }
      }
    })();
  </script>
</body>
</html>
    """.trimIndent()
}

/**
 * Call History Event Card rendered inside `ChatRoomScreen` timeline (`MessageContent.CallEvent`).
 */
@Composable
fun CallEventTimelineCard(
    callEvent: MessageContent.CallEvent,
    isOutgoing: Boolean,
    onCallBack: (isVideo: Boolean) -> Unit,
) {
    val isMissedOrDeclined = callEvent.outcome == CallHistoryOutcome.MISSED ||
        callEvent.outcome == CallHistoryOutcome.DECLINED
    val icon = when {
        callEvent.isVideo -> Icons.Rounded.Videocam
        isMissedOrDeclined && !isOutgoing -> Icons.AutoMirrored.Rounded.PhoneMissed
        isOutgoing -> Icons.AutoMirrored.Rounded.PhoneForwarded
        else -> Icons.AutoMirrored.Rounded.PhoneCallback
    }
    val statusText = when (callEvent.outcome) {
        CallHistoryOutcome.RINGING -> "Đang đổ chuông..."
        CallHistoryOutcome.COMPLETED -> if (callEvent.durationSeconds > 0) {
            "Đã kết thúc • ${formatCallSeconds(callEvent.durationSeconds.toLong())}"
        } else {
            "Cuộc gọi hoàn tất"
        }
        CallHistoryOutcome.DECLINED -> "Cuộc gọi bị từ chối"
        CallHistoryOutcome.MISSED -> if (isOutgoing) "Không trả lời" else "Cuộc gọi nhỡ"
        CallHistoryOutcome.ANSWERED_ELSEWHERE -> "Đã nghe trên thiết bị khác"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            color = if (isMissedOrDeclined && !isOutgoing) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
            shape = CircleShape,
            modifier = Modifier.size(40.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isMissedOrDeclined && !isOutgoing) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (callEvent.isVideo) "Cuộc gọi Video" else "Cuộc gọi Thoại",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = if (isMissedOrDeclined && !isOutgoing) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        OutlinedButton(
            onClick = { onCallBack(callEvent.isVideo) },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.height(32.dp),
        ) {
            Text("Gọi lại", style = MaterialTheme.typography.labelMedium)
        }
    }
}

/**
 * Full-Screen Native Member Info Page (`mx_UserInfo` parity + native mobile UX):
 * - Hero Avatar (tap to zoom), Display Name, Role Badge, Custom `@username` (primary) + Original Matrix ID (secondary)
 * - 4 Native Hero Actions: Nhắn tin | Gọi thoại | Gọi video | Nhắc tên (@)
 * - 3 Content Tabs: Nhóm chung | Ảnh & Tệp đã gửi | Thiết bị & Mã hóa E2EE
 * - Room Moderation & Privacy: Đổi vai trò (Admin/Mod/Member), Chặn người dùng, Mời ra (Kick), Cấm khỏi nhóm (Ban)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeMemberInfoScreen(
    member: RoomMember,
    isSelf: Boolean,
    isDirectRoom: Boolean,
    isRoomEncrypted: Boolean = false,
    myPowerLevel: Int,
    isIgnored: Boolean,
    sharedRooms: List<RoomSummary>,
    roomMessages: List<TimelineMessage>,
    resolveMxc: (String?, Int?, Int?) -> String?,
    resolveMedia: (String?, Int?, Int?, EncryptedFileInfo?, String?) -> String?,
    onFetchCustomUsername: suspend (String) -> String,
    onFetchMemberDevices: suspend (String) -> List<UserDeviceSecurityInfo>,
    onPreviewImageUrl: (String, String) -> Unit,
    onOpenRoom: (String) -> Unit,
    onMessageMember: () -> Unit,
    onVoiceCallMember: () -> Unit,
    onVideoCallMember: () -> Unit,
    onMentionMember: () -> Unit,
    onChangeRole: (Int) -> Unit,
    onToggleIgnore: () -> Unit,
    onKickMember: () -> Unit,
    onBanMember: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var liveCustomUsername by remember(member.userId, member.customUsername) {
        mutableStateOf(member.customUsername)
    }
    var devices by remember(member.userId) { mutableStateOf<List<UserDeviceSecurityInfo>>(emptyList()) }
    var loadingDevices by remember(member.userId) { mutableStateOf(true) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showQrDialog by remember { mutableStateOf(false) }
    var confirmKick by remember { mutableStateOf(false) }
    var confirmBan by remember { mutableStateOf(false) }

    LaunchedEffect(member.userId) {
        if (liveCustomUsername.isBlank()) {
            val fetched = onFetchCustomUsername(member.userId)
            if (fetched.isNotBlank()) liveCustomUsername = fetched
        }
    }

    LaunchedEffect(member.userId) {
        loadingDevices = true
        devices = onFetchMemberDevices(member.userId)
        loadingDevices = false
    }

    val effectiveCustomHandle = if (liveCustomUsername.isNotBlank()) {
        "@${liveCustomUsername.removePrefix("@")}"
    } else {
        ""
    }
    val permalink = "https://app.lochat.com/#/user/${member.userId}"
    val avatarPreview = resolveMxc(member.avatarMxc, 320, 320)
    val avatarFull = resolveMxc(member.avatarMxc, null, null) ?: avatarPreview
    val canModerate = !isSelf && !isDirectRoom && myPowerLevel >= 50 && myPowerLevel > member.powerLevel
    val canChangeRole = !isSelf && !isDirectRoom && myPowerLevel >= 100

    val memberMediaMessages = remember(roomMessages, member.userId) {
        roomMessages.asReversed().filter { msg ->
            msg.senderId == member.userId && (
                msg.content is MessageContent.Image ||
                    msg.content is MessageContent.Video ||
                    msg.content is MessageContent.FileAttachment ||
                    msg.content is MessageContent.Gallery
                )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    windowInsets = WindowInsets.statusBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Đóng")
                        }
                    },
                    title = {
                        Text("Thông tin thành viên", style = MaterialTheme.typography.titleLarge)
                    },
                    actions = {
                        IconButton(onClick = { showQrDialog = true }) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = "Mã QR")
                        }
                        IconButton(
                            onClick = {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "${member.displayName} trên LỏChat: $permalink")
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Chia sẻ thành viên"))
                            }
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Chia sẻ")
                        }
                    },
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Hero Card
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        var presenceNowMs by remember(member.userId) { mutableLongStateOf(System.currentTimeMillis()) }
                        LaunchedEffect(member.userId, isSelf) {
                            presenceNowMs = System.currentTimeMillis()
                            if (!isSelf) {
                                while (true) {
                                    delay(30_000L)
                                    presenceNowMs = System.currentTimeMillis()
                                }
                            }
                        }
                        val memberPresenceUi = if (!isSelf) {
                            resolvePresenceUi(
                                serverPresence = member.presence,
                                serverLastActiveAgoMs = member.lastActiveAgoMs,
                                serverUpdatedAtMs = member.presenceUpdatedAtMs,
                                lastActivityMs = member.lastActivityMs,
                                nowMs = presenceNowMs,
                            )
                        } else {
                            null
                        }

                        LoChatAvatar(
                            title = member.displayName,
                            resolvedAvatarUrl = avatarPreview,
                            size = 104.dp,
                            showOnlineIndicator = memberPresenceUi?.isOnline == true,
                            modifier = if (!avatarFull.isNullOrBlank()) {
                                Modifier.clickable { onPreviewImageUrl(avatarFull, member.displayName) }
                            } else {
                                Modifier
                            },
                        )

                        Spacer(Modifier.height(12.dp))

                        val isUserVerified = !loadingDevices && devices.isNotEmpty() && devices.all { it.isVerified }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = if (isSelf) "${member.displayName} (Bạn)" else member.displayName,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                            if (isUserVerified) {
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Rounded.VerifiedUser,
                                    contentDescription = "Đã xác minh",
                                    tint = Color(0xFF16A34A),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            if (member.powerLevel >= 50) {
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(
                                        text = if (member.powerLevel >= 100) "Quản trị viên" else "Điều phối viên",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }

                        if (!isSelf && memberPresenceUi != null && memberPresenceUi.statusText.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = memberPresenceUi.statusText,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (memberPresenceUi.isOnline) {
                                    LocalLoChatColors.current.onlineBadge
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        // 4 Native Action Buttons (Nhắn tin | Gọi thoại | Gọi video | Nhắc tên)
                        if (!isSelf) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                ProfileHeroActionButton(
                                    icon = Icons.Rounded.ChatBubbleOutline,
                                    label = "Nhắn tin",
                                    onClick = onMessageMember,
                                )
                                ProfileHeroActionButton(
                                    icon = Icons.Rounded.Call,
                                    label = "Gọi thoại",
                                    onClick = onVoiceCallMember,
                                )
                                ProfileHeroActionButton(
                                    icon = Icons.Rounded.Videocam,
                                    label = "Gọi Video",
                                    onClick = onVideoCallMember,
                                )
                                if (!isDirectRoom) {
                                    ProfileHeroActionButton(
                                        icon = Icons.Rounded.AlternateEmail,
                                        label = "Nhắc tên",
                                        onClick = onMentionMember,
                                    )
                                } else {
                                    ProfileHeroActionButton(
                                        icon = Icons.Rounded.QrCode2,
                                        label = "Mã QR",
                                        onClick = { showQrDialog = true },
                                    )
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }

                        // Primary Custom ID Card
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = effectiveCustomHandle.isNotBlank()) {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("Custom ID", effectiveCustomHandle))
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "ID người dùng (Ưu tiên)",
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

                        // Supplementary Original Matrix ID Card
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
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "ID gốc bổ sung",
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
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Tabs: Nhóm chung | Đã gửi trong phòng | Thiết bị E2EE
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ScrollableTabRow(
                            selectedTabIndex = selectedTab,
                            edgePadding = 16.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Tab(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                text = { Text("Nhóm chung (${sharedRooms.size})", maxLines = 1) },
                            )
                            Tab(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                text = { Text("Ảnh & Tệp (${memberMediaMessages.size})", maxLines = 1) },
                            )
                            Tab(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                text = { Text("Bảo mật (${devices.size})", maxLines = 1) },
                            )
                        }

                        when (selectedTab) {
                            0 -> {
                                if (sharedRooms.isEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(150.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "Chưa có nhóm trò chuyện chung nào",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                } else {
                                    LazyColumn(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 140.dp, max = 280.dp),
                                        contentPadding = PaddingValues(vertical = 6.dp),
                                    ) {
                                        items(sharedRooms, key = { it.roomId }) { grp ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { onOpenRoom(grp.roomId) }
                                                    .padding(horizontal = 18.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                LoChatAvatar(
                                                    title = grp.name,
                                                    resolvedAvatarUrl = resolveMxc(grp.avatarMxc, 96, 96),
                                                    size = 42.dp,
                                                )
                                                Spacer(Modifier.width(12.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = grp.name,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        text = "${grp.memberCount} thành viên",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.Rounded.Groups,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            1 -> {
                                if (memberMediaMessages.isEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(150.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "Thành viên chưa gửi ảnh/tệp nào trong phòng này",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                } else {
                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(3),
                                        contentPadding = PaddingValues(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 150.dp, max = 280.dp),
                                    ) {
                                        items(memberMediaMessages, key = { it.eventId }) { m ->
                                            val previewUrl: String? = when (val c = m.content) {
                                                is MessageContent.Image ->
                                                    resolveMedia(c.mxcUrl, 600, 600, c.encryptedFile, c.mimeType)
                                                is MessageContent.Video ->
                                                    resolveMedia(c.thumbnailMxcUrl, 500, 500, c.thumbnailEncryptedFile, c.thumbnailMimeType)
                                                is MessageContent.Gallery -> {
                                                    val first = c.items.firstOrNull()
                                                    first?.let { resolveMedia(it.mxcUrl, 500, 500, it.encryptedFile, it.mimeType) }
                                                }
                                                else -> null
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1f)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                                    .clickable {
                                                        if (!previewUrl.isNullOrBlank()) {
                                                            onPreviewImageUrl(previewUrl, member.displayName)
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (!previewUrl.isNullOrBlank()) {
                                                    AsyncImage(
                                                        model = previewUrl,
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        filterQuality = FilterQuality.High,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                } else if (m.content is MessageContent.FileAttachment) {
                                                    Column(
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        modifier = Modifier.padding(6.dp),
                                                    ) {
                                                        Icon(Icons.Rounded.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                                        Text(
                                                            text = m.content.fileName,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                            textAlign = TextAlign.Center,
                                                        )
                                                    }
                                                }
                                                if (m.content is MessageContent.Video) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.PlayArrow,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier
                                                            .size(28.dp)
                                                            .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                                                            .padding(4.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            2 -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = if (isRoomEncrypted) Icons.Rounded.VerifiedUser else Icons.Rounded.Shield,
                                            contentDescription = null,
                                            tint = if (isRoomEncrypted) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = if (isRoomEncrypted) {
                                                "Cuộc trò chuyện được mã hóa đầu cuối"
                                            } else {
                                                "Cuộc trò chuyện chưa bật mã hóa đầu cuối"
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    if (loadingDevices) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 18.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                        }
                                    } else if (devices.isEmpty()) {
                                        Text(
                                            text = "Chưa có thiết bị bảo mật nào được đăng ký.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    } else {
                                        devices.forEach { dev ->
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Icon(
                                                        imageVector = if (dev.isVerified) Icons.Rounded.VerifiedUser else Icons.Rounded.Shield,
                                                        contentDescription = if (dev.isVerified) "Đã xác minh" else "Chưa xác minh",
                                                        tint = if (dev.isVerified) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                    Spacer(Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = dev.displayName.ifBlank { dev.deviceId },
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        Text(
                                                            text = if (dev.isVerified) "Đã xác minh" else "Chưa xác minh",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (dev.isVerified) {
                                                                Color(0xFF16A34A)
                                                            } else {
                                                                MaterialTheme.colorScheme.onSurfaceVariant
                                                            },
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

                // Administration & Privacy Section
                if (!isSelf) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Quản trị & Quyền riêng tư",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )

                            if (canChangeRole) {
                                Text(
                                    text = "Vai trò trong nhóm:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = member.powerLevel < 50,
                                        onClick = { onChangeRole(0) },
                                        label = { Text("Thành viên") },
                                    )
                                    FilterChip(
                                        selected = member.powerLevel in 50..99,
                                        onClick = { onChangeRole(50) },
                                        label = { Text("Điều phối") },
                                    )
                                    FilterChip(
                                        selected = member.powerLevel >= 100,
                                        onClick = { onChangeRole(100) },
                                        label = { Text("Quản trị") },
                                    )
                                }
                            }

                            OutlinedButton(
                                onClick = onToggleIgnore,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (isIgnored) "Bỏ chặn người dùng này" else "Chặn tin nhắn & cuộc gọi")
                            }

                            if (canModerate) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = { confirmKick = true },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            Icons.Rounded.PersonRemove,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Mời ra", color = MaterialTheme.colorScheme.error)
                                    }

                                    Button(
                                        onClick = { confirmBan = true },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(Icons.Rounded.Gavel, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Cấm vĩnh viễn")
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(28.dp))
            }
        }
    }

    if (showQrDialog) {
        val qrBitmap = remember(permalink) { generateQrBitmap(permalink, 560) }
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            title = { Text(member.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (qrBitmap != null) {
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.size(210.dp),
                        ) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = "QR thành viên",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(12.dp),
                            )
                        }
                    }
                    if (effectiveCustomHandle.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = effectiveCustomHandle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQrDialog = false }) { Text("Đóng") }
            },
        )
    }

    if (confirmKick) {
        AlertDialog(
            onDismissRequest = { confirmKick = false },
            title = { Text("Mời thành viên ra khỏi nhóm?") },
            text = { Text("Bạn muốn xóa ${member.displayName} khỏi cuộc trò chuyện này?") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmKick = false
                        onKickMember()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Xác nhận") }
            },
            dismissButton = {
                TextButton(onClick = { confirmKick = false }) { Text("Hủy") }
            },
        )
    }

    if (confirmBan) {
        AlertDialog(
            onDismissRequest = { confirmBan = false },
            title = { Text("Cấm khỏi nhóm?") },
            text = { Text("${member.displayName} sẽ bị xóa và không thể tham gia lại nhóm này.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmBan = false
                        onBanMember()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Cấm ngay") }
            },
            dismissButton = {
                TextButton(onClick = { confirmBan = false }) { Text("Hủy") }
            },
        )
    }
}

@Composable
private fun ProfileHeroActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
            shape = CircleShape,
            modifier = Modifier.size(48.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
