package com.pocketide.domain.model

import kotlinx.serialization.Serializable

/**
 * A project is a directory inside the app-managed workspace. The workspace itself is the
 * single storage root, which keeps JGit (which needs a real [java.io.File] tree) reliable
 * and independent of SAF permission grants that can be revoked at any time.
 */
@Serializable
data class Project(
    val id: String,
    val name: String,
    /** Directory name relative to the workspace root. Never an absolute path. */
    val directoryName: String,
    val createdAt: Long = 0L,
    val lastOpenedAt: Long = 0L,
    val template: String = "empty",
) {
    val displayName: String get() = name.ifBlank { directoryName }
}

/** Kind of entry shown in the file tree. */
enum class FileKind { FILE, DIRECTORY }

/**
 * A single entry of the project file tree. Children are loaded lazily: the model never
 * contains a recursive snapshot of the project.
 */
data class FileNode(
    val name: String,
    val path: String,
    val kind: FileKind,
    val sizeBytes: Long = 0L,
    val lastModified: Long = 0L,
    val isHidden: Boolean = name.startsWith("."),
    val children: List<FileNode>? = null,
    val expanded: Boolean = false,
    val gitStatus: GitFileState? = null,
) {
    val isDirectory: Boolean get() = kind == FileKind.DIRECTORY
}

/** A file opened in the editor. [content] is only held while the tab exists. */
data class OpenFile(
    val path: String,
    val name: String,
    val content: String,
    val savedContent: String,
    val isBinary: Boolean = false,
    val languageId: String = "plaintext",
) {
    val isDirty: Boolean get() = !isBinary && content != savedContent
}

/** Git state of a single path, as displayed in the file tree and source-control screen. */
enum class GitFileState { ADDED, MODIFIED, DELETED, RENAMED, UNTRACKED, CONFLICTING, IGNORED }

data class GitFileStatus(
    val path: String,
    val state: GitFileState,
    val staged: Boolean,
) {
    val isUnstaged: Boolean get() = !staged
}

data class GitStatusSummary(
    val branch: String = "",
    val staged: List<GitFileStatus> = emptyList(),
    val unstaged: List<GitFileStatus> = emptyList(),
    val hasRemote: Boolean = false,
    val remoteUrl: String? = null,
) {
    val isClean: Boolean get() = staged.isEmpty() && unstaged.isEmpty()

    val hasConflicts: Boolean get() = (staged + unstaged).any { it.state == GitFileState.CONFLICTING }
}

data class GitCommitInfo(
    val sha: String,
    val shortSha: String,
    val message: String,
    val authorName: String,
    val authorEmail: String,
    val timestamp: Long,
)

data class GitBranch(
    val name: String,
    val isCurrent: Boolean,
    val isRemote: Boolean = false,
)

data class GitRemote(val name: String, val url: String)

/** Result of a long-running Git operation, surfaced to the UI as a snackbar message. */
sealed interface GitResult<out T> {
    data class Success<T>(val value: T) : GitResult<T>
    data class Failure(val message: String, val cause: Throwable? = null) : GitResult<Nothing>
}

/** Persisted editor preferences. */
@Serializable
data class EditorSettings(
    val fontSizeSp: Float = 14f,
    val tabSize: Int = 4,
    val wordWrap: Boolean = false,
    val lineNumbers: Boolean = true,
    val autoSave: Boolean = true,
    val showHiddenFiles: Boolean = false,
    val themeName: String = "darcula",
    val softKeyboardSuggestions: Boolean = true,
)
