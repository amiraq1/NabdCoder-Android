package com.example.nabdcoder.providers

import com.example.nabdcoder.secrets.BiometricSessionLock
import com.example.nabdcoder.secrets.SecretAccessLockedException
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection

internal data class ChatToolCall(
    val id: String,
    val name: String,
    val arguments: String,
)

internal data class ChatRequestMessage(
    val role: String,
    val content: String?,
    val toolCallId: String? = null,
    val toolCalls: List<ChatToolCall> = emptyList(),
)

internal data class ChatCompletion(val message: ChatRequestMessage)

class ChatCompletionException(
    val kind: Kind,
    val httpStatus: Int? = null,
) : Exception() {
    enum class Kind {
        INVALID_CONFIGURATION,
        NETWORK,
        UNAUTHORIZED,
        FORBIDDEN,
        RATE_LIMITED,
        HTTP_ERROR,
        INVALID_RESPONSE,
        TOO_LARGE,
        SECRET_LOCKED,
        CANCELLED,
    }
}

/** Cancellation disconnects the active HTTPS request so a blocked stream can stop promptly. */
class ChatCancellation {
    private val cancelled = AtomicBoolean(false)
    private val activeConnection = AtomicReference<HttpsURLConnection?>(null)

    val isCancelled: Boolean get() = cancelled.get()

    fun cancel() {
        cancelled.set(true)
        activeConnection.getAndSet(null)?.disconnect()
    }

    internal fun throwIfCancelled() {
        if (isCancelled) throw ChatCompletionException(ChatCompletionException.Kind.CANCELLED)
    }

    internal fun attach(connection: HttpsURLConnection) {
        activeConnection.set(connection)
        if (isCancelled && activeConnection.compareAndSet(connection, null)) {
            connection.disconnect()
            throw ChatCompletionException(ChatCompletionException.Kind.CANCELLED)
        }
    }

    internal fun detach(connection: HttpsURLConnection) {
        activeConnection.compareAndSet(connection, null)
    }
}

internal interface OpenAiChatTransport {
    fun stream(
        url: String,
        apiKey: String,
        requestBody: ByteArray,
        cancellation: ChatCancellation,
        onLine: (String) -> Boolean,
    ): Int
}

internal class SseCompletionGuard {
    private var sawData = false
    private var sawDone = false

    fun accept(data: String): Boolean {
        if (data == "[DONE]") {
            sawDone = true
            return false
        }
        if (data.isNotEmpty()) sawData = true
        return true
    }

    fun requireComplete() {
        if (!sawData || !sawDone) {
            throw ChatCompletionException(ChatCompletionException.Kind.INVALID_RESPONSE)
        }
    }
}

private class UrlConnectionOpenAiChatTransport : OpenAiChatTransport {
    override fun stream(
        url: String,
        apiKey: String,
        requestBody: ByteArray,
        cancellation: ChatCancellation,
        onLine: (String) -> Boolean,
    ): Int {
        var connection: HttpsURLConnection? = null
        return try {
            cancellation.throwIfCancelled()
            connection = URL(url).openConnection() as? HttpsURLConnection
                ?: throw ChatCompletionException(ChatCompletionException.Kind.INVALID_CONFIGURATION)
            cancellation.attach(connection)
            connection.instanceFollowRedirects = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.useCaches = false
            connection.setRequestProperty("Accept", "text/event-stream")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Authorization", "Bearer $apiKey")
            connection.setRequestProperty("User-Agent", "NabdCoder-Android")
            connection.outputStream.use { output ->
                output.write(requestBody)
                output.flush()
            }
            cancellation.throwIfCancelled()
            val status = connection.responseCode
            if (status !in 200..299) {
                connection.errorStream?.close()
                status
            } else {
                val reader = BufferedReader(InputStreamReader(connection.inputStream, StandardCharsets.UTF_8))
                reader.use {
                    var totalChars = 0L
                    while (true) {
                        cancellation.throwIfCancelled()
                        val line = readBoundedLine(it) ?: break
                        totalChars += line.length + 1
                        if (totalChars > MAX_STREAM_CHARS) {
                            throw ChatCompletionException(ChatCompletionException.Kind.TOO_LARGE)
                        }
                        if (!onLine(line)) break
                    }
                }
                status
            }
        } catch (error: ChatCompletionException) {
            throw error
        } catch (_: IOException) {
            if (cancellation.isCancelled) {
                throw ChatCompletionException(ChatCompletionException.Kind.CANCELLED)
            }
            throw ChatCompletionException(ChatCompletionException.Kind.NETWORK)
        } catch (_: Exception) {
            if (cancellation.isCancelled) {
                throw ChatCompletionException(ChatCompletionException.Kind.CANCELLED)
            }
            throw ChatCompletionException(ChatCompletionException.Kind.NETWORK)
        } finally {
            connection?.let {
                cancellation.detach(it)
                it.disconnect()
            }
        }
    }

    private fun readBoundedLine(reader: BufferedReader): String? {
        val line = StringBuilder()
        while (true) {
            val next = reader.read()
            if (next < 0) return if (line.isEmpty()) null else line.toString()
            if (next == '\n'.code) return line.toString()
            if (next != '\r'.code) {
                if (line.length >= MAX_LINE_CHARS) {
                    throw ChatCompletionException(ChatCompletionException.Kind.TOO_LARGE)
                }
                line.append(next.toChar())
            }
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 60_000
        const val MAX_LINE_CHARS = 1_000_000
        const val MAX_STREAM_CHARS = 4_000_000
    }
}

/** HTTPS-only OpenAI-compatible streaming client. It never returns raw provider error bodies. */
class OpenAiChatClient internal constructor(
    private val transport: OpenAiChatTransport = UrlConnectionOpenAiChatTransport(),
) {
    internal fun streamCompletion(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<ChatRequestMessage>,
        tools: List<JSONObject>,
        cancellation: ChatCancellation,
        onContentDelta: (String) -> Unit,
    ): ChatCompletion {
        val endpoint = chatEndpoint(baseUrl)
        if (apiKey.isBlank() || apiKey.length > MAX_API_KEY_LENGTH || apiKey.any(Char::isISOControl) ||
            model.isBlank() || model.length > MAX_MODEL_LENGTH || model.any(Char::isISOControl)
        ) {
            throw ChatCompletionException(ChatCompletionException.Kind.INVALID_CONFIGURATION)
        }
        cancellation.throwIfCancelled()
        try {
            BiometricSessionLock.requireAccess()
        } catch (_: SecretAccessLockedException) {
            throw ChatCompletionException(ChatCompletionException.Kind.SECRET_LOCKED)
        }
        val payload = buildRequest(model, messages, tools).toString().toByteArray(StandardCharsets.UTF_8)
        if (payload.size > MAX_REQUEST_BYTES) {
            throw ChatCompletionException(ChatCompletionException.Kind.TOO_LARGE)
        }

        val content = StringBuilder()
        val toolCalls = sortedMapOf<Int, MutableToolCall>()
        val completionGuard = SseCompletionGuard()
        val status = transport.stream(endpoint, apiKey, payload, cancellation) { line ->
            cancellation.throwIfCancelled()
            if (!line.startsWith("data:")) return@stream true
            val data = line.substringAfter("data:").trim()
            if (!completionGuard.accept(data)) return@stream false
            if (data.isEmpty()) return@stream true
            val chunk = try {
                JSONObject(data)
            } catch (_: Exception) {
                throw ChatCompletionException(ChatCompletionException.Kind.INVALID_RESPONSE)
            }
            val choices = chunk.optJSONArray("choices")
                ?: throw ChatCompletionException(ChatCompletionException.Kind.INVALID_RESPONSE)
            if (choices.length() == 0) return@stream true
            val delta = choices.optJSONObject(0)?.optJSONObject("delta") ?: return@stream true
            val textDelta = delta.opt("content") as? String
            if (!textDelta.isNullOrEmpty()) {
                if (content.length + textDelta.length > MAX_ASSISTANT_CHARS) {
                    throw ChatCompletionException(ChatCompletionException.Kind.TOO_LARGE)
                }
                content.append(textDelta)
                onContentDelta(textDelta)
            }
            appendToolCallDeltas(delta.optJSONArray("tool_calls"), toolCalls)
            true
        }
        cancellation.throwIfCancelled()
        if (status !in 200..299) throw httpException(status)
        completionGuard.requireComplete()

        val completedToolCalls = toolCalls.values.map { call ->
            val id = call.id.toString()
            val name = call.name.toString()
            if (id.isBlank() || id.length > MAX_TOOL_ID_CHARS || name.isBlank() || name.length > MAX_TOOL_NAME_CHARS) {
                throw ChatCompletionException(ChatCompletionException.Kind.INVALID_RESPONSE)
            }
            ChatToolCall(id, name, call.arguments.toString())
        }
        if (content.isEmpty() && completedToolCalls.isEmpty()) {
            throw ChatCompletionException(ChatCompletionException.Kind.INVALID_RESPONSE)
        }
        return ChatCompletion(
            ChatRequestMessage("assistant", content.toString(), toolCalls = completedToolCalls),
        )
    }

    private fun buildRequest(model: String, messages: List<ChatRequestMessage>, tools: List<JSONObject>): JSONObject {
        val jsonMessages = JSONArray()
        messages.forEach { message ->
            val item = JSONObject().put("role", message.role)
            message.content?.let { item.put("content", it) }
            message.toolCallId?.let { item.put("tool_call_id", it) }
            if (message.toolCalls.isNotEmpty()) {
                val calls = JSONArray()
                message.toolCalls.forEach { call ->
                    calls.put(
                        JSONObject()
                            .put("id", call.id)
                            .put("type", "function")
                            .put(
                                "function",
                                JSONObject().put("name", call.name).put("arguments", call.arguments),
                            ),
                    )
                }
                item.put("tool_calls", calls)
            }
            jsonMessages.put(item)
        }
        val request = JSONObject()
            .put("model", model)
            .put("messages", jsonMessages)
            .put("stream", true)
        if (tools.isNotEmpty()) {
            val definitions = JSONArray()
            tools.forEach { definitions.put(JSONObject(it.toString())) }
            request.put("tools", definitions)
            request.put("tool_choice", "auto")
        }
        return request
    }

    private fun appendToolCallDeltas(array: JSONArray?, destination: MutableMap<Int, MutableToolCall>) {
        if (array == null) return
        if (array.length() > MAX_TOOL_CALLS) {
            throw ChatCompletionException(ChatCompletionException.Kind.TOO_LARGE)
        }
        for (position in 0 until array.length()) {
            val item = array.optJSONObject(position)
                ?: throw ChatCompletionException(ChatCompletionException.Kind.INVALID_RESPONSE)
            val index = item.optInt("index", position)
            if (index !in 0 until MAX_TOOL_CALLS) {
                throw ChatCompletionException(ChatCompletionException.Kind.TOO_LARGE)
            }
            val call = destination.getOrPut(index) { MutableToolCall() }
            (item.opt("id") as? String)?.let { call.id.append(it) }
            val function = item.optJSONObject("function")
            (function?.opt("name") as? String)?.let { call.name.append(it) }
            (function?.opt("arguments") as? String)?.let {
                if (call.arguments.length + it.length > MAX_TOOL_ARGUMENT_CHARS) {
                    throw ChatCompletionException(ChatCompletionException.Kind.TOO_LARGE)
                }
                call.arguments.append(it)
            }
            if (call.id.length > MAX_TOOL_ID_CHARS || call.name.length > MAX_TOOL_NAME_CHARS) {
                throw ChatCompletionException(ChatCompletionException.Kind.TOO_LARGE)
            }
        }
    }

    private fun chatEndpoint(baseUrl: String): String {
        val uri = try {
            URI(baseUrl)
        } catch (_: Exception) {
            throw ChatCompletionException(ChatCompletionException.Kind.INVALID_CONFIGURATION)
        }
        if (!uri.isAbsolute || !uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank() ||
            uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null
        ) {
            throw ChatCompletionException(ChatCompletionException.Kind.INVALID_CONFIGURATION)
        }
        return "${baseUrl.trimEnd('/')}/chat/completions"
    }

    private fun httpException(status: Int): ChatCompletionException = ChatCompletionException(
        kind = when (status) {
            401 -> ChatCompletionException.Kind.UNAUTHORIZED
            403 -> ChatCompletionException.Kind.FORBIDDEN
            429 -> ChatCompletionException.Kind.RATE_LIMITED
            else -> ChatCompletionException.Kind.HTTP_ERROR
        },
        httpStatus = status,
    )

    private class MutableToolCall {
        val id = StringBuilder()
        val name = StringBuilder()
        val arguments = StringBuilder()
    }

    private companion object {
        const val MAX_API_KEY_LENGTH = 500
        const val MAX_MODEL_LENGTH = 200
        const val MAX_REQUEST_BYTES = 512 * 1024
        const val MAX_ASSISTANT_CHARS = 128 * 1024
        const val MAX_TOOL_CALLS = 8
        const val MAX_TOOL_ID_CHARS = 200
        const val MAX_TOOL_NAME_CHARS = 80
        const val MAX_TOOL_ARGUMENT_CHARS = 64 * 1024
    }
}
