package com.example.nabdcoder.ui.review

import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.nabdcoder.R
import com.example.nabdcoder.agent.AgentSessionTarget
import com.example.nabdcoder.agent.ProposedEdit
import com.example.nabdcoder.github.GitHubApiException
import com.example.nabdcoder.github.GitHubConnectionManager
import com.example.nabdcoder.log.OperationHistory
import com.example.nabdcoder.log.OperationKind
import com.example.nabdcoder.log.SharedPreferencesOperationHistoryStorage
import com.example.nabdcoder.ui.motion.MotionSection

@Composable
internal fun ReviewContent(draft: ReviewDraft?, currentTarget: AgentSessionTarget?) {
    val target = draft?.target
    val proposals = draft?.proposals.orEmpty()
    val targetMatchesCurrent = draft?.isFor(currentTarget) == true
    val context = LocalContext.current
    val resources = LocalResources.current
    val history = remember(context) {
        OperationHistory(SharedPreferencesOperationHistoryStorage(context.applicationContext))
    }
    val githubManager = remember(context) { GitHubConnectionManager(context.applicationContext) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val decisions = remember(proposals) {
        mutableStateMapOf<String, FileReviewDecision>().apply {
            proposals.forEach { this[it.path] = FileReviewDecision.PENDING }
        }
    }
    val gate = remember(githubManager) {
        ReviewApprovalGate { publishTarget, newBranch, commitMessage, changes, openPullRequest, writeToken ->
            githubManager.publishApprovedChanges(
                repository = publishTarget.repository,
                baseBranch = publishTarget.branch,
                newBranch = newBranch,
                commitMessage = commitMessage,
                changes = changes,
                openPullRequest = openPullRequest,
                writeToken = writeToken,
            )
        }
    }
    var branchName by remember(target?.repository?.fullName, target?.branch, proposals) {
        mutableStateOf("nabd/changes-${System.currentTimeMillis()}")
    }
    var commitMessage by remember(proposals) {
        mutableStateOf("Update ${proposals.size} file${if (proposals.size == 1) "" else "s"}")
    }
    var action by remember { mutableStateOf(ReviewPublishAction.COMMIT_TO_NEW_BRANCH) }
    var writeToken by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var showConfirmation by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var outcome by remember { mutableStateOf<ReviewPublishOutcome.Published?>(null) }

    val reviewed = proposals.map { proposal ->
        ReviewedProposal(proposal, decisions[proposal.path] ?: FileReviewDecision.PENDING)
    }
    val approvedCount = reviewed.count { it.decision == FileReviewDecision.APPROVED }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.review_intro), style = MaterialTheme.typography.bodyLarge)
        if (target == null) {
            Text(stringResource(R.string.review_no_target), style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(
                stringResource(R.string.review_target, target.repository.fullName, target.branch),
                style = MaterialTheme.typography.titleSmall,
            )
            if (!targetMatchesCurrent) {
                Text(stringResource(R.string.review_target_mismatch), color = MaterialTheme.colorScheme.error)
            }
        }
        if (proposals.isEmpty()) {
            Text(stringResource(R.string.review_no_proposals), style = MaterialTheme.typography.bodyMedium)
        }

        MotionSection(visible = proposals.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                proposals.forEach { proposal ->
                    key(proposal.path) {
                        val decision = decisions[proposal.path] ?: FileReviewDecision.PENDING
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    stringResource(
                                        if (proposal.isNewFile) R.string.review_new_file_title else R.string.review_file_title,
                                        proposal.path,
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                AnimatedContent(
                                    targetState = decision,
                                    transitionSpec = {
                                        fadeIn(animationSpec = tween(110)) togetherWith
                                            fadeOut(animationSpec = tween(80))
                                    },
                                    label = "review-decision-label",
                                ) { currentDecision ->
                                    Text(
                                        stringResource(
                                            when (currentDecision) {
                                                FileReviewDecision.PENDING -> R.string.review_status_pending
                                                FileReviewDecision.APPROVED -> R.string.review_status_approved
                                                FileReviewDecision.REJECTED -> R.string.review_status_rejected
                                            },
                                        ),
                                        color = when (currentDecision) {
                                            FileReviewDecision.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
                                            FileReviewDecision.APPROVED -> MaterialTheme.colorScheme.primary
                                            FileReviewDecision.REJECTED -> MaterialTheme.colorScheme.error
                                        },
                                    )
                                }
                                SelectionContainer {
                                    Text(
                                        proposal.diff,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            decisions[proposal.path] = FileReviewDecision.APPROVED
                                            outcome = null
                                            errorMessage = null
                                        },
                                        enabled = !isBusy && decision != FileReviewDecision.APPROVED,
                                    ) {
                                        Text(stringResource(R.string.review_approve_file))
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            decisions[proposal.path] = FileReviewDecision.REJECTED
                                            outcome = null
                                            errorMessage = null
                                        },
                                        enabled = !isBusy && decision != FileReviewDecision.REJECTED,
                                    ) {
                                        Text(stringResource(R.string.review_reject_file))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (target != null && proposals.isNotEmpty()) {
            Text(stringResource(R.string.review_approved_count, approvedCount), style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = branchName,
                onValueChange = { branchName = it; errorMessage = null; outcome = null },
                label = { Text(stringResource(R.string.review_branch_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !isBusy,
            )
            OutlinedTextField(
                value = commitMessage,
                onValueChange = { commitMessage = it; errorMessage = null; outcome = null },
                label = { Text(stringResource(R.string.review_commit_message_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !isBusy,
            )
            Text(stringResource(R.string.review_action_label), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (action == ReviewPublishAction.COMMIT_TO_NEW_BRANCH) {
                    Button(onClick = { outcome = null }, enabled = !isBusy) {
                        Text(stringResource(R.string.review_action_commit))
                    }
                } else {
                    OutlinedButton(
                        onClick = { action = ReviewPublishAction.COMMIT_TO_NEW_BRANCH; outcome = null },
                        enabled = !isBusy,
                    ) {
                        Text(stringResource(R.string.review_action_commit))
                    }
                }
                if (action == ReviewPublishAction.OPEN_PULL_REQUEST) {
                    Button(onClick = { outcome = null }, enabled = !isBusy) {
                        Text(stringResource(R.string.review_action_pr))
                    }
                } else {
                    OutlinedButton(
                        onClick = { action = ReviewPublishAction.OPEN_PULL_REQUEST; outcome = null },
                        enabled = !isBusy,
                    ) {
                        Text(stringResource(R.string.review_action_pr))
                    }
                }
            }
            OutlinedTextField(
                value = writeToken,
                onValueChange = { writeToken = it; errorMessage = null },
                label = { Text(stringResource(R.string.review_write_token_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                enabled = !isBusy,
            )
            Text(stringResource(R.string.review_write_token_help), style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = { showConfirmation = true },
                enabled = !isBusy && targetMatchesCurrent && approvedCount > 0 && branchName.isNotBlank() &&
                    commitMessage.isNotBlank() && writeToken.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.review_publish_button))
            }
        }

        MotionSection(visible = isBusy) {
            Text(stringResource(R.string.review_submitting), color = MaterialTheme.colorScheme.primary)
        }
        MotionSection(visible = errorMessage != null) {
            errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        MotionSection(visible = outcome != null) {
            outcome?.let { published ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        stringResource(
                            if (published.result.pullRequestUrl == null) R.string.review_success_commit
                            else R.string.review_success_pr,
                            published.result.branchName,
                            published.result.commitSha,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    published.result.pullRequestUrl?.let { url ->
                        SelectionContainer { Text(url, fontFamily = FontFamily.Monospace) }
                    }
                    Text(stringResource(R.string.review_published_paths, published.paths.joinToString(", ")))
                }
            }
            }
        }
    }

    if (showConfirmation && target != null) {
        val selectedPaths = reviewed.filter { it.decision == FileReviewDecision.APPROVED }.joinToString("\n") { "• ${it.proposal.path}" }
        AlertDialog(
            onDismissRequest = { showConfirmation = false; writeToken = "" },
            title = { Text(stringResource(R.string.review_confirmation_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.review_confirmation_target, target.repository.fullName, target.branch))
                    Text(stringResource(R.string.review_confirmation_branch, branchName))
                    Text(stringResource(R.string.review_confirmation_action, stringResource(
                        if (action == ReviewPublishAction.OPEN_PULL_REQUEST) R.string.review_action_pr
                        else R.string.review_action_commit,
                    )))
                    Text(stringResource(R.string.review_confirmation_files))
                    SelectionContainer { Text(selectedPaths, fontFamily = FontFamily.Monospace) }
                    Text(stringResource(R.string.review_confirmation_irreversible))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!targetMatchesCurrent) {
                        showConfirmation = false
                        writeToken = ""
                        errorMessage = resources.getString(R.string.review_target_mismatch)
                        return@TextButton
                    }
                    showConfirmation = false
                    isBusy = true
                    errorMessage = null
                    outcome = null
                    val submittedTarget = target
                    val submittedProposals = reviewed
                    val submittedBranch = branchName.trim()
                    val submittedMessage = commitMessage.trim()
                    val submittedAction = action
                    val submittedToken = writeToken.trim()
                    writeToken = ""
                    Thread {
                        val result = try {
                            Result.success(
                                gate.submit(
                                    target = submittedTarget,
                                    proposals = submittedProposals,
                                    newBranch = submittedBranch,
                                    commitMessage = submittedMessage,
                                    action = submittedAction,
                                    writeToken = submittedToken,
                                    explicitlyConfirmed = true,
                                ),
                            )
                        } catch (failure: Exception) {
                            Result.failure(failure)
                        }
                        mainHandler.post {
                            isBusy = false
                            result.fold(
                                onSuccess = { submitted ->
                                    when (submitted) {
                                        ReviewPublishOutcome.ConsentRequired -> errorMessage = resources.getString(R.string.review_error_consent)
                                        ReviewPublishOutcome.NoApprovedFiles -> errorMessage = resources.getString(R.string.review_no_approved)
                                        ReviewPublishOutcome.WriteTokenRequired -> errorMessage = resources.getString(R.string.review_error_token)
                                        is ReviewPublishOutcome.Published -> {
                                            history.record(OperationKind.PUBLISH_SUCCEEDED)
                                            outcome = submitted
                                        }
                                    }
                                },
                                onFailure = { failure ->
                                    history.record(OperationKind.PUBLISH_FAILED)
                                    val apiError = failure as? GitHubApiException
                                    errorMessage = if (apiError?.partialWriteBranch != null) {
                                        resources.getString(
                                            R.string.review_error_partial_pr,
                                            apiError.partialWriteBranch,
                                            apiError.httpStatus ?: 0,
                                        )
                                    } else {
                                        when (apiError?.kind) {
                                            GitHubApiException.Kind.SECRET_LOCKED -> resources.getString(R.string.biometric_unlock_required)
                                            GitHubApiException.Kind.TOKEN_REQUIRED,
                                            GitHubApiException.Kind.UNAUTHORIZED -> resources.getString(R.string.review_error_token)
                                            GitHubApiException.Kind.FORBIDDEN,
                                            GitHubApiException.Kind.RATE_LIMITED -> resources.getString(R.string.review_error_forbidden)
                                            GitHubApiException.Kind.INVALID_ARGUMENT -> resources.getString(R.string.review_error_invalid)
                                            GitHubApiException.Kind.CONFLICT -> resources.getString(R.string.review_error_conflict)
                                            GitHubApiException.Kind.NETWORK -> resources.getString(R.string.review_error_network)
                                            GitHubApiException.Kind.INVALID_RESPONSE -> resources.getString(R.string.review_error_response)
                                            GitHubApiException.Kind.TOO_LARGE -> resources.getString(R.string.review_error_too_large)
                                            GitHubApiException.Kind.NOT_FOUND -> resources.getString(R.string.review_error_not_found)
                                            GitHubApiException.Kind.HTTP_ERROR -> resources.getString(
                                                R.string.review_error_http,
                                                apiError.httpStatus ?: 0,
                                            )
                                            null -> resources.getString(R.string.review_error_generic)
                                        }
                                    }
                                },
                            )
                        }
                    }.apply { isDaemon = true }.start()
                }) {
                    Text(stringResource(
                        if (action == ReviewPublishAction.OPEN_PULL_REQUEST) R.string.review_confirm_pr
                        else R.string.review_confirm_commit,
                    ))
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmation = false }) {
                    writeToken = ""
                    Text(stringResource(R.string.review_cancel))
                }
            },
        )
    }
}
