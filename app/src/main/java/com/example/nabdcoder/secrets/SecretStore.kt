package com.example.nabdcoder.secrets

/** Persists only encrypted values; implementations must keep this storage app-private. */
interface SecretValueStorage {
    fun read(id: String): String?
    fun write(id: String, encryptedValue: String)
    fun delete(id: String)
    fun clear()
}

interface SecretCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(ciphertext: String): String
}

class SecretStore(
    private val storage: SecretValueStorage,
    private val cipher: SecretCipher,
) {
    fun putSecret(id: String, secret: String) {
        BiometricSessionLock.requireAccess()
        validateId(id)
        require(secret.isNotEmpty())
        storage.write(id, cipher.encrypt(secret))
    }

    fun getSecret(id: String): String? {
        BiometricSessionLock.requireAccess()
        validateId(id)
        return storage.read(id)?.let(cipher::decrypt)
    }

    fun deleteSecret(id: String) {
        BiometricSessionLock.requireAccess()
        validateId(id)
        storage.delete(id)
    }

    fun deleteAllSecrets() {
        storage.clear()
    }

    private fun validateId(id: String) {
        require(ID_PATTERN.matches(id))
    }

    private companion object {
        val ID_PATTERN = Regex("[A-Za-z0-9_-]{1,80}")
    }
}
