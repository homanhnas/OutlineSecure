package com.outlinesecure.data.local

import com.outlinesecure.core.crypto.KeystoreCipher
import com.outlinesecure.core.crypto.SecretKeyProvider
import com.outlinesecure.domain.model.OutlineAccessKey
import com.outlinesecure.domain.model.OutlineCipher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class EncryptedProfileStorageTest {

    private lateinit var tempDir: File
    private lateinit var storage: EncryptedProfileStorage

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("outlinesecure_vault_test").toFile()
        val keyProvider = object : SecretKeyProvider {
            private val key: SecretKey = KeyGenerator.getInstance("AES").apply {
                init(256)
            }.generateKey()

            override fun getOrCreateMasterKey(): SecretKey = key
        }
        storage = EncryptedProfileStorage(
            storageDirectory = tempDir,
            cipher = KeystoreCipher(keyProvider)
        )
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `stores credentials encrypted at rest without plaintext leakage on disk`() = runTest {
        val rawPassword = "UltraSecretPassword!42"
        val rawHost = "198.51.100.88"
        val prefix = byteArrayOf(0x16, 0x03, 0x01)

        val inserted = storage.insertProfile(
            id = "srv-1",
            name = "Zurich Node",
            accessKey = OutlineAccessKey(
                host = rawHost,
                port = 443,
                cipher = OutlineCipher.CHACHA20_IETF_POLY1305,
                password = rawPassword,
                prefixBytes = prefix
            ),
            createdAtEpochMs = 1_700_000_000_000L
        )

        assertEquals("198.51.*.*", inserted.hostPreview)

        // Inspect raw vault file on disk to prove no secret plaintext is persisted
        val vaultFile = File(tempDir, "outlinesecure_profiles_v1.enc.json")
        assertTrue(vaultFile.exists())
        val rawDiskContent = vaultFile.readText()
        assertFalse("Plaintext password leaked to disk!", rawDiskContent.contains(rawPassword))
        assertFalse("Full host IP leaked to disk!", rawDiskContent.contains(rawHost))

        // Decrypt and verify full round trip
        val resolved = storage.decryptProfile("srv-1")
        assertNotNull(resolved)
        assertEquals(rawHost, resolved!!.accessKey.host)
        assertEquals(rawPassword, resolved.accessKey.password)
        assertEquals(OutlineCipher.CHACHA20_IETF_POLY1305, resolved.accessKey.cipher)
        assertArrayEquals(prefix, resolved.accessKey.prefixBytes)
    }

    @Test
    fun `supports rename and delete lifecycle`() = runTest {
        storage.insertProfile(
            id = "srv-2",
            name = "Old Name",
            accessKey = OutlineAccessKey(
                host = "203.0.113.9",
                port = 8388,
                cipher = OutlineCipher.AES_256_GCM,
                password = "secret"
            ),
            createdAtEpochMs = 1_700_000_000_000L
        )

        assertTrue(storage.renameProfile("srv-2", "Amsterdam Node"))
        assertEquals("Amsterdam Node", storage.loadProfiles().single().name)

        assertTrue(storage.deleteProfile("srv-2"))
        assertTrue(storage.loadProfiles().isEmpty())
        assertNull(storage.decryptProfile("srv-2"))
    }
}
