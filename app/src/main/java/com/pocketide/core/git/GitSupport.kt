package com.pocketide.core.git

import com.pocketide.domain.model.GitFileState
import com.pocketide.domain.model.GitFileStatus
import com.pocketide.domain.model.GitStatusSummary
import org.eclipse.jgit.api.Status

/** An error that is safe to show to the user: messages never contain credentials. */
class GitException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Removes tokens and URL user-info from any text before it reaches the UI or logs. */
object GitErrorSanitizer {

    private val urlUserInfo = Regex("([a-zA-Z][a-zA-Z0-9+.-]*://)[^/@\\s]+@")

    fun sanitize(message: String?, secrets: List<String> = emptyList()): String {
        var result = message?.takeIf { it.isNotBlank() } ?: "Git operation failed"
        secrets.filter { it.isNotBlank() && it.length >= 4 }.forEach { secret ->
            result = result.replace(secret, "***")
        }
        result = result.replace(urlUserInfo, "$1***@")
        return result.take(500)
    }
}

/**
 * Maps JGit's [Status] to the domain model used by the file tree and source-control screen.
 *
 * JGit semantics used here:
 * * added/changed/removed describe the **index** (staged) state,
 * * modified/missing describe the **working tree** (unstaged) state,
 * * untracked and conflicting are working-tree states.
 */
object GitStatusMapper {

    fun map(status: Status): Pair<List<GitFileStatus>, List<GitFileStatus>> {
        val staged = buildList {
            status.added.forEach { add(GitFileStatus(it, GitFileState.ADDED, staged = true)) }
            status.changed.forEach { add(GitFileStatus(it, GitFileState.MODIFIED, staged = true)) }
            status.removed.forEach { add(GitFileStatus(it, GitFileState.DELETED, staged = true)) }
        }.sortedBy { it.path }

        val unstaged = buildList {
            status.modified.forEach { add(GitFileStatus(it, GitFileState.MODIFIED, staged = false)) }
            status.missing.forEach { add(GitFileStatus(it, GitFileState.DELETED, staged = false)) }
            status.untracked.forEach { add(GitFileStatus(it, GitFileState.UNTRACKED, staged = false)) }
            status.conflicting.forEach { add(GitFileStatus(it, GitFileState.CONFLICTING, staged = false)) }
        }.sortedBy { it.path }

        return staged to unstaged
    }

    fun toSummary(status: Status, branch: String, remoteUrl: String?): GitStatusSummary {
        val (staged, unstaged) = map(status)
        return GitStatusSummary(
            branch = branch,
            staged = staged,
            unstaged = unstaged,
            hasRemote = !remoteUrl.isNullOrBlank(),
            remoteUrl = remoteUrl,
        )
    }

    /**
     * Flattens a status summary into `path -> state` for the file tree badges.
     * Unstaged entries win over staged ones because they describe the newest edit.
     */
    fun treeIndicators(summary: GitStatusSummary): Map<String, GitFileState> {
        val result = LinkedHashMap<String, GitFileState>()
        summary.staged.forEach { result[it.path] = it.state }
        summary.unstaged.forEach { result[it.path] = it.state }
        return result
    }

    /** Aggregates file states up to their parent directories for folder badges. */
    fun directoryIndicators(indicators: Map<String, GitFileState>): Map<String, GitFileState> {
        val directories = LinkedHashMap<String, GitFileState>()
        indicators.forEach { (path, state) ->
            var parent = path.substringBeforeLast('/', "")
            while (parent.isNotEmpty()) {
                val existing = directories[parent]
                directories[parent] = when {
                    existing == null -> state
                    existing == GitFileState.CONFLICTING || state == GitFileState.CONFLICTING -> GitFileState.CONFLICTING
                    existing == GitFileState.MODIFIED || state == GitFileState.MODIFIED -> GitFileState.MODIFIED
                    else -> state
                }
                parent = parent.substringBeforeLast('/', "")
            }
        }
        return directories
    }
}

/** Validation for commit messages, kept free of Android types so it is unit-testable. */
object CommitMessageValidator {

    const val MAX_LENGTH = 5_000
    const val RECOMMENDED_SUBJECT_LENGTH = 72

    sealed interface Result {
        data object Valid : Result
        data class Invalid(val reason: String) : Result
    }

    fun validate(message: String): Result {
        val normalised = normalise(message)
        return when {
            normalised.isEmpty() -> Result.Invalid("Commit message cannot be empty")
            normalised.length > MAX_LENGTH -> Result.Invalid("Commit message is longer than $MAX_LENGTH characters")
            else -> Result.Valid
        }
    }

    /** Trims trailing whitespace per line and drops leading/trailing blank lines. */
    fun normalise(message: String): String =
        message.lineSequence()
            .joinToString("\n") { it.trimEnd() }
            .trim('\n')

    fun subjectLine(message: String): String = normalise(message).lineSequence().firstOrNull()?.trim().orEmpty()

    fun isSubjectTooLong(message: String): Boolean =
        subjectLine(message).length > RECOMMENDED_SUBJECT_LENGTH
}
