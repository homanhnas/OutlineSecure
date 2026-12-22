package com.outlinesecure.domain.repository

import com.outlinesecure.core.common.AppResult
import com.outlinesecure.domain.model.OutlineAccessKey
import com.outlinesecure.domain.model.ResolvedServerProfile
import com.outlinesecure.domain.model.ServerProfile
import kotlinx.coroutines.flow.Flow

interface ServerRepository {
    fun observeServers(): Flow<List<ServerProfile>>
    suspend fun addServer(customName: String, accessKey: OutlineAccessKey): AppResult<ServerProfile>
    suspend fun renameServer(serverId: String, newName: String): AppResult<Unit>
    suspend fun deleteServer(serverId: String): AppResult<Unit>
    suspend fun resolveServerForConnection(serverId: String): AppResult<ResolvedServerProfile>
    suspend fun markLastConnected(serverId: String, epochMs: Long)
}
