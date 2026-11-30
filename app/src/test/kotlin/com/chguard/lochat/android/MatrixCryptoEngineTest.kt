package com.chguard.lochat.android

import com.chguard.lochat.android.data.crypto.MatrixCryptoEngine
import java.math.BigInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatrixCryptoEngineTest {

    private val engine = MatrixCryptoEngine()

    @Test
    fun decodeRecoveryKey_acceptsHexAndValidMatrixBase58Key() {
        val raw32 = ByteArray(32) { (it + 1).toByte() }
        val hexKey = raw32.joinToString("") { "%02x".format(it) }
        assertArrayEquals(raw32, engine.decodeRecoveryKey(hexKey))

        // Build canonical 35-byte Matrix MSC1946 payload: 0x8B 0x01 + 32B key + XOR parity
        val payload = ByteArray(35)
        payload[0] = 0x8B.toByte()
        payload[1] = 0x01.toByte()
        System.arraycopy(raw32, 0, payload, 2, 32)
        var parity = 0
        for (i in 0 until 34) {
            parity = parity xor (payload[i].toInt() and 0xFF)
        }
        payload[34] = parity.toByte()

        val base58Key = encodeBase58(payload).chunked(4).joinToString(" ")
        val decoded = engine.decodeRecoveryKey(base58Key)
        assertArrayEquals(raw32, decoded)
    }

    @Test
    fun importSessionKey_acceptsValid165ByteExportedMegolmSession() {
        // 1B version (0x01) + 4B initial_index (0) + 128B ratchet + 32B Ed25519 pubkey = 165 bytes
        val sessionBytes = ByteArray(165)
        sessionBytes[0] = 0x01
        for (i in 5 until 165) sessionBytes[i] = (i % 251).toByte()
        val b64 = java.util.Base64.getEncoder().withoutPadding().encodeToString(sessionBytes)

        assertTrue(engine.importSessionKey("!room:lochat.com", "sess_1", b64))
        assertEquals(1, engine.sessionCount())
    }

    private fun encodeBase58(input: ByteArray): String {
        val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        var num = BigInteger(1, input)
        val base = BigInteger.valueOf(58L)
        val sb = StringBuilder()
        while (num > BigInteger.ZERO) {
            val divRem = num.divideAndRemainder(base)
            num = divRem[0]
            sb.append(alphabet[divRem[1].toInt()])
        }
        for (b in input) {
            if (b == 0.toByte()) sb.append('1') else break
        }
        return sb.reverse().toString()
    }
}
