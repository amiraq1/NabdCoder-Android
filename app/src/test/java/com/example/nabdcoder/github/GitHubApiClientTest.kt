package com.example.nabdcoder.github

import com.example.nabdcoder.secrets.BiometricSessionLock
import java.util.ArrayDeque
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class GitHubApiClientTest {
    private val repository = GitHubRepository("octo/demo", "Example", "main", false)
    private val token = "unit-test-token-never-for-a-real-account"

    @Test
    fun doesNotSendRequestWhenSecretVaultIsLocked() {
        val transport = FakeTransport()
        BiometricSessionLock.update(isEnabled = true, isUnlocked = false)
        try {
            val error = assertThrows(GitHubApiException::class.java) {
                GitHubApiClient(transport).listRepositories(token)
            }

            assertEquals(GitHubApiException.Kind.SECRET_LOCKED, error.kind)
            assertTrue(transport.calls.isEmpty())
        } finally {
            BiometricSessionLock.update(isEnabled = false, isUnlocked = true)
        }
    }

    @Test
    fun listsRepositoriesWithSafeRequestUrlAndHandlesNullDescription() {
        val transport = FakeTransport(
            GitHubHttpResponse(
                200,
                """[{"full_name":"octo/demo","description":null,"default_branch":"main","private":false}]""",
            ),
        )

        val result = GitHubApiClient(transport).listRepositories(token)

        assertEquals(listOf(GitHubRepository("octo/demo", null, "main", false)), result.repositories)
        assertFalse(result.mayBeTruncated)
        assertEquals("GET", transport.calls.single().method)
        assertTrue(transport.calls.single().url.startsWith("https://api.github.com/user/repos?"))
        assertEquals(token, transport.calls.single().token)
        assertFalse(transport.calls.single().url.contains(token))
    }

    @Test
    fun listsBranchesReadsTreeAndDecodesUtf8Text() {
        val file = Base64.getEncoder().encodeToString("مرحبا\n".toByteArray(Charsets.UTF_8))
        val transport = FakeTransport(
            GitHubHttpResponse(200, """[{"name":"release/next","commit":{"sha":"abc123"}}]"""),
            GitHubHttpResponse(200, """{"truncated":false,"tree":[{"path":"src","type":"tree"},{"path":"src/Main.kt","type":"blob","size":12}]}"""),
            GitHubHttpResponse(200, """{"encoding":"base64","content":"$file"}"""),
        )
        val api = GitHubApiClient(transport)

        val branches = api.listBranches(repository, token)
        val tree = api.getTree(repository, branches.single().name, token)
        val contents = api.readTextFile(repository, branches.single().name, "src/Main.kt", token)

        assertEquals("abc123", branches.single().commitSha)
        assertEquals(listOf("src", "src/Main.kt"), tree.entries.map { it.path })
        assertFalse(tree.isTruncated)
        assertEquals("مرحبا\n", contents)
        assertTrue(transport.calls[1].url.contains("release%2Fnext"))
        assertTrue(transport.calls.all { it.method == "GET" })
        assertFalse(transport.calls.any { it.url.contains(token) })
    }

    @Test
    fun searchesCodeUsingRepositoryQualifierAndEncodesQuery() {
        val transport = FakeTransport(
            GitHubHttpResponse(200, """{"total_count":1,"incomplete_results":false,"items":[{"path":"src/Main.kt","html_url":"https://github.com/octo/demo/blob/main/src/Main.kt"}]}"""),
        )

        val results = GitHubApiClient(transport).searchCode(repository, "needle", token)

        assertEquals("src/Main.kt", results.results.single().path)
        assertEquals(1L, results.totalCount)
        assertFalse(results.isIncomplete)
        assertTrue(transport.calls.single().url.contains("/search/code?q=needle+repo%3Aocto%2Fdemo"))
    }

    @Test
    fun mapsUnauthorizedForbiddenAndRateLimitResponsesWithoutServerText() {
        val cases = listOf(
            401 to GitHubApiException.Kind.UNAUTHORIZED,
            403 to GitHubApiException.Kind.FORBIDDEN,
            404 to GitHubApiException.Kind.NOT_FOUND,
            429 to GitHubApiException.Kind.RATE_LIMITED,
        )
        cases.forEach { (status, kind) ->
            val api = GitHubApiClient(FakeTransport(GitHubHttpResponse(status, "sensitive server response")))
            val error = assertThrows(GitHubApiException::class.java) { api.listRepositories(token) }
            assertEquals(kind, error.kind)
            assertEquals(status, error.httpStatus)
            assertEquals(null, error.message)
        }
    }

    @Test
    fun rejectsPathTraversalBeforeMakingARequest() {
        val transport = FakeTransport()
        val error = assertThrows(GitHubApiException::class.java) {
            GitHubApiClient(transport).readTextFile(repository, "main", "src/../secret.txt", token)
        }
        assertEquals(GitHubApiException.Kind.INVALID_ARGUMENT, error.kind)
        assertTrue(transport.calls.isEmpty())
    }

    @Test
    fun rejectsFilesAboveTheContentsApiTextLimit() {
        val transport = FakeTransport(
            GitHubHttpResponse(200, """{"size":1000001,"encoding":"none","content":""}"""),
        )
        val error = assertThrows(GitHubApiException::class.java) {
            GitHubApiClient(transport).readTextFile(repository, "main", "large.bin", token)
        }
        assertEquals(GitHubApiException.Kind.TOO_LARGE, error.kind)
    }

    @Test
    fun rejectsBinaryBytesAndAcceptsAnEmptyTextFile() {
        val invalidUtf8 = Base64.getEncoder().encodeToString(byteArrayOf(0xC3.toByte(), 0x28))
        val empty = ""
        val transport = FakeTransport(
            GitHubHttpResponse(200, """{"encoding":"base64","content":"$invalidUtf8"}"""),
            GitHubHttpResponse(200, """{"encoding":"base64","content":"$empty"}"""),
        )
        val api = GitHubApiClient(transport)
        val binaryError = assertThrows(GitHubApiException::class.java) {
            api.readTextFile(repository, "main", "image.bin", token)
        }
        assertEquals(GitHubApiException.Kind.INVALID_RESPONSE, binaryError.kind)
        assertEquals("", api.readTextFile(repository, "main", "empty.txt", token))
    }

    @Test
    fun capsRepositoryPaginationAndMarksPartialList() {
        val page = (1..100).joinToString(",") { index ->
            """{"full_name":"octo/repo$index","description":null,"default_branch":"main","private":false}"""
        }.let { "[$it]" }
        val transport = FakeTransport(*Array(10) { GitHubHttpResponse(200, page) })

        val result = GitHubApiClient(transport).listRepositories(token)

        assertEquals(1_000, result.repositories.size)
        assertTrue(result.mayBeTruncated)
        assertEquals(10, transport.calls.size)
        assertTrue(transport.calls.all { it.url.startsWith("https://api.github.com/") })
    }

    private data class RecordedCall(val method: String, val url: String, val token: String, val body: String?)

    private class FakeTransport(vararg responses: GitHubHttpResponse) : GitHubHttpTransport {
        private val responses = ArrayDeque(responses.toList())
        val calls = mutableListOf<RecordedCall>()

        override fun execute(method: String, url: String, token: String, body: String?): GitHubHttpResponse {
            calls += RecordedCall(method, url, token, body)
            return responses.removeFirst()
        }
    }
}
