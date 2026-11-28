package com.pocketide.core.filesystem

import com.pocketide.domain.model.FileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectFileSystemTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var root: File
    private lateinit var fileSystem: ProjectFileSystem

    @Before
    fun setUp() {
        root = temporaryFolder.newFolder("project")
        fileSystem = ProjectFileSystem(root)
    }

    @Test
    fun `creates nested folders and files`() {
        fileSystem.createDirectory("src")
        fileSystem.createDirectory("src/main")
        fileSystem.createFile("src/main/Main.kt", "fun main() {}")

        assertTrue(File(root, "src/main/Main.kt").isFile)
        assertEquals("fun main() {}", File(root, "src/main/Main.kt").readText())
    }

    @Test
    fun `rejects path traversal`() {
        assertThrows(FileSystemException::class.java) { fileSystem.resolve("../outside.txt") }
        assertThrows(FileSystemException::class.java) { fileSystem.resolve("/etc/passwd") }
        assertThrows(FileSystemException::class.java) { fileSystem.writeText("a/../../b.txt", "x") }
    }

    @Test
    fun `lists directories first and hides dotfiles by default`() {
        fileSystem.createDirectory("zeta")
        fileSystem.createDirectory("alpha")
        fileSystem.createFile("readme.md")
        fileSystem.createFile(".hidden")
        fileSystem.createDirectory(".git")

        val visible = fileSystem.list("").nodes
        assertEquals(listOf("alpha", "zeta", "readme.md"), visible.map { it.name })

        val all = fileSystem.list("", showHidden = true).nodes
        assertTrue(all.any { it.name == ".hidden" })
        assertFalse(".git" in all.map { it.name })
    }

    @Test
    fun `sorts case-insensitively inside a directory`() {
        listOf("Bravo.kt", "alpha.kt", "Charlie.kt").forEach { fileSystem.createFile(it) }
        val names = fileSystem.list("").nodes.map { it.name }
        assertEquals(listOf("alpha.kt", "Bravo.kt", "Charlie.kt"), names)
    }

    @Test
    fun `writes are atomic and leave no temp files`() {
        fileSystem.createFile("notes.txt", "one")
        fileSystem.writeText("notes.txt", "two")
        assertEquals("two", File(root, "notes.txt").readText())
        val leftovers = root.listFiles()!!.filter { it.name.startsWith(".pocketide-") }
        assertTrue(leftovers.isEmpty())
    }

    @Test
    fun `renames files and refuses duplicates`() {
        fileSystem.createFile("a.txt")
        fileSystem.createFile("b.txt")
        fileSystem.rename("a.txt", "c.txt")
        assertTrue(File(root, "c.txt").exists())
        assertThrows(FileSystemException::class.java) { fileSystem.rename("c.txt", "b.txt") }
        assertThrows(FileSystemException::class.java) { fileSystem.rename("c.txt", "bad/name") }
    }

    @Test
    fun `copies and moves entries into a destination folder`() {
        fileSystem.createDirectory("target")
        fileSystem.createFile("one.txt", "1")
        fileSystem.createDirectory("folder")
        fileSystem.createFile("folder/child.txt", "child")

        fileSystem.copy("one.txt", "target")
        assertTrue(File(root, "target/one.txt").exists())
        assertTrue(File(root, "one.txt").exists())

        fileSystem.move("folder", "target")
        assertFalse(File(root, "folder").exists())
        assertTrue(File(root, "target/folder/child.txt").exists())
    }

    @Test
    fun `refuses to copy a folder into itself`() {
        fileSystem.createDirectory("outer")
        fileSystem.createDirectory("outer/inner")
        assertThrows(FileSystemException::class.java) { fileSystem.copy("outer", "outer/inner") }
    }

    @Test
    fun `deletes trees but never the project root`() {
        fileSystem.createDirectory("build")
        fileSystem.createFile("build/out.bin", "x")
        fileSystem.delete("build")
        assertFalse(File(root, "build").exists())
        assertThrows(FileSystemException::class.java) { fileSystem.delete("") }
    }

    @Test
    fun `detects binary content and oversized files`() {
        val binary = File(root, "image.bin")
        binary.writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x00, 0x01))
        assertTrue(fileSystem.readText("image.bin").isBinary)

        val big = File(root, "big.txt")
        big.writeText("a".repeat((ProjectFileSystem.MAX_TEXT_BYTES + 10).toInt()))
        val result = fileSystem.readText("big.txt")
        assertTrue(result.truncated)
        assertFalse(result.isBinary)
    }

    @Test
    fun `reports node metadata for the tree`() {
        fileSystem.createFile("Main.kt", "fun main() {}")
        val node = fileSystem.list("").nodes.single()
        assertEquals(FileKind.FILE, node.kind)
        assertEquals("Main.kt", node.name)
        assertEquals("Main.kt", node.path)
        assertTrue(node.sizeBytes > 0)
    }

    @Test
    fun `limits directory listings`() {
        repeat(25) { index -> fileSystem.createFile("file$index.txt") }
        val listing = fileSystem.list("", limit = 10)
        assertEquals(10, listing.nodes.size)
        assertTrue(listing.truncated)
    }

    @Test
    fun `sums directory sizes`() {
        fileSystem.createDirectory("src")
        fileSystem.createFile("src/a.txt", "12345")
        fileSystem.createFile("src/b.txt", "12345")
        assertEquals(10L, fileSystem.sizeOf("src"))
    }
}
