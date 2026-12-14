package com.example.nabdcoder.limits

/** Fixed local safety caps; no automatic retries or provider-side spend controls are implied. */
object UsageLimits {
    const val MAX_TASK_CHARS = 8_000
    const val MAX_MODEL_ROUNDS_PER_TURN = 6
    const val MAX_TOOL_CALLS_PER_TURN = 8
    const val MAX_USER_TURNS_IN_CONTEXT = 6
    const val MAX_FILE_CHARS_SENT_TO_MODEL = 16_000
    const val MAX_PROPOSED_FILE_CHARS = 60_000
    const val MAX_FILES_PER_PUBLISH = 20
    const val MAX_SESSION_CACHE_CHARS = 2_000_000
}
