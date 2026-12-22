package com.outlinesecure.domain.model

/**
 * Only authenticated encryption (AEAD) ciphers officially supported by Outline are allowed.
 * Legacy stream ciphers (rc4-md5, aes-*-cfb, none) are rejected for security.
 */
enum class OutlineCipher(val wireName: String) {
    CHACHA20_IETF_POLY1305("chacha20-ietf-poly1305"),
    AES_256_GCM("aes-256-gcm"),
    AES_128_GCM("aes-128-gcm");

    companion object {
        fun fromWireName(raw: String): OutlineCipher? {
            val normalized = raw.trim().lowercase()
            return entries.firstOrNull { it.wireName == normalized }
        }
    }
}

/**
 * Validated, parsed Outline Shadowsocks access key.
 * Overrides toString() to ensure passwords and raw hosts never leak into logs or stack traces.
 */
data class OutlineAccessKey(
    val host: String,
    val port: Int,
    val cipher: OutlineCipher,
    val password: String,
    val prefixBytes: ByteArray = ByteArray(0),
    val suggestedName: String? = null
) {
    override fun toString(): String =
        "OutlineAccessKey(host=[REDACTED], port=$port, cipher=${cipher.wireName}, hasPrefix=${prefixBytes.isNotEmpty()})"

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OutlineAccessKey) return false
        return host == other.host &&
            port == other.port &&
            cipher == other.cipher &&
            password == other.password &&
            prefixBytes.contentEquals(other.prefixBytes) &&
            suggestedName == other.suggestedName
    }

    override fun hashCode(): Int {
        var result = host.hashCode()
        result = 31 * result + port
        result = 31 * result + cipher.hashCode()
        result = 31 * result + password.hashCode()
        result = 31 * result + prefixBytes.contentHashCode()
        result = 31 * result + (suggestedName?.hashCode() ?: 0)
        return result
    }
}
