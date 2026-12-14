package com.example.nabdcoder.github

import android.content.Context
import com.example.nabdcoder.secrets.AesGcmSecretCipher
import com.example.nabdcoder.secrets.AndroidKeystoreSecretKeyProvider
import com.example.nabdcoder.secrets.SecretAccessLockedException
import com.example.nabdcoder.secrets.SecretStore
import com.example.nabdcoder.secrets.SharedPreferencesSecretStorage

/** Stores the GitHub token using the existing encrypted secret store and exposes read-only API calls. */
class GitHubConnectionManager(
    context: Context,
    private val api: GitHubApiClient = GitHubApiClient(),
) {
    private val appContext = context.applicationContext
    private val secrets = SecretStore(
        SharedPreferencesSecretStorage(appContext),
        AesGcmSecretCipher(AndroidKeystoreSecretKeyProvider()),
    )

    fun hasSavedToken(): Boolean = try {
        secrets.getSecret(TOKEN_ID) != null
    } catch (_: Exception) {
        false
    }

    fun connectAndListRepositories(token: String): GitHubRepositoryListing {
        val normalized = token.trim()
        val listing = api.listRepositories(normalized)
        saveToken(normalized)
        return listing
    }

    fun saveToken(token: String) {
        val normalized = token.trim()
        if (normalized.isEmpty() || normalized.length > MAX_TOKEN_LENGTH || normalized.any(Char::isISOControl)) {
            throw GitHubApiException(GitHubApiException.Kind.TOKEN_REQUIRED)
        }
        secrets.putSecret(TOKEN_ID, normalized)
    }

    fun removeToken() {
        secrets.deleteSecret(TOKEN_ID)
    }

    fun listRepositories(): GitHubRepositoryListing = withToken { api.listRepositories(it) }

    fun listBranches(repository: GitHubRepository): List<GitHubBranch> = withToken {
        api.listBranches(repository, it)
    }

    fun getTree(repository: GitHubRepository, branch: String): GitHubTree = withToken {
        api.getTree(repository, branch, it)
    }

    fun readTextFile(repository: GitHubRepository, branch: String, path: String): String = withToken {
        api.readTextFile(repository, branch, path, it)
    }

    fun searchCode(repository: GitHubRepository, query: String): GitHubCodeSearchPage = withToken {
        api.searchCode(repository, query, it)
    }

    internal fun publishApprovedChanges(
        repository: GitHubRepository,
        baseBranch: String,
        newBranch: String,
        commitMessage: String,
        changes: List<GitHubFileChange>,
        openPullRequest: Boolean,
        writeToken: String,
    ): GitHubPublishResult = api.publishChanges(
        repository = repository,
        baseBranch = baseBranch,
        newBranch = newBranch,
        commitMessage = commitMessage,
        changes = changes,
        openPullRequest = openPullRequest,
        token = writeToken,
    )

    private fun <T> withToken(action: (String) -> T): T {
        val token = try {
            secrets.getSecret(TOKEN_ID)
        } catch (_: SecretAccessLockedException) {
            throw GitHubApiException(GitHubApiException.Kind.SECRET_LOCKED)
        } catch (_: Exception) {
            null
        } ?: throw GitHubApiException(GitHubApiException.Kind.TOKEN_REQUIRED)
        return action(token)
    }

    private companion object {
        const val TOKEN_ID = "github_read_token"
        const val MAX_TOKEN_LENGTH = 500
    }
}
