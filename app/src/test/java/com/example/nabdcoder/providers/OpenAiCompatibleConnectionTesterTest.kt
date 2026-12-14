package com.example.nabdcoder.providers

import com.example.nabdcoder.secrets.BiometricSessionLock
import org.junit.Assert.assertEquals
import org.junit.Test

class OpenAiCompatibleConnectionTesterTest {
    @Test
    fun doesNotConnectWhenSecretVaultIsLocked() {
        BiometricSessionLock.update(isEnabled = true, isUnlocked = false)
        try {
            val result = OpenAiCompatibleConnectionTester().test(
                baseUrl = "https://127.0.0.1:1/v1",
                apiKey = "test-secret-that-must-not-be-sent",
            )

            assertEquals(
                ConnectionTestOutcome.Failure(ConnectionTestOutcome.Reason.SECRET_LOCKED),
                result,
            )
        } finally {
            BiometricSessionLock.update(isEnabled = false, isUnlocked = true)
        }
    }
}
