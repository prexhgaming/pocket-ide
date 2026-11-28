package com.pocketide.feature.explorer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.pocketide.core.filesystem.FileSystemException
import com.pocketide.core.filesystem.ProjectFileSystem
import com.pocketide.core.git.GitStatusMapper
import com.pocketide.di.AppContainer
import com.pocketide.domain.model.FileKind
import com.pocketide.domain.model.FileNode
import com.pocketide.domain.model.GitFileState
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

/** One visible row of the file tree. Only expanded directories contribute children. */
data class TreeRow(
    val node: FileNode,
    val depth: Int,
    val isExpanded: Boolean,
    val gitState: GitFileState?,
    val hasChildren: Boolean,
)

data class ClipboardEntry(val path: String, val isCut: Boolean, val name: String)

data class ExplorerUiState(
    val projectName: String = "",
    val rows: List<TreeRow> = emptyList(),
    val showHidden: Boolean = false,
    val isLoading: Boolean = false,
    val truncated: Boolean = false,
    val clipboard: ClipboardEntry? = null,
    val message: UiMessage? = null,
)

/**
 * File-tree state.
 *
 * Performance rules implemented here:
 * * only one directory level is read per expand action,
 * * the whole project is never scanned when the drawer opens,
 * * expansions are cached and refreshed individually, not by re-walking the tree,
 * * Git indicators come from a single `git status` call, mapped to path → state.
 */
class ExplorerViewModel(
    private val container: AppContainer,
    private val project: Project,
) : ViewModel() {

    private val fileSystem: ProjectFileSystem = container.fileSystem(project)

    private val childrenCache = LinkedHashMap<String, List<FileNode>>()
    private val expanded = LinkedHashSet<String>()
    private var gitSummary: GitStatusSummary = GitStatusSummary()

    private val _state = MutableStateFlow(
        ExplorerUiState(
            projectName = project.displayName,
            showHidden = container.settings.current().showHiddenFiles,
        ),
    )
    val state: StateFlow<ExplorerUiState> = _state.asStateFlow()

    init {
        refreshAll()
    }

    /** Reloads the root level and every currently expanded directory. */
    fun refreshAll() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val listing = fileSystem.list("", _state.value.showHidden)
                    childrenCache[""] = listing.nodes
                    var truncated = listing.truncated
                    expanded.toList().forEach { path ->
                        val childListing = runCatching { fileSystem.list(path, _state.value.showHidden) }.getOrNull()
                        if (childListing != null) {
                            childrenCache[path] = childListing.nodes
                            truncated = truncated || childListing.truncated
                        }
                    }
                    gitSummary = runCatching { container.git(project).status() }.getOrDefault(GitStatusSummary())
                    truncated
                }
            }
            result.onSuccess { truncated ->
                _state.update {
                    it.copy(isLoading = false, truncated = truncated, rows = buildRows())
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        isLoading = false,
                        message = UiMessage(error.message ?: "Cannot read the project folder", isError = true),
                    )
                }
            }
        }
    }

    /** Reloads Git badges only (cheap compared with re-reading directories). */
    fun refreshGitStatus() {
        viewModelScope.launch {
            val summary = withContext(Dispatchers.IO) {
                runCatching { container.git(project).status() }.getOrDefault(GitStatusSummary())
            }
            gitSummary = summary
            _state.update { it.copy(rows = buildRows()) }
        }
    }

    fun toggle(path: String) {
        if (expanded.contains(path)) {
            expanded.remove(path)
            _state.update { it.copy(rows = buildRows()) }
            return
        }
        val cached = childrenCache[path]
        if (cached != null) {
            expanded.add(path)
            _state.update { it.copy(rows = buildRows()) }
            return
        }
        viewModelScope.launch {
            val listing = withContext(Dispatchers.IO) {
                runCatching { fileSystem.list(path, _state.value.showHidden) }
            }
            listing.onSuccess { result ->
                childrenCache[path] = result.nodes
                expanded.add(path)
                _state.update { it.copy(rows = buildRows(), truncated = it.truncated || result.truncated) }
            }.onFailure { error ->
                _state.update { it.copy(message = UiMessage(error.message ?: "Cannot open folder", isError = true)) }
            }
        }
    }

    fun setShowHidden(show: Boolean) {
        container.settings.setShowHiddenFiles(show)
        childrenCache.clear()
        _state.update { it.copy(showHidden = show) }
        refreshAll()
    }

    fun createFile(parentPath: String, name: String) = mutate("File created") {
        val path = join(parentPath, name)
        fileSystem.createFile(path)
        revealParent(parentPath)
    }

    fun createDirectory(parentPath: String, name: String) = mutate("Folder created") {
        val path = join(parentPath, name)
        fileSystem.createDirectory(path)
        revealParent(parentPath)
    }

    fun rename(path: String, newName: String) = mutate("Renamed") {
        fileSystem.rename(path, newName)
        invalidateParent(path)
    }

    fun delete(path: String) = mutate("Deleted") {
        fileSystem.delete(path)
        expanded.remove(path)
        invalidateParent(path)
    }

    fun copyToClipboard(node: FileNode, cut: Boolean) {
        _state.update {
            it.copy(clipboard = ClipboardEntry(node.path, cut, node.name))
        }
    }

    fun clearClipboard() {
        _state.update { it.copy(clipboard = null) }
    }

    /** Pastes the clipboard entry into [destinationDirectory]. */
    fun paste(destinationDirectory: String) = mutate(if (_state.value.clipboard?.isCut == true) "Moved" else "Copied") {
        val clipboard = _state.value.clipboard ?: throw FileSystemException("Clipboard is empty")
        if (clipboard.isCut) {
            fileSystem.move(clipboard.path, destinationDirectory)
        } else {
            fileSystem.copy(clipboard.path, destinationDirectory)
        }
        _state.update { it.copy(clipboard = null) }
        invalidateParent(clipboard.path)
        revealParent(destinationDirectory)
    }

    fun readFile(path: String) = runCatching { fileSystem.readText(path) }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun mutate(successMessage: String, block: () -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(block) }
            result.onSuccess {
                _state.update { it.copy(message = UiMessage(successMessage)) }
                refreshAll()
            }.onFailure { error ->
                _state.update { it.copy(message = UiMessage(error.message ?: "Operation failed", isError = true)) }
            }
        }
    }

    private fun revealParent(path: String) {
        if (path.isNotEmpty() && !expanded.contains(path)) expanded.add(path)
    }

    private fun invalidateParent(path: String) {
        childrenCache.remove(path.substringBeforeLast('/', ""))
        childrenCache.remove(path)
    }

    private fun join(parent: String, name: String): String =
        if (parent.isEmpty()) name else "$parent/$name"

    private fun buildRows(): List<TreeRow> {
        val fileIndicators = GitStatusMapper.treeIndicators(gitSummary)
        val directoryIndicators = GitStatusMapper.directoryIndicators(fileIndicators)
        val rows = ArrayList<TreeRow>()

        fun append(parentPath: String, depth: Int) {
            val children = childrenCache[parentPath] ?: return
            children.forEach { node ->
                val isExpanded = expanded.contains(node.path)
                val state = if (node.kind == FileKind.DIRECTORY) {
                    directoryIndicators[node.path]
                } else {
                    fileIndicators[node.path]
                }
                rows += TreeRow(
                    node = node,
                    depth = depth,
                    isExpanded = isExpanded,
                    gitState = state,
                    hasChildren = node.kind == FileKind.DIRECTORY,
                )
                if (isExpanded) append(node.path, depth + 1)
            }
        }

        append("", 0)
        return rows
    }

    companion object {
        fun factory(container: AppContainer, project: Project): ViewModelProvider.Factory = viewModelFactory {
            initializer { ExplorerViewModel(container, project) }
        }
    }
}
