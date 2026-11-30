package com.chguard.lochat.android

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.chguard.lochat.android.data.SecureSessionStore
import com.chguard.lochat.android.data.StickerStoreManager
import com.chguard.lochat.android.data.crypto.MatrixCryptoEngine
import com.chguard.lochat.android.data.model.AppSettings
import com.chguard.lochat.android.data.model.CallLifecycleState
import com.chguard.lochat.android.data.model.EncryptedFileInfo
import com.chguard.lochat.android.data.model.PlatformProfile
import com.chguard.lochat.android.data.network.LoChatAuthClient
import com.chguard.lochat.android.data.network.MatrixClientEngine
import com.chguard.lochat.android.data.network.PlatformHeaderInterceptor
import com.chguard.lochat.android.data.network.PlatformSessionController
import com.chguard.lochat.android.notifications.LoChatNotificationManager
import com.chguard.lochat.android.service.AppUpdateManager
import com.chguard.lochat.android.service.LoChatCallService
import com.chguard.lochat.android.service.LoChatSyncService
import com.chguard.lochat.android.service.LoChatTelecomHelper
import com.chguard.lochat.android.service.ScheduledMessageManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody

class AppContainer(private val appContext: Application) {
    private val containerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val keepAliveMutex = Mutex()

    val sessionStore = SecureSessionStore(appContext)
    val cryptoEngine = MatrixCryptoEngine()
    val platformController = PlatformSessionController()
    val notificationManager = LoChatNotificationManager(appContext)
    private val platformInterceptor = PlatformHeaderInterceptor(platformController)

    @Volatile
    var notificationsEnabled: Boolean = true

    @Volatile
    var cachedAppSettings: AppSettings = AppSettings()

    @Volatile
    var mutedRoomIds: Set<String> = emptySet()

    @Volatile
    var isAppInForeground: Boolean = false
        private set

    private val _isCallMicMuted = MutableStateFlow(false)
    val isCallMicMuted: StateFlow<Boolean> = _isCallMicMuted.asStateFlow()

    private val sharedConnectionPool = ConnectionPool(6, 3, TimeUnit.MINUTES)

    val apiHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(sharedConnectionPool)
        .addInterceptor(platformInterceptor)
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    // 20s HTTP/2 & TCP pingInterval prevents NAT / Samsung One UI Doze from silently dropping idle /sync sockets
    val syncHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(platformInterceptor)
        .retryOnConnectionFailure(true)
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()

    val authClient = LoChatAuthClient(
        httpClient = apiHttpClient,
        platformController = platformController,
    )

    fun isDeviceScreenLockedOrOff(): Boolean {
        val pm = appContext.getSystemService(android.os.PowerManager::class.java)
        val km = appContext.getSystemService(android.app.KeyguardManager::class.java)
        return pm?.isInteractive == false || km?.isKeyguardLocked == true
    }

    val matrixEngine = MatrixClientEngine(
        httpClient = apiHttpClient,
        syncHttpClient = syncHttpClient,
        cryptoEngine = cryptoEngine,
        sessionStore = sessionStore,
    ).apply {
        shouldSuppressForegroundRoomAlert = {
            isAppInForeground && !isDeviceScreenLockedOrOff()
        }
        onIncomingAlert = { alert ->
            if (notificationsEnabled && !mutedRoomIds.contains(alert.roomId)) {
                notificationManager.showIncomingMessageNotification(alert)
            }
        }
        onMissedCallAlert = { peerName, roomId, isVideo, ts ->
            if (notificationsEnabled && !mutedRoomIds.contains(roomId)) {
                notificationManager.showMissedCallNotification(peerName, roomId, isVideo, ts)
            }
        }
        onRoomMarkedRead = { roomId ->
            notificationManager.clearRoomNotification(roomId)
        }
    }

    val stickerStore = StickerStoreManager(
        context = appContext,
        httpClient = apiHttpClient,
        sessionStore = sessionStore,
    )

    val scheduledMessageManager = ScheduledMessageManager(
        appContext = appContext,
        sessionStore = sessionStore,
        platformController = platformController,
        matrixEngine = matrixEngine,
    )

    val appUpdateManager = AppUpdateManager(
        appContext = appContext,
    )

    init {
        LoChatTelecomHelper.ensurePhoneAccountRegistered(appContext)
        registerNetworkAndScreenWatchdogs()
        containerScope.launch {
            matrixEngine.activeCall.collect { call ->
                if (call != null && call.peerAvatarMxc.isNotBlank()) {
                    prefetchCallerAvatarForIsland(call)
                }
                syncCallSystemUi(call)
            }
        }
        containerScope.launch(Dispatchers.Default) {
            matrixEngine.timelines.collect { timelines ->
                if (scheduledMessageManager.scheduledMessages.value.isNotEmpty() && timelines.isNotEmpty()) {
                    scheduledMessageManager.reconcileWithTimelines(timelines)
                }
            }
        }
        // Automatically boot background sync & re-arm scheduled messages if process was started cleanly or by alarm/boot
        containerScope.launch(Dispatchers.IO) {
            val saved = sessionStore.loadSession()
            val settings = sessionStore.loadAppSettings()
            cachedAppSettings = settings
            notificationsEnabled = settings.notificationsEnabled
            mutedRoomIds = sessionStore.loadMutedRooms()
            scheduledMessageManager.initialize()
            if (saved != null && settings.backgroundSyncEnabled) {
                LoChatSyncService.start(appContext, settings)
            }
        }
    }

    private fun registerNetworkAndScreenWatchdogs() {
        runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        containerScope.launch(Dispatchers.IO) {
                            ensureBackgroundSyncAlive(pokeSocket = true)
                            scheduledMessageManager.dispatchDueMessages()
                        }
                    }

                    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                        if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                            val idleMs = System.currentTimeMillis() - matrixEngine.lastSyncSuccessMs
                            if (!matrixEngine.isSyncLoopActive() || idleMs > 32_000L) {
                                containerScope.launch(Dispatchers.IO) {
                                    ensureBackgroundSyncAlive(pokeSocket = true)
                                }
                            }
                        }
                    }
                }
            )
        }

        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            val screenReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    val idleMs = System.currentTimeMillis() - matrixEngine.lastSyncSuccessMs
                    if (!matrixEngine.isSyncLoopActive() || idleMs > 28_000L) {
                        containerScope.launch(Dispatchers.IO) {
                            ensureBackgroundSyncAlive(pokeSocket = true)
                        }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                appContext.registerReceiver(screenReceiver, filter)
            }
        }
    }

    /**
     * Ensures LỏChat's Matrix `/sync` engine is alive and responsive even when the Activity was swiped away,
     * the device rebooted, or Samsung One UI temporarily froze the process in Doze.
     */
    suspend fun ensureBackgroundSyncAlive(pokeSocket: Boolean = false) = keepAliveMutex.withLock {
        val settings = sessionStore.loadAppSettings()
        cachedAppSettings = settings
        notificationsEnabled = settings.notificationsEnabled
        val muted = sessionStore.loadMutedRooms()
        mutedRoomIds = muted
        if (!settings.backgroundSyncEnabled) return@withLock

        val savedSession = sessionStore.loadSession() ?: return@withLock
        val profile = PlatformProfile.fromConcreteWire(savedSession.platformProfile)
        platformController.lockEffectiveProfile(profile)

        if (!matrixEngine.isSyncLoopActive()) {
            // 1. Catch up any missed incremental messages & VoIP invites since last batch first (fires notifications!)
            matrixEngine.runSilentIncrementalSyncOnce(savedSession)
            // 2. Keep persistent /sync loop running in Application container for real-time delivery
            matrixEngine.startWithSession(savedSession)
        } else {
            val idleMs = System.currentTimeMillis() - matrixEngine.lastSyncSuccessMs
            if (pokeSocket || idleMs > 35_000L) {
                matrixEngine.pokeSyncReconnect()
            }
        }
    }

    private fun prefetchCallerAvatarForIsland(call: com.chguard.lochat.android.data.model.ActiveCallSession) {
        val peerKey = call.peerUserId ?: call.callId
        val resolvedUrl = matrixEngine.resolveMxcUrl(call.peerAvatarMxc, 192, 192) ?: return
        containerScope.launch(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(resolvedUrl).get().build()
                mediaHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val bytes = resp.body?.bytes() ?: return@use
                    val rawBmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use
                    val size = 192
                    val scaled = android.graphics.Bitmap.createScaledBitmap(rawBmp, size, size, true)
                    val circleBmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(circleBmp)
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                    val shader = android.graphics.BitmapShader(
                        scaled,
                        android.graphics.Shader.TileMode.CLAMP,
                        android.graphics.Shader.TileMode.CLAMP,
                    )
                    paint.shader = shader
                    canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
                    if (scaled !== rawBmp) scaled.recycle()
                    rawBmp.recycle()
                    notificationManager.cacheCallerAvatarBitmap(peerKey, circleBmp)
                    val latest = matrixEngine.activeCall.value
                    if (latest != null && latest.callId == call.callId && latest.state != CallLifecycleState.ENDED) {
                        LoChatCallService.startOrUpdate(appContext)
                    }
                }
            }
        }
    }

    fun setAppInForeground(inForeground: Boolean) {
        isAppInForeground = inForeground
        matrixEngine.isAppInForeground = inForeground
        if (matrixEngine.currentSession != null) {
            matrixEngine.updateOwnPresenceAsync(inForeground)
        }
        syncCallSystemUi(matrixEngine.activeCall.value)
    }

    fun setCallMicMuted(muted: Boolean) {
        _isCallMicMuted.value = muted
        val call = matrixEngine.activeCall.value
        if (call != null && call.state != CallLifecycleState.ENDED) {
            LoChatCallService.startOrUpdate(appContext)
        }
    }

    fun toggleActiveCallMicMute() {
        setCallMicMuted(!_isCallMicMuted.value)
    }

    private fun syncCallSystemUi(call: com.chguard.lochat.android.data.model.ActiveCallSession?) {
        LoChatTelecomHelper.syncWithCall(appContext, call)

        if (call == null || call.state == CallLifecycleState.ENDED) {
            _isCallMicMuted.value = false
            LoChatCallService.stop(appContext)
            notificationManager.cancelCallNotification()
            return
        }

        val pm = appContext.getSystemService(android.os.PowerManager::class.java)
        val km = appContext.getSystemService(android.app.KeyguardManager::class.java)
        val deviceLockedOrOff = pm?.isInteractive == false || km?.isKeyguardLocked == true

        if (call.state == CallLifecycleState.INCOMING_RINGING) {
            if (!isAppInForeground || deviceLockedOrOff) {
                LoChatCallService.startOrUpdate(appContext)
                // Refresh once TelecomManager finishes binding LoChatConnectionService (~250ms)
                containerScope.launch {
                    delay(300L)
                    val latest = matrixEngine.activeCall.value
                    if (latest != null &&
                        latest.callId == call.callId &&
                        latest.state == CallLifecycleState.INCOMING_RINGING &&
                        (!isAppInForeground || isDeviceScreenLockedOrOff())
                    ) {
                        LoChatCallService.startOrUpdate(appContext)
                    }
                }
            } else {
                LoChatCallService.stop(appContext)
                notificationManager.cancelCallNotification()
            }
        } else {
            // OUTGOING_RINGING, CONNECTING, CONNECTED -> always run CallService so leaving app / PiP
            // immediately shows the live call timer pill inside Xiaomi Super Island / Android Status Bar!
            LoChatCallService.startOrUpdate(appContext)
        }
    }

    val mediaHttpClient: OkHttpClient = apiHttpClient.newBuilder()
        .addInterceptor(
            Interceptor { chain ->
                val original = chain.request()
                val origUrl = original.url
                val encKey = origUrl.queryParameter(MatrixClientEngine.MEDIA_PARAM_KEY)
                val encIv = origUrl.queryParameter(MatrixClientEngine.MEDIA_PARAM_IV)
                val encSha = origUrl.queryParameter(MatrixClientEngine.MEDIA_PARAM_SHA)
                val encMime = origUrl.queryParameter(MatrixClientEngine.MEDIA_PARAM_MIME)

                val cleanUrl = if (encKey != null || encIv != null || encSha != null || encMime != null) {
                    origUrl.newBuilder()
                        .removeAllQueryParameters(MatrixClientEngine.MEDIA_PARAM_KEY)
                        .removeAllQueryParameters(MatrixClientEngine.MEDIA_PARAM_IV)
                        .removeAllQueryParameters(MatrixClientEngine.MEDIA_PARAM_SHA)
                        .removeAllQueryParameters(MatrixClientEngine.MEDIA_PARAM_MIME)
                        .build()
                } else {
                    origUrl
                }

                val session = matrixEngine.currentSession
                val isHomeserverMedia = session != null &&
                    cleanUrl.toString().startsWith(session.homeserverUrl.removeSuffix("/"))

                fun buildAuthorizedReq(targetUrl: String): Request {
                    val b = original.newBuilder().url(targetUrl)
                    if (isHomeserverMedia && session != null) {
                        b.header("Authorization", "Bearer ${session.accessToken}")
                    }
                    return b.build()
                }

                var response = chain.proceed(buildAuthorizedReq(cleanUrl.toString()))

                if (!response.isSuccessful && isHomeserverMedia && encKey == null) {
                    val fallbacks = buildMediaFallbackUrls(cleanUrl.toString())
                    for (candidateUrl in fallbacks) {
                        response.close()
                        response = chain.proceed(buildAuthorizedReq(candidateUrl))
                        if (response.isSuccessful) break
                    }
                } else if (!response.isSuccessful && isHomeserverMedia && encKey != null) {
                    val downloadFallbacks = buildEncryptedDownloadFallbackUrls(cleanUrl.toString())
                    for (candidateUrl in downloadFallbacks) {
                        response.close()
                        response = chain.proceed(buildAuthorizedReq(candidateUrl))
                        if (response.isSuccessful) break
                    }
                }

                if (response.isSuccessful && !encKey.isNullOrBlank() && !encIv.isNullOrBlank()) {
                    val cipherBytes = response.body?.bytes() ?: ByteArray(0)
                    val decryptedBytes = cryptoEngine.decryptAttachment(
                        cipherBytes = cipherBytes,
                        info = EncryptedFileInfo(
                            url = cleanUrl.toString(),
                            keyK = encKey,
                            iv = encIv,
                            sha256 = encSha,
                        )
                    )
                    val contentType = (encMime ?: "image/jpeg").toMediaTypeOrNull()
                    return@Interceptor response.newBuilder()
                        .header("Content-Type", encMime ?: "image/jpeg")
                        .header("Content-Length", decryptedBytes.size.toString())
                        .body(decryptedBytes.toResponseBody(contentType))
                        .build()
                }

                response
            }
        )
        .build()

    private fun buildMediaFallbackUrls(url: String): List<String> {
        val list = ArrayList<String>(3)
        if (url.contains("/_matrix/client/v1/media/thumbnail/")) {
            list.add(url.replace("/_matrix/client/v1/media/thumbnail/", "/_matrix/media/v3/thumbnail/"))
            val withoutQuery = url.substringBefore('?')
            list.add(withoutQuery.replace("/_matrix/client/v1/media/thumbnail/", "/_matrix/client/v1/media/download/"))
            list.add(withoutQuery.replace("/_matrix/client/v1/media/thumbnail/", "/_matrix/media/v3/download/"))
        } else if (url.contains("/_matrix/media/v3/thumbnail/")) {
            val withoutQuery = url.substringBefore('?')
            list.add(withoutQuery.replace("/_matrix/media/v3/thumbnail/", "/_matrix/client/v1/media/download/"))
            list.add(withoutQuery.replace("/_matrix/media/v3/thumbnail/", "/_matrix/media/v3/download/"))
        } else if (url.contains("/_matrix/client/v1/media/download/")) {
            list.add(url.replace("/_matrix/client/v1/media/download/", "/_matrix/media/v3/download/"))
        } else if (url.contains("/_matrix/media/v3/download/")) {
            list.add(url.replace("/_matrix/media/v3/download/", "/_matrix/client/v1/media/download/"))
        }
        return list.distinct()
    }

    private fun buildEncryptedDownloadFallbackUrls(url: String): List<String> {
        val withoutQuery = url.substringBefore('?')
        return listOf(
            withoutQuery.replace("/_matrix/client/v1/media/download/", "/_matrix/media/v3/download/"),
            withoutQuery.replace("/_matrix/media/v3/download/", "/_matrix/client/v1/media/download/"),
        ).filter { it != url }.distinct()
    }
}

class LoChatApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(context: android.content.Context): ImageLoader {
        return ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("lochat_img_cache"))
                    .maxSizeBytes(120L * 1024L * 1024L)
                    .build()
            }
            .crossfade(false)
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
                add(OkHttpNetworkFetcherFactory(callFactory = { container.mediaHttpClient }))
            }
            .build()
    }
}
