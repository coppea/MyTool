package cn.coppea.mytool.core.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class AndroidKeystoreSecretStore(
    context: Context,
) : SecretStore by EncryptingSecretStore(
    crypto = AndroidKeystoreCrypto(),
    backend = SharedPreferencesBackend(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    ),
) {
    private companion object {
        const val PREFS_NAME = "mytool_secrets_v1"
    }
}

private class AndroidKeystoreCrypto : SecretCrypto {

    override fun encrypt(plaintext: ByteArray): String {
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext)
            val payload = ByteArray(1 + iv.size + ciphertext.size)
            payload[0] = iv.size.toByte()
            System.arraycopy(iv, 0, payload, 1, iv.size)
            System.arraycopy(ciphertext, 0, payload, 1 + iv.size, ciphertext.size)
            Base64.encodeToString(payload, Base64.NO_WRAP)
        } catch (e: SecureStorageUnavailable) {
            throw e
        } catch (e: Exception) {
            throw SecureStorageUnavailable(cause = e)
        }
    }

    override fun decrypt(encoded: String): ByteArray {
        val payload = try {
            Base64.decode(encoded, Base64.NO_WRAP)
        } catch (e: Exception) {
            throw IllegalArgumentException("Malformed Base64 secret payload", e)
        }
        if (payload.size < 2) {
            throw IllegalArgumentException("Secret payload is too short")
        }
        val ivLength = payload[0].toInt() and 0xFF
        if (ivLength !in 12..16 || payload.size <= 1 + ivLength) {
            throw IllegalArgumentException("Invalid IV length in secret payload")
        }
        val iv = payload.copyOfRange(1, 1 + ivLength)
        val ciphertext = payload.copyOfRange(1 + ivLength, payload.size)

        val key = try {
            getExistingKey()
        } catch (e: Exception) {
            throw SecureStorageUnavailable(cause = e)
        } ?: throw IllegalArgumentException("Keystore key missing for existing secret payload")

        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            cipher.doFinal(ciphertext)
        } catch (e: AEADBadTagException) {
            throw IllegalArgumentException("Secret authentication tag verification failed", e)
        } catch (e: Exception) {
            throw SecureStorageUnavailable(cause = e)
        }
    }

    private fun getExistingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "cn.coppea.mytool.master.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_LENGTH_BITS = 128
    }
}

private class SharedPreferencesBackend(
    private val prefs: SharedPreferences,
) : KeyValueBackend {

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun snapshot(keys: Collection<String>): Map<String, String?> {
        val result = LinkedHashMap<String, String?>(keys.size)
        for (key in keys) {
            result[key] = prefs.getString(key, null)
        }
        return result
    }

    override fun commitBatch(updates: Map<String, String?>): Boolean {
        val editor = prefs.edit()
        for ((key, value) in updates) {
            if (value == null) editor.remove(key) else editor.putString(key, value)
        }
        return editor.commit()
    }

    override fun keysWithPrefix(prefix: String): Set<String> {
        return prefs.all.keys.filterTo(LinkedHashSet()) { it.startsWith(prefix) }
    }
}
