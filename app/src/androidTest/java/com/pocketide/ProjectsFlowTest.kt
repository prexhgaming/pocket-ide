package com.pocketide

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pocketide.app.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented UI tests. They need a device or emulator, so they are not part of the default
 * CI build; run them with `./gradlew connectedDebugAndroidTest` (see docs/CI_CD.md).
 */
@RunWith(AndroidJUnit4::class)
class ProjectsFlowTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun projectsScreenIsShown() {
        composeRule.onNodeWithText("Pocket IDE").assertExists()
        composeRule.onNodeWithText("Recent projects").assertExists()
    }

    @Test
    fun createProjectDialogOpens() {
        composeRule.onNodeWithText("New project").performClick()
        composeRule.onNodeWithText("Project name").assertExists()
        composeRule.onNodeWithText("Template").assertExists()
    }

    @Test
    fun settingsScreenOpens() {
        composeRule.onNodeWithContentDescription("Settings").performClick()
        composeRule.onNodeWithText("Workspace").assertExists()
        composeRule.onNodeWithText("Security").assertExists()
    }

    @Test
    fun creatingAProjectOpensTheEditorAndItsDrawer() {
        composeRule.onNodeWithText("New project").performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("UiTestProject")
        composeRule.onNodeWithText("Create").performClick()

        // The editor screen opens with no file selected.
        composeRule.onNodeWithText("No file open").assertExists()

        // The file-tree drawer is reachable and shows the project root.
        composeRule.onNodeWithContentDescription("Project files").performClick()
        composeRule.onNodeWithText("Project files").assertExists()
        composeRule.onNodeWithText("README.md").assertExists()
    }
}
