package com.example.nabdcoder.github

import java.util.ArrayDeque
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubPublishApiTest {
    private val repository = GitHubRepository("octo/demo", null, "main", false)
    private val token = "mock-write-token-never-used-remotely"
    private val baseSha = "a".repeat(40)
    private val movedBaseSha = "e".repeat(40)
    private val baseTreeSha = "b".repeat(40)
    private val newTreeSha = "c".repeat(40)
    private val newCommitSha = "d".repeat(40)
    private val originalContent = "fun hello() = 0\n"

    @Test
    fun createsOneNewBranchFromBaseAndOpensPullRequestOnlyWhenRequested() {
        val transport = FakeTransport(
            refResponse(baseSha),
            contentResponse(originalContent),
            commitResponse(baseTreeSha),
            treeResponse("src/Hello.kt" to "100755"),
            refResponse(baseSha),
            GitHubHttpResponse(201, """{"sha":"$newTreeSha"}"""),
            GitHubHttpResponse(201, """{"sha":"$newCommitSha"}"""),
            refResponse(baseSha),
            GitHubHttpResponse(201, """{"ref":"refs/heads/nabd/change-1","object":{"sha":"$newCommitSha"}}"""),
            GitHubHttpResponse(201, """{"html_url":"https://github.com/octo/demo/pull/12"}"""),
        )

        val result = GitHubApiClient(transport).publishChanges(
            repository = repository,
            baseBranch = "main",
            newBranch = "nabd/change-1",
            commitMessage = "Update greeting",
            changes = listOf(
                GitHubFileChange("src/Hello.kt", "fun hello() = \"مرحبا\"\n", originalContent),
            ),
            openPullRequest = true,
            token = token,
        )

        assertEquals(GitHubPublishResult("nabd/change-1", newCommitSha, "https://github.com/octo/demo/pull/12"), result)
        assertEquals(
            listOf("GET", "GET", "GET", "GET", "GET", "POST", "POST", "GET", "POST", "POST"),
            transport.calls.map { it.method },
        )
        assertTrue(transport.calls.all { it.url.startsWith("https://api.github.com/repos/octo/demo/") })
        assertTrue(transport.calls.all { it.token == token })
        assertTrue(transport.calls[0].url.endsWith("/git/ref/heads/main"))
        assertTrue(transport.calls[5].body.orEmpty().contains("\"path\":\"src/Hello.kt\""))
        assertTrue(transport.calls[5].body.orEmpty().contains("\"mode\":\"100755\""))
        assertTrue(transport.calls[5].body.orEmpty().contains("مرحبا"))
        assertTrue(transport.calls[8].body.orEmpty().contains("refs/heads/nabd/change-1"))
        assertTrue(transport.calls[9].body.orEmpty().contains("\"base\":\"main\""))
        assertFalse(transport.calls.any { it.url.contains(token) || it.body.orEmpty().contains(token) })
    }

    @Test
    fun commitOnlyAcceptsValidPlusInBranchNameAndDoesNotCallPullRequestEndpoint() {
        val transport = FakeTransport(
            refResponse(baseSha),
            contentResponse(originalContent),
            commitResponse(baseTreeSha),
            treeResponse("src/Hello.kt" to "100644"),
            refResponse(baseSha),
            GitHubHttpResponse(201, """{"sha":"$newTreeSha"}"""),
            GitHubHttpResponse(201, """{"sha":"$newCommitSha"}"""),
            refResponse(baseSha),
            GitHubHttpResponse(201, """{"ref":"refs/heads/nabd/change+1"}"""),
        )

        val result = GitHubApiClient(transport).publishChanges(
            repository,
            "main",
            "nabd/change+1",
            "Update greeting",
            listOf(GitHubFileChange("src/Hello.kt", "fun hello() = 1\n", originalContent)),
            openPullRequest = false,
            token = token,
        )

        assertEquals("nabd/change+1", result.branchName)
        assertEquals(null, result.pullRequestUrl)
        assertEquals(9, transport.calls.size)
        assertFalse(transport.calls.any { it.url.endsWith("/pulls") })
    }

    @Test
    fun rejectsUnsafePathAndInvalidBranchBeforeAnyRequest() {
        val transport = FakeTransport()
        val pathError = assertThrows(GitHubApiException::class.java) {
            GitHubApiClient(transport).publishChanges(
                repository,
                "main",
                "nabd/change-1",
                "Update greeting",
                listOf(GitHubFileChange("src/../secret.txt", "no", null)),
                openPullRequest = false,
                token = token,
            )
        }
        assertEquals(GitHubApiException.Kind.INVALID_ARGUMENT, pathError.kind)
        assertTrue(transport.calls.isEmpty())

        val branchError = assertThrows(GitHubApiException::class.java) {
            GitHubApiClient(transport).publishChanges(
                repository,
                "main",
                "nabd/topic./bad",
                "Update greeting",
                listOf(GitHubFileChange("src/Hello.kt", "new", originalContent)),
                openPullRequest = false,
                token = token,
            )
        }
        assertEquals(GitHubApiException.Kind.INVALID_ARGUMENT, branchError.kind)
        assertTrue(transport.calls.isEmpty())
    }

    @Test
    fun rejectsAChangedFileBeforeAnyWriteRequest() {
        val transport = FakeTransport(
            refResponse(baseSha),
            contentResponse("changed outside the review\n"),
        )

        val error = assertThrows(GitHubApiException::class.java) {
            GitHubApiClient(transport).publishChanges(
                repository,
                "main",
                "nabd/change-1",
                "Update greeting",
                listOf(GitHubFileChange("src/Hello.kt", "fun hello() = 1\n", originalContent)),
                openPullRequest = false,
                token = token,
            )
        }

        assertEquals(GitHubApiException.Kind.CONFLICT, error.kind)
        assertTrue(transport.calls.all { it.method == "GET" })
    }

    @Test
    fun abortsIfBaseBranchMovesBeforeAnyGitObjectIsWritten() {
        val transport = FakeTransport(
            refResponse(baseSha),
            contentResponse(originalContent),
            commitResponse(baseTreeSha),
            treeResponse("src/Hello.kt" to "100644"),
            refResponse(movedBaseSha),
        )

        val error = assertThrows(GitHubApiException::class.java) {
            GitHubApiClient(transport).publishChanges(
                repository,
                "main",
                "nabd/change-1",
                "Update greeting",
                listOf(GitHubFileChange("src/Hello.kt", "fun hello() = 1\n", originalContent)),
                openPullRequest = false,
                token = token,
            )
        }

        assertEquals(GitHubApiException.Kind.CONFLICT, error.kind)
        assertTrue(transport.calls.all { it.method == "GET" })
    }

    @Test
    fun abortsBranchCreationIfBaseMovesWhileCommitObjectsAreBeingPrepared() {
        val transport = FakeTransport(
            refResponse(baseSha),
            contentResponse(originalContent),
            commitResponse(baseTreeSha),
            treeResponse("src/Hello.kt" to "100644"),
            refResponse(baseSha),
            GitHubHttpResponse(201, """{"sha":"$newTreeSha"}"""),
            GitHubHttpResponse(201, """{"sha":"$newCommitSha"}"""),
            refResponse(movedBaseSha),
        )

        val error = assertThrows(GitHubApiException::class.java) {
            GitHubApiClient(transport).publishChanges(
                repository,
                "main",
                "nabd/change-1",
                "Update greeting",
                listOf(GitHubFileChange("src/Hello.kt", "fun hello() = 1\n", originalContent)),
                openPullRequest = false,
                token = token,
            )
        }

        assertEquals(GitHubApiException.Kind.CONFLICT, error.kind)
        assertFalse(transport.calls.any { it.url.endsWith("/git/refs") })
    }

    @Test
    fun permitsCreatingANewFileOnlyWhenItIsStillAbsentAtTheBaseCommit() {
        val transport = FakeTransport(
            refResponse(baseSha),
            GitHubHttpResponse(404, "not found"),
            commitResponse(baseTreeSha),
            treeResponse(),
            refResponse(baseSha),
            GitHubHttpResponse(201, """{"sha":"$newTreeSha"}"""),
            GitHubHttpResponse(201, """{"sha":"$newCommitSha"}"""),
            refResponse(baseSha),
            GitHubHttpResponse(201, """{"ref":"refs/heads/nabd/new-file"}"""),
        )

        val result = GitHubApiClient(transport).publishChanges(
            repository,
            "main",
            "nabd/new-file",
            "Add new file",
            listOf(GitHubFileChange("src/New.kt", "fun newFile() = true\n", null)),
            openPullRequest = false,
            token = token,
        )

        assertEquals("nabd/new-file", result.branchName)
        assertEquals(9, transport.calls.size)
        assertTrue(transport.calls.drop(5).any { it.method == "POST" })
    }

    @Test
    fun reportsBranchWhenPullRequestCreationFailsAfterBranchWasCreated() {
        val transport = FakeTransport(
            refResponse(baseSha),
            contentResponse(originalContent),
            commitResponse(baseTreeSha),
            treeResponse("src/Hello.kt" to "100644"),
            refResponse(baseSha),
            GitHubHttpResponse(201, """{"sha":"$newTreeSha"}"""),
            GitHubHttpResponse(201, """{"sha":"$newCommitSha"}"""),
            refResponse(baseSha),
            GitHubHttpResponse(201, """{"ref":"refs/heads/nabd/change-1"}"""),
            GitHubHttpResponse(422, "server error body must not escape"),
        )

        val error = assertThrows(GitHubApiException::class.java) {
            GitHubApiClient(transport).publishChanges(
                repository,
                "main",
                "nabd/change-1",
                "Update greeting",
                listOf(GitHubFileChange("src/Hello.kt", "fun hello() = 1\n", originalContent)),
                openPullRequest = true,
                token = token,
            )
        }

        assertEquals("nabd/change-1", error.partialWriteBranch)
        assertEquals(422, error.httpStatus)
        assertEquals(null, error.message)
    }

    private fun refResponse(sha: String) =
        GitHubHttpResponse(200, """{"object":{"sha":"$sha"}}""")

    private fun commitResponse(treeSha: String) =
        GitHubHttpResponse(200, """{"tree":{"sha":"$treeSha"}}""")

    private fun treeResponse(vararg files: Pair<String, String>): GitHubHttpResponse {
        val entries = files.joinToString(",") { (path, mode) ->
            """{"path":"$path","mode":"$mode","type":"blob"}"""
        }
        return GitHubHttpResponse(200, """{"truncated":false,"tree":[$entries]}""")
    }

    private fun contentResponse(content: String): GitHubHttpResponse {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val encoded = Base64.getEncoder().encodeToString(bytes)
        return GitHubHttpResponse(200, """{"encoding":"base64","content":"$encoded","size":${bytes.size}}""")
    }

    private data class RecordedCall(
        val method: String,
        val url: String,
        val token: String,
        val body: String?,
    )

    private class FakeTransport(vararg responses: GitHubHttpResponse) : GitHubHttpTransport {
        private val responses = ArrayDeque(responses.toList())
        val calls = mutableListOf<RecordedCall>()

        override fun execute(method: String, url: String, token: String, body: String?): GitHubHttpResponse {
            calls += RecordedCall(method, url, token, body)
            return responses.removeFirst()
        }
    }
}
