package com.pocketide.feature.sourcecontrol

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketide.di.AppContainer
import com.pocketide.domain.model.GitBranch
import com.pocketide.domain.model.GitCommitInfo
import com.pocketide.domain.model.GitFileState
import com.pocketide.domain.model.GitFileStatus
import com.pocketide.domain.model.Project
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Source-control screen: repository status, staging, committing, branches, remotes and history.
 * Destructive operations (deleting a branch, discarding a token) always ask for confirmation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceControlScreen(
    container: AppContainer,
    project: Project,
    onBack: () -> Unit,
) {
    val viewModel: SourceControlViewModel = viewModel(
        key = "source-${project.id}",
        factory = SourceControlViewModel.factory(container, project),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showBranches by remember { mutableStateOf(false) }
    var showRemote by remember { mutableStateOf(false) }
    var deleteBranchTarget by remember { mutableStateOf<GitBranch?>(null) }

    LaunchedEffect(state.message?.id) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message.text)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                title = {
                    Column {
                        Text("Source control", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = project.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh status")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (!state.isRepository) {
                NoRepositoryContent(onInit = viewModel::initRepository)
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        BranchCard(
                            branch = state.status.branch,
                            remoteUrl = state.remoteUrl,
                            hasToken = state.hasStoredToken,
                            onOpenBranches = { showBranches = true },
                            onOpenRemote = { showRemote = true },
                        )
                    }
                    item {
                        RemoteActions(
                            onFetch = viewModel::fetch,
                            onPull = viewModel::pull,
                            onPush = viewModel::push,
                            enabled = !state.isBusy,
                        )
                    }
                    item {
                        CommitCard(
                            message = state.commitMessage,
                            canCommit = state.canCommit,
                            subjectTooLong = state.subjectTooLong,
                            stagedCount = state.status.staged.size,
                            onMessageChange = viewModel::setCommitMessage,
                            onCommit = viewModel::commit,
                        )
                    }
                    item {
                        SectionHeader(
                            title = "Staged changes (${state.status.staged.size})",
                            actionLabel = if (state.status.unstaged.isNotEmpty()) "Stage all" else null,
                            onAction = viewModel::stageAll,
                        )
                    }
                    if (state.status.staged.isEmpty()) {
                        item { EmptyRow("Nothing staged yet") }
                    }
                    items(state.status.staged, key = { "staged-${it.path}" }) { file ->
                        ChangeRow(
                            file = file,
                            actionLabel = "Unstage",
                            onAction = { viewModel.unstage(listOf(file.path)) },
                            onClick = { viewModel.showDiff(file) },
                        )
                    }
                    item {
                        SectionHeader(title = "Changes (${state.status.unstaged.size})")
                    }
                    if (state.status.unstaged.isEmpty()) {
                        item { EmptyRow("Working tree clean") }
                    }
                    items(state.status.unstaged, key = { "unstaged-${it.path}" }) { file ->
                        ChangeRow(
                            file = file,
                            actionLabel = "Stage",
                            onAction = { viewModel.stage(listOf(file.path)) },
                            onClick = { viewModel.showDiff(file) },
                        )
                    }
                    item { SectionHeader(title = "History") }
                    if (state.history.isEmpty()) {
                        item { EmptyRow("No commits yet") }
                    }
                    items(state.history, key = { it.sha }) { commit -> CommitRow(commit) }
                }
            }

            if (state.busyLabel != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.28f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(state.busyLabel!!)
                        }
                    }
                }
            }
        }
    }

    state.diff?.let { diff ->
        DiffDialog(diff = diff, onDismiss = viewModel::closeDiff)
    }

    if (showBranches) {
        BranchesDialog(
            branches = state.branches,
            onDismiss = { showBranches = false },
            onCheckout = { name ->
                showBranches = false
                viewModel.checkoutBranch(name)
            },
            onCreate = { name ->
                showBranches = false
                viewModel.createBranch(name)
            },
            onDeleteRequest = { branch -> deleteBranchTarget = branch },
        )
    }

    deleteBranchTarget?.let { branch ->
        AlertDialog(
            onDismissRequest = { deleteBranchTarget = null },
            title = { Text("Delete branch ${branch.name}?") },
            text = { Text("The branch will be removed if its commits are already merged. This cannot be undone.") },
            confirmButton = {
                Button(onClick = {
                    viewModel.deleteBranch(branch.name)
                    deleteBranchTarget = null
                }) { Text("Delete branch") }
            },
            dismissButton = { TextButton(onClick = { deleteBranchTarget = null }) { Text("Cancel") } },
        )
    }

    if (showRemote) {
        RemoteDialog(
            currentUrl = state.remoteUrl,
            hasToken = state.hasStoredToken,
            onDismiss = { showRemote = false },
            onSaveRemote = { url ->
                viewModel.setRemote(url)
                showRemote = false
            },
            onSaveToken = { token -> viewModel.saveToken(token) },
            onClearToken = { viewModel.clearToken() },
        )
    }
}

@Composable
private fun NoRepositoryContent(onInit: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Default.CallSplit,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(12.dp))
        Text("No Git repository", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Initialise a repository to stage, commit and push changes. A .gitignore for common build output is created automatically.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Spacer(Modifier.height(18.dp))
        Button(onClick = onInit) { Text("Initialise repository") }
    }
}

@Composable
private fun BranchCard(
    branch: String,
    remoteUrl: String?,
    hasToken: Boolean,
    onOpenBranches: () -> Unit,
    onOpenRemote: () -> Unit,
) {
    Card(shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CallSplit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = branch.ifBlank { "main" },
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenBranches) { Text("Branches") }
            }
            Text(
                text = remoteUrl ?: "No remote configured",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (remoteUrl == null) {
                        "Add an HTTPS remote to push and pull"
                    } else if (hasToken) {
                        "Token stored in the Android Keystore"
                    } else {
                        "No token stored (public repositories only)"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenRemote) { Text("Remote") }
            }
        }
    }
}

@Composable
private fun RemoteActions(onFetch: () -> Unit, onPull: () -> Unit, onPush: () -> Unit, enabled: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = onFetch, enabled = enabled, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Fetch")
        }
        OutlinedButton(onClick = onPull, enabled = enabled, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Pull")
        }
        Button(onClick = onPush, enabled = enabled, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Push")
        }
    }
}

@Composable
private fun CommitCard(
    message: String,
    canCommit: Boolean,
    subjectTooLong: Boolean,
    stagedCount: Int,
    onMessageChange: (String) -> Unit,
    onCommit: () -> Unit,
) {
    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = message,
                onValueChange = onMessageChange,
                label = { Text("Commit message") },
                minLines = 2,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
                supportingText = {
                    Text(
                        when {
                            subjectTooLong -> "Subject line is longer than 72 characters"
                            stagedCount == 0 -> "Stage files before committing"
                            else -> "$stagedCount file(s) staged"
                        },
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
            )
            Button(onClick = onCommit, enabled = canCommit, modifier = Modifier.fillMaxWidth()) {
                Text("Commit")
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
private fun EmptyRow(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@Composable
private fun ChangeRow(file: GitFileStatus, actionLabel: String, onAction: () -> Unit, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .background(statusColor(file.state).copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = statusLabel(file.state),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = statusColor(file.state),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = file.path,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
private fun CommitRow(commit: GitCommitInfo) {
    Surface(shape = RoundedCornerShape(10.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = commit.message.lineSequence().firstOrNull().orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${commit.shortSha} · ${commit.authorName} · ${formatDate(commit.timestamp)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DiffDialog(diff: DiffState, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = diff.path,
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (diff.staged) "Staged changes" else "Working tree changes",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                if (diff.isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        diff.text.lineSequence().forEach { line ->
                            Text(
                                text = line.ifEmpty { " " },
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = when {
                                    line.startsWith("+") && !line.startsWith("+++") -> Color(0xFF2E7D32)
                                    line.startsWith("-") && !line.startsWith("---") -> Color(0xFFC62828)
                                    line.startsWith("@@") -> Color(0xFF1565C0)
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}

@Composable
private fun BranchesDialog(
    branches: List<GitBranch>,
    onDismiss: () -> Unit,
    onCheckout: (String) -> Unit,
    onCreate: (String) -> Unit,
    onDeleteRequest: (GitBranch) -> Unit,
) {
    var newBranch by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Branches") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = newBranch,
                    onValueChange = { newBranch = it },
                    label = { Text("New branch name") },
                    singleLine = true,
                )
                TextButton(onClick = { onCreate(newBranch) }, enabled = newBranch.isNotBlank()) {
                    Text("Create and switch")
                }
                HorizontalDivider()
                Column(
                    modifier = Modifier
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    branches.forEach { branch ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = if (branch.isCurrent) "${branch.name} (current)" else branch.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!branch.isCurrent) {
                                TextButton(onClick = { onCheckout(branch.name) }) { Text("Switch") }
                                IconButton(onClick = { onDeleteRequest(branch) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete branch", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun RemoteDialog(
    currentUrl: String?,
    hasToken: Boolean,
    onDismiss: () -> Unit,
    onSaveRemote: (String) -> Unit,
    onSaveToken: (String) -> Unit,
    onClearToken: () -> Unit,
) {
    var url by remember { mutableStateOf(currentUrl.orEmpty()) }
    var token by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remote") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("HTTPS remote URL") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Access token") },
                    singleLine = true,
                )
                Text(
                    text = if (hasToken) {
                        "A token is stored for this host. Saving a new one replaces it."
                    } else {
                        "Tokens are encrypted with the Android Keystore and never written to the repository."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onSaveToken(token) }, enabled = token.isNotBlank()) { Text("Save token") }
                    if (hasToken) {
                        OutlinedButton(onClick = onClearToken) { Text("Remove token") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSaveRemote(url) }, enabled = url.isNotBlank()) { Text("Save remote") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun statusLabel(state: GitFileState): String = when (state) {
    GitFileState.ADDED -> "A"
    GitFileState.MODIFIED -> "M"
    GitFileState.DELETED -> "D"
    GitFileState.RENAMED -> "R"
    GitFileState.UNTRACKED -> "U"
    GitFileState.CONFLICTING -> "!"
    GitFileState.IGNORED -> "I"
}

private fun statusColor(state: GitFileState): Color = when (state) {
    GitFileState.ADDED -> Color(0xFF2E7D32)
    GitFileState.MODIFIED -> Color(0xFFB26A00)
    GitFileState.DELETED -> Color(0xFFC62828)
    GitFileState.RENAMED -> Color(0xFF6A1B9A)
    GitFileState.UNTRACKED -> Color(0xFF1565C0)
    GitFileState.CONFLICTING -> Color(0xFFC62828)
    GitFileState.IGNORED -> Color(0xFF607D8B)
}

private fun formatDate(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    return SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(timestamp))
}
