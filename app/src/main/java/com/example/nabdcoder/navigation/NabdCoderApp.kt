package com.example.nabdcoder.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.nabdcoder.R
import com.example.nabdcoder.ui.setup.ProviderSetupContent
import com.example.nabdcoder.ui.github.GitHubRepositoryContent
import com.example.nabdcoder.ui.theme.NabdCoderTheme

@Composable
fun NabdCoderApp() {
    val navController = rememberNavController()

    NabdCoderTheme {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            NavHost(
                navController = navController,
                startDestination = AppRoute.startDestination,
                modifier = Modifier.fillMaxSize(),
            ) {
                AppRoute.entries.forEach { destination ->
                    composable(route = destination.path) {
                        DestinationScreen(destination = destination) { targetPath ->
                            navController.navigate(targetPath) {
                                launchSingleTop = true
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DestinationScreen(
    destination: AppRoute,
    onNavigate: (String) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(destination.titleResId)) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (destination) {
                AppRoute.Setup -> ProviderSetupContent()
                AppRoute.Repositories -> GitHubRepositoryContent()
                else -> Text(
                    text = stringResource(destination.emptyStateResId),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            AppRoute.entries
                .filterNot { it == destination }
                .forEach { target ->
                    Button(
                        onClick = { onNavigate(target.path) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(target.navigationLabelResId))
                    }
                }
        }
    }
}
