package com.example.nabdcoder.agent

internal object UnifiedDiff {
    fun create(path: String, original: String, proposed: String, isNewFile: Boolean): String {
        if (original == proposed) return ""
        val old = splitLines(original)
        val new = splitLines(proposed)
        var prefix = 0
        while (prefix < old.lines.size && prefix < new.lines.size && old.lines[prefix] == new.lines[prefix]) {
            prefix++
        }
        val onlyFinalNewlineChanged =
            old.lines == new.lines && old.hasFinalNewline != new.hasFinalNewline && old.lines.isNotEmpty()
        if (onlyFinalNewlineChanged) {
            prefix = old.lines.lastIndex
        }
        var suffix = 0
        while (!onlyFinalNewlineChanged &&
            suffix < old.lines.size - prefix && suffix < new.lines.size - prefix &&
            old.lines[old.lines.lastIndex - suffix] == new.lines[new.lines.lastIndex - suffix]
        ) {
            suffix++
        }

        val oldChangeEnd = old.lines.size - suffix
        val newChangeEnd = new.lines.size - suffix
        val contextStart = maxOf(0, prefix - CONTEXT_LINES)
        val contextEnd = minOf(old.lines.size, oldChangeEnd + CONTEXT_LINES)
        val oldCount = contextEnd - contextStart
        val newCount = (prefix - contextStart) + (newChangeEnd - prefix) + (contextEnd - oldChangeEnd)
        val oldStart = if (oldCount == 0) contextStart else contextStart + 1
        val newStart = if (newCount == 0) contextStart else contextStart + 1

        return buildString {
            append("--- ").append(if (isNewFile) "/dev/null" else "a/$path").append('\n')
            append("+++ b/").append(path).append('\n')
            append("@@ -").append(oldStart).append(',').append(oldCount)
                .append(" +").append(newStart).append(',').append(newCount).append(" @@\n")
            for (index in contextStart until prefix) appendDiffLine(' ', old.lines[index], false)
            for (index in prefix until oldChangeEnd) {
                appendDiffLine('-', old.lines[index], index == old.lines.lastIndex && !old.hasFinalNewline)
            }
            for (index in prefix until newChangeEnd) {
                appendDiffLine('+', new.lines[index], index == new.lines.lastIndex && !new.hasFinalNewline)
            }
            for (index in oldChangeEnd until contextEnd) appendDiffLine(' ', old.lines[index], false)
            if (newCount == 0 && oldCount == 0) {
                append("\\ No newline at end of file\n")
            }
        }
    }

    private fun splitLines(value: String): DiffLines {
        if (value.isEmpty()) return DiffLines(emptyList(), true)
        val hasFinalNewline = value.endsWith('\n')
        val lines = value.split('\n').toMutableList()
        if (hasFinalNewline) lines.removeAt(lines.lastIndex)
        return DiffLines(lines, hasFinalNewline)
    }

    private fun StringBuilder.appendDiffLine(prefix: Char, value: String, missingFinalNewline: Boolean) {
        append(prefix).append(value).append('\n')
        if (missingFinalNewline) append("\\ No newline at end of file\n")
    }

    private data class DiffLines(val lines: List<String>, val hasFinalNewline: Boolean)

    private const val CONTEXT_LINES = 3
}
