package com.chguard.lochat.android

import androidx.compose.ui.graphics.Color
import com.chguard.lochat.android.data.AnimatedGifEncoder
import com.chguard.lochat.android.data.AnimatedStickerTranscoder
import com.chguard.lochat.android.data.GifFrame
import com.chguard.lochat.android.data.crypto.MatrixCryptoEngine
import com.chguard.lochat.android.data.model.MessageContent
import com.chguard.lochat.android.data.model.PresenceState
import com.chguard.lochat.android.data.model.RoomMember
import com.chguard.lochat.android.data.model.ScheduledMention
import com.chguard.lochat.android.data.model.ScheduledMessageItem
import com.chguard.lochat.android.data.model.ScheduledMessageStatus
import com.chguard.lochat.android.data.model.TimelineMessage
import com.chguard.lochat.android.data.model.formatPresenceStatusText
import com.chguard.lochat.android.data.model.isBareOfflinePresenceStub
import com.chguard.lochat.android.data.model.parseMatrixPresence
import com.chguard.lochat.android.data.model.resolvePresenceUi
import com.chguard.lochat.android.data.network.MatrixClientEngine
import com.chguard.lochat.android.service.AppUpdateManager
import com.chguard.lochat.android.service.ScheduledMessageManager
import com.chguard.lochat.android.ui.components.buildRichMessageText
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatrixE2eeAndMediaTest {

    @Test
    fun olm3dhAndDoubleRatchet_roundtripsPreKeyRepeatedPreKeyAndBidirectionalReplies() {
        val alice = MatrixCryptoEngine()
        val bob = MatrixCryptoEngine()

        alice.initializeOrRestoreOlmAccount("@alice:lochat.com", "ALICE_DEV", null)
        bob.initializeOrRestoreOlmAccount("@bob:lochat.com", "BOB_DEV", null)

        val bobOtks = bob.generateSignedOneTimeKeys(5)
        val firstOtkObj = bobOtks.entries.first().value.jsonObject
        val bobOtkPubB64 = firstOtkObj["key"]!!.jsonPrimitive.content

        // 1. Alice sends PreKey message #0 to Bob
        val roomKey1 = buildJsonObject {
            put("algorithm", JsonPrimitive("m.megolm.v1.aes-sha2"))
            put("room_id", JsonPrimitive("!room1:lochat.com"))
            put("session_id", JsonPrimitive("sess_1"))
            put("session_key", JsonPrimitive("dummy_key_1"))
        }
        val toBob0 = alice.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "BOB_DEV",
            recipientCurvePubB64 = bob.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = bobOtkPubB64,
            innerType = "m.room_key",
            innerContent = roomKey1,
        )
        assertNotNull(toBob0)

        // 2. Alice sends a SECOND PreKey message #1 before Bob has replied
        val roomKey2 = buildJsonObject {
            put("algorithm", JsonPrimitive("m.megolm.v1.aes-sha2"))
            put("room_id", JsonPrimitive("!room2:lochat.com"))
            put("session_id", JsonPrimitive("sess_2"))
            put("session_key", JsonPrimitive("dummy_key_2"))
        }
        val toBob1 = alice.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "BOB_DEV",
            recipientCurvePubB64 = bob.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = null,
            innerType = "m.room_key",
            innerContent = roomKey2,
        )
        assertNotNull(toBob1)

        val dec0 = bob.decryptOlmToDeviceEvent(toBob0!!, "@alice:lochat.com")
        assertNotNull(dec0)
        assertEquals("m.room_key", dec0!!["type"]?.jsonPrimitive?.content)
        assertEquals("sess_1", dec0["content"]?.jsonObject?.get("session_id")?.jsonPrimitive?.content)

        val dec1 = bob.decryptOlmToDeviceEvent(toBob1!!, "@alice:lochat.com")
        assertNotNull(dec1)
        assertEquals("sess_2", dec1!!["content"]?.jsonObject?.get("session_id")?.jsonPrimitive?.content)

        // 3. Bob replies to Alice (steps OLM_RATCHET -> Normal message type=1)
        val bobReply = bob.encryptOlmEventForDevice(
            recipientUserId = "@alice:lochat.com",
            recipientDeviceId = "ALICE_DEV",
            recipientCurvePubB64 = alice.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = alice.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = null,
            innerType = "m.room_key",
            innerContent = buildJsonObject { put("session_id", JsonPrimitive("bob_sess_1")) },
        )
        assertNotNull(bobReply)
        val decBobReply = alice.decryptOlmToDeviceEvent(bobReply!!, "@bob:lochat.com")
        assertNotNull(decBobReply)
        assertEquals("bob_sess_1", decBobReply!!["content"]?.jsonObject?.get("session_id")?.jsonPrimitive?.content)

        // 4. Alice sends another message after receiving Bob's reply (steps OLM_RATCHET -> Normal type=1)
        val aliceFollowUp = alice.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "BOB_DEV",
            recipientCurvePubB64 = bob.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = null,
            innerType = "m.room_key",
            innerContent = buildJsonObject { put("session_id", JsonPrimitive("alice_sess_3")) },
        )
        assertNotNull(aliceFollowUp)
        val decFollowUp = bob.decryptOlmToDeviceEvent(aliceFollowUp!!, "@alice:lochat.com")
        assertNotNull(decFollowUp)
        assertEquals("alice_sess_3", decFollowUp!!["content"]?.jsonObject?.get("session_id")?.jsonPrimitive?.content)
    }

    @Test
    fun megolmOutboundAndOlmKeyShare_decryptsAcrossMultipleMessagesAndOnlineBackup() {
        val sender = MatrixCryptoEngine()
        val receiver = MatrixCryptoEngine()
        sender.initializeOrRestoreOlmAccount("@sender:lochat.com", "SEND_DEV", null)
        receiver.initializeOrRestoreOlmAccount("@receiver:lochat.com", "RECV_DEV", null)

        val recvOtks = receiver.generateSignedOneTimeKeys(2)
        val recvOtkB64 = recvOtks.entries.first().value.jsonObject["key"]!!.jsonPrimitive.content

        val roomId = "!encrypted_room:lochat.com"
        val plan = sender.prepareOutboundMegolmSession(roomId)!!

        val olmRoomKeyMsg = sender.encryptOlmEventForDevice(
            recipientUserId = "@receiver:lochat.com",
            recipientDeviceId = "RECV_DEV",
            recipientCurvePubB64 = receiver.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = receiver.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = recvOtkB64,
            innerType = "m.room_key",
            innerContent = plan.roomKeyContent,
        )!!

        val decryptedRoomKeyEvent = receiver.decryptOlmToDeviceEvent(olmRoomKeyMsg, "@sender:lochat.com")!!
        val rkContent = decryptedRoomKeyEvent["content"]!!.jsonObject
        assertTrue(
            receiver.importSessionKey(
                roomId = rkContent["room_id"]!!.jsonPrimitive.content,
                sessionId = rkContent["session_id"]!!.jsonPrimitive.content,
                sessionKeyBase64 = rkContent["session_key"]!!.jsonPrimitive.content,
            )
        )

        for (i in 0 until 4) {
            val plainMsg = buildJsonObject {
                put("msgtype", JsonPrimitive("m.text"))
                put("body", JsonPrimitive("Xin chào E2EE #$i"))
            }
            val encryptedEv = sender.encryptMegolmEvent(roomId, "m.room.message", plainMsg)!!
            val decOnReceiver = receiver.decryptMegolmEvent(
                roomId = roomId,
                sessionId = encryptedEv["session_id"]!!.jsonPrimitive.content,
                ciphertextBase64 = encryptedEv["ciphertext"]!!.jsonPrimitive.content,
            )
            assertNotNull(decOnReceiver)
            assertEquals(
                "Xin chào E2EE #$i",
                decOnReceiver!!["content"]?.jsonObject?.get("body")?.jsonPrimitive?.content
            )
        }

        // Verify Online Key Backup encrypt -> decrypt roundtrip
        val (backupPriv32, backupPub32) = sender.generateX25519KeyPair()
        val backupEntry = sender.encryptOnlineBackupSession(
            backupPublicKeyB64 = sender.encodeUnpaddedBase64(backupPub32),
            roomId = roomId,
            sessionId = plan.sessionId,
        )!!
        val recoveredSessionKey = receiver.decryptOnlineBackupSession(
            backupPrivateKey32 = backupPriv32,
            sessionData = backupEntry["session_data"]!!.jsonObject,
        )
        assertNotNull(recoveredSessionKey)
    }

    @Test
    fun crossSigningSelfVerifyAndEncryptedAttachment_produceValidSignaturesAndPlaintext() {
        val engine = MatrixCryptoEngine()
        engine.initializeOrRestoreOlmAccount("@user:lochat.com", "ANDROID_DEV", null)

        val (selfSigningSeed32, selfSigningPub32) = engine.generateEd25519KeyPair()
        val selfSigningPubB64 = engine.encodeUnpaddedBase64(selfSigningPub32)

        val uploadPayload = engine.buildSelfSignedDeviceKeysUpload(selfSigningSeed32)!!
        val deviceObj = uploadPayload["@user:lochat.com"]!!.jsonObject["ANDROID_DEV"]!!.jsonObject
        val userSigs = deviceObj["signatures"]!!.jsonObject["@user:lochat.com"]!!.jsonObject

        assertTrue(userSigs.containsKey("ed25519:ANDROID_DEV"))
        assertTrue(userSigs.containsKey("ed25519:$selfSigningPubB64"))

        // Verify self-signing Ed25519 signature over canonical JSON
        val stripped = buildJsonObject {
            deviceObj.forEach { (k, v) ->
                if (k != "signatures" && k != "unsigned") put(k, v)
            }
        }
        val canonicalBytes = engine.toCanonicalJson(stripped).toByteArray(Charsets.UTF_8)
        val crossSigBytes = engine.decodeUnpaddedBase64(
            userSigs["ed25519:$selfSigningPubB64"]!!.jsonPrimitive.content
        )
        assertTrue(engine.ed25519Verify(selfSigningPub32, canonicalBytes, crossSigBytes))

        // Verify AES-256-CTR EncryptedFile v2 roundtrip
        val sampleImageBytes = ByteArray(4096) { idx -> (idx * 31 + 7).toByte() }
        val (cipherBytes, encInfo) = engine.encryptAttachment(sampleImageBytes)
        val decryptedBytes = engine.decryptAttachment(cipherBytes, encInfo)
        assertArrayEquals(sampleImageBytes, decryptedBytes)
    }

    @Test
    fun richHtmlFormatter_rendersHeadingsListsColorsMentionsAndLinksCleanly() {
        val html = """
            <h3>Thông báo hệ thống</h3>
            <p>Xin chào <a href="https://matrix.to/#/@me:lochat.com">Tôi</a> và <a href="https://matrix.to/#/@alice:lochat.com">Alice</a> cùng @room</p>
            <ul><li>Mục 1: <b>Quan trọng</b></li><li>Xem tại <a href="https://lochat.com/docs">Tài liệu</a></li></ul>
            <img src="mxc://lochat.com/abc123" alt="banner"/>
        """.trimIndent()

        val annotated = buildRichMessageText(
            body = "Fallback",
            formattedBody = html,
            myUserId = "@me:lochat.com",
            myDisplayName = "Tôi",
            isDark = false,
            criticalPillBg = Color(0xFFE02D3C),
            criticalPillFg = Color.White,
            linkColor = Color(0xFF2191FF),
            codeBg = Color(0xFFEDF1F5),
        )

        assertTrue(annotated.text.contains("Thông báo hệ thống"))
        assertTrue(annotated.text.contains("• Mục 1: Quan trọng"))
        assertTrue(annotated.text.contains("@room"))
        assertTrue(!annotated.text.contains("mxc://lochat.com/abc123"))

        val urls = annotated.getStringAnnotations("URL", 0, annotated.length)
        assertEquals(1, urls.size)
        assertEquals("https://lochat.com/docs", urls[0].item)

        val mentions = annotated.getStringAnnotations("MENTION", 0, annotated.length)
        assertEquals(2, mentions.size)
    }

    @Test
    fun lochatPermalinkMentionsQuotesAndCustomIdPriority_workWithoutLeakingRawUrls() {
        val members = listOf(
            RoomMember(
                userId = "@00abc999:lochat.com",
                displayName = "Quách Đại Ca",
                avatarMxc = "mxc://lochat.com/av_quach",
                customUsername = "quachdaica",
            ),
            RoomMember(
                userId = "@00noname:lochat.com",
                displayName = "00noname",
                customUsername = "bone_vip",
            ),
            RoomMember(
                userId = "@00randomonly:lochat.com",
                displayName = "Người Dùng Mới",
                customUsername = "",
            ),
        )

        // 1. Custom ID priority: handle returns @customUsername when set, and empty when unset (never raw @00randomonly)
        assertEquals("@quachdaica", members[0].handle)
        assertEquals("@bone_vip", members[1].handle)
        assertEquals("", members[2].handle)

        // 2. Old LoChat Desktop <a href="https://app.lochat.com/#/user/@..."> renders as MENTION pill + inline avatar, NEVER as URL
        val oldLochatHtml = """
            Báo cáo cho <a href="https://app.lochat.com/#/user/@00abc999:lochat.com">Quách Đại Ca</a> và <a href="https://lochat.com/#/user/%4000noname%3Alochat.com">00noname</a> nhé!
        """.trimIndent()

        val pillAnnotated = buildRichMessageText(
            body = "Fallback",
            formattedBody = oldLochatHtml,
            myUserId = "@me:lochat.com",
            myDisplayName = "Tôi",
            isDark = true,
            criticalPillBg = Color(0xFFE02D3C),
            criticalPillFg = Color.White,
            linkColor = Color(0xFF2191FF),
            codeBg = Color(0xFF1E262E),
            members = members,
            enableInlineAvatars = true,
        )

        val leakedUrls = pillAnnotated.getStringAnnotations("URL", 0, pillAnnotated.length)
        assertEquals(0, leakedUrls.size)

        val mentionHits = pillAnnotated.getStringAnnotations("MENTION", 0, pillAnnotated.length)
        assertEquals(2, mentionHits.size)
        assertEquals("@00abc999:lochat.com", mentionHits[0].item)
        assertEquals("@00noname:lochat.com", mentionHits[1].item)
        assertTrue(pillAnnotated.text.contains("bone_vip"))

        val avatarSlots = pillAnnotated.getStringAnnotations("INLINE_AVATAR_META", 0, pillAnnotated.length)
        assertEquals(2, avatarSlots.size)
        assertTrue(avatarSlots[0].item.contains("mxc://lochat.com/av_quach"))

        // 3. Quoting a message containing LoChat user links strips <mx-reply>, `> ` fallback, and raw URLs
        val rawQuotedBody = """
            > <@00abc999:lochat.com> Nhờ [Quách Đại Ca](https://app.lochat.com/#/user/@00abc999:lochat.com) duyệt
            Đã xử lý xong https://app.lochat.com/#/user/@00noname:lochat.com
        """.trimIndent()
        val cleaned = MatrixClientEngine.cleanBodyLinksAndMentions(rawQuotedBody) { uid ->
            members.firstOrNull { it.userId == uid }?.customHandle?.removePrefix("@") ?: uid
        }
        assertTrue(!cleaned.contains("https://app.lochat.com"))
        assertTrue(cleaned.contains("@bone_vip"))
    }

    @Test
    fun universalLinkifier_autoFillsBareDomainsNestedHtmlMarkdownEmailsAndSkipsMediaExtensions() {
        val html = """
            <b>Link nóng: https://sub.domain.club/test?a=1&amp;b=2</b>
            <span data-mx-color="#ff0000">Rút gọn bit.ly/abc_123 và promo.xyz/deal, kèo vip88.vip!</span>
            <strong><a href="https://lochat.com/p?x=1&amp;y=2">Bấm đây</a></strong>
            Gửi mail tới support@mediachat.online hoặc vào 192.168.1.10:8080/panel (xem thêm [Bảng Task](https://task.lochat.com/item?id=9)).
            Tệp ảnh photo.png và video clip.mp4 không phải link, nhưng t.me/addstickers/Capoo là link.
        """.trimIndent()

        val annotated = buildRichMessageText(
            body = "Fallback",
            formattedBody = html,
            myUserId = "@me:lochat.com",
            myDisplayName = "Tôi",
            isDark = true,
            criticalPillBg = Color(0xFFE02D3C),
            criticalPillFg = Color.White,
            linkColor = Color(0xFF2191FF),
            codeBg = Color(0xFF1E262E),
        )

        val urls = annotated.getStringAnnotations("URL", 0, annotated.length).map { it.item }
        assertTrue("Expected sub.domain.club decoded URL, got: $urls", urls.contains("https://sub.domain.club/test?a=1&b=2"))
        assertTrue("Expected bit.ly auto-prefixed URL, got: $urls", urls.contains("https://bit.ly/abc_123"))
        assertTrue("Expected promo.xyz auto-prefixed URL, got: $urls", urls.contains("https://promo.xyz/deal"))
        assertTrue("Expected vip88.vip auto-prefixed URL without trailing !, got: $urls", urls.contains("https://vip88.vip"))
        assertTrue("Expected nested <a> decoded URL, got: $urls", urls.contains("https://lochat.com/p?x=1&y=2"))
        assertTrue("Expected mailto URL, got: $urls", urls.contains("mailto:support@mediachat.online"))
        assertTrue("Expected IP:port URL, got: $urls", urls.contains("http://192.168.1.10:8080/panel"))
        assertTrue("Expected Markdown URL inside parens, got: $urls", urls.contains("https://task.lochat.com/item?id=9"))
        assertTrue("Expected t.me sticker URL, got: $urls", urls.contains("https://t.me/addstickers/Capoo"))
        assertTrue("Must not linkify photo.png", urls.none { it.contains("photo.png") })
        assertTrue("Must not linkify clip.mp4", urls.none { it.contains("clip.mp4") })

        // Email domain @mediachat.online must NEVER be mis-tagged as a MENTION pill
        val mentions = annotated.getStringAnnotations("MENTION", 0, annotated.length)
        assertEquals(0, mentions.size)
    }

    @Test
    fun olmSessionRetention_survivesMoreThan40UniquePeersAndPromotesMru() {
        val bob = MatrixCryptoEngine()
        bob.initializeOrRestoreOlmAccount("@bob:lochat.com", "BOB_DEV", null)
        val bobOtks = bob.generateSignedOneTimeKeys(60)
        val otkList = bobOtks.entries.map { it.value.jsonObject["key"]!!.jsonPrimitive.content }

        val peers = ArrayList<Pair<Int, MatrixCryptoEngine>>()
        for (i in 0 until 45) {
            val peer = MatrixCryptoEngine()
            peer.initializeOrRestoreOlmAccount("@peer$i:lochat.com", "DEV_$i", null)
            peers.add(i to peer)

            val preKeyMsg = peer.encryptOlmEventForDevice(
                recipientUserId = "@bob:lochat.com",
                recipientDeviceId = "BOB_DEV",
                recipientCurvePubB64 = bob.deviceCurve25519PublicKeyB64()!!,
                recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
                claimedOneTimeKeyB64 = otkList[i],
                innerType = "m.room_key",
                innerContent = buildJsonObject { put("session_id", JsonPrimitive("init_$i")) },
            )!!
            assertNotNull(bob.decryptOlmToDeviceEvent(preKeyMsg, "@peer$i:lochat.com"))

            // Bob replies so peer transitions out of PreKey mode onto Normal (type=1) Olm messages
            val bobReply = bob.encryptOlmEventForDevice(
                recipientUserId = "@peer$i:lochat.com",
                recipientDeviceId = "DEV_$i",
                recipientCurvePubB64 = peer.deviceCurve25519PublicKeyB64()!!,
                recipientEdPubB64 = peer.deviceEd25519PublicKeyB64()!!,
                claimedOneTimeKeyB64 = null,
                innerType = "m.dummy",
                innerContent = buildJsonObject {},
            )!!
            assertNotNull(peer.decryptOlmToDeviceEvent(bobReply, "@bob:lochat.com"))
        }

        // Oldest peer (#0) must NOT be evicted after 45 distinct peer sessions (previously evicted at 32!)
        val (_, peer0) = peers[0]
        val normalAfter45Peers = peer0.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "BOB_DEV",
            recipientCurvePubB64 = bob.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = null,
            innerType = "m.room_key",
            innerContent = buildJsonObject { put("session_id", JsonPrimitive("late_msg_from_peer0")) },
        )!!
        val decrypted = bob.decryptOlmToDeviceEvent(normalAfter45Peers, "@peer0:lochat.com")
        assertNotNull("Expected peer #0 Olm session to survive past 45 peers", decrypted)
        assertEquals(
            "late_msg_from_peer0",
            decrypted!!["content"]?.jsonObject?.get("session_id")?.jsonPrimitive?.content,
        )
    }

    @Test
    fun olmDoubleRatchet_decryptsOutOfOrderMessagesAcrossRatchetTurn() {
        val alice = MatrixCryptoEngine()
        val bob = MatrixCryptoEngine()
        alice.initializeOrRestoreOlmAccount("@alice:lochat.com", "ALICE", null)
        bob.initializeOrRestoreOlmAccount("@bob:lochat.com", "BOB", null)
        val bobOtk = bob.generateSignedOneTimeKeys(2).entries.first().value.jsonObject["key"]!!.jsonPrimitive.content

        // Initial PreKey message establishes session & Bob replies to give Alice a turn
        val m0 = alice.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "BOB",
            recipientCurvePubB64 = bob.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = bobOtk,
            innerType = "m.dummy",
            innerContent = buildJsonObject {},
        )!!
        assertNotNull(bob.decryptOlmToDeviceEvent(m0, "@alice:lochat.com"))

        val bobReply1 = bob.encryptOlmEventForDevice(
            recipientUserId = "@alice:lochat.com",
            recipientDeviceId = "ALICE",
            recipientCurvePubB64 = alice.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = alice.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = null,
            innerType = "m.dummy",
            innerContent = buildJsonObject {},
        )!!
        assertNotNull(alice.decryptOlmToDeviceEvent(bobReply1, "@bob:lochat.com"))

        // Alice steps to ratchet R_A1 and encrypts 2 messages (seq0 = delayed, seq1 = delivered)
        val aR1_msg0 = alice.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "BOB",
            recipientCurvePubB64 = bob.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = null,
            innerType = "m.room_key",
            innerContent = buildJsonObject { put("session_id", JsonPrimitive("delayed_prior_chain_key")) },
        )!!
        val aR1_msg1 = alice.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "BOB",
            recipientCurvePubB64 = bob.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = null,
            innerType = "m.dummy",
            innerContent = buildJsonObject {},
        )!!

        // Suppose only aR1_msg1 reached Bob, then Bob replied and Alice stepped to ratchet R_A2
        assertNotNull(bob.decryptOlmToDeviceEvent(aR1_msg1, "@alice:lochat.com"))
        val bobReply2 = bob.encryptOlmEventForDevice(
            recipientUserId = "@alice:lochat.com",
            recipientDeviceId = "ALICE",
            recipientCurvePubB64 = alice.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = alice.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = null,
            innerType = "m.dummy",
            innerContent = buildJsonObject {},
        )!!
        assertNotNull(alice.decryptOlmToDeviceEvent(bobReply2, "@bob:lochat.com"))

        val aR2_msg0 = alice.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "BOB",
            recipientCurvePubB64 = bob.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = null,
            innerType = "m.dummy",
            innerContent = buildJsonObject {},
        )!!
        assertNotNull(bob.decryptOlmToDeviceEvent(aR2_msg0, "@alice:lochat.com"))

        // Now delayed aR1_msg0 finally arrives AFTER Bob's active recvRatchet already turned to R_A2!
        val recoveredPrior = bob.decryptOlmToDeviceEvent(aR1_msg0, "@alice:lochat.com")
        assertNotNull("Expected previousRecvChains + skippedMessageKeys to decrypt delayed R_A1 message", recoveredPrior)
        assertEquals(
            "delayed_prior_chain_key",
            recoveredPrior!!["content"]?.jsonObject?.get("session_id")?.jsonPrimitive?.content,
        )
    }

    @Test
    fun olmWedgedRecoveryAndMegolmIndexCheck_workCorrectly() {
        val alice = MatrixCryptoEngine()
        val bob = MatrixCryptoEngine()
        alice.initializeOrRestoreOlmAccount("@alice:lochat.com", "ALICE", null)
        bob.initializeOrRestoreOlmAccount("@bob:lochat.com", "BOB", null)

        val bobOtks = bob.generateSignedOneTimeKeys(3).entries.map {
            it.value.jsonObject["key"]!!.jsonPrimitive.content
        }
        val aliceOtks = alice.generateSignedOneTimeKeys(3).entries.map {
            it.value.jsonObject["key"]!!.jsonPrimitive.content
        }

        // Bob establishes a fresh forced PreKey m.dummy recovery to Alice (unwedges Alice -> Bob)
        val dummyPreKey = bob.encryptOlmEventForDevice(
            recipientUserId = "@alice:lochat.com",
            recipientDeviceId = "ALICE",
            recipientCurvePubB64 = alice.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = alice.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = aliceOtks[0],
            innerType = "m.dummy",
            innerContent = buildJsonObject {},
            forceNewPreKeySession = true,
        )!!
        val decDummy = alice.decryptOlmToDeviceEvent(dummyPreKey, "@bob:lochat.com")
        assertNotNull(decDummy)
        assertEquals("m.dummy", decDummy!!["type"]?.jsonPrimitive?.content)

        // Alice replies via normal ratchet -> Bob receives it (unwedged!)
        val aliceReKey = alice.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "BOB",
            recipientCurvePubB64 = bob.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = bobOtks[0],
            innerType = "m.room_key",
            innerContent = buildJsonObject { put("session_id", JsonPrimitive("unwedged_key")) },
        )!!
        assertNotNull(bob.decryptOlmToDeviceEvent(aliceReKey, "@alice:lochat.com"))

        // Verify Megolm message index check catches partial sessions whose initialIndex > locked message index
        val roomId = "!idx_check:lochat.com"
        val plan0 = alice.prepareOutboundMegolmSession(roomId)!!
        val enc0 = alice.encryptMegolmEvent(roomId, "m.room.message", buildJsonObject { put("body", JsonPrimitive("msg0")) })!!
        val enc1 = alice.encryptMegolmEvent(roomId, "m.room.message", buildJsonObject { put("body", JsonPrimitive("msg1")) })!!
        assertEquals(0, bob.extractMegolmMessageIndex(enc0["ciphertext"]!!.jsonPrimitive.content))
        assertEquals(1, bob.extractMegolmMessageIndex(enc1["ciphertext"]!!.jsonPrimitive.content))

        // Share key only starting after enc0 & enc1 (i.e. at initialIndex = 2)
        val plan1 = alice.prepareOutboundMegolmSession(roomId)!!
        val enc2 = alice.encryptMegolmEvent(roomId, "m.room.message", buildJsonObject { put("body", JsonPrimitive("msg2")) })!!
        assertEquals(2, bob.extractMegolmMessageIndex(enc2["ciphertext"]!!.jsonPrimitive.content))

        val partialReceiver = MatrixCryptoEngine()
        partialReceiver.initializeOrRestoreOlmAccount("@bob:lochat.com", "BOB2", null)
        val partialOtk = partialReceiver.generateSignedOneTimeKeys(1).entries.first()
            .value.jsonObject["key"]!!.jsonPrimitive.content
        val partialKeyOlm = alice.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "BOB2",
            recipientCurvePubB64 = partialReceiver.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = partialReceiver.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = partialOtk,
            innerType = "m.room_key",
            innerContent = plan1.roomKeyContent,
        )!!
        val partialRk = partialReceiver.decryptOlmToDeviceEvent(partialKeyOlm, "@alice:lochat.com")!!["content"]!!.jsonObject
        partialReceiver.importSessionKey(
            roomId = roomId,
            sessionId = plan0.sessionId,
            sessionKeyBase64 = partialRk["session_key"]!!.jsonPrimitive.content,
        )
        assertFalse(partialReceiver.hasMegolmSessionForIndex(roomId, plan0.sessionId, 0))
        assertFalse(partialReceiver.hasMegolmSessionForIndex(roomId, plan0.sessionId, 1))
        assertTrue(partialReceiver.hasMegolmSessionForIndex(roomId, plan0.sessionId, 2))
    }

    @Test
    fun scheduledMessageModel_serializesRoundTripAndBuildsIdempotentTxnId() {
        val codec = Json { ignoreUnknownKeys = true }
        val original = ScheduledMessageItem(
            id = "req_9f2a",
            roomId = "!room_abc:lochat.com",
            roomName = "Team Ops",
            text = "Nhớ gửi báo cáo @Quách nhé",
            mentions = listOf(
                ScheduledMention(userId = "@00quach:lochat.com", displayName = "Quách", isRoomMention = false),
            ),
            replyToEventId = "\$ev_parent",
            replyToSenderName = "Quách",
            replyToBody = "Khi nào nộp?",
            scheduledAtMs = 1_800_000_000_000L,
            createdAtMs = 1_799_999_000_000L,
            status = ScheduledMessageStatus.PENDING,
        )
        val encoded = codec.encodeToString(listOf(original))
        val decoded = codec.decodeFromString<List<ScheduledMessageItem>>(encoded)
        assertEquals(1, decoded.size)
        assertEquals(original, decoded.first())
        assertEquals("sched_req_9f2a", "sched_${decoded.first().id}")
    }

    private fun testHkdfSha256(ikm: ByteArray, info: String, length: Int): ByteArray {
        val prkMac = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(ByteArray(32), "HmacSHA256"))
        }
        val prk = prkMac.doFinal(ikm)
        val out = ByteArrayOutputStream()
        var t = ByteArray(0)
        var counter = 1
        while (out.size() < length) {
            val mac = Mac.getInstance("HmacSHA256").apply {
                init(SecretKeySpec(prk, "HmacSHA256"))
            }
            mac.update(t)
            mac.update(info.toByteArray(Charsets.UTF_8))
            mac.update(counter.toByte())
            t = mac.doFinal()
            out.write(t)
            counter++
        }
        return out.toByteArray().copyOf(length)
    }

    private fun testHmacSha256(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(key, "HmacSHA256"))
        }.doFinal(data)

    private fun writeVarintTest(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while ((v and 0x7F.inv()) != 0) {
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.write(v and 0x7F)
    }

    @Test
    fun protobuf3OmittedZeroIndex_decryptsOlmNormalAndMegolmIndexZero() {
        val alice = MatrixCryptoEngine()
        val bob = MatrixCryptoEngine()
        alice.initializeOrRestoreOlmAccount("@alice:lochat.com", "ALICE", null)
        bob.initializeOrRestoreOlmAccount("@bob:lochat.com", "BOB", null)

        // 1. Megolm ciphertext at index 0 WITHOUT tag 0x08 0x00 (vodozemac Protobuf3 format)
        val ratchetParts = Array(4) { i -> ByteArray(32) { b -> ((i + 1) * 17 + b).toByte() } }
        val edSeed = ByteArray(32) { i -> (0x41 + i).toByte() }
        val edPriv = Ed25519PrivateKeyParameters(edSeed, 0)
        val edPub = edPriv.generatePublicKey().encoded

        val v1KeyBytes = ByteBuffer.allocate(165).order(ByteOrder.BIG_ENDIAN).apply {
            put(0x01.toByte())
            putInt(0)
            ratchetParts.forEach { put(it) }
            put(edPub)
        }.array()
        val roomId = "!proto3:lochat.com"
        val sessionId = bob.encodeUnpaddedBase64(edPub)
        assertTrue(bob.importSessionKey(roomId, sessionId, bob.encodeUnpaddedBase64(v1KeyBytes)))

        val combinedRatchet = ByteArray(128)
        for (i in 0..3) System.arraycopy(ratchetParts[i], 0, combinedRatchet, i * 32, 32)
        val megolmKeys = testHkdfSha256(combinedRatchet, "MEGOLM_KEYS", 80)
        val plainEventJson = """{"room_id":"$roomId","type":"m.room.message","content":{"msgtype":"m.text","body":"proto3 omitted zero"}}"""
            .toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(megolmKeys.copyOfRange(0, 32), "AES"), IvParameterSpec(megolmKeys.copyOfRange(64, 80)))
        val megolmAesBytes = cipher.doFinal(plainEventJson)

        val payloadOut = ByteArrayOutputStream().apply {
            write(0x03)
            // Omit tag 0x08 0x00 intentionally to match vodozemac Proto3 wire encoding
            write(0x12)
            writeVarintTest(this, megolmAesBytes.size)
            write(megolmAesBytes)
        }
        val payloadBytes = payloadOut.toByteArray()
        val mac8 = testHmacSha256(megolmKeys.copyOfRange(32, 64), payloadBytes).copyOfRange(0, 8)
        payloadOut.write(mac8)
        val toSign = payloadOut.toByteArray()
        val signer = Ed25519Signer().apply {
            init(true, edPriv)
            update(toSign, 0, toSign.size)
        }
        payloadOut.write(signer.generateSignature())
        val vodozemacMegolmB64 = bob.encodeUnpaddedBase64(payloadOut.toByteArray())

        assertEquals(0, bob.extractMegolmMessageIndex(vodozemacMegolmB64))
        val decMegolm = bob.decryptMegolmEvent(roomId, sessionId, vodozemacMegolmB64)
        assertNotNull(decMegolm)
        assertEquals("proto3 omitted zero", decMegolm!!["content"]!!.jsonObject["body"]!!.jsonPrimitive.content)

        // Diagnostics check: unknown session & index too high
        assertEquals("missing_session", bob.diagnoseMegolmDecryptFailure(roomId, "unknown_sid", vodozemacMegolmB64))
        val advPart3 = testHmacSha256(ratchetParts[3], byteArrayOf(0x03))
        val index1KeyBytes = ByteBuffer.allocate(165).order(ByteOrder.BIG_ENDIAN).apply {
            put(0x01.toByte())
            putInt(1)
            put(ratchetParts[0])
            put(ratchetParts[1])
            put(ratchetParts[2])
            put(advPart3)
            put(edPub)
        }.array()
        val higherSessionReceiver = MatrixCryptoEngine()
        assertTrue(higherSessionReceiver.importSessionKey(roomId, sessionId, bob.encodeUnpaddedBase64(index1KeyBytes)))
        assertEquals(
            "ratchet_index_too_high:have=1:need=0",
            higherSessionReceiver.diagnoseMegolmDecryptFailure(roomId, sessionId, vodozemacMegolmB64),
        )

        // 2. Olm Normal message at chain_index 0 WITHOUT tag 0x10 0x00 (vodozemac Proto3 format)
        val bobOtks = bob.generateSignedOneTimeKeys(1)
        val bobOtk = bobOtks.entries.first().value.jsonObject["key"]!!.jsonPrimitive.content
        val setupPreKey = alice.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "BOB",
            recipientCurvePubB64 = bob.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = bobOtk,
            innerType = "m.dummy",
            innerContent = buildJsonObject {},
        )!!
        assertNotNull(bob.decryptOlmToDeviceEvent(setupPreKey, "@alice:lochat.com"))

        // Configure a deterministic recvChainIndex = 0 on bob's restored Olm state and decrypt omitted 0x10 0x00 Normal msg
        val bobStateObj = Json.parseToJsonElement(bob.exportOlmStateJson()!!).jsonObject
        val recvChainKey = ByteArray(32) { i -> (0x21 + i).toByte() }
        val recvChainKeyB64 = bob.encodeUnpaddedBase64(recvChainKey)
        val session0 = bobStateObj["olmSessions"]!!.let {
            Json.parseToJsonElement(it.toString())
        }.let { arr ->
            val firstObj = arr.let { el -> (el as kotlinx.serialization.json.JsonArray).first().jsonObject }
            val modified = LinkedHashMap(firstObj)
            modified["recvChainIndex"] = JsonPrimitive(0)
            modified["recvChainKeyB64"] = JsonPrimitive(recvChainKeyB64)
            kotlinx.serialization.json.JsonObject(modified)
        }
        val remoteRatchetPub32 = bob.decodeUnpaddedBase64(session0["remoteRatchetPubB64"]!!.jsonPrimitive.content)
        val patchedState = LinkedHashMap(bobStateObj).apply {
            this["olmSessions"] = kotlinx.serialization.json.buildJsonArray { add(session0) }
        }
        val bobRestored = MatrixCryptoEngine()
        assertFalse(bobRestored.initializeOrRestoreOlmAccount("@bob:lochat.com", "BOB", kotlinx.serialization.json.JsonObject(patchedState).toString()))

        val msgKey = testHmacSha256(recvChainKey, byteArrayOf(0x01))
        val olmKeys80 = testHkdfSha256(msgKey, "OLM_KEYS", 80)
        val olmPlain = buildJsonObject {
            put("sender", JsonPrimitive("@alice:lochat.com"))
            put("recipient", JsonPrimitive("@bob:lochat.com"))
            put("type", JsonPrimitive("m.room_key"))
            put("content", buildJsonObject { put("session_id", JsonPrimitive("vodo_olm_0")) })
        }.toString().toByteArray(Charsets.UTF_8)
        val olmCipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        olmCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(olmKeys80.copyOfRange(0, 32), "AES"), IvParameterSpec(olmKeys80.copyOfRange(64, 80)))
        val olmAesBytes = olmCipher.doFinal(olmPlain)

        val olmOut = ByteArrayOutputStream().apply {
            write(0x03)
            write(0x0A)
            writeVarintTest(this, remoteRatchetPub32.size)
            write(remoteRatchetPub32)
            // Omit tag 0x10 0x00 intentionally (chain_index = 0 in Proto3)
            write(0x22)
            writeVarintTest(this, olmAesBytes.size)
            write(olmAesBytes)
        }
        val olmPayload = olmOut.toByteArray()
        olmOut.write(testHmacSha256(olmKeys80.copyOfRange(32, 64), olmPayload).copyOfRange(0, 8))
        val olmEnvelope = buildJsonObject {
            put("algorithm", JsonPrimitive("m.olm.v1.curve25519-aes-sha2"))
            put("sender_key", JsonPrimitive(alice.deviceCurve25519PublicKeyB64()!!))
            put(
                "ciphertext",
                buildJsonObject {
                    put(
                        bobRestored.deviceCurve25519PublicKeyB64()!!,
                        buildJsonObject {
                            put("type", JsonPrimitive(1))
                            put("body", JsonPrimitive(bob.encodeUnpaddedBase64(olmOut.toByteArray())))
                        }
                    )
                }
            )
        }
        val decryptedOlm = bobRestored.decryptOlmToDeviceEvent(olmEnvelope, "@alice:lochat.com")
        assertNotNull(decryptedOlm)
        assertEquals("vodo_olm_0", decryptedOlm!!["content"]!!.jsonObject["session_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun inboundMegolmSession_encryptsForOnlineBackupWithAuthenticSenderKeyAndTracksBackupFlag() {
        val alice = MatrixCryptoEngine()
        val receiver = MatrixCryptoEngine()
        val afterRelogin = MatrixCryptoEngine()

        alice.initializeOrRestoreOlmAccount("@alice:lochat.com", "ALICE", null)
        receiver.initializeOrRestoreOlmAccount("@bob:lochat.com", "BOB1", null)
        afterRelogin.initializeOrRestoreOlmAccount("@bob:lochat.com", "BOB2", null)

        val roomId = "!relogin_room:lochat.com"
        val plan = alice.prepareOutboundMegolmSession(roomId)!!
        val encMsg = alice.encryptMegolmEvent(
            roomId,
            "m.room.message",
            buildJsonObject {
                put("msgtype", JsonPrimitive("m.text"))
                put("body", JsonPrimitive("tin nhan truoc khi dang xuat"))
            },
        )!!
        val aliceCurve = alice.deviceCurve25519PublicKeyB64()!!
        val sessionKey = plan.roomKeyContent["session_key"]!!.jsonPrimitive.content

        // Receiver imports Alice's inbound key (simulating m.room_key over Olm)
        assertTrue(
            receiver.importSessionKey(
                roomId = roomId,
                sessionId = plan.sessionId,
                sessionKeyBase64 = sessionKey,
                senderKey = aliceCurve,
                isVerified = false,
                fromOnlineBackup = false,
            )
        )
        val unbackedUp = receiver.listUnbackedUpSessions()
        assertTrue(unbackedUp.any { it.roomId == roomId && it.sessionId == plan.sessionId && it.senderKey == aliceCurve })

        val (backupPriv32, backupPub32) = receiver.generateX25519KeyPair()
        val backupPubB64 = receiver.encodeUnpaddedBase64(backupPub32)
        val backupPayload = receiver.encryptOnlineBackupSession(
            backupPublicKeyB64 = backupPubB64,
            roomId = roomId,
            sessionId = plan.sessionId,
        )!!
        assertFalse(backupPayload["is_verified"]!!.jsonPrimitive.booleanOrNull ?: true)
        assertEquals(0, backupPayload["forwarded_count"]!!.jsonPrimitive.intOrNull)

        receiver.markMegolmBackedUpOnline(roomId, plan.sessionId)
        assertFalse(receiver.listUnbackedUpSessions().any { it.sessionId == plan.sessionId })

        // Logout wiped local store; fresh device after re-login restores from online backup using backupPriv32
        val sessionData = backupPayload["session_data"]!!.jsonObject
        val recoveredSessionKey = afterRelogin.decryptOnlineBackupSession(backupPriv32, sessionData)
        assertNotNull(recoveredSessionKey)
        assertTrue(
            afterRelogin.importSessionKey(
                roomId = roomId,
                sessionId = plan.sessionId,
                sessionKeyBase64 = recoveredSessionKey!!,
                fromOnlineBackup = true,
            )
        )
        assertTrue(afterRelogin.listUnbackedUpSessions().isEmpty())
        val decrypted = afterRelogin.decryptMegolmEvent(
            roomId = roomId,
            sessionId = plan.sessionId,
            ciphertextBase64 = encMsg["ciphertext"]!!.jsonPrimitive.content,
        )
        assertNotNull(decrypted)
        assertEquals("tin nhan truoc khi dang xuat", decrypted!!["content"]!!.jsonObject["body"]!!.jsonPrimitive.content)
    }

    @Test
    fun olmFailureDiagnosticsAndCryptoDebugSnapshot_exposeExactReasonsWithoutLeakingPrivateKeys() {
        val alice = MatrixCryptoEngine()
        val bob = MatrixCryptoEngine()
        alice.initializeOrRestoreOlmAccount("@alice:lochat.com", "ALICE", null)
        bob.initializeOrRestoreOlmAccount("@bob:lochat.com", "BOB", null)

        val bobOtks = bob.generateSignedOneTimeKeys(1)
        val validOtk = bobOtks.entries.first().value.jsonObject["key"]!!.jsonPrimitive.content
        val roomId = "!diag_room:lochat.com"

        // 1. Ciphertext for wrong curve key -> not_for_our_curve_key
        val wrongTargetCipher = alice.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "OTHER",
            recipientCurvePubB64 = bob.encodeUnpaddedBase64(ByteArray(32) { 0x19 }),
            recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = validOtk,
            innerType = "m.dummy",
            innerContent = buildJsonObject {},
        )!!
        assertEquals(null, bob.decryptOlmToDeviceEvent(wrongTargetCipher, "@alice:lochat.com"))
        assertTrue(bob.lastOlmDecryptFailureReason?.startsWith("not_for_our_curve_key") == true)

        // 2. Ciphertext signed to an unknown OTK -> otk_not_found
        val unknownOtkCipher = alice.encryptOlmEventForDevice(
            recipientUserId = "@bob:lochat.com",
            recipientDeviceId = "BOB",
            recipientCurvePubB64 = bob.deviceCurve25519PublicKeyB64()!!,
            recipientEdPubB64 = bob.deviceEd25519PublicKeyB64()!!,
            claimedOneTimeKeyB64 = bob.encodeUnpaddedBase64(ByteArray(32) { 0x55 }),
            innerType = "m.dummy",
            innerContent = buildJsonObject {},
            forceNewPreKeySession = true,
        )!!
        assertEquals(null, bob.decryptOlmToDeviceEvent(unknownOtkCipher, "@alice:lochat.com"))
        assertTrue(bob.lastOlmDecryptFailureReason?.startsWith("otk_not_found") == true)

        // 3. Crypto debug snapshot reveals metadata cleanly without leaking any private keys
        val bobStateObj = Json.parseToJsonElement(bob.exportOlmStateJson()!!).jsonObject
        val privCurve = bobStateObj["identityCurvePrivB64"]!!.jsonPrimitive.content
        val privEd = bobStateObj["signingEdPrivB64"]!!.jsonPrimitive.content
        val snapshot = bob.buildCryptoDebugSnapshot(roomId)
        assertTrue(snapshot.contains("olmSessions="))
        assertTrue(snapshot.contains("megolmInRoom="))
        assertFalse(snapshot.contains(privCurve))
        assertFalse(snapshot.contains(privEd))
    }

    @Test
    fun persistedInboundSenderKeyAndBackedUpFlag_surviveOlmAccountRestart() {
        val alice = MatrixCryptoEngine()
        val bobBeforeRestart = MatrixCryptoEngine()
        val bobAfterRestart = MatrixCryptoEngine()

        alice.initializeOrRestoreOlmAccount("@alice:lochat.com", "ALICE", null)
        bobBeforeRestart.initializeOrRestoreOlmAccount("@bob:lochat.com", "BOB1", null)

        val roomId = "!persist_meta:lochat.com"
        val plan = alice.prepareOutboundMegolmSession(roomId)!!
        val aliceCurve = alice.deviceCurve25519PublicKeyB64()!!
        val sessionKey = plan.roomKeyContent["session_key"]!!.jsonPrimitive.content

        assertTrue(
            bobBeforeRestart.importSessionKey(
                roomId = roomId,
                sessionId = plan.sessionId,
                sessionKeyBase64 = sessionKey,
                senderKey = aliceCurve,
                isVerified = false,
                fromOnlineBackup = false,
            )
        )
        val savedOlmJson1 = bobBeforeRestart.exportOlmStateJson()!!
        val savedMegolm1 = bobBeforeRestart.exportAllSessionKeys()

        // Restart 1: restore Olm account + Megolm cache BEFORE backup upload succeeded
        assertFalse(bobAfterRestart.initializeOrRestoreOlmAccount("@bob:lochat.com", "BOB1", savedOlmJson1))
        bobAfterRestart.restoreCachedSessionKeys(savedMegolm1)
        val unbackedAfterRestart = bobAfterRestart.listUnbackedUpSessions()
        assertTrue(
            unbackedAfterRestart.any {
                it.roomId == roomId && it.sessionId == plan.sessionId && it.senderKey == aliceCurve
            }
        )

        // Now mark backed up, persist again, restore into Restart 2 -> must NOT re-queue
        bobAfterRestart.markMegolmBackedUpOnline(roomId, plan.sessionId)
        assertTrue(bobAfterRestart.listUnbackedUpSessions().isEmpty())

        val bobRestart2 = MatrixCryptoEngine()
        assertFalse(
            bobRestart2.initializeOrRestoreOlmAccount(
                "@bob:lochat.com",
                "BOB1",
                bobAfterRestart.exportOlmStateJson()!!,
            )
        )
        bobRestart2.restoreCachedSessionKeys(bobAfterRestart.exportAllSessionKeys())
        assertTrue(bobRestart2.listUnbackedUpSessions().isEmpty())
    }

    @Test
    fun paginationExhaustionCheck_detectsAllTerminalCases() {
        assertTrue(
            MatrixClientEngine.isHistoryExhausted(
                chunkSize = 0,
                fromToken = "tok1",
                endToken = "tok2",
                containsRoomCreate = false,
            )
        )
        assertTrue(
            MatrixClientEngine.isHistoryExhausted(
                chunkSize = 10,
                fromToken = "tok1",
                endToken = null,
                containsRoomCreate = false,
            )
        )
        assertTrue(
            MatrixClientEngine.isHistoryExhausted(
                chunkSize = 10,
                fromToken = "tok1",
                endToken = "",
                containsRoomCreate = false,
            )
        )
        assertTrue(
            MatrixClientEngine.isHistoryExhausted(
                chunkSize = 10,
                fromToken = "tok1",
                endToken = "tok1",
                containsRoomCreate = false,
            )
        )
        assertTrue(
            MatrixClientEngine.isHistoryExhausted(
                chunkSize = 5,
                fromToken = "tok1",
                endToken = "tok0",
                containsRoomCreate = true,
            )
        )
        assertFalse(
            MatrixClientEngine.isHistoryExhausted(
                chunkSize = 40,
                fromToken = "tok2",
                endToken = "tok1",
                containsRoomCreate = false,
            )
        )
    }

    @Test
    fun presenceParsingAndFormatting_neverFakesOnlineWhenOfflineOrUnknown() {
        assertEquals(PresenceState.ONLINE, parseMatrixPresence("online", false))
        assertEquals(PresenceState.ONLINE, parseMatrixPresence(null, true))
        assertEquals(PresenceState.UNAVAILABLE, parseMatrixPresence("unavailable", false))
        assertEquals(PresenceState.OFFLINE, parseMatrixPresence("offline", false))
        assertEquals(PresenceState.UNKNOWN, parseMatrixPresence(null, false))
        assertEquals(PresenceState.UNKNOWN, parseMatrixPresence("invalid", null))

        assertEquals(
            "Đang hoạt động",
            formatPresenceStatusText(PresenceState.ONLINE, null, 0L, 1_000_000L),
        )
        assertEquals(
            "Hoạt động 4 phút trước",
            formatPresenceStatusText(PresenceState.OFFLINE, 180_000L, 1_000_000L, 1_060_000L),
        )
        assertEquals(
            "Hoạt động 2 giờ trước",
            formatPresenceStatusText(PresenceState.UNAVAILABLE, 7_200_000L, 1_000_000L, 1_000_000L),
        )
        assertEquals(
            "Ngoại tuyến",
            formatPresenceStatusText(PresenceState.OFFLINE, null, 0L, 1_000_000L),
        )
        assertEquals(
            "",
            formatPresenceStatusText(PresenceState.UNKNOWN, null, 0L, 1_000_000L),
        )
    }

    @Test
    fun crossSigningVerification_acceptsValidChainAndRejectsForgedOrUnverifiedDevice() {
        val crypto = MatrixCryptoEngine()
        val userId = "@alice:lochat.com"
        val deviceId = "DEV_01"

        val (_, masterPub) = crypto.generateEd25519KeyPair().let { (priv, pub) ->
            priv to crypto.encodeUnpaddedBase64(pub)
        }
        val (masterSeed, masterPubBytes) = crypto.generateEd25519KeyPair()
        val masterPubB64 = crypto.encodeUnpaddedBase64(masterPubBytes)
        val (sskSeed, sskPubBytes) = crypto.generateEd25519KeyPair()
        val sskPubB64 = crypto.encodeUnpaddedBase64(sskPubBytes)
        val (devEdSeed, devEdPubBytes) = crypto.generateEd25519KeyPair()
        val devEdPubB64 = crypto.encodeUnpaddedBase64(devEdPubBytes)

        val masterKeyObj = buildJsonObject {
            put("user_id", JsonPrimitive(userId))
            put("usage", kotlinx.serialization.json.buildJsonArray { add(JsonPrimitive("master")) })
            put("keys", buildJsonObject { put("ed25519:$masterPubB64", JsonPrimitive(masterPubB64)) })
        }
        val unsignedSskObj = buildJsonObject {
            put("user_id", JsonPrimitive(userId))
            put("usage", kotlinx.serialization.json.buildJsonArray { add(JsonPrimitive("self_signing")) })
            put("keys", buildJsonObject { put("ed25519:$sskPubB64", JsonPrimitive(sskPubB64)) })
        }
        val validSskObj = crypto.signJsonObject(
            target = unsignedSskObj,
            signerUserId = userId,
            signerKeyId = "ed25519:$masterPubB64",
            ed25519Seed32 = masterSeed,
        )

        val unsignedDeviceObj = buildJsonObject {
            put("user_id", JsonPrimitive(userId))
            put("device_id", JsonPrimitive(deviceId))
            put(
                "algorithms",
                kotlinx.serialization.json.buildJsonArray {
                    add(JsonPrimitive("m.olm.v1.curve25519-aes-sha2"))
                    add(JsonPrimitive("m.megolm.v1.aes-sha2"))
                },
            )
            put("keys", buildJsonObject { put("ed25519:$deviceId", JsonPrimitive(devEdPubB64)) })
        }
        val selfSignedDevice = crypto.signJsonObject(
            target = unsignedDeviceObj,
            signerUserId = userId,
            signerKeyId = "ed25519:$deviceId",
            ed25519Seed32 = devEdSeed,
        )
        val fullyCrossSignedDevice = crypto.signJsonObject(
            target = selfSignedDevice,
            signerUserId = userId,
            signerKeyId = "ed25519:$sskPubB64",
            ed25519Seed32 = sskSeed,
        )

        // Valid full cryptographic chain: device self-sig -> SSK -> MSK
        assertTrue(
            crypto.verifyDeviceCrossSigningChain(
                userId = userId,
                deviceId = deviceId,
                deviceObj = fullyCrossSignedDevice,
                selfSigningKeyObj = validSskObj,
                masterKeyObj = masterKeyObj,
            )
        )

        // Missing master key must fail
        assertFalse(
            crypto.verifyDeviceCrossSigningChain(
                userId = userId,
                deviceId = deviceId,
                deviceObj = fullyCrossSignedDevice,
                selfSigningKeyObj = validSskObj,
                masterKeyObj = null,
            )
        )

        // Unsigned self-signing key (not signed by master key) must fail
        assertFalse(
            crypto.verifyDeviceCrossSigningChain(
                userId = userId,
                deviceId = deviceId,
                deviceObj = fullyCrossSignedDevice,
                selfSigningKeyObj = unsignedSskObj,
                masterKeyObj = masterKeyObj,
            )
        )

        // Device with 2 signatures where the second signature is forged with an unrelated key must fail
        val (attackerSeed, _) = crypto.generateEd25519KeyPair()
        val forgedDevice = crypto.signJsonObject(
            target = selfSignedDevice,
            signerUserId = userId,
            signerKeyId = "ed25519:$sskPubB64",
            ed25519Seed32 = attackerSeed,
        )
        assertFalse(
            crypto.verifyDeviceCrossSigningChain(
                userId = userId,
                deviceId = deviceId,
                deviceObj = forgedDevice,
                selfSigningKeyObj = validSskObj,
                masterKeyObj = masterKeyObj,
            )
        )
        assertTrue(masterPub.isNotEmpty())
    }

    @Test
    fun hybridPresenceResolution_handlesSynapseOfflineStubAndLiveActivityWindow() {
        assertTrue(isBareOfflinePresenceStub("offline", false, null, false))
        assertFalse(isBareOfflinePresenceStub("offline", false, 60_000L, false))
        assertFalse(isBareOfflinePresenceStub("offline", true, null, false))
        assertFalse(isBareOfflinePresenceStub("online", false, null, false))
        assertTrue(MatrixClientEngine.isMatrixPresenceDisabledForHost("https://lochat.com"))
        assertTrue(MatrixClientEngine.isMatrixPresenceDisabledForHost("https://app.lochat.com/"))
        assertFalse(MatrixClientEngine.isMatrixPresenceDisabledForHost("https://matrix.org"))

        val now = 10_000_000L

        // Active messaging/typing within 5 minutes -> online green dot + "Đang hoạt động"
        val live = resolvePresenceUi(
            serverPresence = PresenceState.UNKNOWN,
            serverLastActiveAgoMs = null,
            serverUpdatedAtMs = 0L,
            lastActivityMs = now - 60_000L,
            nowMs = now,
        )
        assertTrue(live.isOnline)
        assertEquals("Đang hoạt động", live.statusText)

        // Idle for 6 minutes -> transitions automatically to "Hoạt động 6 phút trước"
        val recent = resolvePresenceUi(
            serverPresence = PresenceState.UNKNOWN,
            serverLastActiveAgoMs = null,
            serverUpdatedAtMs = 0L,
            lastActivityMs = now - 360_000L,
            nowMs = now,
        )
        assertFalse(recent.isOnline)
        assertEquals("Hoạt động 6 phút trước", recent.statusText)

        // Very old activity with unknown server presence -> blank (never falsely shows "Ngoại tuyến")
        val stale = resolvePresenceUi(
            serverPresence = PresenceState.UNKNOWN,
            serverLastActiveAgoMs = null,
            serverUpdatedAtMs = 0L,
            lastActivityMs = now - 10L * 86_400_000L,
            nowMs = now,
        )
        assertFalse(stale.isOnline)
        assertEquals("", stale.statusText)

        // Explicit server ONLINE overrides older local message timestamp
        val explicitOnline = resolvePresenceUi(
            serverPresence = PresenceState.ONLINE,
            serverLastActiveAgoMs = null,
            serverUpdatedAtMs = now,
            lastActivityMs = now - 3_600_000L,
            nowMs = now,
        )
        assertTrue(explicitOnline.isOnline)
        assertEquals("Đang hoạt động", explicitOnline.statusText)
    }

    @Test
    fun scheduledMessageReconciliation_clearsAlreadySentItemsAndKeepsFuturePending() {
        val now = 20_000_000L
        val roomId = "!sched_room:lochat.com"
        val stuckSending = ScheduledMessageItem(
            id = "sched_stuck_sending",
            roomId = roomId,
            roomName = "Team",
            text = "Nhắc họp lúc 8h",
            scheduledAtMs = now - 120_000L,
            status = ScheduledMessageStatus.SENDING,
        )
        val stuckFailed = ScheduledMessageItem(
            id = "sched_stuck_failed",
            roomId = roomId,
            roomName = "Team",
            text = "Báo cáo sáng",
            scheduledAtMs = now - 60_000L,
            status = ScheduledMessageStatus.FAILED,
            lastError = "timeout",
        )
        val futureSameText = ScheduledMessageItem(
            id = "sched_future",
            roomId = roomId,
            roomName = "Team",
            text = "Nhắc họp lúc 8h",
            scheduledAtMs = now + 3_600_000L,
            status = ScheduledMessageStatus.PENDING,
        )
        val peerOnlyText = ScheduledMessageItem(
            id = "sched_peer_only",
            roomId = roomId,
            roomName = "Team",
            text = "Ok sếp",
            scheduledAtMs = now - 90_000L,
            status = ScheduledMessageStatus.PENDING,
        )
        val activelySending = ScheduledMessageItem(
            id = "sched_active",
            roomId = roomId,
            roomName = "Team",
            text = "Báo cáo sáng",
            scheduledAtMs = now - 30_000L,
            status = ScheduledMessageStatus.SENDING,
        )

        val timelines = mapOf(
            roomId to listOf(
                TimelineMessage(
                    eventId = "\$ev1",
                    roomId = roomId,
                    senderId = "@me:lochat.com",
                    senderName = "Me",
                    timestamp = now - 118_000L,
                    content = MessageContent.Text(body = "Nhắc họp lúc 8h"),
                    isOutgoing = true,
                ),
                TimelineMessage(
                    eventId = "\$ev2",
                    roomId = roomId,
                    senderId = "@me:lochat.com",
                    senderName = "Me",
                    timestamp = now - 58_000L,
                    content = MessageContent.Text(body = "Báo cáo sáng"),
                    isOutgoing = true,
                ),
                TimelineMessage(
                    eventId = "\$ev3",
                    roomId = roomId,
                    senderId = "@other:lochat.com",
                    senderName = "Other",
                    timestamp = now - 85_000L,
                    content = MessageContent.Text(body = "Ok sếp"),
                    isOutgoing = false,
                ),
            )
        )

        val matched = ScheduledMessageManager.findAlreadySentIds(
            scheduled = listOf(stuckSending, stuckFailed, futureSameText, peerOnlyText, activelySending),
            timelines = timelines,
            activeIds = setOf("sched_active"),
            nowMs = now,
        )

        assertEquals(setOf("sched_stuck_sending", "sched_stuck_failed"), matched)
    }

    @Test
    fun appUpdateSemVerComparison_handlesTagsPrereleasesAndNumericOrder() {
        assertTrue(AppUpdateManager.isRemoteVersionNewer("1.0.0", "v1.0.1"))
        assertTrue(AppUpdateManager.isRemoteVersionNewer("1.0.0", "v1.1.0"))
        assertTrue(AppUpdateManager.isRemoteVersionNewer("1.0.9", "v1.0.10"))
        assertTrue(AppUpdateManager.isRemoteVersionNewer("1.0.0-rc1", "v1.0.0"))
        assertFalse(AppUpdateManager.isRemoteVersionNewer("1.0.0", "v1.0.0"))
        assertFalse(AppUpdateManager.isRemoteVersionNewer("1.0.0", "v1.0.0-rc1"))
        assertFalse(AppUpdateManager.isRemoteVersionNewer("1.2.0", "v1.1.9"))
    }

    @Test
    fun animatedGifEncoder_writesValidGif89aWithTransparencyLoopAndMultiFrameDecode() {
        val w = 32
        val h = 32
        val frame0 = IntArray(w * h) { 0x00000000 }
        val frame1 = IntArray(w * h) { 0x00000000 }
        val frame2 = IntArray(w * h) { 0x00000000 }

        for (y in 4 until 28) {
            for (x in 4 until 28) {
                frame0[y * w + x] = 0xFFFF2244.toInt()
                frame1[y * w + x] = if ((x + y) % 2 == 0) 0xFF11AAFF.toInt() else 0xFFFFCC00.toInt()
                frame2[y * w + x] = 0xFF22CC66.toInt()
            }
        }

        val gifBytes = AnimatedGifEncoder.encode(
            width = w,
            height = h,
            frames = listOf(
                GifFrame(w, h, frame0, delayCentiseconds = 8),
                GifFrame(w, h, frame1, delayCentiseconds = 10),
                GifFrame(w, h, frame2, delayCentiseconds = 12),
            ),
            loopCount = 0,
        )

        // Verify GIF89a header, Netscape 2.0 application extension, Graphic Control Extension (0x09), trailer 0x3B
        assertTrue(gifBytes.size > 800)
        assertEquals("GIF89a", String(gifBytes, 0, 6, Charsets.US_ASCII))
        assertEquals(0x3B, gifBytes.last().toInt() and 0xFF)
        assertTrue(String(gifBytes, Charsets.US_ASCII).contains("NETSCAPE2.0"))

        var gceCount = 0
        for (i in 0 until gifBytes.size - 4) {
            if (gifBytes[i] == 0x21.toByte() &&
                gifBytes[i + 1] == 0xF9.toByte() &&
                gifBytes[i + 2] == 0x04.toByte() &&
                gifBytes[i + 3] == 0x09.toByte()
            ) {
                gceCount++
            }
        }
        assertEquals(3, gceCount)

        // Verify JVM ImageIO GIF reader decodes all 3 frames cleanly with transparent corner + colored center
        val readers = javax.imageio.ImageIO.getImageReadersByFormatName("gif")
        if (readers.hasNext()) {
            val reader = readers.next()
            javax.imageio.ImageIO.createImageInputStream(gifBytes.inputStream()).use { iis ->
                reader.input = iis
                assertEquals(3, reader.getNumImages(true))
                val img0 = reader.read(0)
                val img2 = reader.read(2)
                assertEquals(w, img0.width)
                assertEquals(h, img0.height)
                assertEquals(0, (img0.getRGB(0, 0) ushr 24) and 0xFF)
                val center0 = img0.getRGB(16, 16)
                assertEquals(255, (center0 ushr 24) and 0xFF)
                assertTrue(((center0 ushr 16) and 0xFF) > 200)
                val center2 = img2.getRGB(16, 16)
                assertTrue(((center2 ushr 8) and 0xFF) > 180)
            }
            reader.dispose()
        }
    }

    @Test
    fun animatedStickerTranscoder_detectsOnlyVideoFormatsIncompatibleWithOfficialLoChat() {
        assertTrue(AnimatedStickerTranscoder.isAnimatedFormatNeedingGifTranscode("video/webm", null))
        assertTrue(AnimatedStickerTranscoder.isAnimatedFormatNeedingGifTranscode("video/mp4", null))
        assertTrue(AnimatedStickerTranscoder.isAnimatedFormatNeedingGifTranscode("application/octet-stream", "/cache/st_0.webm"))

        // `.tgs` is native 60fps Lottie JSON in LoChat's Dimension store (`image/tgs`), so no GIF downgrade needed
        assertFalse(AnimatedStickerTranscoder.isAnimatedFormatNeedingGifTranscode("image/tgs", "/cache/st_0.tgs"))
        assertFalse(AnimatedStickerTranscoder.isAnimatedFormatNeedingGifTranscode("application/x-tgsticker", null))
        assertFalse(AnimatedStickerTranscoder.isAnimatedFormatNeedingGifTranscode("application/octet-stream", "/cache/st_0.json"))
        assertFalse(AnimatedStickerTranscoder.isAnimatedFormatNeedingGifTranscode("image/gif", "/cache/st_0.gif"))
        assertFalse(AnimatedStickerTranscoder.isAnimatedFormatNeedingGifTranscode("image/webp", "/cache/st_0.webp"))
        assertFalse(AnimatedStickerTranscoder.isAnimatedFormatNeedingGifTranscode("image/png", "/cache/st_0.png"))
    }

    @Test
    fun stickerEventPayload_matchesLoChatDimensionFormatForTgsAndTranscodedGif() {
        val tgsPayload = MatrixClientEngine.buildStickerEventPayload(
            body = "✨ Quack",
            mxcUri = "mxc://lochat.com/tgs_lottie_1",
            mimeType = "image/tgs",
            sizeBytes = 18_432,
            width = 256,
            height = 256,
        )
        assertEquals("✨ Quack", tgsPayload["body"]?.jsonPrimitive?.content)
        assertEquals("mxc://lochat.com/tgs_lottie_1", tgsPayload["url"]?.jsonPrimitive?.content)
        assertFalse(tgsPayload.containsKey("file"))
        val tgsInfo = tgsPayload["info"]!!.jsonObject
        assertEquals("image/tgs", tgsInfo["mimetype"]?.jsonPrimitive?.content)
        assertEquals(256, tgsInfo["w"]?.jsonPrimitive?.intOrNull)
        assertEquals(256, tgsInfo["h"]?.jsonPrimitive?.intOrNull)
        assertEquals("mxc://lochat.com/tgs_lottie_1", tgsInfo["thumbnail_url"]?.jsonPrimitive?.content)
        assertEquals("image/tgs", tgsInfo["thumbnail_info"]!!.jsonObject["mimetype"]?.jsonPrimitive?.content)

        val webmGifPayload = MatrixClientEngine.buildStickerEventPayload(
            body = "🔥 Meme",
            mxcUri = "mxc://lochat.com/transcoded_gif_1",
            mimeType = "image/gif",
            sizeBytes = 94_200,
            width = 256,
            height = 256,
            thumbnailMxcUri = "mxc://lochat.com/transcoded_thumb_1",
            thumbnailMimeType = "image/png",
            thumbnailSizeBytes = 14_100,
        )
        assertEquals("mxc://lochat.com/transcoded_gif_1", webmGifPayload["url"]?.jsonPrimitive?.content)
        assertFalse(webmGifPayload.containsKey("file"))
        val gifInfo = webmGifPayload["info"]!!.jsonObject
        assertEquals("image/gif", gifInfo["mimetype"]?.jsonPrimitive?.content)
        assertEquals("mxc://lochat.com/transcoded_thumb_1", gifInfo["thumbnail_url"]?.jsonPrimitive?.content)
        assertEquals("image/png", gifInfo["thumbnail_info"]!!.jsonObject["mimetype"]?.jsonPrimitive?.content)
    }

    @Test
    fun stickerPackTransientInstallState_isExcludedFromManifestSerialization() {
        val pack = com.chguard.lochat.android.data.model.StickerPack(
            id = "tg_animals",
            title = "Animals",
            sourceSlug = "Animals",
            isInstalling = true,
            installedCount = 7,
            totalCount = 30,
        )
        val encoded = Json.encodeToString(pack)
        assertFalse(encoded.contains("isInstalling"))
        assertFalse(encoded.contains("installedCount"))
        assertFalse(encoded.contains("totalCount"))

        val decoded = Json.decodeFromString<com.chguard.lochat.android.data.model.StickerPack>(encoded)
        assertEquals("tg_animals", decoded.id)
        assertFalse(decoded.isInstalling)
        assertEquals(0, decoded.installedCount)
        assertEquals(0, decoded.totalCount)
    }

    @Test
    fun animatedGifEncoder_256x256HighEntropyMultiFrame_roundtripsPastLzwCode512And4096() {
        val w = 256
        val h = 256
        val frameCount = 4
        val frames = (0 until frameCount).map { frameIdx ->
            val px = IntArray(w * h)
            val blockX0 = 32 + frameIdx * 40
            val blockX1 = blockX0 + 48
            for (y in 16 until (h - 16)) {
                for (x in 16 until (w - 16)) {
                    val isMovingBlock = x in blockX0 until blockX1 && y in 96 until 160
                    val r = if (isMovingBlock) 250 else ((x * 5 + frameIdx * 37) and 0xFF)
                    val g = if (isMovingBlock) (40 + frameIdx * 60).coerceAtMost(255) else ((y * 7 + x) and 0xFF)
                    val b = if (isMovingBlock) 20 else (((x xor y) * 11 + frameIdx * 53) and 0xFF)
                    px[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            GifFrame(w, h, px, delayCentiseconds = 10)
        }

        val gifBytes = AnimatedGifEncoder.encode(w, h, frames, loopCount = 0)
        assertEquals("GIF89a", String(gifBytes, 0, 6, Charsets.US_ASCII))
        assertEquals(0x3B, gifBytes.last().toInt() and 0xFF)

        val readers = javax.imageio.ImageIO.getImageReadersByFormatName("gif")
        assertTrue("JDK GIF reader missing", readers.hasNext())
        val reader = readers.next()
        try {
            javax.imageio.ImageIO.createImageInputStream(gifBytes.inputStream()).use { iis ->
                reader.input = iis
                assertEquals(frameCount, reader.getNumImages(true))

                val decoded0 = reader.read(0)
                val decoded1 = reader.read(1)
                val decoded3 = reader.read(3)

                assertEquals(w, decoded0.width)
                assertEquals(h, decoded0.height)
                // Border stays transparent
                assertEquals(0, (decoded0.getRGB(4, 4) ushr 24) and 0xFF)
                // Lower-right area stays opaque & decodes cleanly even after LZW Clear/512/1024/2048/4096 transitions
                assertEquals(255, (decoded3.getRGB(220, 220) ushr 24) and 0xFF)

                // Moving block shifts horizontally across frames (different red intensity at block0 vs block3)
                val pxAtBlock0InFrame0 = decoded0.getRGB(48, 128)
                val pxAtBlock3InFrame3 = decoded3.getRGB(168, 128)
                assertTrue(((pxAtBlock0InFrame0 ushr 16) and 0xFF) > 190)
                assertTrue(((pxAtBlock3InFrame3 ushr 16) and 0xFF) > 190)
                assertTrue(decoded0.getRGB(48, 128) != decoded1.getRGB(48, 128))
            }
        } finally {
            reader.dispose()
        }
    }

    @Test
    fun telegramStickerPackKindClassifier_distinguishesTgsWebmStaticAndMixed() {
        assertEquals(
            com.chguard.lochat.android.data.StickerStoreManager.TelegramStickerPackKind.TGS_ANIMATED,
            com.chguard.lochat.android.data.StickerStoreManager.classifyTelegramStickerPackKind(24, 0, 0),
        )
        assertEquals(
            com.chguard.lochat.android.data.StickerStoreManager.TelegramStickerPackKind.WEBM_VIDEO,
            com.chguard.lochat.android.data.StickerStoreManager.classifyTelegramStickerPackKind(0, 30, 0),
        )
        assertEquals(
            com.chguard.lochat.android.data.StickerStoreManager.TelegramStickerPackKind.STATIC_WEBP,
            com.chguard.lochat.android.data.StickerStoreManager.classifyTelegramStickerPackKind(0, 0, 18),
        )
        assertEquals(
            com.chguard.lochat.android.data.StickerStoreManager.TelegramStickerPackKind.MIXED,
            com.chguard.lochat.android.data.StickerStoreManager.classifyTelegramStickerPackKind(10, 5, 0),
        )
    }

    @Test
    fun stickerStorePrewarmFilter_targetsOnlyVideoStickersLeavingGifTgsWebpUntouched() {
        assertTrue(com.chguard.lochat.android.data.StickerStoreManager.shouldPrewarmVideoStickerItem("video/webm", "/packs/st_0.webm"))
        assertTrue(com.chguard.lochat.android.data.StickerStoreManager.shouldPrewarmVideoStickerItem("application/octet-stream", "/packs/st_1.webm"))
        assertFalse(com.chguard.lochat.android.data.StickerStoreManager.shouldPrewarmVideoStickerItem("image/gif", "/packs/st_0.gif"))
        assertFalse(com.chguard.lochat.android.data.StickerStoreManager.shouldPrewarmVideoStickerItem("image/tgs", "/packs/st_0.json"))
        assertFalse(com.chguard.lochat.android.data.StickerStoreManager.shouldPrewarmVideoStickerItem("image/webp", "/packs/st_0.webp"))
        assertFalse(com.chguard.lochat.android.data.StickerStoreManager.shouldPrewarmVideoStickerItem("image/png", "/packs/st_0.png"))
    }
}
