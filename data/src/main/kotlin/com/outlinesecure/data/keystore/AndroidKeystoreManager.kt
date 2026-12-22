package com.outlinesecure.data.keystore

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import com.outlinesecure.core.common.SafeLogger
import com.outlinesecure.core.crypto.SecretKeyProvider
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Hardware-backed Android Keystore provider for the OutlineSecure AES-256-GCM master key.
 *
 * Security notes:
 * - Key material never leaves the Android Keystore secure hardware/TEE.
 * - Randomized encryption is enforced so every encryption produces a fresh 96-bit GCM IV.
 * - User biometric lock is intentionally not required on this key so Android Always-on VPN
 *   and auto-reconnect can restore the tunnel without user interaction after network switches.
 */
class AndroidKeystoreManager(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : SecretKeyProvider {

    private val lock = Any()

    override fun getOrCreateMasterKey(): SecretKey = synchronized(lock) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingEntry = keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
        if (existingEntry != null) {
            return existingEntry.secretKey
        }
        return generateKeyWithStrongBoxFallback()
    }

    fun deleteMasterKey() = synchronized(lock) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(keyAlias)) {
            keyStore.deleteEntry(keyAlias)
            SafeLogger.w(TAG, "Master keystore alias deleted")
        }
    }

    private fun generateKeyWithStrongBoxFallback(): SecretKey {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return generateKey(useStrongBox = true).also {
                    SafeLogger.i(TAG, "Generated StrongBox-backed AES-256-GCM master key")
                }
            } catch (_: StrongBoxUnavailableException) {
                SafeLogger.i(TAG, "StrongBox unavailable on device; falling back to TEE Keystore")
            } catch (_: ProviderException) {
                SafeLogger.i(TAG, "StrongBox key generation rejected; falling back to TEE Keystore")
            }
        }
        return generateKey(useStrongBox = false).also {
            SafeLogger.i(TAG, "Generated TEE-backed AES-256-GCM master key")
        }
    }

    private fun generateKey(useStrongBox: Boolean): SecretKey {
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val builder = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_SIZE_BITS)
            .setRandomizedEncryptionRequired(true)

        if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }

        keyGenerator.init(builder.build())
        return keyGenerator.generateKey()
    }

    companion object {
        private const val TAG = "AndroidKeystoreManager"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "outlinesecure_master_aes256_gcm_v1"
        private const val AES_KEY_SIZE_BITS = 256
    }
}
