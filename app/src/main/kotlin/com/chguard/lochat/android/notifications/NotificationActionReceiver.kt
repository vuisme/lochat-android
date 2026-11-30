package com.chguard.lochat.android.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.chguard.lochat.android.LoChatApp
import com.chguard.lochat.android.service.LoChatCallService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? LoChatApp ?: return
        val container = app.container
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (container.matrixEngine.currentSession == null) {
                    container.ensureBackgroundSyncAlive(pokeSocket = false)
                }
                when (intent.action) {
                    LoChatNotificationManager.ACTION_CALL_DECLINE,
                    LoChatNotificationManager.ACTION_CALL_HANGUP, -> {
                        container.matrixEngine.endOrRejectCall()
                        container.notificationManager.cancelCallNotification()
                        LoChatCallService.stop(context)
                    }

                    LoChatNotificationManager.ACTION_CALL_TOGGLE_MUTE -> {
                        container.toggleActiveCallMicMute()
                    }

                    LoChatNotificationManager.ACTION_DIRECT_REPLY -> {
                        val roomId = intent.getStringExtra(LoChatNotificationManager.EXTRA_OPEN_ROOM_ID)
                            ?.takeIf { it.isNotBlank() } ?: return@launch
                        val replyText = RemoteInput.getResultsFromIntent(intent)
                            ?.getCharSequence(LoChatNotificationManager.KEY_TEXT_REPLY)
                            ?.toString()
                            ?.trim()
                        if (!replyText.isNullOrEmpty()) {
                            container.matrixEngine.sendTextMessage(roomId = roomId, text = replyText)
                            container.matrixEngine.markRoomRead(roomId)
                        }
                        container.notificationManager.clearRoomNotification(roomId)
                    }

                    LoChatNotificationManager.ACTION_MARK_READ -> {
                        val roomId = intent.getStringExtra(LoChatNotificationManager.EXTRA_OPEN_ROOM_ID)
                            ?.takeIf { it.isNotBlank() } ?: return@launch
                        container.matrixEngine.markRoomRead(roomId)
                        container.notificationManager.clearRoomNotification(roomId)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
