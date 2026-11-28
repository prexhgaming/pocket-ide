package com.pocketide.feature.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.pocketide.core.filesystem.FileTypes
import com.pocketide.core.filesystem.ProjectFileSystem
import com.pocketide.core.git.GitStatusMapper
import com.pocketide.di.AppContainer
import com.pocketide.domain.model.EditorSettings
import com.pocketide.domain.model.GitFileState
import com.pocketide.domain.model.OpenFile
import com.pocketide.domain.model.Project
import com.pocketide.ui.UiMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EditorUiState(
    val openFiles: List<OpenFile> = emptyList(),
    val activePath: String? = null,
    val settings: EditorSettings = EditorSettings(),
    val cursorLine: Int = 1,
    val cursorColumn: Int = 1,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val gitStates: Map<String, GitFileState> = emptyMap(),
    val message: UiMessage? = null,
) {
    val activeFile: OpenFile? get() = openFiles.firstOrNull { it.path == activePath }
    val hasUnsavedChanges: Boolean get() = openFiles.any { it.isDirty }
}

/**
 * Editor tabs and file content.
 *
 * Content is kept in memory only for open tabs, and saving runs on IO with the atomic write
 * provided by [ProjectFileSystem]. Dirty state is derived, never stored twice.
 */
class EditorViewModel(
    private val container: AppContainer,
    private val project: Project,
) : ViewModel() {

    private val fileSystem: ProjectFileSystem = container.fileSystem(project)

    private val _state = MutableStateFlow(
        EditorUiState(settings = container.settings.current()),
    )
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    init {
        observeSettings()
        refreshGitStates()
    }

    private fun observeSettings() {
        viewModelScope.launch {
            container.settings.settings.collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
        }
    }

    fun openFile(path: String, onOpened: (OpenFile) -> Unit = {}) {
        val existing = _state.value.openFiles.firstOrNull { it.path == path }
        if (existing != null) {
            _state.update { it.copy(activePath = path) }
            onOpened(existing)
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            val result = withContext(Dispatchers.IO) { runCatching { fileSystem.readText(path) } }
            result.onSuccess { content ->
                if (content.truncated) {
                    _state.update {
                        it.copy(
                            isLoading = false,
                            message = UiMessage("File is too large to edit (${content.sizeBytes} bytes)", isError = true),
                        )
                    }
                    return@onSuccess
                }
                val file = OpenFile(
                    path = path,
                    name = path.substringAfterLast('/'),
                    content = content.text,
                    savedContent = content.text,
                    isBinary = content.isBinary,
                    languageId = FileTypes.languageFor(path).id,
                )
                _state.update {
                    it.copy(openFiles = it.openFiles + file, activePath = path, isLoading = false)
                }
                onOpened(file)
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        isLoading = false,
                        message = UiMessage(error.message ?: "Cannot open file", isError = true),
                    )
                }
            }
        }
    }

    /** Records typed text. Called from the editor's content-change event. */
    fun onContentChanged(path: String, content: String) {
        _state.update { state ->
            state.copy(
                openFiles = state.openFiles.map { file ->
                    if (file.path == path) file.copy(content = content) else file
                },
            )
        }
    }

    fun onCursorMoved(line: Int, column: Int) {
        _state.update { it.copy(cursorLine = line + 1, cursorColumn = column + 1) }
    }

    fun selectFile(path: String) {
        _state.update { it.copy(activePath = path) }
    }

    fun closeFile(path: String) {
        _state.update { state ->
            val remaining = state.openFiles.filterNot { it.path == path }
            val newActive = when {
                state.activePath != path -> state.activePath
                else -> remaining.lastOrNull()?.path
            }
            state.copy(openFiles = remaining, activePath = newActive)
        }
    }

    fun closeAll() {
        _state.update { it.copy(openFiles = emptyList(), activePath = null) }
    }

    fun saveActive() {
        val active = _state.value.activeFile ?: return
        save(active.path)
    }

    fun save(path: String) {
        val file = _state.value.openFiles.firstOrNull { it.path == path } ?: return
        if (file.isBinary) return
        if (!file.isDirty) {
            _state.update { it.copy(message = UiMessage("${file.name} is already saved")) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching { fileSystem.writeText(file.path, file.content) }
            }
            result.onSuccess {
                _state.update { state ->
                    state.copy(
                        isSaving = false,
                        openFiles = state.openFiles.map { open ->
                            if (open.path == path) open.copy(savedContent = open.content) else open
                        },
                        message = UiMessage("Saved ${file.name}"),
                    )
                }
                refreshGitStates()
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        isSaving = false,
                        message = UiMessage(error.message ?: "Cannot save file", isError = true),
                    )
                }
            }
        }
    }

    fun saveAll() {
        _state.value.openFiles.filter { it.isDirty }.forEach { save(it.path) }
    }

    fun refreshGitStates() {
        viewModelScope.launch {
            val summary = withContext(Dispatchers.IO) {
                runCatching { container.git(project).status() }.getOrNull()
            } ?: return@launch
            val indicators = GitStatusMapper.treeIndicators(summary)
            _state.update { it.copy(gitStates = indicators) }
        }
    }

    fun updateSettings(transform: (EditorSettings) -> EditorSettings) {
        container.settings.update(transform)
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    companion object {
        fun factory(container: AppContainer, project: Project): ViewModelProvider.Factory = viewModelFactory {
            initializer { EditorViewModel(container, project) }
        }
    }
}
