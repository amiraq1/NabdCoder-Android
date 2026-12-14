package com.example.nabdcoder.providers

import com.example.nabdcoder.secrets.BiometricSessionLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class OpenAiChatClientTest {
    @Test
    fun doesNotSendCredentialWhenSecretVaultIsLocked() {
        val transport = RecordingTransport()
        BiometricSessionLock.update(isEnabled = true, isUnlocked = false)
        try {
            val error = org.junit.Assert.assertThrows(ChatCompletionException::class.java) {
                OpenAiChatClient(transport).streamCompletion(
                    baseUrl = "https://provider.example/v1",
                    apiKey = "test-secret-that-must-not-be-sent",
                    model = "test-model",
                    messages = emptyList(),
                    tools = emptyList(),
                    cancellation = ChatCancellation(),
                    onContentDelta = {},
                )
            }

            assertEquals(ChatCompletionException.Kind.SECRET_LOCKED, error.kind)
            assertFalse(transport.wasCalled)
        } finally {
            BiometricSessionLock.update(isEnabled = false, isUnlocked = true)
        }
    }

    @Test
    fun rejectsPlainHttpEndpointBeforeTransportReceivesCredentials() {
        val transport = RecordingTransport()
        val error = org.junit.Assert.assertThrows(ChatCompletionException::class.java) {
            OpenAiChatClient(transport).streamCompletion(
                baseUrl = "http://provider.example/v1",
                apiKey = "test-secret-that-must-not-be-sent",
                model = "test-model",
                messages = emptyList(),
                tools = emptyList(),
                cancellation = ChatCancellation(),
                onContentDelta = {},
            )
        }

        assertEquals(ChatCompletionException.Kind.INVALID_CONFIGURATION, error.kind)
        assertFalse(transport.wasCalled)
    }

    private class RecordingTransport : OpenAiChatTransport {
        var wasCalled = false

        override fun stream(
            url: String,
            apiKey: String,
            requestBody: ByteArray,
            cancellation: ChatCancellation,
            onLine: (String) -> Boolean,
        ): Int {
            wasCalled = true
            return 200
        }
    }
}
