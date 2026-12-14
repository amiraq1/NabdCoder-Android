package com.example.nabdcoder.agent

/** Redacts recognizable credentials from repository text before it is sent to a model provider. */
internal object SecretRedactor {
    private val tokenPatterns = listOf(
        Regex("\\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,})\\b"),
        Regex("\\bAKIA[0-9A-Z]{16}\\b"),
        Regex("\\b(?:sk-[A-Za-z0-9_-]{20,}|sk_(?:live|test)_[A-Za-z0-9]{16,})\\b"),
        Regex("\\bAIza[0-9A-Za-z_-]{30,}\\b"),
        Regex("\\bxox[baprs]-[A-Za-z0-9-]{20,}\\b"),
        Regex("\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\b"),
        Regex("(?i)\\b((?:Bearer|Basic)\\s+)[A-Za-z0-9._~+/=-]{8,}"),
    )
    private val privateKey = Regex(
        "-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----",
    )
    private val secretName =
        """(?:[A-Z0-9]+[_-])*(?:api[_-]?key|access[_-]?token|auth[_-]?token|refresh[_-]?token|token|secret(?:[_-]?key)?|password|passwd|credential|client[_-]?secret|private[_-]?key)(?:[_-][A-Z0-9]+)*"""
    private val quotedAssignments = Regex(
        """(?i)\b($secretName\s*[:=]\s*)(["'])([^\r\n]*?)\2""",
    )
    private val bareAssignments = Regex(
        """(?i)\b($secretName\s*[:=]\s*)([^\s"'`,;]+)""",
    )

    fun redact(text: String): String {
        var result = privateKey.replace(text, "[REDACTED PRIVATE KEY]")
        tokenPatterns.forEach { pattern ->
            result = pattern.replace(result) { match ->
                if (match.groupValues.size > 1 && match.groupValues[1].isNotEmpty()) {
                    match.groupValues[1] + "[REDACTED]"
                } else {
                    "[REDACTED TOKEN]"
                }
            }
        }
        result = quotedAssignments.replace(result) { match ->
            match.groupValues[1] + match.groupValues[2] + "[REDACTED]" + match.groupValues[2]
        }
        return bareAssignments.replace(result) { match -> match.groupValues[1] + "[REDACTED]" }
    }
}
