package com.outlinesecure.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.charset.StandardCharsets
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class KeystoreCipherTest {

    private val softwareKeyProvider = object : SecretKeyProvider {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply {
            init(256)
        }.generateKey()

        override fun getOrCreateMasterKey(): SecretKey = key
    }

    private val cipher = KeystoreCipher(softwareKeyProvider)

    @Test
    fun `encrypt and decrypt round trip succeeds with fresh randomized IV`() {
        val secret = "ss://top-secret-outline-credential".toByteArray(StandardCharsets.UTF_8)
        val aad = "server-uuid-123".toByteArray(StandardCharsets.UTF_8)

        val payload1 = cipher.encrypt(secret, aad)
        val payload2 = cipher.encrypt(secret, aad)

        assertFalse("Fresh GCM IV must be generated on every encryption", payload1.iv.contentEquals(payload2.iv))
        assertFalse("Ciphertext must not match plaintext", payload1.ciphertext.contentEquals(secret))

        val encoded = payload1.encodeToBase64()
        val decoded = EncryptedPayload.decodeFromBase64(encoded)
        val decrypted = cipher.decrypt(decoded, aad)

        assertArrayEquals(secret, decrypted)
    }

    @Test
    fun `tampered ciphertext or mismatched AAD fails GCM authentication`() {
        val secret = "sensitive-key-material".toByteArray(StandardCharsets.UTF_8)
        val aad = "server-A".toByteArray(StandardCharsets.UTF_8)
        val wrongAad = "server-B".toByteArray(StandardCharsets.UTF_8)

        val payload = cipher.encrypt(secret, aad)

        // Swapped AAD must fail authentication
        assertThrows(AEADBadTagException::class.java) {
            cipher.decrypt(payload, wrongAad)
        }

        // Bit-flipped ciphertext must fail authentication
        val corrupted = payload.ciphertext.copyOf()
        corrupted[0] = (corrupted[0].toInt() xor 0xFF).toByte()
        assertThrows(AEADBadTagException::class.java) {
            cipher.decrypt(EncryptedPayload(payload.iv, corrupted), aad)
        }
    }
}
