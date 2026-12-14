package com.example.nabdcoder.limits

import org.junit.Assert.assertEquals
import org.junit.Test

class UsageLimitsTest {
    @Test
    fun keepsTheDocumentedRequestAndContextCapsExplicit() {
        assertEquals(8_000, UsageLimits.MAX_TASK_CHARS)
        assertEquals(6, UsageLimits.MAX_MODEL_ROUNDS_PER_TURN)
        assertEquals(8, UsageLimits.MAX_TOOL_CALLS_PER_TURN)
        assertEquals(6, UsageLimits.MAX_USER_TURNS_IN_CONTEXT)
        assertEquals(16_000, UsageLimits.MAX_FILE_CHARS_SENT_TO_MODEL)
    }
}
