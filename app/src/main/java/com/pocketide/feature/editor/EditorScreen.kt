package com.pocketide.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketide.di.AppContainer
import com.pocketide.domain.model.Project
import com.pocketide.feature.explorer.ExplorerViewModel
import com.pocketide.feature.explorer.FileTreeDrawer
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import kotlinx.coroutines.launch

/**
 * Editor screen: tabs, Sora editor, search/replace, file-tree drawer, save status and the
 * keyboard-aware layout (the activity uses `adjustResize` plus `imePadding`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    container: AppContainer,
    project: Project,
    onBack: () -> Unit,
    onOpenSourceControl: () -> Unit,
) {
    val editorViewModel: EditorViewModel = viewModel(
        key = "editor-${project.id}",
        factory = EditorViewModel.factory(container, project),
    )
    val explorerViewModel: ExplorerViewModel = viewModel(
        key = "explorer-${project.id}",
        factory = ExplorerViewModel.factory(container, project),
    )

    val state by editorViewModel.state.collectAsStateWithLifecycle()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var editorRef by remember { mutableStateOf<CodeEditor?>(null) }
    var searchVisible by remember { mutableStateOf(false) }
    var settingsVisible by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var closeAllConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(state.message?.id) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message.text)
            editorViewModel.clearMessage()
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            FileTreeDrawer(
                viewModel = explorerViewModel,
                onOpenFile = { node ->
                    editorViewModel.openFile(node.path)
                    scope.launch { drawerState.close() }
                },
                onCloseDrawer = { scope.launch { drawerState.close() } },
            )
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Project files")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = state.activeFile?.name ?: project.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = when {
                                    state.activeFile == null -> "No file open"
                                    state.activeFile!!.isDirty -> "Unsaved changes"
                                    else -> "Saved"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { editorViewModel.saveActive() }) {
                            Icon(Icons.Default.Save, contentDescription = "Save")
                        }
                        IconButton(onClick = { searchVisible = !searchVisible }) {
                            Icon(Icons.Default.Search, contentDescription = "Search")
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More actions")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("Undo") },
                                    leadingIcon = { Icon(Icons.Default.Undo, contentDescription = null) },
                                    onClick = { menuOpen = false; editorRef?.undo() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Redo") },
                                    leadingIcon = { Icon(Icons.Default.Redo, contentDescription = null) },
                                    onClick = { menuOpen = false; editorRef?.redo() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Save all") },
                                    leadingIcon = { Icon(Icons.Default.Save, contentDescription = null) },
                                    onClick = { menuOpen = false; editorViewModel.saveAll() },
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Source control") },
                                    onClick = { menuOpen = false; onOpenSourceControl() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Editor settings") },
                                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                    onClick = { menuOpen = false; settingsVisible = true },
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Close file") },
                                    leadingIcon = { Icon(Icons.Default.Close, contentDescription = null) },
                                    enabled = state.activePath != null,
                                    onClick = {
                                        menuOpen = false
                                        state.activePath?.let(editorViewModel::closeFile)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Close all files") },
                                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                                    enabled = state.openFiles.isNotEmpty(),
                                    onClick = { menuOpen = false; closeAllConfirm = true },
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                StatusBar(
                    language = state.activeFile?.languageId ?: "plaintext",
                    line = state.cursorLine,
                    column = state.cursorColumn,
                    isSaving = state.isSaving,
                    isDirty = state.activeFile?.isDirty == true,
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding(),
            ) {
                if (state.openFiles.isNotEmpty()) {
                    EditorTabs(
                        files = state.openFiles,
                        activePath = state.activePath,
                        onSelect = editorViewModel::selectFile,
                        onClose = editorViewModel::closeFile,
                    )
                }

                if (searchVisible) {
                    SearchPanel(
                        editor = editorRef,
                        onClose = { searchVisible = false },
                    )
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    if (state.activeFile == null) {
                        EmptyEditorState(onOpenDrawer = { scope.launch { drawerState.open() } })
                    } else {
                        SoraCodeEditor(
                            file = state.activeFile,
                            settings = state.settings,
                            onEditorReady = { editorRef = it },
                            onContentChanged = { text ->
                                state.activePath?.let { path -> editorViewModel.onContentChanged(path, text) }
                            },
                            onCursorMoved = editorViewModel::onCursorMoved,
                            onSaveRequested = { editorViewModel.saveActive() },
                        )
                    }
                    if (state.isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator() }
                    }
                }
            }
        }
    }

    if (settingsVisible) {
        EditorSettingsSheet(
            settings = state.settings,
            onDismiss = { settingsVisible = false },
            onUpdate = editorViewModel::updateSettings,
        )
    }

    if (closeAllConfirm) {
        AlertDialog(
            onDismissRequest = { closeAllConfirm = false },
            title = { Text("Close all files?") },
            text = { Text("Unsaved changes in open tabs will be lost unless you save them first.") },
            confirmButton = {
                Button(onClick = {
                    editorViewModel.closeAll()
                    closeAllConfirm = false
                }) { Text("Close all") }
            },
            dismissButton = { TextButton(onClick = { closeAllConfirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EditorTabs(
    files: List<com.pocketide.domain.model.OpenFile>,
    activePath: String?,
    onSelect: (String) -> Unit,
    onClose: (String) -> Unit,
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(files, key = { it.path }) { file ->
            val selected = file.path == activePath
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = if (selected) 2.dp else 0.dp,
                modifier = Modifier.clickable { onSelect(file.path) },
            ) {
                Row(
                    modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (file.isDirty) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)),
                        )
                    }
                    IconButton(onClick = { onClose(file.path) }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close ${file.name}", modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
        item {
            IconButton(onClick = { }) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun SearchPanel(editor: CodeEditor?, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var useRegex by remember { mutableStateOf(false) }

    fun applySearch() {
        val target = editor ?: return
        if (query.isEmpty()) {
            target.searcher.stopSearch()
            return
        }
        target.searcher.search(
            query,
            EditorSearcher.SearchOptions(
                if (useRegex) EditorSearcher.SearchOptions.TYPE_REGULAR_EXPRESSION else EditorSearcher.SearchOptions.TYPE_NORMAL,
                false,
            ),
        )
    }

    Surface(color = MaterialTheme.colorScheme.surfaceVariant, tonalElevation = 2.dp) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        applySearch()
                    },
                    label = { Text("Find") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { useRegex = !useRegex; applySearch() }) {
                    Text(if (useRegex) ".*" else "abc", fontWeight = if (useRegex) FontWeight.Bold else FontWeight.Normal)
                }
                TextButton(onClick = { editor?.searcher?.gotoPrevious() }) { Text("↑") }
                TextButton(onClick = { editor?.searcher?.gotoNext() }) { Text("↓") }
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close search") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = replacement,
                    onValueChange = { replacement = it },
                    label = { Text("Replace") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { editor?.searcher?.replaceCurrentMatch(replacement) }) { Text("Replace") }
                TextButton(onClick = { editor?.searcher?.replaceAll(replacement) }) { Text("All") }
            }
        }
    }
}

@Composable
private fun StatusBar(language: String, line: Int, column: Int, isSaving: Boolean, isDirty: Boolean) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, tonalElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(language, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(
                text = "Ln $line, Col $column",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = when {
                    isSaving -> "Saving…"
                    isDirty -> "Modified"
                    else -> "Saved"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (isDirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyEditorState(onOpenDrawer: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("No file open", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.width(8.dp))
        Text(
            text = "Open the file tree to browse the project and tap a file to edit it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Button(onClick = onOpenDrawer, modifier = Modifier.padding(top = 12.dp)) { Text("Open file tree") }
    }
}
