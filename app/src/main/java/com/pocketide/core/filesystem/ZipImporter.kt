package com.pocketide.core.filesystem

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Raised when an archive cannot be imported safely. */
class ZipImportException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * ZIP import/export for projects.
 *
 * Import rules:
 * * entries are rejected if they escape the destination directory (zip-slip protection),
 * * the number of entries and the uncompressed size are capped,
 * * a single wrapping folder (`my-project/...`) is flattened so the project root is correct.
 */
object ZipImporter {

    const val MAX_ENTRIES = 20_000
    const val MAX_UNCOMPRESSED_BYTES: Long = 200L * 1024 * 1024 // 200 MiB

    fun importZip(zipFile: File, destination: File): File {
        if (!destination.exists() && !destination.mkdirs()) {
            throw ZipImportException("Cannot create destination directory")
        }
        val destinationRoot = destination.canonicalFile
        val entries = mutableListOf<Pair<ZipEntry, ByteArray?>>()
        var totalBytes = 0L
        var entryCount = 0

        ZipInputStream(zipFile.inputStream().buffered()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                entryCount++
                if (entryCount > MAX_ENTRIES) throw ZipImportException("Archive has too many entries")
                val normalised = normaliseEntry(entry.name) ?: continue
                if (entry.isDirectory) {
                    entries += entry to null
                } else {
                    val bytes = input.readBytes()
                    totalBytes += bytes.size
                    if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                        throw ZipImportException("Archive is larger than the supported limit")
                    }
                    entries += entry to bytes
                }
                input.closeEntry()
            }
        }

        if (entries.isEmpty()) throw ZipImportException("Archive is empty")

        val prefix = commonTopLevelDirectory(entries.map { normaliseEntry(it.first.name) ?: "" })
        entries.forEach { (entry, bytes) ->
            val name = normaliseEntry(entry.name) ?: return@forEach
            val relative = if (prefix.isNotEmpty() && name.startsWith("$prefix/")) {
                name.removePrefix("$prefix/")
            } else {
                name
            }
            if (relative.isEmpty()) return@forEach
            val target = File(destinationRoot, relative).canonicalFile
            if (!target.path.startsWith(destinationRoot.path + File.separator)) {
                throw ZipImportException("Archive contains an unsafe path")
            }
            if (entry.isDirectory) {
                if (!target.exists() && !target.mkdirs()) throw ZipImportException("Cannot create folder")
            } else {
                target.parentFile?.let { parent -> if (!parent.exists() && !parent.mkdirs()) throw ZipImportException("Cannot create folder") }
                try {
                    FileOutputStream(target).use { output -> output.write(bytes ?: ByteArray(0)) }
                } catch (e: IOException) {
                    throw ZipImportException("Cannot write extracted file", e)
                }
            }
        }
        return destinationRoot
    }

    fun exportZip(source: File, zipFile: File, includeGitDirectory: Boolean = false) {
        val root = source.canonicalFile
        try {
            ZipOutputStream(zipFile.outputStream().buffered()).use { output ->
                val files = root.walkTopDown()
                    .onEnter { dir -> includeGitDirectory || dir.name != ".git" }
                    .filter { it.isFile }
                    .toList()
                files.forEach { file ->
                    val entryName = root.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/')
                    output.putNextEntry(ZipEntry(entryName))
                    file.inputStream().use { it.copyTo(output) }
                    output.closeEntry()
                }
            }
        } catch (e: IOException) {
            throw ZipImportException("Cannot export project", e)
        }
    }

    private fun normaliseEntry(name: String): String? {
        val unified = name.replace('\\', '/')
        if (unified.startsWith("/") || unified.contains("..")) return null
        val segments = unified.split('/').filter { it.isNotEmpty() && it != "." }
        if (segments.isEmpty()) return null
        return segments.joinToString("/")
    }

    private fun commonTopLevelDirectory(names: List<String>): String {
        val first = names.firstOrNull { it.isNotEmpty() } ?: return ""
        val top = first.substringBefore('/')
        if (top.isEmpty()) return ""
        val allShareTop = names.filter { it.isNotEmpty() }.all { it == top || it.startsWith("$top/") }
        val hasRootFile = names.any { it.isNotEmpty() && !it.contains('/') }
        return if (allShareTop && !hasRootFile) top else ""
    }
}
