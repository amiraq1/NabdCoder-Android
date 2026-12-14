package com.example.nabdcoder.ui.review

import com.example.nabdcoder.agent.AgentSessionTarget
import com.example.nabdcoder.agent.ProposedEdit
import com.example.nabdcoder.github.GitHubFileChange
import com.example.nabdcoder.github.GitHubPublishResult
import com.example.nabdcoder.github.GitHubRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewApprovalGateTest {
    private val target = AgentSessionTarget(GitHubRepository("octo/demo", null, "main", false), "main")

    @Test
    fun cancellingExplicitConsentPreventsEveryPublisherCall() {
        var calls = 0
        val gate = ReviewApprovalGate { _, _, _, _, _, _ ->
            calls++
            GitHubPublishResult("nabd/change-1", "a".repeat(40), null)
        }

        val result = gate.submit(
            target = target,
            proposals = listOf(reviewed("README.md", FileReviewDecision.APPROVED)),
            newBranch = "nabd/change-1",
            commitMessage = "Update README",
            action = ReviewPublishAction.COMMIT_TO_NEW_BRANCH,
            writeToken = "mock-token",
            explicitlyConfirmed = false,
        )

        assertEquals(ReviewPublishOutcome.ConsentRequired, result)
        assertEquals(0, calls)
    }

    @Test
    fun rejectedFilesAreNotSentAndAnAllRejectedReviewCannotWrite() {
        val sentChanges = mutableListOf<List<GitHubFileChange>>()
        val gate = ReviewApprovalGate { _, _, _, changes, _, _ ->
            sentChanges += changes
            GitHubPublishResult("nabd/change-1", "a".repeat(40), null)
        }
        val rejectedOnly = gate.submit(
            target,
            listOf(reviewed("README.md", FileReviewDecision.REJECTED)),
            "nabd/change-1",
            "Update README",
            ReviewPublishAction.COMMIT_TO_NEW_BRANCH,
            "mock-token",
            explicitlyConfirmed = true,
        )
        assertEquals(ReviewPublishOutcome.NoApprovedFiles, rejectedOnly)
        assertTrue(sentChanges.isEmpty())

        val result = gate.submit(
            target,
            listOf(
                reviewed("README.md", FileReviewDecision.APPROVED),
                reviewed("src/Unsafe.kt", FileReviewDecision.REJECTED),
            ),
            "nabd/change-1",
            "Update README",
            ReviewPublishAction.OPEN_PULL_REQUEST,
            "mock-token",
            explicitlyConfirmed = true,
        )

        assertEquals(listOf("README.md"), sentChanges.single().map { it.path })
        assertEquals("approved:README.md", sentChanges.single().single().content)
        assertTrue(result is ReviewPublishOutcome.Published)
        assertEquals(listOf("README.md"), (result as ReviewPublishOutcome.Published).paths)
    }

    @Test
    fun requiresSeparateWriteTokenBeforeInvokingPublisher() {
        var calls = 0
        val gate = ReviewApprovalGate { _, _, _, _, _, _ ->
            calls++
            GitHubPublishResult("nabd/change-1", "a".repeat(40), null)
        }

        val result = gate.submit(
            target,
            listOf(reviewed("README.md", FileReviewDecision.APPROVED)),
            "nabd/change-1",
            "Update README",
            ReviewPublishAction.COMMIT_TO_NEW_BRANCH,
            "",
            explicitlyConfirmed = true,
        )

        assertEquals(ReviewPublishOutcome.WriteTokenRequired, result)
        assertEquals(0, calls)
    }

    @Test
    fun reviewDraftIsBoundToItsOriginatingRepositoryAndBranch() {
        val draft = ReviewDraft(target, listOf(reviewed("README.md", FileReviewDecision.PENDING).proposal))

        assertTrue(draft.isFor(target))
        assertTrue(!draft.isFor(target.copy(branch = "release")))
        assertTrue(!draft.isFor(target.copy(repository = GitHubRepository("octo/other", null, "main", false))))
        assertTrue(!draft.isFor(null))
    }

    private fun reviewed(path: String, decision: FileReviewDecision) = ReviewedProposal(
        proposal = ProposedEdit(
            path = path,
            diff = "diff for $path",
            isNewFile = false,
            originalContent = "original:$path",
            proposedContent = "approved:$path",
        ),
        decision = decision,
    )
}
