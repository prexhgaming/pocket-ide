package com.pocketide.core.git

import com.pocketide.domain.model.GitFileState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Integration tests for the JGit layer. They run on the JVM against real repositories in a
 * temporary directory, so the same code path used on the device is exercised.
 */
class GitServiceTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var root: File
    private lateinit var git: GitService

    @Before
    fun setUp() {
        root = temporaryFolder.newFolder("repo")
        git = GitService(root)
    }

    @Test
    fun `reports a non-repository directory without throwing`() {
        assertFalse(git.isRepository())
        val status = git.status()
        assertTrue(status.isClean)
        assertEquals("", status.branch)
        assertTrue(git.branches().isEmpty())
        assertTrue(git.log().isEmpty())
    }

    @Test
    fun `initialises a repository on main`() {
        git.init()
        assertTrue(git.isRepository())
        assertEquals("main", git.status().branch)
        assertTrue(File(root, ".git").isDirectory)
    }

    @Test
    fun `stages commits and reads history`() {
        git.init()
        File(root, "Main.kt").writeText("fun main() {}")
        File(root, "src").mkdirs()
        File(root, "src/Utils.kt").writeText("fun helper() = 1")

        val before = git.status()
        assertEquals(2, before.unstaged.size)
        assertTrue(before.unstaged.all { it.state == GitFileState.UNTRACKED })

        git.stageAll()
        val staged = git.status()
        assertEquals(2, staged.staged.size)
        assertTrue(staged.unstaged.isEmpty())

        val commit = git.commit("Initial commit\n\nAdds two Kotlin files")
        assertEquals(40, commit.sha.length)
        assertEquals("Initial commit", CommitMessageValidator.subjectLine(commit.message))

        val after = git.status()
        assertTrue(after.isClean)

        val history = git.log()
        assertEquals(1, history.size)
        assertEquals("Initial commit\n\nAdds two Kotlin files", history.first().message)
    }

    @Test
    fun `refuses to commit with nothing staged or an empty message`() {
        git.init()
        File(root, "a.txt").writeText("a")

        assertThrows(GitException::class.java) { git.commit("message") }

        git.stageAll()
        assertThrows(GitException::class.java) { git.commit("   ") }
        assertThrows(GitException::class.java) { git.commit("") }
    }

    @Test
    fun `maps staged and unstaged states`() {
        git.init()
        File(root, "a.txt").writeText("a")
        File(root, "b.txt").writeText("b")
        git.stageAll()
        git.commit("first")

        File(root, "a.txt").writeText("a changed")
        File(root, "b.txt").writeText("b changed")
        git.stage(listOf("b.txt"))
        File(root, "b.txt").writeText("b changed again")
        File(root, "c.txt").writeText("c")

        val status = git.status()
        val staged = status.staged.associateBy { it.path }
        val unstaged = status.unstaged.associateBy { it.path }

        assertEquals(GitFileState.MODIFIED, staged["b.txt"]?.state)
        assertTrue(staged.containsKey("b.txt"))
        assertEquals(GitFileState.MODIFIED, unstaged["a.txt"]?.state)
        assertEquals(GitFileState.MODIFIED, unstaged["b.txt"]?.state)
        assertEquals(GitFileState.UNTRACKED, unstaged["c.txt"]?.state)
    }

    @Test
    fun `unstages files`() {
        git.init()
        File(root, "a.txt").writeText("a")
        git.stageAll()
        assertEquals(1, git.status().staged.size)

        git.unstage(listOf("a.txt"))
        assertTrue(git.status().staged.isEmpty())
        assertEquals(1, git.status().unstaged.size)
    }

    @Test
    fun `produces diffs for tracked and untracked files`() {
        git.init()
        File(root, "a.txt").writeText("first line\n")
        git.stageAll()
        git.commit("first")

        File(root, "a.txt").writeText("first line\nsecond line\n")
        val diff = git.diff("a.txt")
        assertTrue(diff.contains("+second line"))

        File(root, "new.txt").writeText("brand new\n")
        val untrackedDiff = git.diff("new.txt")
        assertTrue(untrackedDiff.contains("new file mode"))
        assertTrue(untrackedDiff.contains("+brand new"))
    }

    @Test
    fun `creates and switches branches and refuses to delete the current one`() {
        git.init()
        File(root, "a.txt").writeText("a")
        git.stageAll()
        git.commit("first")

        git.createBranch("feature", checkout = true)
        assertEquals("feature", git.status().branch)
        assertEquals(2, git.branches().size)
        assertTrue(git.branches().first { it.isCurrent }.name == "feature")

        assertThrows(GitException::class.java) { git.deleteBranch("feature") }

        git.checkoutBranch("main")
        assertEquals("main", git.status().branch)
        git.deleteBranch("feature")
        assertEquals(1, git.branches().size)
    }

    @Test
    fun `blocks branch switching with a dirty working tree`() {
        git.init()
        File(root, "a.txt").writeText("a")
        git.stageAll()
        git.commit("first")
        git.createBranch("feature", checkout = true)

        File(root, "a.txt").writeText("dirty")
        val error = assertThrows(GitException::class.java) { git.checkoutBranch("main") }
        assertTrue(error.message!!.contains("Commit or discard"))
    }

    @Test
    fun `configures and reads the remote`() {
        git.init()
        git.setRemote("https://example.com/owner/repo.git")
        assertEquals("https://example.com/owner/repo.git", git.remoteUrl())
        assertTrue(git.status().hasRemote)
    }

    @Test
    fun `refuses network operations without a remote`() {
        git.init()
        val error = assertThrows(GitException::class.java) { git.push(null) }
        assertNotNull(error.message)
    }

    @Test
    fun `handles a directory that claims to be a repository but is broken`() {
        File(root, ".git").mkdirs() // no HEAD file
        assertFalse(git.isRepository())
        assertThrows(GitException::class.java) { git.stageAll() }
    }
}
