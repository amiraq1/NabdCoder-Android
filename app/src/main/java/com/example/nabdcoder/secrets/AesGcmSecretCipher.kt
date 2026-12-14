package com.example.nabdcoder.secrets

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

fun interface SecretKeyProvider {
    fun getOrCreateKey(): java.security.Key
}

class SecretCipherException : IllegalStateException("تعذّر التعامل مع الخزنة المشفّرة.")

class AesGcmSecretCipher(
    private val keyProvider: SecretKeyProvider,
) : SecretCipher {
    override fun encrypt(plaintext: String): String {
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, keyProvider.getOrCreateKey())
            val iv = cipher.iv ?: throw SecretCipherException()
            if (iv.size != GCM_IV_LENGTH_BYTES) throw SecretCipherException()
            val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            return "$FORMAT_PREFIX${encoder.encodeToString(iv)}:$FORMAT_PREFIX${encoder.encodeToString(encrypted)}"
        } catch (error: SecretCipherException) {
            throw error
        } catch (_: Exception) {
            throw SecretCipherException()
        }
    }

    override fun decrypt(ciphertext: String): String {
        val parts = ciphertext.split(':')
        if (parts.size != 2 || !parts[0].startsWith(FORMAT_PREFIX) || !parts[1].startsWith(FORMAT_PREFIX)) {
            throw SecretCipherException()
        }

        try {
            val iv = decoder.decode(parts[0].removePrefix(FORMAT_PREFIX))
            val encrypted = decoder.decode(parts[1].removePrefix(FORMAT_PREFIX))
            if (iv.size != GCM_IV_LENGTH_BYTES) throw SecretCipherException()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, keyProvider.getOrCreateKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            return String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (error: SecretCipherException) {
            throw error
        } catch (_: Exception) {
            throw SecretCipherException()
        }
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_LENGTH_BYTES = 12
        const val GCM_TAG_LENGTH_BITS = 128
        const val FORMAT_PREFIX = "v1."
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val decoder = Base64.getUrlDecoder()
    }
}
