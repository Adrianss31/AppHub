package io.github.adrianss31.apphub.ui

import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.adrianss31.apphub.AppHubViewModel
import io.github.adrianss31.apphub.AppUiItem
import io.github.adrianss31.apphub.MainUiState
import io.github.adrianss31.apphub.formatBytes
import io.github.adrianss31.apphub.formatDateTime

@Composable
fun AppsScreen(
    state: MainUiState,
    viewModel: AppHubViewModel,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var detailsItem by remember { mutableStateOf<AppUiItem?>(null) }

    val installedCount = state.apps.count { it.isInstalled }
    val updatesCount = state.apps.count { it.updateAvailable }
    val backupReadyCount = state.apps.count { it.backupStatus.available }
    val needsPrivateToken = state.apps.any { it.entity.isPrivate } && !state.hasGithubToken

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SummaryHeaderCard(
                totalApps = state.apps.size,
                installedCount = installedCount,
                updatesCount = updatesCount,
                backupReadyCount = backupReadyCount,
                isRefreshing = state.isRefreshingAll,
                isUpdatingAll = state.isUpdatingAll,
                onRefreshAll = viewModel::refreshAllFromGitHub,
                onUpdateAll = viewModel::updateAllOutdated,
                onAddClick = { showAddDialog = true },
            )
        }

        if (needsPrivateToken) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Repo privati (Rewards Auto, Parkspot)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Inserisci un GitHub Token nelle Impostazioni per scaricarli.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        TextButton(onClick = onNavigateToSettings) {
                            Text("Configura")
                        }
                    }
                }
            }
        }

        items(state.apps, key = { it.entity.repoFullName }) { item ->
            AppCard(
                item = item,
                viewModel = viewModel,
                onInstallOrUpdate = { viewModel.installOrUpdateApp(item) },
                onOpen = { viewModel.launchApp(item.entity.packageName) },
                onShowDetails = { detailsItem = item },
            )
        }
    }

    if (showAddDialog) {
        AddOrDiscoverRepoDialog(
            state = state,
            onDismiss = { showAddDialog = false },
            onAddManual = { repo, name, pkg, isPrivate ->
                viewModel.addRepo(repo, name, pkg, isPrivate)
                showAddDialog = false
            },
            onDiscover = viewModel::discoverGitHubRepos,
        )
    }

    detailsItem?.let { item ->
        AppDetailsDialog(
            item = item,
            onDismiss = { detailsItem = null },
            onRemove = {
                viewModel.removeRepo(item.entity.repoFullName)
                detailsItem = null
            },
        )
    }
}

@Composable
private fun SummaryHeaderCard(
    totalApps: Int,
    installedCount: Int,
    updatesCount: Int,
    backupReadyCount: Int,
    isRefreshing: Boolean,
    isUpdatingAll: Boolean,
    onRefreshAll: () -> Unit,
    onUpdateAll: () -> Unit,
    onAddClick: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        ),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Le tue app su GitHub",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "$installedCount/$totalApps installate · $backupReadyCount pronte al backup",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(onClick = onAddClick, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Aggiungi")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onRefreshAll,
                    enabled = !isRefreshing && !isUpdatingAll,
                    modifier = Modifier.weight(1f),
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Controlla")
                }

                Button(
                    onClick = onUpdateAll,
                    enabled = updatesCount > 0 && !isUpdatingAll && !isRefreshing,
                    modifier = Modifier.weight(1f),
                ) {
                    if (isUpdatingAll) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(if (updatesCount > 0) "Aggiorna ($updatesCount)" else "Aggiornate")
                }
            }
        }
    }
}

@Composable
private fun AppCard(
    item: AppUiItem,
    viewModel: AppHubViewModel,
    onInstallOrUpdate: () -> Unit,
    onOpen: () -> Unit,
    onShowDetails: () -> Unit,
) {
    val app = item.entity
    val iconBitmap = remember(app.packageName, item.isInstalled) {
        if (item.isInstalled) {
            viewModel.getAppIcon(app.packageName)?.toBitmap(96, 96)?.asImageBitmap()
        } else {
            null
        }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onShowDetails)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (iconBitmap != null) {
                    Image(
                        bitmap = iconBitmap,
                        contentDescription = app.displayName,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = app.displayName.take(2).uppercase(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = app.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (app.isPrivate) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Privato",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = app.repoFullName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(onClick = onShowDetails, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = "Dettagli",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Version & status row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val installedLabel = if (item.isInstalled) {
                    "Installata v${item.installedVersionName ?: "?"}"
                } else {
                    "Non installata"
                }
                val remoteLabel = app.latestVersionName?.let { "GitHub v$it" } ?: "Release non controllata"

                Text(
                    text = "$installedLabel · $remoteLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    text = when {
                        item.updateAvailable -> "Aggiornamento"
                        item.isInstalled -> "Aggiornata"
                        else -> "Da scaricare"
                    },
                    color = when {
                        item.updateAvailable -> MaterialTheme.colorScheme.primary
                        item.isInstalled -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )

                if (item.isInstalled) {
                    StatusPill(
                        text = if (item.backupStatus.available) {
                            "Backup ${formatBytes(item.backupStatus.estimatedBytes)}"
                        } else {
                            "Backup N/D"
                        },
                        color = if (item.backupStatus.available) {
                            Color(0xFF059669)
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        },
                    )
                }

                if (!app.lastCheckError.isNullOrBlank()) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = app.lastCheckError,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            if (item.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = item.busyMessage ?: "Operazione in corso...",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (item.isInstalled) {
                        OutlinedButton(
                            onClick = onOpen,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 8.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Apri")
                        }
                    }

                    val primaryLabel = when {
                        !item.isInstalled -> "Installa"
                        item.updateAvailable -> "Aggiorna"
                        else -> "Reinstalla"
                    }
                    val useTonal = item.isInstalled && !item.updateAvailable
                    if (useTonal) {
                        FilledTonalButton(
                            onClick = onInstallOrUpdate,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(primaryLabel)
                        }
                    } else {
                        Button(
                            onClick = onInstallOrUpdate,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(primaryLabel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun AddOrDiscoverRepoDialog(
    state: MainUiState,
    onDismiss: () -> Unit,
    onAddManual: (repo: String, name: String, pkg: String, isPrivate: Boolean) -> Unit,
    onDiscover: () -> Unit,
) {
    var repo by remember { mutableStateOf("${state.githubUsername}/") }
    var displayName by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("") }
    var isPrivate by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Aggiungi app da GitHub") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDiscover,
                    enabled = !state.isDiscovering,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (state.isDiscovering) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Scopri repo con APK di ${state.githubUsername}")
                }

                if (state.discoveredRepos.isNotEmpty()) {
                    Text(
                        text = "Trovati (${state.discoveredRepos.size}) — tocca per compilare:",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    state.discoveredRepos.forEach { d ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    repo = d.repoFullName
                                    displayName = d.displayName
                                    isPrivate = d.isPrivate
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(d.repoFullName, style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "${d.latestTag} · ${d.assetName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                }

                OutlinedTextField(
                    value = repo,
                    onValueChange = { repo = it },
                    label = { Text("Repository (owner/repo)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Nome visualizzato") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it },
                    label = { Text("Package Android (es. it.mia.app)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { isPrivate = !isPrivate },
                ) {
                    Checkbox(checked = isPrivate, onCheckedChange = { isPrivate = it })
                    Text("Repository privato (richiede GitHub Token)")
                }
            }
        },
        confirmButton = {
            Button(onClick = { onAddManual(repo, displayName, packageName, isPrivate) }) {
                Text("Salva")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla")
            }
        },
    )
}

@Composable
private fun AppDetailsDialog(
    item: AppUiItem,
    onDismiss: () -> Unit,
    onRemove: () -> Unit,
) {
    val app = item.entity
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(app.displayName) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Package: ${app.packageName}", style = MaterialTheme.typography.bodySmall)
                Text("Repository: ${app.repoFullName}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "Ultimo backup: ${formatDateTime(app.lastBackupAt)}" +
                        if (app.lastBackupBytes > 0) " (${formatBytes(app.lastBackupBytes)})" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!app.lastCheckError.isNullOrBlank()) {
                    Text(
                        "Errore controllo GitHub: ${app.lastCheckError}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (!app.latestReleaseNotes.isNullOrBlank()) {
                    HorizontalDivider()
                    Text("Note release ${app.latestTag.orEmpty()}", style = MaterialTheme.typography.labelLarge)
                    Text(app.latestReleaseNotes, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Chiudi") }
        },
        dismissButton = {
            TextButton(onClick = onRemove) {
                Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Rimuovi")
            }
        },
    )
}
