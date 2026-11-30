package com.chguard.lochat.android.data.crypto

import com.chguard.lochat.android.data.model.EncryptedFileInfo
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

/**
 * Full native Kotlin Matrix E2EE engine:
 * - Secret Storage (SSSS m.secret_storage.v1.aes-hmac-sha2)
 * - Cross-Signing device self-verification (m.cross_signing.self_signing -> /keys/signatures/upload)
 * - Online Key Backup (m.megolm_backup.v1.curve25519-aes-sha2 decrypt & encrypt)
 * - Olm v1 (m.olm.v1.curve25519-aes-sha2) Account + 3DH + Double Ratchet (inbound & outbound)
 * - Megolm v1 (m.megolm.v1.aes-sha2) group ratchet (inbound & outbound with Ed25519 signatures)
 * - EncryptedFile v2 (AES-256-CTR + SHA-256) attachment encryption & decryption
 */
class MatrixCryptoEngine {

    private val json = Json { ignoreUnknownKeys = true }
    private val secureRandom = SecureRandom()
    private val olmLock = Any()

    data class MegolmSessionData(
        val initialIndex: Int,
        val ratchetParts: Array<ByteArray>, // 4 x 32 bytes
        val signingPublicKey32: ByteArray? = null,
    )

    @Serializable
    data class PersistedOneTimeKey(
        val keyId: String,
        val privateKeyB64: String,
        val publicKeyB64: String,
        val uploaded: Boolean = false,
        val isFallback: Boolean = false,
        var usedAtMs: Long = 0L,
    )

    @Serializable
    data class PersistedRecvChain(
        val ratchetPubB64: String,
        var chainKeyB64: String,
        var chainIndex: Int,
    )

    @Serializable
    data class PersistedOlmSession(
        val sessionId: String,
        val peerIdentityCurveB64: String,
        var rootKeyB64: String,
        var remoteRatchetPubB64: String? = null,
        var recvChainKeyB64: String? = null,
        var recvChainIndex: Int = 0,
        var ourRatchetPrivB64: String? = null,
        var ourRatchetPubB64: String? = null,
        var sendChainKeyB64: String? = null,
        var sendChainIndex: Int = 0,
        var hasReceivedRemoteMessage: Boolean = false,
        val pendingPreKeyOneTimePubB64: String? = null,
        val pendingPreKeyBasePubB64: String? = null,
        val skippedMessageKeys: MutableMap<String, String> = LinkedHashMap(), // "$ratchetB64|$idx" -> messageKeyB64
        val previousRecvChains: MutableList<PersistedRecvChain> = ArrayList(),
    )

    @Serializable
    data class PersistedOutboundMegolm(
        val roomId: String,
        val sessionId: String,
        var messageIndex: Int,
        var ratchetPartsB64: List<String>, // 4 x base64(32B)
        val signingPrivSeedB64: String,
        val signingPubKeyB64: String,
        val createdAtMs: Long,
        val sharedWithDevices: MutableSet<String> = LinkedHashSet(), // "$userId|$deviceId"
        var backedUpOnline: Boolean = false,
    )

    @Serializable
    data class PersistedOlmAccountState(
        val userId: String,
        val deviceId: String,
        val identityCurvePrivB64: String,
        val identityCurvePubB64: String,
        val signingEdPrivB64: String,
        val signingEdPubB64: String,
        var deviceKeysUploaded: Boolean = false,
        var deviceCrossSigned: Boolean = false,
        var nextOneTimeKeySeq: Int = 1,
        val oneTimeKeys: MutableMap<String, PersistedOneTimeKey> = LinkedHashMap(),
        var fallbackKey: PersistedOneTimeKey? = null,
        val olmSessions: MutableList<PersistedOlmSession> = ArrayList(),
        val outboundMegolmByRoom: MutableMap<String, PersistedOutboundMegolm> = LinkedHashMap(),
        val inboundSessionSenderKeys: MutableMap<String, String> = LinkedHashMap(),
        val backedUpSessionIds: MutableSet<String> = LinkedHashSet(),
    )

    data class OutboundMegolmSharePlan(
        val roomId: String,
        val sessionId: String,
        val roomKeyContent: JsonObject,
        val alreadySharedDevices: Set<String>,
        val needsOnlineBackup: Boolean,
    )

    data class BackupCandidateSession(
        val roomId: String,
        val sessionId: String,
        val senderKey: String,
        val forwardingChain: List<String> = emptyList(),
        val isVerified: Boolean = false,
    )

    private data class MegolmSessionMeta(
        val senderKey: String? = null,
        val forwardingChain: List<String> = emptyList(),
        val isVerified: Boolean = false,
        val backedUpOnline: Boolean = false,
    )

    // Key: "$roomId|$sessionId" -> base64 exported session_key
    private val rawSessionKeys = ConcurrentHashMap<String, String>()
    private val parsedSessions = ConcurrentHashMap<String, MegolmSessionData>()
    private val sessionMeta = ConcurrentHashMap<String, MegolmSessionMeta>()

    @Volatile
    private var olmAccount: PersistedOlmAccountState? = null

    @Volatile
    var lastOlmDecryptFailureReason: String? = null
        private set

    // --- Olm Account Lifecycle & Device Keys ---

    /**
     * Initializes or restores the Olm Account for (userId, deviceId).
     * Returns true if a brand-new account was created (caller should persist state).
     */
    fun initializeOrRestoreOlmAccount(
        userId: String,
        deviceId: String,
        savedStateJson: String?,
    ): Boolean = synchronized(olmLock) {
        val restored = savedStateJson?.let {
            runCatching { json.decodeFromString<PersistedOlmAccountState>(it) }.getOrNull()
        }
        if (restored != null && restored.userId == userId && restored.deviceId == deviceId) {
            olmAccount = restored
            restored.inboundSessionSenderKeys.forEach { (cacheKey, sKey) ->
                if (sKey.isNotBlank()) {
                    val prev = sessionMeta[cacheKey]
                    sessionMeta[cacheKey] = MegolmSessionMeta(
                        senderKey = sKey,
                        forwardingChain = prev?.forwardingChain.orEmpty(),
                        isVerified = prev?.isVerified ?: false,
                        backedUpOnline = (prev?.backedUpOnline == true) || restored.backedUpSessionIds.contains(cacheKey),
                    )
                }
            }
            restored.backedUpSessionIds.forEach { cacheKey ->
                val prev = sessionMeta[cacheKey]
                if (prev != null) {
                    if (!prev.backedUpOnline) {
                        sessionMeta[cacheKey] = prev.copy(backedUpOnline = true)
                    }
                } else {
                    sessionMeta[cacheKey] = MegolmSessionMeta(backedUpOnline = true)
                }
            }
            // Ensure all our own outbound Megolm sessions remain available for local decryption
            restored.outboundMegolmByRoom.values.forEach { out ->
                // Outbound sessions were also imported at index 0 in rawSessionKeys when created
                if (!hasMegolmSession(out.roomId, out.sessionId)) {
                    val v1 = exportMegolmSessionKeyV1(
                        index = out.messageIndex,
                        ratchetParts = Array(4) { i -> decodeUnpaddedBase64(out.ratchetPartsB64[i]) },
                        edPub32 = decodeUnpaddedBase64(out.signingPubKeyB64),
                    )
                    importSessionKey(out.roomId, out.sessionId, v1)
                }
            }
            return false
        }

        val (curvePriv, curvePub) = generateX25519KeyPair()
        val (edPriv, edPub) = generateEd25519KeyPair()
        val (fbPriv, fbPub) = generateX25519KeyPair()
        val fbId = "fbAAAQ"
        olmAccount = PersistedOlmAccountState(
            userId = userId,
            deviceId = deviceId,
            identityCurvePrivB64 = encodeUnpaddedBase64(curvePriv),
            identityCurvePubB64 = encodeUnpaddedBase64(curvePub),
            signingEdPrivB64 = encodeUnpaddedBase64(edPriv),
            signingEdPubB64 = encodeUnpaddedBase64(edPub),
            fallbackKey = PersistedOneTimeKey(
                keyId = fbId,
                privateKeyB64 = encodeUnpaddedBase64(fbPriv),
                publicKeyB64 = encodeUnpaddedBase64(fbPub),
                uploaded = false,
                isFallback = true,
            ),
        )
        true
    }

    fun exportOlmStateJson(): String? = synchronized(olmLock) {
        val acc = olmAccount ?: return null
        json.encodeToString(acc)
    }

    fun deviceCurve25519PublicKeyB64(): String? = olmAccount?.identityCurvePubB64

    fun deviceEd25519PublicKeyB64(): String? = olmAccount?.signingEdPubB64

    fun isDeviceKeysUploaded(): Boolean = synchronized(olmLock) {
        olmAccount?.deviceKeysUploaded == true
    }

    fun markDeviceKeysUploaded() = synchronized(olmLock) {
        olmAccount?.deviceKeysUploaded = true
        olmAccount?.fallbackKey?.let { fb ->
            olmAccount?.fallbackKey = fb.copy(uploaded = true)
        }
    }

    fun isDeviceCrossSigned(): Boolean = synchronized(olmLock) {
        olmAccount?.deviceCrossSigned == true
    }

    fun markDeviceCrossSigned() = synchronized(olmLock) {
        olmAccount?.deviceCrossSigned = true
    }

    fun hasMegolmSession(roomId: String, sessionId: String): Boolean =
        parsedSessions.containsKey("$roomId|$sessionId")

    fun hasMegolmSessionForIndex(roomId: String, sessionId: String, requiredIndex: Int?): Boolean {
        val parsed = parsedSessions["$roomId|$sessionId"] ?: return false
        return requiredIndex == null || parsed.initialIndex <= requiredIndex
    }

    fun hasPendingFallbackKeyUpload(): Boolean = synchronized(olmLock) {
        olmAccount?.fallbackKey?.uploaded == false
    }

    fun rotateFallbackKeyIfNeeded() = synchronized(olmLock) {
        val acc = olmAccount ?: return
        val existingFb = acc.fallbackKey
        if (existingFb == null || existingFb.uploaded) {
            if (existingFb != null) {
                existingFb.usedAtMs = System.currentTimeMillis()
                acc.oneTimeKeys[existingFb.keyId] = existingFb
            }
            val (nextFbPriv, nextFbPub) = generateX25519KeyPair()
            val nextFbId = "fb_${acc.nextOneTimeKeySeq++}"
            acc.fallbackKey = PersistedOneTimeKey(
                keyId = nextFbId,
                privateKeyB64 = encodeUnpaddedBase64(nextFbPriv),
                publicKeyB64 = encodeUnpaddedBase64(nextFbPub),
                uploaded = false,
                isFallback = true,
            )
        }
    }

    private fun insertAndTrimOlmSessionLocked(acc: PersistedOlmAccountState, session: PersistedOlmSession) {
        acc.olmSessions.remove(session)
        acc.olmSessions.add(0, session)

        // Cap at most 6 sessions per peer device curve key (removing oldest for that peer)
        var peerCount = 0
        val peerIter = acc.olmSessions.iterator()
        while (peerIter.hasNext()) {
            val s = peerIter.next()
            if (s.peerIdentityCurveB64 == session.peerIdentityCurveB64) {
                peerCount++
                if (peerCount > 6) {
                    peerIter.remove()
                }
            }
        }

        // Global LRU cap of 1500 Olm sessions (prevents evicting active contacts across months of use)
        while (acc.olmSessions.size > 1500) {
            acc.olmSessions.removeAt(acc.olmSessions.lastIndex)
        }
    }

    fun hasOlmSessionWith(peerCurvePubB64: String): Boolean = synchronized(olmLock) {
        olmAccount?.olmSessions?.any { it.peerIdentityCurveB64 == peerCurvePubB64 } == true
    }

    /**
     * Builds the signed `device_keys` object for `POST /_matrix/client/v3/keys/upload`.
     */
    fun buildDeviceKeysPayload(): JsonObject? = synchronized(olmLock) {
        val acc = olmAccount ?: return null
        val unsignedBody = buildJsonObject {
            put(
                "algorithms",
                buildJsonArray {
                    add(JsonPrimitive("m.olm.v1.curve25519-aes-sha2"))
                    add(JsonPrimitive("m.megolm.v1.aes-sha2"))
                }
            )
            put("device_id", JsonPrimitive(acc.deviceId))
            put(
                "keys",
                buildJsonObject {
                    put("curve25519:${acc.deviceId}", JsonPrimitive(acc.identityCurvePubB64))
                    put("ed25519:${acc.deviceId}", JsonPrimitive(acc.signingEdPubB64))
                }
            )
            put("user_id", JsonPrimitive(acc.userId))
        }
        signJsonObject(
            target = unsignedBody,
            signerUserId = acc.userId,
            signerKeyId = "ed25519:${acc.deviceId}",
            ed25519Seed32 = decodeUnpaddedBase64(acc.signingEdPrivB64),
        )
    }

    /**
     * Generates `count` new `signed_curve25519:<keyId>` one-time keys for `/keys/upload`.
     */
    fun generateSignedOneTimeKeys(count: Int): JsonObject = synchronized(olmLock) {
        val acc = olmAccount ?: return JsonObject(emptyMap())
        val edSeed = decodeUnpaddedBase64(acc.signingEdPrivB64)
        val entries = LinkedHashMap<String, JsonElement>()

        repeat(count.coerceAtLeast(0)) {
            val seq = acc.nextOneTimeKeySeq++
            val keyId = "otk_${seq.toString().padStart(6, '0')}"
            val (priv, pub) = generateX25519KeyPair()
            val pubB64 = encodeUnpaddedBase64(priv = null, pub = pub)
            acc.oneTimeKeys[keyId] = PersistedOneTimeKey(
                keyId = keyId,
                privateKeyB64 = encodeUnpaddedBase64(priv),
                publicKeyB64 = pubB64,
                uploaded = true,
            )
            val keyObj = buildJsonObject {
                put("key", JsonPrimitive(pubB64))
            }
            entries["signed_curve25519:$keyId"] = signJsonObject(
                target = keyObj,
                signerUserId = acc.userId,
                signerKeyId = "ed25519:${acc.deviceId}",
                ed25519Seed32 = edSeed,
            )
        }

        // Prune consumed OTKs >7 days old first, then oldest consumed OTKs, only trimming unconsumed if > 2000
        if (acc.oneTimeKeys.size > 2000) {
            val staleCutoffMs = System.currentTimeMillis() - 7L * 24 * 3600 * 1000L
            val expiredUsedKeys = acc.oneTimeKeys.entries
                .filter { it.value.usedAtMs in 1L until staleCutoffMs }
                .map { it.key }
            for (k in expiredUsedKeys) {
                if (acc.oneTimeKeys.size <= 2000) break
                acc.oneTimeKeys.remove(k)
            }
            if (acc.oneTimeKeys.size > 2000) {
                val oldestUsed = acc.oneTimeKeys.entries
                    .filter { it.value.usedAtMs > 0L }
                    .sortedBy { it.value.usedAtMs }
                    .map { it.key }
                for (k in oldestUsed) {
                    if (acc.oneTimeKeys.size <= 2000) break
                    acc.oneTimeKeys.remove(k)
                }
            }
            while (acc.oneTimeKeys.size > 2000) {
                val oldestKey = acc.oneTimeKeys.keys.firstOrNull() ?: break
                acc.oneTimeKeys.remove(oldestKey)
            }
        }

        JsonObject(entries)
    }

    /**
     * Builds `fallback_keys` (`signed_curve25519:<id>` with `"fallback": true`) for `/keys/upload`.
     */
    fun buildSignedFallbackKeys(includeIfAlreadyUploaded: Boolean = false): JsonObject? = synchronized(olmLock) {
        val acc = olmAccount ?: return null
        val fb = acc.fallbackKey ?: return null
        if (fb.uploaded && !includeIfAlreadyUploaded) return null
        val edSeed = decodeUnpaddedBase64(acc.signingEdPrivB64)
        val fbObj = buildJsonObject {
            put("fallback", JsonPrimitive(true))
            put("key", JsonPrimitive(fb.publicKeyB64))
        }
        val signed = signJsonObject(
            target = fbObj,
            signerUserId = acc.userId,
            signerKeyId = "ed25519:${acc.deviceId}",
            ed25519Seed32 = edSeed,
        )
        buildJsonObject {
            put("signed_curve25519:${fb.keyId}", signed)
        }
    }

    /**
     * Builds the `POST /_matrix/client/v3/keys/signatures/upload` payload signing our own `device_keys`
     * with the user's `m.cross_signing.self_signing` Ed25519 seed (decrypted from Secret Storage).
     * This marks the current Android device as "Verified by owner" on LoChat Desktop, Web, and iOS.
     */
    fun buildSelfSignedDeviceKeysUpload(selfSigningSeed32: ByteArray): JsonObject? = synchronized(olmLock) {
        val acc = olmAccount ?: return null
        require(selfSigningSeed32.size == 32) { "Self-signing Ed25519 seed phải đủ 32 byte." }
        val selfSigningPubB64 = encodeUnpaddedBase64(ed25519PublicKey(selfSigningSeed32))
        val deviceSignedObj = buildDeviceKeysPayload() ?: return null
        val crossSignedObj = signJsonObject(
            target = deviceSignedObj,
            signerUserId = acc.userId,
            signerKeyId = "ed25519:$selfSigningPubB64",
            ed25519Seed32 = selfSigningSeed32,
        )
        buildJsonObject {
            put(
                acc.userId,
                buildJsonObject {
                    put(acc.deviceId, crossSignedObj)
                }
            )
        }
    }

    // --- Olm v1 (m.olm.v1.curve25519-aes-sha2) Inbound & Outbound Double Ratchet ---

    /**
     * Decrypts an `m.room.encrypted` to-device event with `algorithm = m.olm.v1.curve25519-aes-sha2`.
     * Returns the inner decrypted event JsonObject (e.g. `type = "m.room_key"`, `content = {...}`).
     */
    fun decryptOlmToDeviceEvent(
        eventContent: JsonObject,
        senderUserId: String,
    ): JsonObject? = synchronized(olmLock) {
        val acc = olmAccount ?: run {
            lastOlmDecryptFailureReason = "no_olm_account"
            return null
        }
        val alg = eventContent["algorithm"]?.jsonPrimitive?.content
        if (alg != "m.olm.v1.curve25519-aes-sha2") {
            lastOlmDecryptFailureReason = "unsupported_alg:$alg"
            return null
        }

        val senderCurveB64 = eventContent["sender_key"]?.jsonPrimitive?.content ?: run {
            lastOlmDecryptFailureReason = "missing_sender_key"
            return null
        }
        val cipherMap = eventContent["ciphertext"]?.jsonObject ?: run {
            lastOlmDecryptFailureReason = "missing_ciphertext_map"
            return null
        }
        val forUs = cipherMap[acc.identityCurvePubB64]?.jsonObject ?: run {
            lastOlmDecryptFailureReason = "not_for_our_curve_key(targets=${cipherMap.size})"
            return null
        }
        val msgType = forUs["type"]?.jsonPrimitive?.intOrNull ?: run {
            lastOlmDecryptFailureReason = "missing_type_or_body"
            return null
        }
        val bodyB64 = forUs["body"]?.jsonPrimitive?.content ?: run {
            lastOlmDecryptFailureReason = "missing_type_or_body"
            return null
        }
        val rawOuter = runCatching { decodeUnpaddedBase64(bodyB64) }.getOrNull() ?: run {
            lastOlmDecryptFailureReason = "bad_base64"
            return null
        }

        val plainBytes = when (msgType) {
            0 -> decryptOlmPreKeyMessageLocked(acc, senderCurveB64, rawOuter)
            1 -> decryptOlmNormalMessageAgainstSessionsLocked(acc, senderCurveB64, rawOuter)
            else -> {
                lastOlmDecryptFailureReason = "unsupported_msg_type:$msgType"
                null
            }
        } ?: return null

        val innerObj = runCatching {
            json.parseToJsonElement(String(plainBytes, Charsets.UTF_8)).jsonObject
        }.getOrNull() ?: run {
            lastOlmDecryptFailureReason = "inner_json_parse_fail"
            return null
        }

        // Verify Olm inner envelope bindings per Matrix E2EE spec
        val innerSender = innerObj["sender"]?.jsonPrimitive?.content
        val innerRecipient = innerObj["recipient"]?.jsonPrimitive?.content
        val recipientEd = innerObj["recipient_keys"]?.jsonObject?.get("ed25519")?.jsonPrimitive?.content
        val senderOk = innerSender == null || innerSender == senderUserId
        val recipientOk = innerRecipient == null || innerRecipient == acc.userId
        val edOk = recipientEd == null || recipientEd == acc.signingEdPubB64
        if (!senderOk || !recipientOk || !edOk) {
            lastOlmDecryptFailureReason = "inner_envelope_mismatch(senderOk=$senderOk,recipientOk=$recipientOk,edOk=$edOk)"
            return null
        }

        lastOlmDecryptFailureReason = null
        innerObj
    }

    /**
     * Encrypts an Olm to-device payload (such as `m.room_key` or `m.forwarded_room_key`) for a target device.
     * Reuses an existing Olm session if present; otherwise creates an outbound 3DH PreKey session using
     * `claimedOneTimeKeyB64`.
     */
    fun encryptOlmEventForDevice(
        recipientUserId: String,
        recipientDeviceId: String,
        recipientCurvePubB64: String,
        recipientEdPubB64: String,
        claimedOneTimeKeyB64: String?,
        innerType: String,
        innerContent: JsonObject,
        forceNewPreKeySession: Boolean = false,
    ): JsonObject? = synchronized(olmLock) {
        val acc = olmAccount ?: return null
        val innerPlainObj = buildJsonObject {
            put("type", JsonPrimitive(innerType))
            put("content", innerContent)
            put("sender", JsonPrimitive(acc.userId))
            put("sender_device", JsonPrimitive(acc.deviceId))
            put(
                "keys",
                buildJsonObject {
                    put("ed25519", JsonPrimitive(acc.signingEdPubB64))
                }
            )
            put("recipient", JsonPrimitive(recipientUserId))
            put(
                "recipient_keys",
                buildJsonObject {
                    put("ed25519", JsonPrimitive(recipientEdPubB64))
                }
            )
        }
        val plainBytes = innerPlainObj.toString().toByteArray(Charsets.UTF_8)

        var session = if (forceNewPreKeySession && !claimedOneTimeKeyB64.isNullOrBlank()) {
            null
        } else {
            acc.olmSessions.firstOrNull { it.peerIdentityCurveB64 == recipientCurvePubB64 }
        }
        if (session == null) {
            val otkB64 = claimedOneTimeKeyB64?.takeIf { it.isNotBlank() } ?: return null
            val iPrivA = decodeUnpaddedBase64(acc.identityCurvePrivB64)
            val iPubB = decodeUnpaddedBase64(recipientCurvePubB64)
            val ePubB = decodeUnpaddedBase64(otkB64)
            val (ePrivA, ePubA) = generateX25519KeyPair()
            val (tPriv0, tPub0) = generateX25519KeyPair()

            // Alice 3DH: S = ECDH(i_A, E_B) || ECDH(e_A, I_B) || ECDH(e_A, E_B)
            val shared96 = ByteArray(96)
            System.arraycopy(x25519SharedSecret(iPrivA, ePubB), 0, shared96, 0, 32)
            System.arraycopy(x25519SharedSecret(ePrivA, iPubB), 0, shared96, 32, 32)
            System.arraycopy(x25519SharedSecret(ePrivA, ePubB), 0, shared96, 64, 32)

            val derived64 = hkdfSha256(
                ikm = shared96,
                salt = ByteArray(32),
                info = "OLM_ROOT".toByteArray(Charsets.UTF_8),
                length = 64,
            )
            val r0 = derived64.copyOfRange(0, 32)
            val c0 = derived64.copyOfRange(32, 64)

            session = PersistedOlmSession(
                sessionId = encodeUnpaddedBase64(ePubA).take(16),
                peerIdentityCurveB64 = recipientCurvePubB64,
                rootKeyB64 = encodeUnpaddedBase64(r0),
                ourRatchetPrivB64 = encodeUnpaddedBase64(tPriv0),
                ourRatchetPubB64 = encodeUnpaddedBase64(tPub0),
                sendChainKeyB64 = encodeUnpaddedBase64(c0),
                sendChainIndex = 0,
                hasReceivedRemoteMessage = false,
                pendingPreKeyOneTimePubB64 = otkB64,
                pendingPreKeyBasePubB64 = encodeUnpaddedBase64(ePubA),
            )
            insertAndTrimOlmSessionLocked(acc, session)
        } else {
            // Promote active session to MRU front
            insertAndTrimOlmSessionLocked(acc, session)
            if (session.sendChainKeyB64 == null) {
                // We received a new remote ratchet key (or created this session as Bob from a PreKey message),
                // so perform an OLM_RATCHET step to initialize our sending chain!
                val remoteRatchetB64 = session.remoteRatchetPubB64 ?: return null
                val remoteRatchetPub = decodeUnpaddedBase64(remoteRatchetB64)
                val (tPrivNew, tPubNew) = generateX25519KeyPair()
                val dh = x25519SharedSecret(tPrivNew, remoteRatchetPub)
                val prevRoot = decodeUnpaddedBase64(session.rootKeyB64)
                val derived64 = hkdfSha256(
                    ikm = dh,
                    salt = prevRoot,
                    info = "OLM_RATCHET".toByteArray(Charsets.UTF_8),
                    length = 64,
                )
                session.rootKeyB64 = encodeUnpaddedBase64(derived64.copyOfRange(0, 32))
                session.sendChainKeyB64 = encodeUnpaddedBase64(derived64.copyOfRange(32, 64))
                session.sendChainIndex = 0
                session.ourRatchetPrivB64 = encodeUnpaddedBase64(tPrivNew)
                session.ourRatchetPubB64 = encodeUnpaddedBase64(tPubNew)
                session.hasReceivedRemoteMessage = true
            }
        }

        val currentChainKey = decodeUnpaddedBase64(session.sendChainKeyB64 ?: return null)
        val currentIndex = session.sendChainIndex
        val messageKey32 = hmacSha256(currentChainKey, byteArrayOf(0x01))
        val nextChainKey32 = hmacSha256(currentChainKey, byteArrayOf(0x02))
        session.sendChainKeyB64 = encodeUnpaddedBase64(nextChainKey32)
        session.sendChainIndex = currentIndex + 1

        val tPub = decodeUnpaddedBase64(session.ourRatchetPubB64 ?: return null)
        val normalBytes = buildOlmNormalMessageBytes(
            ratchetPub32 = tPub,
            chainIndex = currentIndex,
            messageKey32 = messageKey32,
            plainBytes = plainBytes,
        )

        val isPreKey = !session.hasReceivedRemoteMessage &&
            session.pendingPreKeyOneTimePubB64 != null &&
            session.pendingPreKeyBasePubB64 != null

        val wireType: Int
        val wireBodyB64: String
        if (isPreKey) {
            wireType = 0
            val outerBytes = buildOlmPreKeyMessageBytes(
                oneTimeKeyE_B = decodeUnpaddedBase64(session.pendingPreKeyOneTimePubB64!!),
                baseKeyE_A = decodeUnpaddedBase64(session.pendingPreKeyBasePubB64!!),
                identityKeyI_A = decodeUnpaddedBase64(acc.identityCurvePubB64),
                embeddedNormalMessage = normalBytes,
            )
            wireBodyB64 = encodeUnpaddedBase64(outerBytes)
        } else {
            wireType = 1
            wireBodyB64 = encodeUnpaddedBase64(normalBytes)
        }

        buildJsonObject {
            put("algorithm", JsonPrimitive("m.olm.v1.curve25519-aes-sha2"))
            put("sender_key", JsonPrimitive(acc.identityCurvePubB64))
            put(
                "ciphertext",
                buildJsonObject {
                    put(
                        recipientCurvePubB64,
                        buildJsonObject {
                            put("type", JsonPrimitive(wireType))
                            put("body", JsonPrimitive(wireBodyB64))
                        }
                    )
                }
            )
        }
    }

    private data class ParsedOlmPreKey(
        val oneTimeKeyPub32: ByteArray,
        val baseKeyPub32: ByteArray,
        val identityKeyPub32: ByteArray,
        val innerMessageBytes: ByteArray,
    )

    private data class ParsedOlmNormal(
        val ratchetKeyPub32: ByteArray,
        val chainIndex: Int,
        val aesCiphertext: ByteArray,
        val authenticatedBytes: ByteArray,
        val expectedMac8: ByteArray,
    )

    private fun parseOlmPreKeyMessage(raw: ByteArray): ParsedOlmPreKey? {
        if (raw.size < 95 || (raw[0].toInt() and 0xFF) != 0x03) return null
        var pos = 1
        var otk: ByteArray? = null
        var baseKey: ByteArray? = null
        var idKey: ByteArray? = null
        var innerMsg: ByteArray? = null

        while (pos < raw.size) {
            val (tag, afterTag) = readVarint(raw, pos, raw.size)
            pos = afterTag
            when (tag) {
                0x0A -> {
                    val (len, nextPos) = readVarint(raw, pos, raw.size)
                    if (nextPos + len > raw.size) return null
                    otk = raw.copyOfRange(nextPos, nextPos + len)
                    pos = nextPos + len
                }
                0x12 -> {
                    val (len, nextPos) = readVarint(raw, pos, raw.size)
                    if (nextPos + len > raw.size) return null
                    baseKey = raw.copyOfRange(nextPos, nextPos + len)
                    pos = nextPos + len
                }
                0x1A -> {
                    val (len, nextPos) = readVarint(raw, pos, raw.size)
                    if (nextPos + len > raw.size) return null
                    idKey = raw.copyOfRange(nextPos, nextPos + len)
                    pos = nextPos + len
                }
                0x22 -> {
                    val (len, nextPos) = readVarint(raw, pos, raw.size)
                    if (nextPos + len > raw.size) return null
                    innerMsg = raw.copyOfRange(nextPos, nextPos + len)
                    pos = nextPos + len
                }
                else -> {
                    val wireType = tag and 0x07
                    pos = skipProtobufField(raw, pos, raw.size, wireType) ?: return null
                }
            }
        }
        if (otk?.size != 32 || baseKey?.size != 32 || idKey?.size != 32 || innerMsg == null) return null
        return ParsedOlmPreKey(otk, baseKey, idKey, innerMsg)
    }

    private fun parseOlmNormalMessage(raw: ByteArray): ParsedOlmNormal? {
        if (raw.size < 55 || (raw[0].toInt() and 0xFF) != 0x03) return null
        val payloadEnd = raw.size - 8
        val expectedMac8 = raw.copyOfRange(payloadEnd, raw.size)
        var pos = 1
        var ratchetKey: ByteArray? = null
        // Proto3 omits varint fields equal to 0 (e.g. initial vodozemac Olm message chain_index=0)
        var chainIndex = 0
        var cipherBytes: ByteArray? = null

        while (pos < payloadEnd) {
            val (tag, afterTag) = readVarint(raw, pos, payloadEnd)
            pos = afterTag
            when (tag) {
                0x0A -> {
                    val (len, nextPos) = readVarint(raw, pos, payloadEnd)
                    if (nextPos + len > payloadEnd) return null
                    ratchetKey = raw.copyOfRange(nextPos, nextPos + len)
                    pos = nextPos + len
                }
                0x10 -> {
                    val (v, nextPos) = readVarint(raw, pos, payloadEnd)
                    chainIndex = v
                    pos = nextPos
                }
                0x22 -> {
                    val (len, nextPos) = readVarint(raw, pos, payloadEnd)
                    if (nextPos + len > payloadEnd) return null
                    cipherBytes = raw.copyOfRange(nextPos, nextPos + len)
                    pos = nextPos + len
                }
                else -> {
                    val wireType = tag and 0x07
                    pos = skipProtobufField(raw, pos, payloadEnd, wireType) ?: return null
                }
            }
        }
        if (ratchetKey?.size != 32 || chainIndex < 0 || cipherBytes == null) return null
        return ParsedOlmNormal(
            ratchetKeyPub32 = ratchetKey,
            chainIndex = chainIndex,
            aesCiphertext = cipherBytes,
            authenticatedBytes = raw.copyOfRange(0, payloadEnd),
            expectedMac8 = expectedMac8,
        )
    }

    private fun decryptOlmPreKeyMessageLocked(
        acc: PersistedOlmAccountState,
        senderCurveB64: String,
        rawOuter: ByteArray,
    ): ByteArray? {
        val preKey = parseOlmPreKeyMessage(rawOuter) ?: run {
            lastOlmDecryptFailureReason = "prekey_parse_fail(len=${rawOuter.size},v=${rawOuter.firstOrNull()?.toInt()?.and(0xFF)})"
            return null
        }
        val embeddedIdB64 = encodeUnpaddedBase64(preKey.identityKeyPub32)
        if (embeddedIdB64 != senderCurveB64) {
            lastOlmDecryptFailureReason = "prekey_identity_mismatch"
            return null
        }

        // 1. First check if an existing session for this sender already decrypts the embedded Normal message
        // (Alice continues wrapping Normal messages inside PreKey messages until Bob replies!)
        decryptOlmNormalMessageAgainstSessionsLocked(acc, senderCurveB64, preKey.innerMessageBytes)?.let {
            return it
        }

        // 2. Otherwise locate our matching One-Time Key or Fallback Key private key e_B
        val otkPubB64 = encodeUnpaddedBase64(preKey.oneTimeKeyPub32)
        val matchedOtk = acc.oneTimeKeys.values.firstOrNull { it.publicKeyB64 == otkPubB64 }
            ?: acc.fallbackKey?.takeIf { it.publicKeyB64 == otkPubB64 }
            ?: run {
                lastOlmDecryptFailureReason = "otk_not_found(otk=${otkPubB64.take(12)},storedOtks=${acc.oneTimeKeys.size})"
                return null
            }

        val normal = parseOlmNormalMessage(preKey.innerMessageBytes) ?: run {
            lastOlmDecryptFailureReason = "prekey_inner_normal_parse_fail(len=${preKey.innerMessageBytes.size})"
            return null
        }

        val ePrivB = decodeUnpaddedBase64(matchedOtk.privateKeyB64)
        val iPrivB = decodeUnpaddedBase64(acc.identityCurvePrivB64)

        // Bob 3DH: S = ECDH(e_B, I_A) || ECDH(i_B, E_A) || ECDH(e_B, E_A)
        val shared96 = ByteArray(96)
        System.arraycopy(x25519SharedSecret(ePrivB, preKey.identityKeyPub32), 0, shared96, 0, 32)
        System.arraycopy(x25519SharedSecret(iPrivB, preKey.baseKeyPub32), 0, shared96, 32, 32)
        System.arraycopy(x25519SharedSecret(ePrivB, preKey.baseKeyPub32), 0, shared96, 64, 32)

        val derived64 = hkdfSha256(
            ikm = shared96,
            salt = ByteArray(32),
            info = "OLM_ROOT".toByteArray(Charsets.UTF_8),
            length = 64,
        )
        val r0 = derived64.copyOfRange(0, 32)
        val c0 = derived64.copyOfRange(32, 64)

        val candidate = PersistedOlmSession(
            sessionId = encodeUnpaddedBase64(preKey.baseKeyPub32).take(16),
            peerIdentityCurveB64 = senderCurveB64,
            rootKeyB64 = encodeUnpaddedBase64(r0),
            remoteRatchetPubB64 = encodeUnpaddedBase64(normal.ratchetKeyPub32),
            recvChainKeyB64 = encodeUnpaddedBase64(c0),
            recvChainIndex = 0,
            hasReceivedRemoteMessage = true,
        )

        val decrypted = tryDecryptWithSessionLocked(candidate, normal) ?: run {
            lastOlmDecryptFailureReason = "prekey_3dh_decrypt_fail"
            return null
        }

        // Promote new verified session to front of list (MRU)
        insertAndTrimOlmSessionLocked(acc, candidate)
        if (!matchedOtk.isFallback) {
            matchedOtk.usedAtMs = System.currentTimeMillis()
        } else {
            val (nextFbPriv, nextFbPub) = generateX25519KeyPair()
            val nextFbId = "fb_${acc.nextOneTimeKeySeq++}"
            // Keep old fallback key in oneTimeKeys buffer so simultaneous PreKey messages still decrypt
            matchedOtk.usedAtMs = System.currentTimeMillis()
            acc.oneTimeKeys[matchedOtk.keyId] = matchedOtk
            acc.fallbackKey = PersistedOneTimeKey(
                keyId = nextFbId,
                privateKeyB64 = encodeUnpaddedBase64(nextFbPriv),
                publicKeyB64 = encodeUnpaddedBase64(nextFbPub),
                uploaded = false,
                isFallback = true,
            )
        }
        return decrypted
    }

    private fun decryptOlmNormalMessageAgainstSessionsLocked(
        acc: PersistedOlmAccountState,
        senderCurveB64: String,
        rawNormal: ByteArray,
    ): ByteArray? {
        val normal = parseOlmNormalMessage(rawNormal) ?: run {
            lastOlmDecryptFailureReason = "normal_parse_fail(len=${rawNormal.size},v=${rawNormal.firstOrNull()?.toInt()?.and(0xFF)})"
            return null
        }
        val matchingSessions = acc.olmSessions.filter { it.peerIdentityCurveB64 == senderCurveB64 }
        if (matchingSessions.isEmpty()) {
            lastOlmDecryptFailureReason = "normal_no_session_for_sender"
            return null
        }
        for (session in matchingSessions) {
            val plain = tryDecryptWithSessionLocked(session, normal)
            if (plain != null) {
                insertAndTrimOlmSessionLocked(acc, session)
                return plain
            }
        }
        lastOlmDecryptFailureReason = "normal_decrypt_fail(sessions=${matchingSessions.size},len=${rawNormal.size})"
        return null
    }

    private fun tryDecryptWithSessionLocked(
        session: PersistedOlmSession,
        normal: ParsedOlmNormal,
    ): ByteArray? {
        val msgRatchetB64 = encodeUnpaddedBase64(normal.ratchetKeyPub32)
        if (normal.chainIndex > 2000) return null

        // Case A: Out-of-order message in skippedMessageKeys
        val skippedId = "$msgRatchetB64|${normal.chainIndex}"
        session.skippedMessageKeys[skippedId]?.let { savedMkB64 ->
            val mk = decodeUnpaddedBase64(savedMkB64)
            val plain = verifyAndDecryptOlmPayload(mk, normal)
            if (plain != null) {
                session.skippedMessageKeys.remove(skippedId)
                session.hasReceivedRemoteMessage = true
                return plain
            }
        }

        // Case B: Same receiving chain (msgRatchet == session.remoteRatchetPub)
        if (msgRatchetB64 == session.remoteRatchetPubB64 && session.recvChainKeyB64 != null) {
            if (normal.chainIndex < session.recvChainIndex) return null
            if (normal.chainIndex - session.recvChainIndex > 256) return null

            var ck = decodeUnpaddedBase64(session.recvChainKeyB64!!)
            var idx = session.recvChainIndex
            val stagedSkipped = LinkedHashMap<String, String>()
            while (idx < normal.chainIndex) {
                val skippedMk = hmacSha256(ck, byteArrayOf(0x01))
                stagedSkipped["$msgRatchetB64|$idx"] = encodeUnpaddedBase64(skippedMk)
                ck = hmacSha256(ck, byteArrayOf(0x02))
                idx++
            }
            val targetMk = hmacSha256(ck, byteArrayOf(0x01))
            val nextCk = hmacSha256(ck, byteArrayOf(0x02))

            val plain = verifyAndDecryptOlmPayload(targetMk, normal) ?: return null

            session.recvChainKeyB64 = encodeUnpaddedBase64(nextCk)
            session.recvChainIndex = normal.chainIndex + 1
            session.hasReceivedRemoteMessage = true
            commitSkippedKeys(session, stagedSkipped)
            return plain
        }

        // Case B2: Out-of-order normal message from a previous receiving ratchet chain
        val prevChain = session.previousRecvChains.firstOrNull { chain ->
            chain.ratchetPubB64 == msgRatchetB64 &&
                normal.chainIndex >= chain.chainIndex &&
                normal.chainIndex - chain.chainIndex <= 256
        }
        if (prevChain != null) {
            var prevCk = decodeUnpaddedBase64(prevChain.chainKeyB64)
            var prevIdx = prevChain.chainIndex
            val stagedSkipped = LinkedHashMap<String, String>()
            while (prevIdx < normal.chainIndex) {
                val skippedMk = hmacSha256(prevCk, byteArrayOf(0x01))
                stagedSkipped["$msgRatchetB64|$prevIdx"] = encodeUnpaddedBase64(skippedMk)
                prevCk = hmacSha256(prevCk, byteArrayOf(0x02))
                prevIdx++
            }
            val targetMk = hmacSha256(prevCk, byteArrayOf(0x01))
            val nextCk = hmacSha256(prevCk, byteArrayOf(0x02))
            val plain = verifyAndDecryptOlmPayload(targetMk, normal)
            if (plain != null) {
                prevChain.chainKeyB64 = encodeUnpaddedBase64(nextCk)
                prevChain.chainIndex = normal.chainIndex + 1
                session.hasReceivedRemoteMessage = true
                commitSkippedKeys(session, stagedSkipped)
                return plain
            }
        }

        // Case C: Remote party stepped their sending ratchet -> step our receiving root ratchet ("OLM_RATCHET")
        val ourRatchetPrivB64 = session.ourRatchetPrivB64 ?: return null
        if (normal.chainIndex > 256) return null
        val dh = x25519SharedSecret(decodeUnpaddedBase64(ourRatchetPrivB64), normal.ratchetKeyPub32)
        val prevRoot = decodeUnpaddedBase64(session.rootKeyB64)
        val derived64 = hkdfSha256(
            ikm = dh,
            salt = prevRoot,
            info = "OLM_RATCHET".toByteArray(Charsets.UTF_8),
            length = 64,
        )
        val nextRoot = derived64.copyOfRange(0, 32)
        var ck = derived64.copyOfRange(32, 64)
        var idx = 0
        val stagedSkipped = LinkedHashMap<String, String>()
        while (idx < normal.chainIndex) {
            val skippedMk = hmacSha256(ck, byteArrayOf(0x01))
            stagedSkipped["$msgRatchetB64|$idx"] = encodeUnpaddedBase64(skippedMk)
            ck = hmacSha256(ck, byteArrayOf(0x02))
            idx++
        }
        val targetMk = hmacSha256(ck, byteArrayOf(0x01))
        val nextCk = hmacSha256(ck, byteArrayOf(0x02))

        val plain = verifyAndDecryptOlmPayload(targetMk, normal) ?: return null

        // Preserve current receiving chain before stepping so out-of-order messages from the prior chain still decrypt
        val curRemoteRatchet = session.remoteRatchetPubB64
        val curRecvCk = session.recvChainKeyB64
        if (!curRemoteRatchet.isNullOrBlank() && !curRecvCk.isNullOrBlank() && curRemoteRatchet != msgRatchetB64) {
            session.previousRecvChains.removeAll { it.ratchetPubB64 == curRemoteRatchet }
            session.previousRecvChains.add(0, PersistedRecvChain(curRemoteRatchet, curRecvCk, session.recvChainIndex))
            while (session.previousRecvChains.size > 6) {
                session.previousRecvChains.removeAt(session.previousRecvChains.lastIndex)
            }
        }

        session.rootKeyB64 = encodeUnpaddedBase64(nextRoot)
        session.remoteRatchetPubB64 = msgRatchetB64
        session.recvChainKeyB64 = encodeUnpaddedBase64(nextCk)
        session.recvChainIndex = normal.chainIndex + 1
        // Clear sendChainKey so our next outbound message generates a fresh ratchet key & steps OLM_RATCHET
        session.sendChainKeyB64 = null
        session.sendChainIndex = 0
        session.hasReceivedRemoteMessage = true
        commitSkippedKeys(session, stagedSkipped)
        return plain
    }

    private fun commitSkippedKeys(session: PersistedOlmSession, additions: Map<String, String>) {
        if (additions.isEmpty()) return
        session.skippedMessageKeys.putAll(additions)
        while (session.skippedMessageKeys.size > 256) {
            val first = session.skippedMessageKeys.keys.firstOrNull() ?: break
            session.skippedMessageKeys.remove(first)
        }
    }

    private fun verifyAndDecryptOlmPayload(messageKey32: ByteArray, normal: ParsedOlmNormal): ByteArray? {
        return runCatching {
            val keys80 = hkdfSha256(
                ikm = messageKey32,
                salt = ByteArray(32),
                info = "OLM_KEYS".toByteArray(Charsets.UTF_8),
                length = 80,
            )
            val aesKey = keys80.copyOfRange(0, 32)
            val hmacKey = keys80.copyOfRange(32, 64)
            val iv = keys80.copyOfRange(64, 80)

            val mac8 = hmacSha256(hmacKey, normal.authenticatedBytes).copyOfRange(0, 8)
            if (!MessageDigest.isEqual(mac8, normal.expectedMac8)) return null

            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
            cipher.doFinal(normal.aesCiphertext)
        }.getOrNull()
    }

    private fun buildOlmNormalMessageBytes(
        ratchetPub32: ByteArray,
        chainIndex: Int,
        messageKey32: ByteArray,
        plainBytes: ByteArray,
    ): ByteArray {
        val keys80 = hkdfSha256(
            ikm = messageKey32,
            salt = ByteArray(32),
            info = "OLM_KEYS".toByteArray(Charsets.UTF_8),
            length = 80,
        )
        val aesKey = keys80.copyOfRange(0, 32)
        val hmacKey = keys80.copyOfRange(32, 64)
        val iv = keys80.copyOfRange(64, 80)

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
        val cipherBytes = cipher.doFinal(plainBytes)

        val out = ByteArrayOutputStream()
        out.write(0x03)
        out.write(0x0A)
        writeVarint(out, ratchetPub32.size)
        out.write(ratchetPub32)
        out.write(0x10)
        writeVarint(out, chainIndex)
        out.write(0x22)
        writeVarint(out, cipherBytes.size)
        out.write(cipherBytes)

        val payload = out.toByteArray()
        val mac8 = hmacSha256(hmacKey, payload).copyOfRange(0, 8)
        out.write(mac8)
        return out.toByteArray()
    }

    private fun buildOlmPreKeyMessageBytes(
        oneTimeKeyE_B: ByteArray,
        baseKeyE_A: ByteArray,
        identityKeyI_A: ByteArray,
        embeddedNormalMessage: ByteArray,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0x03)
        out.write(0x0A)
        writeVarint(out, oneTimeKeyE_B.size)
        out.write(oneTimeKeyE_B)
        out.write(0x12)
        writeVarint(out, baseKeyE_A.size)
        out.write(baseKeyE_A)
        out.write(0x1A)
        writeVarint(out, identityKeyI_A.size)
        out.write(identityKeyI_A)
        out.write(0x22)
        writeVarint(out, embeddedNormalMessage.size)
        out.write(embeddedNormalMessage)
        return out.toByteArray()
    }

    // --- Megolm Inbound & Outbound Group Encryption ---

    fun importSessionKey(
        roomId: String,
        sessionId: String,
        sessionKeyBase64: String,
        senderKey: String? = null,
        forwardingChain: List<String> = emptyList(),
        isVerified: Boolean = false,
        fromOnlineBackup: Boolean = false,
    ): Boolean {
        val parsed = parseMegolmSessionKey(sessionKeyBase64) ?: return false
        val cacheKey = "$roomId|$sessionId"
        val existing = parsedSessions[cacheKey]
        val prevMeta = sessionMeta[cacheKey]
        val resolvedSenderKey = senderKey?.takeIf { it.isNotBlank() } ?: prevMeta?.senderKey
        val resolvedChain = if (forwardingChain.isNotEmpty()) forwardingChain else prevMeta?.forwardingChain.orEmpty()
        val resolvedVerified = isVerified || (prevMeta?.isVerified == true)

        if (existing == null || parsed.initialIndex < existing.initialIndex) {
            val isStrictBetterIndex = existing != null && parsed.initialIndex < existing.initialIndex
            val nextBackedUp = if (isStrictBetterIndex) {
                fromOnlineBackup
            } else {
                fromOnlineBackup || (prevMeta?.backedUpOnline == true)
            }
            parsedSessions[cacheKey] = parsed
            rawSessionKeys[cacheKey] = sessionKeyBase64
            sessionMeta[cacheKey] = MegolmSessionMeta(
                senderKey = resolvedSenderKey,
                forwardingChain = resolvedChain,
                isVerified = resolvedVerified,
                backedUpOnline = nextBackedUp,
            )
            synchronized(olmLock) {
                val acc = olmAccount
                if (acc != null) {
                    if (!resolvedSenderKey.isNullOrBlank()) {
                        acc.inboundSessionSenderKeys[cacheKey] = resolvedSenderKey
                    }
                    if (fromOnlineBackup) {
                        acc.backedUpSessionIds.add(cacheKey)
                    } else if (isStrictBetterIndex) {
                        acc.backedUpSessionIds.remove(cacheKey)
                    }
                }
            }
        } else if (prevMeta == null ||
            (resolvedSenderKey != prevMeta.senderKey) ||
            (fromOnlineBackup && !prevMeta.backedUpOnline) ||
            (resolvedVerified && !prevMeta.isVerified)
        ) {
            val mergedBackedUp = fromOnlineBackup || (prevMeta?.backedUpOnline == true)
            sessionMeta[cacheKey] = MegolmSessionMeta(
                senderKey = resolvedSenderKey,
                forwardingChain = resolvedChain,
                isVerified = resolvedVerified,
                backedUpOnline = mergedBackedUp,
            )
            synchronized(olmLock) {
                val acc = olmAccount
                if (acc != null) {
                    if (!resolvedSenderKey.isNullOrBlank()) {
                        acc.inboundSessionSenderKeys[cacheKey] = resolvedSenderKey
                    }
                    if (mergedBackedUp) {
                        acc.backedUpSessionIds.add(cacheKey)
                    }
                }
            }
        }
        return true
    }

    fun exportAllSessionKeys(): Map<String, String> = HashMap(rawSessionKeys)

    fun restoreCachedSessionKeys(cached: Map<String, String>) {
        cached.forEach { (key, b64) ->
            val parts = key.split("|", limit = 2)
            if (parts.size == 2) {
                importSessionKey(parts[0], parts[1], b64)
            }
        }
    }

    fun sessionCount(): Int = parsedSessions.size

    fun megolmInitialIndex(roomId: String, sessionId: String): Int? =
        parsedSessions["$roomId|$sessionId"]?.initialIndex

    fun olmSessionCountForPeer(peerCurvePubB64: String): Int = synchronized(olmLock) {
        if (peerCurvePubB64.isBlank()) return 0
        olmAccount?.olmSessions?.count { it.peerIdentityCurveB64 == peerCurvePubB64 } ?: 0
    }

    fun buildCryptoDebugSnapshot(roomId: String): String = synchronized(olmLock) {
        val acc = olmAccount
        val inRoomCount = parsedSessions.keys.count { it.startsWith("$roomId|") }
        val unbackedUpCount = listUnbackedUpSessions().size
        val curveShort = acc?.identityCurvePubB64?.let {
            if (it.length > 20) "${it.take(12)}..${it.takeLast(6)}" else it
        } ?: "null"
        val edShort = acc?.signingEdPubB64?.let {
            if (it.length > 20) "${it.take(12)}..${it.takeLast(6)}" else it
        } ?: "null"
        val otkTotal = acc?.oneTimeKeys?.size ?: 0
        val otkUnused = acc?.oneTimeKeys?.values?.count { it.usedAtMs == 0L } ?: 0
        buildString {
            appendLine("deviceKeysUploaded=${acc?.deviceKeysUploaded ?: false}, crossSigned=${acc?.deviceCrossSigned ?: false}")
            appendLine("myCurvePub=$curveShort, myEdPub=$edShort")
            appendLine("olmSessions=${acc?.olmSessions?.size ?: 0}, otksTotal=$otkTotal, otksUnused=$otkUnused, hasFallback=${acc?.fallbackKey != null}, fallbackUploaded=${acc?.fallbackKey?.uploaded ?: false}")
            append("megolmTotal=${parsedSessions.size}, megolmInRoom=$inRoomCount, unbackedUp=$unbackedUpCount")
        }
    }

    fun clear() = synchronized(olmLock) {
        rawSessionKeys.clear()
        parsedSessions.clear()
        sessionMeta.clear()
        olmAccount = null
        lastOlmDecryptFailureReason = null
    }

    /**
     * Prepares (or reuses) an outbound Megolm session for `roomId` and returns the `m.room_key`
     * version 0x02 share payload along with the set of `"$userId|$deviceId"` already holding it.
     */
    fun prepareOutboundMegolmSession(roomId: String): OutboundMegolmSharePlan? = synchronized(olmLock) {
        val acc = olmAccount ?: return null
        var outbound = acc.outboundMegolmByRoom[roomId]
        val now = System.currentTimeMillis()
        if (outbound == null || outbound.messageIndex >= 100 || (now - outbound.createdAtMs) > 7L * 24 * 3600 * 1000L) {
            val parts = Array(4) { ByteArray(32).also { secureRandom.nextBytes(it) } }
            val (edSeed32, edPub32) = generateEd25519KeyPair()
            val sessionId = encodeUnpaddedBase64(edPub32)
            outbound = PersistedOutboundMegolm(
                roomId = roomId,
                sessionId = sessionId,
                messageIndex = 0,
                ratchetPartsB64 = parts.map { encodeUnpaddedBase64(it) },
                signingPrivSeedB64 = encodeUnpaddedBase64(edSeed32),
                signingPubKeyB64 = sessionId,
                createdAtMs = now,
            )
            acc.outboundMegolmByRoom[roomId] = outbound
            // Import into local inbound Megolm cache at index 0 so we always decrypt our own sent messages
            val exportedV1 = exportMegolmSessionKeyV1(0, parts, edPub32)
            importSessionKey(
                roomId = roomId,
                sessionId = sessionId,
                sessionKeyBase64 = exportedV1,
                senderKey = acc.identityCurvePubB64,
                isVerified = true,
                fromOnlineBackup = false,
            )
        }

        val currentParts = Array(4) { idx -> decodeUnpaddedBase64(outbound.ratchetPartsB64[idx]) }
        val edSeed32 = decodeUnpaddedBase64(outbound.signingPrivSeedB64)
        val edPub32 = decodeUnpaddedBase64(outbound.signingPubKeyB64)
        val sessionKeyV2B64 = exportMegolmSessionKeyV2(
            index = outbound.messageIndex,
            ratchetParts = currentParts,
            edSeed32 = edSeed32,
            edPub32 = edPub32,
        )
        val roomKeyContent = buildJsonObject {
            put("algorithm", JsonPrimitive("m.megolm.v1.aes-sha2"))
            put("room_id", JsonPrimitive(roomId))
            put("session_id", JsonPrimitive(outbound.sessionId))
            put("session_key", JsonPrimitive(sessionKeyV2B64))
        }
        OutboundMegolmSharePlan(
            roomId = roomId,
            sessionId = outbound.sessionId,
            roomKeyContent = roomKeyContent,
            alreadySharedDevices = HashSet(outbound.sharedWithDevices),
            needsOnlineBackup = !outbound.backedUpOnline,
        )
    }

    fun markMegolmSharedWithDevices(
        roomId: String,
        sessionId: String,
        deviceKeys: Collection<String>,
    ) = synchronized(olmLock) {
        val out = olmAccount?.outboundMegolmByRoom?.get(roomId) ?: return
        if (out.sessionId == sessionId) {
            out.sharedWithDevices.addAll(deviceKeys)
        }
    }

    fun markMegolmBackedUpOnline(roomId: String, sessionId: String) = synchronized(olmLock) {
        val acc = olmAccount
        val out = acc?.outboundMegolmByRoom?.get(roomId)
        if (out != null && out.sessionId == sessionId) {
            out.backedUpOnline = true
        }
        val cacheKey = "$roomId|$sessionId"
        acc?.backedUpSessionIds?.add(cacheKey)
        val prev = sessionMeta[cacheKey]
        if (prev != null) {
            sessionMeta[cacheKey] = prev.copy(backedUpOnline = true)
        } else {
            sessionMeta[cacheKey] = MegolmSessionMeta(backedUpOnline = true)
        }
    }

    fun listUnbackedUpSessions(): List<BackupCandidateSession> = synchronized(olmLock) {
        val acc = olmAccount
        val result = ArrayList<BackupCandidateSession>()
        parsedSessions.keys.forEach { cacheKey ->
            val sep = cacheKey.indexOf('|')
            if (sep <= 0 || sep >= cacheKey.length - 1) return@forEach
            val roomId = cacheKey.substring(0, sep)
            val sessionId = cacheKey.substring(sep + 1)
            val meta = sessionMeta[cacheKey]
            val outboundMatch = acc?.outboundMegolmByRoom?.get(roomId)?.takeIf { it.sessionId == sessionId }
            if (meta?.backedUpOnline == true && (outboundMatch == null || outboundMatch.backedUpOnline)) {
                return@forEach
            }
            val effectiveSenderKey = meta?.senderKey?.takeIf { it.isNotBlank() }
                ?: outboundMatch?.let { acc?.identityCurvePubB64 }
                ?: return@forEach
            result.add(
                BackupCandidateSession(
                    roomId = roomId,
                    sessionId = sessionId,
                    senderKey = effectiveSenderKey,
                    forwardingChain = meta?.forwardingChain.orEmpty(),
                    isVerified = (meta?.isVerified == true) || outboundMatch != null,
                )
            )
        }
        result
    }

    fun buildForwardedRoomKeyContent(roomId: String, sessionId: String): JsonObject? = synchronized(olmLock) {
        val cacheKey = "$roomId|$sessionId"
        val session = parsedSessions[cacheKey] ?: return null
        val edPub32 = session.signingPublicKey32 ?: return null
        val meta = sessionMeta[cacheKey]
        val acc = olmAccount
        val effectiveSenderKey = meta?.senderKey?.takeIf { it.isNotBlank() }
            ?: acc?.outboundMegolmByRoom?.get(roomId)?.takeIf { it.sessionId == sessionId }?.let { acc.identityCurvePubB64 }
            ?: return null
        val sessionKeyV1B64 = exportMegolmSessionKeyV1(session.initialIndex, session.ratchetParts, edPub32)
        val edB64 = encodeUnpaddedBase64(edPub32)
        buildJsonObject {
            put("algorithm", JsonPrimitive("m.megolm.v1.aes-sha2"))
            put("room_id", JsonPrimitive(roomId))
            put("session_id", JsonPrimitive(sessionId))
            put("session_key", JsonPrimitive(sessionKeyV1B64))
            put("sender_key", JsonPrimitive(effectiveSenderKey))
            put("sender_claimed_ed25519_key", JsonPrimitive(edB64))
            put(
                "forwarding_curve25519_key_chain",
                buildJsonArray {
                    meta?.forwardingChain.orEmpty().forEach { add(JsonPrimitive(it)) }
                }
            )
        }
    }

    fun invalidateOutboundMegolmSession(roomId: String) = synchronized(olmLock) {
        olmAccount?.outboundMegolmByRoom?.remove(roomId)
    }

    /**
     * Encrypts a Matrix room event (`m.room.message`, `m.reaction`, etc.) using the room's active
     * outbound Megolm session (`m.megolm.v1.aes-sha2`) and advances the ratchet by 1 step.
     */
    fun encryptMegolmEvent(
        roomId: String,
        innerType: String,
        innerContent: JsonObject,
    ): JsonObject? = synchronized(olmLock) {
        val acc = olmAccount ?: return null
        if (acc.outboundMegolmByRoom[roomId] == null) {
            prepareOutboundMegolmSession(roomId)
        }
        val outbound = acc.outboundMegolmByRoom[roomId] ?: return null
        val msgIndex = outbound.messageIndex
        val currentParts = Array(4) { idx -> decodeUnpaddedBase64(outbound.ratchetPartsB64[idx]) }
        val combinedRatchet = ByteArray(128)
        for (i in 0..3) {
            System.arraycopy(currentParts[i], 0, combinedRatchet, i * 32, 32)
        }

        val derived80 = hkdfSha256(
            ikm = combinedRatchet,
            salt = ByteArray(32),
            info = "MEGOLM_KEYS".toByteArray(Charsets.UTF_8),
            length = 80,
        )
        val aesKey = derived80.copyOfRange(0, 32)
        val hmacKey = derived80.copyOfRange(32, 64)
        val iv = derived80.copyOfRange(64, 80)

        val innerEvent = buildJsonObject {
            put("room_id", JsonPrimitive(roomId))
            put("type", JsonPrimitive(innerType))
            put("content", innerContent)
        }
        val plainBytes = innerEvent.toString().toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
        val cipherBytes = cipher.doFinal(plainBytes)

        val out = ByteArrayOutputStream()
        out.write(0x03)
        out.write(0x08)
        writeVarint(out, msgIndex)
        out.write(0x12)
        writeVarint(out, cipherBytes.size)
        out.write(cipherBytes)

        val payloadBytes = out.toByteArray()
        val mac8 = hmacSha256(hmacKey, payloadBytes).copyOfRange(0, 8)
        out.write(mac8)
        val bytesToSign = out.toByteArray()
        val sig64 = ed25519Sign(decodeUnpaddedBase64(outbound.signingPrivSeedB64), bytesToSign)
        out.write(sig64)
        val fullMegolmCiphertextB64 = encodeUnpaddedBase64(out.toByteArray())

        // Advance ratchet to msgIndex + 1
        val nextParts = advanceMegolmRatchet(currentParts, msgIndex, msgIndex + 1)
        outbound.ratchetPartsB64 = nextParts.map { encodeUnpaddedBase64(it) }
        outbound.messageIndex = msgIndex + 1

        buildJsonObject {
            put("algorithm", JsonPrimitive("m.megolm.v1.aes-sha2"))
            put("sender_key", JsonPrimitive(acc.identityCurvePubB64))
            put("ciphertext", JsonPrimitive(fullMegolmCiphertextB64))
            put("session_id", JsonPrimitive(outbound.sessionId))
            put("device_id", JsonPrimitive(acc.deviceId))
        }
    }

    /**
     * Encrypts a Megolm session (inbound or outbound) for `PUT /_matrix/client/v3/room_keys/keys`
     * using `m.megolm_backup.v1.curve25519-aes-sha2` so messages survive logout/re-login.
     */
    fun encryptOnlineBackupSession(
        backupPublicKeyB64: String,
        roomId: String,
        sessionId: String,
        senderKeyOverride: String? = null,
        forwardingChainOverride: List<String>? = null,
        isVerifiedOverride: Boolean? = null,
    ): JsonObject? = synchronized(olmLock) {
        val acc = olmAccount
        val cacheKey = "$roomId|$sessionId"
        val session = parsedSessions[cacheKey] ?: return null
        val meta = sessionMeta[cacheKey]
        val outboundMatch = acc?.outboundMegolmByRoom?.get(roomId)?.takeIf { it.sessionId == sessionId }
        val edPub32 = session.signingPublicKey32
            ?: outboundMatch?.let { decodeUnpaddedBase64(it.signingPubKeyB64) }
            ?: return null
        val effectiveSenderKey = senderKeyOverride?.takeIf { it.isNotBlank() }
            ?: meta?.senderKey?.takeIf { it.isNotBlank() }
            ?: outboundMatch?.let { acc?.identityCurvePubB64 }
            ?: return null
        val chain = forwardingChainOverride ?: meta?.forwardingChain.orEmpty()
        val isVerified = isVerifiedOverride ?: meta?.isVerified ?: (outboundMatch != null)
        val sessionKeyV1B64 = exportMegolmSessionKeyV1(session.initialIndex, session.ratchetParts, edPub32)

        val plainBackupPayload = buildJsonObject {
            put("algorithm", JsonPrimitive("m.megolm.v1.aes-sha2"))
            put(
                "forwarding_curve25519_key_chain",
                buildJsonArray {
                    chain.forEach { add(JsonPrimitive(it)) }
                }
            )
            put("sender_claimed_keys", buildJsonObject {
                put("ed25519", JsonPrimitive(encodeUnpaddedBase64(edPub32)))
            })
            put("sender_key", JsonPrimitive(effectiveSenderKey))
            put("session_key", JsonPrimitive(sessionKeyV1B64))
        }.toString().toByteArray(Charsets.UTF_8)

        val recipientPub = decodeUnpaddedBase64(backupPublicKeyB64)
        val (ephPriv, ephPub) = generateX25519KeyPair()
        val sharedSecret = x25519SharedSecret(ephPriv, recipientPub)

        val derived80 = hkdfSha256(
            ikm = sharedSecret,
            salt = ByteArray(32),
            info = ByteArray(0),
            length = 80,
        )
        val aesKey = derived80.copyOfRange(0, 32)
        val hmacKey = derived80.copyOfRange(32, 64)
        val iv = derived80.copyOfRange(64, 80)

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
        val ciphertext = cipher.doFinal(plainBackupPayload)
        // libolm & vodozemac compute 8-byte truncated HMAC-SHA-256 over empty input for m.megolm_backup.v1
        val mac8 = hmacSha256(hmacKey, ByteArray(0)).copyOfRange(0, 8)

        buildJsonObject {
            put("first_message_index", JsonPrimitive(session.initialIndex))
            put("forwarded_count", JsonPrimitive(chain.size))
            put("is_verified", JsonPrimitive(isVerified))
            put(
                "session_data",
                buildJsonObject {
                    put("ciphertext", JsonPrimitive(encodeUnpaddedBase64(ciphertext)))
                    put("ephemeral", JsonPrimitive(encodeUnpaddedBase64(ephPub)))
                    put("mac", JsonPrimitive(encodeUnpaddedBase64(mac8)))
                }
            )
        }
    }

    // --- EncryptedFile v2 (AES-256-CTR + SHA-256) ---

    /**
     * Encrypts attachment bytes per Matrix `EncryptedFile` v2 (`A256CTR`).
     */
    fun encryptAttachment(plainBytes: ByteArray): Pair<ByteArray, EncryptedFileInfo> {
        val aesKey32 = ByteArray(32).also { secureRandom.nextBytes(it) }
        // v2 IV: random top 8 bytes, zeroed bottom 8 bytes (64-bit big-endian block counter)
        val iv16 = ByteArray(16)
        val nonce8 = ByteArray(8).also { secureRandom.nextBytes(it) }
        System.arraycopy(nonce8, 0, iv16, 0, 8)

        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey32, "AES"), IvParameterSpec(iv16))
        val cipherBytes = cipher.doFinal(plainBytes)

        val sha256 = MessageDigest.getInstance("SHA-256").digest(cipherBytes)
        val info = EncryptedFileInfo(
            url = "",
            keyK = encodeUnpaddedBase64Url(aesKey32),
            iv = encodeUnpaddedBase64(iv16),
            sha256 = encodeUnpaddedBase64(sha256),
        )
        return cipherBytes to info
    }

    /**
     * Decrypts Matrix `EncryptedFile` v2 (`A256CTR`) ciphertext bytes and verifies SHA-256 if provided.
     */
    fun decryptAttachment(cipherBytes: ByteArray, info: EncryptedFileInfo): ByteArray {
        if (!info.sha256.isNullOrBlank()) {
            val expectedSha = decodeUnpaddedBase64(info.sha256)
            val actualSha = MessageDigest.getInstance("SHA-256").digest(cipherBytes)
            require(MessageDigest.isEqual(actualSha, expectedSha)) {
                "Mã băm SHA-256 của tệp đính kèm mã hóa không khớp."
            }
        }
        val aesKey32 = decodeUnpaddedBase64(info.keyK)
        val ivRaw = decodeUnpaddedBase64(info.iv)
        val iv16 = if (ivRaw.size == 16) ivRaw else ivRaw.copyOf(16)

        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey32, "AES"), IvParameterSpec(iv16))
        return cipher.doFinal(cipherBytes)
    }

    fun encryptedFileToJson(mxcUrl: String, info: EncryptedFileInfo): JsonObject = buildJsonObject {
        put("url", JsonPrimitive(mxcUrl))
        put(
            "key",
            buildJsonObject {
                put("alg", JsonPrimitive("A256CTR"))
                put("ext", JsonPrimitive(true))
                put("k", JsonPrimitive(info.keyK))
                put(
                    "key_ops",
                    buildJsonArray {
                        add(JsonPrimitive("encrypt"))
                        add(JsonPrimitive("decrypt"))
                    }
                )
                put("kty", JsonPrimitive("oct"))
            }
        )
        put("iv", JsonPrimitive(info.iv))
        if (!info.sha256.isNullOrBlank()) {
            put(
                "hashes",
                buildJsonObject {
                    put("sha256", JsonPrimitive(info.sha256))
                }
            )
        }
        put("v", JsonPrimitive("v2"))
    }

    // --- Secret Storage (SSSS) & Online Backup Decryption ---

    /**
     * Decodes a Matrix Recovery Key (Base58 with 0x8B 0x01 prefix & XOR parity byte, or Base64/Hex fallback)
     * into a raw 32-byte Secret Storage key.
     */
    fun decodeRecoveryKey(input: String): ByteArray {
        val cleaned = input.replace("\\s+".toRegex(), "").replace("-", "")
        if (cleaned.length == 64 && cleaned.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            return cleaned.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        }

        val decoded = decodeBase58(cleaned)
        if (decoded != null && decoded.size == 35 &&
            (decoded[0].toInt() and 0xFF) == 0x8B &&
            (decoded[1].toInt() and 0xFF) == 0x01
        ) {
            var parity = 0
            for (b in decoded) {
                parity = parity xor (b.toInt() and 0xFF)
            }
            require(parity == 0) { "Khóa khôi phục (Recovery Key) sai mã kiểm tra parity." }
            return decoded.copyOfRange(2, 34)
        }

        val b64 = runCatching { decodeUnpaddedBase64(cleaned) }.getOrNull()
        if (b64 != null && b64.size == 32) {
            return b64
        }

        throw IllegalArgumentException("Định dạng khóa khôi phục (Recovery Key) không hợp lệ.")
    }

    /**
     * Verifies the Secret Storage 32-byte key against m.secret_storage.key.<keyId> metadata if iv/mac present.
     */
    fun verifySecretStorageKey(rawKey32: ByteArray, keyMeta: JsonObject): Boolean {
        val ivB64 = keyMeta["iv"]?.jsonPrimitive?.content ?: return true
        val macB64 = keyMeta["mac"]?.jsonPrimitive?.content ?: return true
        return runCatching {
            val derived = hkdfSha256(
                ikm = rawKey32,
                salt = ByteArray(32),
                info = ByteArray(0),
                length = 64
            )
            val aesKey = derived.copyOfRange(0, 32)
            val hmacKey = derived.copyOfRange(32, 64)
            val iv = decodeUnpaddedBase64(ivB64)
            val expectedMac = decodeUnpaddedBase64(macB64)

            val cipher = Cipher.getInstance("AES/CTR/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
            val encryptedZeros = cipher.doFinal(ByteArray(32))
            val actualMac = hmacSha256(hmacKey, encryptedZeros)
            MessageDigest.isEqual(actualMac, expectedMac)
        }.getOrDefault(false)
    }

    /**
     * Decrypts an account_data secret (e.g., "m.megolm_backup.v1" or "m.cross_signing.self_signing")
     * stored in Matrix Secret Storage (SSSS).
     */
    fun decryptSecretStorageItem(
        rawKey32: ByteArray,
        secretName: String,
        encryptedEntry: JsonObject,
    ): String {
        val ivB64 = encryptedEntry["iv"]?.jsonPrimitive?.content
            ?: throw IllegalArgumentException("Thiếu trường iv trong Secret Storage.")
        val cipherB64 = encryptedEntry["ciphertext"]?.jsonPrimitive?.content
            ?: throw IllegalArgumentException("Thiếu trường ciphertext trong Secret Storage.")
        val macB64 = encryptedEntry["mac"]?.jsonPrimitive?.content
            ?: throw IllegalArgumentException("Thiếu trường mac trong Secret Storage.")

        val derived = hkdfSha256(
            ikm = rawKey32,
            salt = ByteArray(32),
            info = secretName.toByteArray(Charsets.UTF_8),
            length = 64
        )
        val aesKey = derived.copyOfRange(0, 32)
        val hmacKey = derived.copyOfRange(32, 64)

        val iv = decodeUnpaddedBase64(ivB64)
        val ciphertext = decodeUnpaddedBase64(cipherB64)
        val expectedMac = decodeUnpaddedBase64(macB64)

        val actualMac = hmacSha256(hmacKey, ciphertext)
        require(MessageDigest.isEqual(actualMac, expectedMac)) {
            "Khóa khôi phục không khớp với bản sao lưu khóa trên máy chủ."
        }

        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    /**
     * Decrypts a single backed-up session_data object from /_matrix/client/v3/room_keys/keys
     * using m.megolm_backup.v1.curve25519-aes-sha2 and returns the base64 Megolm session_key.
     */
    fun decryptOnlineBackupSession(
        backupPrivateKey32: ByteArray,
        sessionData: JsonObject,
    ): String? {
        return runCatching {
            val ephemeralPubKey = decodeUnpaddedBase64(
                sessionData["ephemeral"]?.jsonPrimitive?.content ?: return null
            )
            val ciphertext = decodeUnpaddedBase64(
                sessionData["ciphertext"]?.jsonPrimitive?.content ?: return null
            )
            val macBytes = decodeUnpaddedBase64(
                sessionData["mac"]?.jsonPrimitive?.content ?: return null
            )

            val sharedSecret = x25519SharedSecret(backupPrivateKey32, ephemeralPubKey)

            val derived = hkdfSha256(
                ikm = sharedSecret,
                salt = ByteArray(32),
                info = ByteArray(0),
                length = 80
            )
            val aesKey = derived.copyOfRange(0, 32)
            val hmacKey = derived.copyOfRange(32, 64)
            val iv = derived.copyOfRange(64, 80)

            // libolm & vodozemac (insecure-pk-encryption) compute HMAC-SHA-256 over an empty
            // byte array (ByteArray(0)) due to the historical Matrix m.megolm_backup.v1 spec bug;
            // accept both empty-input HMAC and ciphertext HMAC for full compatibility.
            val macLen = macBytes.size.coerceAtMost(32)
            val emptyMac = hmacSha256(hmacKey, ByteArray(0)).copyOfRange(0, macLen)
            val cipherMac = hmacSha256(hmacKey, ciphertext).copyOfRange(0, macLen)
            if (!MessageDigest.isEqual(emptyMac, macBytes) && !MessageDigest.isEqual(cipherMac, macBytes)) {
                return null
            }

            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
            val plainJson = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            val parsed = json.parseToJsonElement(plainJson).jsonObject
            parsed["session_key"]?.jsonPrimitive?.content
        }.getOrNull()
    }

    /**
     * Extracts the plaintext `message_index` varint (tag 0x08) from a Megolm v0x03 ciphertext
     * without needing the decryption key, allowing index-aware key recovery checks.
     */
    fun extractMegolmMessageIndex(ciphertextBase64: String): Int? = runCatching {
        val raw = decodeUnpaddedBase64(ciphertextBase64)
        if (raw.size < 80 || (raw[0].toInt() and 0xFF) != 0x03) return@runCatching null
        val payloadEnd = raw.size - 8 - 64
        var pos = 1
        var parsedIndex: Int? = null
        var hasCiphertext = false
        while (pos < payloadEnd) {
            val (tag, afterTag) = readVarint(raw, pos, payloadEnd)
            pos = afterTag
            when (tag) {
                0x08 -> {
                    val (v, nextPos) = readVarint(raw, pos, payloadEnd)
                    parsedIndex = v.takeIf { it >= 0 }
                    pos = nextPos
                }
                0x12 -> {
                    hasCiphertext = true
                    pos = skipProtobufField(raw, pos, payloadEnd, tag and 0x07) ?: return@runCatching null
                }
                else -> {
                    pos = skipProtobufField(raw, pos, payloadEnd, tag and 0x07) ?: return@runCatching null
                }
            }
        }
        parsedIndex ?: if (hasCiphertext) 0 else null
    }.getOrNull()

    /**
     * Decrypts an m.room.encrypted event with algorithm m.megolm.v1.aes-sha2.
     */
    fun decryptMegolmEvent(
        roomId: String,
        sessionId: String,
        ciphertextBase64: String,
    ): JsonObject? {
        val session = parsedSessions["$roomId|$sessionId"] ?: return null
        return runCatching {
            val raw = decodeUnpaddedBase64(ciphertextBase64)
            if (raw.size < 80 || (raw[0].toInt() and 0xFF) != 0x03) return null

            val payloadEnd = raw.size - 8 - 64
            val expectedMac8 = raw.copyOfRange(payloadEnd, payloadEnd + 8)
            val signature64 = raw.copyOfRange(payloadEnd + 8, raw.size)

            var pos = 1
            // Proto3 omits field 1 (message_index) when it equals 0 (e.g. vodozemac / matrix-sdk-crypto)
            var messageIndex = 0
            var aesCiphertext: ByteArray? = null

            while (pos < payloadEnd) {
                val (tag, afterTag) = readVarint(raw, pos, payloadEnd)
                pos = afterTag
                when (tag) {
                    0x08 -> {
                        val (v, nextPos) = readVarint(raw, pos, payloadEnd)
                        messageIndex = v
                        pos = nextPos
                    }
                    0x12 -> {
                        val (len, nextPos) = readVarint(raw, pos, payloadEnd)
                        if (nextPos + len > payloadEnd) return null
                        aesCiphertext = raw.copyOfRange(nextPos, nextPos + len)
                        pos = nextPos + len
                    }
                    else -> {
                        val wireType = tag and 0x07
                        pos = skipProtobufField(raw, pos, payloadEnd, wireType) ?: return null
                    }
                }
            }

            val cipherBytes = aesCiphertext ?: return null
            if (messageIndex < session.initialIndex) return null

            session.signingPublicKey32?.let { pub32 ->
                if (!ed25519Verify(pub32, raw.copyOfRange(0, payloadEnd + 8), signature64)) {
                    return null
                }
            }

            val ratchetAtIndex = advanceMegolmRatchet(
                initialParts = session.ratchetParts,
                fromIndex = session.initialIndex,
                toIndex = messageIndex
            )
            val combinedRatchet = ByteArray(128)
            for (i in 0..3) {
                System.arraycopy(ratchetAtIndex[i], 0, combinedRatchet, i * 32, 32)
            }

            val derived = hkdfSha256(
                ikm = combinedRatchet,
                salt = ByteArray(32),
                info = "MEGOLM_KEYS".toByteArray(Charsets.UTF_8),
                length = 80
            )
            val aesKey = derived.copyOfRange(0, 32)
            val hmacKey = derived.copyOfRange(32, 64)
            val iv = derived.copyOfRange(64, 80)

            val computedMac = hmacSha256(hmacKey, raw.copyOfRange(0, payloadEnd))
            if (!MessageDigest.isEqual(computedMac.copyOfRange(0, 8), expectedMac8)) {
                return null
            }

            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
            val plainBytes = cipher.doFinal(cipherBytes)
            json.parseToJsonElement(String(plainBytes, Charsets.UTF_8)).jsonObject
        }.getOrNull()
    }

    /**
     * Explains why a Megolm ciphertext failed to decrypt, for diagnostics and UI hints.
     */
    fun diagnoseMegolmDecryptFailure(
        roomId: String,
        sessionId: String,
        ciphertextBase64: String,
    ): String {
        val session = parsedSessions["$roomId|$sessionId"] ?: return "missing_session"
        return runCatching {
            val raw = decodeUnpaddedBase64(ciphertextBase64)
            if (raw.size < 80 || (raw[0].toInt() and 0xFF) != 0x03) return@runCatching "malformed_ciphertext"
            val payloadEnd = raw.size - 8 - 64
            val expectedMac8 = raw.copyOfRange(payloadEnd, payloadEnd + 8)
            val signature64 = raw.copyOfRange(payloadEnd + 8, raw.size)
            var pos = 1
            var messageIndex = 0
            var aesCiphertext: ByteArray? = null
            while (pos < payloadEnd) {
                val (tag, afterTag) = readVarint(raw, pos, payloadEnd)
                pos = afterTag
                when (tag) {
                    0x08 -> {
                        val (v, nextPos) = readVarint(raw, pos, payloadEnd)
                        messageIndex = v
                        pos = nextPos
                    }
                    0x12 -> {
                        val (len, nextPos) = readVarint(raw, pos, payloadEnd)
                        if (nextPos + len > payloadEnd) return@runCatching "malformed_ciphertext"
                        aesCiphertext = raw.copyOfRange(nextPos, nextPos + len)
                        pos = nextPos + len
                    }
                    else -> {
                        val wireType = tag and 0x07
                        pos = skipProtobufField(raw, pos, payloadEnd, wireType) ?: return@runCatching "malformed_ciphertext"
                    }
                }
            }
            if (aesCiphertext == null) return@runCatching "malformed_ciphertext"
            if (messageIndex < session.initialIndex) {
                return@runCatching "ratchet_index_too_high:have=${session.initialIndex}:need=$messageIndex"
            }
            session.signingPublicKey32?.let { pub32 ->
                if (!ed25519Verify(pub32, raw.copyOfRange(0, payloadEnd + 8), signature64)) {
                    return@runCatching "bad_signature"
                }
            }
            val ratchetAtIndex = advanceMegolmRatchet(
                initialParts = session.ratchetParts,
                fromIndex = session.initialIndex,
                toIndex = messageIndex,
            )
            val combinedRatchet = ByteArray(128)
            for (i in 0..3) {
                System.arraycopy(ratchetAtIndex[i], 0, combinedRatchet, i * 32, 32)
            }
            val hmacKey = hkdfSha256(
                ikm = combinedRatchet,
                salt = ByteArray(32),
                info = "MEGOLM_KEYS".toByteArray(Charsets.UTF_8),
                length = 80,
            ).copyOfRange(32, 64)
            val computedMac = hmacSha256(hmacKey, raw.copyOfRange(0, payloadEnd))
            if (!MessageDigest.isEqual(computedMac.copyOfRange(0, 8), expectedMac8)) {
                return@runCatching "bad_mac"
            }
            "decrypt_error"
        }.getOrDefault("malformed_ciphertext")
    }

    // --- Canonical JSON & Cryptographic Helpers ---

    fun signJsonObject(
        target: JsonObject,
        signerUserId: String,
        signerKeyId: String,
        ed25519Seed32: ByteArray,
    ): JsonObject {
        val strippedEntries = LinkedHashMap<String, JsonElement>()
        target.forEach { (k, v) ->
            if (k != "signatures" && k != "unsigned") {
                strippedEntries[k] = v
            }
        }
        val canonicalBytes = toCanonicalJson(JsonObject(strippedEntries)).toByteArray(Charsets.UTF_8)
        val sigB64 = encodeUnpaddedBase64(ed25519Sign(ed25519Seed32, canonicalBytes))

        val existingSigs = target["signatures"]?.jsonObject ?: JsonObject(emptyMap())
        val mergedUserSigs = LinkedHashMap<String, JsonElement>()
        existingSigs[signerUserId]?.jsonObject?.forEach { (k, v) -> mergedUserSigs[k] = v }
        mergedUserSigs[signerKeyId] = JsonPrimitive(sigB64)

        val mergedAllSigs = LinkedHashMap<String, JsonElement>()
        existingSigs.forEach { (u, v) -> mergedAllSigs[u] = v }
        mergedAllSigs[signerUserId] = JsonObject(mergedUserSigs)

        val finalEntries = LinkedHashMap<String, JsonElement>(target)
        finalEntries["signatures"] = JsonObject(mergedAllSigs)
        return JsonObject(finalEntries)
    }

    fun verifySignedJsonObject(
        target: JsonObject,
        signerUserId: String,
        signerKeyId: String,
        signerEd25519PubB64: String,
    ): Boolean {
        val sigB64 = target["signatures"]?.jsonObject
            ?.get(signerUserId)?.jsonObject
            ?.get(signerKeyId)?.jsonPrimitive?.content
            ?: return false
        val strippedEntries = LinkedHashMap<String, JsonElement>()
        target.forEach { (k, v) ->
            if (k != "signatures" && k != "unsigned") {
                strippedEntries[k] = v
            }
        }
        val canonicalBytes = toCanonicalJson(JsonObject(strippedEntries)).toByteArray(Charsets.UTF_8)
        val pub32 = runCatching { decodeUnpaddedBase64(signerEd25519PubB64) }.getOrNull() ?: return false
        val sig64 = runCatching { decodeUnpaddedBase64(sigB64) }.getOrNull() ?: return false
        return ed25519Verify(pub32, canonicalBytes, sig64)
    }

    fun verifyDeviceCrossSigningChain(
        userId: String,
        deviceId: String,
        deviceObj: JsonObject,
        selfSigningKeyObj: JsonObject?,
        masterKeyObj: JsonObject?,
    ): Boolean {
        if (deviceObj["user_id"]?.jsonPrimitive?.content != userId) return false
        if (deviceObj["device_id"]?.jsonPrimitive?.content != deviceId) return false

        val edKeyId = "ed25519:$deviceId"
        val deviceEdPub = deviceObj["keys"]?.jsonObject?.get(edKeyId)?.jsonPrimitive?.content ?: return false
        if (!verifySignedJsonObject(deviceObj, userId, edKeyId, deviceEdPub)) return false

        val ssk = selfSigningKeyObj ?: return false
        if (ssk["user_id"]?.jsonPrimitive?.content != userId) return false
        val sskUsages = ssk["usage"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content }.orEmpty()
        if (!sskUsages.contains("self_signing")) return false
        val (sskKeyId, sskPub) = ssk["keys"]?.jsonObject?.entries
            ?.firstOrNull { it.key.startsWith("ed25519:") }
            ?.let { it.key to it.value.jsonPrimitive.content }
            ?: return false
        if (!verifySignedJsonObject(deviceObj, userId, sskKeyId, sskPub)) return false

        val msk = masterKeyObj ?: return false
        if (msk["user_id"]?.jsonPrimitive?.content != userId) return false
        val mskUsages = msk["usage"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content }.orEmpty()
        if (!mskUsages.contains("master")) return false
        val (mskKeyId, mskPub) = msk["keys"]?.jsonObject?.entries
            ?.firstOrNull { it.key.startsWith("ed25519:") }
            ?.let { it.key to it.value.jsonPrimitive.content }
            ?: return false
        return verifySignedJsonObject(ssk, userId, mskKeyId, mskPub)
    }

    fun toCanonicalJson(element: JsonElement): String {
        val sb = StringBuilder()
        appendCanonicalJson(element, sb)
        return sb.toString()
    }

    private fun appendCanonicalJson(element: JsonElement, sb: StringBuilder) {
        when (element) {
            is JsonNull -> sb.append("null")
            is JsonPrimitive -> {
                if (element.isString) {
                    appendEscapedJsonString(element.content, sb)
                } else {
                    sb.append(element.content)
                }
            }
            is JsonArray -> {
                sb.append('[')
                element.forEachIndexed { idx, item ->
                    if (idx > 0) sb.append(',')
                    appendCanonicalJson(item, sb)
                }
                sb.append(']')
            }
            is JsonObject -> {
                sb.append('{')
                val sortedKeys = element.keys.sorted()
                sortedKeys.forEachIndexed { idx, key ->
                    if (idx > 0) sb.append(',')
                    appendEscapedJsonString(key, sb)
                    sb.append(':')
                    appendCanonicalJson(element.getValue(key), sb)
                }
                sb.append('}')
            }
        }
    }

    private fun appendEscapedJsonString(s: String, sb: StringBuilder) {
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code in 0x00..0x1F) {
                        sb.append("\\u")
                        sb.append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
    }

    fun generateX25519KeyPair(): Pair<ByteArray, ByteArray> {
        val priv = X25519PrivateKeyParameters(secureRandom)
        val pub = priv.generatePublicKey()
        return priv.encoded to pub.encoded
    }

    fun x25519PublicKey(privateKey32: ByteArray): ByteArray =
        X25519PrivateKeyParameters(privateKey32, 0).generatePublicKey().encoded

    fun x25519SharedSecret(privateKey32: ByteArray, publicKey32: ByteArray): ByteArray {
        val agreement = X25519Agreement()
        agreement.init(X25519PrivateKeyParameters(privateKey32, 0))
        val out = ByteArray(32)
        agreement.calculateAgreement(X25519PublicKeyParameters(publicKey32, 0), out, 0)
        return out
    }

    fun generateEd25519KeyPair(): Pair<ByteArray, ByteArray> {
        val priv = Ed25519PrivateKeyParameters(secureRandom)
        val pub = priv.generatePublicKey()
        return priv.encoded to pub.encoded
    }

    fun ed25519PublicKey(seed32: ByteArray): ByteArray =
        Ed25519PrivateKeyParameters(seed32, 0).generatePublicKey().encoded

    fun ed25519Sign(seed32: ByteArray, message: ByteArray): ByteArray {
        val signer = Ed25519Signer()
        signer.init(true, Ed25519PrivateKeyParameters(seed32, 0))
        signer.update(message, 0, message.size)
        return signer.generateSignature()
    }

    fun ed25519Verify(publicKey32: ByteArray, message: ByteArray, sig64: ByteArray): Boolean {
        if (publicKey32.size != 32 || sig64.size != 64) return false
        return runCatching {
            val verifier = Ed25519Signer()
            verifier.init(false, Ed25519PublicKeyParameters(publicKey32, 0))
            verifier.update(message, 0, message.size)
            verifier.verifySignature(sig64)
        }.getOrDefault(false)
    }

    private fun exportMegolmSessionKeyV1(
        index: Int,
        ratchetParts: Array<ByteArray>,
        edPub32: ByteArray,
    ): String {
        val buf = ByteBuffer.allocate(165).order(ByteOrder.BIG_ENDIAN)
        buf.put(0x01.toByte())
        buf.putInt(index)
        for (i in 0..3) buf.put(ratchetParts[i])
        buf.put(edPub32)
        return encodeUnpaddedBase64(buf.array())
    }

    private fun exportMegolmSessionKeyV2(
        index: Int,
        ratchetParts: Array<ByteArray>,
        edSeed32: ByteArray,
        edPub32: ByteArray,
    ): String {
        val body165 = ByteBuffer.allocate(165).order(ByteOrder.BIG_ENDIAN).apply {
            put(0x02.toByte())
            putInt(index)
            for (i in 0..3) put(ratchetParts[i])
            put(edPub32)
        }.array()
        val sig64 = ed25519Sign(edSeed32, body165)
        val total229 = ByteArray(229)
        System.arraycopy(body165, 0, total229, 0, 165)
        System.arraycopy(sig64, 0, total229, 165, 64)
        return encodeUnpaddedBase64(total229)
    }

    private fun parseMegolmSessionKey(base64Key: String): MegolmSessionData? {
        return runCatching {
            val bytes = decodeUnpaddedBase64(base64Key)
            val version = bytes[0].toInt() and 0xFF
            if ((version != 0x01 || bytes.size < 165) && (version != 0x02 || bytes.size < 229)) {
                return null
            }
            val edPub32 = bytes.copyOfRange(133, 165)
            if (version == 0x02) {
                val sig64 = bytes.copyOfRange(165, 229)
                if (!ed25519Verify(edPub32, bytes.copyOfRange(0, 165), sig64)) {
                    return null
                }
            }
            val initialIndex = ByteBuffer.wrap(bytes, 1, 4).order(ByteOrder.BIG_ENDIAN).int
            val parts = Array(4) { idx ->
                val start = 5 + idx * 32
                bytes.copyOfRange(start, start + 32)
            }
            MegolmSessionData(
                initialIndex = initialIndex,
                ratchetParts = parts,
                signingPublicKey32 = edPub32,
            )
        }.getOrNull()
    }

    private fun advanceMegolmRatchet(
        initialParts: Array<ByteArray>,
        fromIndex: Int,
        toIndex: Int,
    ): Array<ByteArray> {
        val r = Array(4) { initialParts[it].copyOf() }
        if (fromIndex == toIndex) return r

        val seed0 = byteArrayOf(0x00)
        val seed1 = byteArrayOf(0x01)
        val seed2 = byteArrayOf(0x02)
        val seed3 = byteArrayOf(0x03)

        var current = fromIndex

        if ((current ushr 24) < (toIndex ushr 24)) {
            val steps = (toIndex ushr 24) - (current ushr 24)
            repeat(steps) {
                r[3] = hmacSha256(r[0], seed3)
                r[2] = hmacSha256(r[0], seed2)
                r[1] = hmacSha256(r[0], seed1)
                r[0] = hmacSha256(r[0], seed0)
            }
            current = (toIndex ushr 24) shl 24
        }

        if ((current ushr 16) < (toIndex ushr 16)) {
            val steps = (toIndex ushr 16) - (current ushr 16)
            repeat(steps) {
                r[3] = hmacSha256(r[1], seed3)
                r[2] = hmacSha256(r[1], seed2)
                r[1] = hmacSha256(r[1], seed1)
            }
            current = (toIndex ushr 16) shl 16
        }

        if ((current ushr 8) < (toIndex ushr 8)) {
            val steps = (toIndex ushr 8) - (current ushr 8)
            repeat(steps) {
                r[3] = hmacSha256(r[2], seed3)
                r[2] = hmacSha256(r[2], seed2)
            }
            current = (toIndex ushr 8) shl 8
        }

        if (current < toIndex) {
            val steps = toIndex - current
            repeat(steps) {
                r[3] = hmacSha256(r[3], seed3)
            }
        }

        return r
    }

    private fun readVarint(bytes: ByteArray, startPos: Int, limit: Int): Pair<Int, Int> {
        var result = 0
        var shift = 0
        var pos = startPos
        while (pos < limit) {
            val b = bytes[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) break
            shift += 7
        }
        return result to pos
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while ((v and 0x7F.inv()) != 0) {
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.write(v and 0x7F)
    }

    private fun skipProtobufField(bytes: ByteArray, pos: Int, limit: Int, wireType: Int): Int? {
        return when (wireType) {
            0 -> readVarint(bytes, pos, limit).second
            1 -> (pos + 8).takeIf { it <= limit }
            2 -> {
                val (len, nextPos) = readVarint(bytes, pos, limit)
                (nextPos + len).takeIf { it <= limit }
            }
            5 -> (pos + 4).takeIf { it <= limit }
            else -> null
        }
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val actualSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prk = hmacSha256(actualSalt, ikm)
        val out = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, out, offset, copyLen)
            offset += copyLen
            counter++
        }
        return out
    }

    fun encodeUnpaddedBase64(bytes: ByteArray): String =
        Base64.getEncoder().withoutPadding().encodeToString(bytes)

    private fun encodeUnpaddedBase64(priv: ByteArray?, pub: ByteArray): String =
        encodeUnpaddedBase64(pub)

    fun encodeUnpaddedBase64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun decodeUnpaddedBase64(input: String): ByteArray {
        val normalized = input.trim().replace('-', '+').replace('_', '/')
        val pad = (4 - normalized.length % 4) % 4
        val padded = normalized + "=".repeat(pad)
        return Base64.getMimeDecoder().decode(padded)
    }

    private fun decodeBase58(input: String): ByteArray? {
        val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        if (input.isEmpty()) return null
        var num = BigInteger.ZERO
        val base = BigInteger.valueOf(58L)
        for (ch in input) {
            val digit = alphabet.indexOf(ch)
            if (digit < 0) return null
            num = num.multiply(base).add(BigInteger.valueOf(digit.toLong()))
        }
        val leadingZeros = input.takeWhile { it == '1' }.length
        val numBytes = num.toByteArray().let {
            if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it
        }
        return ByteArray(leadingZeros) + numBytes
    }
}
