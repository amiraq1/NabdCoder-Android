package com.example.nabdcoder.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OperationHistoryTest {
    @Test
    fun storesOnlyTypedOperationsAndOrdersNewestFirst() {
        val storage = MemoryStorage()
        var now = 100L
        val history = OperationHistory(storage) { now++ }

        history.record(OperationKind.SESSION_STARTED)
        history.record(OperationKind.EDIT_PROPOSED)

        assertEquals(
            listOf(
                OperationRecord(OperationKind.EDIT_PROPOSED, 101L),
                OperationRecord(OperationKind.SESSION_STARTED, 100L),
            ),
            history.records(),
        )
        assertTrue(storage.value.orEmpty().contains("EDIT_PROPOSED"))
        assertTrue(!storage.value.orEmpty().contains("prompt"))
    }

    @Test
    fun limitsHistoryAndClearsIt() {
        val storage = MemoryStorage()
        var now = 0L
        val history = OperationHistory(storage) { now++ }

        repeat(250) { history.record(OperationKind.SESSION_COMPLETED) }

        assertEquals(200, history.records().size)
        history.clear()
        assertTrue(history.records().isEmpty())
    }

    @Test
    fun ignoresMalformedStoredData() {
        val storage = MemoryStorage().apply { value = "not-json" }
        val history = OperationHistory(storage)

        assertTrue(history.records().isEmpty())
    }

    @Test
    fun storageWriteFailureDoesNotEscapeFromRecord() {
        val storage = object : OperationHistoryStorage {
            override fun read(): String? = null
            override fun write(value: String) { error("simulated storage failure") }
            override fun clear() = Unit
        }

        assertFalse(OperationHistory(storage).record(OperationKind.SESSION_STARTED))
    }

    @Test
    fun deleteAllInvalidatesPreviouslyCreatedRecorders() {
        val storage = MemoryStorage()
        val oldRecorder = OperationHistory(storage)
        oldRecorder.record(OperationKind.SESSION_STARTED)

        OperationHistory(storage).deleteAll()

        assertFalse(oldRecorder.record(OperationKind.SESSION_CANCELLED))
        assertTrue(OperationHistory(storage).records().isEmpty())
        assertTrue(OperationHistory(storage).record(OperationKind.SESSION_STARTED))
    }

    private class MemoryStorage : OperationHistoryStorage {
        var value: String? = null
        override fun read(): String? = value
        override fun write(value: String) { this.value = value }
        override fun clear() { value = null }
    }
}
