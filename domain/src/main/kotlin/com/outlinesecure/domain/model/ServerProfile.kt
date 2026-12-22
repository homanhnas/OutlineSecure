package com.outlinesecure.domain.model

/**
 * Stored Outline server profile metadata shown in UI lists.
 * Raw credentials are stored separately under Android Keystore encryption and loaded
 * only at tunnel start time.
 */
data class ServerProfile(
    val id: String,
    val name: String,
    val hostPreview: String,
    val port: Int,
    val cipher: OutlineCipher,
    val hasPrefix: Boolean,
    val createdAtEpochMs: Long,
    val lastConnectedEpochMs: Long? = null
)

/**
 * Decrypted profile + key bundle used strictly inside the VPN startup path.
 */
data class ResolvedServerProfile(
    val profile: ServerProfile,
    val accessKey: OutlineAccessKey
) {
    override fun toString(): String =
        "ResolvedServerProfile(id=${profile.id}, name=${profile.name}, cipher=${profile.cipher.wireName})"
}
