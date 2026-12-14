package com.example.nabdcoder.ui.github

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.selection.SelectionContainer
import com.example.nabdcoder.R
import com.example.nabdcoder.github.GitHubApiException
import com.example.nabdcoder.github.GitHubBranch
import com.example.nabdcoder.github.GitHubCodeSearchPage
import com.example.nabdcoder.github.GitHubConnectionManager
import com.example.nabdcoder.github.GitHubRepository
import com.example.nabdcoder.github.GitHubRepositoryListing
import com.example.nabdcoder.github.GitHubSearchResult
import com.example.nabdcoder.github.GitHubTree
import com.example.nabdcoder.github.GitHubTreeEntry
import com.example.nabdcoder.log.OperationHistory
import com.example.nabdcoder.log.OperationKind
import com.example.nabdcoder.log.SharedPreferencesOperationHistoryStorage
import com.example.nabdcoder.ui.motion.MotionSection

@Composable
fun GitHubRepositoryContent(onStartSession: (GitHubRepository, String) -> Unit = { _, _ -> }) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val manager = remember(context) { GitHubConnectionManager(context.applicationContext) }
    val history = remember(context) {
        OperationHistory(SharedPreferencesOperationHistoryStorage(context.applicationContext))
    }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val repositories = remember { mutableStateListOf<GitHubRepository>() }
    val branches = remember { mutableStateListOf<GitHubBranch>() }
    val treeEntries = remember { mutableStateListOf<GitHubTreeEntry>() }
    val searchResults = remember { mutableStateListOf<GitHubSearchResult>() }
    var tokenInput by remember { mutableStateOf("") }
    var savedToken by remember(manager) { mutableStateOf(manager.hasSavedToken()) }
    var isBusy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var selectedRepository by remember { mutableStateOf<GitHubRepository?>(null) }
    var selectedBranch by remember { mutableStateOf<String?>(null) }
    var treeWasTruncated by remember { mutableStateOf(false) }
    var visibleTreeCount by remember { mutableStateOf(0) }
    var selectedFilePath by remember { mutableStateOf<String?>(null) }
    var selectedFileContent by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var searchTotalCount by remember { mutableStateOf(0L) }
    var searchIsIncomplete by remember { mutableStateOf(false) }
    var completedSearchKey by remember { mutableStateOf<String?>(null) }
    var repositoryMenuExpanded by remember { mutableStateOf(false) }
    var branchMenuExpanded by remember { mutableStateOf(false) }
    var confirmRemoveToken by remember { mutableStateOf(false) }

    fun <T> launchRequest(
        request: () -> T,
        onSuccess: (T) -> Unit,
        onFailure: () -> Unit = {},
    ) {
        if (isBusy) return
        isBusy = true
        errorMessage = null
        Thread {
            val result = try {
                Result.success(request())
            } catch (error: Exception) {
                Result.failure(error)
            }
            mainHandler.post {
                isBusy = false
                result.fold(
                    onSuccess = onSuccess,
                    onFailure = {
                        errorMessage = githubErrorMessage(context, it)
                        onFailure()
                    },
                )
            }
        }.apply { isDaemon = true }.start()
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.github_intro), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.github_token_help), style = MaterialTheme.typography.bodySmall)
        MotionSection(visible = savedToken) {
            Text(stringResource(R.string.github_token_saved), color = MaterialTheme.colorScheme.primary)
        }
        OutlinedTextField(
            value = tokenInput,
            onValueChange = { tokenInput = it; errorMessage = null },
            label = { Text(stringResource(R.string.github_token_label)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !isBusy && tokenInput.isNotBlank(),
                onClick = {
                    val submittedToken = tokenInput
                    tokenInput = ""
                    launchRequest(
                        request = { manager.connectAndListRepositories(submittedToken) },
                        onSuccess = { listing ->
                            history.record(OperationKind.GITHUB_TOKEN_SAVED)
                            savedToken = true
                            showRepositories(listing, repositories) { errorMessage = it }
                            selectedRepository = null
                            selectedBranch = null
                            branches.clear()
                            clearBrowserState(treeEntries, searchResults) {
                                selectedFilePath = null
                                selectedFileContent = null
                            }
                        },
                        onFailure = { savedToken = manager.hasSavedToken() },
                    )
                },
            ) {
                Text(stringResource(R.string.github_connect_button))
            }
            OutlinedButton(
                enabled = !isBusy && savedToken,
                onClick = {
                    launchRequest(
                        request = { manager.listRepositories() },
                        onSuccess = { listing ->
                            showRepositories(listing, repositories) { errorMessage = it }
                            selectedRepository = null
                            selectedBranch = null
                            branches.clear()
                            clearBrowserState(treeEntries, searchResults) {
                                selectedFilePath = null
                                selectedFileContent = null
                            }
                        },
                    )
                },
            ) {
                Text(stringResource(R.string.github_load_repositories))
            }
        }
        if (savedToken) {
            TextButton(onClick = { confirmRemoveToken = true }, enabled = !isBusy) {
                Text(stringResource(R.string.github_remove_token))
            }
        }
        MotionSection(visible = isBusy) {
            Text(stringResource(R.string.github_loading), color = MaterialTheme.colorScheme.primary)
        }
        MotionSection(visible = errorMessage != null) {
            errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }

        if (repositories.isNotEmpty()) {
            Text(stringResource(R.string.github_repositories_title), style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = { repositoryMenuExpanded = true }, enabled = !isBusy) {
                Text(selectedRepository?.fullName ?: stringResource(R.string.github_choose_repository))
            }
            DropdownMenu(
                expanded = repositoryMenuExpanded,
                onDismissRequest = { repositoryMenuExpanded = false },
            ) {
                repositories.take(MAX_REPOSITORIES_SHOWN).forEach { repository ->
                    DropdownMenuItem(
                        text = { Text(repository.fullName) },
                        onClick = {
                            selectedRepository = repository
                            selectedBranch = null
                            branches.clear()
                            clearBrowserState(treeEntries, searchResults) {
                                selectedFilePath = null
                                selectedFileContent = null
                            }
                            repositoryMenuExpanded = false
                        },
                    )
                }
            }
            selectedRepository?.let { repository ->
                Text(
                    text = repository.description ?: stringResource(R.string.github_no_description),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = if (repository.isPrivate) stringResource(R.string.github_private_repository)
                    else stringResource(R.string.github_public_repository),
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(
                    onClick = {
                        launchRequest(
                            request = { manager.listBranches(repository) },
                            onSuccess = { loadedBranches ->
                                branches.clear()
                                branches.addAll(loadedBranches)
                                selectedBranch = loadedBranches
                                    .firstOrNull { it.name == repository.defaultBranch }?.name
                                    ?: loadedBranches.firstOrNull()?.name
                                treeEntries.clear()
                                selectedFilePath = null
                                selectedFileContent = null
                            },
                        )
                    },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.github_load_branches))
                }
            }
        }
        MotionSection(visible = repositories.isEmpty() && savedToken && !isBusy) {
            Text(stringResource(R.string.github_repository_list_empty), style = MaterialTheme.typography.bodyMedium)
        }

        if (branches.isNotEmpty()) {
            OutlinedButton(onClick = { branchMenuExpanded = true }, enabled = !isBusy) {
                Text(selectedBranch ?: stringResource(R.string.github_choose_branch))
            }
            DropdownMenu(
                expanded = branchMenuExpanded,
                onDismissRequest = { branchMenuExpanded = false },
            ) {
                branches.forEach { branch ->
                    DropdownMenuItem(
                        text = { Text(branch.name) },
                        onClick = {
                            selectedBranch = branch.name
                            branchMenuExpanded = false
                            treeEntries.clear()
                            selectedFilePath = null
                            selectedFileContent = null
                        },
                    )
                }
            }
            Button(
                onClick = {
                    val repository = selectedRepository ?: return@Button
                    val branch = selectedBranch ?: return@Button
                    onStartSession(repository, branch)
                },
                enabled = !isBusy && selectedBranch != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.github_start_session))
            }
            Button(
                onClick = {
                    val repository = selectedRepository ?: return@Button
                    val branch = selectedBranch ?: return@Button
                    launchRequest(
                        request = { manager.getTree(repository, branch) },
                        onSuccess = { tree -> showTree(tree, treeEntries) { wasTruncated, count ->
                            treeWasTruncated = wasTruncated
                            visibleTreeCount = count
                            selectedFilePath = null
                            selectedFileContent = null
                        } },
                    )
                },
                enabled = !isBusy && selectedBranch != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.github_load_tree))
            }
        }
        MotionSection(visible = branches.isEmpty() && selectedRepository != null && !isBusy) {
            Text(stringResource(R.string.github_branch_list_empty), style = MaterialTheme.typography.bodyMedium)
        }

        if (treeEntries.isNotEmpty()) {
            Text(
                stringResource(R.string.github_file_tree_title, visibleTreeCount),
                style = MaterialTheme.typography.titleMedium,
            )
            MotionSection(visible = treeWasTruncated || visibleTreeCount > MAX_TREE_ENTRIES_SHOWN) {
                Text(stringResource(R.string.github_tree_limited), style = MaterialTheme.typography.bodySmall)
            }
            treeEntries.take(MAX_TREE_ENTRIES_SHOWN).forEach { entry ->
                TextButton(
                    onClick = {
                        if (!entry.isDirectory) {
                            val repository = selectedRepository ?: return@TextButton
                            val branch = selectedBranch ?: return@TextButton
                            launchRequest(
                                request = { manager.readTextFile(repository, branch, entry.path) },
                                onSuccess = { content ->
                                    selectedFilePath = entry.path
                                    selectedFileContent = content
                                },
                            )
                        }
                    },
                    enabled = !isBusy && !entry.isDirectory,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "${if (entry.isDirectory) stringResource(R.string.github_folder_label) else stringResource(R.string.github_file_label)} · ${entry.path}",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        selectedFileContent?.let { content ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(selectedFilePath.orEmpty(), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.github_file_read_only), style = MaterialTheme.typography.bodySmall)
                    SelectionContainer {
                        Text(
                            text = content,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        )
                    }
                }
            }
        }

        selectedRepository?.let { repository ->
            Text(stringResource(R.string.github_search_title), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text(stringResource(R.string.github_search_hint)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Button(
                onClick = {
                    val query = searchQuery.trim()
                    searchResults.clear()
                    completedSearchKey = null
                    launchRequest(
                        request = { manager.searchCode(repository, query) },
                        onSuccess = { page: GitHubCodeSearchPage ->
                            searchResults.clear()
                            searchResults.addAll(page.results)
                            searchTotalCount = page.totalCount
                            searchIsIncomplete = page.isIncomplete
                            completedSearchKey = "${repository.fullName}|$query"
                        },
                    )
                },
                enabled = !isBusy && searchQuery.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.github_search_button))
            }
            Text(stringResource(R.string.github_search_note), style = MaterialTheme.typography.bodySmall)
            if (searchResults.isNotEmpty()) {
                if (searchIsIncomplete) {
                    Text(
                        stringResource(R.string.github_search_partial, searchTotalCount),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                searchResults.take(MAX_SEARCH_RESULTS_SHOWN).forEach { result ->
                    TextButton(
                        onClick = {
                            val branch = repository.defaultBranch
                            launchRequest(
                                request = { manager.readTextFile(repository, branch, result.path) },
                                onSuccess = { content ->
                                    selectedFilePath = result.path
                                    selectedFileContent = content
                                },
                            )
                        },
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(result.path, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            MotionSection(
                visible = searchResults.isEmpty() &&
                    completedSearchKey == "${repository.fullName}|${searchQuery.trim()}",
            ) {
                Text(stringResource(R.string.github_search_no_results), style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (confirmRemoveToken) {
        AlertDialog(
            onDismissRequest = { confirmRemoveToken = false },
            title = { Text(stringResource(R.string.github_remove_token_title)) },
            text = { Text(stringResource(R.string.github_remove_token_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemoveToken = false
                    try {
                        manager.removeToken()
                        history.record(OperationKind.GITHUB_TOKEN_REMOVED)
                        savedToken = false
                        repositories.clear()
                        branches.clear()
                        selectedRepository = null
                        selectedBranch = null
                        clearBrowserState(treeEntries, searchResults) {
                            selectedFilePath = null
                            selectedFileContent = null
                        }
                        errorMessage = null
                    } catch (_: Exception) {
                        errorMessage = resources.getString(R.string.github_error_storage)
                    }
                }) {
                    Text(stringResource(R.string.github_remove_token_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveToken = false }) {
                    Text(stringResource(R.string.github_cancel))
                }
            },
        )
    }
}

private fun showRepositories(
    listing: GitHubRepositoryListing,
    destination: MutableList<GitHubRepository>,
    onWarning: (String) -> Unit,
) {
    destination.clear()
    destination.addAll(listing.repositories)
    if (listing.mayBeTruncated) onWarning("قائمة المستودعات كبيرة؛ عُرضت أول 1000 نتيجة فقط.")
}

private fun showTree(
    tree: GitHubTree,
    destination: MutableList<GitHubTreeEntry>,
    onLoaded: (Boolean, Int) -> Unit,
) {
    destination.clear()
    destination.addAll(tree.entries.take(MAX_TREE_ENTRIES_SHOWN))
    onLoaded(tree.isTruncated, tree.entries.size)
}

private fun clearBrowserState(
    treeEntries: MutableList<GitHubTreeEntry>,
    searchResults: MutableList<GitHubSearchResult>,
    clearFile: () -> Unit,
) {
    treeEntries.clear()
    searchResults.clear()
    clearFile()
}

private fun githubErrorMessage(context: Context, error: Throwable): String {
    val apiError = error as? GitHubApiException
    return when (apiError?.kind) {
        GitHubApiException.Kind.SECRET_LOCKED -> context.getString(R.string.biometric_unlock_required)
        GitHubApiException.Kind.TOKEN_REQUIRED -> context.getString(R.string.github_error_token)
        GitHubApiException.Kind.UNAUTHORIZED -> context.getString(R.string.github_error_unauthorized)
        GitHubApiException.Kind.FORBIDDEN -> context.getString(R.string.github_error_forbidden)
        GitHubApiException.Kind.NOT_FOUND -> context.getString(R.string.github_error_not_found)
        GitHubApiException.Kind.RATE_LIMITED -> context.getString(R.string.github_error_rate_limit)
        GitHubApiException.Kind.NETWORK -> context.getString(R.string.github_error_network)
        GitHubApiException.Kind.INVALID_RESPONSE -> context.getString(R.string.github_error_response)
        GitHubApiException.Kind.TOO_LARGE -> context.getString(R.string.github_error_too_large)
        GitHubApiException.Kind.INVALID_ARGUMENT -> context.getString(R.string.github_error_query)
        GitHubApiException.Kind.CONFLICT -> context.getString(R.string.github_error_conflict)
        GitHubApiException.Kind.HTTP_ERROR -> context.getString(
            R.string.github_error_http,
            apiError.httpStatus ?: 0,
        )
        null -> context.getString(R.string.github_error_generic)
    }
}

private const val MAX_REPOSITORIES_SHOWN = 1_000
private const val MAX_TREE_ENTRIES_SHOWN = 200
private const val MAX_SEARCH_RESULTS_SHOWN = 100
