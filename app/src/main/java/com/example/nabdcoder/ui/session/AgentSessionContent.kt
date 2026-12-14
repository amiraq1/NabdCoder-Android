package com.example.nabdcoder.ui.session

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.nabdcoder.R
import com.example.nabdcoder.agent.AgentModelGateway
import com.example.nabdcoder.agent.AgentSessionEvent
import com.example.nabdcoder.agent.AgentSessionRunner
import com.example.nabdcoder.agent.AgentSessionTarget
import com.example.nabdcoder.agent.FailureKind
import com.example.nabdcoder.agent.GitHubAgentToolExecutor
import com.example.nabdcoder.agent.ProposedEdit
import com.example.nabdcoder.github.GitHubConnectionManager
import com.example.nabdcoder.log.OperationHistory
import com.example.nabdcoder.log.OperationKind
import com.example.nabdcoder.log.SharedPreferencesOperationHistoryStorage
import com.example.nabdcoder.limits.UsageLimits
import com.example.nabdcoder.providers.ChatCancellation
import com.example.nabdcoder.providers.ChatRequestMessage
import com.example.nabdcoder.providers.ProviderConfig
import com.example.nabdcoder.providers.ProviderManager

@Composable
fun AgentSessionContent(
    target: AgentSessionTarget?,
    onChooseRepository: () -> Unit,
    onChooseProvider: () -> Unit,
    onOpenReview: (List<ProposedEdit>) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val history = remember(context) {
        OperationHistory(SharedPreferencesOperationHistoryStorage(context.applicationContext))
    }
    val providerManager = remember(context) { ProviderManager(context.applicationContext) }
    val githubManager = remember(context) { GitHubConnectionManager(context.applicationContext) }
    val providers = remember(providerManager) {
        mutableStateListOf<ProviderConfig>().apply { addAll(providerManager.providers()) }
    }
    val usableProviders = providers.filter { !it.selectedModel.isNullOrBlank() }
    var selectedProviderId by remember(target?.repository?.fullName, target?.branch) {
        mutableStateOf(usableProviders.firstOrNull()?.id)
    }
    val selectedProvider = usableProviders.firstOrNull { it.id == selectedProviderId }
        ?: usableProviders.firstOrNull()
    val runner = remember(context, target) {
        target?.let { activeTarget ->
            AgentSessionRunner(
                model = AgentModelGateway { providerId, messages, tools, cancellation, onContentDelta ->
                    providerManager.streamCompletion(
                        id = providerId,
                        messages = messages,
                        tools = tools,
                        cancellation = cancellation,
                        onContentDelta = onContentDelta,
                    )
                },
                tools = GitHubAgentToolExecutor(githubManager, activeTarget),
            )
        }
    }
    val conversation = remember(target?.repository?.fullName, target?.branch, selectedProvider?.id) {
        mutableListOf<ChatRequestMessage>()
    }
    val messages = remember(target?.repository?.fullName, target?.branch, selectedProvider?.id) {
        mutableStateListOf<ChatUiMessage>()
    }
    val proposals = remember(target?.repository?.fullName, target?.branch, selectedProvider?.id) {
        mutableStateListOf<ProposedEdit>()
    }
    val activity = remember(target?.repository?.fullName, target?.branch, selectedProvider?.id) {
        mutableStateListOf<String>()
    }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var prompt by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var providerMenuExpanded by remember { mutableStateOf(false) }
    var activeCancellation by remember { mutableStateOf<ChatCancellation?>(null) }

    LaunchedEffect(providers.size) {
        if (selectedProviderId == null) selectedProviderId = providers.firstOrNull { !it.selectedModel.isNullOrBlank() }?.id
    }
    DisposableEffect(target, selectedProvider?.id) {
        onDispose { activeCancellation?.cancel() }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.session_intro), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.session_privacy_note), style = MaterialTheme.typography.bodySmall)

        if (target == null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.session_no_target), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = onChooseRepository, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.session_choose_repository))
                    }
                }
            }
        } else {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(R.string.session_target_label), style = MaterialTheme.typography.titleSmall)
                    Text(target.repository.fullName, style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.session_branch_label, target.branch), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.session_read_only_note), style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (usableProviders.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.session_no_provider), color = MaterialTheme.colorScheme.error)
                    Button(onClick = onChooseProvider, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.session_open_setup))
                    }
                    TextButton(
                        onClick = {
                            providers.clear()
                            providers.addAll(providerManager.providers())
                            selectedProviderId = providers.firstOrNull { !it.selectedModel.isNullOrBlank() }?.id
                        },
                    ) {
                        Text(stringResource(R.string.session_refresh_providers))
                    }
                }
            }
        } else {
            Text(stringResource(R.string.session_provider_label), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { providerMenuExpanded = true }, enabled = !isBusy) {
                    Text(selectedProvider?.let { "${it.name} · ${it.selectedModel}" }
                        ?: stringResource(R.string.session_choose_provider))
                }
                TextButton(
                    onClick = {
                        providers.clear()
                        providers.addAll(providerManager.providers())
                        if (providers.none { it.id == selectedProviderId }) {
                            selectedProviderId = providers.firstOrNull { !it.selectedModel.isNullOrBlank() }?.id
                        }
                    },
                    enabled = !isBusy,
                ) {
                    Text(stringResource(R.string.session_refresh_providers))
                }
            }
            DropdownMenu(
                expanded = providerMenuExpanded,
                onDismissRequest = { providerMenuExpanded = false },
            ) {
                usableProviders.forEach { provider ->
                    DropdownMenuItem(
                        text = { Text("${provider.name} · ${provider.selectedModel}") },
                        onClick = {
                            selectedProviderId = provider.id
                            providerMenuExpanded = false
                        },
                    )
                }
            }
        }

        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it; errorMessage = null },
            label = { Text(stringResource(R.string.session_task_label)) },
            placeholder = { Text(stringResource(R.string.session_task_hint)) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            maxLines = 8,
            enabled = !isBusy,
        )
        Text(
            stringResource(
                R.string.session_context_limits,
                UsageLimits.MAX_TASK_CHARS,
                UsageLimits.MAX_TOOL_CALLS_PER_TURN,
                UsageLimits.MAX_MODEL_ROUNDS_PER_TURN,
                UsageLimits.MAX_FILE_CHARS_SENT_TO_MODEL,
                UsageLimits.MAX_PROPOSED_FILE_CHARS,
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        if (isBusy) {
            Button(
                onClick = { activeCancellation?.cancel() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.session_stop_button))
            }
        } else {
            Button(
                onClick = {
                    target ?: return@Button
                    val activeRunner = runner ?: return@Button
                    val provider = selectedProvider ?: return@Button
                    val task = prompt.trim()
                    if (task.isBlank()) return@Button
                    history.record(OperationKind.SESSION_STARTED)
                    prompt = ""
                    errorMessage = null
                    activity.clear()
                    messages.add(ChatUiMessage("user", task))
                    val assistantIndex = messages.size
                    messages.add(ChatUiMessage("assistant", ""))
                    val cancellation = ChatCancellation()
                    activeCancellation = cancellation
                    isBusy = true
                    Thread {
                        activeRunner.runTurn(
                            providerId = provider.id,
                            conversation = conversation,
                            task = task,
                            cancellation = cancellation,
                        ) { event ->
                            mainHandler.post {
                                when (event) {
                                    is AgentSessionEvent.Status -> addActivity(activity, event.message)
                                    is AgentSessionEvent.ContentDelta -> {
                                        if (assistantIndex in messages.indices) {
                                            messages[assistantIndex] = messages[assistantIndex].copy(
                                                text = messages[assistantIndex].text + event.text,
                                            )
                                        }
                                    }
                                    is AgentSessionEvent.ProposalReady -> {
                                        history.record(OperationKind.EDIT_PROPOSED)
                                        proposals.removeAll { it.path == event.proposal.path }
                                        proposals.add(event.proposal)
                                    }
                                    AgentSessionEvent.ToolFailed -> {
                                        history.record(OperationKind.TOOL_FAILED)
                                        errorMessage = resources.getString(R.string.session_error_tool)
                                        addActivity(activity, resources.getString(R.string.session_error_tool))
                                    }
                                    AgentSessionEvent.Completed -> {
                                        history.record(OperationKind.SESSION_COMPLETED)
                                        isBusy = false
                                        activeCancellation = null
                                        if (assistantIndex in messages.indices && messages[assistantIndex].text.isBlank()) {
                                            messages[assistantIndex] = messages[assistantIndex].copy(
                                                text = resources.getString(R.string.session_empty_answer),
                                            )
                                        }
                                        addActivity(activity, resources.getString(R.string.session_completed))
                                    }
                                    AgentSessionEvent.Cancelled -> {
                                        history.record(OperationKind.SESSION_CANCELLED)
                                        isBusy = false
                                        activeCancellation = null
                                        if (assistantIndex in messages.indices && messages[assistantIndex].text.isBlank()) {
                                            messages[assistantIndex] = messages[assistantIndex].copy(
                                                text = resources.getString(R.string.session_cancelled),
                                            )
                                        }
                                    }
                                    is AgentSessionEvent.Failed -> {
                                        history.record(OperationKind.SESSION_FAILED)
                                        isBusy = false
                                        activeCancellation = null
                                        val message = failureMessage(context, event.kind, event.httpStatus)
                                        errorMessage = message
                                        if (assistantIndex in messages.indices && messages[assistantIndex].text.isBlank()) {
                                            messages[assistantIndex] = messages[assistantIndex].copy(text = message)
                                        }
                                    }
                                }
                            }
                        }
                    }.apply { isDaemon = true }.start()
                },
                enabled = target != null && selectedProvider != null && prompt.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.session_send_button))
            }
        }

        if (activity.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(stringResource(R.string.session_activity_title), style = MaterialTheme.typography.titleSmall)
                    activity.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }

        messages.forEach { message ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        stringResource(if (message.role == "user") R.string.session_user_label else R.string.session_assistant_label),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    SelectionContainer {
                        Text(
                            message.text.ifEmpty { stringResource(R.string.session_streaming) },
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        )
                    }
                }
            }
        }

        proposals.forEach { proposal ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        stringResource(
                            if (proposal.isNewFile) R.string.session_new_file_diff_title else R.string.session_diff_title,
                            proposal.path,
                        ),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(stringResource(R.string.session_diff_not_applied), color = MaterialTheme.colorScheme.primary)
                    SelectionContainer {
                        Text(
                            text = proposal.diff,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        )
                    }
                }
            }
        }
        if (proposals.isNotEmpty()) {
            Button(
                onClick = { onOpenReview(proposals.toList()) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.session_open_review))
            }
        }
    }
}

private data class ChatUiMessage(val role: String, val text: String)

private fun addActivity(activity: MutableList<String>, message: String) {
    activity.add(message)
    while (activity.size > MAX_ACTIVITY_ITEMS) activity.removeAt(0)
}

private fun failureMessage(context: Context, kind: FailureKind, status: Int?): String = when (kind) {
    FailureKind.PROVIDER_CONFIGURATION -> context.getString(R.string.session_error_provider_configuration)
    FailureKind.PROVIDER_NETWORK -> context.getString(R.string.session_error_provider_network)
    FailureKind.PROVIDER_UNAUTHORIZED -> context.getString(R.string.session_error_provider_unauthorized)
    FailureKind.PROVIDER_FORBIDDEN -> context.getString(R.string.session_error_provider_forbidden)
    FailureKind.PROVIDER_RATE_LIMITED -> context.getString(R.string.session_error_provider_rate_limit)
    FailureKind.PROVIDER_HTTP -> context.getString(R.string.session_error_provider_http, status ?: 0)
    FailureKind.PROVIDER_RESPONSE -> context.getString(R.string.session_error_provider_response)
    FailureKind.PROVIDER_TOO_LARGE -> context.getString(R.string.session_error_too_large)
    FailureKind.SECRET_LOCKED -> context.getString(R.string.biometric_unlock_required)
    FailureKind.GITHUB -> context.getString(R.string.session_error_github)
    FailureKind.SESSION_LIMIT -> context.getString(R.string.session_error_limit)
    FailureKind.INVALID_TASK -> context.getString(R.string.session_error_task, UsageLimits.MAX_TASK_CHARS)
    FailureKind.CANCELLED -> context.getString(R.string.session_cancelled)
}

private const val MAX_ACTIVITY_ITEMS = 16
