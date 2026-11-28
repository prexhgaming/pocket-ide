package com.pocketide.feature.projects

import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.documentfile.provider.DocumentFile
import com.pocketide.core.git.GitCredentials
import com.pocketide.core.git.GitErrorSanitizer
import com.pocketide.core.git.GitException
import com.pocketide.core.git.GitService
import com.pocketide.core.workspace.ProjectTemplate
import com.pocketide.di.AppContainer
import com.pocketide.domain.model.Project
import com.pocketide.ui.UiMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ProjectsUiState(
    val projects: List<Project> = emptyList(),
    val isLoading: Boolean = false,
    val busyLabel: String? = null,
    val message: UiMessage? = null,
) {
    val isBusy: Boolean get() = busyLabel != null
}

/**
 * Owns everything on the projects screen: the recent-project list, project creation, ZIP
 * import, SAF directory import and Git clone. All disk and network work runs on IO.
 */
class ProjectsViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(ProjectsUiState())
    val state: StateFlow<ProjectsUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            val projects = withContext(Dispatchers.IO) { runCatching { container.workspace.projects() }.getOrDefault(emptyList()) }
            _state.update { it.copy(projects = projects, isLoading = false) }
        }
    }

    fun createProject(name: String, template: ProjectTemplate, onCreated: (Project) -> Unit) {
        runBusy("Creating project…") {
            val project = container.workspace.createProject(name, template)
            withContext(Dispatchers.Main) { onCreated(project) }
        }
    }

    fun renameProject(project: Project, newName: String) {
        runBusy("Renaming project…") {
            container.workspace.rename(project, newName)
        }
    }

    fun deleteProject(project: Project, deleteFiles: Boolean) {
        runBusy("Deleting project…") {
            container.workspace.delete(project, deleteFiles)
        }
    }

    fun openProject(project: Project, onOpened: (Project) -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.workspace.touch(project) }
            onOpened(project)
        }
    }

    fun importZip(uri: Uri, onCreated: (Project) -> Unit) {
        runBusy("Importing ZIP…") {
            val displayName = displayName(uri)?.removeSuffix(".zip") ?: "Imported project"
            val temp = File.createTempFile("pocketide-import", ".zip", container.appContext.cacheDir)
            try {
                val resolver = container.appContext.contentResolver
                resolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("Cannot read the selected archive")
                val project = container.workspace.importZip(temp, displayName)
                withContext(Dispatchers.Main) { onCreated(project) }
            } finally {
                temp.delete()
            }
        }
    }

    /** Copies a SAF-picked directory tree into the workspace. */
    fun importDirectory(uri: Uri, onCreated: (Project) -> Unit) {
        runBusy("Importing folder…") {
            val root = DocumentFile.fromTreeUri(container.appContext, uri)
                ?: throw IllegalStateException("Cannot open the selected folder")
            val project = container.workspace.importDirectory(root.name ?: "Imported folder") { destination ->
                copyDocumentTree(root, destination, depth = 0)
            }
            withContext(Dispatchers.Main) { onCreated(project) }
        }
    }

    fun cloneRepository(url: String, name: String, token: String?, onCreated: (Project) -> Unit) {
        runBusy("Cloning repository…") {
            val cleanUrl = url.trim()
            if (cleanUrl.isEmpty()) throw IllegalArgumentException("Repository URL cannot be empty")
            if (!cleanUrl.startsWith("https://") && !cleanUrl.startsWith("http://")) {
                throw IllegalArgumentException("Only HTTPS remotes are supported in this version")
            }
            val directory = container.workspace.createEmptyDirectory(
                name.ifBlank { cleanUrl.substringAfterLast('/').removeSuffix(".git") },
            )
            val credentials = token?.takeIf { it.isNotBlank() }?.let { GitCredentials(token = it) }
                ?: container.credentialsFor(cleanUrl)
            GitService.clone(cleanUrl, directory, credentials)
            if (!token.isNullOrBlank()) container.saveToken(cleanUrl, token)
            val project = container.workspace.registerExistingDirectory(
                directory,
                name.ifBlank { directory.name },
                template = "clone",
            )
            withContext(Dispatchers.Main) { onCreated(project) }
        }
    }

    fun exportProject(project: Project, uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val temp = File.createTempFile("pocketide-export", ".zip", container.appContext.cacheDir)
                    try {
                        container.workspace.exportZip(project, temp)
                        container.appContext.contentResolver.openOutputStream(uri)?.use { output ->
                            temp.inputStream().use { input -> input.copyTo(output) }
                        } ?: error("Cannot write to the selected location")
                    } finally {
                        temp.delete()
                    }
                }
            }
            result.onSuccess {
                _state.update { it.copy(message = UiMessage("Exported ${project.displayName}")) }
            }.onFailure { error ->
                _state.update { it.copy(message = UiMessage(error.message ?: "Export failed", isError = true)) }
            }
        }
    }

    fun setRemoteToken(url: String, token: String): Boolean {
        val saved = container.saveToken(url, token)
        _state.update {
            it.copy(
                message = if (saved) {
                    UiMessage("Token stored in the Android Keystore")
                } else {
                    UiMessage("Could not store the token", isError = true)
                },
            )
        }
        return saved
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun runBusy(label: String, block: suspend () -> Unit) {
        if (_state.value.isBusy) return
        viewModelScope.launch {
            _state.update { it.copy(busyLabel = label) }
            val result = withContext(Dispatchers.IO) { runCatching { block() } }
            _state.update { it.copy(busyLabel = null) }
            result.onFailure { error ->
                val message = when (error) {
                    is GitException -> error.message ?: "Git operation failed"
                    else -> GitErrorSanitizer.sanitize(error.message)
                }
                _state.update { it.copy(message = UiMessage(message, isError = true)) }
                refresh()
            }.onSuccess {
                refresh()
            }
        }
    }

    private fun displayName(uri: Uri): String? {
        val resolver = container.appContext.contentResolver
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun copyDocumentTree(source: DocumentFile, destination: File, depth: Int) {
        if (depth > MAX_IMPORT_DEPTH) throw IllegalStateException("Folder nesting is too deep")
        source.listFiles().forEach { child ->
            val name = child.name ?: return@forEach
            if (name == ".git") return@forEach
            if (child.isDirectory) {
                val dir = File(destination, name)
                if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("Cannot create folder $name")
                copyDocumentTree(child, dir, depth + 1)
            } else {
                val resolver = container.appContext.contentResolver
                resolver.openInputStream(child.uri)?.use { input ->
                    File(destination, name).outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("Cannot read $name")
            }
        }
    }

    companion object {
        private const val MAX_IMPORT_DEPTH = 32

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { ProjectsViewModel(container) }
        }
    }
}
