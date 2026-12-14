package com.example.nabdcoder.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.nabdcoder.ui.motion.routeEnter
import com.example.nabdcoder.ui.motion.routeExit
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.nabdcoder.R
import com.example.nabdcoder.agent.ProposedEdit
import com.example.nabdcoder.agent.AgentSessionTarget
import com.example.nabdcoder.ui.setup.ProviderSetupContent
import com.example.nabdcoder.ui.github.GitHubRepositoryContent
import com.example.nabdcoder.ui.review.ReviewDraft
import com.example.nabdcoder.ui.review.ReviewContent
import com.example.nabdcoder.ui.session.AgentSessionContent
import com.example.nabdcoder.ui.settings.SettingsContent
import com.example.nabdcoder.ui.components.NabdCoderTopBar
import com.example.nabdcoder.ui.theme.NabdCoderTheme

@Composable
fun NabdCoderApp(
    isSecretUnlocked: Boolean = true,
    secretLockMessage: String? = null,
    onUnlockRequested: () -> Unit = {},
    onEnableBiometric: ((String?) -> Unit) -> Unit = {},
    onDisableBiometric: ((String?) -> Unit) -> Unit = { it(null) },
    onDeleteAllData: () -> Boolean = { false },
) {
    val navController = rememberNavController()
    var sessionTarget by remember { mutableStateOf<AgentSessionTarget?>(null) }
    var sessionPrompt by remember { mutableStateOf("") }
    var reviewDraft by remember { mutableStateOf<ReviewDraft?>(null) }

    NabdCoderTheme {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            if (isSecretUnlocked) {
                AppNavigation(
                    navController = navController,
                    sessionTarget = sessionTarget,
                    sessionPrompt = sessionPrompt,
                    onSessionPromptChange = { sessionPrompt = it },
                    reviewDraft = reviewDraft,
                    onStartSession = { repository, branch ->
                        sessionTarget = AgentSessionTarget(repository, branch)
                        navController.navigate(AppRoute.Session.path) {
                            popUpTo(AppRoute.Session.path) { inclusive = false }
                            launchSingleTop = true
                        }
                    },
                    onOpenReview = { proposals ->
                        sessionTarget?.let { target ->
                            reviewDraft = ReviewDraft(target, proposals.toList())
                            navController.navigate(AppRoute.Review.path) { launchSingleTop = true }
                        }
                    },
                    onDeleteAllData = {
                        if (!onDeleteAllData()) {
                            false
                        } else {
                            sessionTarget = null
                            sessionPrompt = ""
                            reviewDraft = null
                            navController.navigate(AppRoute.Setup.path) {
                                popUpTo(AppRoute.startDestination) { inclusive = true }
                                launchSingleTop = true
                            }
                            true
                        }
                    },
                    onEnableBiometric = onEnableBiometric,
                    onDisableBiometric = onDisableBiometric,
                )
            } else {
                SecretLockScreen(message = secretLockMessage, onUnlockRequested = onUnlockRequested)
            }
        }
    }
}

@Composable
private fun AppNavigation(
    navController: NavHostController,
    sessionTarget: AgentSessionTarget?,
    sessionPrompt: String,
    onSessionPromptChange: (String) -> Unit,
    reviewDraft: ReviewDraft?,
    onStartSession: (com.example.nabdcoder.github.GitHubRepository, String) -> Unit,
    onOpenReview: (List<ProposedEdit>) -> Unit,
    onDeleteAllData: () -> Boolean,
    onEnableBiometric: ((String?) -> Unit) -> Unit,
    onDisableBiometric: ((String?) -> Unit) -> Unit,
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    NavHost(
        navController = navController,
        startDestination = AppRoute.startDestination,
        modifier = Modifier.fillMaxSize(),
        enterTransition = { routeEnter(isRtl) },
        exitTransition = { routeExit(isRtl) },
        popEnterTransition = { routeEnter(isRtl, isPop = true) },
        popExitTransition = { routeExit(isRtl, isPop = true) },
    ) {
        AppRoute.entries.forEach { destination ->
            composable(route = destination.path) {
                DestinationScreen(
                    destination = destination,
                    sessionTarget = sessionTarget,
                    sessionPrompt = sessionPrompt,
                    onSessionPromptChange = onSessionPromptChange,
                    reviewDraft = reviewDraft,
                    onNavigate = { targetPath ->
                        navController.navigate(targetPath) { launchSingleTop = true }
                    },
                    onStartSession = onStartSession,
                    onOpenReview = onOpenReview,
                    onDeleteAllData = onDeleteAllData,
                    onEnableBiometric = onEnableBiometric,
                    onDisableBiometric = onDisableBiometric,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DestinationScreen(
    destination: AppRoute,
    sessionTarget: AgentSessionTarget?,
    sessionPrompt: String,
    onSessionPromptChange: (String) -> Unit,
    reviewDraft: ReviewDraft?,
    onNavigate: (String) -> Unit,
    onStartSession: (com.example.nabdcoder.github.GitHubRepository, String) -> Unit,
    onOpenReview: (List<ProposedEdit>) -> Unit,
    onDeleteAllData: () -> Boolean,
    onEnableBiometric: ((String?) -> Unit) -> Unit,
    onDisableBiometric: ((String?) -> Unit) -> Unit,
) {
    if (destination == AppRoute.Session) {
        AgentSessionContent(
            target = sessionTarget,
            taskPrompt = sessionPrompt,
            onTaskPromptChange = onSessionPromptChange,
            onChooseRepository = { onNavigate(AppRoute.Repositories.path) },
            onChooseProvider = { onNavigate(AppRoute.Setup.path) },
            onNavigate = onNavigate,
            onOpenReview = onOpenReview,
        )
        return
    }

    Scaffold(
        topBar = {
            NabdCoderTopBar(
                title = stringResource(destination.titleResId),
                currentDestination = destination,
                onNavigate = onNavigate,
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (destination) {
                    AppRoute.Setup -> ProviderSetupContent()
                    AppRoute.Repositories -> GitHubRepositoryContent(onStartSession = onStartSession)
                    AppRoute.Sessions -> Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = sessionTarget?.let {
                                    stringResource(R.string.sessions_current_target, it.repository.fullName, it.branch)
                                } ?: stringResource(R.string.sessions_empty_state),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Button(
                                onClick = {
                                    onNavigate(if (sessionTarget == null) AppRoute.Repositories.path else AppRoute.Session.path)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(if (sessionTarget == null) R.string.sessions_choose_target else R.string.sessions_open_current))
                            }
                        }
                    }
                    AppRoute.Session -> Unit
                    AppRoute.Review -> ReviewContent(draft = reviewDraft, currentTarget = sessionTarget)
                    AppRoute.Settings -> SettingsContent(
                        onEnableBiometric = onEnableBiometric,
                        onDisableBiometric = onDisableBiometric,
                        onDeleteAllData = onDeleteAllData,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SecretLockScreen(message: String?, onUnlockRequested: () -> Unit) {
    BackHandler(enabled = true) { }
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Card(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(stringResource(R.string.biometric_locked_title), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.biometric_locked_body), style = MaterialTheme.typography.bodyLarge)
                    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(onClick = onUnlockRequested, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.biometric_unlock_button))
                    }
                }
            }
        }
    }
}
