package com.chguard.lochat.android.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * Official LoChat client platform profiles recognized by auth.lochat.com (module 71128).
 * Server policy checks account.platforms against: ["windows", "macos", "web", "ios", "ipados"].
 */
enum class PlatformProfile(
    val wireId: String,
    val shortLabel: String,
    val userAgent: String,
    val webOrigin: String?,
    val deviceDisplayName: String,
) {
    AUTO(
        wireId = "auto",
        shortLabel = "Tự động",
        userAgent = "",
        webOrigin = null,
        deviceDisplayName = "LoChat Desktop: Windows",
    ),
    WINDOWS(
        wireId = "windows",
        shortLabel = "Windows",
        userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) LoChat/1.12.167 Chrome/134.0.6998.205 Electron/35.7.5 Safari/537.36",
        webOrigin = "https://app.lochat.com",
        deviceDisplayName = "LoChat Desktop: Windows",
    ),
    IOS(
        wireId = "ios",
        shortLabel = "iOS",
        userAgent = "LoChat/1.12.167 (iPhone; iOS 18.3.2; Scale/3.00) CFNetwork/1568.300.101 Darwin/24.3.0",
        webOrigin = null,
        deviceDisplayName = "LoChat iOS",
    ),
    MACOS(
        wireId = "macos",
        shortLabel = "macOS",
        userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) LoChat/1.12.167 Chrome/134.0.6998.205 Electron/35.7.5 Safari/537.36",
        webOrigin = "https://app.lochat.com",
        deviceDisplayName = "LoChat Desktop: macOS",
    ),
    WEB(
        wireId = "web",
        shortLabel = "Web",
        userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36",
        webOrigin = "https://app.lochat.com",
        deviceDisplayName = "app.lochat.com (Chrome on Windows)",
    ),
    IPADOS(
        wireId = "ipados",
        shortLabel = "iPadOS",
        userAgent = "LoChat/1.12.167 (iPad; iPadOS 18.3.2; Scale/2.00) CFNetwork/1568.300.101 Darwin/24.3.0",
        webOrigin = null,
        deviceDisplayName = "LoChat iPadOS",
    );

    companion object {
        fun concreteProfiles(): List<PlatformProfile> =
            listOf(WINDOWS, IOS, MACOS, WEB, IPADOS)

        fun fromModeWire(value: String?): PlatformProfile {
            if (value.isNullOrBlank()) return AUTO
            return entries.firstOrNull { it.wireId.equals(value.trim(), ignoreCase = true) } ?: AUTO
        }

        fun fromConcreteWire(value: String?): PlatformProfile {
            if (value.isNullOrBlank()) return WINDOWS
            return concreteProfiles().firstOrNull { it.wireId.equals(value.trim(), ignoreCase = true) } ?: WINDOWS
        }
    }
}

data class WellKnownConfig(
    val homeserverBaseUrl: String = "https://lochat.com",
    val serverName: String = "lochat.com",
    val authBaseUrl: String = "https://auth.lochat.com",
    val taskBaseUrl: String = "https://task.lochat.com",
)

enum class LoginFlowStep(val wireName: String) {
    LOGIN("login"),
    PASSWORD("password"),
    REQUEST_OTP("request_otp"),
    VERIFY_OTP("verify_otp"),
    SETUP_TWO_FACTOR("setup_two_factor"),
    VERIFY_TWO_FACTOR("verify_two_factor"),
    SETUP_YUBIKEY("setup_yubikey"),
    VERIFY_YUBIKEY("verify_yubikey"),
    BACKUP_KEYS("backup_keys"),
    RESTORE_KEYS("restore_keys"),
    VERIFY_KEYS("verify_keys"),
    RESET_KEYS("reset_keys"),
    VERIFY_RESET_KEYS("verify_reset_keys"),
    RESET_PASSWORD("reset_password"),
    VERIFY_RESET_PASSWORD("verify_reset_password"),
    UPDATE_PASSWORD("update_password"),
    DONE("done"),
    UNKNOWN("unknown");

    companion object {
        fun fromWire(value: String?): LoginFlowStep {
            if (value.isNullOrBlank()) return UNKNOWN
            return entries.firstOrNull { it.wireName.equals(value.trim(), ignoreCase = true) } ?: UNKNOWN
        }
    }
}

data class AuthFlowState(
    val nextStep: LoginFlowStep,
    val sessionTemp: String = "",
    val userId: String = "",
    val displayName: String = "",
    val username: String = "",
    val email: String = "",
    val address: String = "",
    val retryAfterSeconds: Int = 60,
    val loginToken: String? = null,
    val homeserverUrl: String = "https://lochat.com",
    val authUrl: String = "https://auth.lochat.com",
    val qrOtpAuthUrl: String? = null,
    val secretKey2Fa: String? = null,
    val resolvedPlatform: PlatformProfile = PlatformProfile.WINDOWS,
)

@Serializable
data class UserSession(
    val homeserverUrl: String,
    val authUrl: String,
    val userId: String,
    val deviceId: String,
    val accessToken: String,
    val displayName: String = "",
    val customUsername: String = "",
    val avatarMxc: String = "",
    val platformProfile: String = PlatformProfile.WINDOWS.wireId,
) {
    val customHandle: String
        get() = if (customUsername.isNotBlank()) {
            "@${customUsername.removePrefix("@")}"
        } else {
            ""
        }
}

@Serializable
data class EncryptedFileInfo(
    val url: String,
    val keyK: String,
    val iv: String,
    val sha256: String? = null,
)

enum class PresenceState {
    ONLINE,
    UNAVAILABLE,
    OFFLINE,
    UNKNOWN,
}

const val ACTIVITY_ONLINE_WINDOW_MS = 5L * 60_000L
const val ACTIVITY_RECENT_WINDOW_MS = 7L * 86_400_000L

data class ResolvedPresenceUi(
    val isOnline: Boolean,
    val statusText: String,
)

fun isBareOfflinePresenceStub(
    rawPresence: String?,
    hasCurrentlyActiveField: Boolean,
    lastActiveAgoMs: Long?,
    hasStatusMsgField: Boolean,
): Boolean =
    rawPresence.equals("offline", ignoreCase = true) &&
        !hasCurrentlyActiveField &&
        lastActiveAgoMs == null &&
        !hasStatusMsgField

fun resolvePresenceUi(
    serverPresence: PresenceState,
    serverLastActiveAgoMs: Long?,
    serverUpdatedAtMs: Long,
    lastActivityMs: Long,
    nowMs: Long = System.currentTimeMillis(),
): ResolvedPresenceUi {
    if (serverPresence == PresenceState.ONLINE) {
        return ResolvedPresenceUi(isOnline = true, statusText = "Đang hoạt động")
    }
    if (lastActivityMs > 0L) {
        val activityAgo = (nowMs - lastActivityMs).coerceAtLeast(0L)
        if (activityAgo <= ACTIVITY_ONLINE_WINDOW_MS) {
            return ResolvedPresenceUi(isOnline = true, statusText = "Đang hoạt động")
        }
    }
    val serverAgo = if (serverLastActiveAgoMs != null && serverLastActiveAgoMs >= 0L) {
        val drift = if (serverUpdatedAtMs > 0L) (nowMs - serverUpdatedAtMs).coerceAtLeast(0L) else 0L
        (serverLastActiveAgoMs + drift).coerceAtLeast(0L)
    } else {
        null
    }
    val activityAgo = if (lastActivityMs > 0L && nowMs >= lastActivityMs) {
        nowMs - lastActivityMs
    } else {
        null
    }
    val bestAgo = listOfNotNull(serverAgo, activityAgo).minOrNull()
    if (bestAgo != null && bestAgo < ACTIVITY_RECENT_WINDOW_MS) {
        val label = when {
            bestAgo < 60_000L -> "Vừa mới hoạt động"
            bestAgo < 3_600_000L -> "Hoạt động ${bestAgo / 60_000L} phút trước"
            bestAgo < 86_400_000L -> "Hoạt động ${bestAgo / 3_600_000L} giờ trước"
            else -> "Hoạt động ${bestAgo / 86_400_000L} ngày trước"
        }
        return ResolvedPresenceUi(isOnline = false, statusText = label)
    }
    return when (serverPresence) {
        PresenceState.UNAVAILABLE -> ResolvedPresenceUi(isOnline = false, statusText = "Đang vắng mặt")
        PresenceState.OFFLINE -> ResolvedPresenceUi(isOnline = false, statusText = "Ngoại tuyến")
        else -> ResolvedPresenceUi(isOnline = false, statusText = "")
    }
}

fun parseMatrixPresence(rawPresence: String?, currentlyActive: Boolean?): PresenceState =
    when (rawPresence?.lowercase()) {
        "online" -> PresenceState.ONLINE
        "unavailable" -> PresenceState.UNAVAILABLE
        "offline" -> PresenceState.OFFLINE
        else -> if (currentlyActive == true) PresenceState.ONLINE else PresenceState.UNKNOWN
    }

fun formatPresenceStatusText(
    state: PresenceState,
    lastActiveAgoMs: Long?,
    updatedAtMs: Long,
    nowMs: Long = System.currentTimeMillis(),
): String = when (state) {
    PresenceState.ONLINE -> "Đang hoạt động"
    PresenceState.UNAVAILABLE, PresenceState.OFFLINE -> {
        if (lastActiveAgoMs != null && lastActiveAgoMs >= 0L) {
            val drift = if (updatedAtMs > 0L) (nowMs - updatedAtMs).coerceAtLeast(0L) else 0L
            val elapsed = (lastActiveAgoMs + drift).coerceAtLeast(0L)
            when {
                elapsed < 60_000L -> "Vừa mới hoạt động"
                elapsed < 3_600_000L -> "Hoạt động ${elapsed / 60_000L} phút trước"
                elapsed < 86_400_000L -> "Hoạt động ${elapsed / 3_600_000L} giờ trước"
                elapsed < 7L * 86_400_000L -> "Hoạt động ${elapsed / 86_400_000L} ngày trước"
                else -> "Ngoại tuyến"
            }
        } else if (state == PresenceState.UNAVAILABLE) {
            "Đang vắng mặt"
        } else {
            "Ngoại tuyến"
        }
    }
    PresenceState.UNKNOWN -> ""
}

data class RoomMember(
    val userId: String,
    val displayName: String,
    val avatarMxc: String = "",
    val customUsername: String = "",
    val powerLevel: Int = 0,
    val membership: String = "join",
    val presence: PresenceState = PresenceState.UNKNOWN,
    val lastActiveAgoMs: Long? = null,
    val presenceUpdatedAtMs: Long = 0L,
    val lastActivityMs: Long = 0L,
) {
    val randomLocalpart: String
        get() = userId.removePrefix("@").substringBefore(":")

    val customHandle: String
        get() = if (customUsername.isNotBlank()) {
            "@${customUsername.removePrefix("@")}"
        } else {
            ""
        }

    /**
     * Primary user-facing handle across member lists, rooms, and messages:
     * ONLY returns the user-defined `@customUsername` (never leaks the random `@00xxxx` Matrix ID).
     * Raw `userId` is shown exclusively as secondary info when inspecting a member's profile.
     */
    val handle: String
        get() = customHandle
}

data class ReadReceiptUser(
    val userId: String,
    val displayName: String,
    val avatarMxc: String = "",
    val customUsername: String = "",
    val timestamp: Long = 0L,
)

data class MentionCandidate(
    val userId: String,
    val displayName: String,
    val avatarMxc: String = "",
    val customUsername: String = "",
    val isRoomMention: Boolean = false,
) {
    companion object {
        const val ROOM_MENTION_ID = "@room"
    }
}

data class InlineHtmlImage(
    val rawSrc: String,
    val mxcUrl: String? = null,
    val httpUrl: String? = null,
    val alt: String = "",
    val width: Int? = null,
    val height: Int? = null,
    val encryptedFile: EncryptedFileInfo? = null,
    val mimeType: String = "image/jpeg",
)

@Serializable
data class StickerItem(
    val id: String,
    val label: String,
    val emoji: String = "✨",
    val localFilePath: String? = null,
    val mxcUrl: String? = null,
    val remoteUrl: String? = null,
    val mimeType: String = "image/webp",
    val width: Int = 512,
    val height: Int = 512,
)

@Serializable
data class StickerPack(
    val id: String,
    val title: String,
    val sourceSlug: String = "",
    val isBuiltIn: Boolean = false,
    val isFavorites: Boolean = false,
    val items: List<StickerItem> = emptyList(),
    @Transient val isInstalling: Boolean = false,
    @Transient val installedCount: Int = 0,
    @Transient val totalCount: Int = 0,
)

data class PollOption(
    val id: String,
    val text: String,
)

data class MediaGalleryItem(
    val itemType: String,
    val body: String,
    val mxcUrl: String,
    val mimeType: String = "image/jpeg",
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null,
    val sizeBytes: Long? = null,
    val encryptedFile: EncryptedFileInfo? = null,
    val thumbnailMxcUrl: String? = null,
    val thumbnailEncryptedFile: EncryptedFileInfo? = null,
)

data class RoomSummary(
    val roomId: String,
    val name: String,
    val topic: String = "",
    val canonicalAlias: String = "",
    val avatarMxc: String = "",
    val isDirect: Boolean = false,
    val isEncrypted: Boolean = false,
    val isPublic: Boolean = false,
    val isMuted: Boolean = false,
    val isSpace: Boolean = false,
    val isInvite: Boolean = false,
    val unreadCount: Int = 0,
    val highlightCount: Int = 0,
    val lastMessagePreview: String = "",
    val lastMessageSender: String = "",
    val lastEventTimestamp: Long = 0L,
    val typingUsers: List<String> = emptyList(),
    val memberCount: Int = 0,
    val pinnedEventIds: List<String> = emptyList(),
    val dmPartnerId: String? = null,
    val hasMoreHistory: Boolean = true,
    val partnerPresence: PresenceState = PresenceState.UNKNOWN,
    val partnerLastActiveAgoMs: Long? = null,
    val partnerPresenceUpdatedAtMs: Long = 0L,
    val partnerLastActivityMs: Long = 0L,
)

sealed interface MessageContent {
    data class Text(
        val body: String,
        val isEdited: Boolean = false,
        val formattedBody: String? = null,
        val inlineImages: List<InlineHtmlImage> = emptyList(),
        val mentionedUserIds: Set<String> = emptySet(),
        val mentionsRoom: Boolean = false,
    ) : MessageContent

    data class Notice(
        val body: String,
        val formattedBody: String? = null,
        val inlineImages: List<InlineHtmlImage> = emptyList(),
        val mxcUrl: String? = null,
        val encryptedFile: EncryptedFileInfo? = null,
        val mimeType: String = "image/jpeg",
        val cardTitle: String? = null,
        val cardFields: List<Pair<String, String>> = emptyList(),
        val mentionedUserIds: Set<String> = emptySet(),
        val mentionsRoom: Boolean = false,
    ) : MessageContent

    data class Image(
        val body: String,
        val mxcUrl: String,
        val mimeType: String = "image/jpeg",
        val width: Int? = null,
        val height: Int? = null,
        val encryptedFile: EncryptedFileInfo? = null,
        val thumbnailMxcUrl: String? = null,
        val thumbnailEncryptedFile: EncryptedFileInfo? = null,
        val caption: String? = null,
        val localPreviewUri: String? = null,
    ) : MessageContent

    data class Sticker(
        val body: String,
        val mxcUrl: String,
        val mimeType: String = "image/webp",
        val width: Int? = null,
        val height: Int? = null,
        val encryptedFile: EncryptedFileInfo? = null,
        val thumbnailMxcUrl: String? = null,
        val thumbnailEncryptedFile: EncryptedFileInfo? = null,
        val localPreviewUri: String? = null,
    ) : MessageContent

    data class Video(
        val body: String,
        val mxcUrl: String,
        val mimeType: String = "video/mp4",
        val width: Int? = null,
        val height: Int? = null,
        val durationMs: Long? = null,
        val sizeBytes: Long? = null,
        val encryptedFile: EncryptedFileInfo? = null,
        val thumbnailMxcUrl: String? = null,
        val thumbnailEncryptedFile: EncryptedFileInfo? = null,
        val thumbnailMimeType: String = "image/jpeg",
        val caption: String? = null,
        val localPreviewUri: String? = null,
        val localThumbnailBytes: ByteArray? = null,
    ) : MessageContent

    data class Audio(
        val body: String,
        val mxcUrl: String,
        val mimeType: String = "audio/ogg",
        val durationMs: Long? = null,
        val sizeBytes: Long? = null,
        val isVoiceMessage: Boolean = false,
        val encryptedFile: EncryptedFileInfo? = null,
        val localPreviewUri: String? = null,
    ) : MessageContent

    data class Location(
        val body: String,
        val geoUri: String,
        val latitude: Double? = null,
        val longitude: Double? = null,
    ) : MessageContent

    data class Poll(
        val question: String,
        val options: List<PollOption>,
        val isDisclosed: Boolean = true,
        val maxSelections: Int = 1,
        val isAnonymous: Boolean = false,
        val isEnded: Boolean = false,
        val endedAt: Long? = null,
        val votesByOptionId: Map<String, List<String>> = emptyMap(),
        val mySelectedOptionIds: Set<String> = emptySet(),
        val totalVoters: Int = 0,
    ) : MessageContent

    data class Gallery(
        val caption: String,
        val items: List<MediaGalleryItem>,
    ) : MessageContent

    data class FileAttachment(
        val fileName: String,
        val mxcUrl: String,
        val mimeType: String = "application/octet-stream",
        val sizeBytes: Long? = null,
        val encryptedFile: EncryptedFileInfo? = null,
    ) : MessageContent

    data class EncryptedLocked(
        val sessionId: String,
        val senderKey: String,
        val ciphertext: String,
        val algorithm: String,
        val outerRelatesToJson: String? = null,
        val failureHint: String? = null,
        val isUnrecoverableHistory: Boolean = false,
    ) : MessageContent

    data class CallEvent(
        val callId: String,
        val isVideo: Boolean,
        val outcome: CallHistoryOutcome = CallHistoryOutcome.RINGING,
        val durationSeconds: Int = 0,
    ) : MessageContent

    data object Redacted : MessageContent
}

enum class CallHistoryOutcome {
    RINGING,
    COMPLETED,
    MISSED,
    DECLINED,
    ANSWERED_ELSEWHERE,
}

enum class CallDirection {
    OUTGOING,
    INCOMING,
}

enum class CallLifecycleState {
    OUTGOING_RINGING,
    INCOMING_RINGING,
    CONNECTING,
    CONNECTED,
    ENDED,
}

data class TurnServerConfig(
    val urls: List<String>,
    val username: String = "",
    val credential: String = "",
)

data class IceCandidateWire(
    val candidate: String,
    val sdpMid: String? = null,
    val sdpMLineIndex: Int = 0,
)

data class ActiveCallSession(
    val callId: String,
    val roomId: String,
    val roomName: String,
    val peerUserId: String?,
    val peerName: String,
    val peerAvatarMxc: String = "",
    val direction: CallDirection,
    val isVideo: Boolean,
    val isGroupJitsi: Boolean = false,
    val jitsiUrl: String? = null,
    val state: CallLifecycleState,
    val partyId: String,
    val remotePartyId: String? = null,
    val remoteOfferSdp: String? = null,
    val remoteAnswerSdp: String? = null,
    val answerRevision: Int = 0,
    val remoteNegotiateOfferSdp: String? = null,
    val negotiateOfferRevision: Int = 0,
    val remoteVideoMuted: Boolean = false,
    val remoteCandidates: List<IceCandidateWire> = emptyList(),
    val turnServers: List<TurnServerConfig> = emptyList(),
    val startedAtMs: Long = System.currentTimeMillis(),
    val connectedAtMs: Long? = null,
    val endReason: String? = null,
)

data class UserDeviceSecurityInfo(
    val deviceId: String,
    val displayName: String,
    val curve25519Key: String = "",
    val ed25519Fingerprint: String = "",
    val isVerified: Boolean = false,
)

enum class SendStatus {
    SENDING,
    SENT,
    FAILED,
}

data class ReplyPreview(
    val eventId: String,
    val senderName: String,
    val body: String,
    val formattedBody: String? = null,
)

data class TimelineMessage(
    val eventId: String,
    val roomId: String,
    val senderId: String,
    val senderName: String,
    val senderAvatarMxc: String = "",
    val timestamp: Long,
    val content: MessageContent,
    val isOutgoing: Boolean,
    val replyTo: ReplyPreview? = null,
    val reactions: Map<String, List<String>> = emptyMap(),
    val myReactionEventIds: Map<String, String> = emptyMap(),
    val readBy: List<ReadReceiptUser> = emptyList(),
    val isReadByOthers: Boolean = false,
    val sendStatus: SendStatus = SendStatus.SENT,
)

enum class SyncStatus {
    IDLE,
    INITIAL_SYNCING,
    LIVE,
    OFFLINE_RETRYING,
    AUTH_EXPIRED,
}

sealed interface E2eeStatus {
    data object Locked : E2eeStatus
    data object Unlocking : E2eeStatus
    data class Unlocked(val importedSessionCount: Int, val deviceVerified: Boolean = false) : E2eeStatus
    data class Error(val message: String) : E2eeStatus
}

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("Tự động"),
    LIGHT("Sáng"),
    DARK("Tối"),
}

@Serializable
enum class AccentPreset(val label: String, val primaryHex: Long) {
    LOCHAT_BLUE("Xanh LoChat", 0xFF2191FF),
    LOCHAT_TEAL("Ngọc lục bảo", 0xFF07AA9F),
    VIOLET("Tím Indigo", 0xFF6E56CF),
    AMBER("Cam Hổ phách", 0xFFE06B19),
}

@Serializable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accentPreset: AccentPreset = AccentPreset.LOCHAT_BLUE,
    val notificationsEnabled: Boolean = true,
    val backgroundSyncEnabled: Boolean = true,
    val aggressiveKeepAliveService: Boolean = false,
    val batteryBannerDismissed: Boolean = false,
    val e2eeDebugLogEnabled: Boolean = false,
)

data class LoggedDeviceInfo(
    val deviceId: String,
    val displayName: String,
    val lastSeenIp: String = "",
    val lastSeenTs: Long = 0L,
    val isCurrentDevice: Boolean = false,
)

data class IncomingMessageNotification(
    val eventId: String,
    val roomId: String,
    val roomName: String,
    val isDirect: Boolean,
    val senderName: String,
    val messagePreview: String,
    val isMentionOrRoomAlert: Boolean,
    val timestamp: Long,
)

@Serializable
enum class ScheduledMessageStatus {
    PENDING,
    SENDING,
    FAILED,
}

@Serializable
data class ScheduledMention(
    val userId: String,
    val displayName: String,
    val isRoomMention: Boolean = false,
)

@Serializable
data class ScheduledMessageItem(
    val id: String,
    val roomId: String,
    val roomName: String,
    val text: String,
    val mentions: List<ScheduledMention> = emptyList(),
    val replyToEventId: String? = null,
    val replyToSenderName: String? = null,
    val replyToBody: String? = null,
    val scheduledAtMs: Long,
    val createdAtMs: Long = System.currentTimeMillis(),
    val status: ScheduledMessageStatus = ScheduledMessageStatus.PENDING,
    val lastError: String? = null,
)

data class RoomDecryptRetrySummary(
    val decryptedCount: Int,
    val remainingLockedCount: Int,
    val needsRecoveryKey: Boolean,
    val diagnosticSummary: String,
    val debugReport: String = "",
)
