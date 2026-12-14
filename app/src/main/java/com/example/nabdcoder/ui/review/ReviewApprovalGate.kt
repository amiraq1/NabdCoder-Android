package com.example.nabdcoder.ui.review

import com.example.nabdcoder.agent.AgentSessionTarget
import com.example.nabdcoder.agent.ProposedEdit
import com.example.nabdcoder.github.GitHubFileChange
import com.example.nabdcoder.github.GitHubPublishResult

internal enum class FileReviewDecision {
    PENDING,
    APPROVED,
    REJECTED,
}

internal data class ReviewedProposal(
    val proposal: ProposedEdit,
    val decision: FileReviewDecision,
)

internal data class ReviewDraft(
    val target: AgentSessionTarget,
    val proposals: List<ProposedEdit>,
)

internal fun ReviewDraft.isFor(target: AgentSessionTarget?): Boolean = this.target == target

internal enum class ReviewPublishAction {
    COMMIT_TO_NEW_BRANCH,
    OPEN_PULL_REQUEST,
}

internal fun interface ApprovedChangePublisher {
    fun publish(
        target: AgentSessionTarget,
        newBranch: String,
        commitMessage: String,
        changes: List<GitHubFileChange>,
        openPullRequest: Boolean,
        writeToken: String,
    ): GitHubPublishResult
}

internal sealed interface ReviewPublishOutcome {
    data object ConsentRequired : ReviewPublishOutcome
    data object NoApprovedFiles : ReviewPublishOutcome
    data object WriteTokenRequired : ReviewPublishOutcome
    data class Published(
        val result: GitHubPublishResult,
        val paths: List<String>,
    ) : ReviewPublishOutcome
}

/** The only UI-facing path to a publish operation; consent is checked before the publisher is invoked. */
internal class ReviewApprovalGate(private val publisher: ApprovedChangePublisher) {
    fun submit(
        target: AgentSessionTarget,
        proposals: List<ReviewedProposal>,
        newBranch: String,
        commitMessage: String,
        action: ReviewPublishAction,
        writeToken: String,
        explicitlyConfirmed: Boolean,
    ): ReviewPublishOutcome {
        if (!explicitlyConfirmed) return ReviewPublishOutcome.ConsentRequired
        val approved = proposals.filter { it.decision == FileReviewDecision.APPROVED }
        if (approved.isEmpty()) return ReviewPublishOutcome.NoApprovedFiles
        if (writeToken.isBlank()) return ReviewPublishOutcome.WriteTokenRequired
        val changes = approved.map {
            GitHubFileChange(
                path = it.proposal.path,
                content = it.proposal.proposedContent,
                expectedOriginalContent = if (it.proposal.isNewFile) null else it.proposal.originalContent,
            )
        }
        val result = publisher.publish(
            target = target,
            newBranch = newBranch,
            commitMessage = commitMessage,
            changes = changes,
            openPullRequest = action == ReviewPublishAction.OPEN_PULL_REQUEST,
            writeToken = writeToken,
        )
        return ReviewPublishOutcome.Published(result, approved.map { it.proposal.path })
    }
}
