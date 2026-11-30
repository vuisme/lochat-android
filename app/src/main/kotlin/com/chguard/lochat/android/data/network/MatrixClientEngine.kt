package com.chguard.lochat.android.data.network

import com.chguard.lochat.android.data.SecureSessionStore
import com.chguard.lochat.android.data.crypto.MatrixCryptoEngine
import com.chguard.lochat.android.data.model.ActiveCallSession
import com.chguard.lochat.android.data.model.CallDirection
import com.chguard.lochat.android.data.model.CallHistoryOutcome
import com.chguard.lochat.android.data.model.CallLifecycleState
import com.chguard.lochat.android.data.model.E2eeStatus
import com.chguard.lochat.android.data.model.EncryptedFileInfo
import com.chguard.lochat.android.data.model.IceCandidateWire
import com.chguard.lochat.android.data.model.IncomingMessageNotification
import com.chguard.lochat.android.data.model.InlineHtmlImage
import com.chguard.lochat.android.data.model.LoggedDeviceInfo
import com.chguard.lochat.android.data.model.MediaGalleryItem
import com.chguard.lochat.android.data.model.MentionCandidate
import com.chguard.lochat.android.data.model.MessageContent
import com.chguard.lochat.android.data.model.PollOption
import com.chguard.lochat.android.data.model.PresenceState
import com.chguard.lochat.android.data.model.ReadReceiptUser
import com.chguard.lochat.android.data.model.isBareOfflinePresenceStub
import com.chguard.lochat.android.data.model.parseMatrixPresence
import com.chguard.lochat.android.data.model.ReplyPreview
import com.chguard.lochat.android.data.model.RoomDecryptRetrySummary
import com.chguard.lochat.android.data.model.RoomMember
import com.chguard.lochat.android.data.model.RoomSummary
import com.chguard.lochat.android.data.model.ScheduledMessageItem
import com.chguard.lochat.android.data.model.SendStatus
import com.chguard.lochat.android.data.model.SyncStatus
import com.chguard.lochat.android.data.model.TimelineMessage
import com.chguard.lochat.android.data.model.TurnServerConfig
import com.chguard.lochat.android.data.model.UserDeviceSecurityInfo
import com.chguard.lochat.android.data.model.UserSession
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class MatrixClientEngine(
    private val httpClient: OkHttpClient,
    private val syncHttpClient: OkHttpClient,
    private val cryptoEngine: MatrixCryptoEngine,
    private val sessionStore: SecureSessionStore,
) {
    companion object {
        const val MEDIA_PARAM_KEY = "_lochat_k"
        const val MEDIA_PARAM_IV = "_lochat_iv"
        const val MEDIA_PARAM_SHA = "_lochat_sha"
        const val MEDIA_PARAM_MIME = "_lochat_mime"

        internal fun isHistoryExhausted(
            chunkSize: Int,
            fromToken: String,
            endToken: String?,
            containsRoomCreate: Boolean,
        ): Boolean =
            chunkSize == 0 ||
                endToken.isNullOrBlank() ||
                endToken == fromToken ||
                containsRoomCreate

        internal fun isMatrixPresenceDisabledForHost(homeserverUrl: String): Boolean {
            val host = runCatching { java.net.URI(homeserverUrl.trim()).host }
                .getOrNull()
                ?.lowercase()
                ?: homeserverUrl.trim().removePrefix("https://").removePrefix("http://")
                    .substringBefore('/').substringBefore(':').lowercase()
            return host == "lochat.com" || host.endsWith(".lochat.com")
        }

        /**
         * Builds the `m.sticker` JSON content matching official LoChat / Dimension (`sendStickerMessage`
         * in `webapp.asar`): always uses top-level `url` + `info.thumbnail_url` (`mxc://...`) even
         * inside Megolm E2EE rooms so iOS, Web, Desktop, and Android render `.tgs` and `image/gif`
         * stickers natively instead of falling back to a file download card.
         */
        internal fun buildStickerEventPayload(
            body: String,
            mxcUri: String,
            mimeType: String,
            sizeBytes: Int,
            width: Int,
            height: Int,
            thumbnailMxcUri: String = mxcUri,
            thumbnailMimeType: String = mimeType,
            thumbnailSizeBytes: Int = sizeBytes,
        ): JsonObject = buildJsonObject {
            put("body", JsonPrimitive(body))
            put("url", JsonPrimitive(mxcUri))
            put(
                "info",
                buildJsonObject {
                    put("mimetype", JsonPrimitive(mimeType))
                    put("size", JsonPrimitive(sizeBytes))
                    put("w", JsonPrimitive(width.coerceAtLeast(64)))
                    put("h", JsonPrimitive(height.coerceAtLeast(64)))
                    put("thumbnail_url", JsonPrimitive(thumbnailMxcUri))
                    put(
                        "thumbnail_info",
                        buildJsonObject {
                            put("mimetype", JsonPrimitive(thumbnailMimeType))
                            put("size", JsonPrimitive(thumbnailSizeBytes))
                            put("w", JsonPrimitive(width.coerceAtLeast(64)))
                            put("h", JsonPrimitive(height.coerceAtLeast(64)))
                        }
                    )
                }
            )
        }

        private val LoChatUserPermalinkRegex = Regex(
            """https?://(?:[a-zA-Z0-9.-]*\.)?lochat\.com/#/(?:user/)?((?:@|%40)[^/?#"&\s<>()]+)""",
            RegexOption.IGNORE_CASE,
        )
        private val LoChatRoomPermalinkRegex = Regex(
            """https?://(?:[a-zA-Z0-9.-]*\.)?lochat\.com/#/(?:room/)?((?:!|#|%21|%23)[^/?#"&\s<>()]+)""",
            RegexOption.IGNORE_CASE,
        )
        private val MatrixToEntityRegex = Regex(
            """https?://matrix\.to/#/((?:@|!|#|%40|%21|%23)[^/?#"&\s<>()]+)""",
            RegexOption.IGNORE_CASE,
        )
        private val MarkdownMentionLinkRegex = Regex(
            """\[([^\]]+)]\((https?://(?:(?:[a-zA-Z0-9.-]*\.)?lochat\.com|matrix\.to)/#/[^)\s]+)\)""",
            RegexOption.IGNORE_CASE,
        )
        private val ParenMentionLinkRegex = Regex(
            """([^\s()<>]+(?:\s+[^\s()<>]+){0,3})\s*\((https?://(?:(?:[a-zA-Z0-9.-]*\.)?lochat\.com|matrix\.to)/#/(?:user/)?(?:@|%40)[^)\s]+)\)""",
            RegexOption.IGNORE_CASE,
        )
        private val HtmlAnchorMentionRegex = Regex(
            """<a\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE,
        )
        private val MxReplyBlockRegex = Regex("""<mx-reply>[\s\S]*?</mx-reply>""", RegexOption.IGNORE_CASE)
        private val AllHtmlTagsRegex = Regex("""<[^>]+>""")

        fun extractLoChatOrMatrixTarget(rawUrl: String): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return null
            val rawCaptured = LoChatUserPermalinkRegex.find(trimmed)?.groupValues?.get(1)
                ?: LoChatRoomPermalinkRegex.find(trimmed)?.groupValues?.get(1)
                ?: MatrixToEntityRegex.find(trimmed)?.groupValues?.get(1)
                ?: return null
            val decoded = runCatching { URLDecoder.decode(rawCaptured, Charsets.UTF_8.name()) }
                .getOrDefault(rawCaptured)
                .trim()
            return decoded.takeIf { it.startsWith("@") || it.startsWith("!") || it.startsWith("#") }
        }

        fun stripMxReplyHtml(html: String?): String? {
            if (html.isNullOrBlank()) return null
            val stripped = html.replace(MxReplyBlockRegex, "").trim()
            return stripped.takeIf { it.isNotEmpty() }
        }

        fun stripMatrixReplyFallbackText(body: String): String {
            val lines = body.lines()
            if (lines.firstOrNull()?.trimStart()?.startsWith(">") != true) return body
            val remaining = lines.dropWhile { it.trimStart().startsWith(">") }
            val trimmed = if (remaining.firstOrNull()?.isBlank() == true) remaining.drop(1) else remaining
            return trimmed.joinToString("\n").trim().ifBlank { body }
        }

        fun cleanBodyLinksAndMentions(
            rawText: String,
            nameResolver: (String) -> String = { uid -> uid.removePrefix("@").substringBefore(":") },
        ): String {
            if (rawText.isBlank()) return rawText
            var out = stripMatrixReplyFallbackText(rawText.replace(MxReplyBlockRegex, ""))

            // 1. HTML <a href="https://app.lochat.com/#/user/@...">Name</a> -> @Name
            if (out.contains("<a", ignoreCase = true)) {
                out = HtmlAnchorMentionRegex.replace(out) { m ->
                    val href = m.groupValues[1]
                    val innerText = m.groupValues[2].replace(AllHtmlTagsRegex, "").trim()
                    val entity = extractLoChatOrMatrixTarget(href)
                    when {
                        entity != null && entity.startsWith("@") -> {
                            val cleanLabel = if (innerText.isNotBlank() && !innerText.startsWith("http", true) && !innerText.startsWith("@00")) {
                                innerText.removePrefix("@")
                            } else {
                                nameResolver(entity).removePrefix("@")
                            }
                            "@$cleanLabel"
                        }
                        innerText.isNotBlank() -> innerText
                        else -> m.value
                    }
                }
            }

            // 2. Markdown [Name](https://app.lochat.com/#/user/@...) -> @Name
            out = MarkdownMentionLinkRegex.replace(out) { m ->
                val label = m.groupValues[1].trim()
                val url = m.groupValues[2]
                val entity = extractLoChatOrMatrixTarget(url)
                if (entity != null && entity.startsWith("@")) {
                    val best = if (label.isNotBlank() && !label.startsWith("http", true)) {
                        label.removePrefix("@")
                    } else {
                        nameResolver(entity).removePrefix("@")
                    }
                    "@$best"
                } else {
                    m.value
                }
            }

            // 3. Name (https://app.lochat.com/#/user/@...) -> @Name
            out = ParenMentionLinkRegex.replace(out) { m ->
                val label = m.groupValues[1].trim()
                val url = m.groupValues[2]
                val entity = extractLoChatOrMatrixTarget(url)
                if (entity != null && entity.startsWith("@")) {
                    "@${label.removePrefix("@")}"
                } else {
                    m.value
                }
            }

            // 4. Bare https://app.lochat.com/#/user/@... or https://matrix.to/#/@... -> @DisplayName
            out = LoChatUserPermalinkRegex.replace(out) { m ->
                val entity = extractLoChatOrMatrixTarget(m.value)
                if (entity != null && entity.startsWith("@")) {
                    "@${nameResolver(entity).removePrefix("@")}"
                } else {
                    m.value
                }
            }
            out = MatrixToEntityRegex.replace(out) { m ->
                val entity = extractLoChatOrMatrixTarget(m.value)
                if (entity != null && entity.startsWith("@")) {
                    "@${nameResolver(entity).removePrefix("@")}"
                } else {
                    m.value
                }
            }

            return out.trim()
        }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateMutex = Mutex()
    private val olmUploadMutex = Mutex()
    private val unlockMutex = Mutex()
    private val outboundE2eeMutex = Mutex()

    @Volatile
    var currentSession: UserSession? = null
        private set

    @Volatile
    var activeForegroundRoomId: String? = null

    @Volatile
    var isAppInForeground: Boolean = false

    @Volatile
    private var presenceEndpointUnsupported: Boolean = false

    @Volatile
    private var serverHasRealPresence: Boolean = false

    var shouldSuppressForegroundRoomAlert: (() -> Boolean)? = null
    var onIncomingAlert: ((IncomingMessageNotification) -> Unit)? = null
    var onMissedCallAlert: ((peerName: String, roomId: String, isVideo: Boolean, timestamp: Long) -> Unit)? = null
    var onRoomMarkedRead: ((String) -> Unit)? = null

    @Volatile
    private var supportsAuthenticatedMediaV11: Boolean = true

    @Volatile
    private var cachedBackupPrivateKey32: ByteArray? = null

    @Volatile
    private var cachedBackupPublicKeyB64: String? = null

    @Volatile
    private var cachedBackupVersion: String? = null

    @Volatile
    private var lastOtkUploadAtMs: Long = 0L

    private var syncJob: Job? = null
    private var sinceToken: String? = null

    @Volatile
    private var activeSyncHttpCall: okhttp3.Call? = null

    @Volatile
    private var syncPokeRequested: Boolean = false

    @Volatile
    var lastSyncSuccessMs: Long = 0L
        private set

    private val _syncStatus = MutableStateFlow(SyncStatus.IDLE)
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    private val _e2eeStatus = MutableStateFlow<E2eeStatus>(E2eeStatus.Locked)
    val e2eeStatus: StateFlow<E2eeStatus> = _e2eeStatus.asStateFlow()

    private val _rooms = MutableStateFlow<List<RoomSummary>>(emptyList())
    val rooms: StateFlow<List<RoomSummary>> = _rooms.asStateFlow()

    private val _timelines = MutableStateFlow<Map<String, List<TimelineMessage>>>(emptyMap())
    val timelines: StateFlow<Map<String, List<TimelineMessage>>> = _timelines.asStateFlow()

    private val _roomMembers = MutableStateFlow<Map<String, List<RoomMember>>>(emptyMap())
    val roomMembers: StateFlow<Map<String, List<RoomMember>>> = _roomMembers.asStateFlow()

    private val _activeCall = MutableStateFlow<ActiveCallSession?>(null)
    val activeCall: StateFlow<ActiveCallSession?> = _activeCall.asStateFlow()

    private val _ignoredUsers = MutableStateFlow<Set<String>>(emptySet())
    val ignoredUsers: StateFlow<Set<String>> = _ignoredUsers.asStateFlow()

    private data class ReactionRecord(
        val eventId: String,
        val targetEventId: String,
        val emoji: String,
        val senderId: String,
    )

    private data class PollVoteRecord(
        val eventId: String,
        val pollEventId: String,
        val senderId: String,
        val answerIds: List<String>,
        val timestamp: Long,
    )

    private data class MutableRoomState(
        val roomId: String,
        var explicitName: String? = null,
        var canonicalAlias: String? = null,
        var topic: String = "",
        var avatarMxc: String = "",
        var isDirect: Boolean = false,
        var isEncrypted: Boolean = false,
        var isPublic: Boolean = false,
        var encryptionCheckedFromServer: Boolean = false,
        var fullMembersLoaded: Boolean = false,
        var isSpace: Boolean = false,
        var isInvite: Boolean = false,
        var unreadCount: Int = 0,
        var highlightCount: Int = 0,
        var joinedMemberCount: Int = 0,
        var invitedMemberCount: Int = 0,
        var heroUserIds: List<String> = emptyList(),
        var pinnedEventIds: List<String> = emptyList(),
        var prevBatchToken: String? = null,
        var hasMoreHistory: Boolean = true,
        var typingUserIds: List<String> = emptyList(),
        val members: MutableMap<String, RoomMember> = LinkedHashMap(),
        val powerLevels: MutableMap<String, Int> = HashMap(),
        val events: LinkedHashMap<String, TimelineMessage> = LinkedHashMap(),
        val reactionRecordsByEventId: MutableMap<String, ReactionRecord> = LinkedHashMap(),
        val userReadReceipts: MutableMap<String, Pair<String, Long>> = LinkedHashMap(), // userId -> (eventId, ts)
        val pollVoteRecords: MutableMap<String, PollVoteRecord> = LinkedHashMap(),
        val pollEndRecords: MutableMap<String, Long> = HashMap(),
        val callInviteEventByCallId: MutableMap<String, String> = HashMap(),
        val callAnsweredAtByCallId: MutableMap<String, Long> = HashMap(),
        var activeJitsiConferenceId: String? = null,
        var activeJitsiDomain: String = "meet.element.io",
    )

    private data class DeviceTarget(
        val userId: String,
        val deviceId: String,
        val curve25519PubB64: String,
        val ed25519PubB64: String,
    )

    private data class MissingMegolmRef(
        val roomId: String,
        val sessionId: String,
        val senderKey: String,
        val senderUserId: String,
        val requiredIndex: Int? = null,
    )

    private data class UserPresenceRecord(
        val state: PresenceState,
        val currentlyActive: Boolean,
        val lastActiveAgoMs: Long?,
        val updatedAtMs: Long,
    )

    private val roomStates = ConcurrentHashMap<String, MutableRoomState>()
    private val directRoomIds = ConcurrentHashMap.newKeySet<String>()
    private val directRoomPartner = ConcurrentHashMap<String, String>() // roomId -> partnerUserId
    private val mutedRoomIds = ConcurrentHashMap.newKeySet<String>()
    private val globalProfiles = ConcurrentHashMap<String, Pair<String, String>>() // userId -> (displayName, avatarMxc)
    private val customUsernames = ConcurrentHashMap<String, String>() // userId -> custom username without '@'
    private val checkedCustomUsernames = ConcurrentHashMap.newKeySet<String>() // userIds already queried this session
    private val userPresenceMap = ConcurrentHashMap<String, UserPresenceRecord>()
    private val userLastActivityMs = ConcurrentHashMap<String, Long>()
    private val inFlightProfileFetches = ConcurrentHashMap.newKeySet<String>()

    private val activeUserEventTypes = setOf(
        "m.room.message",
        "m.room.encrypted",
        "m.sticker",
        "m.reaction",
        "m.room.redaction",
        "org.matrix.msc3381.poll.start",
        "org.matrix.msc3381.poll.response",
        "org.matrix.msc3381.poll.end",
        "m.call.invite",
        "m.call.answer",
        "m.call.candidates",
        "m.call.hangup",
        "m.call.reject",
    )

    private fun recordUserActivityLocked(
        userId: String,
        timestampMs: Long,
        touchedRoomIds: MutableSet<String>?,
    ) {
        if (!userId.startsWith("@") || timestampMs <= 0L) return
        val clamped = timestampMs.coerceAtMost(System.currentTimeMillis())
        val prev = userLastActivityMs[userId] ?: 0L
        if (clamped <= prev) return
        userLastActivityMs[userId] = clamped
        if (touchedRoomIds != null) {
            roomStates.forEach { (rid, rState) ->
                if (directRoomPartner[rid] == userId ||
                    rState.members.containsKey(userId) ||
                    rState.heroUserIds.contains(userId)
                ) {
                    touchedRoomIds.add(rid)
                }
            }
        }
    }
    private val inFlightUsernameFetches = ConcurrentHashMap.newKeySet<String>()
    private val inFlightPresenceFetches = ConcurrentHashMap.newKeySet<String>()
    private val inFlightHistoryLoads = ConcurrentHashMap.newKeySet<String>()
    private val inFlightSessionFetches = ConcurrentHashMap.newKeySet<String>()
    private val wedgedOlmRecoveryCooldownMs = ConcurrentHashMap<String, Long>()
    private val roomKeyRequestCooldownMs = ConcurrentHashMap<String, Long>()
    private val withheldKeyReasons = ConcurrentHashMap<String, String>()
    private val failedOlmPeers = ConcurrentHashMap.newKeySet<String>()
    private val confirmedMissingBackupSessions = ConcurrentHashMap.newKeySet<String>()
    private val confirmedBackupCheckedRooms = ConcurrentHashMap.newKeySet<String>()
    private val notifiedEventIds = ConcurrentHashMap.newKeySet<String>()
    private val e2eeDebugLogLock = Any()
    private val e2eeDebugEvents = ArrayDeque<String>(80)

    private fun recordE2eeDebug(tag: String, detail: String) {
        val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "$ts [$tag] $detail"
        synchronized(e2eeDebugLogLock) {
            if (e2eeDebugEvents.size >= 80) {
                e2eeDebugEvents.removeFirst()
            }
            e2eeDebugEvents.addLast(line)
        }
    }

    private fun snapshotE2eeDebugEvents(limit: Int = 40): List<String> = synchronized(e2eeDebugLogLock) {
        val size = e2eeDebugEvents.size
        if (size <= limit) e2eeDebugEvents.toList() else e2eeDebugEvents.drop(size - limit)
    }

    suspend fun updateMutedRooms(nextMuted: Set<String>) {
        mutedRoomIds.clear()
        mutedRoomIds.addAll(nextMuted)
        val uid = currentSession?.userId ?: return
        stateMutex.withLock {
            publishSnapshotsLocked(uid)
        }
    }

    fun isSyncLoopActive(): Boolean =
        syncJob?.isActive == true && currentSession != null

    /**
     * Breaks out of a zombie half-open `/sync?timeout=25000` TCP socket after Samsung Doze / Wi-Fi-to-Cellular
     * handoff, or restarts `runSyncLoop` immediately if the coroutine died.
     */
    fun pokeSyncReconnect() {
        val session = currentSession ?: return
        if (syncJob?.isActive != true) {
            syncJob = engineScope.launch {
                runSyncLoop(session)
            }
            return
        }
        syncPokeRequested = true
        runCatching { activeSyncHttpCall?.cancel() }
    }

    private fun extractSecretStorageBase64Value(rawDecrypted: String): String {
        val trimmed = rawDecrypted.trim().removeSurrounding("\"")
        if (trimmed.startsWith("{")) {
            val fromJson = runCatching {
                json.parseToJsonElement(trimmed).jsonObject["key"]?.jsonPrimitive?.content
            }.getOrNull()
            if (!fromJson.isNullOrBlank()) return fromJson.trim()
        }
        return trimmed
    }

    private suspend fun ensureBackupPublicKeyLoaded(session: UserSession): Pair<String, String>? {
        val existingVer = cachedBackupVersion?.takeIf { it.isNotBlank() }
        val existingPub = cachedBackupPublicKeyB64?.takeIf { it.isNotBlank() }
        if (existingVer != null && existingPub != null) {
            return existingVer to existingPub
        }
        val base = session.homeserverUrl.removeSuffix("/")
        val latest = withContext(Dispatchers.IO) {
            fetchLatestBackupVersion(base, session)
        } ?: return null
        cachedBackupVersion = latest.first
        if (!latest.second.isNullOrBlank()) {
            cachedBackupPublicKeyB64 = latest.second
            return latest.first to latest.second!!
        }
        return null
    }

    private fun uploadSessionsBatchToOnlineBackup(
        session: UserSession,
        candidates: List<MatrixCryptoEngine.BackupCandidateSession>,
    ): Int {
        if (candidates.isEmpty()) return 0
        val base = session.homeserverUrl.removeSuffix("/")
        var version = cachedBackupVersion?.takeIf { it.isNotBlank() }
        var pubKey = cachedBackupPublicKeyB64?.takeIf { it.isNotBlank() }
        if (version == null || pubKey == null) {
            val latest = fetchLatestBackupVersion(base, session) ?: return 0
            version = latest.first
            pubKey = latest.second ?: return 0
            cachedBackupVersion = version
            cachedBackupPublicKeyB64 = pubKey
        }

        val unique = candidates.distinctBy { "${it.roomId}|${it.sessionId}" }
        var uploaded = 0
        unique.chunked(100).forEach { chunk ->
            val byRoom = LinkedHashMap<String, MutableMap<String, JsonElement>>()
            val included = ArrayList<MatrixCryptoEngine.BackupCandidateSession>(chunk.size)
            chunk.forEach { cand ->
                val payload = cryptoEngine.encryptOnlineBackupSession(
                    backupPublicKeyB64 = pubKey,
                    roomId = cand.roomId,
                    sessionId = cand.sessionId,
                    senderKeyOverride = cand.senderKey,
                    forwardingChainOverride = cand.forwardingChain,
                    isVerifiedOverride = cand.isVerified,
                ) ?: return@forEach
                byRoom.getOrPut(cand.roomId) { LinkedHashMap() }[cand.sessionId] = payload
                included.add(cand)
            }
            if (byRoom.isEmpty()) return@forEach
            val body = buildJsonObject {
                put(
                    "rooms",
                    JsonObject(
                        byRoom.mapValues { (_, sessionsMap) ->
                            buildJsonObject {
                                put("sessions", JsonObject(sessionsMap))
                            }
                        }
                    )
                )
            }
            val url = "$base/_matrix/client/v3/room_keys/keys?version=${urlEncode(version)}"
            var httpCode = -1
            var errSnippet = ""
            val ok = runCatching {
                val req = authorizedRequest(url, session)
                    .put(body.toString().toRequestBody(jsonMediaType))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    httpCode = resp.code
                    if (!resp.isSuccessful) {
                        errSnippet = resp.body?.string().orEmpty().take(120)
                    }
                    resp.isSuccessful
                }
            }.getOrElse {
                errSnippet = it.message.orEmpty().take(80)
                false
            }
            recordE2eeDebug("BACKUP_PUT", "ver=$version req=${included.size} http=$httpCode ok=$ok ${if (errSnippet.isNotBlank()) "err=$errSnippet" else ""}".trim())
            if (ok) {
                included.forEach { cand ->
                    cryptoEngine.markMegolmBackedUpOnline(cand.roomId, cand.sessionId)
                    uploaded++
                }
            }
        }
        return uploaded
    }

    private suspend fun flushPendingOnlineKeyBackup(session: UserSession): Int = withContext(Dispatchers.IO) {
        if (ensureBackupPublicKeyLoaded(session) == null) return@withContext 0
        val unbackedUp = cryptoEngine.listUnbackedUpSessions()
        if (unbackedUp.isEmpty()) return@withContext 0
        val count = uploadSessionsBatchToOnlineBackup(session, unbackedUp)
        if (count > 0) {
            runCatching { persistOlmState() }
        }
        count
    }

    /**
     * Fast lightweight E2EE backup private key derivation (~150ms, 2 tiny account_data JSON reads)
     * without downloading the entire historical key archive, allowing background wakeups to decrypt
     * brand-new Megolm sessions on the fly and fire notifications immediately.
     */
    private suspend fun ensureBackupPrivateKeyLoadedLightweight(session: UserSession) {
        if (cachedBackupPrivateKey32 != null) return
        val savedRecoveryKey = sessionStore.loadRecoveryKey()?.trim()
        if (savedRecoveryKey.isNullOrBlank()) return
        runCatching {
            val rawSecretKey32 = cryptoEngine.decodeRecoveryKey(savedRecoveryKey)
            val base = session.homeserverUrl.removeSuffix("/")
            val encUser = urlEncode(session.userId)
            val defaultKeyId = fetchAccountDataJson(base, encUser, "m.secret_storage.default_key", session)
                ?.get("key")?.jsonPrimitive?.content ?: return
            val backupSecretObj = fetchAccountDataJson(base, encUser, "m.megolm_backup.v1", session) ?: return
            val encryptedForKey = backupSecretObj["encrypted"]?.jsonObject?.get(defaultKeyId)?.jsonObject
                ?: backupSecretObj["encrypted"]?.jsonObject?.values?.firstOrNull()?.jsonObject
                ?: return
            val backupPrivKeyBase64 = extractSecretStorageBase64Value(
                cryptoEngine.decryptSecretStorageItem(
                    rawKey32 = rawSecretKey32,
                    secretName = "m.megolm_backup.v1",
                    encryptedEntry = encryptedForKey,
                )
            )
            val backupPrivateKey32 = cryptoEngine.decodeUnpaddedBase64(backupPrivKeyBase64)
            cachedBackupPrivateKey32 = backupPrivateKey32
            if (cachedBackupVersion.isNullOrBlank() || cachedBackupPublicKeyB64.isNullOrBlank()) {
                val latest = fetchLatestBackupVersion(base, session)
                cachedBackupVersion = latest?.first ?: cachedBackupVersion
                cachedBackupPublicKeyB64 = latest?.second ?: cachedBackupPublicKeyB64
            }
        }
    }

    /**
     * Runs a single incremental `/sync` pass for WorkManager / AlarmManager when the process was cold-started
     * or frozen in background, firing notifications for genuine new incoming messages AND incoming VoIP calls.
     */
    suspend fun runSilentIncrementalSyncOnce(session: UserSession) = withContext(Dispatchers.IO) {
        val savedSince = sessionStore.loadLastSyncBatch() ?: return@withContext
        currentSession = session
        sinceToken = savedSince
        if (session.displayName.isNotBlank() || session.avatarMxc.isNotBlank()) {
            globalProfiles[session.userId] = session.displayName to session.avatarMxc
        }
        if (session.customUsername.isNotBlank()) {
            customUsernames[session.userId] = session.customUsername.removePrefix("@")
        }
        cryptoEngine.initializeOrRestoreOlmAccount(
            userId = session.userId,
            deviceId = session.deviceId,
            savedStateJson = sessionStore.loadOlmAccountState(),
        )
        cryptoEngine.restoreCachedSessionKeys(sessionStore.loadMegolmCache())
        ensureBackupPrivateKeyLoadedLightweight(session)
        mutedRoomIds.clear()
        mutedRoomIds.addAll(sessionStore.loadMutedRooms())

        val base = session.homeserverUrl.removeSuffix("/")
        val filterJson = """{"room":{"timeline":{"limit":30},"state":{"lazy_load_members":true}}}"""
        val url = "$base/_matrix/client/v3/sync?timeout=0&set_presence=offline&filter=${urlEncode(filterJson)}&since=${urlEncode(savedSince)}"
        runCatching {
            val req = authorizedRequest(url, session).get().build()
            syncHttpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val syncObj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    processSyncResponse(syncObj, session, isInitialSync = false)
                    syncObj["next_batch"]?.jsonPrimitive?.content?.let { nextBatch ->
                        sinceToken = nextBatch
                        sessionStore.saveLastSyncBatch(nextBatch)
                    }
                    lastSyncSuccessMs = System.currentTimeMillis()
                }
            }
            // Wait up to 4.5s if async E2EE backup key fetches were queued so decrypted alerts fire before sleep!
            var waitedMs = 0L
            while (inFlightSessionFetches.isNotEmpty() && waitedMs < 4500L) {
                delay(250L)
                waitedMs += 250L
            }
        }
    }

    suspend fun startWithSession(session: UserSession) {
        stopSync()
        currentSession = session
        presenceEndpointUnsupported = isMatrixPresenceDisabledForHost(session.homeserverUrl)
        mutedRoomIds.clear()
        mutedRoomIds.addAll(sessionStore.loadMutedRooms())
        if (session.displayName.isNotBlank() || session.avatarMxc.isNotBlank()) {
            globalProfiles[session.userId] = session.displayName to session.avatarMxc
        }
        if (session.customUsername.isNotBlank()) {
            customUsernames[session.userId] = session.customUsername.removePrefix("@")
        }

        val createdNewOlm = cryptoEngine.initializeOrRestoreOlmAccount(
            userId = session.userId,
            deviceId = session.deviceId,
            savedStateJson = sessionStore.loadOlmAccountState(),
        )
        if (createdNewOlm) {
            persistOlmState()
        }

        cryptoEngine.restoreCachedSessionKeys(sessionStore.loadMegolmCache())
        if (cryptoEngine.sessionCount() > 0) {
            _e2eeStatus.value = E2eeStatus.Unlocked(
                importedSessionCount = cryptoEngine.sessionCount(),
                deviceVerified = cryptoEngine.isDeviceCrossSigned(),
            )
        } else {
            _e2eeStatus.value = E2eeStatus.Locked
        }

        engineScope.launch {
            probeServerCapabilitiesAndProfile(session)
            ensureOlmKeysUploaded(session, minOneTimeKeysOnServer = null)
            ensureBackupPublicKeyLoaded(session)
            ensureBackupPrivateKeyLoadedLightweight(session)
            val savedRecoveryKey = sessionStore.loadRecoveryKey()
            if (!savedRecoveryKey.isNullOrBlank()) {
                unlockE2eeWithRecoveryKey(savedRecoveryKey, persistKey = false)
            }
            flushPendingOnlineKeyBackup(session)
            retryLockedMessagesAcrossAllRooms(session)
        }

        syncJob = engineScope.launch {
            runSyncLoop(session)
        }
    }

    fun stopSync() {
        syncPokeRequested = false
        runCatching { activeSyncHttpCall?.cancel() }
        activeSyncHttpCall = null
        syncJob?.cancel()
        syncJob = null
        sinceToken = null
        currentSession = null
        cachedBackupPrivateKey32 = null
        cachedBackupPublicKeyB64 = null
        cachedBackupVersion = null
        lastOtkUploadAtMs = 0L
        inFlightSessionFetches.clear()
        wedgedOlmRecoveryCooldownMs.clear()
        roomKeyRequestCooldownMs.clear()
        withheldKeyReasons.clear()
        failedOlmPeers.clear()
        confirmedMissingBackupSessions.clear()
        confirmedBackupCheckedRooms.clear()
        synchronized(e2eeDebugLogLock) {
            e2eeDebugEvents.clear()
        }
        inFlightProfileFetches.clear()
        inFlightUsernameFetches.clear()
        inFlightPresenceFetches.clear()
        inFlightHistoryLoads.clear()
        notifiedEventIds.clear()
        roomStates.clear()
        directRoomIds.clear()
        directRoomPartner.clear()
        globalProfiles.clear()
        customUsernames.clear()
        checkedCustomUsernames.clear()
        userPresenceMap.clear()
        userLastActivityMs.clear()
        presenceEndpointUnsupported = false
        serverHasRealPresence = false
        cryptoEngine.clear()
        _rooms.value = emptyList()
        _timelines.value = emptyMap()
        _roomMembers.value = emptyMap()
        _activeCall.value = null
        _ignoredUsers.value = emptySet()
        _syncStatus.value = SyncStatus.IDLE
        _e2eeStatus.value = E2eeStatus.Locked
    }

    fun resolveMxcUrl(mxcUri: String?, width: Int? = null, height: Int? = null): String? =
        resolveMediaUrl(mxcUri = mxcUri, width = width, height = height, encryptedFile = null, mimeType = null)

    fun resolveMediaUrl(
        mxcUri: String?,
        width: Int? = null,
        height: Int? = null,
        encryptedFile: EncryptedFileInfo? = null,
        mimeType: String? = null,
    ): String? {
        val targetMxc = encryptedFile?.url?.takeIf { it.startsWith("mxc://") } ?: mxcUri
        if (targetMxc.isNullOrBlank() || !targetMxc.startsWith("mxc://")) return null
        val session = currentSession ?: return null
        val stripped = targetMxc.removePrefix("mxc://")
        val slashIdx = stripped.indexOf('/')
        if (slashIdx <= 0) return null
        val serverName = stripped.substring(0, slashIdx)
        val mediaId = stripped.substring(slashIdx + 1)
        val base = session.homeserverUrl.removeSuffix("/")

        if (encryptedFile != null && encryptedFile.keyK.isNotBlank() && encryptedFile.iv.isNotBlank()) {
            val downloadBase = if (supportsAuthenticatedMediaV11) {
                "$base/_matrix/client/v1/media/download/$serverName/$mediaId"
            } else {
                "$base/_matrix/media/v3/download/$serverName/$mediaId"
            }
            return buildString {
                append(downloadBase)
                append("?$MEDIA_PARAM_KEY=").append(urlEncode(encryptedFile.keyK))
                append("&$MEDIA_PARAM_IV=").append(urlEncode(encryptedFile.iv))
                if (!encryptedFile.sha256.isNullOrBlank()) {
                    append("&$MEDIA_PARAM_SHA=").append(urlEncode(encryptedFile.sha256))
                }
                if (!mimeType.isNullOrBlank()) {
                    append("&$MEDIA_PARAM_MIME=").append(urlEncode(mimeType))
                }
            }
        }

        val lowerMime = mimeType?.lowercase().orEmpty()
        val bypassThumbnail = lowerMime.contains("gif") ||
            lowerMime.contains("webp") ||
            lowerMime.contains("tgs") ||
            lowerMime.contains("webm") ||
            lowerMime.contains("json") ||
            lowerMime.contains("svg")

        return if (supportsAuthenticatedMediaV11) {
            if (!bypassThumbnail && width != null && height != null) {
                "$base/_matrix/client/v1/media/thumbnail/$serverName/$mediaId?width=$width&height=$height&method=scale"
            } else {
                "$base/_matrix/client/v1/media/download/$serverName/$mediaId"
            }
        } else {
            if (!bypassThumbnail && width != null && height != null) {
                "$base/_matrix/media/v3/thumbnail/$serverName/$mediaId?width=$width&height=$height&method=scale"
            } else {
                "$base/_matrix/media/v3/download/$serverName/$mediaId"
            }
        }
    }

    private suspend fun persistOlmState() {
        cryptoEngine.exportOlmStateJson()?.let { raw ->
            sessionStore.saveOlmAccountState(raw)
        }
    }

    private suspend fun ensureOlmKeysUploaded(
        session: UserSession,
        minOneTimeKeysOnServer: Int?,
        forceFallbackUpload: Boolean = false,
    ): Boolean = olmUploadMutex.withLock {
        withContext(Dispatchers.IO) {
            if (currentSession?.accessToken != session.accessToken) return@withContext false
            val base = session.homeserverUrl.removeSuffix("/")
            if (forceFallbackUpload) {
                cryptoEngine.rotateFallbackKeyIfNeeded()
            }
            val needDeviceKeys = !cryptoEngine.isDeviceKeysUploaded()
            val otkOnServerCooldown = !needDeviceKeys &&
                !forceFallbackUpload &&
                minOneTimeKeysOnServer != null &&
                (System.currentTimeMillis() - lastOtkUploadAtMs) < 30_000L
            val otkToGenerate = when {
                needDeviceKeys -> 50
                otkOnServerCooldown -> 0
                minOneTimeKeysOnServer != null && minOneTimeKeysOnServer < 20 -> (50 - minOneTimeKeysOnServer).coerceIn(10, 50)
                else -> 0
            }
            val fallbackObj = cryptoEngine.buildSignedFallbackKeys(
                includeIfAlreadyUploaded = needDeviceKeys || forceFallbackUpload,
            )
            if (!needDeviceKeys && otkToGenerate == 0 && fallbackObj == null) {
                return@withContext true
            }

            val deviceKeysObj = if (needDeviceKeys) cryptoEngine.buildDeviceKeysPayload() else null
            val otkObj = if (otkToGenerate > 0) cryptoEngine.generateSignedOneTimeKeys(otkToGenerate) else null

            // Persist newly generated OTK & fallback private keys BEFORE HTTP /keys/upload
            // so a dropped connection after server acceptance never loses private keys!
            persistOlmState()

            val uploadPayload = buildJsonObject {
                if (deviceKeysObj != null) put("device_keys", deviceKeysObj)
                if (otkObj != null && otkObj.isNotEmpty()) put("one_time_keys", otkObj)
                if (fallbackObj != null) put("fallback_keys", fallbackObj)
            }

            var uploadCode = -1
            val ok = runCatching {
                val req = authorizedRequest("$base/_matrix/client/v3/keys/upload", session)
                    .post(uploadPayload.toString().toRequestBody(jsonMediaType))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    uploadCode = resp.code
                    resp.isSuccessful
                }
            }.getOrDefault(false)

            recordE2eeDebug("KEYS_UPLOAD", "devKeys=${deviceKeysObj != null} otks=$otkToGenerate fb=${fallbackObj != null} http=$uploadCode ok=$ok")
            if (ok) {
                if (otkToGenerate > 0) {
                    lastOtkUploadAtMs = System.currentTimeMillis()
                }
                cryptoEngine.markDeviceKeysUploaded()
                persistOlmState()
            }
            ok
        }
    }

    private suspend fun selfVerifyCurrentDeviceWithSecretStorage(
        base: String,
        encodedUser: String,
        defaultKeyId: String,
        rawSecretKey32: ByteArray,
        session: UserSession,
    ): Boolean {
        ensureOlmKeysUploaded(session, minOneTimeKeysOnServer = null)

        val selfSigningAccountData = fetchAccountDataJson(
            base = base,
            encodedUser = encodedUser,
            eventType = "m.cross_signing.self_signing",
            session = session,
        ) ?: return false

        val encryptedEntry = selfSigningAccountData["encrypted"]?.jsonObject?.get(defaultKeyId)?.jsonObject
            ?: selfSigningAccountData["encrypted"]?.jsonObject?.values?.firstOrNull()?.jsonObject
            ?: return false

        val decryptedSecret = runCatching {
            cryptoEngine.decryptSecretStorageItem(
                rawKey32 = rawSecretKey32,
                secretName = "m.cross_signing.self_signing",
                encryptedEntry = encryptedEntry,
            ).trim()
        }.getOrNull() ?: return false

        val seedB64 = if (decryptedSecret.startsWith("{")) {
            runCatching {
                json.parseToJsonElement(decryptedSecret).jsonObject["key"]?.jsonPrimitive?.content
            }.getOrNull() ?: return false
        } else {
            decryptedSecret.removeSurrounding("\"")
        }

        val seed32 = runCatching { cryptoEngine.decodeUnpaddedBase64(seedB64) }.getOrNull() ?: return false
        if (seed32.size != 32) return false

        val signaturesUploadBody = cryptoEngine.buildSelfSignedDeviceKeysUpload(seed32) ?: return false
        val uploaded = runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/keys/signatures/upload", session)
                .post(signaturesUploadBody.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val respObj = runCatching { json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject }.getOrNull()
                val failures = respObj?.get("failures")?.jsonObject
                failures == null || failures.isEmpty()
            }
        }.getOrDefault(false)

        if (uploaded) {
            cryptoEngine.markDeviceCrossSigned()
            persistOlmState()
        }
        return uploaded
    }

    private suspend fun probeServerCapabilitiesAndProfile(session: UserSession) = withContext(Dispatchers.IO) {
        val base = session.homeserverUrl.removeSuffix("/")
        runCatching {
            val verReq = Request.Builder().url("$base/_matrix/client/versions").get().build()
            httpClient.newCall(verReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val versions = obj["versions"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content }.orEmpty()
                    supportsAuthenticatedMediaV11 = versions.any {
                        it == "v1.11" || it == "v1.12" || it == "v1.13" || it == "v1.14" || it == "v1.15"
                    }
                }
            }
        }

        runCatching {
            val encodedUser = urlEncode(session.userId)
            val profReq = authorizedRequest("$base/_matrix/client/v3/profile/$encodedUser", session).get().build()
            var displayName = session.displayName
            var avatarUrl = session.avatarMxc
            httpClient.newCall(profReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    displayName = obj["displayname"]?.jsonPrimitive?.content ?: session.displayName
                    avatarUrl = obj["avatar_url"]?.jsonPrimitive?.content ?: session.avatarMxc
                    globalProfiles[session.userId] = displayName to avatarUrl
                }
            }
            val customUname = queryCustomUsernameBlocking(session.userId, session)
                ?: session.customUsername.removePrefix("@")
            if (customUname.isNotBlank()) {
                customUsernames[session.userId] = customUname
            }
            val updated = session.copy(
                displayName = displayName,
                avatarMxc = avatarUrl,
                customUsername = customUname,
            )
            currentSession = updated
            sessionStore.saveSession(updated)
        }
    }

    /**
     * Queries LoChat's custom user ID (`username`) via LoChat Auth server `/account/3pid/{userId}`
     * (matching LoChat Desktop `getMemberUsername` in module 49915), falling back to Matrix `/account/3pid`
     * for the signed-in user.
     */
    private fun queryCustomUsernameBlocking(uid: String, session: UserSession): String? {
        val authBase = session.authUrl.removeSuffix("/")
        val hsBase = session.homeserverUrl.removeSuffix("/")

        fun extractUsernameFromJson(rawBody: String): String? {
            if (rawBody.isBlank()) return null
            val root = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull() ?: return null
            val dataElem = root["data"]
            val rawCandidate: String? = when (dataElem) {
                is JsonPrimitive -> dataElem.content
                is JsonObject -> {
                    dataElem["username"]?.jsonPrimitive?.content
                        ?: dataElem["address"]?.jsonPrimitive?.content
                        ?: (dataElem["threepids"] as? JsonArray)?.firstNotNullOfOrNull { item ->
                            val o = item as? JsonObject ?: return@firstNotNullOfOrNull null
                            if (o["medium"]?.jsonPrimitive?.content == "username") {
                                o["address"]?.jsonPrimitive?.content
                            } else {
                                null
                            }
                        }
                }
                is JsonArray -> {
                    dataElem.firstNotNullOfOrNull { item ->
                        val o = item as? JsonObject ?: return@firstNotNullOfOrNull null
                        if (o["medium"]?.jsonPrimitive?.content == "username" || !o.containsKey("medium")) {
                            o["address"]?.jsonPrimitive?.content ?: o["username"]?.jsonPrimitive?.content
                        } else {
                            null
                        }
                    }
                }
                else -> {
                    root["username"]?.jsonPrimitive?.content
                        ?: (root["threepids"] as? JsonArray)?.firstNotNullOfOrNull { item ->
                            val o = item as? JsonObject ?: return@firstNotNullOfOrNull null
                            if (o["medium"]?.jsonPrimitive?.content == "username") {
                                o["address"]?.jsonPrimitive?.content
                            } else {
                                null
                            }
                        }
                }
            }
            val cleaned = rawCandidate?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                ?.removePrefix("@")
                ?.substringBefore(":")
                ?.trim()
            return cleaned?.takeIf { it.isNotEmpty() }
        }

        val candidateEndpoints = buildList {
            if (authBase.isNotBlank()) {
                add("$authBase/_matrix/client/r0/account/3pid/${urlEncode(uid)}")
            }
            add("$hsBase/_matrix/client/r0/account/3pid/${urlEncode(uid)}")
            if (uid == session.userId) {
                add("$hsBase/_matrix/client/v3/account/3pid")
            }
        }.distinct()

        for (endpoint in candidateEndpoints) {
            val found = runCatching {
                val req = authorizedRequest(endpoint, session).get().build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    extractUsernameFromJson(resp.body?.string().orEmpty())
                }
            }.getOrNull()
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    suspend fun fetchUserCustomUsername(userId: String): String {
        val cleanUid = userId.trim()
        if (!cleanUid.startsWith("@")) return ""
        customUsernames[cleanUid]?.takeIf { it.isNotBlank() }?.let { return it }

        val session = currentSession ?: return ""
        if (!inFlightUsernameFetches.add(cleanUid)) {
            return customUsernames[cleanUid].orEmpty()
        }

        return try {
            val fetched = withContext(Dispatchers.IO) {
                queryCustomUsernameBlocking(cleanUid, session)
            }.orEmpty()
            if (fetched.isNotBlank()) {
                customUsernames[cleanUid] = fetched
                if (cleanUid == session.userId && session.customUsername != fetched) {
                    val updatedSession = session.copy(customUsername = fetched)
                    currentSession = updatedSession
                    sessionStore.saveSession(updatedSession)
                }
                stateMutex.withLock {
                    roomStates.values.forEach { rState ->
                        rState.members[cleanUid]?.let { m ->
                            if (m.customUsername != fetched) {
                                rState.members[cleanUid] = m.copy(customUsername = fetched)
                            }
                        }
                    }
                    publishSnapshotsLocked(session.userId)
                }
            }
            fetched
        } finally {
            inFlightUsernameFetches.remove(cleanUid)
        }
    }

    suspend fun updateMyCustomUsername(newUsername: String): Result<UserSession> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val clean = newUsername.trim().removePrefix("@").trim()
        if (clean.length < 3 || clean.length > 32 || !clean.matches(Regex("^[a-zA-Z0-9._-]+$"))) {
            return@withContext Result.failure(
                IllegalArgumentException("ID người dùng phải từ 3–32 ký tự (chữ cái, số, dấu chấm, gạch dưới hoặc gạch ngang).")
            )
        }
        val authBase = session.authUrl.removeSuffix("/")
        val body = buildJsonObject { put("username", JsonPrimitive(clean)) }

        runCatching {
            val req = authorizedRequest("$authBase/user/username", session)
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val respStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = runCatching {
                        val o = json.parseToJsonElement(respStr).jsonObject
                        o["error"]?.jsonPrimitive?.content ?: o["message"]?.jsonPrimitive?.content
                    }.getOrNull()
                    error(errMsg ?: "Không thể cập nhật ID người dùng (HTTP ${resp.code}).")
                }
                val respObj = runCatching { json.parseToJsonElement(respStr).jsonObject }.getOrNull()
                val errCode = respObj?.get("errcode")?.jsonPrimitive?.content
                val numCode = respObj?.get("code")?.jsonPrimitive?.intOrNull
                if (!errCode.isNullOrBlank() || (numCode != null && numCode != 0 && numCode != 200)) {
                    val msg = respObj?.get("error")?.jsonPrimitive?.content
                        ?: respObj?.get("message")?.jsonPrimitive?.content
                        ?: "ID người dùng này đã tồn tại hoặc không hợp lệ."
                    error(msg)
                }
            }
            customUsernames[session.userId] = clean
            val updated = session.copy(customUsername = clean)
            currentSession = updated
            sessionStore.saveSession(updated)
            stateMutex.withLock {
                roomStates.values.forEach { r ->
                    r.members[session.userId]?.let { m ->
                        r.members[session.userId] = m.copy(customUsername = clean)
                    }
                }
                publishSnapshotsLocked(session.userId)
            }
            updated
        }
    }

    /**
     * Fetches missing user profiles (`/profile/{userId}`) in background so DMs, heroes, and timeline
     * senders ALWAYS display real human names & avatars instead of raw Matrix IDs.
     */
    private fun scheduleMissingProfileHydration(session: UserSession, userIds: Collection<String>) {
        val toFetch = userIds.filter { uid ->
            uid.startsWith("@") &&
                !globalProfiles.containsKey(uid) &&
                inFlightProfileFetches.add(uid)
        }
        if (toFetch.isEmpty()) return

        engineScope.launch(Dispatchers.IO) {
            val base = session.homeserverUrl.removeSuffix("/")
            var anyUpdated = false
            try {
                for (uid in toFetch) {
                    if (currentSession?.accessToken != session.accessToken) break
                    runCatching {
                        val req = authorizedRequest(
                            "$base/_matrix/client/v3/profile/${urlEncode(uid)}",
                            session
                        ).get().build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                                val dName = obj["displayname"]?.jsonPrimitive?.content?.trim().orEmpty()
                                val av = obj["avatar_url"]?.jsonPrimitive?.content?.trim().orEmpty()
                                if (dName.isNotEmpty() || av.isNotEmpty()) {
                                    globalProfiles[uid] = dName to av
                                    anyUpdated = true
                                }
                            }
                        }
                        if (!customUsernames.containsKey(uid)) {
                            queryCustomUsernameBlocking(uid, session)?.let { uname ->
                                customUsernames[uid] = uname
                                anyUpdated = true
                            }
                        }
                    }
                }
                if (anyUpdated && currentSession?.accessToken == session.accessToken) {
                    stateMutex.withLock {
                        roomStates.values.forEach { rState ->
                            globalProfiles.forEach { (uid, pair) ->
                                val existing = rState.members[uid]
                                val customU = customUsernames[uid].orEmpty()
                                if (existing != null && (
                                    existing.displayName == fallbackLocalpart(uid) ||
                                        existing.avatarMxc.isBlank() ||
                                        (customU.isNotBlank() && existing.customUsername != customU)
                                    )
                                ) {
                                    rState.members[uid] = existing.copy(
                                        displayName = pair.first.ifBlank { existing.displayName },
                                        avatarMxc = pair.second.ifBlank { existing.avatarMxc },
                                        customUsername = customU.ifBlank { existing.customUsername },
                                    )
                                }
                            }
                            customUsernames.forEach { (uid, customU) ->
                                rState.members[uid]?.let { existing ->
                                    if (existing.customUsername != customU) {
                                        rState.members[uid] = existing.copy(customUsername = customU)
                                    }
                                }
                            }
                            // Refresh sender display names on buffered messages
                            val refreshedEvents = LinkedHashMap<String, TimelineMessage>(rState.events.size)
                            rState.events.forEach { (evId, msg) ->
                                val (sName, sAv) = resolveMemberDisplay(rState, msg.senderId)
                                refreshedEvents[evId] = if (sName != msg.senderName || sAv != msg.senderAvatarMxc) {
                                    msg.copy(senderName = sName, senderAvatarMxc = sAv)
                                } else {
                                    msg
                                }
                            }
                            rState.events.clear()
                            rState.events.putAll(refreshedEvents)
                        }
                        publishSnapshotsLocked(session.userId)
                    }
                }
            } finally {
                toFetch.forEach { inFlightProfileFetches.remove(it) }
            }
        }
    }

    /**
     * Hydrates custom `@username` IDs in background for room members, senders, and directory users
     * even when their Matrix `displayname` is already known, so custom IDs appear immediately everywhere.
     */
    private fun scheduleCustomUsernameHydration(session: UserSession, userIds: Collection<String>) {
        val targets = userIds.filter { uid ->
            uid.startsWith("@") &&
                !customUsernames.containsKey(uid) &&
                checkedCustomUsernames.add(uid) &&
                inFlightUsernameFetches.add(uid)
        }
        if (targets.isEmpty()) return

        engineScope.launch(Dispatchers.IO) {
            var anyFound = false
            try {
                for (uid in targets) {
                    if (currentSession?.accessToken != session.accessToken) break
                    val uname = queryCustomUsernameBlocking(uid, session)
                    if (!uname.isNullOrBlank()) {
                        customUsernames[uid] = uname
                        anyFound = true
                    }
                }
                if (anyFound && currentSession?.accessToken == session.accessToken) {
                    stateMutex.withLock {
                        roomStates.values.forEach { rState ->
                            customUsernames.forEach { (uid, customU) ->
                                rState.members[uid]?.let { existing ->
                                    val upgradedName = if (existing.displayName == fallbackLocalpart(uid)) {
                                        "@$customU"
                                    } else {
                                        existing.displayName
                                    }
                                    if (existing.customUsername != customU || existing.displayName != upgradedName) {
                                        rState.members[uid] = existing.copy(
                                            displayName = upgradedName,
                                            customUsername = customU,
                                        )
                                    }
                                }
                            }
                            val refreshed = LinkedHashMap<String, TimelineMessage>(rState.events.size)
                            rState.events.forEach { (evId, msg) ->
                                val (sName, sAv) = resolveMemberDisplay(rState, msg.senderId)
                                refreshed[evId] = if (sName != msg.senderName || sAv != msg.senderAvatarMxc) {
                                    msg.copy(senderName = sName, senderAvatarMxc = sAv)
                                } else {
                                    msg
                                }
                            }
                            rState.events.clear()
                            rState.events.putAll(refreshed)
                        }
                        publishSnapshotsLocked(session.userId)
                    }
                }
            } finally {
                targets.forEach { inFlightUsernameFetches.remove(it) }
            }
        }
    }

    /**
     * Loads full room member list on demand (when opening a room or opening @mention autocomplete).
     */
    suspend fun ensureRoomMembersHydrated(roomId: String) {
        val session = currentSession ?: return
        val alreadyLoaded = stateMutex.withLock { roomStates[roomId]?.fullMembersLoaded == true }
        if (alreadyLoaded) return

        val base = session.homeserverUrl.removeSuffix("/")
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val req = authorizedRequest(
                    "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/joined_members",
                    session
                ).get().build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList<RoomMember>()
                    val joinedObj = json.parseToJsonElement(resp.body?.string().orEmpty())
                        .jsonObject["joined"]?.jsonObject ?: return@use emptyList()
                    joinedObj.map { (uid, elem) ->
                        val mObj = elem.jsonObject
                        val dName = mObj["display_name"]?.jsonPrimitive?.content?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?: globalProfiles[uid]?.first?.takeIf { it.isNotBlank() }
                            ?: fallbackLocalpart(uid)
                        val av = mObj["avatar_url"]?.jsonPrimitive?.content?.trim().orEmpty()
                            .ifBlank { globalProfiles[uid]?.second.orEmpty() }
                        if (dName != fallbackLocalpart(uid) || av.isNotBlank()) {
                            globalProfiles[uid] = dName to av
                        }
                        RoomMember(
                            userId = uid,
                            displayName = dName,
                            avatarMxc = av,
                            customUsername = customUsernames[uid].orEmpty(),
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        if (fetched.isNotEmpty()) {
            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    fetched.forEach { m ->
                        val pl = rState.powerLevels[m.userId] ?: 0
                        rState.members[m.userId] = m.copy(powerLevel = pl)
                    }
                    rState.fullMembersLoaded = true
                    publishSnapshotsLocked(session.userId)
                }
            }
            scheduleCustomUsernameHydration(session, fetched.map { it.userId })
        }
    }

    private suspend fun runSyncLoop(session: UserSession) {
        val base = session.homeserverUrl.removeSuffix("/")
        var backoffMs = 1500L

        while (engineScope.isActive && currentSession?.accessToken == session.accessToken) {
            val isInitial = sinceToken == null
            if (isInitial) {
                _syncStatus.value = SyncStatus.INITIAL_SYNCING
            }

            // Omit lazy_load_members on initial sync so all room members & display names arrive immediately
            val filterJson = if (isInitial) {
                """{"room":{"timeline":{"limit":40}}}"""
            } else {
                """{"room":{"timeline":{"limit":40},"state":{"lazy_load_members":true}}}"""
            }
            val url = buildString {
                append("$base/_matrix/client/v3/sync?timeout=")
                append(if (isInitial) "0" else "25000")
                if (!presenceEndpointUnsupported) {
                    append("&set_presence=")
                    append(if (isAppInForeground) "online" else "offline")
                }
                append("&filter=")
                append(urlEncode(filterJson))
                sinceToken?.let {
                    append("&since=")
                    append(urlEncode(it))
                }
            }

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val req = authorizedRequest(url, session).get().build()
                    val call = syncHttpClient.newCall(req)
                    activeSyncHttpCall = call
                    try {
                        call.execute().use { resp ->
                            val code = resp.code
                            val body = resp.body?.string().orEmpty()
                            code to body
                        }
                    } finally {
                        if (activeSyncHttpCall === call) {
                            activeSyncHttpCall = null
                        }
                    }
                }
            }

            result.fold(
                onSuccess = { (code, body) ->
                    when (code) {
                        200 -> {
                            backoffMs = 1500L
                            syncPokeRequested = false
                            lastSyncSuccessMs = System.currentTimeMillis()
                            val syncObj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                            if (syncObj != null) {
                                processSyncResponse(syncObj, session, isInitialSync = isInitial)
                                val nextToken = syncObj["next_batch"]?.jsonPrimitive?.content ?: sinceToken
                                sinceToken = nextToken
                                if (!nextToken.isNullOrBlank()) {
                                    sessionStore.saveLastSyncBatch(nextToken)
                                }
                                _syncStatus.value = SyncStatus.LIVE
                            }
                        }
                        401 -> {
                            _syncStatus.value = SyncStatus.AUTH_EXPIRED
                            return
                        }
                        429 -> {
                            delay(5000L)
                        }
                        else -> {
                            _syncStatus.value = SyncStatus.OFFLINE_RETRYING
                            delay(backoffMs)
                            backoffMs = (backoffMs * 2).coerceAtMost(20_000L)
                        }
                    }
                },
                onFailure = {
                    if (!engineScope.isActive) return
                    if (syncPokeRequested) {
                        syncPokeRequested = false
                        backoffMs = 1500L
                    } else {
                        _syncStatus.value = SyncStatus.OFFLINE_RETRYING
                        delay(backoffMs)
                        backoffMs = (backoffMs * 2).coerceAtMost(20_000L)
                    }
                }
            )
        }
    }

    private suspend fun processSyncResponse(
        syncObj: JsonObject,
        session: UserSession,
        isInitialSync: Boolean = false,
    ) {
        val otkCount = syncObj["device_one_time_keys_count"]?.jsonObject
            ?.get("signed_curve25519")?.jsonPrimitive?.intOrNull
        val unusedFallbackTypes = syncObj["device_unused_fallback_key_types"]?.jsonArray
            ?.mapNotNull { it.jsonPrimitive.content }
        val fallbackExhaustedOnServer = unusedFallbackTypes != null &&
            !unusedFallbackTypes.contains("signed_curve25519")
        val needsKeyUpload = (otkCount != null && otkCount < 20) ||
            fallbackExhaustedOnServer ||
            cryptoEngine.hasPendingFallbackKeyUpload()
        if (needsKeyUpload) {
            engineScope.launch {
                ensureOlmKeysUploaded(
                    session = session,
                    minOneTimeKeysOnServer = otkCount,
                    forceFallbackUpload = fallbackExhaustedOnServer,
                )
            }
        }

        var olmStateDirty = false
        var newMegolmImported = false
        var accountDataChanged = false
        val touchedRoomIds = HashSet<String>()
        val missingSessionsToFetch = ArrayList<MissingMegolmRef>()
        val wedgedOlmSenders = ArrayList<Pair<String, String>>() // senderUserId -> senderCurveKey
        val newlyImportedForBackup = ArrayList<MatrixCryptoEngine.BackupCandidateSession>()
        val incomingOwnKeyRequests = ArrayList<Pair<String, JsonObject>>()
        val profilesNeeded = LinkedHashSet<String>()
        val pendingAlerts = ArrayList<IncomingMessageNotification>()

        stateMutex.withLock {
            // 1. Account data: m.direct rooms + exact DM partner mapping + m.ignored_user_list
            syncObj["account_data"]?.jsonObject?.get("events")?.jsonArray?.forEach { elem ->
                val ev = elem.jsonObject
                when (ev["type"]?.jsonPrimitive?.content) {
                    "m.direct" -> {
                        val content = ev["content"]?.jsonObject ?: return@forEach
                        accountDataChanged = true
                        directRoomIds.clear()
                        directRoomPartner.clear()
                        content.forEach { (partnerUid, arrElem) ->
                            (arrElem as? JsonArray)?.forEach { rIdElem ->
                                val rId = rIdElem.jsonPrimitive.content
                                if (rId.isNotBlank()) {
                                    directRoomIds.add(rId)
                                    if (partnerUid.startsWith("@")) {
                                        directRoomPartner[rId] = partnerUid
                                        if (!globalProfiles.containsKey(partnerUid)) {
                                            profilesNeeded.add(partnerUid)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    "m.ignored_user_list" -> {
                        accountDataChanged = true
                        val ignoredMap = ev["content"]?.jsonObject?.get("ignored_users") as? JsonObject
                        _ignoredUsers.value = ignoredMap?.keys?.filter { it.startsWith("@") }?.toSet().orEmpty()
                    }
                    else -> Unit
                }
            }

            // 1.5 Top-level Presence events (`m.presence`)
            syncObj["presence"]?.jsonObject?.get("events")?.jsonArray?.forEach { elem ->
                val ev = elem.jsonObject
                if (ev["type"]?.jsonPrimitive?.content == "m.presence") {
                    serverHasRealPresence = true
                    val sender = ev["sender"]?.jsonPrimitive?.content?.takeIf { it.startsWith("@") } ?: return@forEach
                    val content = ev["content"]?.jsonObject ?: return@forEach
                    val rawState = content["presence"]?.jsonPrimitive?.content
                    val currentlyActive = content["currently_active"]?.jsonPrimitive?.booleanOrNull == true
                    val lastActiveAgo = content["last_active_ago"]?.jsonPrimitive?.longOrNull
                    val parsed = parseMatrixPresence(rawState, currentlyActive)
                    val rec = UserPresenceRecord(
                        state = parsed,
                        currentlyActive = currentlyActive,
                        lastActiveAgoMs = lastActiveAgo,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                    val prev = userPresenceMap.put(sender, rec)
                    if (prev == null ||
                        prev.state != rec.state ||
                        prev.currentlyActive != rec.currentlyActive ||
                        prev.lastActiveAgoMs != rec.lastActiveAgoMs
                    ) {
                        roomStates.forEach { (rid, rState) ->
                            if (directRoomPartner[rid] == sender ||
                                rState.members.containsKey(sender) ||
                                rState.heroUserIds.contains(sender)
                            ) {
                                touchedRoomIds.add(rid)
                            }
                        }
                    }
                }
            }

            // 2. To-device events
            syncObj["to_device"]?.jsonObject?.get("events")?.jsonArray?.forEach { elem ->
                val ev = elem.jsonObject
                val evType = ev["type"]?.jsonPrimitive?.content
                val sender = ev["sender"]?.jsonPrimitive?.content.orEmpty()
                val rawContent = ev["content"]?.jsonObject ?: return@forEach

                if (evType == "m.room.encrypted") {
                    val decryptedInner = cryptoEngine.decryptOlmToDeviceEvent(rawContent, sender)
                    if (decryptedInner != null) {
                        olmStateDirty = true
                        val innerType = decryptedInner["type"]?.jsonPrimitive?.content
                        val innerContent = decryptedInner["content"]?.jsonObject
                        val outerSenderKey = rawContent["sender_key"]?.jsonPrimitive?.content.orEmpty()
                        if ((innerType == "m.room_key" || innerType == "m.forwarded_room_key") && innerContent != null) {
                            val rId = innerContent["room_id"]?.jsonPrimitive?.content
                            val sId = innerContent["session_id"]?.jsonPrimitive?.content
                            val sKey = innerContent["session_key"]?.jsonPrimitive?.content
                            val keySender = innerContent["sender_key"]?.jsonPrimitive?.content
                                ?.takeIf { it.isNotBlank() } ?: outerSenderKey
                            val chain = innerContent["forwarding_curve25519_key_chain"]?.jsonArray
                                ?.mapNotNull { it.jsonPrimitive.content }.orEmpty()
                            if (!rId.isNullOrBlank() && !sId.isNullOrBlank() && !sKey.isNullOrBlank()) {
                                if (cryptoEngine.importSessionKey(
                                        roomId = rId,
                                        sessionId = sId,
                                        sessionKeyBase64 = sKey,
                                        senderKey = keySender.takeIf { it.isNotBlank() },
                                        forwardingChain = chain,
                                        isVerified = false,
                                        fromOnlineBackup = false,
                                    )
                                ) {
                                    newMegolmImported = true
                                    withheldKeyReasons.remove("$rId|$sId")
                                    confirmedMissingBackupSessions.remove("$rId|$sId")
                                    if (outerSenderKey.isNotBlank()) {
                                        failedOlmPeers.remove("$sender|$outerSenderKey")
                                    }
                                    recordE2eeDebug("OLM_OK", "sender=$sender inner=$innerType room=$rId sid=${sId.take(10)}")
                                    if (keySender.isNotBlank()) {
                                        newlyImportedForBackup.add(
                                            MatrixCryptoEngine.BackupCandidateSession(
                                                roomId = rId,
                                                sessionId = sId,
                                                senderKey = keySender,
                                                forwardingChain = chain,
                                                isVerified = false,
                                            )
                                        )
                                    }
                                }
                            }
                        } else if ((innerType == "m.room_key.withheld" || innerType == "org.matrix.room_key.withheld") && innerContent != null) {
                            val rId = innerContent["room_id"]?.jsonPrimitive?.content.orEmpty()
                            val sId = innerContent["session_id"]?.jsonPrimitive?.content.orEmpty()
                            val sKey = innerContent["sender_key"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                                ?: outerSenderKey
                            val code = innerContent["code"]?.jsonPrimitive?.content
                            val reason = innerContent["reason"]?.jsonPrimitive?.content
                            recordE2eeDebug("WITHHELD", "sender=$sender room=$rId sid=${sId.take(10)} code=$code")
                            if (rId.isNotBlank() && sId.isNotBlank()) {
                                val hint = describeWithheldCode(code, reason)
                                withheldKeyReasons["$rId|$sId"] = hint
                                applyWithheldHintToRoomLocked(rId, sId, hint)
                            }
                            if (code == "m.no_olm" && sender.startsWith("@") && sKey.isNotBlank()) {
                                failedOlmPeers.add("$sender|$sKey")
                                wedgedOlmSenders.add(sender to sKey)
                            }
                        } else {
                            if (outerSenderKey.isNotBlank()) {
                                failedOlmPeers.remove("$sender|$outerSenderKey")
                            }
                            recordE2eeDebug("OLM_OK", "sender=$sender inner=$innerType")
                        }
                    } else {
                        val alg = rawContent["algorithm"]?.jsonPrimitive?.content
                        val senderKey = rawContent["sender_key"]?.jsonPrimitive?.content.orEmpty()
                        val myCurve = cryptoEngine.deviceCurve25519PublicKeyB64()
                        val hasCipherForMe = myCurve != null &&
                            rawContent["ciphertext"]?.jsonObject?.containsKey(myCurve) == true
                        recordE2eeDebug(
                            "OLM_FAIL",
                            "sender=$sender alg=$alg sk=${senderKey.take(10)} forMe=$hasCipherForMe reason=${cryptoEngine.lastOlmDecryptFailureReason}"
                        )
                        if (alg == "m.olm.v1.curve25519-aes-sha2" &&
                            sender.startsWith("@") &&
                            senderKey.isNotBlank() &&
                            hasCipherForMe
                        ) {
                            failedOlmPeers.add("$sender|$senderKey")
                            wedgedOlmSenders.add(sender to senderKey)
                        }
                    }
                } else if (evType == "m.room_key" || evType == "m.forwarded_room_key") {
                    val rId = rawContent["room_id"]?.jsonPrimitive?.content ?: return@forEach
                    val sId = rawContent["session_id"]?.jsonPrimitive?.content ?: return@forEach
                    val sKey = rawContent["session_key"]?.jsonPrimitive?.content ?: return@forEach
                    val keySender = rawContent["sender_key"]?.jsonPrimitive?.content.orEmpty()
                    val chain = rawContent["forwarding_curve25519_key_chain"]?.jsonArray
                        ?.mapNotNull { it.jsonPrimitive.content }.orEmpty()
                    if (cryptoEngine.importSessionKey(
                            roomId = rId,
                            sessionId = sId,
                            sessionKeyBase64 = sKey,
                            senderKey = keySender.takeIf { it.isNotBlank() },
                            forwardingChain = chain,
                            isVerified = false,
                            fromOnlineBackup = false,
                        )
                    ) {
                        newMegolmImported = true
                        withheldKeyReasons.remove("$rId|$sId")
                        confirmedMissingBackupSessions.remove("$rId|$sId")
                        recordE2eeDebug("KEY_PLAIN", "sender=$sender type=$evType room=$rId sid=${sId.take(10)}")
                        if (keySender.isNotBlank()) {
                            newlyImportedForBackup.add(
                                MatrixCryptoEngine.BackupCandidateSession(
                                    roomId = rId,
                                    sessionId = sId,
                                    senderKey = keySender,
                                    forwardingChain = chain,
                                    isVerified = false,
                                )
                            )
                        }
                    }
                } else if (evType == "m.room_key.withheld" || evType == "org.matrix.room_key.withheld") {
                    val rId = rawContent["room_id"]?.jsonPrimitive?.content.orEmpty()
                    val sId = rawContent["session_id"]?.jsonPrimitive?.content.orEmpty()
                    val sKey = rawContent["sender_key"]?.jsonPrimitive?.content.orEmpty()
                    val code = rawContent["code"]?.jsonPrimitive?.content
                    val reason = rawContent["reason"]?.jsonPrimitive?.content
                    recordE2eeDebug("WITHHELD", "sender=$sender room=$rId sid=${sId.take(10)} code=$code")
                    if (rId.isNotBlank() && sId.isNotBlank()) {
                        val hint = describeWithheldCode(code, reason)
                        withheldKeyReasons["$rId|$sId"] = hint
                        applyWithheldHintToRoomLocked(rId, sId, hint)
                    }
                    if (code == "m.no_olm" && sender.startsWith("@") && sKey.isNotBlank()) {
                        failedOlmPeers.add("$sender|$sKey")
                        wedgedOlmSenders.add(sender to sKey)
                    }
                } else if (evType == "m.room_key_request" &&
                    sender == session.userId &&
                    rawContent["action"]?.jsonPrimitive?.content == "request"
                ) {
                    val reqDev = rawContent["requesting_device_id"]?.jsonPrimitive?.content
                    if (!reqDev.isNullOrBlank() && reqDev != session.deviceId) {
                        val reqSid = rawContent["body"]?.jsonObject?.get("session_id")?.jsonPrimitive?.content?.take(10)
                        recordE2eeDebug("KEY_REQ_IN", "fromDev=$reqDev sid=$reqSid")
                        incomingOwnKeyRequests.add(sender to rawContent)
                    }
                }
            }

            val roomsRoot = syncObj["rooms"]?.jsonObject
            // 3. Joined rooms
            roomsRoot?.get("join")?.jsonObject?.forEach { (roomId, roomElem) ->
                touchedRoomIds.add(roomId)
                val roomObj = roomElem.jsonObject
                val rState = roomStates.getOrPut(roomId) { MutableRoomState(roomId) }
                rState.isInvite = false
                if (directRoomIds.contains(roomId)) {
                    rState.isDirect = true
                }

                // Parse summary (m.heroes, m.joined_member_count, m.invited_member_count) BEFORE timeline
                val summaryObj = roomObj["summary"]?.jsonObject
                summaryObj?.get("m.joined_member_count")?.jsonPrimitive?.intOrNull?.let { rState.joinedMemberCount = it }
                summaryObj?.get("m.invited_member_count")?.jsonPrimitive?.intOrNull?.let { rState.invitedMemberCount = it }
                summaryObj?.get("m.heroes")?.jsonArray?.mapNotNull { it.jsonPrimitive.content }?.let { heroes ->
                    if (heroes.isNotEmpty()) {
                        rState.heroUserIds = heroes
                        heroes.forEach { hUid ->
                            if (!rState.members.containsKey(hUid) && !globalProfiles.containsKey(hUid)) {
                                profilesNeeded.add(hUid)
                            }
                        }
                    }
                }
                if (rState.joinedMemberCount + rState.invitedMemberCount == 2 && rState.explicitName.isNullOrBlank()) {
                    rState.isDirect = true
                }

                roomObj["state"]?.jsonObject?.get("events")?.jsonArray?.forEach { stateElem ->
                    applyStateEvent(rState, stateElem.jsonObject)
                }

                val timelineObj = roomObj["timeline"]?.jsonObject
                val prevBatch = timelineObj?.get("prev_batch")?.jsonPrimitive?.content
                val limited = timelineObj?.get("limited")?.jsonPrimitive?.booleanOrNull
                var sawRoomCreate = false

                timelineObj?.get("events")?.jsonArray?.forEach { evElem ->
                    val evObj = evElem.jsonObject
                    val evType = evObj["type"]?.jsonPrimitive?.content
                    if (evType == "m.room.create") {
                        sawRoomCreate = true
                    }
                    val evId = evObj["event_id"]?.jsonPrimitive?.content
                    val existedBefore = evId != null && rState.events.containsKey(evId)
                    applyStateEvent(rState, evObj)
                    val evSender = evObj["sender"]?.jsonPrimitive?.content
                    val evTs = evObj["origin_server_ts"]?.jsonPrimitive?.longOrNull
                    if (evSender != null && evSender != session.userId && evType in activeUserEventTypes && evTs != null && evTs > 0L) {
                        recordUserActivityLocked(evSender, evTs, if (isInitialSync) null else touchedRoomIds)
                    }
                    evSender?.let { sUid ->
                        if (!rState.members.containsKey(sUid) && !globalProfiles.containsKey(sUid)) {
                            profilesNeeded.add(sUid)
                        }
                    }
                    val lockedRef = processTimelineEvent(rState, evObj, session, appendAtEnd = true)
                    if (lockedRef != null) {
                        missingSessionsToFetch.add(lockedRef)
                    } else if (!isInitialSync && !existedBefore && !evId.isNullOrBlank()) {
                        rState.events[evId]?.let { insertedMsg ->
                            buildIncomingAlertIfEligible(rState, insertedMsg, session)?.let { pendingAlerts.add(it) }
                        }
                    }
                }

                if (isInitialSync) {
                    if (limited == false || prevBatch.isNullOrBlank() || sawRoomCreate) {
                        rState.hasMoreHistory = false
                        rState.prevBatchToken = null
                    } else {
                        rState.prevBatchToken = prevBatch
                        rState.hasMoreHistory = true
                    }
                } else {
                    if (rState.prevBatchToken == null && rState.hasMoreHistory && !prevBatch.isNullOrBlank()) {
                        rState.prevBatchToken = prevBatch
                    }
                    if (sawRoomCreate) {
                        rState.hasMoreHistory = false
                        rState.prevBatchToken = null
                    }
                }

                roomObj["ephemeral"]?.jsonObject?.get("events")?.jsonArray?.forEach { ephElem ->
                    val eph = ephElem.jsonObject
                    when (eph["type"]?.jsonPrimitive?.content) {
                        "m.typing" -> {
                            val ids = eph["content"]?.jsonObject?.get("user_ids")?.jsonArray
                                ?.mapNotNull { it.jsonPrimitive.content }
                                ?.filter { it != session.userId }
                                .orEmpty()
                            val nowTyping = System.currentTimeMillis()
                            ids.forEach { uid ->
                                recordUserActivityLocked(uid, nowTyping, if (isInitialSync) null else touchedRoomIds)
                            }
                            rState.typingUserIds = ids.map { uid ->
                                resolveMemberDisplay(rState, uid).first
                            }
                        }
                        "m.receipt" -> {
                            eph["content"]?.jsonObject?.forEach { (receiptEventId, typesElem) ->
                                val typesObj = typesElem as? JsonObject ?: return@forEach
                                for (receiptKind in listOf("m.read", "m.read.private")) {
                                    val usersObj = typesObj[receiptKind] as? JsonObject ?: continue
                                    usersObj.forEach { (uid, metaElem) ->
                                        if (uid != session.userId && uid.startsWith("@")) {
                                            val explicitTs = (metaElem as? JsonObject)
                                                ?.get("ts")?.jsonPrimitive?.longOrNull
                                            if (explicitTs != null && explicitTs > 0L) {
                                                recordUserActivityLocked(uid, explicitTs, if (isInitialSync) null else touchedRoomIds)
                                            }
                                            val readTs = explicitTs ?: System.currentTimeMillis()
                                            val prev = rState.userReadReceipts[uid]
                                            if (prev == null || readTs >= prev.second) {
                                                rState.userReadReceipts[uid] = receiptEventId to readTs
                                                if (!rState.members.containsKey(uid) && !globalProfiles.containsKey(uid)) {
                                                    profilesNeeded.add(uid)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val unreadObj = roomObj["unread_notifications"]?.jsonObject
                unreadObj?.get("notification_count")?.jsonPrimitive?.intOrNull?.let { rState.unreadCount = it }
                unreadObj?.get("highlight_count")?.jsonPrimitive?.intOrNull?.let { rState.highlightCount = it }
            }

            // 4. Invited rooms
            roomsRoot?.get("invite")?.jsonObject?.forEach { (roomId, roomElem) ->
                touchedRoomIds.add(roomId)
                val roomObj = roomElem.jsonObject
                val rState = roomStates.getOrPut(roomId) { MutableRoomState(roomId) }
                rState.isInvite = true
                roomObj["invite_state"]?.jsonObject?.get("events")?.jsonArray?.forEach { stateElem ->
                    applyStateEvent(rState, stateElem.jsonObject)
                }
            }

            // 5. Left rooms
            roomsRoot?.get("leave")?.jsonObject?.keys?.forEach { leftRoomId ->
                touchedRoomIds.add(leftRoomId)
                roomStates.remove(leftRoomId)
            }

            if (newMegolmImported) {
                redecryptBufferedMessagesLocked(session.userId, session, pendingAlerts)
            }

            if (isInitialSync || newMegolmImported || accountDataChanged || touchedRoomIds.isNotEmpty()) {
                val dirtyRooms = if (isInitialSync || newMegolmImported || accountDataChanged) null else touchedRoomIds
                publishSnapshotsLocked(session.userId, dirtyRoomIds = dirtyRooms)
            }
        }

        pendingAlerts.forEach { alert ->
            onIncomingAlert?.invoke(alert)
        }

        if (olmStateDirty) {
            persistOlmState()
        }
        if (newMegolmImported) {
            sessionStore.saveMegolmCache(cryptoEngine.exportAllSessionKeys())
            if (_e2eeStatus.value is E2eeStatus.Unlocked) {
                _e2eeStatus.value = E2eeStatus.Unlocked(
                    importedSessionCount = cryptoEngine.sessionCount(),
                    deviceVerified = cryptoEngine.isDeviceCrossSigned(),
                )
            }
        }
        if (profilesNeeded.isNotEmpty()) {
            scheduleMissingProfileHydration(session, profilesNeeded)
        }
        if (isInitialSync || touchedRoomIds.isNotEmpty() || accountDataChanged) {
            val allKnownMemberUids = LinkedHashSet<String>().apply {
                addAll(directRoomPartner.values)
                roomStates.values.forEach { r ->
                    addAll(r.heroUserIds)
                    addAll(r.members.keys.take(40))
                }
            }
            if (allKnownMemberUids.isNotEmpty()) {
                scheduleCustomUsernameHydration(session, allKnownMemberUids)
            }
        }
        if (wedgedOlmSenders.isNotEmpty()) {
            wedgedOlmSenders.distinct().forEach { (senderUid, senderCurveKey) ->
                scheduleWedgedOlmRecovery(session, senderUid, senderCurveKey, bypassCooldown = false)
            }
        }
        if (newlyImportedForBackup.isNotEmpty()) {
            val batchCopy = newlyImportedForBackup.toList()
            engineScope.launch(Dispatchers.IO) {
                if (ensureBackupPublicKeyLoaded(session) != null) {
                    uploadSessionsBatchToOnlineBackup(session, batchCopy)
                }
            }
        }
        if (incomingOwnKeyRequests.isNotEmpty()) {
            val reqsCopy = incomingOwnKeyRequests.toList()
            engineScope.launch(Dispatchers.IO) {
                answerOwnRoomKeyRequests(session, reqsCopy)
            }
        }
        missingSessionsToFetch.distinctBy { "${it.roomId}|${it.sessionId}" }.forEach { ref ->
            scheduleMissingMegolmFetch(session, ref)
        }
        if (isInitialSync && !presenceEndpointUnsupported) {
            val dmPartnersToProbe = directRoomPartner.values
                .distinct()
                .filter { it.startsWith("@") && !userPresenceMap.containsKey(it) }
                .take(20)
            if (dmPartnersToProbe.isNotEmpty()) {
                engineScope.launch(Dispatchers.IO) {
                    for (uid in dmPartnersToProbe) {
                        if (presenceEndpointUnsupported) break
                        fetchUserPresence(uid)
                    }
                }
            }
        }
    }

    fun updateOwnPresenceAsync(online: Boolean) {
        val session = currentSession ?: return
        if (presenceEndpointUnsupported) return
        engineScope.launch(Dispatchers.IO) {
            val base = session.homeserverUrl.removeSuffix("/")
            val url = "$base/_matrix/client/v3/presence/${urlEncode(session.userId)}/status"
            val payload = buildJsonObject {
                put("presence", JsonPrimitive(if (online) "online" else "offline"))
            }.toString()
            runCatching {
                val req = authorizedRequest(url, session)
                    .put(payload.toRequestBody(jsonMediaType))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.code == 404 || body.contains("M_UNRECOGNIZED")) {
                        presenceEndpointUnsupported = true
                    }
                }
            }
        }
    }

    suspend fun refreshRoomPartnerPresence(roomId: String) {
        val session = currentSession ?: return
        val partnerId = stateMutex.withLock {
            val rState = roomStates[roomId] ?: return@withLock null
            computeRoomNameAndAvatar(rState, session.userId).third
        } ?: return
        fetchUserPresence(partnerId)
    }

    suspend fun fetchUserPresence(userId: String) {
        val session = currentSession ?: return
        if (presenceEndpointUnsupported || !userId.startsWith("@")) return
        if (!inFlightPresenceFetches.add(userId)) return
        try {
            val base = session.homeserverUrl.removeSuffix("/")
            val url = "$base/_matrix/client/v3/presence/${urlEncode(userId)}/status"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val req = authorizedRequest(url, session).get().build()
                    httpClient.newCall(req).execute().use { resp ->
                        resp.code to resp.body?.string().orEmpty()
                    }
                }.getOrNull()
            } ?: return

            val (code, body) = result
            if (code == 404 || body.contains("M_UNRECOGNIZED")) {
                presenceEndpointUnsupported = true
                return
            }
            if (code == 403 || code !in 200..299 || body.isBlank()) return

            val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return
            val rawState = obj["presence"]?.jsonPrimitive?.content
            val hasCurrentlyActive = obj.containsKey("currently_active")
            val currentlyActive = obj["currently_active"]?.jsonPrimitive?.booleanOrNull == true
            val lastActiveAgo = obj["last_active_ago"]?.jsonPrimitive?.longOrNull
            val hasStatusMsg = obj.containsKey("status_msg")
            val bareStub = isBareOfflinePresenceStub(
                rawPresence = rawState,
                hasCurrentlyActiveField = hasCurrentlyActive,
                lastActiveAgoMs = lastActiveAgo,
                hasStatusMsgField = hasStatusMsg,
            )
            if (!bareStub) {
                serverHasRealPresence = true
            } else if (!serverHasRealPresence) {
                // Homeserver has presence disabled and returns bare {"presence":"offline"} for all users.
                // Stop further /presence probes and never overwrite live activity state with that stub.
                presenceEndpointUnsupported = true
                return
            }
            val parsed = parseMatrixPresence(rawState, currentlyActive)
            val rec = UserPresenceRecord(
                state = parsed,
                currentlyActive = currentlyActive,
                lastActiveAgoMs = lastActiveAgo,
                updatedAtMs = System.currentTimeMillis(),
            )
            userPresenceMap[userId] = rec

            stateMutex.withLock {
                val affected = roomStates.entries.mapNotNull { (rid, rState) ->
                    val relevant = directRoomPartner[rid] == userId ||
                        rState.members.containsKey(userId) ||
                        rState.heroUserIds.contains(userId)
                    if (relevant) rid else null
                }.toSet()
                if (affected.isNotEmpty()) {
                    publishSnapshotsLocked(session.userId, dirtyRoomIds = affected)
                }
            }
        } finally {
            inFlightPresenceFetches.remove(userId)
        }
    }

    private fun describeWithheldCode(code: String?, reason: String?): String {
        val cleanReason = reason?.trim()?.takeIf { it.isNotEmpty() }
        return when (code) {
            "m.unverified" -> "Người gửi chỉ chia sẻ với thiết bị đã xác minh"
            "m.blacklisted" -> "Thiết bị này đã bị người gửi chặn"
            "m.no_olm" -> "Chưa đồng bộ khóa bảo mật với người gửi"
            "m.unavailable" -> "Người gửi không còn giữ khóa cho tin nhắn này"
            null, "" -> cleanReason ?: "Người gửi từ chối chia sẻ khóa"
            else -> cleanReason ?: "Người gửi không chia sẻ khóa tin nhắn này"
        }
    }

    private fun applyWithheldHintToRoomLocked(roomId: String, sessionId: String, hint: String) {
        val rState = roomStates[roomId] ?: return
        val updates = ArrayList<Pair<String, TimelineMessage>>()
        rState.events.forEach { (evId, msg) ->
            val locked = msg.content as? MessageContent.EncryptedLocked ?: return@forEach
            if (locked.sessionId == sessionId && locked.failureHint != hint) {
                updates.add(evId to msg.copy(content = locked.copy(failureHint = hint)))
            }
        }
        updates.forEach { (evId, updated) ->
            rState.events[evId] = updated
        }
    }

    private fun computeLockedFailureHint(
        roomId: String,
        sessionId: String,
        ciphertext: String,
        algorithm: String,
    ): String? {
        if (algorithm != "m.megolm.v1.aes-sha2") {
            return "Thuật toán chưa hỗ trợ ($algorithm)"
        }
        withheldKeyReasons["$roomId|$sessionId"]?.let { return it }
        if (sessionId.isNotBlank() && ciphertext.isNotBlank()) {
            val diag = cryptoEngine.diagnoseMegolmDecryptFailure(roomId, sessionId, ciphertext)
            when {
                diag.startsWith("ratchet_index_too_high:") ->
                    return "Tin cũ hơn thời điểm nhận khóa phòng ($diag)"
                diag == "bad_signature" ->
                    return "Chữ ký khóa phòng không khớp (bad_signature)"
                diag == "bad_mac" ->
                    return "Mã xác thực HMAC không khớp (bad_mac)"
                diag == "malformed_ciphertext" ->
                    return "Gói tin mã hóa bị hỏng hoặc thiếu dữ liệu"
            }
        }
        if (cachedBackupPrivateKey32 == null && !cachedBackupVersion.isNullOrBlank()) {
            return "Chưa mở khóa khôi phục E2EE (Recovery Key)"
        }
        return null
    }

    private fun isMessageUnrecoverableHistory(
        roomId: String,
        sessionId: String,
        algorithm: String,
        messageTimestampMs: Long,
    ): Boolean {
        if (algorithm != "m.megolm.v1.aes-sha2" || sessionId.isBlank()) return false
        if (cachedBackupPrivateKey32 == null) return false
        if (cryptoEngine.hasMegolmSession(roomId, sessionId)) return false
        val ageMs = System.currentTimeMillis() - messageTimestampMs
        if (ageMs < 5 * 60_000L) return false
        return confirmedMissingBackupSessions.contains("$roomId|$sessionId") ||
            confirmedBackupCheckedRooms.contains(roomId)
    }

    private fun answerOwnRoomKeyRequests(
        session: UserSession,
        requests: List<Pair<String, JsonObject>>,
    ) {
        if (requests.isEmpty()) return
        val base = session.homeserverUrl.removeSuffix("/")
        val ownDevices by lazy {
            queryRoomMemberDevices(base, session, setOf(session.userId))
                .associateBy { it.deviceId }
        }
        requests.forEach { (senderUid, reqContent) ->
            if (senderUid != session.userId) return@forEach
            val reqDeviceId = reqContent["requesting_device_id"]?.jsonPrimitive?.content ?: return@forEach
            if (reqDeviceId == session.deviceId) return@forEach
            val body = reqContent["body"]?.jsonObject ?: return@forEach
            val alg = body["algorithm"]?.jsonPrimitive?.content
            if (alg != "m.megolm.v1.aes-sha2") return@forEach
            val roomId = body["room_id"]?.jsonPrimitive?.content ?: return@forEach
            val sessionId = body["session_id"]?.jsonPrimitive?.content ?: return@forEach
            val forwardContent = cryptoEngine.buildForwardedRoomKeyContent(roomId, sessionId) ?: return@forEach
            val targetDevice = ownDevices[reqDeviceId] ?: return@forEach

            val otk = if (!cryptoEngine.hasOlmSessionWith(targetDevice.curve25519PubB64)) {
                claimOneTimeKeys(base, session, listOf(targetDevice))["${session.userId}|$reqDeviceId"]
            } else {
                null
            }
            val olmCipher = cryptoEngine.encryptOlmEventForDevice(
                recipientUserId = session.userId,
                recipientDeviceId = reqDeviceId,
                recipientCurvePubB64 = targetDevice.curve25519PubB64,
                recipientEdPubB64 = targetDevice.ed25519PubB64,
                claimedOneTimeKeyB64 = otk,
                innerType = "m.forwarded_room_key",
                innerContent = forwardContent,
            ) ?: return@forEach

            val sendBody = buildJsonObject {
                put(
                    "messages",
                    buildJsonObject {
                        put(
                            session.userId,
                            buildJsonObject {
                                put(reqDeviceId, olmCipher)
                            }
                        )
                    }
                )
            }
            val txnId = UUID.randomUUID().toString()
            var fwdCode = -1
            runCatching {
                val req = authorizedRequest(
                    "$base/_matrix/client/v3/sendToDevice/m.room.encrypted/${urlEncode(txnId)}",
                    session,
                ).put(sendBody.toString().toRequestBody(jsonMediaType)).build()
                httpClient.newCall(req).execute().use { resp ->
                    fwdCode = resp.code
                }
            }
            recordE2eeDebug("KEY_REQ_FWD", "toDev=$reqDeviceId room=$roomId sid=${sessionId.take(10)} http=$fwdCode")
        }
    }

    /**
     * Unwedges a broken/desynchronized Olm Double Ratchet session with a peer device by establishing
     * a fresh 3DH PreKey Olm session and sending an encrypted `m.dummy` to-device event so the peer
     * resets its outbound channel to us, then re-requesting any locked Megolm keys from that peer.
     */
    private fun scheduleWedgedOlmRecovery(
        session: UserSession,
        senderUserId: String,
        senderCurveKey: String,
        bypassCooldown: Boolean = false,
    ) {
        if (!senderUserId.startsWith("@") || senderCurveKey.isBlank()) return
        val key = "$senderUserId|$senderCurveKey"
        val now = System.currentTimeMillis()
        val cooldown = if (bypassCooldown) 30_000L else 15 * 60_000L
        val prevAttempt = wedgedOlmRecoveryCooldownMs[key] ?: 0L
        if (now - prevAttempt < cooldown) return
        wedgedOlmRecoveryCooldownMs[key] = now

        engineScope.launch(Dispatchers.IO) {
            if (currentSession?.accessToken != session.accessToken) return@launch
            val base = session.homeserverUrl.removeSuffix("/")
            val devices = queryRoomMemberDevices(base, session, setOf(senderUserId))
                .filter { it.curve25519PubB64 == senderCurveKey }
                .ifEmpty { queryRoomMemberDevices(base, session, setOf(senderUserId)) }
                .filter { !(it.userId == session.userId && it.deviceId == session.deviceId) }
            if (devices.isEmpty()) return@launch

            val claimedOtks = claimOneTimeKeys(base, session, devices)
            val byUserMessages = LinkedHashMap<String, MutableMap<String, JsonElement>>()
            for (target in devices) {
                val otk = claimedOtks["${target.userId}|${target.deviceId}"] ?: continue
                val olmCipher = cryptoEngine.encryptOlmEventForDevice(
                    recipientUserId = target.userId,
                    recipientDeviceId = target.deviceId,
                    recipientCurvePubB64 = target.curve25519PubB64,
                    recipientEdPubB64 = target.ed25519PubB64,
                    claimedOneTimeKeyB64 = otk,
                    innerType = "m.dummy",
                    innerContent = buildJsonObject {},
                    forceNewPreKeySession = true,
                )
                if (olmCipher != null) {
                    byUserMessages.getOrPut(target.userId) { LinkedHashMap() }[target.deviceId] = olmCipher
                }
            }
            if (byUserMessages.isEmpty()) return@launch

            persistOlmState()
            val body = buildJsonObject {
                put("messages", JsonObject(byUserMessages.mapValues { (_, m) -> JsonObject(m) }))
            }
            val txn = UUID.randomUUID().toString()
            val sent = runCatching {
                val req = authorizedRequest(
                    "$base/_matrix/client/v3/sendToDevice/m.room.encrypted/${urlEncode(txn)}",
                    session,
                ).put(body.toString().toRequestBody(jsonMediaType)).build()
                httpClient.newCall(req).execute().use { it.isSuccessful }
            }.getOrDefault(false)
            recordE2eeDebug("UNWEDGE", "peer=$senderUserId sk=${senderCurveKey.take(10)} devs=${devices.size} claimed=${claimedOtks.size} sent=$sent")

            if (sent) {
                val lockedForSender = stateMutex.withLock {
                    roomStates.values.flatMap { r ->
                        r.events.values.mapNotNull { m ->
                            val locked = m.content as? MessageContent.EncryptedLocked ?: return@mapNotNull null
                            if ((m.senderId == senderUserId || locked.senderKey == senderCurveKey) &&
                                locked.algorithm == "m.megolm.v1.aes-sha2"
                            ) {
                                Triple(r.roomId, locked.sessionId, locked.senderKey)
                            } else {
                                null
                            }
                        }
                    }.distinctBy { "${it.first}|${it.second}" }
                }
                lockedForSender.forEach { (rId, sId, sKey) ->
                    sendRoomKeyRequest(session, rId, sId, sKey, peerUserId = senderUserId, force = true)
                }
            }
        }
    }

    private fun scheduleMissingMegolmFetch(
        session: UserSession,
        ref: MissingMegolmRef,
        forceImmediate: Boolean = false,
    ) {
        if (ref.sessionId.isBlank() ||
            cryptoEngine.hasMegolmSessionForIndex(ref.roomId, ref.sessionId, ref.requiredIndex)
        ) return
        val dedupKey = "${ref.roomId}|${ref.sessionId}"
        if (forceImmediate) {
            engineScope.launch(Dispatchers.IO) {
                if (currentSession?.accessToken != session.accessToken) return@launch
                if (cachedBackupPrivateKey32 == null) {
                    ensureBackupPrivateKeyLoadedLightweight(session)
                }
                sendRoomKeyRequest(
                    session = session,
                    roomId = ref.roomId,
                    sessionId = ref.sessionId,
                    senderKey = ref.senderKey,
                    peerUserId = ref.senderUserId,
                    force = true,
                )
                val imported = tryFetchSessionFromOnlineBackup(session, ref.roomId, ref.sessionId)
                if (imported) {
                    sessionStore.saveMegolmCache(cryptoEngine.exportAllSessionKeys())
                    redecryptBufferedMessages(session)
                }
            }
            return
        }
        if (!inFlightSessionFetches.add(dedupKey)) return

        engineScope.launch(Dispatchers.IO) {
            try {
                if (cachedBackupPrivateKey32 == null) {
                    ensureBackupPrivateKeyLoadedLightweight(session)
                }
                sendRoomKeyRequest(
                    session = session,
                    roomId = ref.roomId,
                    sessionId = ref.sessionId,
                    senderKey = ref.senderKey,
                    peerUserId = ref.senderUserId,
                    force = false,
                )
                val delaysMs = longArrayOf(0L, 2500L, 6000L, 12_000L, 25_000L, 45_000L)
                for (waitMs in delaysMs) {
                    if (waitMs > 0) delay(waitMs)
                    if (currentSession?.accessToken != session.accessToken) return@launch
                    if (cryptoEngine.hasMegolmSessionForIndex(ref.roomId, ref.sessionId, ref.requiredIndex)) {
                        redecryptBufferedMessages(session)
                        return@launch
                    }
                    if (cachedBackupPrivateKey32 == null) {
                        ensureBackupPrivateKeyLoadedLightweight(session)
                    }
                    val imported = tryFetchSessionFromOnlineBackup(session, ref.roomId, ref.sessionId)
                    if (imported) {
                        sessionStore.saveMegolmCache(cryptoEngine.exportAllSessionKeys())
                        redecryptBufferedMessages(session)
                        if (_e2eeStatus.value is E2eeStatus.Unlocked) {
                            _e2eeStatus.value = E2eeStatus.Unlocked(
                                importedSessionCount = cryptoEngine.sessionCount(),
                                deviceVerified = cryptoEngine.isDeviceCrossSigned(),
                            )
                        }
                        if (cryptoEngine.hasMegolmSessionForIndex(ref.roomId, ref.sessionId, ref.requiredIndex)) {
                            return@launch
                        }
                    }
                }
            } finally {
                inFlightSessionFetches.remove(dedupKey)
            }
        }
    }

    private fun sendRoomKeyRequest(
        session: UserSession,
        roomId: String,
        sessionId: String,
        senderKey: String,
        peerUserId: String?,
        force: Boolean = false,
    ): Int? {
        val cooldownKey = "$roomId|$sessionId"
        val now = System.currentTimeMillis()
        if (!force) {
            val prev = roomKeyRequestCooldownMs[cooldownKey] ?: 0L
            if (now - prev < 45_000L) return null
        }
        roomKeyRequestCooldownMs[cooldownKey] = now

        val base = session.homeserverUrl.removeSuffix("/")
        val reqId = UUID.randomUUID().toString()
        val txnId = UUID.randomUUID().toString()
        val bodyObj = buildJsonObject {
            put("action", JsonPrimitive("request"))
            put("request_id", JsonPrimitive(reqId))
            put("requesting_device_id", JsonPrimitive(session.deviceId))
            put(
                "body",
                buildJsonObject {
                    put("algorithm", JsonPrimitive("m.megolm.v1.aes-sha2"))
                    put("room_id", JsonPrimitive(roomId))
                    put("session_id", JsonPrimitive(sessionId))
                    if (senderKey.isNotBlank()) {
                        put("sender_key", JsonPrimitive(senderKey))
                    }
                }
            )
        }
        val envelope = buildJsonObject {
            put(
                "messages",
                buildJsonObject {
                    put(session.userId, buildJsonObject { put("*", bodyObj) })
                    if (!peerUserId.isNullOrBlank() &&
                        peerUserId.startsWith("@") &&
                        peerUserId != session.userId
                    ) {
                        put(peerUserId, buildJsonObject { put("*", bodyObj) })
                    }
                }
            )
        }
        var httpCode: Int? = null
        runCatching {
            val req = authorizedRequest(
                "$base/_matrix/client/v3/sendToDevice/m.room_key_request/${urlEncode(txnId)}",
                session
            ).put(envelope.toString().toRequestBody(jsonMediaType)).build()
            httpClient.newCall(req).execute().use { resp ->
                httpCode = resp.code
            }
        }
        if (httpCode == null || httpCode !in 200..299) {
            recordE2eeDebug("KEY_REQ_OUT_ERR", "room=$roomId sid=${sessionId.take(10)} peer=$peerUserId http=$httpCode")
        }
        return httpCode
    }

    private fun tryFetchSessionFromOnlineBackup(
        session: UserSession,
        roomId: String,
        sessionId: String,
    ): Boolean {
        val backupPriv = cachedBackupPrivateKey32 ?: return false
        val base = session.homeserverUrl.removeSuffix("/")
        var version = cachedBackupVersion
        if (version.isNullOrBlank()) {
            version = fetchLatestBackupVersion(base, session)?.first
            cachedBackupVersion = version
        }
        if (version.isNullOrBlank()) return false

        val singleUrl =
            "$base/_matrix/client/v3/room_keys/keys/${urlEncode(roomId)}/${urlEncode(sessionId)}?version=${urlEncode(version)}"
        val importedDirect = runCatching {
            val req = authorizedRequest(singleUrl, session).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 404) {
                    confirmedMissingBackupSessions.add("$roomId|$sessionId")
                }
                if (!resp.isSuccessful) return@use false
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val sessionData = obj["session_data"]?.jsonObject ?: return@use false
                val keyB64 = cryptoEngine.decryptOnlineBackupSession(backupPriv, sessionData)
                val ok = !keyB64.isNullOrBlank() &&
                    cryptoEngine.importSessionKey(roomId, sessionId, keyB64, fromOnlineBackup = true)
                if (ok) {
                    confirmedMissingBackupSessions.remove("$roomId|$sessionId")
                }
                ok
            }
        }.getOrDefault(false)
        if (importedDirect) return true

        val refreshedLatest = fetchLatestBackupVersion(base, session)
        val refreshed = refreshedLatest?.first
        if (!refreshed.isNullOrBlank() && refreshed != version) {
            cachedBackupVersion = refreshed
            cachedBackupPublicKeyB64 = refreshedLatest.second ?: cachedBackupPublicKeyB64
            val retryUrl =
                "$base/_matrix/client/v3/room_keys/keys/${urlEncode(roomId)}/${urlEncode(sessionId)}?version=${urlEncode(refreshed)}"
            return runCatching {
                val req = authorizedRequest(retryUrl, session).get().build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 404) {
                        confirmedMissingBackupSessions.add("$roomId|$sessionId")
                    }
                    if (!resp.isSuccessful) return@use false
                    val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val sessionData = obj["session_data"]?.jsonObject ?: return@use false
                    val keyB64 = cryptoEngine.decryptOnlineBackupSession(backupPriv, sessionData)
                    val ok = !keyB64.isNullOrBlank() &&
                        cryptoEngine.importSessionKey(roomId, sessionId, keyB64, fromOnlineBackup = true)
                    if (ok) {
                        confirmedMissingBackupSessions.remove("$roomId|$sessionId")
                    }
                    ok
                }
            }.getOrDefault(false)
        }
        return false
    }

    private fun tryFetchRoomSessionsFromOnlineBackup(
        session: UserSession,
        roomId: String,
    ): Int {
        val backupPriv = cachedBackupPrivateKey32 ?: return 0
        val base = session.homeserverUrl.removeSuffix("/")
        var version = cachedBackupVersion
        if (version.isNullOrBlank()) {
            val latest = fetchLatestBackupVersion(base, session)
            version = latest?.first
            cachedBackupVersion = version
            cachedBackupPublicKeyB64 = latest?.second ?: cachedBackupPublicKeyB64
        }
        if (version.isNullOrBlank()) return 0

        fun fetchAndImport(ver: String): Pair<Boolean, Int> {
            val url = "$base/_matrix/client/v3/room_keys/keys/${urlEncode(roomId)}?version=${urlEncode(ver)}"
            return runCatching {
                val req = authorizedRequest(url, session).get().build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false to 0
                    confirmedBackupCheckedRooms.add(roomId)
                    val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val sessionsObj = obj["sessions"]?.jsonObject
                        ?: obj["rooms"]?.jsonObject?.get(roomId)?.jsonObject?.get("sessions")?.jsonObject
                        ?: return@use true to 0
                    var imported = 0
                    sessionsObj.forEach { (sessionId, sessionBackupElem) ->
                        val sessionData = sessionBackupElem.jsonObject["session_data"]?.jsonObject ?: return@forEach
                        val keyB64 = cryptoEngine.decryptOnlineBackupSession(backupPriv, sessionData)
                        if (!keyB64.isNullOrBlank() &&
                            cryptoEngine.importSessionKey(roomId, sessionId, keyB64, fromOnlineBackup = true)
                        ) {
                            confirmedMissingBackupSessions.remove("$roomId|$sessionId")
                            imported++
                        }
                    }
                    true to imported
                }
            }.getOrDefault(false to 0)
        }

        val (firstOk, firstCount) = fetchAndImport(version)
        if (firstOk && firstCount > 0) return firstCount

        val refreshedLatest = fetchLatestBackupVersion(base, session)
        val refreshed = refreshedLatest?.first
        if (!refreshed.isNullOrBlank() && refreshed != version) {
            cachedBackupVersion = refreshed
            cachedBackupPublicKeyB64 = refreshedLatest.second ?: cachedBackupPublicKeyB64
            val (_, retryCount) = fetchAndImport(refreshed)
            return retryCount
        }
        return firstCount
    }

    private fun fetchLatestBackupVersion(base: String, session: UserSession): Pair<String, String?>? {
        return runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/room_keys/version", session).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val ver = obj["version"]?.jsonPrimitive?.content ?: return null
                val pubKey = obj["auth_data"]?.jsonObject?.get("public_key")?.jsonPrimitive?.content
                ver to pubKey
            }
        }.getOrNull()
    }

    private fun applyStateEvent(rState: MutableRoomState, ev: JsonObject) {
        val type = ev["type"]?.jsonPrimitive?.content ?: return
        val stateKey = ev["state_key"]?.jsonPrimitive?.content
        val content = ev["content"]?.jsonObject ?: return

        when (type) {
            "m.room.name" -> {
                rState.explicitName = content["name"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }
            }
            "m.room.canonical_alias" -> {
                content["alias"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    rState.canonicalAlias = it
                }
            }
            "m.room.topic" -> {
                rState.topic = content["topic"]?.jsonPrimitive?.content?.trim().orEmpty()
            }
            "m.room.avatar" -> {
                content["url"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    rState.avatarMxc = it
                }
            }
            "m.room.encryption" -> {
                rState.isEncrypted = true
                rState.encryptionCheckedFromServer = true
            }
            "m.room.join_rules" -> {
                rState.isPublic = content["join_rule"]?.jsonPrimitive?.content == "public"
            }
            "m.room.pinned_events" -> {
                rState.pinnedEventIds = content["pinned"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.content.takeIf { id -> id.isNotBlank() } }
                    .orEmpty()
            }
            "m.room.power_levels" -> {
                content["users"]?.jsonObject?.forEach { (uid, plElem) ->
                    plElem.jsonPrimitive.intOrNull?.let { pl ->
                        rState.powerLevels[uid] = pl
                        rState.members[uid]?.let { m -> rState.members[uid] = m.copy(powerLevel = pl) }
                    }
                }
            }
            "m.room.create" -> {
                if (content["type"]?.jsonPrimitive?.content == "m.space") {
                    rState.isSpace = true
                }
            }
            "im.vector.modular.widgets", "m.widget" -> {
                val widgetType = content["type"]?.jsonPrimitive?.content.orEmpty()
                if (widgetType.equals("jitsi", ignoreCase = true) || widgetType.equals("m.jitsi", ignoreCase = true)) {
                    val dataObj = content["data"]?.jsonObject
                    val confId = dataObj?.get("conferenceId")?.jsonPrimitive?.content?.trim()
                    val domain = dataObj?.get("domain")?.jsonPrimitive?.content?.trim()
                        ?.takeIf { it.isNotEmpty() } ?: "meet.element.io"
                    if (!confId.isNullOrBlank()) {
                        rState.activeJitsiConferenceId = confId
                        rState.activeJitsiDomain = domain
                    } else if (content.isEmpty()) {
                        rState.activeJitsiConferenceId = null
                    }
                }
            }
            "m.room.member" -> {
                if (!stateKey.isNullOrBlank()) {
                    val membership = content["membership"]?.jsonPrimitive?.content ?: "join"
                    if (membership == "join" || membership == "invite") {
                        val rawDisplay = content["displayname"]?.jsonPrimitive?.content?.trim()
                        val dName = rawDisplay?.takeIf { it.isNotEmpty() }
                            ?: globalProfiles[stateKey]?.first?.takeIf { it.isNotBlank() }
                            ?: fallbackLocalpart(stateKey)
                        val av = content["avatar_url"]?.jsonPrimitive?.content?.trim().orEmpty()
                            .ifBlank { globalProfiles[stateKey]?.second.orEmpty() }
                        if (!rawDisplay.isNullOrBlank() || av.isNotBlank()) {
                            globalProfiles[stateKey] = dName to av
                        }
                        rState.members[stateKey] = RoomMember(
                            userId = stateKey,
                            displayName = dName,
                            avatarMxc = av,
                            powerLevel = rState.powerLevels[stateKey] ?: 0,
                            membership = membership,
                            customUsername = customUsernames[stateKey].orEmpty(),
                        )
                        if (content["is_direct"]?.jsonPrimitive?.booleanOrNull == true) {
                            rState.isDirect = true
                        }
                    } else if (membership == "leave" || membership == "ban") {
                        rState.members.remove(stateKey)
                        cryptoEngine.invalidateOutboundMegolmSession(rState.roomId)
                    }
                }
            }
        }
    }

    private fun recomputeReactionsForTargetLocked(
        rState: MutableRoomState,
        targetEventId: String,
        myUserId: String,
    ): Pair<Map<String, List<String>>, Map<String, String>> {
        val grouped = LinkedHashMap<String, LinkedHashSet<String>>()
        val myEventIds = LinkedHashMap<String, String>()
        rState.reactionRecordsByEventId.values.forEach { rec ->
            if (rec.targetEventId == targetEventId) {
                grouped.getOrPut(rec.emoji) { LinkedHashSet() }.add(rec.senderId)
                if (rec.senderId == myUserId) {
                    myEventIds[rec.emoji] = rec.eventId
                }
            }
        }
        return grouped.mapValues { it.value.toList() } to myEventIds
    }

    private fun processTimelineEvent(
        rState: MutableRoomState,
        ev: JsonObject,
        session: UserSession,
        appendAtEnd: Boolean,
    ): MissingMegolmRef? {
        val eventId = ev["event_id"]?.jsonPrimitive?.content ?: return null
        val sender = ev["sender"]?.jsonPrimitive?.content ?: return null
        val ts = ev["origin_server_ts"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
        val rawType = ev["type"]?.jsonPrimitive?.content ?: return null
        val rawContent = ev["content"]?.jsonObject ?: JsonObject(emptyMap())

        val txnId = ev["unsigned"]?.jsonObject?.get("transaction_id")?.jsonPrimitive?.content
        if (!txnId.isNullOrBlank()) {
            rState.events.remove("local:$txnId")
        }

        if (rawType == "m.room.redaction") {
            val redactedId = ev["redacts"]?.jsonPrimitive?.content
                ?: rawContent["redacts"]?.jsonPrimitive?.content
            if (!redactedId.isNullOrBlank()) {
                // Check if redacting a reaction
                val removedReaction = rState.reactionRecordsByEventId.remove(redactedId)
                if (removedReaction != null) {
                    val (updatedMap, updatedMine) = recomputeReactionsForTargetLocked(
                        rState,
                        removedReaction.targetEventId,
                        session.userId,
                    )
                    rState.events[removedReaction.targetEventId]?.let { existing ->
                        rState.events[removedReaction.targetEventId] = existing.copy(
                            reactions = updatedMap,
                            myReactionEventIds = updatedMine,
                        )
                    }
                }
                rState.events[redactedId]?.let { existing ->
                    rState.events[redactedId] = existing.copy(content = MessageContent.Redacted)
                }
            }
            return null
        }

        val isRedactedByServer = ev["unsigned"]?.jsonObject?.containsKey("redacted_because") == true ||
            (rawType == "m.room.encrypted" && rawContent.isEmpty())
        if (isRedactedByServer) {
            val (senderName, senderAvatar) = resolveMemberDisplay(rState, sender)
            insertMessage(
                rState,
                TimelineMessage(
                    eventId = eventId,
                    roomId = rState.roomId,
                    senderId = sender,
                    senderName = senderName,
                    senderAvatarMxc = senderAvatar,
                    timestamp = ts,
                    content = MessageContent.Redacted,
                    isOutgoing = sender == session.userId,
                ),
                appendAtEnd,
            )
            return null
        }

        var effectiveType = rawType
        var effectiveContent = rawContent
        val outerRelatesTo = rawContent["m.relates_to"]?.jsonObject

        if (rawType == "m.room.encrypted") {
            rState.isEncrypted = true
            rState.encryptionCheckedFromServer = true
            val alg = rawContent["algorithm"]?.jsonPrimitive?.content.orEmpty()
            val sessionId = rawContent["session_id"]?.jsonPrimitive?.content.orEmpty()
            val senderKey = rawContent["sender_key"]?.jsonPrimitive?.content.orEmpty()
            val ciphertext = rawContent["ciphertext"]?.jsonPrimitive?.content.orEmpty()

            val decrypted = if (alg == "m.megolm.v1.aes-sha2" && sessionId.isNotBlank() && ciphertext.isNotBlank()) {
                cryptoEngine.decryptMegolmEvent(rState.roomId, sessionId, ciphertext)
            } else {
                null
            }

            if (decrypted != null) {
                effectiveType = decrypted["type"]?.jsonPrimitive?.content ?: "m.room.message"
                val innerObj = decrypted["content"]?.jsonObject ?: JsonObject(emptyMap())
                effectiveContent = if (!innerObj.containsKey("m.relates_to") && outerRelatesTo != null) {
                    val merged = LinkedHashMap<String, JsonElement>(innerObj)
                    merged["m.relates_to"] = outerRelatesTo
                    JsonObject(merged)
                } else {
                    innerObj
                }
            } else {
                val (senderName, senderAvatar) = resolveMemberDisplay(rState, sender)
                val lockedMsg = TimelineMessage(
                    eventId = eventId,
                    roomId = rState.roomId,
                    senderId = sender,
                    senderName = senderName,
                    senderAvatarMxc = senderAvatar,
                    timestamp = ts,
                    content = MessageContent.EncryptedLocked(
                        sessionId = sessionId,
                        senderKey = senderKey,
                        ciphertext = ciphertext,
                        algorithm = alg,
                        outerRelatesToJson = outerRelatesTo?.toString(),
                        failureHint = computeLockedFailureHint(rState.roomId, sessionId, ciphertext, alg),
                        isUnrecoverableHistory = isMessageUnrecoverableHistory(rState.roomId, sessionId, alg, ts),
                    ),
                    isOutgoing = sender == session.userId,
                )
                insertMessage(rState, lockedMsg, appendAtEnd)
                return if (alg == "m.megolm.v1.aes-sha2" && sessionId.isNotBlank()) {
                    MissingMegolmRef(
                        roomId = rState.roomId,
                        sessionId = sessionId,
                        senderKey = senderKey,
                        senderUserId = sender,
                        requiredIndex = cryptoEngine.extractMegolmMessageIndex(ciphertext),
                    )
                } else {
                    null
                }
            }
        }

        if (effectiveType == "m.reaction") {
            val rel = effectiveContent["m.relates_to"]?.jsonObject ?: return null
            if (rel["rel_type"]?.jsonPrimitive?.content == "m.annotation") {
                val targetId = rel["event_id"]?.jsonPrimitive?.content ?: return null
                val emoji = rel["key"]?.jsonPrimitive?.content ?: return null
                rState.reactionRecordsByEventId[eventId] = ReactionRecord(
                    eventId = eventId,
                    targetEventId = targetId,
                    emoji = emoji,
                    senderId = sender,
                )
                val (updatedMap, updatedMine) = recomputeReactionsForTargetLocked(rState, targetId, session.userId)
                rState.events[targetId]?.let { msg ->
                    rState.events[targetId] = msg.copy(
                        reactions = updatedMap,
                        myReactionEventIds = updatedMine,
                    )
                }
            }
            return null
        }

        // Poll Response (MSC3381 & stable m.poll.response)
        if (effectiveType == "org.matrix.msc3381.poll.response" || effectiveType == "m.poll.response") {
            recordPollVoteLocked(rState, eventId, sender, ts, effectiveContent, session.userId)
            return null
        }

        // Poll End (MSC3381 & stable m.poll.end)
        if (effectiveType == "org.matrix.msc3381.poll.end" || effectiveType == "m.poll.end") {
            recordPollEndLocked(rState, ts, effectiveContent, session.userId)
            return null
        }

        // Poll Start (MSC3381 & stable m.poll.start)
        if (effectiveType == "org.matrix.msc3381.poll.start" || effectiveType == "m.poll.start") {
            val relates = effectiveContent["m.relates_to"]?.jsonObject
            if (relates?.get("rel_type")?.jsonPrimitive?.content == "m.replace") {
                val targetPollId = relates["event_id"]?.jsonPrimitive?.content
                val newObj = effectiveContent["m.new_content"]?.jsonObject ?: effectiveContent
                val editedPoll = parsePollStartContent(newObj)
                if (!targetPollId.isNullOrBlank() && editedPoll != null) {
                    val recomputed = recomputePollContentLocked(rState, targetPollId, editedPoll, session.userId)
                    rState.events[targetPollId]?.let { existing ->
                        rState.events[targetPollId] = existing.copy(content = recomputed)
                    }
                }
                return null
            }
            val basePoll = parsePollStartContent(effectiveContent) ?: return null
            val hydratedPoll = recomputePollContentLocked(rState, eventId, basePoll, session.userId)
            val (senderName, senderAvatar) = resolveMemberDisplay(rState, sender)
            val (reactionsMap, myReactionIds) = recomputeReactionsForTargetLocked(rState, eventId, session.userId)
            insertMessage(
                rState = rState,
                message = TimelineMessage(
                    eventId = eventId,
                    roomId = rState.roomId,
                    senderId = sender,
                    senderName = senderName,
                    senderAvatarMxc = senderAvatar,
                    timestamp = ts,
                    content = hydratedPoll,
                    isOutgoing = sender == session.userId,
                    reactions = reactionsMap,
                    myReactionEventIds = myReactionIds,
                ),
                appendAtEnd = appendAtEnd,
            )
            return null
        }

        // Matrix VoIP 1:1 Call Signaling & History Events (`m.call.*` & `org.matrix.call.*`)
        if (effectiveType.startsWith("m.call.") || effectiveType.startsWith("org.matrix.call.")) {
            val unsignedAge = ev["unsigned"]?.jsonObject?.get("age")?.jsonPrimitive?.longOrNull
            handleCallEventLocked(
                rState = rState,
                eventId = eventId,
                sender = sender,
                ts = ts,
                unsignedAgeMs = unsignedAge,
                callEventType = effectiveType,
                content = effectiveContent,
                session = session,
                appendAtEnd = appendAtEnd,
                isLiveIncremental = sinceToken != null && appendAtEnd,
            )
            return null
        }

        // Top-level Matrix Sticker event (m.sticker)
        if (effectiveType == "m.sticker") {
            val stickerContent = parseStickerEventContent(effectiveContent) ?: return null
            val relatesTo = effectiveContent["m.relates_to"]?.jsonObject
            val replyPreview = extractReplyPreviewLocked(rState, relatesTo)
            val (senderName, senderAvatar) = resolveMemberDisplay(rState, sender)
            val (reactionsMap, myReactionIds) = recomputeReactionsForTargetLocked(rState, eventId, session.userId)
            insertMessage(
                rState = rState,
                message = TimelineMessage(
                    eventId = eventId,
                    roomId = rState.roomId,
                    senderId = sender,
                    senderName = senderName,
                    senderAvatarMxc = senderAvatar,
                    timestamp = ts,
                    content = stickerContent,
                    isOutgoing = sender == session.userId,
                    replyTo = replyPreview,
                    reactions = reactionsMap,
                    myReactionEventIds = myReactionIds,
                ),
                appendAtEnd = appendAtEnd,
            )
            return null
        }

        if (effectiveType != "m.room.message" &&
            effectiveType != "org.matrix.msc1767.notice" &&
            effectiveType != "org.matrix.msc1767.message"
        ) return null

        val relatesTo = effectiveContent["m.relates_to"]?.jsonObject
        if (relatesTo?.get("rel_type")?.jsonPrimitive?.content == "m.replace") {
            val targetId = relatesTo["event_id"]?.jsonPrimitive?.content
            val newContentObj = effectiveContent["m.new_content"]?.jsonObject ?: effectiveContent
            val parsedNew = parseMessageContent(newContentObj, effectiveType)
            if (!targetId.isNullOrBlank() && parsedNew is MessageContent.Text) {
                rState.events[targetId]?.let { oldMsg ->
                    rState.events[targetId] = oldMsg.copy(
                        content = parsedNew.copy(isEdited = true)
                    )
                }
            }
            return null
        }

        val parsedContent = parseMessageContent(effectiveContent, effectiveType) ?: return null
        val rawBodyForReply = effectiveContent["body"]?.jsonPrimitive?.content
        val rawHtmlForReply = effectiveContent["formatted_body"]?.jsonPrimitive?.content
        val replyPreview = extractReplyPreviewLocked(
            rState = rState,
            relatesTo = relatesTo,
            rawBody = rawBodyForReply,
            formattedBody = rawHtmlForReply,
        )
        val hasInReplyTo = replyPreview != null ||
            relatesTo?.get("m.in_reply_to")?.jsonObject != null ||
            rawHtmlForReply?.contains("<mx-reply>", ignoreCase = true) == true

        val cleanContent = when {
            hasInReplyTo && parsedContent is MessageContent.Text ->
                parsedContent.copy(
                    body = stripMatrixReplyFallbackText(parsedContent.body),
                    formattedBody = stripMxReplyHtml(parsedContent.formattedBody),
                )
            hasInReplyTo && parsedContent is MessageContent.Notice ->
                parsedContent.copy(
                    body = stripMatrixReplyFallbackText(parsedContent.body),
                    formattedBody = stripMxReplyHtml(parsedContent.formattedBody),
                )
            else -> parsedContent
        }

        val (senderName, senderAvatar) = resolveMemberDisplay(rState, sender)
        val (reactionsMap, myReactionIds) = recomputeReactionsForTargetLocked(rState, eventId, session.userId)
        val message = TimelineMessage(
            eventId = eventId,
            roomId = rState.roomId,
            senderId = sender,
            senderName = senderName,
            senderAvatarMxc = senderAvatar,
            timestamp = ts,
            content = cleanContent,
            isOutgoing = sender == session.userId,
            replyTo = replyPreview,
            reactions = reactionsMap,
            myReactionEventIds = myReactionIds,
        )
        insertMessage(rState, message, appendAtEnd)
        return null
    }

    private fun insertMessage(
        rState: MutableRoomState,
        message: TimelineMessage,
        appendAtEnd: Boolean,
    ) {
        if (appendAtEnd || rState.events.isEmpty()) {
            rState.events[message.eventId] = message
        } else {
            if (!rState.events.containsKey(message.eventId)) {
                val rebuilt = LinkedHashMap<String, TimelineMessage>(rState.events.size + 1)
                rebuilt[message.eventId] = message
                rebuilt.putAll(rState.events)
                rState.events.clear()
                rState.events.putAll(rebuilt)
            }
        }
    }

    private fun parseEncryptedFile(fileObj: JsonObject?): EncryptedFileInfo? {
        if (fileObj == null) return null
        val url = fileObj["url"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return null
        val keyK = fileObj["key"]?.jsonObject?.get("k")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return null
        val iv = fileObj["iv"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return null
        val sha256 = fileObj["hashes"]?.jsonObject?.get("sha256")?.jsonPrimitive?.content
        return EncryptedFileInfo(url = url, keyK = keyK, iv = iv, sha256 = sha256)
    }

    private fun targetFormattedBodyForQuote(content: MessageContent): String? = when (content) {
        is MessageContent.Text -> stripMxReplyHtml(content.formattedBody)
        is MessageContent.Notice -> stripMxReplyHtml(content.formattedBody)
        else -> null
    }

    private fun extractReplyPreviewLocked(
        rState: MutableRoomState,
        relatesTo: JsonObject?,
        rawBody: String? = null,
        formattedBody: String? = null,
        extraLookup: Map<String, TimelineMessage>? = null,
    ): ReplyPreview? {
        val replyEventId = relatesTo?.get("m.in_reply_to")?.jsonObject
            ?.get("event_id")?.jsonPrimitive?.content ?: return null

        val target = extraLookup?.get(replyEventId) ?: rState.events[replyEventId]
        if (target != null) {
            val cleanBody = cleanBodyLinksAndMentions(previewTextForContent(target.content)) { uid ->
                resolveMemberDisplay(rState, uid).first
            }
            return ReplyPreview(
                eventId = replyEventId,
                senderName = target.senderName,
                body = cleanBody,
                formattedBody = targetFormattedBodyForQuote(target.content),
            )
        }

        // Fallback when replied-to event predates the in-memory sync window: parse <mx-reply> or `> ` fallback
        if (!formattedBody.isNullOrBlank()) {
            val mxBlock = MxReplyBlockRegex.find(formattedBody)?.value
            if (mxBlock != null) {
                val anchors = HtmlAnchorMentionRegex.findAll(mxBlock).toList()
                val senderAnchor = anchors.firstOrNull { a ->
                    extractLoChatOrMatrixTarget(a.groupValues[1])?.startsWith("@") == true
                } ?: anchors.getOrNull(1)
                val senderUid = senderAnchor?.let { extractLoChatOrMatrixTarget(it.groupValues[1]) }
                val senderLabel = when {
                    senderUid != null -> resolveMemberDisplay(rState, senderUid).first
                    senderAnchor != null -> senderAnchor.groupValues[2].replace(AllHtmlTagsRegex, "").trim()
                    else -> "Tin nhắn trước"
                }
                val afterBr = mxBlock
                    .substringAfter("<br/>", missingDelimiterValue = mxBlock.substringAfter("<br>", missingDelimiterValue = ""))
                    .substringBeforeLast("</blockquote>")
                    .trim()
                val cleanQuotedText = cleanBodyLinksAndMentions(
                    afterBr.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
                        .replace(AllHtmlTagsRegex, "")
                ) { uid -> resolveMemberDisplay(rState, uid).first }

                if (cleanQuotedText.isNotBlank() || afterBr.isNotBlank()) {
                    return ReplyPreview(
                        eventId = replyEventId,
                        senderName = senderLabel,
                        body = cleanQuotedText.ifBlank { "Tin nhắn" },
                        formattedBody = afterBr.takeIf { it.isNotBlank() },
                    )
                }
            }
        }

        if (!rawBody.isNullOrBlank()) {
            val quoteLines = rawBody.lines().takeWhile { it.trimStart().startsWith(">") }
            if (quoteLines.isNotEmpty()) {
                val firstStripped = quoteLines.first().trimStart().removePrefix(">").trim()
                val senderMatch = Regex("^<(@[^>]+)>\\s*(.*)$").find(firstStripped)
                val senderLabel = senderMatch?.groupValues?.get(1)?.let { resolveMemberDisplay(rState, it).first }
                    ?: "Tin nhắn trước"
                val firstRest = senderMatch?.groupValues?.get(2) ?: firstStripped
                val restLines = quoteLines.drop(1).map { it.trimStart().removePrefix(">").trim() }
                val combined = (listOf(firstRest) + restLines).filter { it.isNotEmpty() }.joinToString(" ")
                val cleaned = cleanBodyLinksAndMentions(combined) { uid -> resolveMemberDisplay(rState, uid).first }
                return ReplyPreview(
                    eventId = replyEventId,
                    senderName = senderLabel,
                    body = cleaned.ifBlank { "Tin nhắn" },
                )
            }
        }

        return null
    }

    private fun parseStickerEventContent(content: JsonObject): MessageContent.Sticker? {
        val encFile = parseEncryptedFile(content["file"]?.jsonObject)
        val mxcUrl = content["url"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: encFile?.url
            ?: return null
        val infoObj = content["info"]?.jsonObject
        val thumbEnc = parseEncryptedFile(infoObj?.get("thumbnail_file")?.jsonObject)
        val thumbMxc = infoObj?.get("thumbnail_url")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: thumbEnc?.url
        val body = content["body"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { "Sticker" }
        return MessageContent.Sticker(
            body = body,
            mxcUrl = mxcUrl,
            mimeType = infoObj?.get("mimetype")?.jsonPrimitive?.content ?: "image/webp",
            width = infoObj?.get("w")?.jsonPrimitive?.intOrNull,
            height = infoObj?.get("h")?.jsonPrimitive?.intOrNull,
            encryptedFile = encFile,
            thumbnailMxcUrl = thumbMxc,
            thumbnailEncryptedFile = thumbEnc,
        )
    }

    private fun parsePollStartContent(content: JsonObject): MessageContent.Poll? {
        val pollObj = content["org.matrix.msc3381.poll.start"]?.jsonObject
            ?: content["m.poll.start"]?.jsonObject
            ?: return null
        val qObj = pollObj["question"]?.jsonObject
        val question = (
            qObj?.get("org.matrix.msc1767.text")?.jsonPrimitive?.content
                ?: qObj?.get("m.text")?.jsonPrimitive?.content
                ?: qObj?.get("body")?.jsonPrimitive?.content
                ?: content["body"]?.jsonPrimitive?.content
            )?.trim().orEmpty()
        if (question.isEmpty()) return null

        val kindStr = pollObj["kind"]?.jsonPrimitive?.content.orEmpty()
        val isDisclosed = !kindStr.contains("undisclosed", ignoreCase = true)
        val maxSelections = pollObj["max_selections"]?.jsonPrimitive?.intOrNull?.coerceIn(1, 20) ?: 1
        val isAnonymous = content["anonymous"]?.jsonPrimitive?.booleanOrNull == true ||
            pollObj["anonymous"]?.jsonPrimitive?.booleanOrNull == true

        val options = pollObj["answers"]?.jsonArray?.mapIndexedNotNull { idx, elem ->
            val ans = elem as? JsonObject ?: return@mapIndexedNotNull null
            val id = ans["id"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() } ?: "opt_$idx"
            val text = (
                ans["org.matrix.msc1767.text"]?.jsonPrimitive?.content
                    ?: ans["m.text"]?.jsonPrimitive?.content
                    ?: ans["body"]?.jsonPrimitive?.content
                )?.trim().orEmpty()
            if (text.isEmpty()) null else PollOption(id = id, text = text)
        }.orEmpty()
        if (options.isEmpty()) return null

        return MessageContent.Poll(
            question = question,
            options = options,
            isDisclosed = isDisclosed,
            maxSelections = maxSelections,
            isAnonymous = isAnonymous,
        )
    }

    private fun recordPollVoteLocked(
        rState: MutableRoomState,
        voteEventId: String,
        senderId: String,
        ts: Long,
        content: JsonObject,
        myUserId: String,
    ) {
        val rel = content["m.relates_to"]?.jsonObject ?: return
        val pollId = rel["event_id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return
        val respObj = content["org.matrix.msc3381.poll.response"]?.jsonObject
            ?: content["m.poll.response"]?.jsonObject
            ?: return
        val answers = respObj["answers"]?.jsonArray
            ?.mapNotNull { it.jsonPrimitive.content.trim().takeIf { s -> s.isNotEmpty() } }
            .orEmpty()
        rState.pollVoteRecords[voteEventId] = PollVoteRecord(
            eventId = voteEventId,
            pollEventId = pollId,
            senderId = senderId,
            answerIds = answers,
            timestamp = ts,
        )
        rState.events[pollId]?.let { existing ->
            val poll = existing.content as? MessageContent.Poll ?: return
            rState.events[pollId] = existing.copy(
                content = recomputePollContentLocked(rState, pollId, poll, myUserId)
            )
        }
    }

    private fun recordPollEndLocked(
        rState: MutableRoomState,
        ts: Long,
        content: JsonObject,
        myUserId: String,
    ) {
        val pollId = content["m.relates_to"]?.jsonObject
            ?.get("event_id")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return
        val prevEnd = rState.pollEndRecords[pollId]
        if (prevEnd == null || ts < prevEnd) {
            rState.pollEndRecords[pollId] = ts
        }
        rState.events[pollId]?.let { existing ->
            val poll = existing.content as? MessageContent.Poll ?: return
            rState.events[pollId] = existing.copy(
                content = recomputePollContentLocked(rState, pollId, poll, myUserId)
            )
        }
    }

    private fun recomputePollContentLocked(
        rState: MutableRoomState,
        pollEventId: String,
        base: MessageContent.Poll,
        myUserId: String,
    ): MessageContent.Poll {
        val endedAt = rState.pollEndRecords[pollEventId]
        val isEnded = endedAt != null
        val validOptionIds = base.options.map { it.id }.toSet()

        // Per MSC3381: keep only the latest vote per sender (cast at or before endedAt if ended)
        val latestByVoter = LinkedHashMap<String, PollVoteRecord>()
        rState.pollVoteRecords.values.forEach { rec ->
            if (rec.pollEventId != pollEventId) return@forEach
            if (endedAt != null && rec.timestamp > endedAt + 5_000L) return@forEach
            val prev = latestByVoter[rec.senderId]
            if (prev == null || rec.timestamp >= prev.timestamp) {
                latestByVoter[rec.senderId] = rec
            }
        }

        val grouped = LinkedHashMap<String, MutableList<String>>()
        base.options.forEach { grouped[it.id] = ArrayList() }
        var mySelected = emptySet<String>()
        var activeVotersCount = 0

        latestByVoter.forEach { (uid, rec) ->
            val picked = rec.answerIds.filter { validOptionIds.contains(it) }.distinct().take(base.maxSelections)
            if (picked.isNotEmpty()) {
                activeVotersCount++
                picked.forEach { optId -> grouped.getOrPut(optId) { ArrayList() }.add(uid) }
            }
            if (uid == myUserId) {
                mySelected = picked.toSet()
            }
        }

        return base.copy(
            isEnded = isEnded,
            endedAt = endedAt,
            votesByOptionId = grouped.mapValues { (_, uids) ->
                uids.map { u -> resolveMemberDisplay(rState, u).first }
            },
            mySelectedOptionIds = mySelected,
            totalVoters = activeVotersCount,
        )
    }

    private val HtmlImgTagRegex = Regex("""<img\b([^>]*)/?>""", RegexOption.IGNORE_CASE)
    private val HtmlAttrRegex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
    private val MatrixMediaPathRegex = Regex("""/_matrix/(?:media/(?:r0|v3)|client/v1/media)/(?:download|thumbnail)/([^/?#]+)/([^/?#]+)""")

    /**
     * Extracts inline `<img src="...">` elements from `formatted_body` (matching LoChat Desktop
     * module 33887 `transformTags.img`) plus `files`/`images` arrays on `c.form` / `m.notice`.
     */
    private fun extractInlineHtmlImages(
        formattedBody: String?,
        content: JsonObject,
    ): List<InlineHtmlImage> {
        val result = ArrayList<InlineHtmlImage>()
        val seenKeys = HashSet<String>()

        if (!formattedBody.isNullOrBlank() && formattedBody.contains("<img", ignoreCase = true)) {
            val withoutReply = formattedBody.replace(Regex("<mx-reply>[\\s\\S]*?</mx-reply>", RegexOption.IGNORE_CASE), "")
            for (imgMatch in HtmlImgTagRegex.findAll(withoutReply)) {
                val attrsRaw = imgMatch.groupValues[1]
                val attrs = HashMap<String, String>()
                for (a in HtmlAttrRegex.findAll(attrsRaw)) {
                    val key = a.groupValues[1].lowercase()
                    val value = a.groups[2]?.value ?: a.groups[3]?.value ?: a.groups[4]?.value ?: ""
                    attrs[key] = value
                }
                val rawSrc = attrs["src"]?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                var mxcUrl: String? = null
                var httpUrl: String? = null
                when {
                    rawSrc.startsWith("mxc://", ignoreCase = true) -> {
                        mxcUrl = rawSrc
                    }
                    else -> {
                        val mPath = MatrixMediaPathRegex.find(rawSrc)
                        if (mPath != null) {
                            mxcUrl = "mxc://${mPath.groupValues[1]}/${mPath.groupValues[2]}"
                        } else if (rawSrc.startsWith("https://", ignoreCase = true) || rawSrc.startsWith("http://", ignoreCase = true)) {
                            httpUrl = rawSrc
                        }
                    }
                }
                if (mxcUrl == null && httpUrl == null) continue
                val dedup = mxcUrl ?: httpUrl!!
                if (!seenKeys.add(dedup)) continue
                result.add(
                    InlineHtmlImage(
                        rawSrc = rawSrc,
                        mxcUrl = mxcUrl,
                        httpUrl = httpUrl,
                        alt = attrs["alt"] ?: attrs["title"] ?: "",
                        width = attrs["width"]?.toIntOrNull(),
                        height = attrs["height"]?.toIntOrNull(),
                    )
                )
            }
        }

        // Also extract `files` / `images` array attached to `c.form` / bot notification events
        for (arrKey in listOf("files", "images", "attachments")) {
            val arr = content[arrKey] as? JsonArray ?: continue
            arr.forEach { elem ->
                val fObj = elem as? JsonObject ?: return@forEach
                val enc = parseEncryptedFile(fObj["file"]?.jsonObject) ?: parseEncryptedFile(fObj)
                val mxc = fObj["url"]?.jsonPrimitive?.content?.takeIf { it.startsWith("mxc://") }
                    ?: enc?.url?.takeIf { it.startsWith("mxc://") }
                val http = fObj["url"]?.jsonPrimitive?.content?.takeIf { it.startsWith("http", true) }
                val mime = fObj["mimetype"]?.jsonPrimitive?.content
                    ?: fObj["info"]?.jsonObject?.get("mimetype")?.jsonPrimitive?.content
                    ?: "image/jpeg"
                if ((mxc != null || http != null) && (mime.startsWith("image/") || arrKey == "images" || mxc != null)) {
                    val dedup = mxc ?: http!!
                    if (seenKeys.add(dedup)) {
                        result.add(
                            InlineHtmlImage(
                                rawSrc = dedup,
                                mxcUrl = mxc,
                                httpUrl = http,
                                alt = fObj["name"]?.jsonPrimitive?.content
                                    ?: fObj["body"]?.jsonPrimitive?.content.orEmpty(),
                                encryptedFile = enc,
                                mimeType = mime,
                            )
                        )
                    }
                }
            }
        }

        return result
    }

    private fun extractBotCardFields(content: JsonObject): Pair<String?, List<Pair<String, String>>> {
        val title = (
            content["title"]?.jsonPrimitive?.content
                ?: content["form_title"]?.jsonPrimitive?.content
                ?: content["header"]?.jsonPrimitive?.content
            )?.trim()?.takeIf { it.isNotEmpty() }

        val fields = ArrayList<Pair<String, String>>()
        for (listKey in listOf("fields", "questions", "items")) {
            val arr = content[listKey] as? JsonArray ?: continue
            arr.forEach { item ->
                val obj = item as? JsonObject ?: return@forEach
                val label = (
                    obj["label"]?.jsonPrimitive?.content
                        ?: obj["title"]?.jsonPrimitive?.content
                        ?: obj["name"]?.jsonPrimitive?.content
                        ?: obj["key"]?.jsonPrimitive?.content
                    )?.trim().orEmpty()
                val value = (
                    obj["value"]?.jsonPrimitive?.content
                        ?: obj["default_value"]?.jsonPrimitive?.content
                        ?: obj["description"]?.jsonPrimitive?.content
                        ?: obj["placeholder"]?.jsonPrimitive?.content
                    )?.trim().orEmpty()
                if (label.isNotEmpty() || value.isNotEmpty()) {
                    fields.add(label to value)
                }
            }
        }
        return title to fields
    }

    private fun parseMessageContent(
        content: JsonObject,
        effectiveEventType: String = "m.room.message",
    ): MessageContent? {
        // Ignore internal LoChat bot dummy ping events
        val rawMsgType = content["msgtype"]?.jsonPrimitive?.content
        if (rawMsgType == "c.bot.dummy") return null

        val msgType = rawMsgType ?: when {
            effectiveEventType == "org.matrix.msc1767.notice" -> "m.notice"
            content.containsKey("itemtypes") -> "m.gallery"
            else -> "m.text"
        }
        val rawBody = content["body"]?.jsonPrimitive?.content
            ?: content["org.matrix.msc1767.text"]?.jsonPrimitive?.content
            ?: content["m.text"]?.jsonPrimitive?.content

        if (msgType == "m.gallery" || content.containsKey("itemtypes")) {
            val itemsJson = content["itemtypes"]?.jsonArray
            val galleryItems = itemsJson?.mapNotNull { elem ->
                val itemObj = elem as? JsonObject ?: return@mapNotNull null
                val itemType = itemObj["itemtype"]?.jsonPrimitive?.content ?: "m.image"
                val itemBody = itemObj["body"]?.jsonPrimitive?.content.orEmpty()
                val itemInfo = itemObj["info"]?.jsonObject
                val encFile = parseEncryptedFile(itemObj["file"]?.jsonObject)
                val mxc = itemObj["url"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: encFile?.url
                    ?: return@mapNotNull null
                val thumbEnc = parseEncryptedFile(itemInfo?.get("thumbnail_file")?.jsonObject)
                val thumbMxc = itemInfo?.get("thumbnail_url")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: thumbEnc?.url
                MediaGalleryItem(
                    itemType = itemType,
                    body = itemBody.ifBlank { if (itemType == "m.video") "Video" else "Hình ảnh" },
                    mxcUrl = mxc,
                    mimeType = itemInfo?.get("mimetype")?.jsonPrimitive?.content
                        ?: if (itemType == "m.video") "video/mp4" else "image/jpeg",
                    width = itemInfo?.get("w")?.jsonPrimitive?.intOrNull,
                    height = itemInfo?.get("h")?.jsonPrimitive?.intOrNull,
                    durationMs = itemInfo?.get("duration")?.jsonPrimitive?.longOrNull,
                    sizeBytes = itemInfo?.get("size")?.jsonPrimitive?.longOrNull,
                    encryptedFile = encFile,
                    thumbnailMxcUrl = thumbMxc,
                    thumbnailEncryptedFile = thumbEnc,
                )
            }.orEmpty()

            if (galleryItems.isNotEmpty()) {
                return MessageContent.Gallery(
                    caption = rawBody.orEmpty(),
                    items = galleryItems,
                )
            }
        }

        val formattedBody = (
            content["formatted_body"]?.jsonPrimitive?.content
                ?: content["org.matrix.msc1767.html"]?.jsonPrimitive?.content
                ?: content["m.html"]?.jsonPrimitive?.content
            )?.takeIf { it.isNotBlank() }

        val inlineImages = extractInlineHtmlImages(formattedBody, content)
        val body = rawBody ?: if (formattedBody != null || inlineImages.isNotEmpty()) "" else return null
        val encFile = parseEncryptedFile(content["file"]?.jsonObject)
        val mxcUrl = content["url"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: encFile?.url
            ?: parseEncryptedFile(content["info"]?.jsonObject?.get("thumbnail_file")?.jsonObject)?.url
            ?: content["info"]?.jsonObject?.get("thumbnail_url")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        val infoObj = content["info"]?.jsonObject
        val mimeType = infoObj?.get("mimetype")?.jsonPrimitive?.content
        val explicitFilename = content["filename"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        val mentionsObj = content["m.mentions"]?.jsonObject
        val mentionedIds = mentionsObj?.get("user_ids")?.jsonArray
            ?.mapNotNull { it.jsonPrimitive.content.takeIf { s -> s.isNotBlank() } }
            ?.toSet()
            .orEmpty()
        val mentionsRoom = mentionsObj?.get("room")?.jsonPrimitive?.booleanOrNull == true ||
            body.contains("@room", ignoreCase = true)

        return when (msgType) {
            "m.sticker" -> parseStickerEventContent(content) ?: MessageContent.Text(body = body)
            "m.image" -> if (!mxcUrl.isNullOrBlank()) {
                val thumbEnc = parseEncryptedFile(infoObj?.get("thumbnail_file")?.jsonObject)
                val thumbMxc = infoObj?.get("thumbnail_url")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: thumbEnc?.url
                val displayFilename = explicitFilename ?: body.ifBlank { "Hình ảnh" }
                val captionText = if (explicitFilename != null && body.isNotBlank() && body != explicitFilename) {
                    body
                } else {
                    null
                }
                MessageContent.Image(
                    body = displayFilename,
                    mxcUrl = mxcUrl,
                    mimeType = mimeType ?: "image/jpeg",
                    width = infoObj?.get("w")?.jsonPrimitive?.intOrNull,
                    height = infoObj?.get("h")?.jsonPrimitive?.intOrNull,
                    encryptedFile = encFile,
                    thumbnailMxcUrl = thumbMxc,
                    thumbnailEncryptedFile = thumbEnc,
                    caption = captionText,
                )
            } else {
                MessageContent.Text(
                    body = body,
                    formattedBody = formattedBody,
                    inlineImages = inlineImages,
                    mentionedUserIds = mentionedIds,
                    mentionsRoom = mentionsRoom,
                )
            }
            "m.video" -> if (!mxcUrl.isNullOrBlank()) {
                val thumbEnc = parseEncryptedFile(infoObj?.get("thumbnail_file")?.jsonObject)
                val thumbMxc = infoObj?.get("thumbnail_url")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: thumbEnc?.url
                val thumbMime = infoObj?.get("thumbnail_info")?.jsonObject
                    ?.get("mimetype")?.jsonPrimitive?.content ?: "image/jpeg"
                val displayFilename = explicitFilename ?: body.ifBlank { "Video" }
                val captionText = if (explicitFilename != null && body.isNotBlank() && body != explicitFilename) {
                    body
                } else {
                    null
                }
                MessageContent.Video(
                    body = displayFilename,
                    mxcUrl = mxcUrl,
                    mimeType = mimeType ?: "video/mp4",
                    width = infoObj?.get("w")?.jsonPrimitive?.intOrNull,
                    height = infoObj?.get("h")?.jsonPrimitive?.intOrNull,
                    durationMs = infoObj?.get("duration")?.jsonPrimitive?.longOrNull,
                    sizeBytes = infoObj?.get("size")?.jsonPrimitive?.longOrNull,
                    encryptedFile = encFile,
                    thumbnailMxcUrl = thumbMxc,
                    thumbnailEncryptedFile = thumbEnc,
                    thumbnailMimeType = thumbMime,
                    caption = captionText,
                )
            } else {
                MessageContent.Text(body = body, formattedBody = formattedBody, inlineImages = inlineImages)
            }
            "m.audio" -> if (!mxcUrl.isNullOrBlank()) {
                val isVoice = content.containsKey("org.matrix.msc3245.voice") ||
                    content.containsKey("org.matrix.msc2516.voice") ||
                    content.containsKey("m.voice")
                MessageContent.Audio(
                    body = explicitFilename ?: body.ifBlank { if (isVoice) "Tin nhắn thoại" else "Âm thanh" },
                    mxcUrl = mxcUrl,
                    mimeType = mimeType ?: "audio/ogg",
                    durationMs = infoObj?.get("duration")?.jsonPrimitive?.longOrNull,
                    sizeBytes = infoObj?.get("size")?.jsonPrimitive?.longOrNull,
                    isVoiceMessage = isVoice,
                    encryptedFile = encFile,
                )
            } else {
                MessageContent.Text(body = body, formattedBody = formattedBody, inlineImages = inlineImages)
            }
            "m.location" -> {
                val geo = content["geo_uri"]?.jsonPrimitive?.content
                    ?: content["org.matrix.msc3488.location"]?.jsonObject?.get("uri")?.jsonPrimitive?.content
                    ?: content["m.location"]?.jsonObject?.get("uri")?.jsonPrimitive?.content
                    ?: ""
                val coords = geo.removePrefix("geo:").substringBefore(';').split(',')
                val lat = coords.getOrNull(0)?.toDoubleOrNull()
                val lon = coords.getOrNull(1)?.toDoubleOrNull()
                MessageContent.Location(
                    body = body.ifBlank { "Vị trí được chia sẻ" },
                    geoUri = geo,
                    latitude = lat,
                    longitude = lon,
                )
            }
            "m.file" -> if (!mxcUrl.isNullOrBlank()) {
                MessageContent.FileAttachment(
                    fileName = explicitFilename ?: body.ifBlank { "Tệp đính kèm" },
                    mxcUrl = mxcUrl,
                    mimeType = mimeType ?: "application/octet-stream",
                    sizeBytes = infoObj?.get("size")?.jsonPrimitive?.longOrNull,
                    encryptedFile = encFile,
                )
            } else {
                MessageContent.Text(body = body, formattedBody = formattedBody, inlineImages = inlineImages)
            }
            "m.notice", "c.form", "c.form.notification" -> {
                val (cardTitle, cardFields) = extractBotCardFields(content)
                val descFallback = content["description"]?.jsonPrimitive?.content?.trim().orEmpty()
                val effectiveBody = body.ifBlank { descFallback }
                MessageContent.Notice(
                    body = effectiveBody,
                    formattedBody = formattedBody,
                    inlineImages = inlineImages,
                    mxcUrl = mxcUrl,
                    encryptedFile = encFile,
                    mimeType = mimeType ?: "image/jpeg",
                    cardTitle = cardTitle,
                    cardFields = cardFields,
                    mentionedUserIds = mentionedIds,
                    mentionsRoom = mentionsRoom,
                )
            }
            else -> MessageContent.Text(
                body = body,
                formattedBody = formattedBody,
                inlineImages = inlineImages,
                mentionedUserIds = mentionedIds,
                mentionsRoom = mentionsRoom,
            )
        }
    }

    private fun stripMatrixReplyFallback(body: String): String {
        val lines = body.lines()
        if (lines.firstOrNull()?.startsWith("> ") != true) return body
        val remaining = lines.dropWhile { it.startsWith(">") }
        val trimmed = if (remaining.firstOrNull()?.isEmpty() == true) remaining.drop(1) else remaining
        return trimmed.joinToString("\n").ifBlank { body }
    }

    private fun fallbackLocalpart(userId: String): String =
        userId.removePrefix("@").substringBefore(":")

    private fun resolveMemberDisplay(rState: MutableRoomState, userId: String): Pair<String, String> {
        val rawLocal = fallbackLocalpart(userId)
        val customHandle = customUsernames[userId]?.takeIf { it.isNotBlank() }?.let { "@$it" }
        rState.members[userId]?.let { member ->
            val bestName = when {
                member.displayName.isNotBlank() && member.displayName != rawLocal -> member.displayName
                globalProfiles[userId]?.first?.let { it.isNotBlank() && it != rawLocal } == true ->
                    globalProfiles[userId]!!.first
                !customHandle.isNullOrBlank() -> customHandle
                member.customHandle.isNotBlank() -> member.customHandle
                else -> member.displayName.ifBlank { rawLocal }
            }
            val bestAv = member.avatarMxc.ifBlank { globalProfiles[userId]?.second.orEmpty() }
            return bestName to bestAv
        }
        globalProfiles[userId]?.let { (dName, av) ->
            if (dName.isNotBlank() && dName != rawLocal) return dName to av
            if (!customHandle.isNullOrBlank()) return customHandle to av
            if (dName.isNotBlank()) return dName to av
        }
        return (customHandle ?: rawLocal) to ""
    }

    /**
     * Exact Matrix + LoChat Desktop room naming & avatar resolution:
     * 1. Explicit `m.room.name`
     * 2. Canonical alias `m.room.canonical_alias`
     * 3. For 1-on-1 DMs: partner from `rState.members`, `summary.m.heroes`, or `m.direct` mapping!
     * 4. For unnamed groups: `m.heroes` / other joined members (`"An, Bình (+3)"`).
     */
    private fun computeRoomNameAndAvatar(rState: MutableRoomState, myUserId: String): Triple<String, String, String?> {
        val otherMemberIds = LinkedHashSet<String>()
        rState.members.keys.filter { it != myUserId }.forEach { otherMemberIds.add(it) }
        rState.heroUserIds.filter { it != myUserId }.forEach { otherMemberIds.add(it) }
        directRoomPartner[rState.roomId]?.takeIf { it != myUserId }?.let { otherMemberIds.add(it) }

        val dmPartnerId = if (rState.isDirect || otherMemberIds.size == 1) {
            directRoomPartner[rState.roomId]?.takeIf { it != myUserId } ?: otherMemberIds.firstOrNull()
        } else {
            null
        }

        val totalCount = maxOf(
            rState.joinedMemberCount + rState.invitedMemberCount,
            rState.members.size,
            otherMemberIds.size + 1,
        )

        val resolvedOtherNames = otherMemberIds.map { uid -> resolveMemberDisplay(rState, uid).first }

        val computedName = rState.explicitName
            ?: rState.canonicalAlias
            ?: when {
                dmPartnerId != null -> resolveMemberDisplay(rState, dmPartnerId).first
                resolvedOtherNames.size == 1 -> resolvedOtherNames[0]
                resolvedOtherNames.size in 2..3 -> {
                    val baseNames = resolvedOtherNames.joinToString(", ")
                    val remaining = totalCount - 1 - resolvedOtherNames.size
                    if (remaining > 0) "$baseNames (+$remaining)" else baseNames
                }
                resolvedOtherNames.size > 3 -> {
                    val firstTwo = resolvedOtherNames.take(2).joinToString(", ")
                    "$firstTwo (+${totalCount - 3})"
                }
                else -> "Trò chuyện cá nhân"
            }

        val computedAvatar = rState.avatarMxc.ifBlank {
            when {
                dmPartnerId != null -> resolveMemberDisplay(rState, dmPartnerId).second
                otherMemberIds.size == 1 -> resolveMemberDisplay(rState, otherMemberIds.first()).second
                else -> ""
            }
        }

        return Triple(computedName, computedAvatar, dmPartnerId)
    }

    private fun previewTextForContent(content: MessageContent): String = when (content) {
        is MessageContent.Text -> content.body.ifBlank {
            if (content.inlineImages.isNotEmpty()) "📷 Thông báo kèm hình ảnh" else "Tin nhắn"
        }
        is MessageContent.Notice -> {
            val base = content.cardTitle ?: content.body
            if (base.isNotBlank()) "🔔 $base" else "🔔 Thông báo hình ảnh"
        }
        is MessageContent.Image -> if (!content.caption.isNullOrBlank()) {
            "📷 ${content.caption}"
        } else {
            "📷 Hình ảnh"
        }
        is MessageContent.Sticker -> "✨ Nhãn dán (${content.body})"
        is MessageContent.Video -> if (!content.caption.isNullOrBlank()) {
            "🎬 ${content.caption}"
        } else {
            "🎬 Video"
        }
        is MessageContent.Audio -> if (content.isVoiceMessage) "🎤 Tin nhắn thoại" else "🎵 ${content.body}"
        is MessageContent.Location -> "📍 ${content.body}"
        is MessageContent.Poll -> "📊 Bình chọn: ${content.question}"
        is MessageContent.Gallery -> if (content.caption.isNotBlank()) {
            "🖼️ ${content.caption}"
        } else {
            "🖼️ ${content.items.size} hình ảnh"
        }
        is MessageContent.FileAttachment -> "📎 ${content.fileName}"
        is MessageContent.CallEvent -> if (content.isVideo) "📹 Cuộc gọi video" else "📞 Cuộc gọi thoại"
        is MessageContent.EncryptedLocked -> "Tin nhắn đang đồng bộ..."
        MessageContent.Redacted -> "Tin nhắn đã thu hồi"
    }

    private fun publishSnapshotsLocked(
        myUserId: String,
        dirtyRoomIds: Set<String>? = null,
    ) {
        val prevTimelines = _timelines.value
        val prevMembers = _roomMembers.value
        val prevSummaries = _rooms.value
        val prevSummariesById = prevSummaries.associateBy { it.roomId }

        val timelineMap = HashMap<String, List<TimelineMessage>>(roomStates.size)
        val membersMap = HashMap<String, List<RoomMember>>(roomStates.size)
        val summaries = ArrayList<RoomSummary>(roomStates.size)

        roomStates.values.forEach { rState ->
            if (rState.isSpace) return@forEach
            if (dirtyRoomIds != null && !dirtyRoomIds.contains(rState.roomId)) {
                val cachedTl = prevTimelines[rState.roomId]
                val cachedMem = prevMembers[rState.roomId]
                val cachedSum = prevSummariesById[rState.roomId]
                if (cachedTl != null && cachedMem != null && cachedSum != null) {
                    timelineMap[rState.roomId] = cachedTl
                    membersMap[rState.roomId] = cachedMem
                    summaries.add(cachedSum)
                    return@forEach
                }
            }

            val baseSorted = rState.events.values.sortedBy { it.timestamp }

            // Attach read receipt avatars (`m.receipt`) to the exact latest visible message read by each member
            val receiptsByEventId = HashMap<String, MutableList<ReadReceiptUser>>()
            var maxReadIdxByOthers = -1
            if (baseSorted.isNotEmpty() && rState.userReadReceipts.isNotEmpty()) {
                val indexById = HashMap<String, Int>(baseSorted.size)
                baseSorted.forEachIndexed { idx, m -> indexById[m.eventId] = idx }

                rState.userReadReceipts.forEach { (uid, pair) ->
                    if (uid == myUserId) return@forEach
                    val (receiptEvId, readTs) = pair
                    val matchedIdx = indexById[receiptEvId]
                        ?: baseSorted.indexOfLast { it.timestamp <= readTs + 5_000L && !it.eventId.startsWith("local:") }
                    if (matchedIdx >= 0) {
                        if (matchedIdx > maxReadIdxByOthers) {
                            maxReadIdxByOthers = matchedIdx
                        }
                        val matchedMsg = baseSorted[matchedIdx]
                        if (matchedMsg.senderId != uid) {
                            val (dName, av) = resolveMemberDisplay(rState, uid)
                            receiptsByEventId.getOrPut(matchedMsg.eventId) { ArrayList() }.add(
                                ReadReceiptUser(
                                    userId = uid,
                                    displayName = dName,
                                    avatarMxc = av,
                                    customUsername = customUsernames[uid].orEmpty(),
                                    timestamp = readTs,
                                )
                            )
                        }
                    }
                }
            }

            val sortedMessages = baseSorted.mapIndexed { idx, msg ->
                val readers = receiptsByEventId[msg.eventId]
                    ?.sortedByDescending { it.timestamp }
                    .orEmpty()
                val readByOther = msg.isOutgoing &&
                    !msg.eventId.startsWith("local:") &&
                    (idx <= maxReadIdxByOthers || readers.isNotEmpty())
                if (readers == msg.readBy && readByOther == msg.isReadByOthers) {
                    msg
                } else {
                    msg.copy(readBy = readers, isReadByOthers = readByOther)
                }
            }
            val prevTl = prevTimelines[rState.roomId]
            timelineMap[rState.roomId] = if (prevTl != null && prevTl == sortedMessages) prevTl else sortedMessages

            val memberList = LinkedHashMap<String, RoomMember>()
            rState.members.values.forEach { m ->
                val pRec = userPresenceMap[m.userId]
                val actMs = userLastActivityMs[m.userId] ?: 0L
                memberList[m.userId] = if (pRec != null || actMs != m.lastActivityMs) {
                    m.copy(
                        presence = pRec?.state ?: m.presence,
                        lastActiveAgoMs = pRec?.lastActiveAgoMs ?: m.lastActiveAgoMs,
                        presenceUpdatedAtMs = pRec?.updatedAtMs ?: m.presenceUpdatedAtMs,
                        lastActivityMs = maxOf(m.lastActivityMs, actMs),
                    )
                } else {
                    m
                }
            }
            rState.heroUserIds.forEach { hUid ->
                if (!memberList.containsKey(hUid)) {
                    val (dName, av) = resolveMemberDisplay(rState, hUid)
                    val pRec = userPresenceMap[hUid]
                    memberList[hUid] = RoomMember(
                        userId = hUid,
                        displayName = dName,
                        avatarMxc = av,
                        customUsername = customUsernames[hUid].orEmpty(),
                        presence = pRec?.state ?: PresenceState.UNKNOWN,
                        lastActiveAgoMs = pRec?.lastActiveAgoMs,
                        presenceUpdatedAtMs = pRec?.updatedAtMs ?: 0L,
                        lastActivityMs = userLastActivityMs[hUid] ?: 0L,
                    )
                }
            }
            directRoomPartner[rState.roomId]?.let { pUid ->
                if (!memberList.containsKey(pUid)) {
                    val (dName, av) = resolveMemberDisplay(rState, pUid)
                    val pRec = userPresenceMap[pUid]
                    memberList[pUid] = RoomMember(
                        userId = pUid,
                        displayName = dName,
                        avatarMxc = av,
                        customUsername = customUsernames[pUid].orEmpty(),
                        presence = pRec?.state ?: PresenceState.UNKNOWN,
                        lastActiveAgoMs = pRec?.lastActiveAgoMs,
                        presenceUpdatedAtMs = pRec?.updatedAtMs ?: 0L,
                        lastActivityMs = userLastActivityMs[pUid] ?: 0L,
                    )
                }
            }
            val sortedMembers = memberList.values.sortedWith(
                compareByDescending<RoomMember> { it.powerLevel }
                    .thenBy { it.displayName.lowercase() }
            )
            val prevMem = prevMembers[rState.roomId]
            membersMap[rState.roomId] = if (prevMem != null && prevMem == sortedMembers) prevMem else sortedMembers

            val lastMsg = timelineMap.getValue(rState.roomId).lastOrNull()
            val (roomName, roomAvatar, dmPartner) = computeRoomNameAndAvatar(rState, myUserId)
            val partnerPresenceRec = dmPartner?.let { userPresenceMap[it] }
            val partnerActivityMs = dmPartner?.let { userLastActivityMs[it] } ?: 0L
            val totalMemberCount = maxOf(
                rState.joinedMemberCount + rState.invitedMemberCount,
                memberList.size,
                1,
            )

            summaries.add(
                RoomSummary(
                    roomId = rState.roomId,
                    name = roomName,
                    topic = rState.topic,
                    canonicalAlias = rState.canonicalAlias.orEmpty(),
                    avatarMxc = roomAvatar,
                    isDirect = rState.isDirect || (totalMemberCount <= 2 && rState.explicitName == null),
                    isEncrypted = rState.isEncrypted,
                    isPublic = rState.isPublic,
                    isMuted = mutedRoomIds.contains(rState.roomId),
                    isSpace = rState.isSpace,
                    isInvite = rState.isInvite,
                    unreadCount = rState.unreadCount,
                    highlightCount = rState.highlightCount,
                    lastMessagePreview = lastMsg?.let {
                        cleanBodyLinksAndMentions(previewTextForContent(it.content)) { uid ->
                            resolveMemberDisplay(rState, uid).first
                        }
                    }.orEmpty(),
                    lastMessageSender = lastMsg?.let { if (it.isOutgoing) "Bạn" else it.senderName }.orEmpty(),
                    lastEventTimestamp = lastMsg?.timestamp ?: 0L,
                    typingUsers = rState.typingUserIds,
                    memberCount = totalMemberCount,
                    pinnedEventIds = rState.pinnedEventIds,
                    dmPartnerId = dmPartner,
                    hasMoreHistory = rState.hasMoreHistory,
                    partnerPresence = partnerPresenceRec?.state ?: PresenceState.UNKNOWN,
                    partnerLastActiveAgoMs = partnerPresenceRec?.lastActiveAgoMs,
                    partnerPresenceUpdatedAtMs = partnerPresenceRec?.updatedAtMs ?: 0L,
                    partnerLastActivityMs = partnerActivityMs,
                )
            )
        }

        summaries.sortWith(
            compareByDescending<RoomSummary> { it.isInvite }
                .thenByDescending { it.lastEventTimestamp }
                .thenBy { it.name.lowercase() }
        )

        if (timelineMap != prevTimelines) {
            _timelines.value = timelineMap
        }
        if (membersMap != prevMembers) {
            _roomMembers.value = membersMap
        }
        if (summaries != prevSummaries) {
            _rooms.value = summaries
        }
    }

    suspend fun loadOlderMessages(roomId: String): Boolean {
        val session = currentSession ?: return false
        if (!inFlightHistoryLoads.add(roomId)) return false
        try {
            val base = session.homeserverUrl.removeSuffix("/")
            repeat(3) {
                val (hasMore, fromToken) = stateMutex.withLock {
                    val rState = roomStates[roomId] ?: return false
                    if (!rState.hasMoreHistory) return false
                    val tok = rState.prevBatchToken
                    if (tok.isNullOrBlank()) {
                        rState.hasMoreHistory = false
                        publishSnapshotsLocked(session.userId, dirtyRoomIds = setOf(roomId))
                        return false
                    }
                    true to tok
                }
                if (!hasMore || fromToken.isBlank()) return false

                val url = "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/messages?dir=b&from=${urlEncode(fromToken)}&limit=40"
                val respBody = withContext(Dispatchers.IO) {
                    runCatching {
                        val req = authorizedRequest(url, session).get().build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) null else resp.body?.string()
                        }
                    }.getOrNull()
                } ?: return false

                val obj = runCatching { json.parseToJsonElement(respBody).jsonObject }.getOrNull() ?: return false
                val chunk = obj["chunk"]?.jsonArray ?: return false
                val endToken = obj["end"]?.jsonPrimitive?.content
                val sawRoomCreate = chunk.any {
                    it.jsonObject["type"]?.jsonPrimitive?.content == "m.room.create"
                }
                val reachedStart = isHistoryExhausted(chunk.size, fromToken, endToken, sawRoomCreate)
                val missingSessions = ArrayList<MissingMegolmRef>()
                val missingProfiles = LinkedHashSet<String>()

                val addedVisible = stateMutex.withLock {
                    val rState = roomStates[roomId] ?: return false
                    val beforeCount = rState.events.size
                    rState.prevBatchToken = if (reachedStart) null else endToken
                    rState.hasMoreHistory = !reachedStart
                    chunk.forEach { elem ->
                        val evObj = elem.jsonObject
                        evObj["sender"]?.jsonPrimitive?.content?.let { sUid ->
                            if (!rState.members.containsKey(sUid) && !globalProfiles.containsKey(sUid)) {
                                missingProfiles.add(sUid)
                            }
                        }
                        val lockedRef = processTimelineEvent(rState, evObj, session, appendAtEnd = false)
                        if (lockedRef != null) missingSessions.add(lockedRef)
                    }
                    val delta = rState.events.size - beforeCount
                    if (delta > 0 || reachedStart) {
                        publishSnapshotsLocked(session.userId, dirtyRoomIds = setOf(roomId))
                    }
                    delta
                }

                if (missingProfiles.isNotEmpty()) {
                    scheduleMissingProfileHydration(session, missingProfiles)
                }
                missingSessions.distinctBy { "${it.roomId}|${it.sessionId}" }.forEach { ref ->
                    scheduleMissingMegolmFetch(session, ref)
                }

                if (addedVisible > 0) return true
                if (reachedStart) return false
            }
            return false
        } finally {
            inFlightHistoryLoads.remove(roomId)
        }
    }

    // --- Outbound E2EE Delivery ---

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private suspend fun resolveRoomEncryptionAndMembers(
        session: UserSession,
        roomId: String,
    ): Pair<Boolean, Set<String>> {
        val base = session.homeserverUrl.removeSuffix("/")
        var (isEncrypted, checkedEnc, membersLoaded, currentMembers) = stateMutex.withLock {
            val r = roomStates[roomId]
            Quad(
                r?.isEncrypted == true,
                r?.encryptionCheckedFromServer == true,
                r?.fullMembersLoaded == true,
                r?.members?.keys?.toSet().orEmpty() + session.userId,
            )
        }

        if (!isEncrypted && !checkedEnc) {
            val serverEnc = withContext(Dispatchers.IO) {
                runCatching {
                    val req = authorizedRequest(
                        "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/state/m.room.encryption",
                        session
                    ).get().build()
                    httpClient.newCall(req).execute().use { it.isSuccessful }
                }.getOrDefault(false)
            }
            isEncrypted = serverEnc
            stateMutex.withLock {
                roomStates[roomId]?.let {
                    it.isEncrypted = serverEnc
                    it.encryptionCheckedFromServer = true
                }
            }
        }

        if (isEncrypted && !membersLoaded) {
            ensureRoomMembersHydrated(roomId)
            currentMembers = stateMutex.withLock {
                roomStates[roomId]?.members?.keys?.toSet().orEmpty() + session.userId
            }
        }

        return isEncrypted to currentMembers
    }

    private suspend fun sendRoomEventAutoE2ee(
        session: UserSession,
        roomId: String,
        eventType: String,
        plainContent: JsonObject,
        txnId: String,
    ): String? = withContext(Dispatchers.IO) {
        val base = session.homeserverUrl.removeSuffix("/")
        val (isEncrypted, memberUserIds) = resolveRoomEncryptionAndMembers(session, roomId)

        if (!isEncrypted || eventType == "m.reaction") {
            val url = "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/send/${urlEncode(eventType)}/${urlEncode(txnId)}"
            return@withContext runCatching {
                val req = authorizedRequest(url, session)
                    .put(plainContent.toString().toRequestBody(jsonMediaType))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject["event_id"]?.jsonPrimitive?.content
                }
            }.getOrNull()
        }

        ensureOlmKeysUploaded(session, minOneTimeKeysOnServer = null)

        val megolmEventContent = outboundE2eeMutex.withLock {
            val sharePlan = cryptoEngine.prepareOutboundMegolmSession(roomId)
                ?: return@withLock null

            val unsharedDevices = queryRoomMemberDevices(base, session, memberUserIds)
                .filter { target ->
                    !(target.userId == session.userId && target.deviceId == session.deviceId) &&
                        !sharePlan.alreadySharedDevices.contains("${target.userId}|${target.deviceId}")
                }

            if (unsharedDevices.isNotEmpty()) {
                val needClaim = unsharedDevices.filter { !cryptoEngine.hasOlmSessionWith(it.curve25519PubB64) }
                val claimedOtkMap = if (needClaim.isNotEmpty()) {
                    claimOneTimeKeys(base, session, needClaim)
                } else {
                    emptyMap()
                }

                val byUserMessages = LinkedHashMap<String, MutableMap<String, JsonElement>>()
                val newlySharedIds = ArrayList<String>(unsharedDevices.size)

                for (target in unsharedDevices) {
                    val otk = claimedOtkMap["${target.userId}|${target.deviceId}"]
                    val olmCipher = cryptoEngine.encryptOlmEventForDevice(
                        recipientUserId = target.userId,
                        recipientDeviceId = target.deviceId,
                        recipientCurvePubB64 = target.curve25519PubB64,
                        recipientEdPubB64 = target.ed25519PubB64,
                        claimedOneTimeKeyB64 = otk,
                        innerType = "m.room_key",
                        innerContent = sharePlan.roomKeyContent,
                    )
                    if (olmCipher != null) {
                        byUserMessages
                            .getOrPut(target.userId) { LinkedHashMap() }[target.deviceId] = olmCipher
                        newlySharedIds.add("${target.userId}|${target.deviceId}")
                    }
                }

                if (byUserMessages.isNotEmpty()) {
                    val sendToDeviceBody = buildJsonObject {
                        put(
                            "messages",
                            JsonObject(byUserMessages.mapValues { (_, devMap) -> JsonObject(devMap) })
                        )
                    }
                    val shareTxn = UUID.randomUUID().toString()
                    val shareOk = runCatching {
                        val req = authorizedRequest(
                            "$base/_matrix/client/v3/sendToDevice/m.room.encrypted/${urlEncode(shareTxn)}",
                            session
                        ).put(sendToDeviceBody.toString().toRequestBody(jsonMediaType)).build()
                        httpClient.newCall(req).execute().use { it.isSuccessful }
                    }.getOrDefault(false)

                    if (shareOk) {
                        cryptoEngine.markMegolmSharedWithDevices(roomId, sharePlan.sessionId, newlySharedIds)
                    }
                }
            }

            // Matrix MSC2674/MSC2676: preserve m.relates_to in cleartext outer event for edits/threads/replies
            val innerRelatesTo = plainContent["m.relates_to"]?.jsonObject
            val encryptedRoomPayload = cryptoEngine.encryptMegolmEvent(roomId, eventType, plainContent)
                ?.let { encObj ->
                    if (innerRelatesTo != null) {
                        val merged = LinkedHashMap<String, JsonElement>(encObj)
                        merged["m.relates_to"] = innerRelatesTo
                        JsonObject(merged)
                    } else {
                        encObj
                    }
                }
            persistOlmState()
            sessionStore.saveMegolmCache(cryptoEngine.exportAllSessionKeys())

            if (sharePlan.needsOnlineBackup) {
                engineScope.launch(Dispatchers.IO) {
                    val pair = ensureBackupPublicKeyLoaded(session) ?: return@launch
                    uploadSingleSessionToOnlineBackup(
                        base = base,
                        session = session,
                        roomId = roomId,
                        sessionId = sharePlan.sessionId,
                        backupPubKeyB64 = pair.second,
                        backupVersion = pair.first,
                    )
                }
            }

            encryptedRoomPayload
        } ?: return@withContext null

        val sendUrl = "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/send/m.room.encrypted/${urlEncode(txnId)}"
        runCatching {
            val req = authorizedRequest(sendUrl, session)
                .put(megolmEventContent.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject["event_id"]?.jsonPrimitive?.content
            }
        }.getOrNull()
    }

    private fun queryRoomMemberDevices(
        base: String,
        session: UserSession,
        userIds: Set<String>,
    ): List<DeviceTarget> {
        if (userIds.isEmpty()) return emptyList()
        val reqPayload = buildJsonObject {
            put(
                "device_keys",
                buildJsonObject {
                    userIds.forEach { uid -> put(uid, buildJsonArray {}) }
                }
            )
        }
        return runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/keys/query", session)
                .post(reqPayload.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val devRoot = root["device_keys"]?.jsonObject ?: return emptyList()
                val list = ArrayList<DeviceTarget>()
                devRoot.forEach { (uid, userDevsElem) ->
                    userDevsElem.jsonObject.forEach { (devId, devElem) ->
                        val keysObj = devElem.jsonObject["keys"]?.jsonObject
                        val curvePub = keysObj?.get("curve25519:$devId")?.jsonPrimitive?.content
                        val edPub = keysObj?.get("ed25519:$devId")?.jsonPrimitive?.content
                        if (!curvePub.isNullOrBlank() && !edPub.isNullOrBlank()) {
                            list.add(DeviceTarget(uid, devId, curvePub, edPub))
                        }
                    }
                }
                list
            }
        }.getOrDefault(emptyList())
    }

    private fun claimOneTimeKeys(
        base: String,
        session: UserSession,
        targets: List<DeviceTarget>,
    ): Map<String, String> {
        val byUser = LinkedHashMap<String, MutableMap<String, JsonElement>>()
        targets.forEach { t ->
            byUser.getOrPut(t.userId) { LinkedHashMap() }[t.deviceId] = JsonPrimitive("signed_curve25519")
        }
        val reqBody = buildJsonObject {
            put("one_time_keys", JsonObject(byUser.mapValues { (_, m) -> JsonObject(m) }))
            put("timeout", JsonPrimitive(10_000))
        }
        return runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/keys/claim", session)
                .post(reqBody.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyMap()
                val otkRoot = json.parseToJsonElement(resp.body?.string().orEmpty())
                    .jsonObject["one_time_keys"]?.jsonObject ?: return emptyMap()
                val out = HashMap<String, String>()
                otkRoot.forEach { (uid, devMapElem) ->
                    devMapElem.jsonObject.forEach { (devId, keyContainerElem) ->
                        val keyContainer = keyContainerElem.jsonObject
                        val firstEntry = keyContainer.entries.firstOrNull()?.value
                        val curveB64 = when (firstEntry) {
                            is JsonObject -> firstEntry["key"]?.jsonPrimitive?.content
                            is JsonPrimitive -> firstEntry.content
                            else -> null
                        }
                        if (!curveB64.isNullOrBlank()) {
                            out["$uid|$devId"] = curveB64
                        }
                    }
                }
                out
            }
        }.getOrDefault(emptyMap())
    }

    private fun uploadSingleSessionToOnlineBackup(
        base: String,
        session: UserSession,
        roomId: String,
        sessionId: String,
        backupPubKeyB64: String,
        backupVersion: String,
    ) {
        val bodyObj = cryptoEngine.encryptOnlineBackupSession(
            backupPublicKeyB64 = backupPubKeyB64,
            roomId = roomId,
            sessionId = sessionId,
        ) ?: return
        val url =
            "$base/_matrix/client/v3/room_keys/keys/${urlEncode(roomId)}/${urlEncode(sessionId)}?version=${urlEncode(backupVersion)}"
        runCatching {
            val req = authorizedRequest(url, session)
                .put(bodyObj.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                recordE2eeDebug("BACKUP_PUT1", "ver=$backupVersion sid=${sessionId.take(10)} http=${resp.code}")
                if (resp.isSuccessful) {
                    cryptoEngine.markMegolmBackedUpOnline(roomId, sessionId)
                }
            }
        }
    }

    // --- Rich Messaging Actions (Mentions, Reply, Edit, Redact, Pin, Forward, Reactions) ---

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    /**
     * Builds LoChat Desktop compatible `m.text` content including `m.mentions` (`user_ids` + `room`)
     * and `formatted_body` `<a href="https://matrix.to/#/@userId">DisplayName</a>` pills.
     */
    private fun buildRichTextContentJson(
        cleanText: String,
        myUserId: String,
        mentions: List<MentionCandidate>,
        replyTo: TimelineMessage?,
    ): Pair<JsonObject, String?> {
        val activeUserMentions = mentions.filter {
            !it.isRoomMention &&
                it.userId != myUserId &&
                cleanText.contains("@${it.displayName}", ignoreCase = true)
        }.distinctBy { it.userId }

        val hasRoomMention = cleanText.contains("@room", ignoreCase = true) ||
            mentions.any { it.isRoomMention && cleanText.contains("@room", ignoreCase = true) }

        val mentionedIdSet = LinkedHashSet<String>()
        activeUserMentions.forEach { mentionedIdSet.add(it.userId) }
        if (replyTo != null && replyTo.senderId != myUserId) {
            mentionedIdSet.add(replyTo.senderId)
        }

        val formattedHtml: String? = if (activeUserMentions.isNotEmpty()) {
            var html = escapeHtml(cleanText).replace("\n", "<br/>")
            // Replace longer display names first to avoid prefix collisions
            activeUserMentions
                .sortedByDescending { it.displayName.length }
                .forEach { m ->
                    val tokenEscaped = escapeHtml("@${m.displayName}")
                    val pill = """<a href="https://app.lochat.com/#/user/${m.userId}">${escapeHtml(m.displayName)}</a>"""
                    html = html.replace(tokenEscaped, pill, ignoreCase = true)
                }
            html
        } else {
            null
        }

        val contentObj = buildJsonObject {
            put("msgtype", JsonPrimitive("m.text"))
            put("body", JsonPrimitive(cleanText))
            if (formattedHtml != null) {
                put("format", JsonPrimitive("org.matrix.custom.html"))
                put("formatted_body", JsonPrimitive(formattedHtml))
            }
            if (mentionedIdSet.isNotEmpty() || hasRoomMention) {
                put(
                    "m.mentions",
                    buildJsonObject {
                        if (mentionedIdSet.isNotEmpty()) {
                            put(
                                "user_ids",
                                buildJsonArray { mentionedIdSet.forEach { add(JsonPrimitive(it)) } }
                            )
                        }
                        if (hasRoomMention) {
                            put("room", JsonPrimitive(true))
                        }
                    }
                )
            }
            if (replyTo != null) {
                put(
                    "m.relates_to",
                    buildJsonObject {
                        put(
                            "m.in_reply_to",
                            buildJsonObject {
                                put("event_id", JsonPrimitive(replyTo.eventId))
                            }
                        )
                    }
                )
            }
        }
        return contentObj to formattedHtml
    }

    suspend fun sendTextMessage(
        roomId: String,
        text: String,
        replyTo: TimelineMessage? = null,
        mentions: List<MentionCandidate> = emptyList(),
    ) {
        val session = currentSession ?: return
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return

        val txnId = UUID.randomUUID().toString()
        val localId = "local:$txnId"
        val now = System.currentTimeMillis()
        val (payload, formattedHtml) = buildRichTextContentJson(
            cleanText = cleanText,
            myUserId = session.userId,
            mentions = mentions,
            replyTo = replyTo,
        )

        val optimistic = TimelineMessage(
            eventId = localId,
            roomId = roomId,
            senderId = session.userId,
            senderName = session.displayName.ifBlank { fallbackLocalpart(session.userId) },
            senderAvatarMxc = session.avatarMxc,
            timestamp = now,
            content = MessageContent.Text(
                body = cleanText,
                formattedBody = formattedHtml,
                mentionedUserIds = mentions.map { it.userId }.toSet(),
                mentionsRoom = cleanText.contains("@room", ignoreCase = true),
            ),
            isOutgoing = true,
            replyTo = replyTo?.let {
                val cleanQuoteBody = cleanBodyLinksAndMentions(previewTextForContent(it.content)) { uid ->
                    globalProfiles[uid]?.first?.takeIf { n -> n.isNotBlank() } ?: fallbackLocalpart(uid)
                }
                ReplyPreview(
                    eventId = it.eventId,
                    senderName = it.senderName,
                    body = cleanQuoteBody,
                    formattedBody = targetFormattedBodyForQuote(it.content),
                )
            },
            sendStatus = SendStatus.SENDING,
        )

        stateMutex.withLock {
            val rState = roomStates[roomId] ?: return
            rState.events[localId] = optimistic
            publishSnapshotsLocked(session.userId)
        }

        val remoteEventId = sendRoomEventAutoE2ee(
            session = session,
            roomId = roomId,
            eventType = "m.room.message",
            plainContent = payload,
            txnId = txnId,
        )

        stateMutex.withLock {
            val rState = roomStates[roomId] ?: return
            rState.events.remove(localId)
            if (remoteEventId != null) {
                if (!rState.events.containsKey(remoteEventId)) {
                    rState.events[remoteEventId] = optimistic.copy(
                        eventId = remoteEventId,
                        sendStatus = SendStatus.SENT
                    )
                }
            } else {
                rState.events[localId] = optimistic.copy(sendStatus = SendStatus.FAILED)
            }
            publishSnapshotsLocked(session.userId)
        }
    }

    /**
     * Cold-start-safe, idempotent E2EE scheduled message dispatcher.
     * Uses deterministic `txnId = "sched_${item.id}"` so AlarmManager & WorkManager wakeups cannot double-send.
     */
    suspend fun sendScheduledTextMessageNow(
        session: UserSession,
        item: ScheduledMessageItem,
    ): Result<String> {
        val cleanText = item.text.trim()
        if (cleanText.isEmpty()) {
            return Result.failure(IllegalArgumentException("Nội dung tin nhắn hẹn giờ trống."))
        }

        if (currentSession == null || cryptoEngine.deviceCurve25519PublicKeyB64() == null) {
            currentSession = session
            if (session.displayName.isNotBlank() || session.avatarMxc.isNotBlank()) {
                globalProfiles[session.userId] = session.displayName to session.avatarMxc
            }
            if (session.customUsername.isNotBlank()) {
                customUsernames[session.userId] = session.customUsername.removePrefix("@")
            }
            cryptoEngine.initializeOrRestoreOlmAccount(
                userId = session.userId,
                deviceId = session.deviceId,
                savedStateJson = sessionStore.loadOlmAccountState(),
            )
            cryptoEngine.restoreCachedSessionKeys(sessionStore.loadMegolmCache())
            ensureBackupPrivateKeyLoadedLightweight(session)
        }

        stateMutex.withLock {
            roomStates.getOrPut(item.roomId) {
                MutableRoomState(roomId = item.roomId, explicitName = item.roomName.takeIf { it.isNotBlank() })
            }
        }

        val candidates = item.mentions.map {
            MentionCandidate(
                userId = it.userId,
                displayName = it.displayName,
                isRoomMention = it.isRoomMention,
            )
        }
        val (basePayload, formattedHtml) = buildRichTextContentJson(
            cleanText = cleanText,
            myUserId = session.userId,
            mentions = candidates,
            replyTo = null,
        )
        val payload = if (!item.replyToEventId.isNullOrBlank()) {
            val map = LinkedHashMap<String, JsonElement>(basePayload)
            map["m.relates_to"] = buildJsonObject {
                put(
                    "m.in_reply_to",
                    buildJsonObject { put("event_id", JsonPrimitive(item.replyToEventId)) },
                )
            }
            JsonObject(map)
        } else {
            basePayload
        }

        val txnId = "sched_${item.id}"
        val remoteEventId = sendRoomEventAutoE2ee(
            session = session,
            roomId = item.roomId,
            eventType = "m.room.message",
            plainContent = payload,
            txnId = txnId,
        ) ?: return Result.failure(IllegalStateException("Không gửi được tin nhắn hẹn giờ (mất mạng hoặc lỗi máy chủ)."))

        stateMutex.withLock {
            val rState = roomStates[item.roomId] ?: return@withLock
            if (!rState.events.containsKey(remoteEventId)) {
                rState.events[remoteEventId] = TimelineMessage(
                    eventId = remoteEventId,
                    roomId = item.roomId,
                    senderId = session.userId,
                    senderName = session.displayName.ifBlank { fallbackLocalpart(session.userId) },
                    senderAvatarMxc = session.avatarMxc,
                    timestamp = System.currentTimeMillis(),
                    content = MessageContent.Text(
                        body = cleanText,
                        formattedBody = formattedHtml,
                        mentionedUserIds = candidates.filter { !it.isRoomMention }.map { it.userId }.toSet(),
                        mentionsRoom = cleanText.contains("@room", ignoreCase = true),
                    ),
                    isOutgoing = true,
                    replyTo = item.replyToEventId?.let { repId ->
                        ReplyPreview(
                            eventId = repId,
                            senderName = item.replyToSenderName ?: "Tin nhắn",
                            body = item.replyToBody.orEmpty(),
                        )
                    },
                    sendStatus = SendStatus.SENT,
                )
                publishSnapshotsLocked(session.userId)
            }
        }
        return Result.success(remoteEventId)
    }

    /**
     * Edits an existing message in-place using Matrix `m.replace`.
     */
    suspend fun editTextMessage(
        roomId: String,
        targetEventId: String,
        newText: String,
        mentions: List<MentionCandidate> = emptyList(),
    ): Result<Unit> {
        val session = currentSession ?: return Result.failure(IllegalStateException("Chưa đăng nhập."))
        val cleanText = newText.trim()
        if (cleanText.isEmpty()) return Result.failure(IllegalArgumentException("Nội dung trống."))

        val (newContentObj, formattedHtml) = buildRichTextContentJson(
            cleanText = cleanText,
            myUserId = session.userId,
            mentions = mentions,
            replyTo = null,
        )

        // Optimistically update local message
        stateMutex.withLock {
            val rState = roomStates[roomId]
            rState?.events?.get(targetEventId)?.let { existing ->
                rState.events[targetEventId] = existing.copy(
                    content = MessageContent.Text(
                        body = cleanText,
                        isEdited = true,
                        formattedBody = formattedHtml,
                    )
                )
                publishSnapshotsLocked(session.userId)
            }
        }

        val replacePayload = buildJsonObject {
            put("msgtype", JsonPrimitive("m.text"))
            put("body", JsonPrimitive("* $cleanText"))
            if (formattedHtml != null) {
                put("format", JsonPrimitive("org.matrix.custom.html"))
                put("formatted_body", JsonPrimitive("* $formattedHtml"))
            }
            put("m.new_content", newContentObj)
            put("m.mentions", newContentObj["m.mentions"] ?: buildJsonObject {})
            put(
                "m.relates_to",
                buildJsonObject {
                    put("rel_type", JsonPrimitive("m.replace"))
                    put("event_id", JsonPrimitive(targetEventId))
                }
            )
        }

        val txnId = UUID.randomUUID().toString()
        val sentId = sendRoomEventAutoE2ee(
            session = session,
            roomId = roomId,
            eventType = "m.room.message",
            plainContent = replacePayload,
            txnId = txnId,
        )
        return if (sentId != null) Result.success(Unit) else Result.failure(IllegalStateException("Không thể chỉnh sửa tin nhắn."))
    }

    /**
     * Redacts (unsends/deletes) an event from a room.
     */
    suspend fun redactMessage(roomId: String, targetEventId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        val txnId = UUID.randomUUID().toString()
        val url = "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/redact/${urlEncode(targetEventId)}/${urlEncode(txnId)}"

        runCatching {
            val req = authorizedRequest(url, session)
                .put("{}".toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không thể thu hồi tin nhắn (HTTP ${resp.code}).")
            }
            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    rState.events[targetEventId]?.let { existing ->
                        rState.events[targetEventId] = existing.copy(content = MessageContent.Redacted)
                    }
                    publishSnapshotsLocked(session.userId)
                }
            }
            Unit
        }
    }

    /**
     * Toggles an emoji reaction: removes our existing reaction if already added, otherwise adds it.
     */
    suspend fun toggleReaction(roomId: String, targetEventId: String, emoji: String) = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext
        val existingReactionEventId = stateMutex.withLock {
            roomStates[roomId]?.events?.get(targetEventId)?.myReactionEventIds?.get(emoji)
        }

        if (!existingReactionEventId.isNullOrBlank()) {
            val base = session.homeserverUrl.removeSuffix("/")
            val txnId = UUID.randomUUID().toString()
            val url = "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/redact/${urlEncode(existingReactionEventId)}/${urlEncode(txnId)}"
            runCatching {
                val req = authorizedRequest(url, session).put("{}".toRequestBody(jsonMediaType)).build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        stateMutex.withLock {
                            roomStates[roomId]?.let { rState ->
                                rState.reactionRecordsByEventId.remove(existingReactionEventId)
                                val (updatedMap, updatedMine) = recomputeReactionsForTargetLocked(rState, targetEventId, session.userId)
                                rState.events[targetEventId]?.let { msg ->
                                    rState.events[targetEventId] = msg.copy(
                                        reactions = updatedMap,
                                        myReactionEventIds = updatedMine,
                                    )
                                }
                                publishSnapshotsLocked(session.userId)
                            }
                        }
                    }
                }
            }
            return@withContext
        }

        val txnId = UUID.randomUUID().toString()
        val payload = buildJsonObject {
            put(
                "m.relates_to",
                buildJsonObject {
                    put("rel_type", JsonPrimitive("m.annotation"))
                    put("event_id", JsonPrimitive(targetEventId))
                    put("key", JsonPrimitive(emoji))
                }
            )
        }
        val sentEventId = sendRoomEventAutoE2ee(
            session = session,
            roomId = roomId,
            eventType = "m.reaction",
            plainContent = payload,
            txnId = txnId,
        )
        if (!sentEventId.isNullOrBlank()) {
            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    rState.reactionRecordsByEventId[sentEventId] = ReactionRecord(
                        eventId = sentEventId,
                        targetEventId = targetEventId,
                        emoji = emoji,
                        senderId = session.userId,
                    )
                    val (updatedMap, updatedMine) = recomputeReactionsForTargetLocked(rState, targetEventId, session.userId)
                    rState.events[targetEventId]?.let { msg ->
                        rState.events[targetEventId] = msg.copy(
                            reactions = updatedMap,
                            myReactionEventIds = updatedMine,
                        )
                    }
                    publishSnapshotsLocked(session.userId)
                }
            }
        }
    }

    /**
     * Pins or unpins an event in `m.room.pinned_events` state.
     */
    suspend fun togglePinMessage(roomId: String, eventId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        val currentPinned = stateMutex.withLock { roomStates[roomId]?.pinnedEventIds.orEmpty() }
        val willPin = !currentPinned.contains(eventId)
        val nextPinned = if (willPin) currentPinned + eventId else currentPinned.filter { it != eventId }

        val stateBody = buildJsonObject {
            put("pinned", buildJsonArray { nextPinned.forEach { add(JsonPrimitive(it)) } })
        }

        runCatching {
            val req = authorizedRequest(
                "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/state/m.room.pinned_events/",
                session
            ).put(stateBody.toString().toRequestBody(jsonMediaType)).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không đủ quyền ghim tin nhắn trong phòng này.")
            }
            stateMutex.withLock {
                roomStates[roomId]?.let {
                    it.pinnedEventIds = nextPinned
                    publishSnapshotsLocked(session.userId)
                }
            }
            willPin
        }
    }

    /**
     * Forwards a message (text, image, gallery, or file) to `targetRoomId`.
     */
    suspend fun forwardMessage(targetRoomId: String, message: TimelineMessage): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        runCatching {
            when (val c = message.content) {
                is MessageContent.Text -> {
                    sendTextMessage(targetRoomId, c.body)
                }
                is MessageContent.Notice -> {
                    sendTextMessage(targetRoomId, c.body)
                }
                is MessageContent.Image -> {
                    val payload = buildJsonObject {
                        put("msgtype", JsonPrimitive("m.image"))
                        put("body", JsonPrimitive(c.body))
                        if (c.encryptedFile != null) {
                            put("file", cryptoEngine.encryptedFileToJson(c.mxcUrl, c.encryptedFile))
                        } else {
                            put("url", JsonPrimitive(c.mxcUrl))
                        }
                        put(
                            "info",
                            buildJsonObject {
                                put("mimetype", JsonPrimitive(c.mimeType))
                                c.width?.let { put("w", JsonPrimitive(it)) }
                                c.height?.let { put("h", JsonPrimitive(it)) }
                            }
                        )
                    }
                    sendRoomEventAutoE2ee(session, targetRoomId, "m.room.message", payload, UUID.randomUUID().toString())
                        ?: error("Chuyển tiếp hình ảnh thất bại.")
                }
                is MessageContent.Video -> {
                    val payload = buildJsonObject {
                        put("msgtype", JsonPrimitive("m.video"))
                        put("body", JsonPrimitive(c.body))
                        if (c.encryptedFile != null) {
                            put("file", cryptoEngine.encryptedFileToJson(c.mxcUrl, c.encryptedFile))
                        } else {
                            put("url", JsonPrimitive(c.mxcUrl))
                        }
                        put(
                            "info",
                            buildJsonObject {
                                put("mimetype", JsonPrimitive(c.mimeType))
                                c.width?.let { put("w", JsonPrimitive(it)) }
                                c.height?.let { put("h", JsonPrimitive(it)) }
                                c.durationMs?.let { put("duration", JsonPrimitive(it)) }
                                c.sizeBytes?.let { put("size", JsonPrimitive(it)) }
                                if (c.thumbnailEncryptedFile != null && !c.thumbnailMxcUrl.isNullOrBlank()) {
                                    put("thumbnail_file", cryptoEngine.encryptedFileToJson(c.thumbnailMxcUrl, c.thumbnailEncryptedFile))
                                } else if (!c.thumbnailMxcUrl.isNullOrBlank()) {
                                    put("thumbnail_url", JsonPrimitive(c.thumbnailMxcUrl))
                                }
                            }
                        )
                    }
                    sendRoomEventAutoE2ee(session, targetRoomId, "m.room.message", payload, UUID.randomUUID().toString())
                        ?: error("Chuyển tiếp video thất bại.")
                }
                is MessageContent.Gallery -> {
                    val payload = buildJsonObject {
                        put("msgtype", JsonPrimitive("m.gallery"))
                        put("body", JsonPrimitive(c.caption))
                        put(
                            "itemtypes",
                            buildJsonArray {
                                c.items.forEach { item ->
                                    add(
                                        buildJsonObject {
                                            put("itemtype", JsonPrimitive(item.itemType))
                                            put("body", JsonPrimitive(item.body))
                                            if (item.encryptedFile != null) {
                                                put("file", cryptoEngine.encryptedFileToJson(item.mxcUrl, item.encryptedFile))
                                            } else {
                                                put("url", JsonPrimitive(item.mxcUrl))
                                            }
                                            put(
                                                "info",
                                                buildJsonObject {
                                                    put("mimetype", JsonPrimitive(item.mimeType))
                                                    item.width?.let { put("w", JsonPrimitive(it)) }
                                                    item.height?.let { put("h", JsonPrimitive(it)) }
                                                }
                                            )
                                        }
                                    )
                                }
                            }
                        )
                    }
                    sendRoomEventAutoE2ee(session, targetRoomId, "m.room.message", payload, UUID.randomUUID().toString())
                        ?: error("Chuyển tiếp album thất bại.")
                }
                is MessageContent.FileAttachment -> {
                    val payload = buildJsonObject {
                        put("msgtype", JsonPrimitive("m.file"))
                        put("body", JsonPrimitive(c.fileName))
                        if (c.encryptedFile != null) {
                            put("file", cryptoEngine.encryptedFileToJson(c.mxcUrl, c.encryptedFile))
                        } else {
                            put("url", JsonPrimitive(c.mxcUrl))
                        }
                        put(
                            "info",
                            buildJsonObject {
                                put("mimetype", JsonPrimitive(c.mimeType))
                                c.sizeBytes?.let { put("size", JsonPrimitive(it)) }
                            }
                        )
                    }
                    sendRoomEventAutoE2ee(session, targetRoomId, "m.room.message", payload, UUID.randomUUID().toString())
                        ?: error("Chuyển tiếp tệp thất bại.")
                }
                is MessageContent.Sticker -> {
                    val payload = buildJsonObject {
                        put("body", JsonPrimitive(c.body))
                        if (c.encryptedFile != null) {
                            put("file", cryptoEngine.encryptedFileToJson(c.mxcUrl, c.encryptedFile))
                        } else {
                            put("url", JsonPrimitive(c.mxcUrl))
                        }
                        put(
                            "info",
                            buildJsonObject {
                                put("mimetype", JsonPrimitive(c.mimeType))
                                c.width?.let { put("w", JsonPrimitive(it)) }
                                c.height?.let { put("h", JsonPrimitive(it)) }
                                if (c.thumbnailEncryptedFile != null) {
                                    put(
                                        "thumbnail_file",
                                        cryptoEngine.encryptedFileToJson(
                                            c.thumbnailMxcUrl ?: c.mxcUrl,
                                            c.thumbnailEncryptedFile,
                                        )
                                    )
                                } else if (!c.thumbnailMxcUrl.isNullOrBlank()) {
                                    put("thumbnail_url", JsonPrimitive(c.thumbnailMxcUrl))
                                }
                            }
                        )
                    }
                    sendRoomEventAutoE2ee(session, targetRoomId, "m.sticker", payload, UUID.randomUUID().toString())
                        ?: error("Chuyển tiếp sticker thất bại.")
                }
                is MessageContent.Audio -> {
                    val payload = buildJsonObject {
                        put("msgtype", JsonPrimitive("m.audio"))
                        put("body", JsonPrimitive(c.body))
                        if (c.encryptedFile != null) {
                            put("file", cryptoEngine.encryptedFileToJson(c.mxcUrl, c.encryptedFile))
                        } else {
                            put("url", JsonPrimitive(c.mxcUrl))
                        }
                        put(
                            "info",
                            buildJsonObject {
                                put("mimetype", JsonPrimitive(c.mimeType))
                                c.durationMs?.let { put("duration", JsonPrimitive(it)) }
                                c.sizeBytes?.let { put("size", JsonPrimitive(it)) }
                            }
                        )
                    }
                    sendRoomEventAutoE2ee(session, targetRoomId, "m.room.message", payload, UUID.randomUUID().toString())
                        ?: error("Chuyển tiếp âm thanh thất bại.")
                }
                is MessageContent.Location -> {
                    sendLocationMessage(targetRoomId, c.body, c.latitude ?: 0.0, c.longitude ?: 0.0)
                }
                is MessageContent.Poll -> {
                    sendPollStart(
                        roomId = targetRoomId,
                        question = c.question,
                        options = c.options.map { it.text },
                        isDisclosed = c.isDisclosed,
                        maxSelections = c.maxSelections,
                        isAnonymous = c.isAnonymous,
                    )
                }
                else -> error("Không hỗ trợ chuyển tiếp loại tin nhắn này.")
            }
            Unit
        }
    }

    suspend fun sendAttachment(
        roomId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        mediaWidth: Int? = null,
        mediaHeight: Int? = null,
        videoDurationMs: Long? = null,
        videoThumbnailBytes: ByteArray? = null,
        videoThumbnailWidth: Int? = null,
        videoThumbnailHeight: Int? = null,
        localPreviewUri: String? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        val isImage = mimeType.startsWith("image/") && mimeType != "image/svg+xml"
        val isVideo = mimeType.startsWith("video/")
        val txnId = UUID.randomUUID().toString()
        val localId = "local:$txnId"
        val now = System.currentTimeMillis()

        val optimisticContent: MessageContent = when {
            isImage && !localPreviewUri.isNullOrBlank() -> MessageContent.Image(
                body = fileName,
                mxcUrl = "",
                mimeType = mimeType,
                width = mediaWidth,
                height = mediaHeight,
                localPreviewUri = localPreviewUri,
            )
            isVideo -> MessageContent.Video(
                body = fileName,
                mxcUrl = "",
                mimeType = mimeType,
                width = mediaWidth,
                height = mediaHeight,
                durationMs = videoDurationMs,
                sizeBytes = bytes.size.toLong(),
                localPreviewUri = localPreviewUri,
                localThumbnailBytes = videoThumbnailBytes,
            )
            else -> MessageContent.FileAttachment(
                fileName = fileName,
                mxcUrl = "",
                mimeType = mimeType,
                sizeBytes = bytes.size.toLong(),
            )
        }

        val optimistic = TimelineMessage(
            eventId = localId,
            roomId = roomId,
            senderId = session.userId,
            senderName = session.displayName.ifBlank { fallbackLocalpart(session.userId) },
            senderAvatarMxc = session.avatarMxc,
            timestamp = now,
            content = optimisticContent,
            isOutgoing = true,
            sendStatus = SendStatus.SENDING,
        )

        stateMutex.withLock {
            roomStates[roomId]?.let { rState ->
                rState.events[localId] = optimistic
                publishSnapshotsLocked(session.userId)
            }
        }

        runCatching {
            val (isEncryptedRoom, _) = resolveRoomEncryptionAndMembers(session, roomId)

            // 1. If sending a video with a frame thumbnail, upload thumbnail first (matching LoChat Desktop `se(...)`)
            var uploadedThumbMxc: String? = null
            var uploadedThumbEnc: EncryptedFileInfo? = null
            if (isVideo && videoThumbnailBytes != null && videoThumbnailBytes.isNotEmpty()) {
                runCatching {
                    if (isEncryptedRoom) {
                        val (thumbCipher, thumbMeta) = cryptoEngine.encryptAttachment(videoThumbnailBytes)
                        val tUri = uploadMediaWithFallback(
                            session = session,
                            base = base,
                            primaryUrl = "$base/_matrix/media/v3/upload",
                            contentType = "application/octet-stream",
                            payloadBytes = thumbCipher,
                        )
                        uploadedThumbMxc = tUri
                        uploadedThumbEnc = thumbMeta.copy(url = tUri)
                    } else {
                        val tUri = uploadMediaWithFallback(
                            session = session,
                            base = base,
                            primaryUrl = "$base/_matrix/media/v3/upload?filename=thumbnail.jpg",
                            contentType = "image/jpeg",
                            payloadBytes = videoThumbnailBytes,
                        )
                        uploadedThumbMxc = tUri
                    }
                }
            }

            // 2. Upload primary media blob
            val uploadBytes: ByteArray
            val uploadMime: String
            val uploadUrl: String
            val encryptedMeta: EncryptedFileInfo?

            if (isEncryptedRoom) {
                val (cipherBytes, encInfo) = cryptoEngine.encryptAttachment(bytes)
                uploadBytes = cipherBytes
                uploadMime = "application/octet-stream"
                uploadUrl = "$base/_matrix/media/v3/upload"
                encryptedMeta = encInfo
            } else {
                uploadBytes = bytes
                uploadMime = mimeType
                uploadUrl = "$base/_matrix/media/v3/upload?filename=${urlEncode(fileName)}"
                encryptedMeta = null
            }

            val mxcUri = uploadMediaWithFallback(session, base, uploadUrl, uploadMime, uploadBytes)
            val finalEncInfo = encryptedMeta?.copy(url = mxcUri)

            val msgTypeWire = when {
                isImage -> "m.image"
                isVideo -> "m.video"
                else -> "m.file"
            }

            val payload = buildJsonObject {
                put("msgtype", JsonPrimitive(msgTypeWire))
                put("body", JsonPrimitive(fileName))
                if (finalEncInfo != null) {
                    put("file", cryptoEngine.encryptedFileToJson(mxcUri, finalEncInfo))
                } else {
                    put("url", JsonPrimitive(mxcUri))
                }
                put(
                    "info",
                    buildJsonObject {
                        put("mimetype", JsonPrimitive(mimeType))
                        put("size", JsonPrimitive(bytes.size))
                        if ((isImage || isVideo) && mediaWidth != null && mediaWidth > 0) {
                            put("w", JsonPrimitive(mediaWidth))
                        }
                        if ((isImage || isVideo) && mediaHeight != null && mediaHeight > 0) {
                            put("h", JsonPrimitive(mediaHeight))
                        }
                        if (isVideo && videoDurationMs != null && videoDurationMs > 0L) {
                            put("duration", JsonPrimitive(videoDurationMs))
                        }
                        if (isVideo && !uploadedThumbMxc.isNullOrBlank()) {
                            if (uploadedThumbEnc != null) {
                                put("thumbnail_file", cryptoEngine.encryptedFileToJson(uploadedThumbMxc!!, uploadedThumbEnc!!))
                            } else {
                                put("thumbnail_url", JsonPrimitive(uploadedThumbMxc!!))
                            }
                            if (videoThumbnailBytes != null) {
                                put(
                                    "thumbnail_info",
                                    buildJsonObject {
                                        put("mimetype", JsonPrimitive("image/jpeg"))
                                        put("size", JsonPrimitive(videoThumbnailBytes.size))
                                        videoThumbnailWidth?.takeIf { it > 0 }?.let { put("w", JsonPrimitive(it)) }
                                        videoThumbnailHeight?.takeIf { it > 0 }?.let { put("h", JsonPrimitive(it)) }
                                    }
                                )
                            }
                        }
                    }
                )
            }

            val remoteEventId = sendRoomEventAutoE2ee(
                session = session,
                roomId = roomId,
                eventType = "m.room.message",
                plainContent = payload,
                txnId = txnId,
            ) ?: error("Gửi tin nhắn đính kèm thất bại.")

            val sentContent: MessageContent = when {
                isImage -> MessageContent.Image(
                    body = fileName,
                    mxcUrl = mxcUri,
                    mimeType = mimeType,
                    width = mediaWidth,
                    height = mediaHeight,
                    encryptedFile = finalEncInfo,
                )
                isVideo -> MessageContent.Video(
                    body = fileName,
                    mxcUrl = mxcUri,
                    mimeType = mimeType,
                    width = mediaWidth,
                    height = mediaHeight,
                    durationMs = videoDurationMs,
                    sizeBytes = bytes.size.toLong(),
                    encryptedFile = finalEncInfo,
                    thumbnailMxcUrl = uploadedThumbMxc,
                    thumbnailEncryptedFile = uploadedThumbEnc,
                    localPreviewUri = localPreviewUri,
                    localThumbnailBytes = videoThumbnailBytes,
                )
                else -> MessageContent.FileAttachment(
                    fileName = fileName,
                    mxcUrl = mxcUri,
                    mimeType = mimeType,
                    sizeBytes = bytes.size.toLong(),
                    encryptedFile = finalEncInfo,
                )
            }

            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    rState.events.remove(localId)
                    if (!rState.events.containsKey(remoteEventId)) {
                        rState.events[remoteEventId] = optimistic.copy(
                            eventId = remoteEventId,
                            content = sentContent,
                            sendStatus = SendStatus.SENT,
                        )
                    }
                    publishSnapshotsLocked(session.userId)
                }
            }
            Unit
        }.onFailure {
            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    rState.events[localId] = optimistic.copy(sendStatus = SendStatus.FAILED)
                    publishSnapshotsLocked(session.userId)
                }
            }
        }
    }

    private fun uploadMediaWithFallback(
        session: UserSession,
        base: String,
        primaryUrl: String,
        contentType: String,
        payloadBytes: ByteArray,
    ): String {
        val candidateUrls = listOf(
            primaryUrl,
            primaryUrl.replace("/_matrix/media/v3/upload", "/_matrix/client/v1/media/upload"),
        ).distinct()

        var lastCode = 0
        for (url in candidateUrls) {
            val req = authorizedRequest(url, session)
                .header("Content-Type", contentType)
                .post(payloadBytes.toRequestBody(contentType.toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                lastCode = resp.code
                if (resp.isSuccessful) {
                    val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val uri = obj["content_uri"]?.jsonPrimitive?.content
                    if (!uri.isNullOrBlank()) return uri
                }
            }
        }
        error("Tải tệp lên máy chủ thất bại (HTTP $lastCode).")
    }

    // --- Stickers, Polls (MSC3381), Location & Advanced Room Administration ---

    suspend fun sendSticker(
        roomId: String,
        label: String,
        mimeType: String,
        bytes: ByteArray,
        width: Int,
        height: Int,
        cachedPlainMxc: String? = null,
        localPreviewUri: String? = null,
        onCachePlainMxc: ((String) -> Unit)? = null,
        thumbnailBytes: ByteArray? = null,
        thumbnailMimeType: String? = null,
        cachedPlainThumbnailMxc: String? = null,
        onCachePlainThumbnailMxc: ((String) -> Unit)? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        val txnId = UUID.randomUUID().toString()
        val localId = "local:$txnId"
        val cleanLabel = label.trim().ifBlank { "Sticker" }

        val optimistic = TimelineMessage(
            eventId = localId,
            roomId = roomId,
            senderId = session.userId,
            senderName = session.displayName.ifBlank { fallbackLocalpart(session.userId) },
            senderAvatarMxc = session.avatarMxc,
            timestamp = System.currentTimeMillis(),
            content = MessageContent.Sticker(
                body = cleanLabel,
                mxcUrl = cachedPlainMxc.orEmpty(),
                mimeType = mimeType,
                width = width,
                height = height,
                localPreviewUri = localPreviewUri,
            ),
            isOutgoing = true,
            sendStatus = SendStatus.SENDING,
        )

        stateMutex.withLock {
            roomStates[roomId]?.let {
                it.events[localId] = optimistic
                publishSnapshotsLocked(session.userId)
            }
        }

        runCatching {
            val validThumbBytes = thumbnailBytes?.takeIf { it.isNotEmpty() }
            val resolvedThumbMime = thumbnailMimeType?.takeIf { it.isNotBlank() } ?: "image/png"

            // Official LoChat (`sendStickerMessage` in webapp.asar) always sends stickers with plain
            // `url` + `info.thumbnail_url` MXC URIs (including inside Megolm-encrypted rooms).
            val reused = cachedPlainMxc?.takeIf { it.startsWith("mxc://") }
            val mxcUri: String = if (reused != null) {
                reused
            } else {
                val ext = if (mimeType.equals("image/tgs", ignoreCase = true)) "tgs" else mimeType.substringAfter('/', "webp")
                val uploaded = uploadMediaWithFallback(
                    session = session,
                    base = base,
                    primaryUrl = "$base/_matrix/media/v3/upload?filename=sticker.$ext",
                    contentType = mimeType,
                    payloadBytes = bytes,
                )
                onCachePlainMxc?.invoke(uploaded)
                uploaded
            }

            val thumbMxcUri: String = if (validThumbBytes != null) {
                val reusedThumb = cachedPlainThumbnailMxc?.takeIf { it.startsWith("mxc://") }
                if (reusedThumb != null) {
                    reusedThumb
                } else {
                    val thumbExt = resolvedThumbMime.substringAfter('/', "png")
                    val uploadedThumb = uploadMediaWithFallback(
                        session = session,
                        base = base,
                        primaryUrl = "$base/_matrix/media/v3/upload?filename=sticker_thumb.$thumbExt",
                        contentType = resolvedThumbMime,
                        payloadBytes = validThumbBytes,
                    )
                    onCachePlainThumbnailMxc?.invoke(uploadedThumb)
                    uploadedThumb
                }
            } else {
                mxcUri
            }

            val thumbSizeBytes = validThumbBytes?.size ?: bytes.size
            val thumbMimeForInfo = if (validThumbBytes != null) resolvedThumbMime else mimeType

            val payload = buildStickerEventPayload(
                body = cleanLabel,
                mxcUri = mxcUri,
                mimeType = mimeType,
                sizeBytes = bytes.size,
                width = width,
                height = height,
                thumbnailMxcUri = thumbMxcUri,
                thumbnailMimeType = thumbMimeForInfo,
                thumbnailSizeBytes = thumbSizeBytes,
            )

            val remoteId = sendRoomEventAutoE2ee(
                session = session,
                roomId = roomId,
                eventType = "m.sticker",
                plainContent = payload,
                txnId = txnId,
            ) ?: error("Gửi sticker thất bại.")

            val finalContent = MessageContent.Sticker(
                body = cleanLabel,
                mxcUrl = mxcUri,
                mimeType = mimeType,
                width = width,
                height = height,
                encryptedFile = null,
                thumbnailMxcUrl = thumbMxcUri,
                thumbnailEncryptedFile = null,
                localPreviewUri = localPreviewUri,
            )

            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    rState.events.remove(localId)
                    if (!rState.events.containsKey(remoteId)) {
                        rState.events[remoteId] = optimistic.copy(
                            eventId = remoteId,
                            content = finalContent,
                            sendStatus = SendStatus.SENT,
                        )
                    }
                    publishSnapshotsLocked(session.userId)
                }
            }
            Unit
        }.onFailure {
            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    rState.events[localId] = optimistic.copy(sendStatus = SendStatus.FAILED)
                    publishSnapshotsLocked(session.userId)
                }
            }
        }
    }

    suspend fun sendPollStart(
        roomId: String,
        question: String,
        options: List<String>,
        isDisclosed: Boolean = true,
        maxSelections: Int = 1,
        isAnonymous: Boolean = false,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val cleanQuestion = question.trim()
        val cleanOptions = options.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanQuestion.isEmpty() || cleanOptions.size < 2) {
            return@withContext Result.failure(IllegalArgumentException("Cần nhập câu hỏi và ít nhất 2 lựa chọn."))
        }

        val pollOptions = cleanOptions.mapIndexed { idx, txt ->
            PollOption(id = "${idx + 1}_${UUID.randomUUID().toString().take(6)}", text = txt)
        }
        val kindWire = if (isDisclosed) "org.matrix.msc3381.poll.disclosed" else "org.matrix.msc3381.poll.undisclosed"
        val fallbackBody = buildString {
            append(cleanQuestion)
            pollOptions.forEachIndexed { i, o -> append("\n${i + 1}. ${o.text}") }
        }

        val pollStartInner = buildJsonObject {
            put(
                "question",
                buildJsonObject {
                    put("org.matrix.msc1767.text", JsonPrimitive(cleanQuestion))
                    put("body", JsonPrimitive(cleanQuestion))
                    put("msgtype", JsonPrimitive("m.text"))
                }
            )
            put("kind", JsonPrimitive(kindWire))
            put("max_selections", JsonPrimitive(maxSelections.coerceAtLeast(1)))
            put(
                "answers",
                buildJsonArray {
                    pollOptions.forEach { opt ->
                        add(
                            buildJsonObject {
                                put("id", JsonPrimitive(opt.id))
                                put("org.matrix.msc1767.text", JsonPrimitive(opt.text))
                                put("m.text", JsonPrimitive(opt.text))
                            }
                        )
                    }
                }
            )
        }

        val payload = buildJsonObject {
            put("org.matrix.msc3381.poll.start", pollStartInner)
            put("org.matrix.msc1767.text", JsonPrimitive(fallbackBody))
            put("body", JsonPrimitive(fallbackBody))
            if (isAnonymous) {
                put("anonymous", JsonPrimitive(true))
            }
        }

        val txnId = UUID.randomUUID().toString()
        runCatching {
            val sentId = sendRoomEventAutoE2ee(
                session = session,
                roomId = roomId,
                eventType = "org.matrix.msc3381.poll.start",
                plainContent = payload,
                txnId = txnId,
            ) ?: error("Tạo bình chọn thất bại.")

            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    if (!rState.events.containsKey(sentId)) {
                        val (sName, sAv) = resolveMemberDisplay(rState, session.userId)
                        rState.events[sentId] = TimelineMessage(
                            eventId = sentId,
                            roomId = roomId,
                            senderId = session.userId,
                            senderName = sName,
                            senderAvatarMxc = sAv,
                            timestamp = System.currentTimeMillis(),
                            content = MessageContent.Poll(
                                question = cleanQuestion,
                                options = pollOptions,
                                isDisclosed = isDisclosed,
                                maxSelections = maxSelections.coerceAtLeast(1),
                                isAnonymous = isAnonymous,
                            ),
                            isOutgoing = true,
                        )
                        publishSnapshotsLocked(session.userId)
                    }
                }
            }
            Unit
        }
    }

    suspend fun sendPollVote(
        roomId: String,
        pollEventId: String,
        selectedOptionIds: List<String>,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val txnId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val localVoteId = "local_vote:$txnId"

        stateMutex.withLock {
            roomStates[roomId]?.let { rState ->
                rState.pollVoteRecords[localVoteId] = PollVoteRecord(
                    eventId = localVoteId,
                    pollEventId = pollEventId,
                    senderId = session.userId,
                    answerIds = selectedOptionIds,
                    timestamp = now,
                )
                rState.events[pollEventId]?.let { existing ->
                    val poll = existing.content as? MessageContent.Poll
                    if (poll != null) {
                        rState.events[pollEventId] = existing.copy(
                            content = recomputePollContentLocked(rState, pollEventId, poll, session.userId)
                        )
                    }
                }
                publishSnapshotsLocked(session.userId)
            }
        }

        val payload = buildJsonObject {
            put(
                "org.matrix.msc3381.poll.response",
                buildJsonObject {
                    put("answers", buildJsonArray { selectedOptionIds.forEach { add(JsonPrimitive(it)) } })
                }
            )
            put(
                "m.relates_to",
                buildJsonObject {
                    put("rel_type", JsonPrimitive("m.reference"))
                    put("event_id", JsonPrimitive(pollEventId))
                }
            )
        }

        runCatching {
            val remoteId = sendRoomEventAutoE2ee(
                session = session,
                roomId = roomId,
                eventType = "org.matrix.msc3381.poll.response",
                plainContent = payload,
                txnId = txnId,
            ) ?: error("Không thể gửi phiếu bầu.")

            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    val removed = rState.pollVoteRecords.remove(localVoteId)
                    if (removed != null && !rState.pollVoteRecords.containsKey(remoteId)) {
                        rState.pollVoteRecords[remoteId] = removed.copy(eventId = remoteId)
                    }
                    publishSnapshotsLocked(session.userId)
                }
            }
            Unit
        }
    }

    suspend fun endPoll(roomId: String, pollEventId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val payload = buildJsonObject {
            put("org.matrix.msc3381.poll.end", buildJsonObject {})
            put("org.matrix.msc1767.text", JsonPrimitive("Bình chọn đã kết thúc."))
            put("body", JsonPrimitive("Bình chọn đã kết thúc."))
            put(
                "m.relates_to",
                buildJsonObject {
                    put("rel_type", JsonPrimitive("m.reference"))
                    put("event_id", JsonPrimitive(pollEventId))
                }
            )
        }

        runCatching {
            sendRoomEventAutoE2ee(
                session = session,
                roomId = roomId,
                eventType = "org.matrix.msc3381.poll.end",
                plainContent = payload,
                txnId = UUID.randomUUID().toString(),
            ) ?: error("Không thể kết thúc bình chọn.")

            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    recordPollEndLocked(rState, System.currentTimeMillis(), payload, session.userId)
                    publishSnapshotsLocked(session.userId)
                }
            }
            Unit
        }
    }

    suspend fun sendLocationMessage(
        roomId: String,
        label: String,
        latitude: Double,
        longitude: Double,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val cleanLabel = label.trim().ifBlank { "Vị trí hiện tại ($latitude, $longitude)" }
        val geoUri = "geo:$latitude,$longitude"
        val payload = buildJsonObject {
            put("msgtype", JsonPrimitive("m.location"))
            put("body", JsonPrimitive(cleanLabel))
            put("geo_uri", JsonPrimitive(geoUri))
            put(
                "org.matrix.msc3488.location",
                buildJsonObject {
                    put("uri", JsonPrimitive(geoUri))
                    put("description", JsonPrimitive(cleanLabel))
                }
            )
        }
        runCatching {
            val txnId = UUID.randomUUID().toString()
            val sentId = sendRoomEventAutoE2ee(session, roomId, "m.room.message", payload, txnId)
                ?: error("Gửi vị trí thất bại.")
            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    if (!rState.events.containsKey(sentId)) {
                        val (sName, sAv) = resolveMemberDisplay(rState, session.userId)
                        rState.events[sentId] = TimelineMessage(
                            eventId = sentId,
                            roomId = roomId,
                            senderId = session.userId,
                            senderName = sName,
                            senderAvatarMxc = sAv,
                            timestamp = System.currentTimeMillis(),
                            content = MessageContent.Location(
                                body = cleanLabel,
                                geoUri = geoUri,
                                latitude = latitude,
                                longitude = longitude,
                            ),
                            isOutgoing = true,
                        )
                        publishSnapshotsLocked(session.userId)
                    }
                }
            }
            Unit
        }
    }

    suspend fun updateRoomAvatar(roomId: String, mimeType: String, imageBytes: ByteArray): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        runCatching {
            val mxcUri = uploadMediaWithFallback(
                session = session,
                base = base,
                primaryUrl = "$base/_matrix/media/v3/upload?filename=room_avatar.jpg",
                contentType = mimeType,
                payloadBytes = imageBytes,
            )
            val body = buildJsonObject { put("url", JsonPrimitive(mxcUri)) }
            val req = authorizedRequest(
                "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/state/m.room.avatar/",
                session
            ).put(body.toString().toRequestBody(jsonMediaType)).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không đủ quyền đổi ảnh đại diện nhóm (HTTP ${resp.code}).")
            }
            stateMutex.withLock {
                roomStates[roomId]?.let {
                    it.avatarMxc = mxcUri
                    publishSnapshotsLocked(session.userId)
                }
            }
            Unit
        }
    }

    suspend fun kickMemberFromRoom(roomId: String, targetUserId: String, reason: String = ""): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        val body = buildJsonObject {
            put("user_id", JsonPrimitive(targetUserId))
            if (reason.isNotBlank()) put("reason", JsonPrimitive(reason.trim()))
        }
        runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/kick", session)
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không đủ quyền xóa thành viên khỏi nhóm (HTTP ${resp.code}).")
            }
            stateMutex.withLock {
                roomStates[roomId]?.let {
                    it.members.remove(targetUserId)
                    publishSnapshotsLocked(session.userId)
                }
            }
            Unit
        }
    }

    /**
     * Searches LoChat's server-side user directory (`/user_directory/search`) plus local known contacts.
     */
    suspend fun searchUsers(query: String): List<RoomMember> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext emptyList()
        val trimmed = query.trim()
        val merged = LinkedHashMap<String, RoomMember>()

        // 1. Local contacts matching query (by display name, random userId, or custom username)
        globalProfiles.forEach { (uid, pair) ->
            val customU = customUsernames[uid].orEmpty()
            if (uid != session.userId &&
                (trimmed.isEmpty() ||
                    pair.first.contains(trimmed, ignoreCase = true) ||
                    uid.contains(trimmed, ignoreCase = true) ||
                    (customU.isNotBlank() && customU.contains(trimmed.removePrefix("@"), ignoreCase = true)))
            ) {
                merged[uid] = RoomMember(
                    userId = uid,
                    displayName = pair.first.ifBlank { fallbackLocalpart(uid) },
                    avatarMxc = pair.second,
                    customUsername = customU,
                )
            }
        }

        if (trimmed.length >= 2) {
            val base = session.homeserverUrl.removeSuffix("/")
            val reqBody = buildJsonObject {
                put("search_term", JsonPrimitive(trimmed))
                put("term", JsonPrimitive(trimmed))
                put("limit", JsonPrimitive(20))
            }.toString()

            for (endpoint in listOf("$base/_matrix/client/v3/user_directory/search", "$base/_matrix/client/r0/user_directory/search")) {
                val ok = runCatching {
                    val req = authorizedRequest(endpoint, session)
                        .post(reqBody.toRequestBody(jsonMediaType))
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use false
                        val results = json.parseToJsonElement(resp.body?.string().orEmpty())
                            .jsonObject["results"]?.jsonArray ?: return@use false
                        results.forEach { item ->
                            val obj = item.jsonObject
                            val uid = obj["user_id"]?.jsonPrimitive?.content ?: return@forEach
                            if (uid == session.userId) return@forEach
                            val dName = obj["display_name"]?.jsonPrimitive?.content?.trim()
                                ?.takeIf { it.isNotEmpty() } ?: fallbackLocalpart(uid)
                            val av = obj["avatar_url"]?.jsonPrimitive?.content?.trim().orEmpty()
                            globalProfiles[uid] = dName to av
                            merged[uid] = RoomMember(
                                userId = uid,
                                displayName = dName,
                                avatarMxc = av,
                                customUsername = customUsernames[uid].orEmpty(),
                            )
                        }
                        true
                    }
                }.getOrDefault(false)
                if (ok) break
            }
        }

        val resultList = merged.values.take(30).toList()
        scheduleCustomUsernameHydration(session, resultList.map { it.userId })
        resultList
    }

    suspend fun createRoom(
        name: String,
        topic: String,
        inviteUserIds: List<String>,
        isDirect: Boolean,
        enableEncryption: Boolean = true,
    ): Result<String> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val normalizedInvites = inviteUserIds
            .map { raw ->
                val clean = raw.trim()
                when {
                    clean.isEmpty() -> ""
                    clean.startsWith("@") && clean.contains(":") -> clean
                    clean.startsWith("@") -> "$clean:${session.userId.substringAfter(":", "lochat.com")}"
                    else -> "@$clean:${session.userId.substringAfter(":", "lochat.com")}"
                }
            }
            .filter { it.isNotBlank() && it != session.userId }
            .distinct()

        // Reuse existing 1-on-1 DM room if one already exists!
        if (isDirect && normalizedInvites.size == 1) {
            val partnerId = normalizedInvites[0]
            val existingDmId = _rooms.value.firstOrNull { it.isDirect && it.dmPartnerId == partnerId }?.roomId
            if (!existingDmId.isNullOrBlank()) {
                return@withContext Result.success(existingDmId)
            }
        }

        val base = session.homeserverUrl.removeSuffix("/")
        val payload = buildJsonObject {
            put("preset", JsonPrimitive(if (isDirect) "trusted_private_chat" else "private_chat"))
            put("is_direct", JsonPrimitive(isDirect))
            if (!isDirect && name.isNotBlank()) put("name", JsonPrimitive(name.trim()))
            if (!isDirect && topic.isNotBlank()) put("topic", JsonPrimitive(topic.trim()))
            if (normalizedInvites.isNotEmpty()) {
                put("invite", buildJsonArray { normalizedInvites.forEach { add(JsonPrimitive(it)) } })
            }
            if (enableEncryption) {
                put(
                    "initial_state",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("type", JsonPrimitive("m.room.encryption"))
                                put("state_key", JsonPrimitive(""))
                                put(
                                    "content",
                                    buildJsonObject {
                                        put("algorithm", JsonPrimitive("m.megolm.v1.aes-sha2"))
                                    }
                                )
                            }
                        )
                    }
                )
            }
        }

        runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/createRoom", session)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            val newRoomId = httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("Tạo cuộc trò chuyện thất bại (HTTP ${resp.code}).")
                json.parseToJsonElement(raw).jsonObject["room_id"]?.jsonPrimitive?.content
                    ?: error("Không nhận được room_id.")
            }

            if (isDirect && normalizedInvites.size == 1) {
                val partnerId = normalizedInvites[0]
                directRoomIds.add(newRoomId)
                directRoomPartner[newRoomId] = partnerId
                updateMDirectAccountData(base, session, partnerId, newRoomId)
            }
            newRoomId
        }
    }

    private fun updateMDirectAccountData(
        base: String,
        session: UserSession,
        partnerId: String,
        newRoomId: String,
    ) {
        runCatching {
            val encUser = urlEncode(session.userId)
            val existing = fetchAccountDataJson(base, encUser, "m.direct", session) ?: JsonObject(emptyMap())
            val mutable = LinkedHashMap<String, JsonElement>(existing)
            val prevArr = (existing[partnerId] as? JsonArray)?.mapNotNull { it.jsonPrimitive.content }.orEmpty()
            val nextArr = (prevArr + newRoomId).distinct()
            mutable[partnerId] = buildJsonArray { nextArr.forEach { add(JsonPrimitive(it)) } }
            val putReq = authorizedRequest("$base/_matrix/client/v3/user/$encUser/account_data/m.direct", session)
                .put(JsonObject(mutable).toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(putReq).execute().close()
        }
    }

    suspend fun inviteUserToRoom(roomId: String, rawUserId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val clean = rawUserId.trim().let {
            when {
                it.startsWith("@") && it.contains(":") -> it
                it.startsWith("@") -> "$it:${session.userId.substringAfter(":", "lochat.com")}"
                else -> "@$it:${session.userId.substringAfter(":", "lochat.com")}"
            }
        }
        val base = session.homeserverUrl.removeSuffix("/")
        val body = buildJsonObject { put("user_id", JsonPrimitive(clean)) }
        runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/invite", session)
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không thể mời thành viên (HTTP ${resp.code}).")
            }
            Unit
        }
    }

    suspend fun updateRoomMetadata(roomId: String, newName: String, newTopic: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        runCatching {
            val nameBody = buildJsonObject { put("name", JsonPrimitive(newName.trim())) }
            val nameReq = authorizedRequest("$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/state/m.room.name/", session)
                .put(nameBody.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(nameReq).execute().use { resp ->
                if (!resp.isSuccessful) error("Không đủ quyền đổi tên phòng (HTTP ${resp.code}).")
            }

            val topicBody = buildJsonObject { put("topic", JsonPrimitive(newTopic.trim())) }
            val topicReq = authorizedRequest("$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/state/m.room.topic/", session)
                .put(topicBody.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(topicReq).execute().close()

            stateMutex.withLock {
                roomStates[roomId]?.let {
                    it.explicitName = newName.trim().ifEmpty { null }
                    it.topic = newTopic.trim()
                    publishSnapshotsLocked(session.userId)
                }
            }
            Unit
        }
    }

    suspend fun leaveRoom(roomId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/leave", session)
                .post("{}".toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không thể rời phòng (HTTP ${resp.code}).")
            }
            stateMutex.withLock {
                roomStates.remove(roomId)
                publishSnapshotsLocked(session.userId)
            }
            Unit
        }
    }

    /**
     * Returns the `eventId` of the oldest unread message in `roomId` (or `null` if the room has 0 unreads),
     * so `ChatRoomScreen` can jump directly to the unread boundary on frame 0 before `markRoomRead` zeroes it.
     */
    suspend fun peekFirstUnreadEventId(roomId: String): String? = stateMutex.withLock {
        val rState = roomStates[roomId] ?: return@withLock null
        val unread = rState.unreadCount
        if (unread <= 0 || rState.events.isEmpty()) return@withLock null
        val sorted = rState.events.values.sortedBy { it.timestamp }
        var remainingIncoming = unread
        for (i in sorted.indices.reversed()) {
            val msg = sorted[i]
            if (!msg.isOutgoing && !msg.eventId.startsWith("local:")) {
                remainingIncoming--
                if (remainingIncoming <= 0) {
                    return@withLock msg.eventId
                }
            }
        }
        sorted.getOrNull((sorted.size - unread).coerceIn(0, sorted.lastIndex))?.eventId
    }

    suspend fun markRoomRead(roomId: String) {
        onRoomMarkedRead?.invoke(roomId)
        val session = currentSession ?: return
        val lastEventId = stateMutex.withLock {
            val rState = roomStates[roomId] ?: return
            rState.unreadCount = 0
            rState.highlightCount = 0
            publishSnapshotsLocked(session.userId, dirtyRoomIds = setOf(roomId))
            rState.events.keys.lastOrNull { !it.startsWith("local:") }
        } ?: return

        withContext(Dispatchers.IO) {
            val base = session.homeserverUrl.removeSuffix("/")
            val url = "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/receipt/m.read/${urlEncode(lastEventId)}"
            runCatching {
                val req = authorizedRequest(url, session)
                    .post("{}".toRequestBody(jsonMediaType))
                    .build()
                httpClient.newCall(req).execute().close()
            }
        }
    }

    suspend fun sendTyping(roomId: String, isTyping: Boolean) = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext
        val base = session.homeserverUrl.removeSuffix("/")
        val url = "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/typing/${urlEncode(session.userId)}"
        val payload = buildJsonObject {
            put("typing", JsonPrimitive(isTyping))
            if (isTyping) put("timeout", JsonPrimitive(15_000))
        }
        runCatching {
            val req = authorizedRequest(url, session)
                .put(payload.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().close()
        }
    }

    suspend fun acceptInvite(roomId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        val url = "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/join"
        runCatching {
            val req = authorizedRequest(url, session)
                .post("{}".toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không thể tham gia phòng (HTTP ${resp.code}).")
            }
        }
    }

    suspend fun unlockE2eeWithRecoveryKey(
        recoveryKeyInput: String,
        persistKey: Boolean = true,
    ): Result<Int> = unlockMutex.withLock {
        withContext(Dispatchers.IO) {
            val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
            val prevStatus = _e2eeStatus.value
            if (prevStatus !is E2eeStatus.Unlocked) {
                _e2eeStatus.value = E2eeStatus.Unlocking
            }

            runCatching {
                val rawSecretKey32 = cryptoEngine.decodeRecoveryKey(recoveryKeyInput)
                val base = session.homeserverUrl.removeSuffix("/")
                val encUser = urlEncode(session.userId)

                val defaultKeyId = fetchAccountDataJson(base, encUser, "m.secret_storage.default_key", session)
                    ?.get("key")?.jsonPrimitive?.content
                    ?: error("Tài khoản này chưa thiết lập khóa sao lưu bảo mật.")

                fetchAccountDataJson(base, encUser, "m.secret_storage.key.$defaultKeyId", session)?.let { keyMeta ->
                    if (!cryptoEngine.verifySecretStorageKey(rawSecretKey32, keyMeta)) {
                        error("Khóa khôi phục không khớp với tài khoản này.")
                    }
                }

                val deviceVerifiedNow = runCatching {
                    selfVerifyCurrentDeviceWithSecretStorage(
                        base = base,
                        encodedUser = encUser,
                        defaultKeyId = defaultKeyId,
                        rawSecretKey32 = rawSecretKey32,
                        session = session,
                    )
                }.getOrDefault(false) || cryptoEngine.isDeviceCrossSigned()

                val backupSecretObj = fetchAccountDataJson(base, encUser, "m.megolm_backup.v1", session)
                    ?: error("Không tìm thấy bản sao lưu khóa tin nhắn trên máy chủ.")
                val encryptedForKey = backupSecretObj["encrypted"]?.jsonObject?.get(defaultKeyId)?.jsonObject
                    ?: backupSecretObj["encrypted"]?.jsonObject?.values?.firstOrNull()?.jsonObject
                    ?: error("Dữ liệu sao lưu khóa không hợp lệ.")

                val backupPrivKeyBase64 = extractSecretStorageBase64Value(
                    cryptoEngine.decryptSecretStorageItem(
                        rawKey32 = rawSecretKey32,
                        secretName = "m.megolm_backup.v1",
                        encryptedEntry = encryptedForKey
                    )
                )
                val backupPrivateKey32 = cryptoEngine.decodeUnpaddedBase64(backupPrivKeyBase64)
                cachedBackupPrivateKey32 = backupPrivateKey32

                val (backupVersion, backupPubKey) = fetchLatestBackupVersion(base, session)
                    ?: error("Không đọc được phiên bản sao lưu khóa phòng.")
                cachedBackupVersion = backupVersion
                cachedBackupPublicKeyB64 = backupPubKey ?: cryptoEngine.encodeUnpaddedBase64(
                    cryptoEngine.x25519PublicKey(backupPrivateKey32)
                )

                val keysReq = authorizedRequest(
                    "$base/_matrix/client/v3/room_keys/keys?version=${urlEncode(backupVersion)}",
                    session
                ).get().build()

                var importedCount = 0
                httpClient.newCall(keysReq).execute().use { resp ->
                    if (!resp.isSuccessful) error("Không tải được danh sách khóa phòng (HTTP ${resp.code}).")
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val roomsObj = root["rooms"]?.jsonObject ?: JsonObject(emptyMap())
                    roomsObj.forEach { (roomId, roomBackupElem) ->
                        val sessionsObj = roomBackupElem.jsonObject["sessions"]?.jsonObject ?: return@forEach
                        sessionsObj.forEach { (sessionId, sessionBackupElem) ->
                            val sessionObj = sessionBackupElem.jsonObject
                            val sessionData = sessionObj["session_data"]?.jsonObject ?: return@forEach
                            val sessionKeyB64 = cryptoEngine.decryptOnlineBackupSession(backupPrivateKey32, sessionData)
                            if (!sessionKeyB64.isNullOrBlank()) {
                                if (cryptoEngine.importSessionKey(
                                        roomId = roomId,
                                        sessionId = sessionId,
                                        sessionKeyBase64 = sessionKeyB64,
                                        isVerified = sessionObj["is_verified"]?.jsonPrimitive?.booleanOrNull == true,
                                        fromOnlineBackup = true,
                                    )
                                ) {
                                    confirmedMissingBackupSessions.remove("$roomId|$sessionId")
                                    importedCount++
                                }
                            }
                        }
                    }
                    confirmedBackupCheckedRooms.addAll(roomStates.keys)
                }

                if (persistKey) {
                    sessionStore.saveRecoveryKey(recoveryKeyInput.trim())
                }
                sessionStore.saveMegolmCache(cryptoEngine.exportAllSessionKeys())

                redecryptBufferedMessages(session)
                runCatching { flushPendingOnlineKeyBackup(session) }

                _e2eeStatus.value = E2eeStatus.Unlocked(
                    importedSessionCount = cryptoEngine.sessionCount(),
                    deviceVerified = deviceVerifiedNow,
                )
                importedCount
            }.onFailure { err ->
                if (cryptoEngine.sessionCount() > 0) {
                    _e2eeStatus.value = E2eeStatus.Unlocked(
                        importedSessionCount = cryptoEngine.sessionCount(),
                        deviceVerified = cryptoEngine.isDeviceCrossSigned(),
                    )
                } else {
                    _e2eeStatus.value = E2eeStatus.Error(err.message ?: "Khôi phục khóa thất bại.")
                }
            }
        }
    }

    private fun buildIncomingAlertIfEligible(
        rState: MutableRoomState,
        msg: TimelineMessage,
        session: UserSession,
    ): IncomingMessageNotification? {
        if (msg.isOutgoing) return null
        if (mutedRoomIds.contains(rState.roomId)) return null
        // Never emit a chat-message notification for VoIP CallEvents (calls use dedicated CallStyle UI & ringtone!)
        if (msg.content is MessageContent.CallEvent ||
            msg.content is MessageContent.EncryptedLocked ||
            msg.content is MessageContent.Redacted
        ) return null
        val suppressForOpenRoom = activeForegroundRoomId == rState.roomId &&
            (shouldSuppressForegroundRoomAlert?.invoke() ?: true)
        if (suppressForOpenRoom) return null
        // Allow up to 12h freshness on incremental sync so messages received while Samsung was in Doze/offline still notify
        if (System.currentTimeMillis() - msg.timestamp > 12 * 60 * 60_000L) return null
        if (!notifiedEventIds.add(msg.eventId)) return null

        val (roomName, _, _) = computeRoomNameAndAvatar(rState, session.userId)
        val isMention = when (val tc = msg.content) {
            is MessageContent.Text -> tc.mentionsRoom ||
                tc.mentionedUserIds.contains(session.userId) ||
                (session.displayName.isNotBlank() && tc.body.contains("@${session.displayName}", ignoreCase = true))
            is MessageContent.Notice -> tc.mentionsRoom || tc.mentionedUserIds.contains(session.userId)
            else -> false
        }

        return IncomingMessageNotification(
            eventId = msg.eventId,
            roomId = rState.roomId,
            roomName = roomName,
            isDirect = rState.isDirect,
            senderName = msg.senderName,
            messagePreview = previewTextForContent(msg.content),
            isMentionOrRoomAlert = isMention,
            timestamp = msg.timestamp,
        )
    }

    // --- Profile (Display Name & Avatar), Active Devices & Join Room/Alias ---

    suspend fun updateMyDisplayName(newDisplayName: String): Result<UserSession> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val clean = newDisplayName.trim()
        if (clean.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Tên hiển thị không được trống."))
        val base = session.homeserverUrl.removeSuffix("/")
        val url = "$base/_matrix/client/v3/profile/${urlEncode(session.userId)}/displayname"
        val body = buildJsonObject { put("displayname", JsonPrimitive(clean)) }

        runCatching {
            val req = authorizedRequest(url, session)
                .put(body.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không thể đổi tên hiển thị (HTTP ${resp.code}).")
            }
            val updated = session.copy(displayName = clean)
            currentSession = updated
            globalProfiles[session.userId] = clean to updated.avatarMxc
            sessionStore.saveSession(updated)
            stateMutex.withLock {
                roomStates.values.forEach { r ->
                    r.members[session.userId]?.let { m ->
                        r.members[session.userId] = m.copy(displayName = clean)
                    }
                }
                publishSnapshotsLocked(session.userId)
            }
            updated
        }
    }

    suspend fun updateMyAvatar(mimeType: String, imageBytes: ByteArray): Result<UserSession> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")

        runCatching {
            val mxcUri = uploadMediaWithFallback(
                session = session,
                base = base,
                primaryUrl = "$base/_matrix/media/v3/upload?filename=avatar.jpg",
                contentType = mimeType,
                payloadBytes = imageBytes,
            )
            val url = "$base/_matrix/client/v3/profile/${urlEncode(session.userId)}/avatar_url"
            val body = buildJsonObject { put("avatar_url", JsonPrimitive(mxcUri)) }
            val req = authorizedRequest(url, session)
                .put(body.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không thể cập nhật ảnh đại diện (HTTP ${resp.code}).")
            }
            val updated = session.copy(avatarMxc = mxcUri)
            currentSession = updated
            globalProfiles[session.userId] = updated.displayName to mxcUri
            sessionStore.saveSession(updated)
            stateMutex.withLock {
                roomStates.values.forEach { r ->
                    r.members[session.userId]?.let { m ->
                        r.members[session.userId] = m.copy(avatarMxc = mxcUri)
                    }
                }
                publishSnapshotsLocked(session.userId)
            }
            updated
        }
    }

    suspend fun fetchLoggedDevices(): Result<List<LoggedDeviceInfo>> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/devices", session).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không tải được danh sách thiết bị (HTTP ${resp.code}).")
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty())
                    .jsonObject["devices"]?.jsonArray ?: return@use emptyList()
                arr.mapNotNull { elem ->
                    val obj = elem.jsonObject
                    val devId = obj["device_id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val name = obj["display_name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: devId
                    val ip = obj["last_seen_ip"]?.jsonPrimitive?.content.orEmpty()
                    val ts = obj["last_seen_ts"]?.jsonPrimitive?.longOrNull ?: 0L
                    LoggedDeviceInfo(
                        deviceId = devId,
                        displayName = name,
                        lastSeenIp = ip,
                        lastSeenTs = ts,
                        isCurrentDevice = devId == session.deviceId,
                    )
                }.sortedWith(
                    compareByDescending<LoggedDeviceInfo> { it.isCurrentDevice }
                        .thenByDescending { it.lastSeenTs }
                )
            }
        }
    }

    suspend fun joinRoomByIdOrAlias(roomIdOrAlias: String): Result<String> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        val clean = roomIdOrAlias.trim()
        // If already joined, return immediately
        if (roomStates.containsKey(clean) && roomStates[clean]?.isInvite == false) {
            return@withContext Result.success(clean)
        }
        runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/join/${urlEncode(clean)}", session)
                .post("{}".toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không thể tham gia phòng (HTTP ${resp.code}).")
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                obj["room_id"]?.jsonPrimitive?.content ?: clean
            }
        }
    }

    private fun redecryptBufferedMessagesLocked(
        myUserId: String,
        session: UserSession? = currentSession,
        outAlerts: MutableList<IncomingMessageNotification>? = null,
    ) {
        roomStates.values.forEach { rState ->
            val updatedEntries = LinkedHashMap<String, TimelineMessage>(rState.events.size)
            rState.events.forEach { (evId, msg) ->
                val locked = msg.content as? MessageContent.EncryptedLocked
                if (locked != null && locked.algorithm == "m.megolm.v1.aes-sha2") {
                    val decrypted = cryptoEngine.decryptMegolmEvent(
                        roomId = rState.roomId,
                        sessionId = locked.sessionId,
                        ciphertextBase64 = locked.ciphertext
                    )
                    if (decrypted == null) {
                        val updatedHint = computeLockedFailureHint(
                            roomId = rState.roomId,
                            sessionId = locked.sessionId,
                            ciphertext = locked.ciphertext,
                            algorithm = locked.algorithm,
                        ) ?: locked.failureHint
                        val updatedUnrecoverable = isMessageUnrecoverableHistory(
                            roomId = rState.roomId,
                            sessionId = locked.sessionId,
                            algorithm = locked.algorithm,
                            messageTimestampMs = msg.timestamp,
                        )
                        val finalHint = if (updatedUnrecoverable && updatedHint == null) {
                            "Khóa tin cũ không có trên bản sao lưu máy chủ"
                        } else {
                            updatedHint
                        }
                        updatedEntries[evId] = if (finalHint != locked.failureHint ||
                            updatedUnrecoverable != locked.isUnrecoverableHistory
                        ) {
                            msg.copy(
                                content = locked.copy(
                                    failureHint = finalHint,
                                    isUnrecoverableHistory = updatedUnrecoverable,
                                )
                            )
                        } else {
                            msg
                        }
                        return@forEach
                    }
                    val innerType = decrypted["type"]?.jsonPrimitive?.content ?: "m.room.message"
                    val rawInnerObj = decrypted["content"]?.jsonObject
                    val innerObj = if (rawInnerObj != null &&
                        !rawInnerObj.containsKey("m.relates_to") &&
                        !locked.outerRelatesToJson.isNullOrBlank()
                    ) {
                        val parsedOuter = runCatching {
                            json.parseToJsonElement(locked.outerRelatesToJson).jsonObject
                        }.getOrNull()
                        if (parsedOuter != null) {
                            val merged = LinkedHashMap<String, JsonElement>(rawInnerObj)
                            merged["m.relates_to"] = parsedOuter
                            JsonObject(merged)
                        } else {
                            rawInnerObj
                        }
                    } else {
                        rawInnerObj
                    }
                    if (innerObj != null && innerType == "m.reaction") {
                        val rel = innerObj["m.relates_to"]?.jsonObject
                        if (rel?.get("rel_type")?.jsonPrimitive?.content == "m.annotation") {
                            val targetId = rel["event_id"]?.jsonPrimitive?.content
                            val emoji = rel["key"]?.jsonPrimitive?.content
                            if (!targetId.isNullOrBlank() && !emoji.isNullOrBlank()) {
                                rState.reactionRecordsByEventId[evId] = ReactionRecord(
                                    eventId = evId,
                                    targetEventId = targetId,
                                    emoji = emoji,
                                    senderId = msg.senderId,
                                )
                                val (updatedMap, updatedMine) = recomputeReactionsForTargetLocked(rState, targetId, myUserId)
                                (updatedEntries[targetId] ?: rState.events[targetId])?.let { targetMsg ->
                                    updatedEntries[targetId] = targetMsg.copy(
                                        reactions = updatedMap,
                                        myReactionEventIds = updatedMine,
                                    )
                                }
                            }
                        }
                    } else if (innerType == "m.room.redaction") {
                        val redactedId = decrypted["redacts"]?.jsonPrimitive?.content
                            ?: innerObj?.get("redacts")?.jsonPrimitive?.content
                        if (!redactedId.isNullOrBlank()) {
                            val removedReaction = rState.reactionRecordsByEventId.remove(redactedId)
                            if (removedReaction != null) {
                                val (updatedMap, updatedMine) = recomputeReactionsForTargetLocked(
                                    rState,
                                    removedReaction.targetEventId,
                                    myUserId,
                                )
                                (updatedEntries[removedReaction.targetEventId]
                                    ?: rState.events[removedReaction.targetEventId])?.let { existing ->
                                    updatedEntries[removedReaction.targetEventId] = existing.copy(
                                        reactions = updatedMap,
                                        myReactionEventIds = updatedMine,
                                    )
                                }
                            }
                            (updatedEntries[redactedId] ?: rState.events[redactedId])?.let { existing ->
                                updatedEntries[redactedId] = existing.copy(content = MessageContent.Redacted)
                            }
                        }
                    } else if (innerObj != null && (innerType == "org.matrix.msc3381.poll.response" || innerType == "m.poll.response")) {
                        recordPollVoteLocked(rState, evId, msg.senderId, msg.timestamp, innerObj, myUserId)
                        updatedEntries[pollTargetFromRelates(innerObj)]?.let { existing ->
                            val poll = existing.content as? MessageContent.Poll
                            if (poll != null) {
                                updatedEntries[existing.eventId] = existing.copy(
                                    content = recomputePollContentLocked(rState, existing.eventId, poll, myUserId)
                                )
                            }
                        }
                    } else if (innerObj != null && (innerType == "org.matrix.msc3381.poll.end" || innerType == "m.poll.end")) {
                        recordPollEndLocked(rState, msg.timestamp, innerObj, myUserId)
                        updatedEntries[pollTargetFromRelates(innerObj)]?.let { existing ->
                            val poll = existing.content as? MessageContent.Poll
                            if (poll != null) {
                                updatedEntries[existing.eventId] = existing.copy(
                                    content = recomputePollContentLocked(rState, existing.eventId, poll, myUserId)
                                )
                            }
                        }
                    } else if (innerObj != null && (innerType == "org.matrix.msc3381.poll.start" || innerType == "m.poll.start")) {
                        val parsedPoll = parsePollStartContent(innerObj)
                        if (parsedPoll != null) {
                            val hydrated = recomputePollContentLocked(rState, evId, parsedPoll, myUserId)
                            val (sName, sAv) = resolveMemberDisplay(rState, msg.senderId)
                            val (rMap, myRMap) = recomputeReactionsForTargetLocked(rState, evId, myUserId)
                            val redecryptedMsg = msg.copy(
                                senderName = sName,
                                senderAvatarMxc = sAv,
                                content = hydrated,
                                reactions = rMap,
                                myReactionEventIds = myRMap,
                            )
                            updatedEntries[evId] = redecryptedMsg
                            if (session != null && outAlerts != null && sinceToken != null) {
                                buildIncomingAlertIfEligible(rState, redecryptedMsg, session)?.let { outAlerts.add(it) }
                            }
                        } else {
                            updatedEntries[evId] = msg
                        }
                    } else if (innerObj != null && innerType == "m.sticker") {
                        val parsedSticker = parseStickerEventContent(innerObj)
                        if (parsedSticker != null) {
                            val (sName, sAv) = resolveMemberDisplay(rState, msg.senderId)
                            val (rMap, myRMap) = recomputeReactionsForTargetLocked(rState, evId, myUserId)
                            val redecryptedMsg = msg.copy(
                                senderName = sName,
                                senderAvatarMxc = sAv,
                                content = parsedSticker,
                                reactions = rMap,
                                myReactionEventIds = myRMap,
                            )
                            updatedEntries[evId] = redecryptedMsg
                            if (session != null && outAlerts != null && sinceToken != null) {
                                buildIncomingAlertIfEligible(rState, redecryptedMsg, session)?.let { outAlerts.add(it) }
                            }
                        } else {
                            updatedEntries[evId] = msg
                        }
                    } else if (innerObj != null && (innerType.startsWith("m.call.") || innerType.startsWith("org.matrix.call."))) {
                        handleCallEventLocked(
                            rState = rState,
                            eventId = evId,
                            sender = msg.senderId,
                            ts = msg.timestamp,
                            unsignedAgeMs = System.currentTimeMillis() - msg.timestamp,
                            callEventType = innerType,
                            content = innerObj,
                            session = session ?: return@forEach,
                            appendAtEnd = true,
                            isLiveIncremental = sinceToken != null && (System.currentTimeMillis() - msg.timestamp) < 55_000L,
                            targetMapOverride = updatedEntries,
                        )
                    } else if (innerObj != null && (
                        innerType == "m.room.message" ||
                            innerType == "org.matrix.msc1767.notice" ||
                            innerType == "org.matrix.msc1767.message"
                        )
                    ) {
                        val relatesTo = innerObj["m.relates_to"]?.jsonObject
                        if (relatesTo?.get("rel_type")?.jsonPrimitive?.content == "m.replace") {
                            val targetId = relatesTo["event_id"]?.jsonPrimitive?.content
                            val newObj = innerObj["m.new_content"]?.jsonObject ?: innerObj
                            val parsedEdit = parseMessageContent(newObj, innerType)
                            if (!targetId.isNullOrBlank() && parsedEdit is MessageContent.Text) {
                                updatedEntries[targetId]?.let { oldMsg ->
                                    updatedEntries[targetId] = oldMsg.copy(
                                        content = parsedEdit.copy(isEdited = true)
                                    )
                                }
                            }
                        } else {
                            val parsed = parseMessageContent(innerObj, innerType)
                            if (parsed != null) {
                                val rawBodyForReply = innerObj["body"]?.jsonPrimitive?.content
                                val rawHtmlForReply = innerObj["formatted_body"]?.jsonPrimitive?.content
                                val replyPreview = extractReplyPreviewLocked(
                                    rState = rState,
                                    relatesTo = relatesTo,
                                    rawBody = rawBodyForReply,
                                    formattedBody = rawHtmlForReply,
                                    extraLookup = updatedEntries,
                                )
                                val hasInReplyTo = replyPreview != null ||
                                    relatesTo?.get("m.in_reply_to")?.jsonObject != null ||
                                    rawHtmlForReply?.contains("<mx-reply>", ignoreCase = true) == true
                                val cleanContent = when {
                                    hasInReplyTo && parsed is MessageContent.Text ->
                                        parsed.copy(
                                            body = stripMatrixReplyFallbackText(parsed.body),
                                            formattedBody = stripMxReplyHtml(parsed.formattedBody),
                                        )
                                    hasInReplyTo && parsed is MessageContent.Notice ->
                                        parsed.copy(
                                            body = stripMatrixReplyFallbackText(parsed.body),
                                            formattedBody = stripMxReplyHtml(parsed.formattedBody),
                                        )
                                    else -> parsed
                                }
                                val (sName, sAv) = resolveMemberDisplay(rState, msg.senderId)
                                val (rMap, myRMap) = recomputeReactionsForTargetLocked(rState, evId, myUserId)
                                val redecryptedMsg = msg.copy(
                                    senderName = sName,
                                    senderAvatarMxc = sAv,
                                    content = cleanContent,
                                    replyTo = replyPreview ?: msg.replyTo,
                                    reactions = rMap,
                                    myReactionEventIds = myRMap,
                                )
                                updatedEntries[evId] = redecryptedMsg
                                if (session != null && outAlerts != null && sinceToken != null) {
                                    buildIncomingAlertIfEligible(rState, redecryptedMsg, session)?.let { outAlerts.add(it) }
                                }
                            } else {
                                updatedEntries[evId] = msg
                            }
                        }
                    } else {
                        // Other decrypted non-displayable events (e.g. state/call/control) should not remain stuck as EncryptedLocked
                    }
                } else {
                    updatedEntries[evId] = msg
                }
            }
            rState.events.clear()
            rState.events.putAll(updatedEntries)
        }
    }

    private fun pollTargetFromRelates(content: JsonObject): String =
        content["m.relates_to"]?.jsonObject?.get("event_id")?.jsonPrimitive?.content.orEmpty()

    private suspend fun redecryptBufferedMessages(session: UserSession) {
        val lateAlerts = ArrayList<IncomingMessageNotification>()
        stateMutex.withLock {
            redecryptBufferedMessagesLocked(session.userId, session, lateAlerts)
            publishSnapshotsLocked(session.userId)
        }
        lateAlerts.forEach { onIncomingAlert?.invoke(it) }
    }

    /**
     * Automatically or manually retries decryption for every locked E2EE message in `roomId`:
     * re-checks local cache, fetches missing keys from room-wide online backup, requests keys
     * from both own devices and the sender's user, unwedges Olm sessions via `m.dummy`,
     * and annotates locked messages with concrete failure diagnostics.
     */
    suspend fun retryDecryptRoomLockedMessages(
        roomId: String,
        forceUnwedgeOlm: Boolean = false,
        collectDebugReport: Boolean = false,
    ): RoomDecryptRetrySummary {
        val session = currentSession ?: return RoomDecryptRetrySummary(
            decryptedCount = 0,
            remainingLockedCount = 0,
            needsRecoveryKey = false,
            diagnosticSummary = "Chưa đăng nhập.",
            debugReport = if (collectDebugReport) "=== LoChat E2EE Debug Report ===\nerror=no_active_session\n" else "",
        )

        val initialLockedCount = stateMutex.withLock {
            roomStates[roomId]?.events?.values?.count { it.content is MessageContent.EncryptedLocked } ?: 0
        }

        withContext(Dispatchers.IO) {
            ensureBackupPublicKeyLoaded(session)
            ensureBackupPrivateKeyLoadedLightweight(session)
            if (cachedBackupPrivateKey32 != null && initialLockedCount > 0) {
                val roomImported = tryFetchRoomSessionsFromOnlineBackup(session, roomId)
                if (roomImported > 0) {
                    sessionStore.saveMegolmCache(cryptoEngine.exportAllSessionKeys())
                }
            }
        }

        redecryptBufferedMessages(session)

        val remainingLocked = stateMutex.withLock {
            val rState = roomStates[roomId] ?: return@withLock emptyList()
            val out = ArrayList<Pair<String, MessageContent.EncryptedLocked>>()
            rState.events.values.forEach { m ->
                val locked = m.content as? MessageContent.EncryptedLocked ?: return@forEach
                out.add(m.senderId to locked)
            }
            out
        }

        val remainingLockedCount = remainingLocked.size
        val decryptedCount = (initialLockedCount - remainingLockedCount).coerceAtLeast(0)
        if (remainingLockedCount == 0) {
            val summaryText = if (decryptedCount > 0) {
                "Đã giải mã $decryptedCount tin nhắn."
            } else {
                "Tất cả tin nhắn trong phòng đã được giải mã."
            }
            val report = if (collectDebugReport) {
                buildRoomE2eeDebugReport(
                    session = session,
                    roomId = roomId,
                    initialLockedCount = initialLockedCount,
                    decryptedCount = decryptedCount,
                    remainingLockedCount = 0,
                    lockedRefs = emptyList(),
                    needsRecoveryKey = false,
                    syncKeyReqResults = emptyList(),
                    summaryText = summaryText,
                )
            } else {
                ""
            }
            return RoomDecryptRetrySummary(
                decryptedCount = decryptedCount,
                remainingLockedCount = 0,
                needsRecoveryKey = false,
                diagnosticSummary = summaryText,
                debugReport = report,
            )
        }

        val lockedRefs = remainingLocked.mapNotNull { (senderId, locked) ->
            if (locked.algorithm == "m.megolm.v1.aes-sha2" && locked.sessionId.isNotBlank()) {
                MissingMegolmRef(
                    roomId = roomId,
                    sessionId = locked.sessionId,
                    senderKey = locked.senderKey,
                    senderUserId = senderId,
                    requiredIndex = cryptoEngine.extractMegolmMessageIndex(locked.ciphertext),
                )
            } else {
                null
            }
        }.distinctBy { "${it.roomId}|${it.sessionId}" }

        if (forceUnwedgeOlm) {
            lockedRefs
                .map { it.senderUserId to it.senderKey }
                .distinct()
                .filter { (senderUid, senderKey) ->
                    failedOlmPeers.contains("$senderUid|$senderKey") ||
                        cryptoEngine.olmSessionCountForPeer(senderKey) == 0
                }
                .forEach { (senderUid, senderKey) ->
                    scheduleWedgedOlmRecovery(session, senderUid, senderKey, bypassCooldown = true)
                }
        }
        val syncKeyReqResults = ArrayList<String>()
        if (collectDebugReport) {
            withContext(Dispatchers.IO) {
                lockedRefs.take(8).forEach { ref ->
                    roomKeyRequestCooldownMs.remove("${ref.roomId}|${ref.sessionId}")
                    val code = sendRoomKeyRequest(
                        session = session,
                        roomId = ref.roomId,
                        sessionId = ref.sessionId,
                        senderKey = ref.senderKey,
                        peerUserId = ref.senderUserId,
                        force = true,
                    )
                    syncKeyReqResults.add("sid=${ref.sessionId.take(10)} peer=${ref.senderUserId} http=$code")
                }
            }
        } else {
            lockedRefs.forEach { ref ->
                if (forceUnwedgeOlm) {
                    roomKeyRequestCooldownMs.remove("${ref.roomId}|${ref.sessionId}")
                }
                scheduleMissingMegolmFetch(session, ref, forceImmediate = forceUnwedgeOlm)
            }
        }

        val needsRecoveryKey = cachedBackupPrivateKey32 == null && !cachedBackupVersion.isNullOrBlank()
        var firstWithheldReason: String? = null
        var hasIndexTooHigh = false
        var hasCryptoCorruption = false
        var unrecoverableCount = 0

        stateMutex.withLock {
            val rState = roomStates[roomId] ?: return@withLock
            val updates = ArrayList<Pair<String, TimelineMessage>>()
            rState.events.forEach { (evId, m) ->
                val locked = m.content as? MessageContent.EncryptedLocked ?: return@forEach
                val withheld = withheldKeyReasons["$roomId|${locked.sessionId}"]
                if (withheld != null && firstWithheldReason == null) {
                    firstWithheldReason = withheld
                }
                val diag = if (locked.algorithm == "m.megolm.v1.aes-sha2" && locked.sessionId.isNotBlank()) {
                    cryptoEngine.diagnoseMegolmDecryptFailure(roomId, locked.sessionId, locked.ciphertext)
                } else {
                    "unsupported_algorithm"
                }
                if (diag.startsWith("ratchet_index_too_high:")) hasIndexTooHigh = true
                if (diag == "bad_mac" || diag == "bad_signature" || diag == "malformed_ciphertext") {
                    hasCryptoCorruption = true
                }
                val isUnrecoverable = isMessageUnrecoverableHistory(
                    roomId = roomId,
                    sessionId = locked.sessionId,
                    algorithm = locked.algorithm,
                    messageTimestampMs = m.timestamp,
                )
                if (isUnrecoverable) unrecoverableCount++
                val baseHint = computeLockedFailureHint(roomId, locked.sessionId, locked.ciphertext, locked.algorithm)
                val hint = when {
                    baseHint != null -> baseHint
                    isUnrecoverable -> "Khóa tin cũ không có trên bản sao lưu máy chủ"
                    !needsRecoveryKey -> "Chưa nhận được khóa từ thiết bị gửi hoặc bản sao lưu"
                    else -> null
                }
                if (hint != locked.failureHint || isUnrecoverable != locked.isUnrecoverableHistory) {
                    updates.add(
                        evId to m.copy(
                            content = locked.copy(
                                failureHint = hint,
                                isUnrecoverableHistory = isUnrecoverable,
                            )
                        )
                    )
                }
            }
            if (updates.isNotEmpty()) {
                updates.forEach { (evId, updated) -> rState.events[evId] = updated }
                publishSnapshotsLocked(session.userId, dirtyRoomIds = setOf(roomId))
            }
        }

        val allUnrecoverable = remainingLockedCount > 0 && unrecoverableCount == remainingLockedCount
        val summaryText = when {
            needsRecoveryKey ->
                "Thiếu khóa khôi phục E2EE (Recovery Key) để tải $remainingLockedCount tin từ bản sao lưu máy chủ."
            firstWithheldReason != null ->
                "Còn $remainingLockedCount tin chưa giải mã: $firstWithheldReason"
            hasIndexTooHigh ->
                "Còn $remainingLockedCount tin cũ hơn thời điểm nhận khóa phòng (đang yêu cầu lại khóa)."
            hasCryptoCorruption ->
                "Còn $remainingLockedCount tin lỗi chữ ký hoặc mã xác thực giải mã."
            allUnrecoverable ->
                "$remainingLockedCount tin nhắn cũ thiếu khóa trên bản sao lưu máy chủ (chỉ phục hồi được nếu thiết bị khác của bạn vẫn đang giữ khóa)."
            else ->
                "Đang yêu cầu lại khóa cho $remainingLockedCount tin (nếu thiết bị gửi offline hoặc khóa chưa sao lưu trước khi đăng xuất, tin cũ sẽ không thể khôi phục)."
        }

        val debugReport = if (collectDebugReport) {
            buildRoomE2eeDebugReport(
                session = session,
                roomId = roomId,
                initialLockedCount = initialLockedCount,
                decryptedCount = decryptedCount,
                remainingLockedCount = remainingLockedCount,
                lockedRefs = lockedRefs,
                needsRecoveryKey = needsRecoveryKey,
                syncKeyReqResults = syncKeyReqResults,
                summaryText = summaryText,
            )
        } else {
            ""
        }

        return RoomDecryptRetrySummary(
            decryptedCount = decryptedCount,
            remainingLockedCount = remainingLockedCount,
            needsRecoveryKey = needsRecoveryKey,
            diagnosticSummary = summaryText,
            debugReport = debugReport,
        )
    }

    private suspend fun buildRoomE2eeDebugReport(
        session: UserSession,
        roomId: String,
        initialLockedCount: Int,
        decryptedCount: Int,
        remainingLockedCount: Int,
        lockedRefs: List<MissingMegolmRef>,
        needsRecoveryKey: Boolean,
        syncKeyReqResults: List<String>,
        summaryText: String,
    ): String = withContext(Dispatchers.IO) {
        val hasSavedRecoveryKey = !sessionStore.loadRecoveryKey().isNullOrBlank()
        val (roomEncrypted, membersCount, lockedSamples) = stateMutex.withLock {
            val rState = roomStates[roomId]
            val items = rState?.events?.values?.filter { it.content is MessageContent.EncryptedLocked }
                ?.take(20)
                ?.map { m ->
                    val locked = m.content as MessageContent.EncryptedLocked
                    val reqIdx = cryptoEngine.extractMegolmMessageIndex(locked.ciphertext)
                    val localIdx = cryptoEngine.megolmInitialIndex(roomId, locked.sessionId)
                    val diag = if (locked.algorithm == "m.megolm.v1.aes-sha2" && locked.sessionId.isNotBlank()) {
                        cryptoEngine.diagnoseMegolmDecryptFailure(roomId, locked.sessionId, locked.ciphertext)
                    } else {
                        "unsupported"
                    }
                    val olmCnt = cryptoEngine.olmSessionCountForPeer(locked.senderKey)
                    val withheld = withheldKeyReasons["$roomId|${locked.sessionId}"]
                    buildString {
                        append("ev=").append(m.eventId.take(18))
                        append(" ts=").append(SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(m.timestamp)))
                        append(" sender=").append(m.senderId)
                        append(" sid=").append(locked.sessionId)
                        append(" sk=").append(locked.senderKey.take(14))
                        append(" cipherLen=").append(locked.ciphertext.length)
                        append(" reqIdx=").append(reqIdx)
                        append(" localIdx=").append(localIdx)
                        append(" olmWithSk=").append(olmCnt)
                        append(" diag=").append(diag)
                        if (!withheld.isNullOrBlank()) append(" withheld=").append(withheld)
                    }
                }.orEmpty()
            Triple(rState?.isEncrypted ?: false, rState?.members?.size ?: 0, items)
        }

        val base = session.homeserverUrl.removeSuffix("/")
        val backupPriv = cachedBackupPrivateKey32
        var probeVersion = cachedBackupVersion
        val backupVersionProbe = runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/room_keys/version", session).get().build()
            httpClient.newCall(req).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    "http=${resp.code} body=${rawBody.take(120)}"
                } else {
                    val obj = json.parseToJsonElement(rawBody).jsonObject
                    val ver = obj["version"]?.jsonPrimitive?.content
                    if (!ver.isNullOrBlank()) probeVersion = ver
                    val alg = obj["algorithm"]?.jsonPrimitive?.content
                    val cnt = obj["count"]?.jsonPrimitive?.intOrNull
                    val etag = obj["etag"]?.jsonPrimitive?.content
                    val pub = obj["auth_data"]?.jsonObject?.get("public_key")?.jsonPrimitive?.content
                    "http=${resp.code} ver=$ver alg=$alg count=$cnt etag=$etag pub=${pub?.take(12)}"
                }
            }
        }.getOrElse { "err=${it.message}" }

        val roomBackupProbe = if (!probeVersion.isNullOrBlank()) {
            runCatching {
                val url = "$base/_matrix/client/v3/room_keys/keys/${urlEncode(roomId)}?version=${urlEncode(probeVersion!!)}"
                val req = authorizedRequest(url, session).get().build()
                httpClient.newCall(req).execute().use { resp ->
                    val rawBody = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        "http=${resp.code} body=${rawBody.take(120)}"
                    } else {
                        val obj = json.parseToJsonElement(rawBody).jsonObject
                        val sessionsObj = obj["sessions"]?.jsonObject
                            ?: obj["rooms"]?.jsonObject?.get(roomId)?.jsonObject?.get("sessions")?.jsonObject
                        val totalInRoom = sessionsObj?.size ?: 0
                        var decOk = 0
                        var decFail = 0
                        if (backupPriv != null && sessionsObj != null) {
                            sessionsObj.values.forEach { elem ->
                                val sd = elem.jsonObject["session_data"]?.jsonObject
                                val keyB64 = sd?.let { cryptoEngine.decryptOnlineBackupSession(backupPriv, it) }
                                if (!keyB64.isNullOrBlank()) decOk++ else decFail++
                            }
                        }
                        "http=${resp.code} sessionsInRoom=$totalInRoom backupPrivLoaded=${backupPriv != null} decOk=$decOk decFail=$decFail"
                    }
                }
            }.getOrElse { "err=${it.message}" }
        } else {
            "skipped(no_backup_version)"
        }

        val singleSessionProbes = if (!probeVersion.isNullOrBlank()) {
            lockedRefs.take(5).map { ref ->
                runCatching {
                    val url =
                        "$base/_matrix/client/v3/room_keys/keys/${urlEncode(roomId)}/${urlEncode(ref.sessionId)}?version=${urlEncode(probeVersion!!)}"
                    val req = authorizedRequest(url, session).get().build()
                    httpClient.newCall(req).execute().use { resp ->
                        val rawBody = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            "sid=${ref.sessionId.take(10)} http=${resp.code}"
                        } else {
                            val obj = json.parseToJsonElement(rawBody).jsonObject
                            val firstIdx = obj["first_message_index"]?.jsonPrimitive?.intOrNull
                            val sd = obj["session_data"]?.jsonObject
                            val decOk = if (backupPriv != null && sd != null) {
                                !cryptoEngine.decryptOnlineBackupSession(backupPriv, sd).isNullOrBlank()
                            } else {
                                null
                            }
                            "sid=${ref.sessionId.take(10)} http=${resp.code} firstIdx=$firstIdx hasData=${sd != null} decOk=$decOk"
                        }
                    }
                }.getOrElse { "sid=${ref.sessionId.take(10)} err=${it.message}" }
            }
        } else {
            emptyList()
        }

        val ownDeviceList = queryRoomMemberDevices(base, session, setOf(session.userId))
        val ownDevicesSummary = if (ownDeviceList.isEmpty()) {
            "none"
        } else {
            ownDeviceList.joinToString(", ") { dev ->
                if (dev.deviceId == session.deviceId) "${dev.deviceId}(THIS)" else dev.deviceId
            }
        }

        val senderDeviceProbes = lockedRefs
            .groupBy { it.senderUserId }
            .entries
            .take(5)
            .map { (senderUid, refs) ->
                val devList = queryRoomMemberDevices(base, session, setOf(senderUid))
                val curveSet = devList.map { it.curve25519PubB64 }.toSet()
                val skChecks = refs.map { r ->
                    "${r.senderKey.take(10)}:${if (curveSet.contains(r.senderKey)) "ACTIVE" else "NOT_IN_DEVICES"}"
                }.distinct().joinToString(",")
                "$senderUid devices=${devList.size} senderKeys=[$skChecks]"
            }

        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
        val deviceInfo = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (SDK ${android.os.Build.VERSION.SDK_INT})"

        buildString {
            appendLine("=== LoChat E2EE Debug Report ===")
            appendLine("time: $nowStr")
            appendLine("device: $deviceInfo")
            appendLine("user: ${session.userId} | devId=${session.deviceId} | hs=$base")
            appendLine("room: $roomId | encrypted=$roomEncrypted | members=$membersCount")
            appendLine("counts: initialLocked=$initialLockedCount decrypted=$decryptedCount remaining=$remainingLockedCount needsRecoveryKey=$needsRecoveryKey")
            appendLine("summary: $summaryText")
            appendLine("e2eeStatus: ${_e2eeStatus.value}")
            appendLine()
            appendLine("--- Crypto Engine ---")
            appendLine(cryptoEngine.buildCryptoDebugSnapshot(roomId))
            appendLine("failedOlmPeers=${failedOlmPeers.size}")
            appendLine()
            appendLine("--- Key Backup Probe ---")
            appendLine("hasSavedRecoveryKey=$hasSavedRecoveryKey, backupPrivLoaded=${backupPriv != null}, cachedVer=$cachedBackupVersion, hasPubKey=${!cachedBackupPublicKeyB64.isNullOrBlank()}")
            appendLine("versionProbe: $backupVersionProbe")
            appendLine("roomBackupProbe: $roomBackupProbe")
            singleSessionProbes.forEach { appendLine("sessionProbe: $it") }
            appendLine()
            appendLine("--- Own & Sender Devices / Key Requests ---")
            appendLine("ownDevices(${ownDeviceList.size}): $ownDevicesSummary")
            if (senderDeviceProbes.isEmpty()) {
                appendLine("senderDevices: none")
            } else {
                senderDeviceProbes.forEach { appendLine(it) }
            }
            if (syncKeyReqResults.isEmpty()) {
                appendLine("keyReqOut: none")
            } else {
                syncKeyReqResults.forEach { appendLine("keyReqOut: $it") }
            }
            appendLine()
            appendLine("--- Locked Messages (${lockedSamples.size}/$remainingLockedCount) ---")
            lockedSamples.forEach { appendLine(it) }
            appendLine()
            appendLine("--- Recent E2EE Events ---")
            val logs = snapshotE2eeDebugEvents(40)
            if (logs.isEmpty()) {
                appendLine("(empty)")
            } else {
                logs.forEach { appendLine(it) }
            }
        }.trimEnd()
    }

    private fun retryLockedMessagesAcrossAllRooms(session: UserSession) {
        engineScope.launch(Dispatchers.IO) {
            redecryptBufferedMessages(session)
            val allRefs = stateMutex.withLock {
                roomStates.values.flatMap { r ->
                    r.events.values.mapNotNull { m ->
                        val locked = m.content as? MessageContent.EncryptedLocked ?: return@mapNotNull null
                        if (locked.algorithm == "m.megolm.v1.aes-sha2" && locked.sessionId.isNotBlank()) {
                            MissingMegolmRef(
                                roomId = r.roomId,
                                sessionId = locked.sessionId,
                                senderKey = locked.senderKey,
                                senderUserId = m.senderId,
                                requiredIndex = cryptoEngine.extractMegolmMessageIndex(locked.ciphertext),
                            )
                        } else {
                            null
                        }
                    }
                }.distinctBy { "${it.roomId}|${it.sessionId}" }
            }
            allRefs.forEach { ref -> scheduleMissingMegolmFetch(session, ref) }
        }
    }

    private fun fetchAccountDataJson(
        base: String,
        encodedUser: String,
        eventType: String,
        session: UserSession,
    ): JsonObject? {
        val url = "$base/_matrix/client/v3/user/$encodedUser/account_data/${urlEncode(eventType)}"
        val req = authorizedRequest(url, session).get().build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            }
        }.getOrNull()
    }

    suspend fun logoutRemoteAndClear() {
        val session = currentSession
        if (session != null) {
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(4_000L) {
                    runCatching { flushPendingOnlineKeyBackup(session) }
                }
                runCatching {
                    val url = "${session.homeserverUrl.removeSuffix("/")}/_matrix/client/v3/logout"
                    val req = authorizedRequest(url, session)
                        .post("{}".toRequestBody(jsonMediaType))
                        .build()
                    httpClient.newCall(req).execute().close()
                }
            }
        }
        stopSync()
        sessionStore.clearAll()
    }

    private fun authorizedRequest(url: String, session: UserSession): Request.Builder {
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${session.accessToken}")
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    // --- Matrix VoIP (1:1 WebRTC + TURN + Group Jitsi) & Native Member Info (`mx_UserInfo`) ---

    private val pendingIceMutex = Mutex()
    private val pendingIceByCallId = HashMap<String, MutableList<IceCandidateWire>>()
    private val readyForIceCalls = HashSet<String>()
    private var iceFlushJob: kotlinx.coroutines.Job? = null

    private fun extractRemoteVideoMuted(content: JsonObject): Boolean? {
        val metaObj = (content["sdp_stream_metadata"] as? JsonObject)
            ?: (content["org.matrix.msc3077.sdp_stream_metadata"] as? JsonObject)
            ?: return null
        var sawUserMedia = false
        var allUserMediaVideoMuted = true
        metaObj.values.forEach { entry ->
            val o = entry as? JsonObject ?: return@forEach
            val purpose = o["purpose"]?.jsonPrimitive?.content ?: "m.usermedia"
            if (purpose == "m.usermedia" || purpose == "m.screenshare") {
                sawUserMedia = true
                val vm = o["video_muted"]?.jsonPrimitive?.booleanOrNull ?: false
                if (!vm) allUserMediaVideoMuted = false
            }
        }
        return if (sawUserMedia) allUserMediaVideoMuted else null
    }

    private fun buildSdpStreamMetadataJson(
        streamId: String,
        audioMuted: Boolean = false,
        videoMuted: Boolean = false,
    ): JsonObject = buildJsonObject {
        val effectiveId = streamId.trim().ifBlank { "lochat_usermedia" }
        put(
            effectiveId,
            buildJsonObject {
                put("purpose", JsonPrimitive("m.usermedia"))
                put("audio_muted", JsonPrimitive(audioMuted))
                put("video_muted", JsonPrimitive(videoMuted))
            }
        )
    }

    private fun handleCallEventLocked(
        rState: MutableRoomState,
        eventId: String,
        sender: String,
        ts: Long,
        unsignedAgeMs: Long?,
        callEventType: String,
        content: JsonObject,
        session: UserSession,
        appendAtEnd: Boolean,
        isLiveIncremental: Boolean,
        targetMapOverride: MutableMap<String, TimelineMessage>? = null,
    ) {
        val callId = content["call_id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return
        val partyId = content["party_id"]?.jsonPrimitive?.content
        val eventsMap = targetMapOverride ?: rState.events

        when (callEventType) {
            "m.call.invite" -> {
                val offerObj = content["offer"]?.jsonObject
                val sdp = offerObj?.get("sdp")?.jsonPrimitive?.content.orEmpty()
                val lifetimeMs = content["lifetime"]?.jsonPrimitive?.longOrNull ?: 60_000L
                val remoteVidMuted = extractRemoteVideoMuted(content)
                val hasVideoMline = sdp.contains("m=video") && !sdp.contains("m=video 0")
                val isVideo = hasVideoMline && remoteVidMuted != true
                val ageMs = unsignedAgeMs ?: (System.currentTimeMillis() - ts).coerceAtLeast(0L)
                val expired = ageMs > lifetimeMs

                rState.callInviteEventByCallId[callId] = eventId
                val initialOutcome = if (expired) CallHistoryOutcome.MISSED else CallHistoryOutcome.RINGING
                val (senderName, senderAvatar) = resolveMemberDisplay(rState, sender)
                val callMsg = TimelineMessage(
                    eventId = eventId,
                    roomId = rState.roomId,
                    senderId = sender,
                    senderName = senderName,
                    senderAvatarMxc = senderAvatar,
                    timestamp = ts,
                    content = MessageContent.CallEvent(
                        callId = callId,
                        isVideo = isVideo,
                        outcome = initialOutcome,
                    ),
                    isOutgoing = sender == session.userId,
                )
                if (targetMapOverride != null) {
                    targetMapOverride[eventId] = callMsg
                } else {
                    insertMessage(rState, callMsg, appendAtEnd)
                }

                if (isLiveIncremental && !expired && sender != session.userId && !_ignoredUsers.value.contains(sender)) {
                    val existingCall = _activeCall.value
                    if (existingCall == null || existingCall.state == CallLifecycleState.ENDED) {
                        val (roomName, roomAv, _) = computeRoomNameAndAvatar(rState, session.userId)
                        val incomingSession = ActiveCallSession(
                            callId = callId,
                            roomId = rState.roomId,
                            roomName = roomName,
                            peerUserId = sender,
                            peerName = senderName,
                            peerAvatarMxc = senderAvatar.ifBlank { roomAv },
                            direction = CallDirection.INCOMING,
                            isVideo = isVideo,
                            isGroupJitsi = false,
                            state = CallLifecycleState.INCOMING_RINGING,
                            partyId = session.deviceId,
                            remotePartyId = partyId,
                            remoteOfferSdp = sdp,
                            remoteVideoMuted = remoteVidMuted ?: !isVideo,
                            startedAtMs = System.currentTimeMillis(),
                        )
                        _activeCall.value = incomingSession
                        engineScope.launch {
                            val turns = fetchTurnServers()
                            val cur = _activeCall.value
                            if (cur != null && cur.callId == callId) {
                                _activeCall.value = cur.copy(turnServers = turns)
                            }
                        }
                        // Ringing timeout watchdog so unanswered incoming calls stop ringing cleanly after lifetimeMs
                        engineScope.launch {
                            delay(lifetimeMs.coerceIn(25_000L, 90_000L))
                            var missedPeer: String? = null
                            stateMutex.withLock {
                                val cur = _activeCall.value
                                if (cur != null && cur.callId == callId && cur.state == CallLifecycleState.INCOMING_RINGING) {
                                    _activeCall.value = cur.copy(
                                        state = CallLifecycleState.ENDED,
                                        endReason = "Cuộc gọi nhỡ",
                                    )
                                    missedPeer = cur.peerName
                                    val invId = rState.callInviteEventByCallId[callId]
                                    if (invId != null) {
                                        rState.events[invId]?.let { prev ->
                                            val prevCall = prev.content as? MessageContent.CallEvent
                                            if (prevCall != null && prevCall.outcome == CallHistoryOutcome.RINGING) {
                                                rState.events[invId] = prev.copy(
                                                    content = prevCall.copy(outcome = CallHistoryOutcome.MISSED)
                                                )
                                                publishSnapshotsLocked(session.userId)
                                            }
                                        }
                                    }
                                }
                            }
                            missedPeer?.let { pName ->
                                onMissedCallAlert?.invoke(pName, rState.roomId, isVideo, System.currentTimeMillis())
                            }
                        }
                    }
                }
            }

            "m.call.candidates" -> {
                if (sender == session.userId && partyId == session.deviceId) return
                val cur = _activeCall.value ?: return
                if (cur.callId != callId) return
                val cands = content["candidates"]?.jsonArray?.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    val candStr = o["candidate"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    IceCandidateWire(
                        candidate = candStr,
                        sdpMid = o["sdpMid"]?.jsonPrimitive?.content,
                        sdpMLineIndex = o["sdpMLineIndex"]?.jsonPrimitive?.intOrNull ?: 0,
                    )
                }.orEmpty()
                if (cands.isNotEmpty()) {
                    _activeCall.value = cur.copy(
                        remotePartyId = cur.remotePartyId ?: partyId,
                        remoteCandidates = (cur.remoteCandidates + cands).distinctBy { it.candidate },
                    )
                }
            }

            "m.call.answer" -> {
                rState.callAnsweredAtByCallId[callId] = ts
                val invEvId = rState.callInviteEventByCallId[callId]
                if (invEvId != null) {
                    eventsMap[invEvId]?.let { prev ->
                        val prevCall = prev.content as? MessageContent.CallEvent
                        if (prevCall != null) {
                            eventsMap[invEvId] = prev.copy(
                                content = prevCall.copy(outcome = CallHistoryOutcome.COMPLETED)
                            )
                        }
                    }
                }

                val cur = _activeCall.value ?: return
                if (cur.callId == callId) {
                    if (sender == session.userId && partyId != session.deviceId && cur.direction == CallDirection.INCOMING) {
                        _activeCall.value = cur.copy(
                            state = CallLifecycleState.ENDED,
                            endReason = "Đã trả lời trên thiết bị khác",
                        )
                    } else if (sender != session.userId && cur.direction == CallDirection.OUTGOING) {
                        val answerSdp = content["answer"]?.jsonObject?.get("sdp")?.jsonPrimitive?.content
                        val remoteVidMuted = extractRemoteVideoMuted(content)
                        if (!answerSdp.isNullOrBlank()) {
                            _activeCall.value = cur.copy(
                                state = if (cur.state == CallLifecycleState.CONNECTED) {
                                    CallLifecycleState.CONNECTED
                                } else {
                                    CallLifecycleState.CONNECTING
                                },
                                remotePartyId = partyId,
                                remoteAnswerSdp = answerSdp,
                                answerRevision = cur.answerRevision + 1,
                                remoteVideoMuted = remoteVidMuted ?: cur.remoteVideoMuted,
                            )
                            if (!partyId.isNullOrBlank()) {
                                engineScope.launch {
                                    sendSelectAnswerEvent(rState.roomId, callId, session.deviceId, partyId)
                                }
                            }
                        }
                    }
                }
            }

            "m.call.negotiate" -> {
                if (sender == session.userId && partyId == session.deviceId) return
                val cur = _activeCall.value ?: return
                if (cur.callId != callId || sender == session.userId) return
                val descObj = content["description"]?.jsonObject ?: return
                val descType = descObj["type"]?.jsonPrimitive?.content?.lowercase().orEmpty()
                val descSdp = descObj["sdp"]?.jsonPrimitive?.content.orEmpty()
                if (descSdp.isBlank()) return
                val remoteVidMuted = extractRemoteVideoMuted(content)
                val hasVideoMline = descSdp.contains("m=video") && !descSdp.contains("m=video 0")
                when (descType) {
                    "offer" -> {
                        _activeCall.value = cur.copy(
                            isVideo = cur.isVideo || (hasVideoMline && remoteVidMuted != true),
                            remoteVideoMuted = remoteVidMuted ?: cur.remoteVideoMuted,
                            remoteNegotiateOfferSdp = descSdp,
                            negotiateOfferRevision = cur.negotiateOfferRevision + 1,
                        )
                    }
                    "answer" -> {
                        _activeCall.value = cur.copy(
                            remoteVideoMuted = remoteVidMuted ?: cur.remoteVideoMuted,
                            remoteAnswerSdp = descSdp,
                            answerRevision = cur.answerRevision + 1,
                        )
                    }
                }
            }

            "m.call.sdp_stream_metadata_changed",
            "org.matrix.call.sdp_stream_metadata_changed", -> {
                if (sender == session.userId) return
                val cur = _activeCall.value ?: return
                if (cur.callId != callId) return
                val remoteVidMuted = extractRemoteVideoMuted(content) ?: return
                _activeCall.value = cur.copy(
                    isVideo = cur.isVideo || !remoteVidMuted,
                    remoteVideoMuted = remoteVidMuted,
                )
            }

            "m.call.select_answer" -> {
                val cur = _activeCall.value ?: return
                if (cur.callId != callId || cur.direction != CallDirection.INCOMING) return
                val selectedParty = content["selected_party_id"]?.jsonPrimitive?.content
                if (!selectedParty.isNullOrBlank() && selectedParty != session.deviceId) {
                    _activeCall.value = cur.copy(
                        state = CallLifecycleState.ENDED,
                        endReason = "Đã kết nối trên thiết bị khác",
                    )
                }
            }

            "m.call.reject", "m.call.hangup" -> {
                val reason = content["reason"]?.jsonPrimitive?.content.orEmpty()
                val invEvId = rState.callInviteEventByCallId[callId]
                val answeredAt = rState.callAnsweredAtByCallId[callId]
                if (invEvId != null) {
                    eventsMap[invEvId]?.let { prev ->
                        val prevCall = prev.content as? MessageContent.CallEvent
                        if (prevCall != null) {
                            val durSec = if (answeredAt != null && ts >= answeredAt) {
                                ((ts - answeredAt) / 1000L).toInt().coerceAtLeast(1)
                            } else {
                                0
                            }
                            val finalOutcome = when {
                                answeredAt != null -> CallHistoryOutcome.COMPLETED
                                callEventType == "m.call.reject" || reason.contains("reject", true) ->
                                    CallHistoryOutcome.DECLINED
                                else -> CallHistoryOutcome.MISSED
                            }
                            eventsMap[invEvId] = prev.copy(
                                content = prevCall.copy(outcome = finalOutcome, durationSeconds = durSec)
                            )
                        }
                    }
                }

                val cur = _activeCall.value
                if (cur != null && cur.callId == callId && !(sender == session.userId && partyId == session.deviceId)) {
                    val wasIncomingUnanswered = cur.direction == CallDirection.INCOMING &&
                        cur.state == CallLifecycleState.INCOMING_RINGING &&
                        callEventType == "m.call.hangup"
                    _activeCall.value = cur.copy(
                        state = CallLifecycleState.ENDED,
                        endReason = if (callEventType == "m.call.reject") "Người nhận bận hoặc từ chối" else "Cuộc gọi đã kết thúc",
                    )
                    if (wasIncomingUnanswered && isLiveIncremental) {
                        val peerLabel = cur.peerName
                        val isVid = cur.isVideo
                        engineScope.launch {
                            onMissedCallAlert?.invoke(peerLabel, rState.roomId, isVid, ts)
                        }
                    }
                }
            }
        }
    }

    suspend fun fetchTurnServers(): List<TurnServerConfig> = withContext(Dispatchers.IO) {
        val session = currentSession
        val fallbackStun = TurnServerConfig(
            urls = listOf("stun:turn.matrix.org:3478", "stun:stun.l.google.com:19302")
        )
        if (session == null) return@withContext listOf(fallbackStun)
        val base = session.homeserverUrl.removeSuffix("/")
        val fetched = runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/voip/turnServer", session).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val uris = obj["uris"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content.takeIf { s -> s.isNotBlank() } }
                    .orEmpty()
                if (uris.isEmpty()) return@use null
                TurnServerConfig(
                    urls = uris,
                    username = obj["username"]?.jsonPrimitive?.content.orEmpty(),
                    credential = obj["password"]?.jsonPrimitive?.content.orEmpty(),
                )
            }
        }.getOrNull()
        if (fetched != null) listOf(fetched, fallbackStun) else listOf(fallbackStun)
    }

    suspend fun startCall(roomId: String, isVideo: Boolean): Result<Unit> {
        val session = currentSession ?: return Result.failure(IllegalStateException("Chưa đăng nhập."))
        val turns = fetchTurnServers()
        val callId = "c_${UUID.randomUUID().toString().replace("-", "").take(20)}"

        val (isGroupCall, roomName, peerUid, peerName, peerAv, jitsiUrl) = stateMutex.withLock {
            val rState = roomStates[roomId] ?: return Result.failure(IllegalStateException("Không tìm thấy phòng."))
            val (rName, rAv, dmPartner) = computeRoomNameAndAvatar(rState, session.userId)
            val memberTotal = maxOf(rState.joinedMemberCount, rState.members.size)
            val isDirect1on1 = rState.isDirect || dmPartner != null || memberTotal <= 2
            if (!isDirect1on1) {
                val confId = rState.activeJitsiConferenceId ?: run {
                    val hash = UUID.nameUUIDFromBytes(roomId.toByteArray()).toString().replace("-", "").take(18)
                    "LoChatRoom$hash"
                }
                val domain = rState.activeJitsiDomain.ifBlank { "meet.element.io" }
                rState.activeJitsiConferenceId = confId
                val dispEncoded = urlEncode(session.displayName.ifBlank { session.customHandle.ifBlank { "Member" } })
                val url = "https://$domain/$confId#config.prejoinPageEnabled=false" +
                    "&config.startWithAudioMuted=false" +
                    "&config.startWithVideoMuted=${!isVideo}" +
                    "&userInfo.displayName=\"$dispEncoded\""
                Sextuple(true, rName, null, rName, rAv, url)
            } else {
                val partnerId = dmPartner ?: rState.members.keys.firstOrNull { it != session.userId }
                val (pName, pAv) = if (partnerId != null) resolveMemberDisplay(rState, partnerId) else (rName to rAv)
                Sextuple(false, rName, partnerId, pName, pAv.ifBlank { rAv }, null)
            }
        }

        _activeCall.value = ActiveCallSession(
            callId = callId,
            roomId = roomId,
            roomName = roomName,
            peerUserId = peerUid,
            peerName = peerName,
            peerAvatarMxc = peerAv,
            direction = CallDirection.OUTGOING,
            isVideo = isVideo,
            isGroupJitsi = isGroupCall,
            jitsiUrl = jitsiUrl,
            state = if (isGroupCall) CallLifecycleState.CONNECTED else CallLifecycleState.OUTGOING_RINGING,
            partyId = session.deviceId,
            turnServers = turns,
            startedAtMs = System.currentTimeMillis(),
            connectedAtMs = if (isGroupCall) System.currentTimeMillis() else null,
        )

        if (isGroupCall && jitsiUrl != null) {
            val kindLabel = if (isVideo) "Cuộc gọi Video nhóm" else "Cuộc gọi Thoại nhóm"
            val cleanConfUrl = jitsiUrl.substringBefore('#')
            engineScope.launch {
                sendTextMessage(roomId, "📹 $kindLabel đã bắt đầu — Bấm tham gia: $cleanConfUrl")
            }
        }
        return Result.success(Unit)
    }

    private data class Sextuple<A, B, C, D, E, F>(
        val a: A,
        val b: B,
        val c: C,
        val d: D,
        val e: E,
        val f: F,
    )

    suspend fun sendCallInviteOffer(
        callId: String,
        roomId: String,
        sdpOffer: String,
        streamId: String,
        isVideo: Boolean,
    ) {
        val session = currentSession ?: return
        val txnId = UUID.randomUUID().toString()
        val metadataJson = buildSdpStreamMetadataJson(streamId = streamId, audioMuted = false, videoMuted = !isVideo)
        val payload = buildJsonObject {
            put("call_id", JsonPrimitive(callId))
            put("party_id", JsonPrimitive(session.deviceId))
            put("version", JsonPrimitive("1"))
            put("lifetime", JsonPrimitive(60_000))
            put(
                "offer",
                buildJsonObject {
                    put("type", JsonPrimitive("offer"))
                    put("sdp", JsonPrimitive(sdpOffer))
                }
            )
            put(
                "capabilities",
                buildJsonObject {
                    put("m.call.transferee", JsonPrimitive(false))
                    put("m.call.dtmf", JsonPrimitive(false))
                }
            )
            put("sdp_stream_metadata", metadataJson)
            put("org.matrix.msc3077.sdp_stream_metadata", metadataJson)
        }
        val sentId = sendRoomEventAutoE2ee(session, roomId, "m.call.invite", payload, txnId)
        if (!sentId.isNullOrBlank()) {
            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    rState.callInviteEventByCallId[callId] = sentId
                    if (!rState.events.containsKey(sentId)) {
                        val (sName, sAv) = resolveMemberDisplay(rState, session.userId)
                        rState.events[sentId] = TimelineMessage(
                            eventId = sentId,
                            roomId = roomId,
                            senderId = session.userId,
                            senderName = sName,
                            senderAvatarMxc = sAv,
                            timestamp = System.currentTimeMillis(),
                            content = MessageContent.CallEvent(
                                callId = callId,
                                isVideo = isVideo,
                                outcome = CallHistoryOutcome.RINGING,
                            ),
                            isOutgoing = true,
                        )
                        publishSnapshotsLocked(session.userId)
                    }
                }
            }
        }
        markCallReadyForTrickleIceAndFlush(callId, roomId)
    }

    suspend fun acceptIncomingCall(withVideo: Boolean) {
        val cur = _activeCall.value ?: return
        val turns = if (cur.turnServers.isEmpty()) fetchTurnServers() else cur.turnServers
        _activeCall.value = cur.copy(
            isVideo = withVideo,
            turnServers = turns,
            state = CallLifecycleState.CONNECTING,
        )
    }

    suspend fun sendCallAnswerSdp(
        callId: String,
        roomId: String,
        sdpAnswer: String,
        streamId: String,
        isVideo: Boolean,
    ) {
        val session = currentSession ?: return
        val metadataJson = buildSdpStreamMetadataJson(streamId = streamId, audioMuted = false, videoMuted = !isVideo)
        val payload = buildJsonObject {
            put("call_id", JsonPrimitive(callId))
            put("party_id", JsonPrimitive(session.deviceId))
            put("version", JsonPrimitive("1"))
            put(
                "answer",
                buildJsonObject {
                    put("type", JsonPrimitive("answer"))
                    put("sdp", JsonPrimitive(sdpAnswer))
                }
            )
            put(
                "capabilities",
                buildJsonObject {
                    put("m.call.transferee", JsonPrimitive(false))
                    put("m.call.dtmf", JsonPrimitive(false))
                }
            )
            put("sdp_stream_metadata", metadataJson)
            put("org.matrix.msc3077.sdp_stream_metadata", metadataJson)
        }
        sendRoomEventAutoE2ee(session, roomId, "m.call.answer", payload, UUID.randomUUID().toString())
        stateMutex.withLock {
            roomStates[roomId]?.callAnsweredAtByCallId?.put(callId, System.currentTimeMillis())
        }
        markCallReadyForTrickleIceAndFlush(callId, roomId)
    }

    suspend fun sendCallNegotiateAnswerSdp(
        callId: String,
        roomId: String,
        sdpAnswer: String,
        streamId: String,
        isVideo: Boolean,
    ) {
        val session = currentSession ?: return
        val metadataJson = buildSdpStreamMetadataJson(streamId = streamId, audioMuted = false, videoMuted = !isVideo)
        val payload = buildJsonObject {
            put("call_id", JsonPrimitive(callId))
            put("party_id", JsonPrimitive(session.deviceId))
            put("version", JsonPrimitive("1"))
            put("lifetime", JsonPrimitive(60_000))
            put(
                "description",
                buildJsonObject {
                    put("type", JsonPrimitive("answer"))
                    put("sdp", JsonPrimitive(sdpAnswer))
                }
            )
            put("sdp_stream_metadata", metadataJson)
            put("org.matrix.msc3077.sdp_stream_metadata", metadataJson)
        }
        sendRoomEventAutoE2ee(session, roomId, "m.call.negotiate", payload, UUID.randomUUID().toString())
    }

    suspend fun sendCallStreamMetadataUpdate(
        callId: String,
        roomId: String,
        streamId: String,
        audioMuted: Boolean,
        videoMuted: Boolean,
    ) {
        if (streamId.isBlank()) return
        val session = currentSession ?: return
        val metadataJson = buildSdpStreamMetadataJson(
            streamId = streamId,
            audioMuted = audioMuted,
            videoMuted = videoMuted,
        )
        val payload = buildJsonObject {
            put("call_id", JsonPrimitive(callId))
            put("party_id", JsonPrimitive(session.deviceId))
            put("version", JsonPrimitive("1"))
            put("sdp_stream_metadata", metadataJson)
            put("org.matrix.msc3077.sdp_stream_metadata", metadataJson)
        }
        sendRoomEventAutoE2ee(session, roomId, "m.call.sdp_stream_metadata_changed", payload, UUID.randomUUID().toString())
    }

    private suspend fun sendSelectAnswerEvent(
        roomId: String,
        callId: String,
        myPartyId: String,
        selectedPartyId: String,
    ) {
        val session = currentSession ?: return
        val payload = buildJsonObject {
            put("call_id", JsonPrimitive(callId))
            put("party_id", JsonPrimitive(myPartyId))
            put("selected_party_id", JsonPrimitive(selectedPartyId))
            put("version", JsonPrimitive("1"))
        }
        sendRoomEventAutoE2ee(session, roomId, "m.call.select_answer", payload, UUID.randomUUID().toString())
    }

    private suspend fun markCallReadyForTrickleIceAndFlush(callId: String, roomId: String) {
        pendingIceMutex.withLock {
            readyForIceCalls.add(callId)
        }
        flushQueuedLocalIce(callId, roomId)
    }

    private suspend fun flushQueuedLocalIce(callId: String, roomId: String) {
        val session = currentSession ?: return
        val batch = pendingIceMutex.withLock {
            if (!readyForIceCalls.contains(callId)) return
            val list = pendingIceByCallId[callId] ?: return
            if (list.isEmpty()) return
            val copy = list.distinctBy { it.candidate }
            list.clear()
            copy
        }
        if (batch.isEmpty()) return
        val payload = buildJsonObject {
            put("call_id", JsonPrimitive(callId))
            put("party_id", JsonPrimitive(session.deviceId))
            put("version", JsonPrimitive("1"))
            put(
                "candidates",
                buildJsonArray {
                    batch.forEach { c ->
                        add(
                            buildJsonObject {
                                put("candidate", JsonPrimitive(c.candidate))
                                if (!c.sdpMid.isNullOrBlank()) put("sdpMid", JsonPrimitive(c.sdpMid))
                                put("sdpMLineIndex", JsonPrimitive(c.sdpMLineIndex))
                            }
                        )
                    }
                }
            )
        }
        sendRoomEventAutoE2ee(session, roomId, "m.call.candidates", payload, UUID.randomUUID().toString())
    }

    suspend fun sendLocalIceCandidate(
        callId: String,
        roomId: String,
        candidate: String,
        sdpMid: String?,
        sdpMLineIndex: Int,
    ) {
        if (candidate.isBlank()) return
        val readyNow = pendingIceMutex.withLock {
            val list = pendingIceByCallId.getOrPut(callId) { ArrayList() }
            list.add(IceCandidateWire(candidate = candidate, sdpMid = sdpMid, sdpMLineIndex = sdpMLineIndex))
            readyForIceCalls.contains(callId)
        }
        if (!readyNow) return
        if (iceFlushJob?.isActive == true) return
        iceFlushJob = engineScope.launch {
            delay(250L)
            flushQueuedLocalIce(callId, roomId)
        }
    }

    fun markCallConnected(callId: String) {
        val cur = _activeCall.value ?: return
        if (cur.callId == callId && cur.state != CallLifecycleState.CONNECTED) {
            _activeCall.value = cur.copy(
                state = CallLifecycleState.CONNECTED,
                connectedAtMs = cur.connectedAtMs ?: System.currentTimeMillis(),
            )
        }
    }

    suspend fun endOrRejectCall(reason: String = "user_hangup") {
        val cur = _activeCall.value ?: return
        val session = currentSession
        val wasIncomingRinging = cur.direction == CallDirection.INCOMING && cur.state == CallLifecycleState.INCOMING_RINGING
        _activeCall.value = null
        pendingIceMutex.withLock {
            pendingIceByCallId.remove(cur.callId)
            readyForIceCalls.remove(cur.callId)
        }

        if (session != null && !cur.isGroupJitsi) {
            val evType = if (wasIncomingRinging) "m.call.reject" else "m.call.hangup"
            val payload = buildJsonObject {
                put("call_id", JsonPrimitive(cur.callId))
                put("party_id", JsonPrimitive(session.deviceId))
                put("version", JsonPrimitive("1"))
                if (!wasIncomingRinging) {
                    put("reason", JsonPrimitive(reason))
                }
            }
            withContext(Dispatchers.IO) {
                sendRoomEventAutoE2ee(session, cur.roomId, evType, payload, UUID.randomUUID().toString())
            }
            stateMutex.withLock {
                roomStates[cur.roomId]?.let { rState ->
                    val invEvId = rState.callInviteEventByCallId[cur.callId]
                    if (invEvId != null) {
                        rState.events[invEvId]?.let { prev ->
                            val pc = prev.content as? MessageContent.CallEvent
                            if (pc != null) {
                                val durSec = cur.connectedAtMs?.let {
                                    ((System.currentTimeMillis() - it) / 1000L).toInt().coerceAtLeast(1)
                                } ?: 0
                                val outcome = when {
                                    cur.connectedAtMs != null -> CallHistoryOutcome.COMPLETED
                                    wasIncomingRinging -> CallHistoryOutcome.DECLINED
                                    else -> CallHistoryOutcome.MISSED
                                }
                                rState.events[invEvId] = prev.copy(
                                    content = pc.copy(outcome = outcome, durationSeconds = durSec)
                                )
                                publishSnapshotsLocked(session.userId)
                            }
                        }
                    }
                }
            }
        }
    }

    fun dismissEndedCall() {
        if (_activeCall.value?.state == CallLifecycleState.ENDED) {
            _activeCall.value = null
        }
    }

    // --- Native Member Info (`mx_UserInfo`) Queries & Moderation ---

    fun getSharedRoomsWithUser(targetUserId: String): List<RoomSummary> {
        val myUid = currentSession?.userId ?: return emptyList()
        if (targetUserId == myUid) return emptyList()
        val matchedIds = HashSet<String>()
        roomStates.values.forEach { rState ->
            if (!rState.isSpace && !rState.isInvite && !rState.isDirect) {
                if (rState.members.containsKey(targetUserId) || rState.heroUserIds.contains(targetUserId)) {
                    matchedIds.add(rState.roomId)
                }
            }
        }
        return _rooms.value.filter { matchedIds.contains(it.roomId) }
    }

    suspend fun fetchUserDevicesSecurity(targetUserId: String): List<UserDeviceSecurityInfo> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext emptyList()
        val base = session.homeserverUrl.removeSuffix("/")
        val reqPayload = buildJsonObject {
            put("device_keys", buildJsonObject { put(targetUserId, buildJsonArray {}) })
        }
        runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/keys/query", session)
                .post(reqPayload.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val userDevs = root["device_keys"]?.jsonObject?.get(targetUserId)?.jsonObject
                    ?: return@use emptyList()
                val sskObj = root["self_signing_keys"]?.jsonObject?.get(targetUserId)?.jsonObject
                val mskObj = root["master_keys"]?.jsonObject?.get(targetUserId)?.jsonObject
                userDevs.map { (devId, devElem) ->
                    val dObj = devElem.jsonObject
                    val keysObj = dObj["keys"]?.jsonObject
                    val curve = keysObj?.get("curve25519:$devId")?.jsonPrimitive?.content.orEmpty()
                    val edRaw = keysObj?.get("ed25519:$devId")?.jsonPrimitive?.content.orEmpty()
                    val fingerprint = edRaw.chunked(4).take(8).joinToString(" ")
                    val dispName = dObj["unsigned"]?.jsonObject
                        ?.get("device_display_name")?.jsonPrimitive?.content
                        ?.takeIf { it.isNotBlank() } ?: devId
                    val isCrossSigned = cryptoEngine.verifyDeviceCrossSigningChain(
                        userId = targetUserId,
                        deviceId = devId,
                        deviceObj = dObj,
                        selfSigningKeyObj = sskObj,
                        masterKeyObj = mskObj,
                    )
                    UserDeviceSecurityInfo(
                        deviceId = devId,
                        displayName = dispName,
                        curve25519Key = curve,
                        ed25519Fingerprint = fingerprint,
                        isVerified = isCrossSigned,
                    )
                }.sortedByDescending { it.isVerified }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun setMemberPowerLevel(
        roomId: String,
        targetUserId: String,
        newPowerLevel: Int,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        val stateUrl = "$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/state/m.room.power_levels/"

        runCatching {
            val currentObj = httpClient.newCall(authorizedRequest(stateUrl, session).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) error("Không đọc được phân quyền phòng (HTTP ${resp.code}).")
                json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
            }
            val mutableRoot = LinkedHashMap<String, JsonElement>(currentObj)
            val prevUsers = (currentObj["users"] as? JsonObject) ?: JsonObject(emptyMap())
            val nextUsers = LinkedHashMap<String, JsonElement>(prevUsers)
            nextUsers[targetUserId] = JsonPrimitive(newPowerLevel)
            mutableRoot["users"] = JsonObject(nextUsers)

            val putReq = authorizedRequest(stateUrl, session)
                .put(JsonObject(mutableRoot).toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(putReq).execute().use { resp ->
                if (!resp.isSuccessful) error("Không đủ quyền thay đổi vai trò (HTTP ${resp.code}).")
            }

            stateMutex.withLock {
                roomStates[roomId]?.let { rState ->
                    rState.powerLevels[targetUserId] = newPowerLevel
                    rState.members[targetUserId]?.let { m ->
                        rState.members[targetUserId] = m.copy(powerLevel = newPowerLevel)
                    }
                    publishSnapshotsLocked(session.userId)
                }
            }
            Unit
        }
    }

    suspend fun banMemberFromRoom(
        roomId: String,
        targetUserId: String,
        reason: String = "",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        val body = buildJsonObject {
            put("user_id", JsonPrimitive(targetUserId))
            if (reason.isNotBlank()) put("reason", JsonPrimitive(reason.trim()))
        }
        runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/rooms/${urlEncode(roomId)}/ban", session)
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không đủ quyền cấm thành viên này (HTTP ${resp.code}).")
            }
            stateMutex.withLock {
                roomStates[roomId]?.let {
                    it.members.remove(targetUserId)
                    publishSnapshotsLocked(session.userId)
                }
            }
            Unit
        }
    }

    suspend fun setUserIgnored(targetUserId: String, ignore: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val session = currentSession ?: return@withContext Result.failure(IllegalStateException("Chưa đăng nhập."))
        val base = session.homeserverUrl.removeSuffix("/")
        val encUser = urlEncode(session.userId)
        val nextSet = _ignoredUsers.value.toMutableSet().apply {
            if (ignore) add(targetUserId) else remove(targetUserId)
        }
        val payload = buildJsonObject {
            put(
                "ignored_users",
                buildJsonObject {
                    nextSet.forEach { uid -> put(uid, buildJsonObject {}) }
                }
            )
        }
        runCatching {
            val req = authorizedRequest("$base/_matrix/client/v3/user/$encUser/account_data/m.ignored_user_list", session)
                .put(payload.toString().toRequestBody(jsonMediaType))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Không thể cập nhật danh sách chặn (HTTP ${resp.code}).")
            }
            _ignoredUsers.value = nextSet
            Unit
        }
    }
}
