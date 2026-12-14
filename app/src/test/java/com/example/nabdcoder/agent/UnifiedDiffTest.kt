package com.example.nabdcoder.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedDiffTest {
    @Test
    fun createsUnifiedDiffForReplacementAndKeepsContext() {
        val diff = UnifiedDiff.create(
            path = "src/Main.kt",
            original = "one\ntwo\nthree\nfour\n",
            proposed = "one\ntwo changed\nthree\nfour\n",
            isNewFile = false,
        )

        assertTrue(diff.startsWith("--- a/src/Main.kt\n+++ b/src/Main.kt\n"))
        assertTrue(diff.contains("-two\n+two changed\n"))
        assertTrue(diff.contains(" one\n"))
        assertTrue(diff.contains(" four\n"))
    }

    @Test
    fun representsNewFilesAgainstDevNull() {
        val diff = UnifiedDiff.create(
            path = "docs/notes.txt",
            original = "",
            proposed = "first\nsecond\n",
            isNewFile = true,
        )

        assertTrue(diff.startsWith("--- /dev/null\n+++ b/docs/notes.txt\n"))
        assertTrue(diff.contains("@@ -0,0 +1,2 @@"))
        assertTrue(diff.contains("+first\n+second\n"))
    }

    @Test
    fun marksMissingFinalNewlineAndDoesNotHideIt() {
        val diff = UnifiedDiff.create("file.txt", "line", "line\n", isNewFile = false)

        assertTrue(diff.contains("-line\n\\ No newline at end of file\n+line\n"))
    }

    @Test
    fun marksWhenProposedContentRemovesFinalNewline() {
        val diff = UnifiedDiff.create("file.txt", "line\n", "line", isNewFile = false)

        assertTrue(diff.contains("-line\n+line\n\\ No newline at end of file\n"))
    }

    @Test
    fun returnsNoDiffForIdenticalContent() {
        assertEquals("", UnifiedDiff.create("file.txt", "same\n", "same\n", isNewFile = false))
    }
}
