package com.pocketide.core.git

import com.pocketide.domain.model.GitBranch
import com.pocketide.domain.model.GitCommitInfo
import com.pocketide.domain.model.GitStatusSummary
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.MergeCommand
import org.eclipse.jgit.api.errors.CheckoutConflictException
import org.eclipse.jgit.api.errors.EmptyCommitException
import org.eclipse.jgit.api.errors.GitAPIException
import org.eclipse.jgit.api.errors.NoHeadException
import org.eclipse.jgit.api.errors.TransportException
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.storage.file.FileRepositoryBuilder
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.PushResult
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** HTTPS credentials for a remote. The token is never written to disk or logs. */
data class GitCredentials(
    val username: String = "x-access-token",
    val token: String,
) {
    fun provider(): CredentialsProvider = UsernamePasswordCredentialsProvider(username, token)

    override fun toString(): String = "GitCredentials(username=$username, token=***)"
}

/**
 * All JGit operations used by Pocket IDE.
 *
 * The class is a thin, synchronous wrapper: every method is expected to be called from
 * [kotlinx.coroutines.Dispatchers.IO]. Errors are converted into [GitException] with a
 * sanitised message so tokens can never leak into the UI or a crash report.
 */
class GitService(private val projectRoot: File) {

    companion object {
        const val REMOTE_NAME = "origin"
        const val MAX_LOG_ENTRIES = 200

        /** Clones [url] into [destination]. The destination must be empty or missing. */
        fun clone(url: String, destination: File, credentials: GitCredentials?): File {
            if (destination.exists() && destination.list()?.isNotEmpty() == true) {
                throw GitException("Destination folder is not empty")
            }
            if (!destination.exists() && !destination.mkdirs()) {
                throw GitException("Cannot create the project folder")
            }
            val git = try {
                Git.cloneRepository()
                    .setURI(url)
                    .setDirectory(destination)
                    .setCloneAllBranches(true)
                    .setCredentialsProvider(credentials?.provider())
                    .call()
            } catch (e: TransportException) {
                throw GitException(
                    "Clone failed: ${GitErrorSanitizer.sanitize(e.message, listOfNotNull(credentials?.token))}",
                    e,
                )
            } catch (e: GitAPIException) {
                throw GitException(
                    "Clone failed: ${GitErrorSanitizer.sanitize(e.message, listOfNotNull(credentials?.token))}",
                    e,
                )
            }
            git.close()
            return destination
        }
    }

    private fun secrets(credentials: GitCredentials?): List<String> =
        listOfNotNull(credentials?.token, credentials?.username)

    fun isRepository(): Boolean {
        val gitDir = File(projectRoot, Constants.DOT_GIT)
        return gitDir.isDirectory && File(gitDir, "HEAD").exists()
    }

    private fun requireRepository(): File {
        if (!isRepository()) throw GitException("This project is not a Git repository yet")
        return projectRoot
    }

    private fun <T> withGit(block: (Git) -> T): T {
        val git = try {
            Git.open(requireRepository())
        } catch (e: IOException) {
            throw GitException("Cannot open the repository", e)
        }
        return try {
            block(git)
        } finally {
            git.close()
        }
    }

    private fun repository(): Repository {
        val builder = FileRepositoryBuilder()
        return try {
            builder.setWorkTree(projectRoot).setGitDir(File(projectRoot, Constants.DOT_GIT)).build()
        } catch (e: IOException) {
            throw GitException("Cannot open the repository", e)
        }
    }

    fun init(): GitStatusSummary {
        if (isRepository()) return status()
        try {
            val git = Git.init().setDirectory(projectRoot).setInitialBranch("main").call()
            git.close()
        } catch (e: GitAPIException) {
            throw GitException("Cannot initialise the repository: ${GitErrorSanitizer.sanitize(e.message)}", e)
        }
        ensureIdentity()
        return status()
    }

    /**
     * JGit refuses to commit without an author identity. Pocket IDE sets a neutral default in
     * the repository config (never a global one) so commits work on a fresh phone.
     */
    private fun ensureIdentity() {
        try {
            repository().use { repo ->
                val config = repo.config
                if (config.getString("user", null, "name").isNullOrBlank()) {
                    config.setString("user", null, "name", "Pocket IDE")
                }
                if (config.getString("user", null, "email").isNullOrBlank()) {
                    config.setString("user", null, "email", "pocketide@localhost")
                }
                config.save()
            }
        } catch (e: Exception) {
            throw GitException("Cannot configure the commit identity", e)
        }
    }

    fun status(): GitStatusSummary {
        if (!isRepository()) return GitStatusSummary()
        return withGit { git ->
            val status = git.status().call()
            val branch = runCatching { git.repository.branch ?: "main" }.getOrDefault("main")
            GitStatusMapper.toSummary(status, branch, remoteUrl())
        }
    }

    fun remoteUrl(): String? {
        if (!isRepository()) return null
        return try {
            repository().use { repo ->
                repo.config.getString("remote", REMOTE_NAME, "url")
            }
        } catch (e: Exception) {
            null
        }
    }

    fun setRemote(url: String) {
        if (!isRepository()) throw GitException("This project is not a Git repository yet")
        try {
            repository().use { repo ->
                val config = repo.config
                config.setString("remote", REMOTE_NAME, "url", url)
                config.setString("remote", REMOTE_NAME, "fetch", "+refs/heads/*:refs/remotes/$REMOTE_NAME/*")
                config.save()
            }
        } catch (e: Exception) {
            throw GitException("Cannot configure the remote", e)
        }
    }

    fun stage(paths: List<String>) {
        if (paths.isEmpty()) return
        withGit { git ->
            try {
                paths.forEach { path ->
                    val file = File(projectRoot, path)
                    if (file.exists()) {
                        git.add().addFilepattern(path).call()
                    } else {
                        git.rm().addFilepattern(path).call()
                    }
                }
            } catch (e: GitAPIException) {
                throw GitException("Cannot stage files: ${GitErrorSanitizer.sanitize(e.message)}", e)
            }
        }
    }

    fun stageAll() {
        withGit { git ->
            try {
                git.add().addFilepattern(".").call()
                git.add().setUpdate(true).addFilepattern(".").call()
            } catch (e: GitAPIException) {
                throw GitException("Cannot stage files: ${GitErrorSanitizer.sanitize(e.message)}", e)
            }
        }
    }

    fun unstage(paths: List<String>) {
        if (paths.isEmpty()) return
        withGit { git ->
            try {
                val hasHead = runCatching { git.repository.resolve(Constants.HEAD) != null }.getOrDefault(false)
                if (hasHead) {
                    paths.forEach { git.reset().addPath(it).call() }
                } else {
                    paths.forEach { git.rm().setCached(true).addFilepattern(it).call() }
                }
            } catch (e: GitAPIException) {
                throw GitException("Cannot unstage files: ${GitErrorSanitizer.sanitize(e.message)}", e)
            }
        }
    }

    /** Commits the current index. Throws [GitException] when nothing is staged. */
    fun commit(message: String): GitCommitInfo {
        val normalised = CommitMessageValidator.normalise(message)
        when (val validation = CommitMessageValidator.validate(normalised)) {
            is CommitMessageValidator.Result.Invalid -> throw GitException(validation.reason)
            CommitMessageValidator.Result.Valid -> Unit
        }
        return withGit { git ->
            val staged = git.status().call().let { it.added + it.changed + it.removed }
            if (staged.isEmpty()) throw GitException("Nothing staged. Stage the files you want to commit first.")
            ensureIdentity()
            val commit = try {
                git.commit().setMessage(normalised).call()
            } catch (e: EmptyCommitException) {
                throw GitException("Nothing to commit", e)
            } catch (e: GitAPIException) {
                throw GitException("Commit failed: ${GitErrorSanitizer.sanitize(e.message)}", e)
            }
            commit.toInfo()
        }
    }

    /** Returns a unified patch for one path. Untracked files are rendered as additions. */
    fun diff(path: String, staged: Boolean = false): String {
        if (!isRepository()) throw GitException("This project is not a Git repository yet")
        return withGit { git ->
            val status = git.status().call()
            val untracked = path in status.untracked
            if (untracked && !staged) {
                val file = File(projectRoot, path)
                if (!file.isFile) return@withGit ""
                if (file.length() > 512 * 1024) return@withGit "File is too large to display as a diff"
                val text = runCatching { file.readText() }.getOrElse { return@withGit "" }
                return@withGit buildString {
                    appendLine("diff --git a/$path b/$path")
                    appendLine("new file mode 100644")
                    appendLine("--- /dev/null")
                    appendLine("+++ b/$path")
                    text.lineSequence().forEach { line -> appendLine("+$line") }
                }
            }
            val output = ByteArrayOutputStream()
            try {
                git.diff()
                    .setCached(staged)
                    .setPathFilter(org.eclipse.jgit.treewalk.filter.PathFilter.create(path))
                    .setOutputStream(output)
                    .call()
            } catch (e: GitAPIException) {
                throw GitException("Cannot compute diff: ${GitErrorSanitizer.sanitize(e.message)}", e)
            } catch (e: IOException) {
                throw GitException("Cannot compute diff", e)
            }
            output.toString(Charsets.UTF_8.name())
        }
    }

    fun branches(): List<GitBranch> {
        if (!isRepository()) return emptyList()
        return withGit { git ->
            val current = runCatching { git.repository.branch }.getOrNull()
            val local = git.branchList().call().mapNotNull { ref ->
                val name = Repository.shortenRefName(ref.name) ?: return@mapNotNull null
                GitBranch(name = name, isCurrent = name == current)
            }
            local.sortedBy { it.name }
        }
    }

    fun createBranch(name: String, checkout: Boolean = true) {
        val clean = name.trim()
        if (clean.isEmpty()) throw GitException("Branch name cannot be empty")
        if (clean.any { it.isWhitespace() }) throw GitException("Branch name cannot contain spaces")
        withGit { git ->
            try {
                git.branchCreate().setName(clean).call()
                if (checkout) git.checkout().setName(clean).call()
            } catch (e: GitAPIException) {
                throw GitException("Cannot create branch: ${GitErrorSanitizer.sanitize(e.message)}", e)
            }
        }
    }

    /** Switches branches. Refuses to run when the working tree is dirty. */
    fun checkoutBranch(name: String) {
        withGit { git ->
            val status = git.status().call()
            if (status.hasUncommittedChanges()) {
                throw GitException("Commit or discard your changes before switching branches")
            }
            try {
                git.checkout().setName(name).call()
            } catch (e: CheckoutConflictException) {
                throw GitException("Checkout would overwrite local files: ${e.conflictingPaths.joinToString()}", e)
            } catch (e: GitAPIException) {
                throw GitException("Cannot switch branch: ${GitErrorSanitizer.sanitize(e.message)}", e)
            }
        }
    }

    fun deleteBranch(name: String) {
        val current = runCatching { status().branch }.getOrDefault("")
        if (name == current) throw GitException("Cannot delete the branch you are on")
        withGit { git ->
            try {
                git.branchDelete().setBranchNames(name).setForce(false).call()
            } catch (e: GitAPIException) {
                throw GitException("Cannot delete branch: ${GitErrorSanitizer.sanitize(e.message)}", e)
            }
        }
    }

    fun log(limit: Int = 50): List<GitCommitInfo> {
        if (!isRepository()) return emptyList()
        return withGit { git ->
            try {
                git.log().setMaxCount(limit.coerceIn(1, MAX_LOG_ENTRIES)).call().map { it.toInfo() }
            } catch (e: NoHeadException) {
                emptyList()
            } catch (e: GitAPIException) {
                throw GitException("Cannot read history: ${GitErrorSanitizer.sanitize(e.message)}", e)
            }
        }
    }

    fun fetch(credentials: GitCredentials?): String {
        withGit { git ->
            try {
                git.fetch()
                    .setRemote(REMOTE_NAME)
                    .setRefSpecs(RefSpec("+refs/heads/*:refs/remotes/$REMOTE_NAME/*"))
                    .setCredentialsProvider(credentials?.provider())
                    .call()
            } catch (e: TransportException) {
                throw GitException(
                    "Fetch failed: ${GitErrorSanitizer.sanitize(e.message, secrets(credentials))}",
                    e,
                )
            } catch (e: GitAPIException) {
                throw GitException("Fetch failed: ${GitErrorSanitizer.sanitize(e.message, secrets(credentials))}", e)
            }
        }
        return "Fetched from $REMOTE_NAME"
    }

    fun pull(credentials: GitCredentials?): String {
        val branch = status().branch
        withGit { git ->
            val dirty = git.status().call().hasUncommittedChanges()
            if (dirty) throw GitException("Commit or discard your changes before pulling")
            try {
                val result = git.pull()
                    .setRemote(REMOTE_NAME)
                    .setRemoteBranchName(branch)
                    .setFastForward(MergeCommand.FastForwardMode.FF_ONLY)
                    .setCredentialsProvider(credentials?.provider())
                    .call()
                if (!result.isSuccessful) {
                    throw GitException("Pull did not fast-forward. Push your commits or merge manually.")
                }
            } catch (e: GitException) {
                throw e
            } catch (e: GitAPIException) {
                throw GitException("Pull failed: ${GitErrorSanitizer.sanitize(e.message, secrets(credentials))}", e)
            }
        }
        return "Pulled $REMOTE_NAME/$branch"
    }

    fun push(credentials: GitCredentials?): String {
        val branch = status().branch
        val refSpec = RefSpec("refs/heads/$branch:refs/heads/$branch")
        val results: Iterable<PushResult> = withGit { git ->
            try {
                git.push()
                    .setRemote(REMOTE_NAME)
                    .setRefSpecs(refSpec)
                    .setCredentialsProvider(credentials?.provider())
                    .call()
            } catch (e: TransportException) {
                throw GitException(
                    "Push failed: ${GitErrorSanitizer.sanitize(e.message, secrets(credentials))}",
                    e,
                )
            } catch (e: GitAPIException) {
                throw GitException("Push failed: ${GitErrorSanitizer.sanitize(e.message, secrets(credentials))}", e)
            }
        }
        val failures = results.flatMap { result ->
            result.remoteUpdates.filter { update ->
                update.status != RemoteRefUpdate.Status.OK && update.status != RemoteRefUpdate.Status.UP_TO_DATE
            }
        }
        if (failures.isNotEmpty()) {
            val status = failures.first().status
            throw GitException(
                when (status) {
                    RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD -> "Push rejected: the remote has commits you do not have. Pull first."
                    RemoteRefUpdate.Status.REJECTED_REMOTE_CHANGED -> "Push rejected: the remote branch changed. Pull first."
                    RemoteRefUpdate.Status.NOT_ATTEMPTED -> "Push was not attempted. Check the remote configuration."
                    else -> "Push failed (${status.name.lowercase().replace('_', ' ')})"
                },
            )
        }
        return "Pushed $branch to $REMOTE_NAME"
    }

    fun checkoutRevision(sha: String, path: String) {
        withGit { git ->
            try {
                git.checkout().setStartPoint(sha).addPath(path).call()
            } catch (e: GitAPIException) {
                throw GitException("Cannot restore file: ${GitErrorSanitizer.sanitize(e.message)}", e)
            }
        }
    }

    private fun org.eclipse.jgit.revwalk.RevCommit.toInfo(): GitCommitInfo {
        val ident = authorIdent
        return GitCommitInfo(
            sha = name,
            shortSha = name.take(7),
            message = fullMessage.trim(),
            authorName = ident?.name ?: "Unknown",
            authorEmail = ident?.emailAddress ?: "",
            timestamp = commitTime.toLong() * 1000L,
        )
    }
}
