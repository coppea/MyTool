package cn.coppea.mytool.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

class SecretStoreContractTest {

    private class FakeCrypto(
        var failEncrypt: Boolean = false,
        var failDecrypt: Boolean = false,
    ) : SecretCrypto {
        override fun encrypt(plaintext: ByteArray): String {
            if (failEncrypt) throw IllegalStateException("Keystore unavailable")
            val xored = ByteArray(plaintext.size) { (plaintext[it].toInt() xor 0x5A).toByte() }
            return "v1:" + Base64.getEncoder().encodeToString(xored)
        }

        override fun decrypt(encoded: String): ByteArray {
            if (failDecrypt) throw IllegalArgumentException("Bad tag")
            require(encoded.startsWith("v1:")) { "Unsupported format" }
            val raw = Base64.getDecoder().decode(encoded.removePrefix("v1:"))
            return ByteArray(raw.size) { (raw[it].toInt() xor 0x5A).toByte() }
        }
    }

    private class FakeBackend(
        var failNextCommit: Boolean = false,
    ) : KeyValueBackend {
        val data = LinkedHashMap<String, String>()
        var commitCount = 0
        val commitHistory = mutableListOf<Map<String, String?>>()

        override fun getString(key: String): String? = data[key]

        override fun snapshot(keys: Collection<String>): Map<String, String?> =
            keys.associateWith { data[it] }

        override fun commitBatch(updates: Map<String, String?>): Boolean {
            commitCount += 1
            commitHistory.add(LinkedHashMap(updates))
            if (failNextCommit) {
                failNextCommit = false
                return false
            }
            for ((k, v) in updates) {
                if (v == null) data.remove(k) else data[k] = v
            }
            return true
        }

        override fun keysWithPrefix(prefix: String): Set<String> =
            data.keys.filterTo(LinkedHashSet()) { it.startsWith(prefix) }
    }

    @Test
    fun scopesAreStrictlyIsolated() {
        val store = EncryptingSecretStore(FakeCrypto(), FakeBackend())
        val mail = store.scoped("mail")
        val surl = store.scoped("surl")

        mail.set("token", "mail-secret")
        surl.set("token", "surl-secret")

        assertEquals("mail-secret", mail.get("token"))
        assertEquals("surl-secret", surl.get("token"))

        mail.clear()
        assertNull(mail.get("token"))
        assertEquals("surl-secret", surl.get("token"))
    }

    @Test
    fun writeAtomicFailsClosedWhenCryptoUnavailable() {
        val crypto = FakeCrypto(failEncrypt = true)
        val backend = FakeBackend()
        val store = EncryptingSecretStore(crypto, backend)

        try {
            store.writeAtomic("ghpic", mapOf("token" to "never-plaintext"))
            fail("Expected SecureStorageUnavailable")
        } catch (_: SecureStorageUnavailable) {
            // Expected
        }

        assertEquals(0, backend.commitCount)
        assertTrue(backend.data.isEmpty())
    }

    @Test
    fun writeAtomicAttemptsRollbackWhenCommitFails() {
        val crypto = FakeCrypto()
        val backend = FakeBackend()
        val store = EncryptingSecretStore(crypto, backend)

        store.writeAtomic("subs", mapOf("url" to "https://example.invalid", "token" to "old"))
        backend.failNextCommit = true

        try {
            store.writeAtomic("subs", mapOf("url" to "https://new.invalid", "token" to "new"))
            fail("Expected SecureStorageUnavailable")
        } catch (_: SecureStorageUnavailable) {
            // Expected
        }

        // First commit succeeded, second failed, third attempted rollback to snapshot.
        assertEquals(3, backend.commitCount)
        assertEquals("https://example.invalid", store.get("subs", "url"))
        assertEquals("old", store.get("subs", "token"))
    }

    @Test
    fun corruptPayloadThrowsStoreCorruptInsteadOfNull() {
        val crypto = FakeCrypto()
        val backend = FakeBackend()
        val store = EncryptingSecretStore(crypto, backend)

        store.set("bili", "token", "abc")
        crypto.failDecrypt = true

        try {
            store.get("bili", "token")
            fail("Expected StoreCorrupt")
        } catch (_: StoreCorrupt) {
            // Expected
        }
    }
}
