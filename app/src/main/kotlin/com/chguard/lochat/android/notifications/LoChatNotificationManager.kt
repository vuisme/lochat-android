package com.chguard.lochat.android.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.chguard.lochat.android.MainActivity
import com.chguard.lochat.android.R
import com.chguard.lochat.android.data.model.ActiveCallSession
import com.chguard.lochat.android.data.model.IncomingMessageNotification
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class LoChatNotificationManager(private val context: Context) {

    companion object {
        const val CHANNEL_MESSAGES = "lochat_messages_high_v2"
        const val CHANNEL_MENTIONS = "lochat_mentions_urgent_v2"
        const val CHANNEL_INCOMING_CALLS = "lochat_incoming_calls_v4"
        const val CHANNEL_ONGOING_CALLS = "lochat_ongoing_calls_v3"
        const val CHANNEL_SYNC_SERVICE = "lochat_sync_service"
        const val CHANNEL_KEEPALIVE_SILENT = "lochat_keepalive_silent_v1"

        const val EXTRA_OPEN_ROOM_ID = "extra_open_room_id"
        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_CALL_WITH_VIDEO = "extra_call_with_video"

        const val ACTION_DIRECT_REPLY = "com.chguard.lochat.android.ACTION_DIRECT_REPLY"
        const val ACTION_MARK_READ = "com.chguard.lochat.android.ACTION_MARK_READ"
        const val ACTION_CALL_ANSWER = "com.chguard.lochat.android.ACTION_CALL_ANSWER"
        const val ACTION_CALL_DECLINE = "com.chguard.lochat.android.ACTION_CALL_DECLINE"
        const val ACTION_CALL_HANGUP = "com.chguard.lochat.android.ACTION_CALL_HANGUP"
        const val ACTION_CALL_TOGGLE_MUTE = "com.chguard.lochat.android.ACTION_CALL_TOGGLE_MUTE"
        const val KEY_TEXT_REPLY = "key_lochat_direct_reply"

        const val SYNC_SERVICE_NOTIFICATION_ID = 9001
        const val CALL_NOTIFICATION_ID = 9050
    }

    private data class BufferedLine(
        val senderName: String,
        val text: String,
        val timestamp: Long,
    )

    private val roomConversationLines = ConcurrentHashMap<String, MutableList<BufferedLine>>()
    private val avatarBitmapCache = ConcurrentHashMap<String, Bitmap>()

    init {
        ensureChannelsCreated()
    }

    fun ensureChannelsCreated() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val msgChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            "Tin nhắn mới",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Thông báo nổi tin nhắn đến từ các cuộc trò chuyện LỏChat"
            enableVibration(true)
            enableLights(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        val mentionChannel = NotificationChannel(
            CHANNEL_MENTIONS,
            "Nhắc tên (@mention & @room)",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Cảnh báo ưu tiên khi có người tag tên bạn hoặc @room"
            enableVibration(true)
            enableLights(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }

        val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val ringtoneAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val incomingCallChannel = NotificationChannel(
            CHANNEL_INCOMING_CALLS,
            "Cuộc gọi đến (Đổ chuông & Nổi)",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Hiển thị cuộc gọi đến kèm nút Từ chối / Nghe máy trên Samsung, Xiaomi và Android"
            setSound(ringtoneUri, ringtoneAttrs)
            enableVibration(true)
            enableLights(true)
            vibrationPattern = longArrayOf(0L, 1000L, 500L, 1000L, 500L, 1000L, 500L, 1000L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        // IMPORTANCE_DEFAULT (3) with null sound is REQUIRED by Android 12-17 & Xiaomi Super Island
        // to promote CallStyle into the live notch/status-bar call timer pill!
        val ongoingCallChannel = NotificationChannel(
            CHANNEL_ONGOING_CALLS,
            "Cuộc gọi đang diễn ra (Tai thỏ báo giờ)",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Hiển thị đồng hồ cuộc gọi trên tai thỏ / thanh trạng thái khi thoát ứng dụng"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        nm.createNotificationChannel(msgChannel)
        nm.createNotificationChannel(mentionChannel)
        nm.createNotificationChannel(incomingCallChannel)
        nm.createNotificationChannel(ongoingCallChannel)

        runCatching {
            nm.deleteNotificationChannel(CHANNEL_SYNC_SERVICE)
            nm.deleteNotificationChannel("lochat_messages_high")
            nm.deleteNotificationChannel("lochat_mentions_urgent")
            nm.deleteNotificationChannel("lochat_incoming_calls_v2")
            nm.deleteNotificationChannel("lochat_incoming_calls_v3")
            nm.deleteNotificationChannel("lochat_ongoing_calls")
        }
    }

    fun ensureKeepAliveChannelCreated() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val ch = NotificationChannel(
            CHANNEL_KEEPALIVE_SILENT,
            "Giữ kết nối chạy nền (Tiết kiệm pin)",
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            description = "Có thể tắt riêng kênh này trong Cài đặt Android mà vẫn giữ kết nối nhận tin"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        nm.createNotificationChannel(ch)
    }

    /**
     * Used ONLY when the user explicitly turns ON `aggressiveKeepAliveService` in Settings
     * (e.g. Samsung Power Saving / strict enterprise ROMs). Hidden & deleted when OFF (default).
     */
    fun buildSilentKeepAliveNotification(): Notification {
        ensureKeepAliveChannelCreated()
        val openPi = PendingIntent.getActivity(
            context,
            SYNC_SERVICE_NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL_KEEPALIVE_SILENT)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle("LỏChat đang giữ kết nối nhận tin")
            .setContentText("Vuốt để ẩn hoặc tắt riêng kênh thông báo này trong Cài đặt")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setSilent(true)
            .setOngoing(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setShowWhen(false)
            .setContentIntent(openPi)
            .build()
    }

    fun clearSilentKeepAliveChannel() {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(SYNC_SERVICE_NOTIFICATION_ID)
            nm?.deleteNotificationChannel(CHANNEL_KEEPALIVE_SILENT)
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun cacheCallerAvatarBitmap(peerKey: String, bitmap: Bitmap) {
        if (peerKey.isNotBlank()) {
            avatarBitmapCache[peerKey] = bitmap
        }
    }

    private fun resolveCallerCircularAvatar(name: String, peerKey: String): Bitmap {
        avatarBitmapCache[peerKey]?.let { return it }
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val palette = intArrayOf(0xFF2191FF.toInt(), 0xFF07AA9F.toInt(), 0xFF6E56CF.toInt(), 0xFFE06B19.toInt())
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette[(name.hashCode() and 0x7FFFFFFF) % palette.size]
        }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, bgPaint)

        val initials = name.trim()
            .removePrefix("@")
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .let { parts ->
                when {
                    parts.isEmpty() -> "LC"
                    parts.size == 1 -> parts[0].take(2).uppercase()
                    else -> "${parts.first().first()}${parts.last().first()}".uppercase()
                }
            }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 72f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val bounds = Rect()
        textPaint.getTextBounds(initials, 0, initials.length, bounds)
        val y = size / 2f - bounds.exactCenterY()
        canvas.drawText(initials, size / 2f, y, textPaint)
        if (peerKey.isNotBlank()) {
            avatarBitmapCache[peerKey] = bmp
        }
        return bmp
    }

    /**
     * Enables Android 16+ Live Update / Status-Bar & Notch Island Promotion (`setRequestPromotedOngoing(true)`)
     * AND Xiaomi HyperOS Focus / Super Island metadata so both incoming calls and live call timers
     * dock straight into the camera cutout pill.
     */
    private fun applyDynamicIslandAndPromotionExtras(
        builder: Notification.Builder,
        call: ActiveCallSession,
        isIncoming: Boolean,
        shortStatus: String,
    ) {
        if (Build.VERSION.SDK_INT >= 36) {
            runCatching {
                Notification.Builder::class.java
                    .getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
                    .invoke(builder, true)
            }
            if (shortStatus.isNotBlank()) {
                runCatching {
                    Notification.Builder::class.java
                        .getMethod("setShortCriticalText", CharSequence::class.java)
                        .invoke(builder, shortStatus)
                }
            }
        }

        val islandJson = buildJsonObject {
            put(
                "param_v2",
                buildJsonObject {
                    put("protocol", JsonPrimitive(1))
                    put("business", JsonPrimitive("voip"))
                    put("enableFloat", JsonPrimitive(true))
                    put("updatable", JsonPrimitive(true))
                    put("ticker", JsonPrimitive("${call.peerName} • $shortStatus"))
                    put(
                        "param_island",
                        buildJsonObject {
                            put("islandProperty", JsonPrimitive(1))
                            put("highlightColor", JsonPrimitive(if (isIncoming) "#2191FF" else "#16A34A"))
                        }
                    )
                }
            )
        }.toString()

        val extras = android.os.Bundle().apply {
            putBoolean("android.requestPromotedOngoing", true)
            putBoolean("miui.enableFloat", true)
            putBoolean("miui.showOnKeyguard", true)
            putString("miui.focus.param", islandJson)
            // Samsung One UI heads-up / Brief-popup bypass hints for urgent VoIP calls
            if (isIncoming) {
                putInt("headsup", 2)
                putInt("sem_priority", 2)
            }
        }
        builder.addExtras(extras)
    }

    /**
     * Native Framework `Notification.CallStyle.forIncomingCall` (MUST be posted via `LoChatCallService.startForeground`
     * with `FOREGROUND_SERVICE_TYPE_PHONE_CALL` so Android 12-17 & Xiaomi Super Island render the live call banner & island!).
     */
    fun buildIncomingCallNotification(call: ActiveCallSession, playSystemRing: Boolean): Notification {
        ensureChannelsCreated()
        val peerTitle = call.peerName.ifBlank { "Người gọi LỏChat" }
        val avatarBmp = resolveCallerCircularAvatar(peerTitle, call.peerUserId ?: call.callId)
        val avatarIcon = Icon.createWithBitmap(avatarBmp)
        val smallStatIcon = if (call.isVideo) R.drawable.ic_stat_videocam else R.drawable.ic_stat_call

        val fullScreenIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROOM_ID, call.roomId)
            putExtra(EXTRA_CALL_ID, call.callId)
        }
        val fullScreenPi = PendingIntent.getActivity(
            context,
            CALL_NOTIFICATION_ID,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val answerIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_CALL_ANSWER
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROOM_ID, call.roomId)
            putExtra(EXTRA_CALL_ID, call.callId)
            putExtra(EXTRA_CALL_WITH_VIDEO, call.isVideo)
        }
        val answerPi = PendingIntent.getActivity(
            context,
            CALL_NOTIFICATION_ID + 1,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val declineIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_CALL_DECLINE
            putExtra(EXTRA_CALL_ID, call.callId)
        }
        val declinePi = PendingIntent.getBroadcast(
            context,
            CALL_NOTIFICATION_ID + 2,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val subtitle = if (call.isVideo) "Cuộc gọi Video LỏChat đến..." else "Cuộc gọi Thoại LỏChat đến..."
        val channelToUse = if (playSystemRing) CHANNEL_INCOMING_CALLS else CHANNEL_ONGOING_CALLS

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val nativeCaller = android.app.Person.Builder()
                .setName(peerTitle)
                .setIcon(avatarIcon)
                .setImportant(true)
                .build()

            val nativeCallStyle = Notification.CallStyle.forIncomingCall(
                nativeCaller,
                declinePi,
                answerPi,
            ).setIsVideo(call.isVideo)

            val builder = Notification.Builder(context, channelToUse)
                .setSmallIcon(smallStatIcon)
                .setLargeIcon(avatarIcon)
                .setContentTitle(peerTitle)
                .setContentText(subtitle)
                .setStyle(nativeCallStyle)
                .setCategory(Notification.CATEGORY_CALL)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setColorized(false)
                .setContentIntent(fullScreenPi)
                .setFullScreenIntent(fullScreenPi, true)
                .setTimeoutAfter(60_000L)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }

            if (call.isVideo) {
                val answerAudioOnlyIntent = Intent(context, MainActivity::class.java).apply {
                    action = ACTION_CALL_ANSWER
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_ROOM_ID, call.roomId)
                    putExtra(EXTRA_CALL_ID, call.callId)
                    putExtra(EXTRA_CALL_WITH_VIDEO, false)
                }
                val answerAudioOnlyPi = PendingIntent.getActivity(
                    context,
                    CALL_NOTIFICATION_ID + 3,
                    answerAudioOnlyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(context, R.drawable.ic_stat_call),
                        "Chỉ nghe thoại",
                        answerAudioOnlyPi,
                    ).build()
                )
            }

            applyDynamicIslandAndPromotionExtras(
                builder = builder,
                call = call,
                isIncoming = true,
                shortStatus = if (call.isVideo) "Video đến" else "Gọi đến",
            )
            return builder.build()
        }

        val compatCaller = Person.Builder().setName(peerTitle).setImportant(true).build()
        return NotificationCompat.Builder(context, channelToUse)
            .setSmallIcon(smallStatIcon)
            .setLargeIcon(avatarBmp)
            .setContentTitle(peerTitle)
            .setContentText(subtitle)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(compatCaller, declinePi, answerPi).setIsVideo(call.isVideo))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(fullScreenPi)
            .setFullScreenIntent(fullScreenPi, true)
            .build()
    }

    /**
     * Guaranteed Samsung One UI / Android 12-17 Fallback Incoming Call Notification:
     * If `startForeground` is blocked by strict OEM battery restrictions (where Android SystemUI would drop
     * `Notification.CallStyle`), this posts a `CATEGORY_CALL` + `PRIORITY_MAX` + `VISIBILITY_PUBLIC`
     * heads-up & full-screen call notification with explicit red [Từ chối] and green [Nghe máy] buttons!
     */
    fun postFallbackIncomingCallNotification(call: ActiveCallSession, playSystemRing: Boolean = true) {
        if (!hasNotificationPermission()) return
        ensureChannelsCreated()
        val peerTitle = call.peerName.ifBlank { "Người gọi LỏChat" }
        val avatarBmp = resolveCallerCircularAvatar(peerTitle, call.peerUserId ?: call.callId)
        val smallStatIcon = if (call.isVideo) R.drawable.ic_stat_videocam else R.drawable.ic_stat_call

        val fullScreenIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROOM_ID, call.roomId)
            putExtra(EXTRA_CALL_ID, call.callId)
        }
        val fullScreenPi = PendingIntent.getActivity(
            context,
            CALL_NOTIFICATION_ID,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val answerIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_CALL_ANSWER
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROOM_ID, call.roomId)
            putExtra(EXTRA_CALL_ID, call.callId)
            putExtra(EXTRA_CALL_WITH_VIDEO, call.isVideo)
        }
        val answerPi = PendingIntent.getActivity(
            context,
            CALL_NOTIFICATION_ID + 1,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val declineIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_CALL_DECLINE
            putExtra(EXTRA_CALL_ID, call.callId)
        }
        val declinePi = PendingIntent.getBroadcast(
            context,
            CALL_NOTIFICATION_ID + 2,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val declineLabel = SpannableString("Từ chối").apply {
            setSpan(ForegroundColorSpan(Color.parseColor("#E53935")), 0, length, 0)
        }
        val answerText = if (call.isVideo) "Nghe Video" else "Nghe máy"
        val answerLabel = SpannableString(answerText).apply {
            setSpan(ForegroundColorSpan(Color.parseColor("#16A34A")), 0, length, 0)
        }

        val subtitle = if (call.isVideo) {
            "📹 Cuộc gọi Video LỏChat đang đổ chuông..."
        } else {
            "📞 Cuộc gọi Thoại LỏChat đang đổ chuông..."
        }
        val channelToUse = if (playSystemRing) CHANNEL_INCOMING_CALLS else CHANNEL_ONGOING_CALLS

        val builder = NotificationCompat.Builder(context, channelToUse)
            .setSmallIcon(smallStatIcon)
            .setLargeIcon(avatarBmp)
            .setContentTitle(peerTitle)
            .setContentText(subtitle)
            .setSubText(if (call.isVideo) "Cuộc gọi Video đến" else "Cuộc gọi Thoại đến")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(if (playSystemRing) NotificationCompat.DEFAULT_ALL else 0)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPi)
            .setFullScreenIntent(fullScreenPi, true)
            .setTimeoutAfter(60_000L)
            .addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_call_decline,
                    declineLabel,
                    declinePi,
                ).build()
            )
            .addAction(
                NotificationCompat.Action.Builder(
                    smallStatIcon,
                    answerLabel,
                    answerPi,
                ).build()
            )

        if (call.isVideo) {
            val answerAudioIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_CALL_ANSWER
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_ROOM_ID, call.roomId)
                putExtra(EXTRA_CALL_ID, call.callId)
                putExtra(EXTRA_CALL_WITH_VIDEO, false)
            }
            val answerAudioPi = PendingIntent.getActivity(
                context,
                CALL_NOTIFICATION_ID + 3,
                answerAudioIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_stat_call,
                    "Chỉ thoại",
                    answerAudioPi,
                ).build()
            )
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(CALL_NOTIFICATION_ID, builder.build())
        }
    }

    fun showMissedCallNotification(peerName: String, roomId: String, isVideo: Boolean, timestamp: Long) {
        if (!hasNotificationPermission()) return
        ensureChannelsCreated()
        val cleanPeer = peerName.ifBlank { "Người dùng LỏChat" }
        val avatarBmp = resolveCallerCircularAvatar(cleanPeer, roomId)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROOM_ID, roomId)
        }
        val missedNotifId = 8000 + (roomId.hashCode() and 0x7FFFFFFF) % 950
        val openPi = PendingIntent.getActivity(
            context,
            missedNotifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val kindText = if (isVideo) "Cuộc gọi Video nhỡ" else "Cuộc gọi Thoại nhỡ"
        val notif = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_call_decline)
            .setLargeIcon(avatarBmp)
            .setContentTitle(cleanPeer)
            .setContentText("📞 $kindText — Bấm để gọi lại hoặc nhắn tin")
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setWhen(timestamp)
            .setShowWhen(true)
            .setContentIntent(openPi)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(missedNotifId, notif)
        }
    }

    /**
     * Native Framework `Notification.CallStyle.forOngoingCall` with Monochrome Vector Icon + Live Chronometer
     * + `POST_PROMOTED_NOTIFICATIONS`: Docks directly into Xiaomi Super Island / Android Status Bar Call Pill
     * showing the live ticking call duration (`00:15`, `00:16`...) when leaving the app!
     */
    fun buildOngoingCallNotification(call: ActiveCallSession, isMicMuted: Boolean): Notification {
        ensureChannelsCreated()
        val peerTitle = call.peerName.ifBlank { call.roomName.ifBlank { "Cuộc gọi LỏChat" } }
        val avatarBmp = resolveCallerCircularAvatar(peerTitle, call.peerUserId ?: call.callId)
        val avatarIcon = Icon.createWithBitmap(avatarBmp)
        val smallStatIcon = if (call.isVideo) R.drawable.ic_stat_videocam else R.drawable.ic_stat_call

        val openCallIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROOM_ID, call.roomId)
        }
        val openCallPi = PendingIntent.getActivity(
            context,
            CALL_NOTIFICATION_ID + 4,
            openCallIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val hangupIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_CALL_HANGUP
            putExtra(EXTRA_CALL_ID, call.callId)
        }
        val hangupPi = PendingIntent.getBroadcast(
            context,
            CALL_NOTIFICATION_ID + 5,
            hangupIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val muteIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_CALL_TOGGLE_MUTE
            putExtra(EXTRA_CALL_ID, call.callId)
        }
        val mutePi = PendingIntent.getBroadcast(
            context,
            CALL_NOTIFICATION_ID + 6,
            muteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val isConnected = call.connectedAtMs != null
        val baseTimeMs = call.connectedAtMs ?: call.startedAtMs
        val statusText = when {
            isConnected && call.isVideo -> "Đang gọi Video"
            isConnected -> "Đang gọi Thoại"
            else -> "Đang kết nối cuộc gọi..."
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val nativeCaller = android.app.Person.Builder()
                .setName(peerTitle)
                .setIcon(avatarIcon)
                .setImportant(true)
                .build()

            val nativeCallStyle = Notification.CallStyle.forOngoingCall(nativeCaller, hangupPi)
                .setIsVideo(call.isVideo)

            val builder = Notification.Builder(context, CHANNEL_ONGOING_CALLS)
                .setSmallIcon(smallStatIcon)
                .setLargeIcon(avatarIcon)
                .setContentTitle(peerTitle)
                .setContentText(statusText)
                .setStyle(nativeCallStyle)
                .setCategory(Notification.CATEGORY_CALL)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setColorized(false)
                .setShowWhen(true)
                .setWhen(baseTimeMs)
                .setUsesChronometer(isConnected)
                .setContentIntent(openCallPi)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(context, android.R.drawable.ic_btn_speak_now),
                        if (isMicMuted) "Bật Mic" else "Tắt Mic",
                        mutePi,
                    ).build()
                )

            applyDynamicIslandAndPromotionExtras(
                builder = builder,
                call = call,
                isIncoming = false,
                shortStatus = if (isConnected) "" else "Đang gọi",
            )
            return builder.build()
        }

        val compatCaller = Person.Builder().setName(peerTitle).setImportant(true).build()
        return NotificationCompat.Builder(context, CHANNEL_ONGOING_CALLS)
            .setSmallIcon(smallStatIcon)
            .setLargeIcon(avatarBmp)
            .setContentTitle(peerTitle)
            .setContentText(statusText)
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(compatCaller, hangupPi).setIsVideo(call.isVideo))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setWhen(baseTimeMs)
            .setUsesChronometer(isConnected)
            .setContentIntent(openCallPi)
            .build()
    }

    fun showIncomingMessageNotification(alert: IncomingMessageNotification) {
        if (!hasNotificationPermission()) return

        val lines = roomConversationLines.getOrPut(alert.roomId) { ArrayList() }
        synchronized(lines) {
            lines.add(BufferedLine(alert.senderName, alert.messagePreview, alert.timestamp))
            while (lines.size > 6) {
                lines.removeAt(0)
            }
        }

        val notifId = notificationIdForRoom(alert.roomId)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ROOM_ID, alert.roomId)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val remoteInput = RemoteInput.Builder(KEY_TEXT_REPLY)
            .setLabel("Trả lời ${alert.roomName}...")
            .build()
        val replyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_DIRECT_REPLY
            putExtra(EXTRA_OPEN_ROOM_ID, alert.roomId)
        }
        val replyPendingFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId + 10_000,
            replyIntent,
            replyPendingFlags,
        )
        val replyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            "Trả lời",
            replyPendingIntent,
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .build()

        val readIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_MARK_READ
            putExtra(EXTRA_OPEN_ROOM_ID, alert.roomId)
        }
        val readPendingIntent = PendingIntent.getBroadcast(
            context,
            notifId + 20_000,
            readIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val markReadAction = NotificationCompat.Action.Builder(
            android.R.drawable.checkbox_on_background,
            "Đã đọc",
            readPendingIntent,
        ).build()

        val mePerson = Person.Builder().setName("Bạn").build()
        val messagingStyle = NotificationCompat.MessagingStyle(mePerson)
            .setGroupConversation(!alert.isDirect)
        if (!alert.isDirect) {
            messagingStyle.conversationTitle = alert.roomName
        }

        val snapshot = synchronized(lines) { lines.toList() }
        snapshot.forEach { item ->
            val senderPerson = Person.Builder().setName(item.senderName).build()
            messagingStyle.addMessage(item.text, item.timestamp, senderPerson)
        }

        val channelId = if (alert.isMentionOrRoomAlert) CHANNEL_MENTIONS else CHANNEL_MESSAGES
        val publicFallback = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle("LỏChat")
            .setContentText("Bạn có tin nhắn mới")
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .build()

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setContentTitle(if (alert.isDirect) alert.senderName else "${alert.senderName} • ${alert.roomName}")
            .setContentText(alert.messagePreview)
            .setStyle(messagingStyle)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicFallback)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(replyAction)
            .addAction(markReadAction)
            .setWhen(alert.timestamp)
            .setShowWhen(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        }
    }

    fun cancelCallNotification() {
        runCatching {
            NotificationManagerCompat.from(context).cancel(CALL_NOTIFICATION_ID)
        }
    }

    fun clearRoomNotification(roomId: String) {
        roomConversationLines.remove(roomId)
        runCatching {
            NotificationManagerCompat.from(context).cancel(notificationIdForRoom(roomId))
        }
    }

    fun notificationIdForRoom(roomId: String): Int =
        1000 + (roomId.hashCode() and 0x7FFFFFFF) % 8000
}
