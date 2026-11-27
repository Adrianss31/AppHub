package io.github.adrianss31.apphub.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import io.github.adrianss31.apphub.ui.theme.HubTheme
import io.github.adrianss31.apphub.ui.theme.HubType

private enum class AppFilter(val label: String) {
    ALL("Tutte"),
    UPDATES("Aggiornamenti"),
    MISSING("Non installate"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(
    state: MainUiState,
    viewModel: AppHubViewModel,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HubTheme.colors
    var filter by remember { mutableStateOf(AppFilter.ALL) }
    var showAddDialog by remember { mutableStateOf(false) }
    var detailsItem by remember { mutableStateOf<AppUiItem?>(null) }

    val updatesCount = state.apps.count { it.updateAvailable }
    val needsPrivateToken = state.apps.any { it.entity.isPrivate } && !state.hasGithubToken

    val visibleApps = remember(state.apps, filter) {
        when (filter) {
            AppFilter.ALL -> state.apps
            AppFilter.UPDATES -> state.apps.filter { it.updateAvailable }
            AppFilter.MISSING -> state.apps.filter { !it.isInstalled }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.paper),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            // Flat editorial action strip
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EditorialActionChip(
                        label = if (state.isRefreshingAll) "Controllo..." else "Controlla",
                        icon = Icons.Rounded.Refresh,
                        enabled = !state.isRefreshingAll && !state.isUpdatingAll,
                        isPrimary = false,
                        onClick = viewModel::refreshAllFromGitHub,
                        modifier = Modifier.weight(1f),
                    )
                    EditorialActionChip(
                        label = if (updatesCount > 0) "Aggiorna ($updatesCount)" else "Aggiornate",
                        icon = Icons.Rounded.SystemUpdate,
                        enabled = updatesCount > 0 && !state.isUpdatingAll && !state.isRefreshingAll,
                        isPrimary = updatesCount > 0,
                        onClick = viewModel::updateAllOutdated,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .height(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, colors.line, RoundedCornerShape(10.dp))
                            .background(colors.paper)
                            .clickable { showAddDialog = true }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Aggiungi repo",
                            tint = colors.ink,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Filter bar
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppFilter.entries.forEach { entry ->
                        val active = entry == filter
                        val suffix = when (entry) {
                            AppFilter.ALL -> " (${state.apps.size})"
                            AppFilter.UPDATES -> if (updatesCount > 0) " ($updatesCount)" else ""
                            AppFilter.MISSING -> {
                                val missing = state.apps.count { !it.isInstalled }
                                if (missing > 0) " ($missing)" else ""
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) colors.ink else Color.Transparent)
                                .border(
                                    1.dp,
                                    if (active) colors.ink else colors.line,
                                    RoundedCornerShape(8.dp),
                                )
                                .clickable { filter = entry }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = entry.label + suffix,
                                style = HubType.caption.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (active) colors.paper else colors.muted,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = colors.line)
        }

        if (needsPrivateToken) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.warningSoft)
                        .clickable(onClick = onNavigateToSettings)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = colors.warning,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Rewards Auto e Parkspot sono privati: aggiungi un GitHub Token",
                        style = HubType.caption,
                        color = colors.ink,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "Configura →",
                        style = HubType.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.warning,
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }
        }

        if (visibleApps.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Nessuna app in questo filtro",
                        style = HubType.rowTitle,
                        color = colors.ink,
                    )
                    Text(
                        text = "Tocca Tutte per vedere l'elenco completo.",
                        style = HubType.caption,
                        color = colors.muted,
                    )
                }
            }
        } else {
            items(visibleApps, key = { it.entity.repoFullName }) { item ->
                EditorialAppRow(
                    item = item,
                    viewModel = viewModel,
                    onClick = { detailsItem = item },
                    onPrimaryAction = {
                        if (item.isInstalled && !item.updateAvailable) {
                            viewModel.launchApp(item.entity.packageName)
                        } else {
                            viewModel.installOrUpdateApp(item)
                        }
                    },
                )
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }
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
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { detailsItem = null },
            sheetState = sheetState,
            containerColor = colors.paper,
            contentColor = colors.ink,
        ) {
            AppDetailSheetContent(
                item = item,
                onOpen = {
                    detailsItem = null
                    viewModel.launchApp(item.entity.packageName)
                },
                onInstallOrUpdate = {
                    detailsItem = null
                    viewModel.installOrUpdateApp(item)
                },
                onRemove = {
                    viewModel.removeRepo(item.entity.repoFullName)
                    detailsItem = null
                },
            )
        }
    }
}

@Composable
private fun EditorialActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    isPrimary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HubTheme.colors
    val bg = when {
        isPrimary && enabled -> colors.accent
        isPrimary -> colors.surfaceHigh
        else -> colors.paper
    }
    val fg = when {
        isPrimary && enabled -> colors.onAccent
        !enabled -> colors.muted
        else -> colors.ink
    }
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .then(if (!isPrimary) Modifier.border(1.dp, colors.line, RoundedCornerShape(10.dp)) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = HubType.label,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EditorialAppRow(
    item: AppUiItem,
    viewModel: AppHubViewModel,
    onClick: () -> Unit,
    onPrimaryAction: () -> Unit,
) {
    val colors = HubTheme.colors
    val app = item.entity
    val iconBitmap = remember(app.packageName, item.isInstalled) {
        if (item.isInstalled) {
            viewModel.getAppIcon(app.packageName)?.toBitmap(88, 88)?.asImageBitmap()
        } else {
            null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = app.displayName,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surface)
                        .border(1.dp, colors.line, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = app.displayName.take(2).uppercase(),
                        style = HubType.monoMedium,
                        color = colors.ink2,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = app.displayName,
                        style = HubType.rowTitle,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (app.isPrivate) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Privato",
                            tint = colors.muted,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                    if (!app.lastCheckError.isNullOrBlank()) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = app.lastCheckError,
                            tint = colors.danger,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                val versionText = when {
                    !item.isInstalled -> app.latestVersionName?.let { "GitHub v$it · non installata" } ?: "Non installata"
                    item.updateAvailable -> "v${item.installedVersionName ?: "?"} → v${app.latestVersionName ?: "?"}"
                    else -> "v${item.installedVersionName ?: "?"}"
                }
                val backupText = when {
                    !item.isInstalled -> ""
                    item.backupStatus.available -> " · ${formatBytes(item.backupStatus.estimatedBytes)}"
                    else -> " · backup N/D"
                }

                Text(
                    text = versionText + backupText,
                    style = HubType.mono,
                    color = when {
                        item.updateAvailable -> colors.warning
                        !item.isInstalled -> colors.muted
                        else -> colors.muted
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (item.isBusy) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = colors.accent,
                    )
                    Text(
                        text = item.busyMessage ?: "...",
                        style = HubType.mono,
                        color = colors.accent,
                        maxLines = 1,
                    )
                }
            } else {
                val actionLabel = when {
                    !item.isInstalled -> "Installa"
                    item.updateAvailable -> "Aggiorna"
                    else -> "Apri"
                }
                val highlighted = !item.isInstalled || item.updateAvailable
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (highlighted) colors.accent else colors.surface)
                        .then(if (!highlighted) Modifier.border(1.dp, colors.line, RoundedCornerShape(8.dp)) else Modifier)
                        .clickable(onClick = onPrimaryAction)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = actionLabel,
                        style = HubType.label,
                        color = if (highlighted) colors.onAccent else colors.ink,
                    )
                }
            }
        }

        if (item.isBusy) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = colors.accent,
                trackColor = colors.surfaceHigh,
            )
        }
    }
}

@Composable
private fun AppDetailSheetContent(
    item: AppUiItem,
    onOpen: () -> Unit,
    onInstallOrUpdate: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = HubTheme.colors
    val app = item.entity
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = app.displayName, style = HubType.screenTitle, color = colors.ink)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surface)
                .border(1.dp, colors.line, RoundedCornerShape(12.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DetailLine("Repository", app.repoFullName)
            DetailLine("Package", app.packageName)
            DetailLine("Installata", item.installedVersionName?.let { "v$it" } ?: "No")
            DetailLine("GitHub", app.latestVersionName?.let { "v$it" } ?: "Non controllata")
            DetailLine(
                "Dati locali",
                if (item.backupStatus.available) formatBytes(item.backupStatus.estimatedBytes) else "Non disponibile",
            )
            DetailLine(
                "Ultimo backup",
                formatDateTime(app.lastBackupAt) +
                    if (app.lastBackupBytes > 0) " (${formatBytes(app.lastBackupBytes)})" else "",
            )
        }

        if (!app.lastCheckError.isNullOrBlank()) {
            Text(
                text = "Errore GitHub: ${app.lastCheckError}",
                style = HubType.caption,
                color = colors.danger,
            )
        }

        if (!app.latestReleaseNotes.isNullOrBlank()) {
            Text(
                text = "Note release ${app.latestTag.orEmpty()}",
                style = HubType.sectionTitle,
                color = colors.ink,
            )
            Text(
                text = app.latestReleaseNotes,
                style = HubType.body,
                color = colors.ink2,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (item.isInstalled) {
                OutlinedButton(onClick = onOpen, modifier = Modifier.weight(1f)) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Apri")
                }
            }
            Button(
                onClick = onInstallOrUpdate,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (item.isInstalled) "Aggiorna / Reinstalla" else "Installa")
            }
        }

        TextButton(onClick = onRemove, modifier = Modifier.align(Alignment.End)) {
            Icon(Icons.Rounded.Delete, contentDescription = null, tint = colors.danger, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Rimuovi da AppHub", color = colors.danger)
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    val colors = HubTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = HubType.caption, color = colors.muted)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = HubType.mono,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
    val colors = HubTheme.colors
    var repo by remember { mutableStateOf("${state.githubUsername}/") }
    var displayName by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("") }
    var isPrivate by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.paper,
        title = { Text("Aggiungi app da GitHub", style = HubType.sectionTitle) },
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
                        style = HubType.caption,
                        color = colors.muted,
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
                            color = colors.surface,
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(d.repoFullName, style = HubType.label, color = colors.ink)
                                Text(
                                    "${d.latestTag} · ${d.assetName}",
                                    style = HubType.mono,
                                    color = colors.muted,
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = colors.line)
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
                    Text("Repository privato (richiede GitHub Token)", style = HubType.body)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAddManual(repo, displayName, packageName, isPrivate) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
            ) {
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
