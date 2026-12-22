package com.outlinesecure.data.repository

import com.outlinesecure.core.common.AppResult
import com.outlinesecure.core.common.SafeLogger
import com.outlinesecure.data.local.EncryptedProfileStorage
import com.outlinesecure.domain.model.OutlineAccessKey
import com.outlinesecure.domain.model.ResolvedServerProfile
import com.outlinesecure.domain.model.ServerProfile
import com.outlinesecure.domain.repository.ServerRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

class ServerRepositoryImpl(
    private val storage: EncryptedProfileStorage
) : ServerRepository {

    private val cacheMutex = Mutex()
    private val serversState = MutableStateFlow<List<ServerProfile>>(emptyList())
    private var initialized = false

    override fun observeServers(): Flow<List<ServerProfile>> = serversState.onStart {
        ensureLoaded()
    }

    override suspend fun addServer(
        customName: String,
        accessKey: OutlineAccessKey
    ): AppResult<ServerProfile> {
        return try {
            val id = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val saved = storage.insertProfile(
                id = id,
                name = customName.trim().take(64),
                accessKey = accessKey,
                createdAtEpochMs = now
            )
            refreshCache()
            SafeLogger.i(TAG, "Imported encrypted server profile id=$id")
            AppResult.Success(saved)
        } catch (t: Throwable) {
            SafeLogger.e(TAG, "Failed encrypting/saving server profile", t::class.simpleName)
            AppResult.Error(
                code = "STORAGE_WRITE_ERROR",
                message = "Unable to securely encrypt and store the access key.",
                cause = t
            )
        }
    }

    override suspend fun renameServer(serverId: String, newName: String): AppResult<Unit> {
        return try {
            val updated = storage.renameProfile(serverId, newName.trim().take(64))
            if (!updated) {
                return AppResult.Error("SERVER_NOT_FOUND", "Server profile no longer exists.")
            }
            refreshCache()
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            SafeLogger.e(TAG, "Failed renaming server profile", t::class.simpleName)
            AppResult.Error("STORAGE_UPDATE_ERROR", "Unable to rename server profile.", t)
        }
    }

    override suspend fun deleteServer(serverId: String): AppResult<Unit> {
        return try {
            val deleted = storage.deleteProfile(serverId)
            if (!deleted) {
                return AppResult.Error("SERVER_NOT_FOUND", "Server profile not found.")
            }
            refreshCache()
            SafeLogger.i(TAG, "Deleted server profile id=$serverId")
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            SafeLogger.e(TAG, "Failed deleting server profile", t::class.simpleName)
            AppResult.Error("STORAGE_DELETE_ERROR", "Unable to delete server profile.", t)
        }
    }

    override suspend fun resolveServerForConnection(serverId: String): AppResult<ResolvedServerProfile> {
        return try {
            val resolved = storage.decryptProfile(serverId)
                ?: return AppResult.Error("SERVER_NOT_FOUND", "Selected server profile was not found.")
            AppResult.Success(resolved)
        } catch (t: Throwable) {
            SafeLogger.e(TAG, "Failed decrypting server profile", t::class.simpleName)
            AppResult.Error(
                code = "DECRYPTION_FAILED",
                message = "Could not decrypt stored access key. Re-import the server key.",
                cause = t
            )
        }
    }

    override suspend fun markLastConnected(serverId: String, epochMs: Long) {
        runCatching {
            storage.updateLastConnected(serverId, epochMs)
            refreshCache()
        }
    }

    private suspend fun ensureLoaded() {
        cacheMutex.withLock {
            if (!initialized) {
                serversState.value = storage.loadProfiles()
                initialized = true
            }
        }
    }

    private suspend fun refreshCache() {
        cacheMutex.withLock {
            serversState.value = storage.loadProfiles()
            initialized = true
        }
    }

    companion object {
        private const val TAG = "ServerRepositoryImpl"
    }
}
