package com.outlinesecure.domain.usecase

import com.outlinesecure.core.common.AppResult
import com.outlinesecure.domain.model.OutlineCipher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class ParseOutlineKeyUseCaseTest {

    private val parser = ParseOutlineKeyUseCase()

    @Test
    fun `parses valid SIP002 Outline key with DPI prefix and name`() {
        val userInfo = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("chacha20-ietf-poly1305:MyS3cr3tPass!".toByteArray(StandardCharsets.UTF_8))
        val uri = "ss://$userInfo@198.51.100.77:443/?outline=1&prefix=%16%03%01%00#Frankfurt%20Primary"

        val result = parser(uri)
        assertTrue(result is AppResult.Success)
        val key = (result as AppResult.Success).data

        assertEquals("198.51.100.77", key.host)
        assertEquals(443, key.port)
        assertEquals(OutlineCipher.CHACHA20_IETF_POLY1305, key.cipher)
        assertEquals("MyS3cr3tPass!", key.password)
        assertArrayEquals(byteArrayOf(0x16, 0x03, 0x01, 0x00), key.prefixBytes)
        assertEquals("Frankfurt Primary", key.suggestedName)
        assertFalse("toString must never expose password", key.toString().contains("MyS3cr3tPass!"))
        assertFalse("toString must never expose host", key.toString().contains("198.51.100.77"))
    }

    @Test
    fun `parses valid legacy base64 ss key with AES-256-GCM`() {
        val payload = Base64.getEncoder()
            .encodeToString("aes-256-gcm:StrongPass99@vpn.example.org:8388".toByteArray(StandardCharsets.UTF_8))
        val result = parser("ss://$payload#Office")

        assertTrue(result is AppResult.Success)
        val key = (result as AppResult.Success).data
        assertEquals("vpn.example.org", key.host)
        assertEquals(8388, key.port)
        assertEquals(OutlineCipher.AES_256_GCM, key.cipher)
        assertEquals("StrongPass99", key.password)
        assertEquals("Office", key.suggestedName)
    }

    @Test
    fun `rejects remote ssconf URLs to enforce Privacy by Design`() {
        val result = parser("ssconf://example.com/dynamic-key.json")
        assertTrue(result is AppResult.Error)
        assertEquals("REMOTE_KEY_UNSUPPORTED", (result as AppResult.Error).code)
    }

    @Test
    fun `rejects legacy weak stream ciphers`() {
        val weakUserInfo = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("rc4-md5:weakpass".toByteArray(StandardCharsets.UTF_8))
        val result = parser("ss://$weakUserInfo@203.0.113.5:8388")

        assertTrue(result is AppResult.Error)
        assertEquals("UNSUPPORTED_CIPHER", (result as AppResult.Error).code)
    }

    @Test
    fun `rejects loopback hosts to prevent local routing loops`() {
        val userInfo = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("aes-128-gcm:pass123".toByteArray(StandardCharsets.UTF_8))

        val loopbackCases = listOf(
            "ss://$userInfo@127.0.0.1:8388",
            "ss://$userInfo@localhost:8388",
            "ss://$userInfo@[::1]:8388",
            "ss://$userInfo@0.0.0.0:8388"
        )

        loopbackCases.forEach { uri ->
            val result = parser(uri)
            assertTrue("Expected $uri to be rejected", result is AppResult.Error)
            assertEquals("UNSAFE_HOST", (result as AppResult.Error).code)
        }
    }

    @Test
    fun `rejects malformed base64 invalid ports and malformed prefix`() {
        assertTrue(parser("") is AppResult.Error)
        assertTrue(parser("https://example.com") is AppResult.Error)
        assertTrue(parser("ss://!!!notbase64!!!@198.51.100.1:443") is AppResult.Error)

        val validUserInfo = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("aes-256-gcm:pass".toByteArray(StandardCharsets.UTF_8))
        assertTrue(parser("ss://$validUserInfo@198.51.100.1:99999") is AppResult.Error)
        assertTrue(parser("ss://$validUserInfo@198.51.100.1:443/?prefix=%ZZ") is AppResult.Error)
    }
}
