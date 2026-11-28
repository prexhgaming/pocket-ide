package com.pocketide.core.filesystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipImporterTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `imports a zip and flattens a single wrapping folder`() {
        val zip = temporaryFolder.newFile("project.zip")
        writeZip(
            zip,
            mapOf(
                "my-project/README.md" to "# Hello",
                "my-project/src/Main.kt" to "fun main() {}",
            ),
        )
        val destination = temporaryFolder.newFolder("imported")

        ZipImporter.importZip(zip, destination)

        assertTrue(File(destination, "README.md").isFile)
        assertTrue(File(destination, "src/Main.kt").isFile)
        assertEquals("fun main() {}", File(destination, "src/Main.kt").readText())
    }

    @Test
    fun `keeps the structure when the archive has several roots`() {
        val zip = temporaryFolder.newFile("multi.zip")
        writeZip(
            zip,
            mapOf(
                "README.md" to "root readme",
                "src/Main.kt" to "fun main() {}",
            ),
        )
        val destination = temporaryFolder.newFolder("multi")

        ZipImporter.importZip(zip, destination)

        assertTrue(File(destination, "README.md").isFile)
        assertTrue(File(destination, "src/Main.kt").isFile)
    }

    @Test
    fun `skips entries that would escape the destination`() {
        val zip = temporaryFolder.newFile("evil.zip")
        writeZip(
            zip,
            mapOf(
                "good.txt" to "safe",
                "../evil.txt" to "escape",
                "/absolute.txt" to "escape",
            ),
        )
        val destination = File(temporaryFolder.root, "safe-dir")

        ZipImporter.importZip(zip, destination)

        assertTrue(File(destination, "good.txt").isFile)
        assertFalse(File(temporaryFolder.root, "evil.txt").exists())
        assertFalse(File("/absolute.txt").exists())
    }

    @Test
    fun `rejects empty archives`() {
        val zip = temporaryFolder.newFile("empty.zip")
        ZipOutputStream(zip.outputStream()).use { }
        val destination = temporaryFolder.newFolder("empty")
        var failed = false
        try {
            ZipImporter.importZip(zip, destination)
        } catch (e: ZipImportException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `exports a project and skips git internals`() {
        val project = temporaryFolder.newFolder("export-me")
        File(project, "a.txt").writeText("a")
        File(project, "src").mkdirs()
        File(project, "src/b.txt").writeText("b")
        File(project, ".git").mkdirs()
        File(project, ".git/config").writeText("secret-ish")

        val zip = temporaryFolder.newFile("out.zip")
        ZipImporter.exportZip(project, zip)

        val entries = mutableListOf<String>()
        java.util.zip.ZipInputStream(zip.inputStream()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                entries += entry.name
                input.closeEntry()
            }
        }
        assertEquals(listOf("a.txt", "src/b.txt"), entries.sorted())
    }

    private fun writeZip(target: File, entries: Map<String, String>) {
        ZipOutputStream(target.outputStream()).use { output ->
            entries.forEach { (name, content) ->
                output.putNextEntry(ZipEntry(name))
                output.write(content.toByteArray())
                output.closeEntry()
            }
        }
    }
}
