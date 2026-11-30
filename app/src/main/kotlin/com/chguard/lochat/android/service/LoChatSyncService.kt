package com.chguard.lochat.android.service

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.chguard.lochat.android.LoChatApp
import com.chguard.lochat.android.MainActivity
import com.chguard.lochat.android.data.model.ActiveCallSession
import com.chguard.lochat.android.data.model.AppSettings
import com.chguard.lochat.android.data.model.CallLifecycleState
import com.chguard.lochat.android.notifications.LoChatNotificationManager
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Helper for Samsung One UI / Xiaomi HyperOS / Android 12-17 Battery Optimization ("Unrestricted")
 * and System Notification permission settings.
 */
object LoChatBatteryHelper {

    fun isSamsungDevice(): Boolean {
        val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase(Locale.ROOT)
        return brand.contains("samsung")
    }

    fun isXiaomiDevice(): Boolean {
        val brand = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase(Locale.ROOT)
        return brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco")
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun requestIgnoreBatteryOptimizations(context: Context) {
        if (isIgnoringBatteryOptimizations(context)) {
            openAppDetailsBatterySettings(context)
            return
        }
        runCatching {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            openAppDetailsBatterySettings(context)
        }
    }

    fun openAppDetailsBatterySettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            runCatching {
                val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            }
        }
    }

    fun openAppNotificationSettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            openAppDetailsBatterySettings(context)
        }
    }

    fun canUseFullScreenCallIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return true
        return nm.canUseFullScreenIntent()
    }

    fun openFullScreenIntentSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return
            }
        }
        openAppNotificationSettings(context)
    }

    fun isKeepAliveChannelHidden(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        val ch = nm.getNotificationChannel(LoChatNotificationManager.CHANNEL_KEEPALIVE_SILENT) ?: return false
        return ch.importance == NotificationManager.IMPORTANCE_NONE
    }

    fun openKeepAliveChannelSettings(context: Context) {
        runCatching {
            val app = context.applicationContext as? LoChatApp
            app?.container?.notificationManager?.ensureKeepAliveChannelCreated()
            val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, LoChatNotificationManager.CHANNEL_KEEPALIVE_SILENT)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            openAppNotificationSettings(context)
        }
    }
}

/**
 * Boot, Package-Update & Doze-Safe Keep-Alive Watchdog Receiver (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`,
 * and self-chaining `AlarmManager.setAndAllowWhileIdle` pulses) so Samsung One UI / HyperOS devices
 * keep receiving Matrix messages & VoIP calls reliably when the app is closed or swiped away.
 */
class LoChatKeepAliveReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? LoChatApp ?: return
        val container = app.container
        val pending = goAsync()
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LoChat:KeepAlivePulse")?.apply {
            setReferenceCounted(false)
            runCatching { acquire(10_000L) }
        }

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = container.sessionStore.loadAppSettings()
                container.cachedAppSettings = settings
                val savedSession = container.sessionStore.loadSession()
                if (!settings.backgroundSyncEnabled || savedSession == null) {
                    LoChatSyncService.cancelKeepAlivePulse(context)
                    return@launch
                }

                LoChatSyncService.scheduleKeepAlivePulse(context)
                LoChatSyncService.ensureWorkManagerScheduled(context)
                if (settings.aggressiveKeepAliveService) {
                    LoChatSyncService.startAggressiveForeground(context)
                }
                container.ensureBackgroundSyncAlive(pokeSocket = true)
            } finally {
                runCatching {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                }
                pending.finish()
            }
        }
    }
}

/**
 * Background WorkManager sync worker (expedited catch-up + 15-min periodic safety net).
 */
class LoChatSilentSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? LoChatApp ?: return Result.success()
        val container = app.container
        val settings = container.sessionStore.loadAppSettings()
        if (!settings.backgroundSyncEnabled) {
            return Result.success()
        }
        LoChatSyncService.scheduleKeepAlivePulse(applicationContext)
        container.ensureBackgroundSyncAlive(pokeSocket = true)
        return Result.success()
    }
}

class LoChatSyncService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = applicationContext as? LoChatApp
        val container = app?.container
        if (container == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notif = container.notificationManager.buildSilentKeepAliveNotification()
        val promoted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    LoChatNotificationManager.SYNC_SERVICE_NOTIFICATION_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(LoChatNotificationManager.SYNC_SERVICE_NOTIFICATION_ID, notif)
            }
            true
        }.getOrDefault(false)

        if (!promoted) {
            stopSelf()
            return START_NOT_STICKY
        }

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val settings = container.sessionStore.loadAppSettings()
            container.cachedAppSettings = settings
            val hasSession = container.sessionStore.loadSession() != null
            if (!hasSession || !settings.backgroundSyncEnabled || !settings.aggressiveKeepAliveService) {
                runCatching {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    container.notificationManager.clearSilentKeepAliveChannel()
                }
                stopSelf()
                return@launch
            }
            container.ensureBackgroundSyncAlive(pokeSocket = false)
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        scheduleBackgroundCatchup(applicationContext)
        scheduleKeepAlivePulse(applicationContext, delayMs = 15_000L)
    }

    companion object {
        const val ACTION_KEEPALIVE_PULSE = "com.chguard.lochat.android.ACTION_KEEPALIVE_PULSE"
        private const val PERIODIC_WORK_NAME = "lochat_silent_bg_sync_periodic"
        private const val IMMEDIATE_WORK_NAME = "lochat_silent_bg_sync_once"
        private const val KEEPALIVE_ALARM_REQ_CODE = 9401

        fun start(context: Context, explicitSettings: AppSettings? = null) {
            val app = context.applicationContext as? LoChatApp
            val settings = explicitSettings ?: app?.container?.cachedAppSettings

            if (settings?.aggressiveKeepAliveService == true && settings.backgroundSyncEnabled) {
                startAggressiveForeground(context)
            } else {
                runCatching {
                    context.stopService(Intent(context, LoChatSyncService::class.java))
                    app?.container?.notificationManager?.clearSilentKeepAliveChannel()
                }
            }

            ensureWorkManagerScheduled(context)
            scheduleKeepAlivePulse(context)
        }

        fun startAggressiveForeground(context: Context) {
            runCatching {
                val intent = Intent(context, LoChatSyncService::class.java)
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun ensureWorkManagerScheduled(context: Context) {
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val periodic = PeriodicWorkRequestBuilder<LoChatSilentSyncWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(constraints)
                    .build()
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    periodic,
                )
            }
        }

        fun defaultKeepAliveIntervalMs(context: Context): Long =
            if (LoChatBatteryHelper.isIgnoringBatteryOptimizations(context)) 45_000L else 90_000L

        fun scheduleKeepAlivePulse(context: Context, delayMs: Long = defaultKeepAliveIntervalMs(context)) {
            runCatching {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val intent = Intent(context, LoChatKeepAliveReceiver::class.java).apply {
                    action = ACTION_KEEPALIVE_PULSE
                }
                val pi = PendingIntent.getBroadcast(
                    context,
                    KEEPALIVE_ALARM_REQ_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val triggerAt = SystemClock.elapsedRealtime() + delayMs.coerceAtLeast(15_000L)
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            }
        }

        fun cancelKeepAlivePulse(context: Context) {
            runCatching {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val intent = Intent(context, LoChatKeepAliveReceiver::class.java).apply {
                    action = ACTION_KEEPALIVE_PULSE
                }
                val pi = PendingIntent.getBroadcast(
                    context,
                    KEEPALIVE_ALARM_REQ_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                am.cancel(pi)
            }
        }

        fun scheduleBackgroundCatchup(context: Context) {
            scheduleKeepAlivePulse(context, delayMs = 35_000L)
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val once = OneTimeWorkRequestBuilder<LoChatSilentSyncWorker>()
                    .setConstraints(constraints)
                    .setInitialDelay(30, TimeUnit.SECONDS)
                    .build()
                WorkManager.getInstance(context).enqueueUniqueWork(
                    IMMEDIATE_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    once,
                )
            }
            // Also fire an immediate expedited check if socket stalled while leaving app
            runCatching {
                val app = context.applicationContext as? LoChatApp
                val container = app?.container ?: return
                val idleMs = System.currentTimeMillis() - container.matrixEngine.lastSyncSuccessMs
                if (!container.matrixEngine.isSyncLoopActive() || idleMs > 25_000L) {
                    val expedited = OneTimeWorkRequestBuilder<LoChatSilentSyncWorker>()
                        .setConstraints(
                            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                        )
                        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                        .build()
                    WorkManager.getInstance(context).enqueueUniqueWork(
                        "${IMMEDIATE_WORK_NAME}_now",
                        ExistingWorkPolicy.KEEP,
                        expedited,
                    )
                }
            }
        }

        fun stop(context: Context) {
            cancelKeepAlivePulse(context)
            runCatching {
                context.stopService(Intent(context, LoChatSyncService::class.java))
                val app = context.applicationContext as? LoChatApp
                app?.container?.notificationManager?.clearSilentKeepAliveChannel()
                NotificationManagerCompat.from(context).cancel(LoChatNotificationManager.SYNC_SERVICE_NOTIFICATION_ID)
                val wm = WorkManager.getInstance(context)
                wm.cancelUniqueWork(PERIODIC_WORK_NAME)
                wm.cancelUniqueWork(IMMEDIATE_WORK_NAME)
                wm.cancelUniqueWork("${IMMEDIATE_WORK_NAME}_now")
            }
        }
    }
}

/**
 * Self-Managed Android Telecom Integration (`MANAGE_OWN_CALLS` + `ConnectionService`):
 * Registers LỏChat as a native VoIP calling provider so Android 12-17 & Xiaomi HyperOS Super Island
 * recognize incoming and active calls as first-class system calls (docking into the notch call pill with live timer).
 */
object LoChatTelecomHelper {
    private const val ACCOUNT_ID = "lochat_self_managed_voip"
    private const val EXTRA_CALL_ID = "lochat_call_id"
    private const val EXTRA_PEER_NAME = "lochat_peer_name"
    private const val EXTRA_IS_VIDEO = "lochat_is_video"

    @Volatile
    var activeConnection: LoChatVoipConnection? = null

    @Volatile
    private var trackedCallId: String? = null

    fun phoneAccountHandle(context: Context): PhoneAccountHandle =
        PhoneAccountHandle(ComponentName(context, LoChatConnectionService::class.java), ACCOUNT_ID)

    fun ensurePhoneAccountRegistered(context: Context) {
        runCatching {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return
            val handle = phoneAccountHandle(context)
            val account = PhoneAccount.builder(handle, "LỏChat")
                .setCapabilities(
                    PhoneAccount.CAPABILITY_SELF_MANAGED or
                        PhoneAccount.CAPABILITY_SUPPORTS_VIDEO_CALLING
                )
                .addSupportedUriScheme("lochat")
                .addSupportedUriScheme(PhoneAccount.SCHEME_SIP)
                .build()
            tm.registerPhoneAccount(account)
        }
    }

    fun syncWithCall(context: Context, call: ActiveCallSession?) {
        if (call == null || call.state == CallLifecycleState.ENDED) {
            endTrackedCall()
            return
        }

        ensurePhoneAccountRegistered(context)
        val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return
        val handle = phoneAccountHandle(context)

        when (call.state) {
            CallLifecycleState.INCOMING_RINGING -> {
                if (trackedCallId != call.callId) {
                    endTrackedCall()
                    trackedCallId = call.callId
                    val extras = Bundle().apply {
                        putString(EXTRA_CALL_ID, call.callId)
                        putString(EXTRA_PEER_NAME, call.peerName)
                        putBoolean(EXTRA_IS_VIDEO, call.isVideo)
                        putInt(
                            TelecomManager.EXTRA_INCOMING_VIDEO_STATE,
                            if (call.isVideo) VideoProfile.STATE_BIDIRECTIONAL else VideoProfile.STATE_AUDIO_ONLY,
                        )
                    }
                    runCatching { tm.addNewIncomingCall(handle, extras) }
                }
            }

            CallLifecycleState.OUTGOING_RINGING -> {
                if (trackedCallId != call.callId) {
                    endTrackedCall()
                    trackedCallId = call.callId
                    val uri = Uri.fromParts("lochat", call.peerUserId?.removePrefix("@") ?: call.callId, null)
                    val innerExtras = Bundle().apply {
                        putString(EXTRA_CALL_ID, call.callId)
                        putString(EXTRA_PEER_NAME, call.peerName)
                        putBoolean(EXTRA_IS_VIDEO, call.isVideo)
                    }
                    val placeExtras = Bundle().apply {
                        putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                        putInt(
                            TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE,
                            if (call.isVideo) VideoProfile.STATE_BIDIRECTIONAL else VideoProfile.STATE_AUDIO_ONLY,
                        )
                        putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, innerExtras)
                    }
                    runCatching { tm.placeCall(uri, placeExtras) }
                }
            }

            CallLifecycleState.CONNECTING,
            CallLifecycleState.CONNECTED, -> {
                if (call.state == CallLifecycleState.CONNECTED) {
                    runCatching { activeConnection?.setActive() }
                }
            }

            CallLifecycleState.ENDED -> endTrackedCall()
        }
    }

    fun endTrackedCall() {
        trackedCallId = null
        val conn = activeConnection
        activeConnection = null
        if (conn != null) {
            runCatching {
                conn.setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
                conn.destroy()
            }
        }
    }
}

class LoChatVoipConnection(
    private val appContext: Context,
    val callId: String,
    private val isVideoCall: Boolean,
) : Connection() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        connectionProperties = PROPERTY_SELF_MANAGED
        audioModeIsVoip = true
        videoState = if (isVideoCall) VideoProfile.STATE_BIDIRECTIONAL else VideoProfile.STATE_AUDIO_ONLY
    }

    override fun onShowIncomingCallUi() {
        LoChatCallService.startOrUpdate(appContext)
    }

    override fun onAnswer() {
        onAnswer(if (isVideoCall) VideoProfile.STATE_BIDIRECTIONAL else VideoProfile.STATE_AUDIO_ONLY)
    }

    override fun onAnswer(videoState: Int) {
        setActive()
        val withVideo = VideoProfile.isVideo(videoState)
        val app = appContext.applicationContext as? LoChatApp ?: return
        scope.launch {
            app.container.matrixEngine.acceptIncomingCall(withVideo)
        }
        runCatching {
            val launch = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            appContext.startActivity(launch)
        }
    }

    override fun onReject() {
        val app = appContext.applicationContext as? LoChatApp
        scope.launch { app?.container?.matrixEngine?.endOrRejectCall() }
        setDisconnected(DisconnectCause(DisconnectCause.REJECTED))
        destroy()
    }

    override fun onDisconnect() {
        val app = appContext.applicationContext as? LoChatApp
        scope.launch { app?.container?.matrixEngine?.endOrRejectCall() }
        setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
        destroy()
    }
}

class LoChatConnectionService : ConnectionService() {

    override fun onCreateIncomingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?,
    ): Connection {
        val extras = request?.extras ?: Bundle.EMPTY
        val callId = extras.getString("lochat_call_id").orEmpty()
        val peerName = extras.getString("lochat_peer_name").orEmpty().ifBlank { "Người gọi LỏChat" }
        val isVid = extras.getBoolean("lochat_is_video", false)
        return LoChatVoipConnection(applicationContext, callId, isVid).apply {
            setAddress(
                Uri.fromParts("lochat", callId.ifBlank { "incoming" }, null),
                TelecomManager.PRESENTATION_ALLOWED,
            )
            setCallerDisplayName(peerName, TelecomManager.PRESENTATION_ALLOWED)
            setInitializing()
            setRinging()
            LoChatTelecomHelper.activeConnection = this
        }
    }

    override fun onCreateOutgoingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?,
    ): Connection {
        val extras = request?.extras ?: Bundle.EMPTY
        val callId = extras.getString("lochat_call_id").orEmpty()
        val peerName = extras.getString("lochat_peer_name").orEmpty().ifBlank { "Cuộc gọi LỏChat" }
        val isVid = extras.getBoolean("lochat_is_video", false)
        return LoChatVoipConnection(applicationContext, callId, isVid).apply {
            setCallerDisplayName(peerName, TelecomManager.PRESENTATION_ALLOWED)
            setDialing()
            LoChatTelecomHelper.activeConnection = this
        }
    }
}

/**
 * Dedicated VoIP Call Foreground Service (`phoneCall|microphone|camera`):
 * Runs for BOTH `INCOMING_RINGING` and active `OUTGOING_RINGING` / `CONNECTING` / `CONNECTED` states!
 * `FOREGROUND_SERVICE_TYPE_PHONE_CALL` (backed by `MANAGE_OWN_CALLS`) requires zero runtime mic prompt,
 * guaranteeing that `Notification.CallStyle` is ALWAYS accepted by Android 12-17 & Xiaomi HyperOS Super Island!
 */
class LoChatCallService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = applicationContext as? LoChatApp
        val container = app?.container
        val activeCall = container?.matrixEngine?.activeCall?.value
        if (container == null || activeCall == null || activeCall.state == CallLifecycleState.ENDED) {
            releaseWakeLock()
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return START_NOT_STICKY
        }

        acquireWakeLock()

        val pm = getSystemService(PowerManager::class.java)
        val km = getSystemService(KeyguardManager::class.java)
        val deviceLockedOrOff = pm?.isInteractive == false || km?.isKeyguardLocked == true
        val playSystemRing = !container.isAppInForeground || deviceLockedOrOff

        val notif = if (activeCall.state == CallLifecycleState.INCOMING_RINGING) {
            container.notificationManager.buildIncomingCallNotification(
                call = activeCall,
                playSystemRing = playSystemRing,
            )
        } else {
            container.notificationManager.buildOngoingCallNotification(
                call = activeCall,
                isMicMuted = container.isCallMicMuted.value,
            )
        }

        val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val camGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

        val promotedOk = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                if (activeCall.state != CallLifecycleState.INCOMING_RINGING && micGranted) {
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    if (activeCall.isVideo && camGranted) {
                        fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                    }
                }
                startForeground(LoChatNotificationManager.CALL_NOTIFICATION_ID, notif, fgsType)
            } else {
                startForeground(LoChatNotificationManager.CALL_NOTIFICATION_ID, notif)
            }
            true
        }.recoverCatching {
            // Before Telecom ConnectionService finishes async IPC bind on Samsung One UI (Android 14+),
            // PHONE_CALL FGS may throw SecurityException — DATA_SYNC FGS requires zero runtime/Telecom bind
            // while still granting FLAG_FOREGROUND_SERVICE so Android SystemUI renders full CallStyle!
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    LoChatNotificationManager.CALL_NOTIFICATION_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(LoChatNotificationManager.CALL_NOTIFICATION_ID, notif)
            }
            true
        }.getOrDefault(false)

        if (!promotedOk) {
            // Ultimate safety net: if OEM extreme power-saver blocked all FGS promotion, post explicit
            // heads-up & full-screen Incoming Call notification with red [Từ chối] & green [Nghe máy] buttons!
            if (activeCall.state == CallLifecycleState.INCOMING_RINGING) {
                container.notificationManager.postFallbackIncomingCallNotification(
                    call = activeCall,
                    playSystemRing = playSystemRing,
                )
            }
            stopSelf()
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LoChat:VoipCallLock").apply {
            setReferenceCounted(false)
            runCatching { acquire(2 * 60 * 60 * 1000L) }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    companion object {
        fun startOrUpdate(context: Context) {
            runCatching {
                val intent = Intent(context, LoChatCallService::class.java)
                ContextCompat.startForegroundService(context, intent)
            }.onFailure {
                // If Samsung One UI blocked background startForegroundService (ForegroundServiceStartNotAllowedException),
                // post explicit heads-up Incoming Call notification with [Từ chối] & [Nghe máy] buttons immediately!
                val app = context.applicationContext as? LoChatApp ?: return@onFailure
                val container = app.container
                val call = container.matrixEngine.activeCall.value ?: return@onFailure
                if (call.state == CallLifecycleState.INCOMING_RINGING) {
                    val playRing = !container.isAppInForeground || container.isDeviceScreenLockedOrOff()
                    container.notificationManager.postFallbackIncomingCallNotification(call, playRing)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, LoChatCallService::class.java))
            }
        }
    }
}
