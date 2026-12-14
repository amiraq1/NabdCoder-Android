package com.example.nabdcoder.agent

import com.example.nabdcoder.github.GitHubRepository

/** The repository and branch selected by the user for one in-memory agent session. */
data class AgentSessionTarget(
    val repository: GitHubRepository,
    val branch: String,
)

data class ProposedEdit(
    val path: String,
    val diff: String,
    val isNewFile: Boolean,
    val originalContent: String,
    val proposedContent: String,
)

sealed interface AgentSessionEvent {
    data class Status(val message: String) : AgentSessionEvent
    data class ContentDelta(val text: String) : AgentSessionEvent
    data class ProposalReady(val proposal: ProposedEdit) : AgentSessionEvent
    data object ToolFailed : AgentSessionEvent
    data object Completed : AgentSessionEvent
    data object Cancelled : AgentSessionEvent
    data class Failed(val kind: FailureKind, val httpStatus: Int? = null) : AgentSessionEvent
}

enum class FailureKind {
    PROVIDER_CONFIGURATION,
    PROVIDER_NETWORK,
    PROVIDER_UNAUTHORIZED,
    PROVIDER_FORBIDDEN,
    PROVIDER_RATE_LIMITED,
    PROVIDER_HTTP,
    PROVIDER_RESPONSE,
    PROVIDER_TOO_LARGE,
    SECRET_LOCKED,
    GITHUB,
    SESSION_LIMIT,
    INVALID_TASK,
    CANCELLED,
}
