package com.pocketide.core.workspace

import com.pocketide.core.filesystem.FileSystemException
import com.pocketide.data.local.InMemoryProjectRegistry
import com.pocketide.data.local.ProjectRegistryCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WorkspaceManagerTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var workspaceRoot: File
    private lateinit var registry: InMemoryProjectRegistry
    private lateinit var workspace: WorkspaceManager

    @Before
    fun setUp() {
        workspaceRoot = temporaryFolder.newFolder("workspace")
        registry = InMemoryProjectRegistry()
        workspace = WorkspaceManager(workspaceRoot, registry)
    }

    @Test
    fun `creates a project with a template and registers it`() {
        val project = workspace.createProject("My App", ProjectTemplate.KOTLIN)

        assertEquals("My App", project.name)
        assertTrue(File(workspaceRoot, project.directoryName).isDirectory)
        assertTrue(File(workspace.projectDirectory(project), "src/main.kt").isFile)
        assertTrue(File(workspace.projectDirectory(project), "README.md").isFile)
        assertEquals(1, workspace.projects().size)
        assertTrue(workspace.projects().first().name == "My App")
    }

    @Test
    fun `slugifies and de-duplicates directory names`() {
        val first = workspace.createProject("Hello World!")
        val second = workspace.createProject("Hello World!")

        assertEquals("hello-world", first.directoryName)
        assertNotEquals(first.directoryName, second.directoryName)
        assertTrue(second.directoryName.startsWith("hello-world-"))
    }

    @Test
    fun `rejects empty project names`() {
        assertThrows(FileSystemException::class.java) { workspace.createProject("   ") }
        assertThrows(FileSystemException::class.java) { workspace.rename(workspace.createProject("x"), "  ") }
    }

    @Test
    fun `writes every template`() {
        ProjectTemplate.entries.forEach { template ->
            val project = workspace.createProject("Project ${template.id}", template)
            val files = workspace.projectDirectory(project).walkTopDown().filter { it.isFile }.toList()
            assertTrue("template ${template.id} should create files", files.isNotEmpty())
            assertTrue(files.any { it.name == "README.md" })
        }
    }

    @Test
    fun `tracks the last opened timestamp`() {
        val project = workspace.createProject("Touch me")
        val updated = project.copy(lastOpenedAt = 0L)
        registry.save(listOf(updated))

        workspace.touch(updated)

        val stored = registry.load().single()
        assertTrue(stored.lastOpenedAt > 0L)
    }

    @Test
    fun `renames a project without moving files`() {
        val project = workspace.createProject("Before")
        val directory = workspace.projectDirectory(project)

        val renamed = workspace.rename(project, "After")

        assertEquals("After", renamed.name)
        assertEquals(project.directoryName, renamed.directoryName)
        assertTrue(directory.isDirectory)
    }

    @Test
    fun `deletes a project and its files`() {
        val project = workspace.createProject("Remove me")
        val directory = workspace.projectDirectory(project)

        workspace.delete(project, deleteFiles = true)

        assertFalse(directory.exists())
        assertTrue(workspace.projects().isEmpty())
    }

    @Test
    fun `can remove a project from the registry but keep the files`() {
        val project = workspace.createProject("Keep files")
        val directory = workspace.projectDirectory(project)

        workspace.delete(project, deleteFiles = false)

        assertTrue(directory.isDirectory)
        assertTrue(workspace.projects().isEmpty())
    }

    @Test
    fun `imports a zip archive as a project`() {
        val zip = temporaryFolder.newFile("archive.zip")
        java.util.zip.ZipOutputStream(zip.outputStream()).use { output ->
            output.putNextEntry(java.util.zip.ZipEntry("demo/main.py"))
            output.write("print('hi')".toByteArray())
            output.closeEntry()
        }

        val project = workspace.importZip(zip, "Imported")

        assertEquals("Imported", project.name)
        assertTrue(File(workspace.projectDirectory(project), "main.py").isFile)
    }

    @Test
    fun `prunes projects whose directory disappeared`() {
        val kept = workspace.createProject("Kept")
        val removed = workspace.createProject("Removed")
        workspace.projectDirectory(removed).deleteRecursively()

        val remaining = workspace.pruneMissing()

        assertEquals(1, remaining.size)
        assertEquals(kept.id, remaining.single().id)
    }

    @Test
    fun `exposes the project registry as json`() {
        workspace.createProject("Json project")
        val json = workspace.registryJson()
        assertTrue(json.contains("Json project"))
        assertEquals(1, ProjectRegistryCodec.decode(json).size)
    }

    @Test
    fun `creates unique empty directories for clones`() {
        val first = workspace.createEmptyDirectory("repo")
        val second = workspace.createEmptyDirectory("repo")
        assertNotEquals(first.name, second.name)
        assertTrue(first.isDirectory)
    }
}
