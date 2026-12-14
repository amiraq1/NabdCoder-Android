package com.example.nabdcoder.secrets

import java.security.SecureRandom
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SecretStoreTest {
    @Test
    fun storesOnlyCiphertextAndReadsSecretBack() {
        val storage = MemorySecretValueStorage()
        val cipher = newCipher()
        val store = SecretStore(storage, cipher)
        val apiKey = "user-entered-test-key-123"

        store.putSecret("provider-1", apiKey)

        assertNotEquals(apiKey, storage.values["provider-1"])
        assertFalse(storage.values.getValue("provider-1").contains(apiKey))
        assertEquals(apiKey, store.getSecret("provider-1"))
    }

    @Test
    fun replacesAndDeletesASecret() {
        val storage = MemorySecretValueStorage()
        val store = SecretStore(storage, newCipher())

        store.putSecret("provider-1", "first-key")
        store.putSecret("provider-1", "second-key")
        assertEquals("second-key", store.getSecret("provider-1"))

        store.deleteSecret("provider-1")
        assertNull(store.getSecret("provider-1"))
    }

    @Test
    fun clearingTheStoreRemovesEveryStoredSecret() {
        val storage = MemorySecretValueStorage()
        val store = SecretStore(storage, newCipher())
        store.putSecret("provider-1", "first-key")
        store.putSecret("provider-2", "second-key")

        store.deleteAllSecrets()

        assertTrueEmpty(storage.values)
        assertNull(store.getSecret("provider-1"))
    }

    @Test
    fun biometricSessionLockBlocksSecretReadsUntilUnlocked() {
        val storage = MemorySecretValueStorage()
        val store = SecretStore(storage, newCipher())
        store.putSecret("provider-1", "saved-key")

        BiometricSessionLock.update(isEnabled = true, isUnlocked = false)
        try {
            assertThrows(SecretAccessLockedException::class.java) { store.getSecret("provider-1") }
            BiometricSessionLock.update(isEnabled = true, isUnlocked = true)
            assertEquals("saved-key", store.getSecret("provider-1"))
        } finally {
            BiometricSessionLock.update(isEnabled = false, isUnlocked = true)
        }
    }

    @Test
    fun usesFreshRandomIvAndRejectsTampering() {
        val cipher = newCipher()
        val first = cipher.encrypt("same secret")
        val second = cipher.encrypt("same secret")
        assertNotEquals(first, second)

        val pieces = first.split(':')
        val changedFirstCiphertextCharacter = if (pieces[1].first() == 'A') 'B' else 'A'
        val damaged = "${pieces[0]}:$changedFirstCiphertextCharacter${pieces[1].drop(1)}"
        assertThrows(SecretCipherException::class.java) { cipher.decrypt(damaged) }
    }

    private fun newCipher(): AesGcmSecretCipher {
        val keyBytes = ByteArray(32).also(SecureRandom()::nextBytes)
        val key: SecretKey = SecretKeySpec(keyBytes, "AES")
        return AesGcmSecretCipher { key }
    }

    private fun assertTrueEmpty(values: Map<String, String>) {
        org.junit.Assert.assertTrue(values.isEmpty())
    }

    private class MemorySecretValueStorage : SecretValueStorage {
        val values = mutableMapOf<String, String>()

        override fun read(id: String): String? = values[id]

        override fun write(id: String, encryptedValue: String) {
            values[id] = encryptedValue
        }

        override fun delete(id: String) {
            values.remove(id)
        }

        override fun clear() {
            values.clear()
        }
    }
}
