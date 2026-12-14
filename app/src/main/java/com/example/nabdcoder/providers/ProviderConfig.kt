package com.example.nabdcoder.providers

data class ProviderConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val selectedModel: String?,
)

sealed class ConnectionTestOutcome {
    data class Success(val models: List<String>) : ConnectionTestOutcome()

    data class Failure(
        val reason: Reason,
        val httpStatus: Int? = null,
    ) : ConnectionTestOutcome()

    enum class Reason {
        INVALID_CONFIGURATION,
        INVALID_URL,
        KEY_UNAVAILABLE,
        SECRET_LOCKED,
        HTTP_STATUS,
        INVALID_RESPONSE,
        NETWORK,
    }
}
