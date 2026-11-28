package com.pocketide.feature.explorer

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketide.domain.model.FileKind
import com.pocketide.domain.model.FileNode
import com.pocketide.domain.model.GitFileState
import com.pocketide.ui.Dimens

/**
 * The project file tree.
 *
 * Rows are rendered by a [LazyColumn] and only expanded directories have children, so opening
 * the drawer on a large project reads a single directory level. Every mutation goes through
 * [ExplorerViewModel] which validates paths and refreshes only what changed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileTreeDrawer(
    viewModel: ExplorerViewModel,
    onOpenFile: (FileNode) -> Unit,
    onCloseDrawer: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    var createTarget by remember { mutableStateOf<CreateRequest?>(null) }
    var renameTarget by remember { mutableStateOf<FileNode?>(null) }
    var deleteTarget by remember { mutableStateOf<FileNode?>(null) }
    var pasteTarget by remember { mutableStateOf<String?>(null) }

    ModalDrawerSheet {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.projectName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Project files",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { viewModel.setShowHidden(!state.showHidden) }) {
                    Icon(
                        imageVector = if (state.showHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        contentDescription = if (state.showHidden) "Hide hidden files" else "Show hidden files",
                    )
                }
                IconButton(onClick = { viewModel.refreshAll() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                }
            }

            if (state.isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (state.clipboard != null) {
                ClipboardBanner(
                    entry = state.clipboard!!,
                    onPaste = { pasteTarget = "" },
                    onCancel = { viewModel.clearClipboard() },
                )
            }

            if (state.truncated) {
                Text(
                    text = "Large folder: only the first entries are shown.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            LazyColumn(modifier = Modifier.weight(1f)) {
                if (state.rows.isEmpty() && !state.isLoading) {
                    item {
                        Text(
                            text = "This project is empty. Create a file to start.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(state.rows, key = { it.node.path }) { row ->
                    FileTreeRow(
                        row = row,
                        onToggle = { viewModel.toggle(row.node.path) },
                        onOpen = { onOpenFile(row.node) },
                        onCreateFile = { createTarget = CreateRequest(row.node.path, isDirectory = false) },
                        onCreateFolder = { createTarget = CreateRequest(row.node.path, isDirectory = true) },
                        onRename = { renameTarget = row.node },
                        onDelete = { deleteTarget = row.node },
                        onCopy = { viewModel.copyToClipboard(row.node, cut = false) },
                        onCut = { viewModel.copyToClipboard(row.node, cut = true) },
                        onPaste = { pasteTarget = row.node.path },
                        canPaste = state.clipboard != null && row.node.isDirectory,
                    )
                }
            }

            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = { createTarget = CreateRequest("", isDirectory = false) }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("File")
                }
                TextButton(onClick = { createTarget = CreateRequest("", isDirectory = true) }) {
                    Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Folder")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCloseDrawer) { Text("Close") }
            }
        }
    }

    createTarget?.let { request ->
        NameDialog(
            title = if (request.isDirectory) "New folder" else "New file",
            label = "Name",
            initialValue = "",
            confirmLabel = "Create",
            onDismiss = { createTarget = null },
            onConfirm = { name ->
                if (request.isDirectory) {
                    viewModel.createDirectory(request.parentPath, name)
                } else {
                    viewModel.createFile(request.parentPath, name)
                }
                createTarget = null
            },
        )
    }

    renameTarget?.let { node ->
        NameDialog(
            title = "Rename ${node.name}",
            label = "New name",
            initialValue = node.name,
            confirmLabel = "Rename",
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                viewModel.rename(node.path, name)
                renameTarget = null
            },
        )
    }

    deleteTarget?.let { node ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${node.name}?") },
            text = {
                Text(
                    if (node.kind == FileKind.DIRECTORY) {
                        "The folder and everything inside it will be deleted. This cannot be undone."
                    } else {
                        "The file will be deleted. This cannot be undone."
                    },
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.delete(node.path)
                    deleteTarget = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }

    pasteTarget?.let { destination ->
        AlertDialog(
            onDismissRequest = { pasteTarget = null },
            title = { Text("Paste here?") },
            text = { Text(state.clipboard?.name?.let { "“$it” will be placed in this folder." } ?: "Nothing to paste.") },
            confirmButton = {
                Button(onClick = {
                    viewModel.paste(destination)
                    pasteTarget = null
                }) { Text("Paste") }
            },
            dismissButton = { TextButton(onClick = { pasteTarget = null }) { Text("Cancel") } },
        )
    }
}

private data class CreateRequest(val parentPath: String, val isDirectory: Boolean)

@Composable
private fun ClipboardBanner(entry: ClipboardEntry, onPaste: () -> Unit, onCancel: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${if (entry.isCut) "Move" else "Copy"}: ${entry.name}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = onPaste) { Text("Paste") }
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
    }
}

@Composable
private fun FileTreeRow(
    row: TreeRow,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onCreateFile: () -> Unit,
    onCreateFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onPaste: () -> Unit,
    canPaste: Boolean,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val node = row.node

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { if (node.isDirectory) onToggle() else onOpen() },
                onLongClick = { menuOpen = true },
            )
            .padding(start = (8 + row.depth * Dimens.TREE_INDENT).dp, end = 4.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (node.isDirectory) {
                Icon(
                    imageVector = if (row.isExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowRight,
                    contentDescription = if (row.isExpanded) "Collapse" else "Expand",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(
            imageVector = when {
                node.isDirectory && row.isExpanded -> Icons.Default.FolderOpen
                node.isDirectory -> Icons.Default.Folder
                else -> Icons.Default.InsertDriveFile
            },
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = if (node.isDirectory) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = node.name,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = if (node.isDirectory) FontFamily.Default else FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        row.gitState?.let { GitBadge(it) }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.MoreVert, contentDescription = "File actions", modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (!node.isDirectory) {
                    DropdownMenuItem(text = { Text("Open") }, onClick = { menuOpen = false; onOpen() })
                }
                if (node.isDirectory) {
                    DropdownMenuItem(text = { Text("New file") }, onClick = { menuOpen = false; onCreateFile() })
                    DropdownMenuItem(text = { Text("New folder") }, onClick = { menuOpen = false; onCreateFolder() })
                    DropdownMenuItem(
                        text = { Text("Paste here") },
                        enabled = canPaste,
                        onClick = { menuOpen = false; onPaste() },
                    )
                    HorizontalDivider()
                }
                DropdownMenuItem(
                    text = { Text("Rename") },
                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                    onClick = { menuOpen = false; onRename() },
                )
                DropdownMenuItem(
                    text = { Text("Copy") },
                    leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                    onClick = { menuOpen = false; onCopy() },
                )
                DropdownMenuItem(
                    text = { Text("Move") },
                    leadingIcon = { Icon(Icons.Default.DriveFileMove, contentDescription = null) },
                    onClick = { menuOpen = false; onCut() },
                )
                DropdownMenuItem(
                    text = { Text("Delete") },
                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                    onClick = { menuOpen = false; onDelete() },
                )
            }
        }
    }
}

@Composable
private fun GitBadge(state: GitFileState) {
    val (label, color) = when (state) {
        GitFileState.ADDED -> "A" to Color(0xFF2E7D32)
        GitFileState.MODIFIED -> "M" to Color(0xFFB26A00)
        GitFileState.DELETED -> "D" to Color(0xFFC62828)
        GitFileState.RENAMED -> "R" to Color(0xFF6A1B9A)
        GitFileState.UNTRACKED -> "U" to Color(0xFF1565C0)
        GitFileState.CONFLICTING -> "!" to Color(0xFFC62828)
        GitFileState.IGNORED -> "I" to Color(0xFF607D8B)
    }
    Box(
        modifier = Modifier
            .size(16.dp)
            .background(color.copy(alpha = 0.18f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
        )
    }
}

@Composable
private fun NameDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }, enabled = value.isNotBlank()) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
