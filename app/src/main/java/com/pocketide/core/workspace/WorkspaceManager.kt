package com.pocketide.core.workspace

import com.pocketide.core.filesystem.FileSystemException
import com.pocketide.core.filesystem.ProjectFileSystem
import com.pocketide.core.filesystem.ZipImporter
import com.pocketide.data.local.ProjectList
import com.pocketide.data.local.ProjectRegistry
import com.pocketide.domain.model.Project
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Owns the app-managed workspace directory and the project registry.
 *
 * Everything the IDE edits lives under [workspaceRoot] (app-private storage), which gives
 * JGit a stable filesystem tree and lets the app work fully offline. Projects can still be
 * imported from / exported to SAF locations by the UI layer.
 */
class WorkspaceManager(
    val workspaceRoot: File,
    private val registry: ProjectRegistry,
) {

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    init {
        if (!workspaceRoot.exists() && !workspaceRoot.mkdirs() && !workspaceRoot.exists()) {
            throw FileSystemException("Cannot create the workspace directory")
        }
    }

    fun projectDirectory(project: Project): File = File(workspaceRoot, project.directoryName)

    fun fileSystem(project: Project): ProjectFileSystem = ProjectFileSystem(projectDirectory(project))

    fun gitService(project: Project) = com.pocketide.core.git.GitService(projectDirectory(project))

    fun projects(): List<Project> = registry.load().sortedByDescending { it.lastOpenedAt }

    fun find(id: String): Project? = registry.load().firstOrNull { it.id == id }

    /** Creates a project directory with the selected template and registers it. */
    fun createProject(name: String, template: ProjectTemplate = ProjectTemplate.EMPTY): Project {
        val displayName = name.trim()
        if (displayName.isEmpty()) throw FileSystemException("Project name cannot be empty")
        if (displayName.length > 80) throw FileSystemException("Project name is too long")

        val directoryName = uniqueDirectoryName(slugify(displayName))
        val directory = File(workspaceRoot, directoryName)
        if (!directory.mkdirs() && !directory.exists()) throw FileSystemException("Cannot create project folder")

        val project = Project(
            id = UUID.randomUUID().toString(),
            name = displayName,
            directoryName = directoryName,
            createdAt = System.currentTimeMillis(),
            lastOpenedAt = System.currentTimeMillis(),
            template = template.id,
        )
        template.writeInto(ProjectFileSystem(directory), displayName)
        registry.save(registry.load() + project)
        return project
    }

    /** Registers an existing directory (used after ZIP import or clone). */
    fun registerExistingDirectory(directory: File, name: String, template: String = "imported"): Project {
        val project = Project(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { directory.name },
            directoryName = directory.name,
            createdAt = System.currentTimeMillis(),
            lastOpenedAt = System.currentTimeMillis(),
            template = template,
        )
        val withoutDuplicate = registry.load().filterNot { it.directoryName == project.directoryName }
        registry.save(withoutDuplicate + project)
        return project
    }

    fun touch(project: Project) {
        val updated = project.copy(lastOpenedAt = System.currentTimeMillis())
        registry.save(registry.load().map { if (it.id == project.id) updated else it })
    }

    fun rename(project: Project, newName: String): Project {
        val displayName = newName.trim()
        if (displayName.isEmpty()) throw FileSystemException("Project name cannot be empty")
        val updated = project.copy(name = displayName)
        registry.save(registry.load().map { if (it.id == project.id) updated else it })
        return updated
    }

    /** Removes the project from the registry and deletes its directory. */
    fun delete(project: Project, deleteFiles: Boolean = true) {
        if (deleteFiles) {
            val directory = projectDirectory(project)
            if (directory.exists() && !directory.deleteRecursively()) {
                throw FileSystemException("Cannot delete the project folder")
            }
        }
        registry.save(registry.load().filterNot { it.id == project.id })
    }

    /** Creates an empty, uniquely named directory inside the workspace (used for clones). */
    fun createEmptyDirectory(name: String): File {
        val directory = File(workspaceRoot, uniqueDirectoryName(slugify(name)))
        if (!directory.mkdirs() && !directory.exists()) throw FileSystemException("Cannot create project folder")
        return directory
    }

    /** Imports a ZIP archive into a new workspace directory. */
    fun importZip(zipFile: File, name: String): Project {
        val directoryName = uniqueDirectoryName(slugify(name.ifBlank { "imported-project" }))
        val directory = File(workspaceRoot, directoryName)
        ZipImporter.importZip(zipFile, directory)
        return registerExistingDirectory(directory, name.ifBlank { directoryName }, template = "zip")
    }

    /** Copies a SAF-picked directory tree into the workspace. */
    fun importDirectory(sourceName: String, copier: (File) -> Unit): Project {
        val directoryName = uniqueDirectoryName(slugify(sourceName.ifBlank { "imported-project" }))
        val directory = File(workspaceRoot, directoryName)
        if (!directory.mkdirs() && !directory.exists()) throw FileSystemException("Cannot create project folder")
        copier(directory)
        return registerExistingDirectory(directory, sourceName.ifBlank { directoryName }, template = "saf")
    }

    /** Exports the project as a ZIP to the given destination file. */
    fun exportZip(project: Project, destination: File) {
        ZipImporter.exportZip(projectDirectory(project), destination)
    }

    /** Removes projects whose directory disappeared (for example after manual cleanup). */
    fun pruneMissing(): List<Project> {
        val all = registry.load()
        val existing = all.filter { File(workspaceRoot, it.directoryName).isDirectory }
        if (existing.size != all.size) registry.save(existing)
        return existing
    }

    fun registryJson(): String = json.encodeToString(ProjectList.serializer(), ProjectList(projects()))

    private fun uniqueDirectoryName(base: String): String {
        var candidate = base
        var index = 2
        while (File(workspaceRoot, candidate).exists()) {
            candidate = "$base-$index"
            index++
            if (index > 500) throw FileSystemException("Cannot find a free project folder name")
        }
        return candidate
    }

    private fun slugify(name: String): String {
        val slug = name.lowercase()
            .map { if (it.isLetterOrDigit()) it else '-' }
            .joinToString("")
            .replace(Regex("-+"), "-")
            .trim('-')
        return slug.ifEmpty { "project" }.take(48)
    }
}
