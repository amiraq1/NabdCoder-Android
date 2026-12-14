package com.example.nabdcoder.providers

import org.junit.Assert.assertEquals
import org.junit.Test

class SseCompletionGuardTest {
    @Test
    fun acceptsDataFollowedByCompletionMarker() {
        val guard = SseCompletionGuard()

        assertEquals(true, guard.accept("{\"choices\":[]}"))
        assertEquals(false, guard.accept("[DONE]"))
        guard.requireComplete()
    }

    @Test
    fun rejectsStreamWithoutCompletionMarker() {
        val guard = SseCompletionGuard()
        guard.accept("{\"choices\":[]}")

        val error = org.junit.Assert.assertThrows(ChatCompletionException::class.java) {
            guard.requireComplete()
        }

        assertEquals(ChatCompletionException.Kind.INVALID_RESPONSE, error.kind)
    }

    @Test
    fun rejectsCompletionMarkerWithoutResponseData() {
        val guard = SseCompletionGuard()

        guard.accept("[DONE]")

        val error = org.junit.Assert.assertThrows(ChatCompletionException::class.java) {
            guard.requireComplete()
        }

        assertEquals(ChatCompletionException.Kind.INVALID_RESPONSE, error.kind)
    }
}
