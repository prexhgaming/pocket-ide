package com.pocketide.core.filesystem

import com.pocketide.domain.model.FileKind
import com.pocketide.domain.model.FileNode
import java.io.File
import java.io.IOException

/** Thrown for every expected filesystem failure so the UI can show a readable message. */
class FileSystemException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Result of reading a file for the editor. */
data class FileContent(
    val text: String,
    val isBinary: Boolean,
    val truncated: Boolean,
    val sizeBytes: Long,
)

/** Result of listing one directory level. [truncated] is true when the entry cap was hit. */
data class DirectoryListing(
    val nodes: List<FileNode>,
    val truncated: Boolean,
)

/**
 * All file operations for one project root.
 *
 * Design notes:
 * * Every public path is *relative* to the root and uses `/` separators.
 * * Paths are normalised and rejected if they escape the root (path traversal).
 * * Directory listings are single-level; the file tree never loads a whole project at once.
 * * Writes are atomic (temp file + rename) so a crash cannot leave a half-written source file.
 */
class ProjectFileSystem(val root: File) {

    companion object {
        const val MAX_TEXT_BYTES: Long = 2L * 1024 * 1024 // 2 MiB — beyond this we refuse to edit
        const val MAX_DIRECTORY_ENTRIES: Int = 2_000
        private const val BINARY_SNIFF_BYTES = 8_000
    }

    init {
        if (!root.exists()) {
            if (!root.mkdirs() && !root.exists()) {
                throw FileSystemException("Cannot create project directory: ${root.name}")
            }
        }
        if (!root.isDirectory) throw FileSystemException("Project path is not a directory")
    }

    /** Normalises a relative path and verifies that it stays inside [root]. */
    fun resolve(path: String): File {
        val normalised = normalise(path)
        val candidate = if (normalised.isEmpty()) root else File(root, normalised)
        val canonicalRoot = root.canonicalFile
        val canonicalCandidate = candidate.canonicalFile
        val rootPath = canonicalRoot.path
        val candidatePath = canonicalCandidate.path
        val inside = candidatePath == rootPath || candidatePath.startsWith(rootPath + File.separator)
        if (!inside) throw FileSystemException("Path escapes the project directory")
        return canonicalCandidate
    }

    fun relativePath(file: File): String {
        val rootPath = root.canonicalFile.toPath()
        val filePath = file.canonicalFile.toPath()
        return rootPath.relativize(filePath).toString().replace(File.separatorChar, '/')
    }

    fun exists(path: String): Boolean = resolve(path).exists()

    fun isDirectory(path: String): Boolean = resolve(path).isDirectory

    /** Lists a single directory level, directories first, then files, both case-insensitively. */
    fun list(path: String = "", showHidden: Boolean = false, limit: Int = MAX_DIRECTORY_ENTRIES): DirectoryListing {
        val dir = resolve(path)
        if (!dir.exists()) throw FileSystemException("Directory does not exist")
        if (!dir.isDirectory) throw FileSystemException("Not a directory")

        val entries = dir.listFiles() ?: throw FileSystemException("Cannot read directory")
        val filtered = entries
            .asSequence()
            .filter { showHidden || !it.name.startsWith(".") }
            .filter { it.name != ".git" }
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            .toList()

        val truncated = filtered.size > limit
        val nodes = filtered.take(limit).map { file ->
            FileNode(
                name = file.name,
                path = relativePath(file),
                kind = if (file.isDirectory) FileKind.DIRECTORY else FileKind.FILE,
                sizeBytes = if (file.isFile) file.length() else 0L,
                lastModified = file.lastModified(),
            )
        }
        return DirectoryListing(nodes, truncated)
    }

    /** Reads a text file for editing. Binary or oversized files are reported, never thrown. */
    fun readText(path: String): FileContent {
        val file = resolve(path)
        if (!file.exists()) throw FileSystemException("File does not exist")
        if (file.isDirectory) throw FileSystemException("Cannot open a directory as a file")

        val size = file.length()
        if (size > MAX_TEXT_BYTES) {
            return FileContent(text = "", isBinary = false, truncated = true, sizeBytes = size)
        }
        val bytes = try {
            file.readBytes()
        } catch (e: IOException) {
            throw FileSystemException("Cannot read file", e)
        }
        if (looksBinary(bytes)) {
            return FileContent(text = "", isBinary = true, truncated = false, sizeBytes = size)
        }
        val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        return FileContent(text = text, isBinary = false, truncated = false, sizeBytes = size)
    }

    /** Writes text atomically: a sibling temp file is renamed over the target. */
    fun writeText(path: String, text: String) {
        val file = resolve(path)
        if (file.isDirectory) throw FileSystemException("Cannot write to a directory")
        val parent = file.parentFile ?: throw FileSystemException("Invalid file path")
        if (!parent.exists() && !parent.mkdirs()) throw FileSystemException("Cannot create parent directory")

        val temp = File.createTempFile(".pocketide-", ".tmp", parent)
        try {
            temp.writeText(text, Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                // renameTo can fail on some filesystems; fall back to a direct copy.
                file.writeText(text, Charsets.UTF_8)
            }
        } catch (e: IOException) {
            throw FileSystemException("Cannot save file", e)
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    fun createFile(path: String, initialContent: String = ""): FileNode {
        val file = resolve(path)
        if (file.exists()) throw FileSystemException("A file with that name already exists")
        val parent = file.parentFile ?: throw FileSystemException("Invalid file path")
        if (!parent.exists() && !parent.mkdirs()) throw FileSystemException("Cannot create parent directory")
        if (!file.createNewFile()) throw FileSystemException("Cannot create file")
        if (initialContent.isNotEmpty()) file.writeText(initialContent, Charsets.UTF_8)
        return file.toNode()
    }

    fun createDirectory(path: String): FileNode {
        val dir = resolve(path)
        if (dir.exists()) throw FileSystemException("A file or folder with that name already exists")
        if (!dir.mkdirs() && !dir.exists()) throw FileSystemException("Cannot create folder")
        return dir.toNode()
    }

    /** Renames an entry inside its current parent directory. */
    fun rename(path: String, newName: String): FileNode {
        val file = resolve(path)
        if (!file.exists()) throw FileSystemException("File does not exist")
        val sanitised = sanitiseName(newName)
        val target = File(file.parentFile ?: throw FileSystemException("Invalid path"), sanitised)
        if (target.exists()) throw FileSystemException("A file with that name already exists")
        if (!file.renameTo(target)) throw FileSystemException("Cannot rename file")
        return target.toNode()
    }

    /** Deletes a file or a directory tree. The caller must have confirmed the action. */
    fun delete(path: String) {
        if (normalise(path).isEmpty()) throw FileSystemException("Cannot delete the project root")
        val file = resolve(path)
        if (!file.exists()) throw FileSystemException("File does not exist")
        if (!file.deleteRecursively()) throw FileSystemException("Cannot delete file")
    }

    /** Copies a file or directory into [destinationDirectory] keeping the source name. */
    fun copy(sourcePath: String, destinationDirectory: String): FileNode {
        val source = resolve(sourcePath)
        if (!source.exists()) throw FileSystemException("Source does not exist")
        val destinationDir = resolve(destinationDirectory)
        if (!destinationDir.isDirectory) throw FileSystemException("Destination is not a folder")
        if (destinationDir.canonicalPath.startsWith(source.canonicalPath)) {
            throw FileSystemException("Cannot copy a folder into itself")
        }
        val target = uniqueTarget(destinationDir, source.name)
        copyRecursively(source, target)
        return target.toNode()
    }

    /** Moves a file or directory into [destinationDirectory] keeping the source name. */
    fun move(sourcePath: String, destinationDirectory: String): FileNode {
        val source = resolve(sourcePath)
        if (!source.exists()) throw FileSystemException("Source does not exist")
        val destinationDir = resolve(destinationDirectory)
        if (!destinationDir.isDirectory) throw FileSystemException("Destination is not a folder")
        if (destinationDir.canonicalPath.startsWith(source.canonicalPath)) {
            throw FileSystemException("Cannot move a folder into itself")
        }
        val target = uniqueTarget(destinationDir, source.name)
        if (source.renameTo(target)) return target.toNode()
        copyRecursively(source, target)
        if (!source.deleteRecursively()) throw FileSystemException("Moved but could not delete the source")
        return target.toNode()
    }

    /** Recursively sums the size of a directory tree (used by project settings). */
    fun sizeOf(path: String): Long {
        val file = resolve(path)
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        var total = 0L
        file.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total
    }

    private fun uniqueTarget(directory: File, name: String): File {
        var candidate = File(directory, name)
        if (!candidate.exists()) return candidate
        val base = name.substringBeforeLast('.', name)
        val extension = name.substringAfterLast('.', "")
        var index = 1
        while (candidate.exists()) {
            val suffix = if (extension.isEmpty()) "" else ".$extension"
            candidate = File(directory, "$base (copy $index)$suffix")
            index++
            if (index > 100) throw FileSystemException("Cannot find a free file name")
        }
        return candidate
    }

    private fun copyRecursively(source: File, target: File) {
        if (source.isDirectory) {
            if (!target.mkdirs() && !target.exists()) throw FileSystemException("Cannot create folder")
            source.listFiles()?.forEach { child -> copyRecursively(child, File(target, child.name)) }
        } else {
            try {
                source.copyTo(target, overwrite = false)
            } catch (e: IOException) {
                throw FileSystemException("Cannot copy file", e)
            }
        }
    }

    private fun File.toNode(): FileNode = FileNode(
        name = name,
        path = relativePath(this),
        kind = if (isDirectory) FileKind.DIRECTORY else FileKind.FILE,
        sizeBytes = if (isFile) length() else 0L,
        lastModified = lastModified(),
    )

    private fun looksBinary(bytes: ByteArray): Boolean {
        val limit = minOf(bytes.size, BINARY_SNIFF_BYTES)
        for (i in 0 until limit) {
            if (bytes[i] == 0.toByte()) return true
        }
        return false
    }

    private fun sanitiseName(name: String): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw FileSystemException("Name cannot be empty")
        if (trimmed == "." || trimmed == "..") throw FileSystemException("Invalid name")
        if (trimmed.contains('/') || trimmed.contains('\\')) throw FileSystemException("Name cannot contain a path separator")
        if (trimmed.any { it.code < 32 }) throw FileSystemException("Name contains control characters")
        return trimmed
    }

    private fun normalise(path: String): String {
        val unified = path.replace('\\', '/').trim()
        if (unified.isEmpty() || unified == "/") return ""
        if (unified.startsWith("/")) throw FileSystemException("Absolute paths are not allowed")
        val segments = unified.split('/')
        val stack = ArrayDeque<String>()
        for (segment in segments) {
            when (segment) {
                "", "." -> Unit
                ".." -> {
                    if (stack.isEmpty()) throw FileSystemException("Path escapes the project directory")
                    stack.removeLast()
                }
                else -> {
                    if (segment.contains('\u0000')) throw FileSystemException("Invalid path")
                    stack.addLast(segment)
                }
            }
        }
        return stack.joinToString("/")
    }
}
