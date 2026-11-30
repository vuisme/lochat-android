package com.chguard.lochat.android.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.chguard.lochat.android.LoChatApp
import com.chguard.lochat.android.data.SecureSessionStore
import com.chguard.lochat.android.data.model.MessageContent
import com.chguard.lochat.android.data.model.PlatformProfile
import com.chguard.lochat.android.data.model.ScheduledMessageItem
import com.chguard.lochat.android.data.model.ScheduledMessageStatus
import com.chguard.lochat.android.data.model.TimelineMessage
import com.chguard.lochat.android.data.network.MatrixClientEngine
import com.chguard.lochat.android.data.network.PlatformSessionController
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ScheduledMessageManager(
    private val appContext: Context,
    private val sessionStore: SecureSessionStore,
    private val platformController: PlatformSessionController,
    private val matrixEngine: MatrixClientEngine,
) {
    private val mutex = Mutex()
    private val activeDispatchIds = ConcurrentHashMap.newKeySet<String>()
    private val _scheduledMessages = MutableStateFlow<List<ScheduledMessageItem>>(emptyList())
    val scheduledMessages: StateFlow<List<ScheduledMessageItem>> = _scheduledMessages.asStateFlow()

    suspend fun initialize() {
        val now = System.currentTimeMillis()
        val loaded = mutex.withLock {
            loadAndRecoverLocked(now)
        }
        loaded.forEach { item ->
            if (item.status == ScheduledMessageStatus.PENDING && item.scheduledAtMs > now + 5_000L) {
                armAlarmAndWork(item)
            }
        }
        if (loaded.any { it.status == ScheduledMessageStatus.PENDING && it.scheduledAtMs <= now + 5_000L }) {
            dispatchDueMessages()
        }
    }

    suspend fun refreshFromStore() {
        val now = System.currentTimeMillis()
        val loaded = mutex.withLock {
            loadAndRecoverLocked(now)
        }
        if (loaded.any { it.status == ScheduledMessageStatus.PENDING && it.scheduledAtMs <= now + 5_000L }) {
            dispatchDueMessages()
        }
    }

    suspend fun hasScheduledItem(id: String): Boolean = mutex.withLock {
        sessionStore.loadScheduledMessages().any { it.id == id }
    }

    suspend fun schedule(item: ScheduledMessageItem) {
        val normalized = item.copy(
            status = ScheduledMessageStatus.PENDING,
            lastError = null,
        )
        withContext(NonCancellable) {
            mutex.withLock {
                val base = sessionStore.loadScheduledMessages()
                val updated = (base.filterNot { it.id == normalized.id } + normalized)
                    .sortedBy { it.scheduledAtMs }
                _scheduledMessages.value = updated
                sessionStore.saveScheduledMessages(updated)
            }
        }
        armAlarmAndWork(normalized)
    }

    suspend fun reschedule(id: String, newScheduledAtMs: Long) {
        var updatedTarget: ScheduledMessageItem? = null
        withContext(NonCancellable) {
            mutex.withLock {
                val base = sessionStore.loadScheduledMessages()
                val updated = base.map { item ->
                    if (item.id == id) {
                        item.copy(
                            scheduledAtMs = newScheduledAtMs,
                            status = ScheduledMessageStatus.PENDING,
                            lastError = null,
                        ).also { updatedTarget = it }
                    } else {
                        item
                    }
                }.sortedBy { it.scheduledAtMs }
                _scheduledMessages.value = updated
                sessionStore.saveScheduledMessages(updated)
            }
        }
        updatedTarget?.let {
            cancelAlarmAndWork(it.id)
            armAlarmAndWork(it)
        }
    }

    suspend fun cancel(id: String) {
        withContext(NonCancellable) {
            mutex.withLock {
                val base = sessionStore.loadScheduledMessages()
                val updated = base.filterNot { it.id == id }
                _scheduledMessages.value = updated
                sessionStore.saveScheduledMessages(updated)
            }
        }
        cancelAlarmAndWork(id)
    }

    suspend fun sendNow(id: String): Result<String> {
        val savedSession = sessionStore.loadSession()
            ?: return Result.failure(IllegalStateException("Chưa đăng nhập."))
        val profile = PlatformProfile.fromConcreteWire(savedSession.platformProfile)
        platformController.lockEffectiveProfile(profile)

        val target = mutex.withLock {
            val base = sessionStore.loadScheduledMessages()
            val found = base.firstOrNull { it.id == id }
                ?: return Result.failure(IllegalStateException("Không tìm thấy tin nhắn hẹn giờ."))
            if (!activeDispatchIds.add(id)) {
                return Result.failure(IllegalStateException("Tin nhắn đang được gửi."))
            }
            val updated = base.map {
                if (it.id == id) it.copy(status = ScheduledMessageStatus.SENDING, lastError = null) else it
            }
            _scheduledMessages.value = updated
            sessionStore.saveScheduledMessages(updated)
            found
        }

        val res = try {
            matrixEngine.sendScheduledTextMessageNow(savedSession, target)
        } finally {
            activeDispatchIds.remove(id)
        }

        res.fold(
            onSuccess = {
                withContext(NonCancellable) {
                    mutex.withLock {
                        val base = sessionStore.loadScheduledMessages()
                        val updated = base.filterNot { it.id == id }
                        _scheduledMessages.value = updated
                        sessionStore.saveScheduledMessages(updated)
                    }
                }
                cancelAlarmAndWork(id)
            },
            onFailure = { err ->
                withContext(NonCancellable) {
                    mutex.withLock {
                        val base = sessionStore.loadScheduledMessages()
                        val updated = base.map {
                            if (it.id == id) {
                                it.copy(
                                    status = ScheduledMessageStatus.FAILED,
                                    lastError = err.message ?: "Lỗi kết nối",
                                )
                            } else {
                                it
                            }
                        }
                        _scheduledMessages.value = updated
                        sessionStore.saveScheduledMessages(updated)
                    }
                }
            },
        )
        return res
    }

    suspend fun clearAll() {
        val existing = withContext(NonCancellable) {
            mutex.withLock {
                val prev = sessionStore.loadScheduledMessages()
                _scheduledMessages.value = emptyList()
                sessionStore.saveScheduledMessages(emptyList())
                prev
            }
        }
        existing.forEach { cancelAlarmAndWork(it.id) }
    }

    suspend fun reconcileWithTimelines(timelines: Map<String, List<TimelineMessage>>) {
        if (_scheduledMessages.value.isEmpty() || timelines.isEmpty()) return
        val removedIds = withContext(NonCancellable) {
            mutex.withLock {
                val base = sessionStore.loadScheduledMessages().sortedBy { it.scheduledAtMs }
                if (base.isEmpty()) {
                    _scheduledMessages.value = emptyList()
                    return@withLock emptySet()
                }
                val matched = findAlreadySentIds(
                    scheduled = base,
                    timelines = timelines,
                    activeIds = activeDispatchIds,
                    nowMs = System.currentTimeMillis(),
                )
                if (matched.isEmpty()) return@withLock emptySet()
                val updated = base.filterNot { matched.contains(it.id) }
                _scheduledMessages.value = updated
                sessionStore.saveScheduledMessages(updated)
                matched
            }
        }
        removedIds.forEach { cancelAlarmAndWork(it) }
    }

    suspend fun dispatchDueMessages(
        forceSendId: String? = null,
        runningFromWorkerId: String? = null,
    ): Int {
        val savedSession = sessionStore.loadSession() ?: return 0
        val profile = PlatformProfile.fromConcreteWire(savedSession.platformProfile)
        platformController.lockEffectiveProfile(profile)

        val dueItems = mutex.withLock {
            val now = System.currentTimeMillis()
            val base = sessionStore.loadScheduledMessages().sortedBy { it.scheduledAtMs }
            val targets = base.filter { item ->
                !activeDispatchIds.contains(item.id) &&
                    (item.id == forceSendId || (item.status != ScheduledMessageStatus.SENDING && item.scheduledAtMs <= now + 5_000L))
            }
            if (targets.isEmpty()) {
                _scheduledMessages.value = base
                return@withLock emptyList()
            }
            val dueIds = HashSet<String>(targets.size)
            targets.forEach { item ->
                if (activeDispatchIds.add(item.id)) {
                    dueIds.add(item.id)
                }
            }
            if (dueIds.isEmpty()) {
                _scheduledMessages.value = base
                return@withLock emptyList()
            }
            val marked = base.map {
                if (dueIds.contains(it.id)) it.copy(status = ScheduledMessageStatus.SENDING, lastError = null) else it
            }
            _scheduledMessages.value = marked
            sessionStore.saveScheduledMessages(marked)
            targets.filter { dueIds.contains(it.id) }
        }

        if (dueItems.isEmpty()) return 0

        var sentCount = 0
        for (item in dueItems) {
            val result = try {
                matrixEngine.sendScheduledTextMessageNow(savedSession, item)
            } finally {
                activeDispatchIds.remove(item.id)
            }

            if (result.isSuccess) {
                sentCount++
                withContext(NonCancellable) {
                    mutex.withLock {
                        val latest = sessionStore.loadScheduledMessages()
                        val updated = latest.filterNot { it.id == item.id }
                        _scheduledMessages.value = updated
                        sessionStore.saveScheduledMessages(updated)
                    }
                }
                if (runningFromWorkerId == item.id) {
                    cancelAlarmOnly(item.id)
                } else {
                    cancelAlarmAndWork(item.id)
                }
            } else {
                val errMsg = result.exceptionOrNull()?.message ?: "Đang chờ có mạng để gửi lại"
                withContext(NonCancellable) {
                    mutex.withLock {
                        val latest = sessionStore.loadScheduledMessages()
                        val updated = latest.map {
                            if (it.id == item.id) {
                                it.copy(status = ScheduledMessageStatus.FAILED, lastError = errMsg)
                            } else {
                                it
                            }
                        }
                        _scheduledMessages.value = updated
                        sessionStore.saveScheduledMessages(updated)
                    }
                }
                if (runningFromWorkerId != item.id) {
                    enqueueNetworkRetryWork(item.id)
                }
            }
        }
        return sentCount
    }

    private suspend fun loadAndRecoverLocked(now: Long): List<ScheduledMessageItem> {
        val raw = sessionStore.loadScheduledMessages().sortedBy { it.scheduledAtMs }
        var changed = false
        val recovered = raw.map { item ->
            if (item.status == ScheduledMessageStatus.SENDING && !activeDispatchIds.contains(item.id)) {
                changed = true
                if ((now - item.scheduledAtMs) <= 5L * 60_000L) {
                    item.copy(status = ScheduledMessageStatus.PENDING, lastError = null)
                } else {
                    item.copy(
                        status = ScheduledMessageStatus.FAILED,
                        lastError = "Không xác nhận được trạng thái gửi (bấm Hủy nếu tin đã gửi)",
                    )
                }
            } else {
                item
            }
        }
        if (changed) {
            sessionStore.saveScheduledMessages(recovered)
        }
        _scheduledMessages.value = recovered
        return recovered
    }

    private fun armAlarmAndWork(item: ScheduledMessageItem) {
        val now = System.currentTimeMillis()
        val triggerAtMs = item.scheduledAtMs.coerceAtLeast(now + 1_000L)

        runCatching {
            val am = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return@runCatching
            val pi = alarmPendingIntent(item.id)
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        }

        runCatching {
            val delayMs = (triggerAtMs - now).coerceAtLeast(0L)
            val req = OneTimeWorkRequestBuilder<LoChatScheduledMessageWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(Data.Builder().putString(KEY_SCHEDULED_ID, item.id).build())
                .build()
            WorkManager.getInstance(appContext).enqueueUniqueWork(
                workName(item.id),
                ExistingWorkPolicy.REPLACE,
                req,
            )
        }
    }

    private fun enqueueNetworkRetryWork(id: String) {
        runCatching {
            val req = OneTimeWorkRequestBuilder<LoChatScheduledMessageWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(15, TimeUnit.SECONDS)
                .setInputData(Data.Builder().putString(KEY_SCHEDULED_ID, id).build())
                .build()
            WorkManager.getInstance(appContext).enqueueUniqueWork(
                workName(id),
                ExistingWorkPolicy.REPLACE,
                req,
            )
        }
    }

    private fun cancelAlarmOnly(id: String) {
        runCatching {
            val am = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am?.cancel(alarmPendingIntent(id))
        }
    }

    private fun cancelAlarmAndWork(id: String) {
        cancelAlarmOnly(id)
        runCatching {
            WorkManager.getInstance(appContext).cancelUniqueWork(workName(id))
        }
    }

    private fun alarmPendingIntent(id: String): PendingIntent {
        val intent = Intent(appContext, LoChatScheduledMessageReceiver::class.java).apply {
            action = ACTION_FIRE_SCHEDULED_MESSAGE
            putExtra(EXTRA_SCHEDULED_ID, id)
        }
        return PendingIntent.getBroadcast(
            appContext,
            alarmRequestCode(id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun alarmRequestCode(id: String): Int =
        30_000 + (id.hashCode() and 0x7FFF)

    private fun workName(id: String): String = "lochat_sched_$id"

    companion object {
        const val ACTION_FIRE_SCHEDULED_MESSAGE = "com.chguard.lochat.android.ACTION_FIRE_SCHEDULED_MESSAGE"
        const val EXTRA_SCHEDULED_ID = "extra_scheduled_message_id"
        const val KEY_SCHEDULED_ID = "scheduled_id"

        internal fun findAlreadySentIds(
            scheduled: List<ScheduledMessageItem>,
            timelines: Map<String, List<TimelineMessage>>,
            activeIds: Set<String> = emptySet(),
            nowMs: Long = System.currentTimeMillis(),
        ): Set<String> {
            val matched = HashSet<String>()
            for (item in scheduled) {
                if (activeIds.contains(item.id)) continue
                if (item.status == ScheduledMessageStatus.PENDING && item.scheduledAtMs > nowMs + 15_000L) continue
                val targetText = item.text.trim()
                if (targetText.isEmpty()) continue
                val roomMsgs = timelines[item.roomId] ?: continue
                val alreadySent = roomMsgs.any { msg ->
                    msg.isOutgoing &&
                        !msg.eventId.startsWith("local:") &&
                        msg.timestamp >= item.scheduledAtMs - 15_000L &&
                        (msg.content as? MessageContent.Text)?.body?.trim() == targetText
                }
                if (alreadySent) {
                    matched.add(item.id)
                }
            }
            return matched
        }
    }
}

class LoChatScheduledMessageReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? LoChatApp ?: return
        val manager = app.container.scheduledMessageManager
        val pending = goAsync()
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LoChat:ScheduledMsg")?.apply {
            setReferenceCounted(false)
            runCatching { acquire(15_000L) }
        }

        val action = intent?.action.orEmpty()
        val targetId = intent?.getStringExtra(ScheduledMessageManager.EXTRA_SCHEDULED_ID)

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_LOCKED_BOOT_COMPLETED,
                    "android.intent.action.QUICKBOOT_POWERON",
                    "com.htc.intent.action.QUICKBOOT_POWERON",
                    Intent.ACTION_MY_PACKAGE_REPLACED, -> {
                        manager.initialize()
                    }
                    else -> {
                        val dispatched = manager.dispatchDueMessages(forceSendId = targetId)
                        if (dispatched == 0 && !targetId.isNullOrBlank() && manager.hasScheduledItem(targetId)) {
                            // If still offline at exact trigger minute, ensure expedited WorkManager fires when network connects
                            val req = OneTimeWorkRequestBuilder<LoChatScheduledMessageWorker>()
                                .setConstraints(
                                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                                )
                                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                                .setInputData(
                                    Data.Builder().putString(ScheduledMessageManager.KEY_SCHEDULED_ID, targetId).build()
                                )
                                .build()
                            runCatching {
                                WorkManager.getInstance(context).enqueueUniqueWork(
                                    "lochat_sched_$targetId",
                                    ExistingWorkPolicy.REPLACE,
                                    req,
                                )
                            }
                        }
                    }
                }
            } finally {
                runCatching {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                }
                pending.finish()
            }
        }
    }
}

class LoChatScheduledMessageWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? LoChatApp ?: return Result.success()
        val targetId = inputData.getString(ScheduledMessageManager.KEY_SCHEDULED_ID)
        app.container.scheduledMessageManager.dispatchDueMessages(
            forceSendId = targetId,
            runningFromWorkerId = targetId,
        )
        return Result.success()
    }
}
