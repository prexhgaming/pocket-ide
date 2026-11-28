package com.pocketide.di

import android.content.Context
import com.pocketide.core.filesystem.ProjectFileSystem
import com.pocketide.core.git.GitCredentials
import com.pocketide.core.git.GitService
import com.pocketide.core.security.SecureCredentialStore
import com.pocketide.core.workspace.WorkspaceManager
import com.pocketide.data.local.ProjectRegistry
import com.pocketide.data.local.SettingsStore
import com.pocketide.data.local.SharedPreferencesProjectRegistry
import com.pocketide.domain.model.Project
import java.io.File

/**
 * Single, application-scoped dependency container.
 *
 * Pocket IDE deliberately uses constructor injection with one container instead of a DI
 * framework: the graph is small, it keeps the APK lean and it makes ViewModels easy to test.
 */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    /** App-managed workspace: reliable for JGit and independent of revocable SAF grants. */
    val workspaceRoot: File = File(appContext.filesDir, "workspace")

    val projectRegistry: ProjectRegistry = SharedPreferencesProjectRegistry(appContext)

    val workspace: WorkspaceManager = WorkspaceManager(workspaceRoot, projectRegistry)

    val settings: SettingsStore = SettingsStore(appContext)

    val credentials: SecureCredentialStore = SecureCredentialStore(appContext)

    fun fileSystem(project: Project): ProjectFileSystem = workspace.fileSystem(project)

    fun git(project: Project): GitService = GitService(workspace.projectDirectory(project))

    /** Token lookup for a remote URL; tokens live only in Keystore-encrypted storage. */
    fun credentialsFor(url: String): GitCredentials? {
        val host = credentials.hostFor(url)
        val token = credentials.loadToken(host) ?: return null
        return GitCredentials(token = token)
    }

    fun saveToken(url: String, token: String): Boolean =
        credentials.saveToken(credentials.hostFor(url), token)

    fun hasToken(url: String): Boolean = credentials.hasToken(credentials.hostFor(url))
}
