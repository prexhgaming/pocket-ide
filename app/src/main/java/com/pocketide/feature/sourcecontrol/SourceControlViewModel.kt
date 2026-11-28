package com.pocketide.feature.sourcecontrol

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.pocketide.core.git.CommitMessageValidator
import com.pocketide.core.git.GitErrorSanitizer
import com.pocketide.core.git.GitException
import com.pocketide.core.git.GitService
import com.pocketide.di.AppContainer
import com.pocketide.domain.model.GitBranch
import com.pocketide.domain.model.GitCommitInfo
import com.pocketide.domain.model.GitFileStatus
import com.pocketide.domain.model.GitStatusSummary
import com.pocketide.domain.model.Project
import com.pocketide.ui.UiMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DiffState(
    val path: String,
    val staged: Boolean,
    val text: String,
    val isLoading: Boolean = false,
)

data class SourceControlUiState(
    val isRepository: Boolean = false,
    val status: GitStatusSummary = GitStatusSummary(),
    val branches: List<GitBranch> = emptyList(),
    val history: List<GitCommitInfo> = emptyList(),
    val diff: DiffState? = null,
    val commitMessage: String = "",
    val remoteUrl: String? = null,
    val hasStoredToken: Boolean = false,
    val busyLabel: String? = null,
    val message: UiMessage? = null,
) {
    val isBusy: Boolean get() = busyLabel != null
    val canCommit: Boolean
        get() = status.staged.isNotEmpty() &&
            CommitMessageValidator.validate(commitMessage) is CommitMessageValidator.Result.Valid
    val subjectTooLong: Boolean get() = CommitMessageValidator.isSubjectTooLong(commitMessage)
}

/**
 * Source-control screen state. Every Git call runs on IO and every failure is converted to a
 * sanitised message, so credentials can never appear in the UI.
 */
class SourceControlViewModel(
    private val container: AppContainer,
    private val project: Project,
) : ViewModel() {

    private val git: GitService = container.git(project)

    private val _state = MutableStateFlow(SourceControlUiState())
    val state: StateFlow<SourceControlUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching {
                    val isRepo = git.isRepository()
                    Triple(
                        isRepo,
                        if (isRepo) git.status() else GitStatusSummary(),
                        if (isRepo) git.branches() else emptyList(),
                    )
                }
            }
            snapshot.onSuccess { (isRepo, status, branches) ->
                val history = if (isRepo) withContext(Dispatchers.IO) { runCatching { git.log(50) }.getOrDefault(emptyList()) } else emptyList()
                val remote = withContext(Dispatchers.IO) { runCatching { git.remoteUrl() }.getOrNull() }
                _state.update {
                    it.copy(
                        isRepository = isRepo,
                        status = status,
                        branches = branches,
                        history = history,
                        remoteUrl = remote,
                        hasStoredToken = remote?.let { url -> container.hasToken(url) } ?: false,
                    )
                }
            }.onFailure { error ->
                _state.update { it.copy(message = UiMessage(describe(error), isError = true)) }
            }
        }
    }

    fun initRepository() = runGit("Initialising repository…") {
        git.init()
        "Repository initialised on branch main"
    }

    fun setCommitMessage(message: String) {
        _state.update { it.copy(commitMessage = message) }
    }

    fun stage(paths: List<String>) = runGit("Staging…") {
        git.stage(paths)
        refreshAfter()
        "Staged ${paths.size} file(s)"
    }

    fun stageAll() = runGit("Staging all…") {
        git.stageAll()
        refreshAfter()
        "Staged all changes"
    }

    fun unstage(paths: List<String>) = runGit("Unstaging…") {
        git.unstage(paths)
        refreshAfter()
        "Unstaged ${paths.size} file(s)"
    }

    fun commit() = runGit("Committing…") {
        val message = _state.value.commitMessage
        val commit = git.commit(message)
        _state.update { it.copy(commitMessage = "") }
        refreshAfter()
        "Committed ${commit.shortSha}: ${CommitMessageValidator.subjectLine(message)}"
    }

    fun push() = runGit("Pushing…") {
        val credentials = _state.value.remoteUrl?.let { container.credentialsFor(it) }
        git.push(credentials)
    }

    fun pull() = runGit("Pulling…") {
        val credentials = _state.value.remoteUrl?.let { container.credentialsFor(it) }
        git.pull(credentials)
    }

    fun fetch() = runGit("Fetching…") {
        val credentials = _state.value.remoteUrl?.let { container.credentialsFor(it) }
        git.fetch(credentials)
    }

    fun setRemote(url: String) = runGit("Saving remote…") {
        git.setRemote(url.trim())
        refreshAfter()
        "Remote set to ${url.trim()}"
    }

    fun saveToken(token: String) {
        val url = _state.value.remoteUrl
        if (url.isNullOrBlank()) {
            _state.update { it.copy(message = UiMessage("Set a remote URL first", isError = true)) }
            return
        }
        val saved = container.saveToken(url, token)
        _state.update {
            it.copy(
                hasStoredToken = saved,
                message = if (saved) {
                    UiMessage("Token stored in the Android Keystore")
                } else {
                    UiMessage("Could not store the token", isError = true)
                },
            )
        }
    }

    fun clearToken() {
        val url = _state.value.remoteUrl ?: return
        container.credentials.clear(container.credentials.hostFor(url))
        _state.update { it.copy(hasStoredToken = false, message = UiMessage("Stored token removed")) }
    }

    fun checkoutBranch(name: String) = runGit("Switching branch…") {
        git.checkoutBranch(name)
        refreshAfter()
        "Switched to $name"
    }

    fun createBranch(name: String) = runGit("Creating branch…") {
        git.createBranch(name, checkout = true)
        refreshAfter()
        "Created branch $name"
    }

    fun deleteBranch(name: String) = runGit("Deleting branch…") {
        git.deleteBranch(name)
        refreshAfter()
        "Deleted branch $name"
    }

    fun showDiff(status: GitFileStatus) {
        _state.update { it.copy(diff = DiffState(status.path, status.staged, "", isLoading = true)) }
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { git.diff(status.path, status.staged) }
            }
            text.onSuccess { diffText ->
                _state.update { state ->
                    state.copy(
                        diff = state.diff?.copy(
                            text = diffText.ifBlank { "No textual changes to show for this file." },
                            isLoading = false,
                        ),
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(diff = null, message = UiMessage(describe(error), isError = true))
                }
            }
        }
    }

    fun closeDiff() {
        _state.update { it.copy(diff = null) }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun runGit(label: String, block: suspend () -> String) {
        if (_state.value.isBusy) return
        viewModelScope.launch {
            _state.update { it.copy(busyLabel = label) }
            val result = withContext(Dispatchers.IO) { runCatching { block() } }
            _state.update { it.copy(busyLabel = null) }
            result.onSuccess { message ->
                _state.update { it.copy(message = UiMessage(message)) }
                refresh()
            }.onFailure { error ->
                _state.update { it.copy(message = UiMessage(describe(error), isError = true)) }
                refresh()
            }
        }
    }

    private suspend fun refreshAfter() {
        val status = withContext(Dispatchers.IO) { runCatching { git.status() }.getOrDefault(_state.value.status) }
        val branches = withContext(Dispatchers.IO) { runCatching { git.branches() }.getOrDefault(emptyList()) }
        val history = withContext(Dispatchers.IO) { runCatching { git.log(50) }.getOrDefault(emptyList()) }
        _state.update { it.copy(status = status, branches = branches, history = history) }
    }

    private fun describe(error: Throwable): String = when (error) {
        is GitException -> error.message ?: "Git operation failed"
        else -> GitErrorSanitizer.sanitize(error.message)
    }

    companion object {
        fun factory(container: AppContainer, project: Project): ViewModelProvider.Factory = viewModelFactory {
            initializer { SourceControlViewModel(container, project) }
        }
    }
}
