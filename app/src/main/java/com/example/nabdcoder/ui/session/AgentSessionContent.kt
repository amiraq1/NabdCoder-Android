package com.example.nabdcoder.ui.session

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.nabdcoder.navigation.AppRoute
import com.example.nabdcoder.ui.motion.MotionSection
import com.example.nabdcoder.ui.components.NabdCoderTopBar
import com.example.nabdcoder.providers.ChatCancellation
import com.example.nabdcoder.providers.ChatRequestMessage
import com.example.nabdcoder.providers.ProviderConfig
import com.example.nabdcoder.providers.ProviderManager

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentSessionContent(
    target: AgentSessionTarget?,
    taskPrompt: String,
    onTaskPromptChange: (String) -> Unit,
    onChooseRepository: () -> Unit,
    onChooseProvider: () -> Unit,
    onNavigate: (String) -> Unit,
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
    var isBusy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var providerMenuExpanded by remember { mutableStateOf(false) }
    var activeCancellation by remember { mutableStateOf<ChatCancellation?>(null) }
    val sendButtonDescription = stringResource(R.string.home_send_content_description)
    val stopButtonDescription = stringResource(R.string.home_stop_content_description)

    LaunchedEffect(providers.size) {
        if (selectedProviderId == null) selectedProviderId = providers.firstOrNull { !it.selectedModel.isNullOrBlank() }?.id
    }
    DisposableEffect(target, selectedProvider?.id) {
        onDispose { activeCancellation?.cancel() }
    }

    fun refreshProvidersAndOpenMenu() {
        providers.clear()
        providers.addAll(providerManager.providers())
        if (providers.none { it.id == selectedProviderId }) {
            selectedProviderId = providers.firstOrNull { !it.selectedModel.isNullOrBlank() }?.id
        }
        if (providers.none { !it.selectedModel.isNullOrBlank() }) {
            onChooseProvider()
        } else {
            providerMenuExpanded = true
        }
    }

    fun sendTask() {
        val task = taskPrompt.trim()
        if (task.isBlank() || isBusy || selectedProvider == null) return
        if (target == null) {
            onChooseRepository()
            return
        }
        val activeRunner = runner ?: return
        history.record(OperationKind.SESSION_STARTED)
        onTaskPromptChange("")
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
                providerId = selectedProvider.id,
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
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            NabdCoderTopBar(
                title = stringResource(R.string.app_name),
                currentDestination = AppRoute.Session,
                onNavigate = onNavigate,
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .navigationBarsPadding()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onChooseRepository,
                        modifier = Modifier.weight(1.2f),
                    ) {
                        Text(
                            text = target?.let {
                                stringResource(R.string.home_target_chip, it.repository.fullName, it.branch)
                            } ?: stringResource(R.string.home_choose_repository),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Box(modifier = Modifier.weight(0.8f)) {
                        OutlinedButton(
                            onClick = ::refreshProvidersAndOpenMenu,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = selectedProvider?.let { "${it.name} · ${it.selectedModel}" }
                                    ?: stringResource(R.string.home_provider_setup),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium,
                            )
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
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.home_provider_setup)) },
                                onClick = {
                                    providerMenuExpanded = false
                                    onChooseProvider()
                                },
                            )
                        }
                    }
                }
                MotionSection(visible = errorMessage != null) {
                    errorMessage?.let {
                        Text(
                            text = it,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledIconButton(
                        onClick = {
                            if (isBusy) activeCancellation?.cancel() else sendTask()
                        },
                        enabled = isBusy || (taskPrompt.isNotBlank() && selectedProvider != null),
                        modifier = Modifier.semantics(mergeDescendants = true) {
                            contentDescription = if (isBusy) stopButtonDescription else sendButtonDescription
                        },
                    ) {
                        AnimatedContent(
                            targetState = isBusy,
                            transitionSpec = {
                                fadeIn(animationSpec = tween(100)) togetherWith
                                    fadeOut(animationSpec = tween(80))
                            },
                            label = "session-send-stop-state",
                        ) { busy -> SessionActionIcon(isBusy = busy) }
                    }
                    OutlinedTextField(
                        value = taskPrompt,
                        onValueChange = {
                            onTaskPromptChange(it)
                            errorMessage = null
                        },
                        placeholder = { Text(stringResource(R.string.home_composer_hint)) },
                        modifier = Modifier.weight(1f),
                        minLines = 1,
                        maxLines = 4,
                        enabled = !isBusy,
                        shape = RoundedCornerShape(26.dp),
                    )
                }
            }
        },
    ) { innerPadding ->
        AnimatedContent(
            targetState = messages.isEmpty() && activity.isEmpty() && proposals.isEmpty(),
            transitionSpec = {
                fadeIn(animationSpec = tween(180)) togetherWith
                    fadeOut(animationSpec = tween(120))
            },
            label = "session-welcome-content",
        ) { isWelcome ->
        if (isWelcome) {
            HomeWelcome(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                hasProvider = selectedProvider != null,
                onQuickAction = {
                    onTaskPromptChange(it)
                    errorMessage = null
                },
                onChooseProvider = onChooseProvider,
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.session_intro), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.session_privacy_note), style = MaterialTheme.typography.bodySmall)
                target?.let {
                    Text(
                        stringResource(R.string.session_read_only_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
                MotionSection(visible = activity.isNotEmpty()) {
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
                MotionSection(visible = messages.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        messages.forEachIndexed { index, message ->
                            key("message-$index") {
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
                        }
                    }
                }
                MotionSection(visible = proposals.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        proposals.forEach { proposal ->
                            key(proposal.path) {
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
                        }
                    }
                }
                MotionSection(visible = proposals.isNotEmpty()) {
                    Button(
                        onClick = { onOpenReview(proposals.toList()) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.session_open_review))
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        }
    }
}

@Composable
private fun HomeWelcome(
    modifier: Modifier = Modifier,
    hasProvider: Boolean,
    onQuickAction: (String) -> Unit,
    onChooseProvider: () -> Unit,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NabdCoderMark()
            Text(
                text = stringResource(R.string.home_welcome_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.home_welcome_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                QuickActionCard(
                    index = "01",
                    label = stringResource(R.string.home_action_review),
                    modifier = Modifier.weight(1f),
                    onClick = { onQuickAction(it) },
                )
                QuickActionCard(
                    index = "02",
                    label = stringResource(R.string.home_action_explain),
                    modifier = Modifier.weight(1f),
                    onClick = { onQuickAction(it) },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                QuickActionCard(
                    index = "03",
                    label = stringResource(R.string.home_action_search),
                    modifier = Modifier.weight(1f),
                    onClick = { onQuickAction(it) },
                )
                QuickActionCard(
                    index = "04",
                    label = stringResource(R.string.home_action_improve),
                    modifier = Modifier.weight(1f),
                    onClick = { onQuickAction(it) },
                )
            }
            if (!hasProvider) {
                TextButton(onClick = onChooseProvider) {
                    Text(stringResource(R.string.home_provider_required))
                }
            }
            Text(
                text = stringResource(R.string.session_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun QuickActionCard(
    index: String,
    label: String,
    modifier: Modifier = Modifier,
    onClick: (String) -> Unit,
) {
    Card(
        onClick = { onClick(label) },
        modifier = modifier.height(92.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.42f)),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
            ) {
                Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                    Text(index, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun NabdCoderMark() {
    Box(
        modifier = Modifier
            .size(76.dp)
            .background(
                brush = Brush.linearGradient(
                    listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary),
                ),
                shape = RoundedCornerShape(24.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(42.dp)) {
            val pulse = Path().apply {
                moveTo(size.width * 0.08f, size.height * 0.56f)
                lineTo(size.width * 0.30f, size.height * 0.56f)
                lineTo(size.width * 0.42f, size.height * 0.25f)
                lineTo(size.width * 0.57f, size.height * 0.78f)
                lineTo(size.width * 0.71f, size.height * 0.43f)
                lineTo(size.width * 0.92f, size.height * 0.43f)
            }
            drawPath(
                path = pulse,
                color = Color.White,
                style = Stroke(width = size.minDimension * 0.09f, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun SessionActionIcon(isBusy: Boolean) {
    val iconColor = MaterialTheme.colorScheme.onPrimary
    Canvas(modifier = Modifier.size(20.dp)) {
        val stroke = size.minDimension * 0.11f
        if (isBusy) {
            drawRect(
                color = iconColor,
                topLeft = Offset(size.width * 0.28f, size.height * 0.28f),
                size = Size(size.width * 0.44f, size.height * 0.44f),
            )
        } else {
            val tip = Offset(size.width * 0.5f, size.height * 0.16f)
            drawLine(
                color = iconColor,
                start = tip,
                end = Offset(size.width * 0.22f, size.height * 0.44f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = iconColor,
                start = tip,
                end = Offset(size.width * 0.78f, size.height * 0.44f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = iconColor,
                start = Offset(size.width * 0.5f, size.height * 0.18f),
                end = Offset(size.width * 0.5f, size.height * 0.82f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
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
