package com.pocketide.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketide.BuildConfig
import com.pocketide.core.editor.EditorLanguageRegistry
import com.pocketide.di.AppContainer
import kotlin.math.roundToInt

/** App-level settings: editor defaults, workspace information and the security summary. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val settings by container.settings.settings.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                title = { Text("Settings") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Editor", style = MaterialTheme.typography.titleSmall)
            Card {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Font size: ${settings.fontSizeSp.roundToInt()} sp", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = settings.fontSizeSp,
                        onValueChange = { value -> container.settings.setFontSize(value) },
                        valueRange = 10f..26f,
                    )
                    Text("Tab size", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2, 4, 8).forEach { size ->
                            FilterChip(
                                selected = settings.tabSize == size,
                                onClick = { container.settings.setTabSize(size) },
                                label = { Text("$size") },
                            )
                        }
                    }
                    SettingSwitch("Word wrap", settings.wordWrap) { container.settings.setWordWrap(it) }
                    SettingSwitch("Line numbers", settings.lineNumbers) { container.settings.setLineNumbers(it) }
                    SettingSwitch("Auto save", settings.autoSave) { container.settings.setAutoSave(it) }
                    SettingSwitch("Show hidden files", settings.showHiddenFiles) {
                        container.settings.setShowHiddenFiles(it)
                    }
                    SettingSwitch("Completion popup", settings.softKeyboardSuggestions) {
                        container.settings.setSoftKeyboardSuggestions(it)
                    }
                    Text("Editor theme", style = MaterialTheme.typography.labelLarge)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        EditorLanguageRegistry.themeOptions().chunked(2).forEach { rowThemes ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowThemes.forEach { theme ->
                                    FilterChip(
                                        selected = settings.themeName == theme.id,
                                        onClick = { container.settings.setTheme(theme.id) },
                                        label = { Text(theme.label) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Text("Workspace", style = MaterialTheme.typography.titleSmall)
            Card {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Projects live in app-private storage", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = container.workspaceRoot.absolutePath,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Import and export use the Android Storage Access Framework. Pocket IDE never requests broad storage permissions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text("Security", style = MaterialTheme.typography.titleSmall)
            Card {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Git tokens are encrypted with Android Keystore", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "Tokens are stored as AES-GCM ciphertext, are never written into a repository and are removed from error messages before they reach the UI.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text("About", style = MaterialTheme.typography.titleSmall)
            Card {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Pocket IDE ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "Editor: Sora Editor (LGPL-2.1) · Git: Eclipse JGit (EPL-2.0) · UI: Jetpack Compose",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
