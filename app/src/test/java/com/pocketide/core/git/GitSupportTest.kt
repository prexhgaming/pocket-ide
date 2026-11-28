package com.pocketide.core.git

import com.pocketide.domain.model.GitFileState
import org.eclipse.jgit.api.Git
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GitSupportTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `maps jgit status to staged and unstaged lists`() {
        val root = temporaryFolder.newFolder("mapped")
        Git.init().setDirectory(root).setInitialBranch("main").call().use { git ->
            File(root, "keep.txt").writeText("keep")
            File(root, "remove.txt").writeText("remove")
            git.add().addFilepattern(".").call()
            git.commit().setMessage("first").setAuthor("Test", "test@example.com").call()

            File(root, "keep.txt").writeText("changed")
            File(root, "remove.txt").delete()
            File(root, "added.txt").writeText("added")
            // Stage the new file and the deletion, but leave keep.txt's edit unstaged.
            git.add().addFilepattern("added.txt").call()
            git.rm().addFilepattern("remove.txt").call()

            val status = git.status().call()
            val (staged, unstaged) = GitStatusMapper.map(status)

            assertEquals(GitFileState.ADDED, staged.first { it.path == "added.txt" }.state)
            assertEquals(GitFileState.DELETED, staged.first { it.path == "remove.txt" }.state)
            assertTrue(staged.all { it.staged })

            // keep.txt was edited but never staged, so it is an unstaged modification.
            assertEquals(GitFileState.MODIFIED, unstaged.first { it.path == "keep.txt" }.state)
            assertFalse(unstaged.any { it.staged })

            val summary = GitStatusMapper.toSummary(status, "main", "https://example.com/x.git")
            assertTrue(summary.hasRemote)
            assertFalse(summary.isClean)
            assertEquals("main", summary.branch)
        }
    }

    @Test
    fun `tree indicators prefer unstaged state and roll up to folders`() {
        val summary = com.pocketide.domain.model.GitStatusSummary(
            branch = "main",
            staged = listOf(com.pocketide.domain.model.GitFileStatus("src/a.kt", GitFileState.ADDED, staged = true)),
            unstaged = listOf(com.pocketide.domain.model.GitFileStatus("src/a.kt", GitFileState.MODIFIED, staged = false)),
        )
        val indicators = GitStatusMapper.treeIndicators(summary)
        assertEquals(GitFileState.MODIFIED, indicators["src/a.kt"])

        val directories = GitStatusMapper.directoryIndicators(indicators)
        assertEquals(GitFileState.MODIFIED, directories["src"])
    }

    @Test
    fun `conflicts win over other states in folder roll-up`() {
        val indicators = mapOf(
            "src/a.kt" to GitFileState.MODIFIED,
            "src/b.kt" to GitFileState.CONFLICTING,
        )
        val directories = GitStatusMapper.directoryIndicators(indicators)
        assertEquals(GitFileState.CONFLICTING, directories["src"])
    }

    @Test
    fun `commit message validation rejects blank and oversized messages`() {
        assertTrue(CommitMessageValidator.validate("") is CommitMessageValidator.Result.Invalid)
        assertTrue(CommitMessageValidator.validate("   \n\t ") is CommitMessageValidator.Result.Invalid)
        assertTrue(
            CommitMessageValidator.validate("x".repeat(CommitMessageValidator.MAX_LENGTH + 1)) is
                CommitMessageValidator.Result.Invalid,
        )
        assertTrue(CommitMessageValidator.validate("Fix the file tree") is CommitMessageValidator.Result.Valid)
    }

    @Test
    fun `commit message normalisation trims trailing whitespace and blank lines`() {
        val raw = "\n\nSubject   \n\nBody line   \n\n"
        assertEquals("Subject\n\nBody line", CommitMessageValidator.normalise(raw))
        assertEquals("Subject", CommitMessageValidator.subjectLine(raw))
    }

    @Test
    fun `long subjects are reported but still valid`() {
        val message = "y".repeat(90)
        assertTrue(CommitMessageValidator.isSubjectTooLong(message))
        assertTrue(CommitMessageValidator.validate(message) is CommitMessageValidator.Result.Valid)
    }

    @Test
    fun `error sanitizer removes tokens and url credentials`() {
        val token = "ghp_verySecretTokenValue"
        val message = "Authentication failed for https://user:$token@github.com/owner/repo.git ($token)"
        val sanitized = GitErrorSanitizer.sanitize(message, listOf(token))
        assertFalse(sanitized.contains(token))
        assertTrue(sanitized.contains("***"))
    }

    @Test
    fun `error sanitizer has a fallback message`() {
        assertEquals("Git operation failed", GitErrorSanitizer.sanitize(null))
        assertEquals("Git operation failed", GitErrorSanitizer.sanitize("   "))
    }

    @Test
    fun `error sanitizer truncates very long messages`() {
        val sanitized = GitErrorSanitizer.sanitize("x".repeat(2000))
        assertEquals(500, sanitized.length)
    }

    @Test
    fun `credentials never expose the token in toString`() {
        val credentials = GitCredentials(username = "x-access-token", token = "secret-token")
        assertFalse(credentials.toString().contains("secret-token"))
        assertTrue(credentials.toString().contains("***"))
    }
}
