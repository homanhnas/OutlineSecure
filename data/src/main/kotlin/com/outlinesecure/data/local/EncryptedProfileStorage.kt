package com.outlinesecure.data.local

import com.outlinesecure.core.common.SafeLogger
import com.outlinesecure.core.crypto.EncryptedPayload
import com.outlinesecure.core.crypto.KeystoreCipher
import com.outlinesecure.domain.model.OutlineAccessKey
import com.outlinesecure.domain.model.OutlineCipher
import com.outlinesecure.domain.model.ResolvedServerProfile
import com.outlinesecure.domain.model.ServerProfile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.Arrays
import java.util.Base64

@Serializable
internal data class PersistedVault(
    val schemaVersion: Int = 1,
    val records: List<PersistedServerRecord> = emptyList()
)

@Serializable
internal data class PersistedServerRecord(
    val id: String,
    val name: String,
    val hostPreview: String,
    val port: Int,
    val cipherWireName: String,
    val hasPrefix: Boolean,
    val createdAtEpochMs: Long,
    val lastConnectedEpochMs: Long? = null,
    val encryptedSecretBlob: String
)

@Serializable
internal data class SecretCredentialPayload(
    val host: String,
    val port: Int,
    val cipherWireName: String,
    val password: String,
    val prefixBase64: String = ""
)

/**
 * Stores Outline server profiles in noBackupFilesDir with per-record AES-256-GCM encryption.
 *
 * Design highlights:
 * - Credentials (full host, password, DPI prefix) remain encrypted at rest and are NOT
 *   decrypted when listing profiles in the UI.
 * - Each record's ciphertext is cryptographically bound to its server ID via GCM AAD
 *   to prevent record-swapping or tampering.
 * - Disk writes use atomic temp-file + fsync + rename semantics.
 */
class EncryptedProfileStorage(
    private val storageDirectory: File,
    private val cipher: KeystoreCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val mutex = Mutex()
    private val vaultFile: File get() = File(storageDirectory, VAULT_FILE_NAME)
    private val tempVaultFile: File get() = File(storageDirectory, "$VAULT_FILE_NAME.tmp")

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    suspend fun loadProfiles(): List<ServerProfile> = withContext(ioDispatcher) {
        mutex.withLock {
            readVaultLocked().records.mapNotNull { it.toDomainProfileOrNull() }
        }
    }

    suspend fun insertProfile(
        id: String,
        name: String,
        accessKey: OutlineAccessKey,
        createdAtEpochMs: Long
    ): ServerProfile = withContext(ioDispatcher) {
        mutex.withLock {
            val vault = readVaultLocked()
            val secretPayload = SecretCredentialPayload(
                host = accessKey.host,
                port = accessKey.port,
                cipherWireName = accessKey.cipher.wireName,
                password = accessKey.password,
                prefixBase64 = if (accessKey.prefixBytes.isEmpty()) {
                    ""
                } else {
                    Base64.getEncoder().encodeToString(accessKey.prefixBytes)
                }
            )
            val plaintextBytes = json.encodeToString(secretPayload).toByteArray(StandardCharsets.UTF_8)
            val encryptedBlob = try {
                cipher.encrypt(
                    plaintext = plaintextBytes,
                    associatedData = id.toByteArray(StandardCharsets.UTF_8)
                ).encodeToBase64()
            } finally {
                Arrays.fill(plaintextBytes, 0.toByte())
            }

            val record = PersistedServerRecord(
                id = id,
                name = name,
                hostPreview = maskHostForDisplay(accessKey.host),
                port = accessKey.port,
                cipherWireName = accessKey.cipher.wireName,
                hasPrefix = accessKey.prefixBytes.isNotEmpty(),
                createdAtEpochMs = createdAtEpochMs,
                lastConnectedEpochMs = null,
                encryptedSecretBlob = encryptedBlob
            )

            writeVaultLocked(vault.copy(records = vault.records + record))
            requireNotNull(record.toDomainProfileOrNull())
        }
    }

    suspend fun renameProfile(serverId: String, newName: String): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            val vault = readVaultLocked()
            if (vault.records.none { it.id == serverId }) return@withLock false
            val updated = vault.records.map { record ->
                if (record.id == serverId) record.copy(name = newName) else record
            }
            writeVaultLocked(vault.copy(records = updated))
            true
        }
    }

    suspend fun deleteProfile(serverId: String): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            val vault = readVaultLocked()
            val filtered = vault.records.filterNot { it.id == serverId }
            if (filtered.size == vault.records.size) return@withLock false
            writeVaultLocked(vault.copy(records = filtered))
            true
        }
    }

    suspend fun updateLastConnected(serverId: String, epochMs: Long) = withContext(ioDispatcher) {
        mutex.withLock {
            val vault = readVaultLocked()
            if (vault.records.none { it.id == serverId }) return@withLock
            val updated = vault.records.map { record ->
                if (record.id == serverId) record.copy(lastConnectedEpochMs = epochMs) else record
            }
            writeVaultLocked(vault.copy(records = updated))
        }
    }

    suspend fun decryptProfile(serverId: String): ResolvedServerProfile? = withContext(ioDispatcher) {
        mutex.withLock {
            val record = readVaultLocked().records.firstOrNull { it.id == serverId }
                ?: return@withLock null
            val profile = record.toDomainProfileOrNull() ?: return@withLock null

            val encrypted = EncryptedPayload.decodeFromBase64(record.encryptedSecretBlob)
            val plaintextBytes = cipher.decrypt(
                payload = encrypted,
                associatedData = record.id.toByteArray(StandardCharsets.UTF_8)
            )
            val secret = try {
                val decodedJson = String(plaintextBytes, StandardCharsets.UTF_8)
                json.decodeFromString<SecretCredentialPayload>(decodedJson)
            } finally {
                Arrays.fill(plaintextBytes, 0.toByte())
            }

            val resolvedCipher = OutlineCipher.fromWireName(secret.cipherWireName)
                ?: throw IllegalStateException("Stored server uses unsupported cipher")
            val prefixBytes = if (secret.prefixBase64.isBlank()) {
                ByteArray(0)
            } else {
                Base64.getDecoder().decode(secret.prefixBase64)
            }

            ResolvedServerProfile(
                profile = profile,
                accessKey = OutlineAccessKey(
                    host = secret.host,
                    port = secret.port,
                    cipher = resolvedCipher,
                    password = secret.password,
                    prefixBytes = prefixBytes,
                    suggestedName = profile.name
                )
            )
        }
    }

    private fun readVaultLocked(): PersistedVault {
        if (!vaultFile.exists()) return PersistedVault()
        return try {
            val raw = vaultFile.readText(StandardCharsets.UTF_8)
            if (raw.isBlank()) PersistedVault() else json.decodeFromString<PersistedVault>(raw)
        } catch (t: Throwable) {
            SafeLogger.e(TAG, "Failed reading encrypted vault", t::class.simpleName)
            PersistedVault()
        }
    }

    private fun writeVaultLocked(vault: PersistedVault) {
        if (!storageDirectory.exists()) {
            storageDirectory.mkdirs()
        }
        val bytes = json.encodeToString(vault).toByteArray(StandardCharsets.UTF_8)
        FileOutputStream(tempVaultFile).use { fos ->
            fos.write(bytes)
            fos.flush()
            fos.fd.sync()
        }
        if (vaultFile.exists() && !vaultFile.delete()) {
            SafeLogger.w(TAG, "Could not remove old vault before atomic replace")
        }
        if (!tempVaultFile.renameTo(vaultFile)) {
            tempVaultFile.copyTo(vaultFile, overwrite = true)
            tempVaultFile.delete()
        }
    }

    private fun PersistedServerRecord.toDomainProfileOrNull(): ServerProfile? {
        val domainCipher = OutlineCipher.fromWireName(cipherWireName) ?: return null
        return ServerProfile(
            id = id,
            name = name,
            hostPreview = hostPreview,
            port = port,
            cipher = domainCipher,
            hasPrefix = hasPrefix,
            createdAtEpochMs = createdAtEpochMs,
            lastConnectedEpochMs = lastConnectedEpochMs
        )
    }

    companion object {
        private const val TAG = "EncryptedProfileStorage"
        private const val VAULT_FILE_NAME = "outlinesecure_profiles_v1.enc.json"

        fun maskHostForDisplay(host: String): String {
            val trimmed = host.trim()
            val ipv4Parts = trimmed.split('.')
            if (ipv4Parts.size == 4 && ipv4Parts.all { it.toIntOrNull() in 0..255 }) {
                return "${ipv4Parts[0]}.${ipv4Parts[1]}.*.*"
            }
            if (trimmed.contains(':')) {
                val prefix = trimmed.substringBefore(':')
                return "$prefix:****"
            }
            val labels = trimmed.split('.')
            if (labels.size >= 2) {
                val first = labels.first().take(3)
                val last = labels.last()
                return "$first***.$last"
            }
            return if (trimmed.length <= 4) "****" else "${trimmed.take(2)}***"
        }
    }
}
