package com.outlinesecure.domain.repository

import com.outlinesecure.core.common.AppResult
import com.outlinesecure.domain.model.LockdownStatus
import com.outlinesecure.domain.model.VpnConnectionState
import kotlinx.coroutines.flow.StateFlow

interface VpnController {
    val connectionState: StateFlow<VpnConnectionState>
    val lockdownStatus: StateFlow<LockdownStatus>

    suspend fun connect(serverId: String): AppResult<Unit>
    suspend fun disconnect(): AppResult<Unit>
    suspend fun refreshSecurityState()
}
