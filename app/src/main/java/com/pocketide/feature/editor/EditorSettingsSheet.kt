package com.pocketide.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketide.core.editor.EditorLanguageRegistry
import com.pocketide.domain.model.EditorSettings
import kotlin.math.roundToInt

/**
 * Editor settings sheet. Values are persisted immediately through the ViewModel, so the Sora
 * editor updates live (font size, wrap, line numbers, theme).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorSettingsSheet(
    settings: EditorSettings,
    onDismiss: () -> Unit,
    onUpdate: ((EditorSettings) -> EditorSettings) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Editor settings", style = MaterialTheme.typography.titleMedium)

            Text(
                text = "Font size: ${settings.fontSizeSp.roundToInt()} sp",
                style = MaterialTheme.typography.labelLarge,
            )
            Slider(
                value = settings.fontSizeSp,
                onValueChange = { value -> onUpdate { it.copy(fontSizeSp = value) } },
                valueRange = 10f..26f,
            )

            Text("Tab size", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 4, 8).forEach { size ->
                    FilterChip(
                        selected = settings.tabSize == size,
                        onClick = { onUpdate { it.copy(tabSize = size) } },
                        label = { Text("$size") },
                    )
                }
            }

            SettingsSwitch("Word wrap", settings.wordWrap) { value ->
                onUpdate { it.copy(wordWrap = value) }
            }
            SettingsSwitch("Line numbers", settings.lineNumbers) { value ->
                onUpdate { it.copy(lineNumbers = value) }
            }
            SettingsSwitch("Auto save on tab switch", settings.autoSave) { value ->
                onUpdate { it.copy(autoSave = value) }
            }
            SettingsSwitch("Show hidden files", settings.showHiddenFiles) { value ->
                onUpdate { it.copy(showHiddenFiles = value) }
            }
            SettingsSwitch("Completion popup", settings.softKeyboardSuggestions) { value ->
                onUpdate { it.copy(softKeyboardSuggestions = value) }
            }

            Text("Editor theme", style = MaterialTheme.typography.labelLarge)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                EditorLanguageRegistry.themeOptions().chunked(2).forEach { rowThemes ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowThemes.forEach { theme ->
                            FilterChip(
                                selected = settings.themeName == theme.id,
                                onClick = { onUpdate { it.copy(themeName = theme.id) } },
                                label = { Text(theme.label) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
