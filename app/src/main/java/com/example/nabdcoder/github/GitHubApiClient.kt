package com.example.nabdcoder.github

import com.example.nabdcoder.limits.UsageLimits
import com.example.nabdcoder.secrets.BiometricSessionLock
import com.example.nabdcoder.secrets.SecretAccessLockedException
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.URL
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Base64

/** Data returned by GitHub's read-only REST API. */
data class GitHubRepository(
    val fullName: String,
    val description: String?,
    val defaultBranch: String,
    val isPrivate: Boolean,
)

data class GitHubBranch(val name: String, val commitSha: String)

data class GitHubTreeEntry(
    val path: String,
    val type: String,
    val size: Long?,
) {
    val isDirectory: Boolean get() = type == "tree"
}

data class GitHubSearchResult(val path: String, val htmlUrl: String)
data class GitHubCodeSearchPage(
    val results: List<GitHubSearchResult>,
    val totalCount: Long,
    val isIncomplete: Boolean,
)

data class GitHubRepositoryListing(val repositories: List<GitHubRepository>, val mayBeTruncated: Boolean)
data class GitHubTree(val entries: List<GitHubTreeEntry>, val isTruncated: Boolean)
data class GitHubFileChange(val path: String, val content: String, val expectedOriginalContent: String?)
data class GitHubPublishResult(val branchName: String, val commitSha: String, val pullRequestUrl: String?)

/** Errors intentionally contain no server response body or credential-derived text. */
class GitHubApiException(
    val kind: Kind,
    val httpStatus: Int? = null,
    val partialWriteBranch: String? = null,
) : Exception() {
    enum class Kind {
        TOKEN_REQUIRED,
        SECRET_LOCKED,
        UNAUTHORIZED,
        FORBIDDEN,
        NOT_FOUND,
        RATE_LIMITED,
        NETWORK,
        INVALID_RESPONSE,
        TOO_LARGE,
        INVALID_ARGUMENT,
        CONFLICT,
        HTTP_ERROR,
    }
}

/** The transport is pinned to api.github.com; callers choose only fixed REST methods and paths. */
internal interface GitHubHttpTransport {
    fun execute(method: String, url: String, token: String, body: String?): GitHubHttpResponse
}

internal data class GitHubHttpResponse(val statusCode: Int, val body: String)

private class UrlConnectionGitHubHttpTransport : GitHubHttpTransport {
    override fun execute(method: String, url: String, token: String, body: String?): GitHubHttpResponse {
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (_: Exception) {
            throw GitHubApiException(GitHubApiException.Kind.NETWORK)
        }
        try {
            connection.requestMethod = method
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("X-GitHub-Api-Version", API_VERSION)
            connection.setRequestProperty("User-Agent", "NabdCoder-Android")
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.setRequestProperty("Content-Type", "application/vnd.github+json; charset=utf-8")
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                throw GitHubApiException(httpStatusKind(status), status)
            }
            val stream = connection.inputStream
            val bytes = stream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_RESPONSE_BYTES) {
                        throw GitHubApiException(GitHubApiException.Kind.TOO_LARGE)
                    }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return GitHubHttpResponse(status, String(bytes, StandardCharsets.UTF_8))
        } catch (error: GitHubApiException) {
            throw error
        } catch (_: SocketTimeoutException) {
            throw GitHubApiException(GitHubApiException.Kind.NETWORK)
        } catch (_: IOException) {
            throw GitHubApiException(GitHubApiException.Kind.NETWORK)
        } catch (_: Exception) {
            throw GitHubApiException(GitHubApiException.Kind.NETWORK)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val API_VERSION = "2026-03-10"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 20_000
        const val MAX_RESPONSE_BYTES = 6 * 1024 * 1024
    }
}

/** GitHub REST client pinned to api.github.com with a small, fixed read-and-publish endpoint set. */
class GitHubApiClient internal constructor(
    private val transport: GitHubHttpTransport = UrlConnectionGitHubHttpTransport(),
) {
    fun listRepositories(token: String): GitHubRepositoryListing {
        requireToken(token)
        val values = mutableListOf<JsonValue>()
        var page = 1
        var pageSize: Int
        do {
            val response = request("$API_ROOT/user/repos?per_page=$PAGE_SIZE&sort=updated&direction=desc&page=$page", token)
            val current = response.asArrayOrInvalid()
            pageSize = current.size
            values += current
            if (pageSize < PAGE_SIZE || page >= MAX_PAGES) break
            page++
        } while (true)

        val mayBeTruncated = page >= MAX_PAGES && pageSize == PAGE_SIZE
        return GitHubRepositoryListing(
            repositories = values.map { value ->
                val item = value.asObjectOrInvalid()
                GitHubRepository(
                    fullName = item.requiredString("full_name"),
                    description = item["description"].nullableStringOrInvalid(),
                    defaultBranch = item.requiredString("default_branch"),
                    isPrivate = item["private"].booleanOrInvalid(),
                )
            },
            mayBeTruncated = mayBeTruncated,
        )
    }

    fun listBranches(repository: GitHubRepository, token: String): List<GitHubBranch> {
        requireToken(token)
        val (owner, name) = repositoryParts(repository.fullName)
        val values = mutableListOf<JsonValue>()
        var page = 1
        var pageSize: Int
        do {
            val response = request(
                "$API_ROOT/repos/${pathSegment(owner)}/${pathSegment(name)}/branches?per_page=$PAGE_SIZE&page=$page",
                token,
            )
            val current = response.asArrayOrInvalid()
            pageSize = current.size
            values += current
            if (pageSize < PAGE_SIZE || page >= MAX_PAGES) break
            page++
        } while (true)

        if (page >= MAX_PAGES && pageSize == PAGE_SIZE) {
            throw GitHubApiException(GitHubApiException.Kind.TOO_LARGE)
        }
        return values.map { value ->
            val item = value.asObjectOrInvalid()
            val commit = item["commit"].asObjectOrInvalid()
            GitHubBranch(item.requiredString("name"), commit.requiredString("sha"))
        }
    }

    fun getTree(repository: GitHubRepository, branch: String, token: String): GitHubTree {
        requireToken(token)
        require(branch.isNotBlank()) { "Invalid branch" }
        val (owner, name) = repositoryParts(repository.fullName)
        val response = request(
            "$API_ROOT/repos/${pathSegment(owner)}/${pathSegment(name)}/git/trees/${pathSegment(branch)}?recursive=1",
            token,
        ).asObjectOrInvalid()
        val entries = response["tree"].asArrayOrInvalid().map { value ->
            val item = value.asObjectOrInvalid()
            GitHubTreeEntry(
                path = item.requiredString("path"),
                type = item.requiredString("type"),
                size = item["size"].nullableLongOrInvalid(),
            )
        }
        return GitHubTree(entries, response["truncated"].booleanOrInvalid())
    }

    fun readTextFile(repository: GitHubRepository, branch: String, path: String, token: String): String {
        requireToken(token)
        val (owner, name) = repositoryParts(repository.fullName)
        validateFilePath(path)
        val encodedPath = path.split('/').joinToString("/") { pathSegment(it) }
        val response = request(
            "$API_ROOT/repos/${pathSegment(owner)}/${pathSegment(name)}/contents/$encodedPath?ref=${queryComponent(branch)}",
            token,
        ).asObjectOrInvalid()
        val declaredSize = response["size"].nullableLongOrInvalid()
        if (declaredSize != null && declaredSize > MAX_TEXT_FILE_BYTES) {
            throw GitHubApiException(GitHubApiException.Kind.TOO_LARGE)
        }
        if (response.requiredString("encoding") != "base64") {
            throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)
        }
        val content = response.requiredString("content")
        val decoded = try {
            Base64.getMimeDecoder().decode(content)
        } catch (_: IllegalArgumentException) {
            throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)
        }
        if (decoded.size > MAX_TEXT_FILE_BYTES) throw GitHubApiException(GitHubApiException.Kind.TOO_LARGE)
        return try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(decoded))
                .toString()
        } catch (_: CharacterCodingException) {
            throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)
        }
    }

    fun searchCode(repository: GitHubRepository, query: String, token: String): GitHubCodeSearchPage {
        requireToken(token)
        val (owner, name) = repositoryParts(repository.fullName)
        val normalized = query.trim()
        if (normalized.isEmpty() || normalized.length > MAX_QUERY_LENGTH || normalized.any(Char::isISOControl)) {
            throw GitHubApiException(GitHubApiException.Kind.INVALID_ARGUMENT)
        }
        val q = "$normalized repo:$owner/$name"
        val response = request("$API_ROOT/search/code?q=${queryComponent(q)}&per_page=100", token)
            .asObjectOrInvalid()
        val results = response["items"].asArrayOrInvalid().map { value ->
            val item = value.asObjectOrInvalid()
            GitHubSearchResult(item.requiredString("path"), item.requiredString("html_url"))
        }
        val totalCount = response["total_count"].nullableLongOrInvalid()
            ?: throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)
        val isIncomplete = response["incomplete_results"].booleanOrInvalid() || totalCount > results.size
        return GitHubCodeSearchPage(results, totalCount, isIncomplete)
    }

    /** Called only by the explicit review-confirmation flow; never updates the selected base branch. */
    internal fun publishChanges(
        repository: GitHubRepository,
        baseBranch: String,
        newBranch: String,
        commitMessage: String,
        changes: List<GitHubFileChange>,
        openPullRequest: Boolean,
        token: String,
    ): GitHubPublishResult {
        requireToken(token)
        val (owner, name) = repositoryParts(repository.fullName)
        validateBranchName(baseBranch)
        validateBranchName(newBranch)
        if (baseBranch == newBranch || commitMessage.isBlank() || commitMessage.length > MAX_COMMIT_MESSAGE_CHARS ||
            commitMessage.any(Char::isISOControl) || changes.isEmpty() || changes.size > UsageLimits.MAX_FILES_PER_PUBLISH
        ) {
            throw GitHubApiException(GitHubApiException.Kind.INVALID_ARGUMENT)
        }
        val paths = mutableSetOf<String>()
        changes.forEach { change ->
            validateFilePath(change.path)
            if (!paths.add(change.path) || change.content.isEmpty() || change.content.length > MAX_TEXT_FILE_CHARS ||
                change.content.any { it == '\u0000' }
            ) {
                throw GitHubApiException(GitHubApiException.Kind.INVALID_ARGUMENT)
            }
        }

        val repositoryPath = "$API_ROOT/repos/${pathSegment(owner)}/${pathSegment(name)}"
        val encodedBaseRef = pathSegments("heads/$baseBranch")
        val baseRef = readRefSha(repositoryPath, encodedBaseRef, token)
        changes.forEach { change ->
            val currentContent = try {
                readTextFile(repository, baseRef, change.path, token)
            } catch (failure: GitHubApiException) {
                if (failure.kind == GitHubApiException.Kind.NOT_FOUND) null else throw failure
            }
            val stillMatches = if (change.expectedOriginalContent == null) {
                currentContent == null
            } else {
                currentContent == change.expectedOriginalContent
            }
            if (!stillMatches) throw GitHubApiException(GitHubApiException.Kind.CONFLICT)
        }
        val baseCommit = request("$repositoryPath/git/commits/${pathSegment(baseRef)}", token)
            .asObjectOrInvalid()
        val baseTree = baseCommit.getValue("tree").asObjectOrInvalid().requiredString("sha")
        requireGitSha(baseTree)
        val treeSnapshot = request(
            "$repositoryPath/git/trees/${pathSegment(baseTree)}?recursive=1",
            token,
        ).asObjectOrInvalid()
        if (treeSnapshot["truncated"].booleanOrInvalid()) {
            throw GitHubApiException(GitHubApiException.Kind.TOO_LARGE)
        }
        val modesByPath = treeSnapshot["tree"].asArrayOrInvalid().mapNotNull { value ->
            val entry = value.asObjectOrInvalid()
            val path = entry.requiredString("path")
            if (entry.requiredString("type") == "blob") path to entry.requiredString("mode") else null
        }.toMap()
        val changesWithModes = changes.map { change ->
            val mode = if (change.expectedOriginalContent == null) {
                if (modesByPath.containsKey(change.path)) throw GitHubApiException(GitHubApiException.Kind.CONFLICT)
                "100644"
            } else {
                when (val existingMode = modesByPath[change.path]) {
                    "100644", "100755" -> existingMode
                    null -> throw GitHubApiException(GitHubApiException.Kind.CONFLICT)
                    else -> throw GitHubApiException(GitHubApiException.Kind.INVALID_ARGUMENT)
                }
            }
            change to mode
        }
        if (readRefSha(repositoryPath, encodedBaseRef, token) != baseRef) {
            throw GitHubApiException(GitHubApiException.Kind.CONFLICT)
        }

        val treeBody = buildString {
            append("{\"base_tree\":").append(jsonString(baseTree)).append(",\"tree\":[")
            changesWithModes.forEachIndexed { index, (change, mode) ->
                if (index > 0) append(',')
                append("{\"path\":").append(jsonString(change.path))
                    .append(",\"mode\":").append(jsonString(mode)).append(",\"type\":\"blob\",\"content\":")
                    .append(jsonString(change.content)).append('}')
            }
            append("]}")
        }
        val newTree = request("POST", "$repositoryPath/git/trees", token, treeBody)
            .asObjectOrInvalid().requiredString("sha")
        requireGitSha(newTree)
        val commitBody = "{\"message\":${jsonString(commitMessage)},\"tree\":${jsonString(newTree)}," +
            "\"parents\":[${jsonString(baseRef)}]}"
        val newCommit = request("POST", "$repositoryPath/git/commits", token, commitBody)
            .asObjectOrInvalid().requiredString("sha")
        requireGitSha(newCommit)
        if (readRefSha(repositoryPath, encodedBaseRef, token) != baseRef) {
            throw GitHubApiException(GitHubApiException.Kind.CONFLICT)
        }
        val refBody = "{\"ref\":${jsonString("refs/heads/$newBranch")},\"sha\":${jsonString(newCommit)}}"
        request("POST", "$repositoryPath/git/refs", token, refBody)

        val pullRequestUrl = if (openPullRequest) {
            val pullBody = "{\"title\":${jsonString(commitMessage)},\"head\":${jsonString(newBranch)}," +
                "\"base\":${jsonString(baseBranch)},\"body\":${jsonString("Changes approved in NabdCoder.")}}"
            try {
                val url = request("POST", "$repositoryPath/pulls", token, pullBody)
                    .asObjectOrInvalid().requiredString("html_url")
                val allowedUrl = Regex("https://github\\.com/${Regex.escape(owner)}/${Regex.escape(name)}/pull/[0-9]+")
                if (!allowedUrl.matches(url)) throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)
                url
            } catch (failure: GitHubApiException) {
                throw GitHubApiException(failure.kind, failure.httpStatus, partialWriteBranch = newBranch)
            }
        } else {
            null
        }
        return GitHubPublishResult(newBranch, newCommit, pullRequestUrl)
    }

    private fun request(url: String, token: String): JsonValue {
        return request("GET", url, token, null)
    }

    private fun request(method: String, url: String, token: String, body: String?): JsonValue {
        requireToken(token)
        try {
            BiometricSessionLock.requireAccess()
        } catch (_: SecretAccessLockedException) {
            throw GitHubApiException(GitHubApiException.Kind.SECRET_LOCKED)
        }
        val response = try {
            transport.execute(method, url, token, body)
        } catch (error: GitHubApiException) {
            throw error
        } catch (_: Exception) {
            throw GitHubApiException(GitHubApiException.Kind.NETWORK)
        }
        if (response.statusCode !in 200..299) {
            throw GitHubApiException(statusKind(response.statusCode), response.statusCode)
        }
        return try {
            StrictJsonParser(response.body).parse()
        } catch (_: Exception) {
            throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)
        }
    }

    private fun readRefSha(repositoryPath: String, encodedRef: String, token: String): String {
        val sha = request("$repositoryPath/git/ref/$encodedRef", token)
            .asObjectOrInvalid().getValue("object").asObjectOrInvalid().requiredString("sha")
        requireGitSha(sha)
        return sha
    }

    private fun requireToken(token: String) {
        if (token.isBlank() || token.length > MAX_TOKEN_LENGTH || token.any(Char::isISOControl)) {
            throw GitHubApiException(GitHubApiException.Kind.TOKEN_REQUIRED)
        }
    }

    private fun repositoryParts(fullName: String): Pair<String, String> {
        val parts = fullName.split('/')
        if (parts.size != 2 || !OWNER_OR_REPO.matches(parts[0]) || !OWNER_OR_REPO.matches(parts[1])) {
            throw GitHubApiException(GitHubApiException.Kind.INVALID_ARGUMENT)
        }
        return parts[0] to parts[1]
    }

    private fun validateFilePath(path: String) {
        if (path.isBlank() || path.length > MAX_PATH_LENGTH || path.startsWith('/') || path.contains('\\') ||
            path.any(Char::isISOControl) ||
            path.split('/').any { it.isEmpty() || it == "." || it == ".." }
        ) {
            throw GitHubApiException(GitHubApiException.Kind.INVALID_ARGUMENT)
        }
    }

    private fun JsonValue?.asArrayOrInvalid(): List<JsonValue> =
        (this as? JsonValue.ArrayValue)?.values ?: throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)

    private fun JsonValue?.asObjectOrInvalid(): Map<String, JsonValue> =
        (this as? JsonValue.ObjectValue)?.values ?: throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)

    private fun Map<String, JsonValue>.requiredString(key: String): String =
        (this[key] as? JsonValue.StringValue)?.value ?: throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)

    private fun JsonValue?.nullableStringOrInvalid(): String? = when (this) {
        null,
        JsonValue.NullValue -> null
        is JsonValue.StringValue -> value
        else -> throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)
    }

    private fun JsonValue?.booleanOrInvalid(): Boolean =
        (this as? JsonValue.BooleanValue)?.value ?: throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)

    private fun JsonValue?.nullableLongOrInvalid(): Long? = when (this) {
        null,
        JsonValue.NullValue -> null
        is JsonValue.NumberValue -> value.toLongOrNull() ?: throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)
        else -> throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)
    }

    private fun JsonValue.requiredString(key: String): String = asObjectOrInvalid().requiredString(key)

    private fun statusKind(status: Int): GitHubApiException.Kind = when (status) {
        401 -> GitHubApiException.Kind.UNAUTHORIZED
        403 -> GitHubApiException.Kind.FORBIDDEN
        404 -> GitHubApiException.Kind.NOT_FOUND
        429 -> GitHubApiException.Kind.RATE_LIMITED
        else -> GitHubApiException.Kind.HTTP_ERROR
    }

    private fun pathSegment(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    private fun pathSegments(value: String): String = value.split('/').joinToString("/") { pathSegment(it) }
    private fun queryComponent(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun validateBranchName(branch: String) {
        if (branch.isBlank() || branch.length > MAX_BRANCH_LENGTH || branch.startsWith('/') || branch.endsWith('/') ||
            branch.startsWith('.') || branch.endsWith('.') || branch.contains("..") || branch.contains("@{") ||
            branch.any { it.code < 0x20 || it.code == 0x7f } || branch.split('/').any { segment ->
                segment.isEmpty() || segment.startsWith('.') || segment.endsWith('.') || segment.endsWith(".lock") ||
                    segment == "@" || segment.any { it in INVALID_REF_CHARS }
            }
        ) {
            throw GitHubApiException(GitHubApiException.Kind.INVALID_ARGUMENT)
        }
    }

    private fun requireGitSha(value: String) {
        if (!GIT_SHA.matches(value)) throw GitHubApiException(GitHubApiException.Kind.INVALID_RESPONSE)
    }

    private fun jsonString(value: String): String = buildString {
        append('"')
        value.forEach { char ->
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000c' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
            }
        }
        append('"')
    }

    private companion object {
        const val API_ROOT = "https://api.github.com"
        const val PAGE_SIZE = 100
        const val MAX_PAGES = 10
        const val MAX_TOKEN_LENGTH = 500
        const val MAX_QUERY_LENGTH = 128
        const val MAX_PATH_LENGTH = 1_000
        const val MAX_TEXT_FILE_CHARS = 60_000
        const val MAX_BRANCH_LENGTH = 200
        const val MAX_COMMIT_MESSAGE_CHARS = 200
        const val MAX_TEXT_FILE_BYTES = 1_000_000
        val OWNER_OR_REPO = Regex("[A-Za-z0-9_.-]{1,100}")
        val GIT_SHA = Regex("[A-Fa-f0-9]{40,64}")
        val INVALID_REF_CHARS = setOf('~', '^', ':', '?', '*', '[', '\\')
    }
}

private sealed interface JsonValue {
    data class ObjectValue(val values: Map<String, JsonValue>) : JsonValue
    data class ArrayValue(val values: List<JsonValue>) : JsonValue
    data class StringValue(val value: String) : JsonValue
    data class NumberValue(val value: String) : JsonValue
    data class BooleanValue(val value: Boolean) : JsonValue
    data object NullValue : JsonValue
}

/** Small strict JSON reader to keep Phase 3 dependency-free and unit-testable on the JVM. */
private class StrictJsonParser(private val source: String) {
    private var index = 0
    private var depth = 0

    fun parse(): JsonValue {
        skipWhitespace()
        val value = parseValue()
        skipWhitespace()
        if (index != source.length) fail()
        return value
    }

    private fun parseValue(): JsonValue {
        if (++depth > MAX_DEPTH) fail()
        val result = when (peek()) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> JsonValue.StringValue(parseString())
            't' -> { expectLiteral("true"); JsonValue.BooleanValue(true) }
            'f' -> { expectLiteral("false"); JsonValue.BooleanValue(false) }
            'n' -> { expectLiteral("null"); JsonValue.NullValue }
            '-', in '0'..'9' -> JsonValue.NumberValue(parseNumber())
            else -> fail()
        }
        depth--
        return result
    }

    private fun parseObject(): JsonValue.ObjectValue {
        expect('{')
        skipWhitespace()
        val values = linkedMapOf<String, JsonValue>()
        if (take('}')) return JsonValue.ObjectValue(values)
        while (true) {
            skipWhitespace()
            if (peek() != '"') fail()
            val key = parseString()
            skipWhitespace()
            expect(':')
            skipWhitespace()
            values[key] = parseValue()
            skipWhitespace()
            if (take('}')) return JsonValue.ObjectValue(values)
            expect(',')
        }
    }

    private fun parseArray(): JsonValue.ArrayValue {
        expect('[')
        skipWhitespace()
        val values = mutableListOf<JsonValue>()
        if (take(']')) return JsonValue.ArrayValue(values)
        while (true) {
            skipWhitespace()
            values += parseValue()
            skipWhitespace()
            if (take(']')) return JsonValue.ArrayValue(values)
            expect(',')
        }
    }

    private fun parseString(): String {
        expect('"')
        val result = StringBuilder()
        while (index < source.length) {
            val char = source[index++]
            when {
                char == '"' -> return result.toString()
                char == '\\' -> {
                    if (index >= source.length) fail()
                    when (val escaped = source[index++]) {
                        '"', '\\', '/' -> result.append(escaped)
                        'b' -> result.append('\b')
                        'f' -> result.append('\u000c')
                        'n' -> result.append('\n')
                        'r' -> result.append('\r')
                        't' -> result.append('\t')
                        'u' -> {
                            if (index + 4 > source.length) fail()
                            val code = source.substring(index, index + 4).toIntOrNull(16) ?: fail()
                            result.append(code.toChar())
                            index += 4
                        }
                        else -> fail()
                    }
                }
                char.code < 0x20 -> fail()
                else -> result.append(char)
            }
        }
        fail()
    }

    private fun parseNumber(): String {
        val start = index
        take('-')
        if (take('0')) {
            if (peekOrNull()?.isDigit() == true) fail()
        } else {
            if (peekOrNull()?.let { it in '1'..'9' } != true) fail()
            while (peekOrNull()?.isDigit() == true) index++
        }
        if (take('.')) {
            if (peekOrNull()?.isDigit() != true) fail()
            while (peekOrNull()?.isDigit() == true) index++
        }
        if (take('e') || take('E')) {
            if (!take('+')) take('-')
            if (peekOrNull()?.isDigit() != true) fail()
            while (peekOrNull()?.isDigit() == true) index++
        }
        return source.substring(start, index)
    }

    private fun expectLiteral(value: String) {
        if (!source.startsWith(value, index)) fail()
        index += value.length
    }

    private fun skipWhitespace() {
        while (peekOrNull() == ' ' || peekOrNull() == '\n' || peekOrNull() == '\r' || peekOrNull() == '\t') index++
    }

    private fun peek(): Char = peekOrNull() ?: fail()
    private fun peekOrNull(): Char? = source.getOrNull(index)
    private fun expect(expected: Char) { if (!take(expected)) fail() }
    private fun take(expected: Char): Boolean = if (peekOrNull() == expected) { index++; true } else false
    private fun fail(): Nothing = throw IllegalArgumentException("Invalid JSON")

    private companion object { const val MAX_DEPTH = 100 }
}

private fun httpStatusKind(status: Int): GitHubApiException.Kind = when (status) {
    401 -> GitHubApiException.Kind.UNAUTHORIZED
    403 -> GitHubApiException.Kind.FORBIDDEN
    404 -> GitHubApiException.Kind.NOT_FOUND
    429 -> GitHubApiException.Kind.RATE_LIMITED
    else -> GitHubApiException.Kind.HTTP_ERROR
}
