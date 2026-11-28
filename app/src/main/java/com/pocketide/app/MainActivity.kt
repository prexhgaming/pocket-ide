package com.pocketide.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pocketide.di.AppContainer
import com.pocketide.feature.editor.EditorScreen
import com.pocketide.feature.projects.ProjectsScreen
import com.pocketide.feature.settings.SettingsScreen
import com.pocketide.feature.sourcecontrol.SourceControlScreen
import com.pocketide.ui.theme.PocketIdeTheme

/** Routes used by the single-activity Compose navigation graph. */
object Routes {
    const val PROJECTS = "projects"
    const val EDITOR = "editor/{projectId}"
    const val SOURCE_CONTROL = "source/{projectId}"
    const val SETTINGS = "settings"

    fun editor(projectId: String) = "editor/$projectId"
    fun sourceControl(projectId: String) = "source/$projectId"
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as PocketIdeApplication).container
        setContent {
            PocketIdeTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    PocketIdeApp(container)
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
fun PocketIdeApp(container: AppContainer) {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = Routes.PROJECTS) {
        composable(Routes.PROJECTS) {
            ProjectsScreen(
                container = container,
                onOpenProject = { project -> navController.navigate(Routes.editor(project.id)) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
            )
        }
        composable(
            route = Routes.EDITOR,
            arguments = listOf(navArgument("projectId") { type = NavType.StringType }),
        ) { entry ->
            val projectId = entry.arguments?.getString("projectId").orEmpty()
            val project = androidx.compose.runtime.remember(projectId) {
                runCatching { container.workspace.find(projectId) }.getOrNull()
            }
            if (project == null) {
                MissingProjectScreen(onBack = { navController.popBackStack() })
            } else {
                EditorScreen(
                    container = container,
                    project = project,
                    onBack = { navController.popBackStack() },
                    onOpenSourceControl = { navController.navigate(Routes.sourceControl(project.id)) },
                )
            }
        }
        composable(
            route = Routes.SOURCE_CONTROL,
            arguments = listOf(navArgument("projectId") { type = NavType.StringType }),
        ) { entry ->
            val projectId = entry.arguments?.getString("projectId").orEmpty()
            val project = androidx.compose.runtime.remember(projectId) {
                runCatching { container.workspace.find(projectId) }.getOrNull()
            }
            if (project == null) {
                MissingProjectScreen(onBack = { navController.popBackStack() })
            } else {
                SourceControlScreen(
                    container = container,
                    project = project,
                    onBack = { navController.popBackStack() },
                )
            }
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(container = container, onBack = { navController.popBackStack() })
        }
    }
}
