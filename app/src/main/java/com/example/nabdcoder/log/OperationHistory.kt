package com.example.nabdcoder.log

import android.content.Context

/** Intentionally contains no prompts, file paths, model output, tokens, or provider responses. */
data class OperationRecord(
    val kind: OperationKind,
    val timestampMillis: Long,
)

enum class OperationKind {
    SESSION_STARTED,
    SESSION_COMPLETED,
    SESSION_CANCELLED,
    SESSION_FAILED,
    TOOL_FAILED,
    EDIT_PROPOSED,
    PROVIDER_ADDED,
    PROVIDER_REMOVED,
    PROVIDER_CONNECTION_SUCCEEDED,
    PROVIDER_CONNECTION_FAILED,
    GITHUB_TOKEN_SAVED,
    GITHUB_TOKEN_REMOVED,
    PUBLISH_SUCCEEDED,
    PUBLISH_FAILED,
}

interface OperationHistoryStorage {
    fun read(): String?
    fun write(value: String)
    fun clear()
}

class OperationHistory(
    private val storage: OperationHistoryStorage,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val generationAtCreation = synchronized(LOCK) { currentGeneration }

    fun records(): List<OperationRecord> = synchronized(LOCK) {
        decode(storage.read()).sortedByDescending(OperationRecord::timestampMillis)
    }

    fun record(kind: OperationKind): Boolean = synchronized(LOCK) {
        if (generationAtCreation != currentGeneration) return@synchronized false
        try {
            val entries = decode(storage.read()).toMutableList()
            entries += OperationRecord(kind, nowMillis())
            storage.write(encode(entries.takeLast(MAX_RECORDS)))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun clear() = synchronized(LOCK) {
        storage.clear()
    }

    fun deleteAll() = synchronized(LOCK) {
        storage.clear()
        currentGeneration++
    }

    private fun decode(raw: String?): List<OperationRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence().take(MAX_RECORDS).mapNotNull { line ->
            val separator = line.indexOf('|')
            if (separator <= 0 || separator == line.lastIndex) return@mapNotNull null
            val kind = runCatching { OperationKind.valueOf(line.substring(0, separator)) }.getOrNull()
                ?: return@mapNotNull null
            val timestamp = line.substring(separator + 1).toLongOrNull()?.takeIf { it >= 0L }
                ?: return@mapNotNull null
            OperationRecord(kind, timestamp)
        }.toList()
    }

    private fun encode(records: List<OperationRecord>): String = records.joinToString("\n") {
        "${it.kind.name}|${it.timestampMillis}"
    }

    internal companion object {
        const val PREFERENCES_NAME = "nabd_operation_history_v1"
        const val KEY_RECORDS = "records"
        const val MAX_RECORDS = 200
        val LOCK = Any()
        private var currentGeneration = 0L
    }
}

class SharedPreferencesOperationHistoryStorage(context: Context) : OperationHistoryStorage {
    private val preferences = context.applicationContext.getSharedPreferences(
        OperationHistory.PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    override fun read(): String? = preferences.getString(OperationHistory.KEY_RECORDS, null)

    override fun write(value: String) {
        check(preferences.edit().putString(OperationHistory.KEY_RECORDS, value).commit())
    }

    override fun clear() {
        check(preferences.edit().clear().commit())
    }
}
