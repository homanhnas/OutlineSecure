package com.outlinesecure.core.crypto

import java.util.Base64

data class EncryptedPayload(
    val iv: ByteArray,
    val ciphertext: ByteArray
) {
    fun encodeToBase64(): String {
        val ivB64 = Base64.getEncoder().encodeToString(iv)
        val dataB64 = Base64.getEncoder().encodeToString(ciphertext)
        return "v1:$ivB64:$dataB64"
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EncryptedPayload) return false
        return iv.contentEquals(other.iv) && ciphertext.contentEquals(other.ciphertext)
    }

    override fun hashCode(): Int = 31 * iv.contentHashCode() + ciphertext.contentHashCode()

    override fun toString(): String = "EncryptedPayload(ivBytes=${iv.size}, ciphertextBytes=${ciphertext.size})"

    companion object {
        fun decodeFromBase64(encoded: String): EncryptedPayload {
            val parts = encoded.split(':')
            require(parts.size == 3 && parts[0] == "v1") {
                "Unsupported encrypted payload format"
            }
            val iv = Base64.getDecoder().decode(parts[1])
            val data = Base64.getDecoder().decode(parts[2])
            require(iv.size == KeystoreCipher.GCM_IV_LENGTH_BYTES) {
                "Invalid AES-GCM IV length"
            }
            return EncryptedPayload(iv = iv, ciphertext = data)
        }
    }
}
