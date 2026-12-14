package com.example.nabdcoder.providers

import com.example.nabdcoder.secrets.BiometricSessionLock
import com.example.nabdcoder.secrets.SecretAccessLockedException
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class OpenAiCompatibleConnectionTester {
    fun test(baseUrl: String, apiKey: String): ConnectionTestOutcome {
        val normalizedBaseUrl = normalizeBaseUrl(baseUrl)
            ?: return ConnectionTestOutcome.Failure(ConnectionTestOutcome.Reason.INVALID_URL)
        if (apiKey.isBlank()) {
            return ConnectionTestOutcome.Failure(ConnectionTestOutcome.Reason.KEY_UNAVAILABLE)
        }

        var connection: HttpsURLConnection? = null
        return try {
            val endpoint = URL("${normalizedBaseUrl.trimEnd('/')}/models")
            connection = endpoint.openConnection() as? HttpsURLConnection
                ?: return ConnectionTestOutcome.Failure(ConnectionTestOutcome.Reason.INVALID_URL)
            connection.instanceFollowRedirects = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.requestMethod = "GET"
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $apiKey")

            BiometricSessionLock.requireAccess()
            val status = connection.responseCode
            if (status !in HTTP_SUCCESS_RANGE) {
                connection.errorStream?.close()
                ConnectionTestOutcome.Failure(ConnectionTestOutcome.Reason.HTTP_STATUS, status)
            } else {
                val responseBody = connection.inputStream.bufferedReader(Charsets.UTF_8).use(::readBounded)
                val data = JSONObject(responseBody).optJSONArray("data")
                    ?: return ConnectionTestOutcome.Failure(ConnectionTestOutcome.Reason.INVALID_RESPONSE)
                val models = buildList {
                    for (index in 0 until data.length()) {
                        val id = data.optJSONObject(index)?.optString("id")?.trim().orEmpty()
                        if (id.isNotEmpty()) add(id)
                    }
                }.distinct().take(MAX_MODELS)
                ConnectionTestOutcome.Success(models)
            }
        } catch (_: SecretAccessLockedException) {
            ConnectionTestOutcome.Failure(ConnectionTestOutcome.Reason.SECRET_LOCKED)
        } catch (_: IOException) {
            ConnectionTestOutcome.Failure(ConnectionTestOutcome.Reason.NETWORK)
        } catch (_: Exception) {
            ConnectionTestOutcome.Failure(ConnectionTestOutcome.Reason.INVALID_RESPONSE)
        } finally {
            connection?.disconnect()
        }
    }

    fun normalizeBaseUrl(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return null
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        if (!uri.isAbsolute || !uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) {
            return null
        }
        return uri.toASCIIString().trimEnd('/')
    }

    private fun readBounded(reader: java.io.Reader): String {
        val result = StringBuilder()
        val buffer = CharArray(4_096)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            if (result.length + count > MAX_RESPONSE_CHARS) throw IOException()
            result.append(buffer, 0, count)
        }
        return result.toString()
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 15_000
        const val MAX_RESPONSE_CHARS = 1_048_576
        const val MAX_MODELS = 200
        val HTTP_SUCCESS_RANGE = 200..299
    }
}
