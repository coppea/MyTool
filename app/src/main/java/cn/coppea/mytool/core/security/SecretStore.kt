package cn.coppea.mytool.core.security

/**
 * Raised when the device's hardware-backed / system keystore is unavailable.
 * Callers must fail closed and never silently fall back to plaintext storage.
 */
class SecureStorageUnavailable(
    message: String = "本机安全存储不可用，已拒绝以明文保存密钥",
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/**
 * Raised when an existing stored entry cannot be decrypted or decoded.
 * Distinguished from missing entries so callers never overwrite corrupt data silently.
 */
class StoreCorrupt(
    val key: String,
    cause: Throwable? = null,
) : RuntimeException("本机记录（$key）读取失败，已中止写入以免覆盖原有数据", cause)

/**
 * Encryption contract injected into [EncryptingSecretStore] for pure-JVM testing.
 */
interface SecretCrypto {
    @Throws(SecureStorageUnavailable::class)
    fun encrypt(plaintext: ByteArray): String

    @Throws(SecureStorageUnavailable::class, IllegalArgumentException::class)
    fun decrypt(encoded: String): ByteArray
}

/**
 * Key-value persistence contract injected into [EncryptingSecretStore] for pure-JVM testing.
 */
interface KeyValueBackend {
    fun getString(key: String): String?
    fun snapshot(keys: Collection<String>): Map<String, String?>
    fun commitBatch(updates: Map<String, String?>): Boolean
    fun keysWithPrefix(prefix: String): Set<String>
}

interface SecretStore {
    fun get(scope: String, key: String): String?
    fun set(scope: String, key: String, value: String)
    fun remove(scope: String, key: String)
    fun writeAtomic(scope: String, entries: Map<String, String?>)
    fun clearScope(scope: String)

    fun scoped(scope: String): ScopedSecretStore = ScopedSecretStore(this, scope)
}

class ScopedSecretStore(
    private val delegate: SecretStore,
    private val scope: String,
) {
    fun get(key: String): String? = delegate.get(scope, key)
    fun set(key: String, value: String) = delegate.set(scope, key, value)
    fun remove(key: String) = delegate.remove(scope, key)
    fun writeAtomic(entries: Map<String, String?>) = delegate.writeAtomic(scope, entries)
    fun clear() = delegate.clearScope(scope)
}

class EncryptingSecretStore(
    private val crypto: SecretCrypto,
    private val backend: KeyValueBackend,
) : SecretStore {

    override fun get(scope: String, key: String): String? {
        val fullKey = namespacedKey(scope, key)
        val encoded = backend.getString(fullKey) ?: return null
        return try {
            crypto.decrypt(encoded).toString(Charsets.UTF_8)
        } catch (e: SecureStorageUnavailable) {
            throw e
        } catch (e: Exception) {
            throw StoreCorrupt(fullKey, e)
        }
    }

    override fun set(scope: String, key: String, value: String) {
        writeAtomic(scope, mapOf(key to value))
    }

    override fun remove(scope: String, key: String) {
        writeAtomic(scope, mapOf(key to null))
    }

    override fun writeAtomic(scope: String, entries: Map<String, String?>) {
        if (entries.isEmpty()) return

        // Validate keys and encrypt all non-null values before touching storage.
        val encodedUpdates = LinkedHashMap<String, String?>(entries.size)
        for ((key, value) in entries) {
            val fullKey = namespacedKey(scope, key)
            encodedUpdates[fullKey] = if (value == null) {
                null
            } else {
                try {
                    crypto.encrypt(value.toByteArray(Charsets.UTF_8))
                } catch (e: SecureStorageUnavailable) {
                    throw e
                } catch (e: Exception) {
                    throw SecureStorageUnavailable(cause = e)
                }
            }
        }

        val previous = backend.snapshot(encodedUpdates.keys)
        val committed = backend.commitBatch(encodedUpdates)
        if (!committed) {
            // Best-effort rollback to previous raw values.
            runCatching { backend.commitBatch(previous) }
            throw SecureStorageUnavailable("本机安全存储写入失败，已尝试回滚原有配置")
        }
    }

    override fun clearScope(scope: String) {
        validateSegment(scope, "scope")
        val prefix = "$scope$SEPARATOR"
        val keys = backend.keysWithPrefix(prefix)
        if (keys.isEmpty()) return
        val removals = keys.associateWith { null as String? }
        val previous = backend.snapshot(keys)
        if (!backend.commitBatch(removals)) {
            runCatching { backend.commitBatch(previous) }
            throw SecureStorageUnavailable("本机安全存储清理失败，已尝试回滚原有配置")
        }
    }

    private fun namespacedKey(scope: String, key: String): String {
        validateSegment(scope, "scope")
        validateSegment(key, "key")
        return "$scope$SEPARATOR$key"
    }

    private fun validateSegment(value: String, label: String) {
        require(value.isNotBlank()) { "$label must not be blank" }
        require(!value.contains(SEPARATOR)) { "$label must not contain '$SEPARATOR'" }
    }

    private companion object {
        const val SEPARATOR = "::"
    }
}
