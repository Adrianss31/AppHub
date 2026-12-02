package io.github.adrianss31.apphub.ui

import android.app.Activity
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.adrianss31.apphub.AppHubViewModel
import io.github.adrianss31.apphub.MainUiState
import io.github.adrianss31.apphub.formatBytes
import io.github.adrianss31.apphub.formatDateTime
import io.github.adrianss31.apphub.ui.theme.HubTheme
import io.github.adrianss31.apphub.ui.theme.HubType
import java.util.Locale

@Composable
fun VaultScreen(
    state: MainUiState,
    viewModel: AppHubViewModel,
    modifier: Modifier = Modifier,
) {
    val colors = HubTheme.colors
    var segment by rememberSaveable { mutableIntStateOf(0) } // 0 = Backup, 1 = Ripristina

    LaunchedEffect(Unit) {
        viewModel.refreshLocalStatus()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.paper),
    ) {
        // Editorial 2-segment switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Backup", "Ripristina").forEachIndexed { idx, label ->
                val active = segment == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (active) colors.ink else colors.paper)
                        .border(1.dp, if (active) colors.ink else colors.line, RoundedCornerShape(9.dp))
                        .clickable { segment = idx },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = HubType.label,
                        color = if (active) colors.paper else colors.muted,
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.line)

        // Live progress banner (visible for both manual and background auto-backup)
        if (state.backupInProgress || state.autoBackupRunning) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.accentSoft)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (state.backupInProgress) {
                            state.backupProgressText ?: "Creazione archivio .apphub..."
                        } else {
                            state.autoBackupProgressText ?: "Backup automatico in corso..."
                        },
                        style = HubType.monoMedium,
                        color = colors.ink,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.autoBackupRunning && !state.backupInProgress) {
                        Text(
                            text = "Annulla",
                            style = HubType.label,
                            color = colors.danger,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { viewModel.cancelAutoBackup() }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = colors.accent,
                    trackColor = colors.surfaceHigh,
                )
            }
            HorizontalDivider(thickness = 1.dp, color = colors.line)
        }

        state.autoBackupError?.let { errorText ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.dangerSoft)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Error,
                    contentDescription = null,
                    tint = colors.danger,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = errorText,
                    style = HubType.body,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { viewModel.dismissAutoBackupError() },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Chiudi",
                        tint = colors.muted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = colors.line)
        }

        if (segment == 0) {
            BackupSegment(state = state, viewModel = viewModel)
        } else {
            RestoreSegment(state = state, viewModel = viewModel)
        }
    }
}

@Composable
private fun BackupSegment(
    state: MainUiState,
    viewModel: AppHubViewModel,
) {
    val colors = HubTheme.colors
    val context = LocalContext.current
    val backupReadyApps = remember(state.apps) {
        state.apps.filter { it.isInstalled && it.backupStatus.available }
    }
    var selectedPackages by remember(backupReadyApps) {
        mutableStateOf(backupReadyApps.map { it.entity.packageName }.toSet())
    }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var pendingPassphrase by remember { mutableStateOf(viewModel.savedPassphraseOrNull().orEmpty()) }
    var rememberPassphrase by remember { mutableStateOf(true) }
    var showAutoPassDialog by remember { mutableStateOf(false) }

    val totalEstimatedBytes = remember(backupReadyApps, selectedPackages) {
        backupReadyApps
            .filter { it.entity.packageName in selectedPackages }
            .sumOf { it.backupStatus.estimatedBytes }
    }

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.createBackupToUri(
                destUri = uri,
                selectedPackages = selectedPackages,
                passphrase = pendingPassphrase,
                rememberPassphrase = rememberPassphrase,
            )
        }
    }

    val pickAutoFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.configureAutoBackupFolder(uri)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Archivio cifrato AES-256 (.apphub)", style = HubType.sectionTitle, color = colors.ink)
                Text(
                    text = "Include database, preferenze, video di Mithril, audiolibri di Sottovoce e chiavi IA di SwitchPulse.",
                    style = HubType.body,
                    color = colors.muted,
                )
                Button(
                    onClick = {
                        pendingPassphrase = viewModel.savedPassphraseOrNull().orEmpty()
                        showPasswordDialog = true
                    },
                    enabled = selectedPackages.isNotEmpty() && !state.backupInProgress,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Crea backup (${selectedPackages.size} app · ${formatBytes(totalEstimatedBytes)})")
                }
            }
            HorizontalDivider(thickness = 1.dp, color = colors.line)
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "App incluse (${backupReadyApps.size} pronte)",
                    style = HubType.label,
                    color = colors.ink2,
                )
                Text(
                    text = if (selectedPackages.size == backupReadyApps.size) "Deseleziona" else "Seleziona tutte",
                    style = HubType.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accent,
                    modifier = Modifier.clickable {
                        selectedPackages = if (selectedPackages.size == backupReadyApps.size) {
                            emptySet()
                        } else {
                            backupReadyApps.map { it.entity.packageName }.toSet()
                        }
                    },
                )
            }
            HorizontalDivider(thickness = 1.dp, color = colors.line)
        }

        if (backupReadyApps.isEmpty()) {
            item {
                Text(
                    text = "Nessuna app compatibile rilevata. Aggiorna le app dalla scheda App.",
                    style = HubType.body,
                    color = colors.muted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }
        } else {
            items(backupReadyApps, key = { it.entity.packageName }) { item ->
                val pkg = item.entity.packageName
                val checked = pkg in selectedPackages
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            selectedPackages = if (checked) selectedPackages - pkg else selectedPackages + pkg
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { on ->
                            selectedPackages = if (on) selectedPackages + pkg else selectedPackages - pkg
                        },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.entity.displayName, style = HubType.rowTitle, color = colors.ink)
                        Text(
                            text = "Ultimo: ${formatDateTime(item.entity.lastBackupAt)}",
                            style = HubType.caption,
                            color = colors.muted,
                        )
                    }
                    Text(
                        text = formatBytes(item.backupStatus.estimatedBytes),
                        style = HubType.monoMedium,
                        color = colors.ink2,
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }
        }

        // Auto-backup section
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Backup automatico periodico", style = HubType.sectionTitle, color = colors.ink)
                        Text(
                            text = state.autoBackupFolderName?.let { "Cartella: $it" } ?: "Nessuna cartella selezionata",
                            style = HubType.caption,
                            color = colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Switch(
                        checked = state.autoBackupEnabled,
                        onCheckedChange = { enable ->
                            if (enable && !state.hasSavedPassphrase) {
                                showAutoPassDialog = true
                            } else {
                                viewModel.setAutoBackupEnabled(enable, null)
                            }
                        },
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { pickAutoFolderLauncher.launch(null) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Cartella")
                    }
                    OutlinedButton(
                        onClick = viewModel::runAutoBackupNow,
                        enabled = state.autoBackupFolderName != null && state.hasSavedPassphrase && !state.autoBackupRunning,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Esegui ora")
                    }
                }

                Text("Frequenza", style = HubType.caption, color = colors.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(24 to "Ogni giorno", 72 to "Ogni 3 gg", 168 to "Settimanale").forEach { (hours, label) ->
                        EditorialChoiceChip(
                            label = label,
                            selected = state.autoBackupIntervalHours == hours,
                            onClick = { viewModel.setAutoBackupSchedule(intervalHours = hours) },
                        )
                    }
                }

                Text("Copie automatiche da conservare", style = HubType.caption, color = colors.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 3, 5).forEach { count ->
                        EditorialChoiceChip(
                            label = if (count == 1) "1 copia" else "$count copie",
                            selected = state.autoBackupKeepCount == count,
                            onClick = { viewModel.setAutoBackupSchedule(keepCount = count) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val formattedTime = String.format(
                            Locale.getDefault(),
                            "%02d:%02d",
                            state.autoBackupHour,
                            state.autoBackupMinute,
                        )
                        Text("Orario preferito: $formattedTime", style = HubType.label, color = colors.ink)
                        Text(
                            text = "Parte nella prima finestra utile dopo quest'ora.",
                            style = HubType.caption,
                            color = colors.muted,
                        )
                    }
                    TextButton(
                        onClick = {
                            TimePickerDialog(
                                context,
                                { _, h, m -> viewModel.setAutoBackupSchedule(hour = h, minute = m) },
                                state.autoBackupHour,
                                state.autoBackupMinute,
                                true,
                            ).show()
                        },
                    ) {
                        Text("Cambia")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Solo sotto carica", style = HubType.label, color = colors.ink)
                        Text(
                            text = "Consigliato con video e audiolibri.",
                            style = HubType.caption,
                            color = colors.muted,
                        )
                    }
                    Switch(
                        checked = state.autoBackupRequiresCharging,
                        onCheckedChange = { req -> viewModel.setAutoBackupSchedule(requiresCharging = req) },
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = colors.line)
        }

        if (state.backupRecords.isNotEmpty()) {
            item {
                Text(
                    text = "Cronologia backup",
                    style = HubType.label,
                    color = colors.ink2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                )
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }
            items(state.backupRecords, key = { it.id }) { rec ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = rec.fileName,
                            style = HubType.label,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${formatDateTime(rec.createdAt)} · ${rec.appCount} app" +
                                if (rec.isAuto) " · Auto" else "",
                            style = HubType.caption,
                            color = colors.muted,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = formatBytes(rec.totalBytes),
                        style = HubType.monoMedium,
                        color = colors.ink2,
                    )
                    Spacer(Modifier.width(4.dp))
                    IconButton(
                        onClick = {
                            viewModel.resolveBackupUriForShare(rec) { shareUri ->
                                launchBackupShareSheet(context, shareUri, rec.fileName)
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Condividi backup",
                            tint = colors.ink2,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }
        }
    }

    if (showPasswordDialog) {
        PassphrasePromptDialog(
            title = "Proteggi archivio .apphub",
            subtitle = "Serve questa password sul nuovo telefono per decifrare e ripristinare i dati.",
            initialValue = pendingPassphrase,
            showRememberOption = true,
            rememberChecked = rememberPassphrase,
            onRememberChanged = { rememberPassphrase = it },
            onDismiss = { showPasswordDialog = false },
            onConfirm = { pass ->
                pendingPassphrase = pass
                showPasswordDialog = false
                createBackupLauncher.launch(viewModel.defaultBackupFileName())
            },
        )
    }

    if (showAutoPassDialog) {
        PassphrasePromptDialog(
            title = "Password backup automatico",
            subtitle = "Verrà salvata cifrata nel Keystore Android per eseguire i backup periodici.",
            initialValue = "",
            showRememberOption = false,
            rememberChecked = true,
            onRememberChanged = {},
            onDismiss = { showAutoPassDialog = false },
            onConfirm = { pass ->
                showAutoPassDialog = false
                viewModel.setAutoBackupEnabled(true, pass)
            },
        )
    }
}

@Composable
private fun RestoreSegment(
    state: MainUiState,
    viewModel: AppHubViewModel,
) {
    val colors = HubTheme.colors
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var showPasswordPrompt by remember { mutableStateOf(false) }

    val openArchiveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            pendingUri = uri
            showPasswordPrompt = true
        }
    }

    val installedByPkg = remember(state.apps) {
        state.apps.associateBy { it.entity.packageName }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Migrazione su nuovo telefono", style = HubType.sectionTitle, color = colors.ink)
                Text(
                    text = "Apri un archivio .apphub da Drive o locale: AppHub scarica gli APK mancanti da GitHub e ripristina tutti i dati.",
                    style = HubType.body,
                    color = colors.muted,
                )

                if (state.isInspectingArchive) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.accent,
                        trackColor = colors.surfaceHigh,
                    )
                    Text("Decifratura archivio in corso...", style = HubType.mono, color = colors.muted)
                } else {
                    Button(
                        onClick = { openArchiveLauncher.launch(arrayOf("*/*")) },
                        enabled = !state.restoreInProgress,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (state.loadedArchive == null) "Seleziona file .apphub" else "Scegli un altro archivio")
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = colors.line)
        }

        val archive = state.loadedArchive
        if (archive != null) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(archive.fileName, style = HubType.rowTitle, color = colors.ink)
                            Text(
                                text = "${archive.manifest.deviceModel} · ${formatDateTime(archive.manifest.createdAt)}",
                                style = HubType.mono,
                                color = colors.muted,
                            )
                        }
                        IconButton(
                            onClick = viewModel::clearLoadedArchive,
                            enabled = !state.restoreInProgress,
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Chiudi archivio", tint = colors.muted)
                        }
                    }

                    if (state.restoreInProgress) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.accent,
                            trackColor = colors.surfaceHigh,
                        )
                        Text(
                            text = state.restoreProgressText ?: "Ripristino in corso...",
                            style = HubType.monoMedium,
                            color = colors.accent,
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { viewModel.runMigrationRestore(installMissingOrOutdated = true) },
                                enabled = archive.selectedPackages.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.DownloadDone, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Installa e Ripristina")
                            }
                            OutlinedButton(
                                onClick = { viewModel.runMigrationRestore(installMissingOrOutdated = false) },
                                enabled = archive.selectedPackages.isNotEmpty(),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Solo Dati")
                            }
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }

            items(archive.manifest.apps, key = { it.packageName }) { entry ->
                val checked = entry.packageName in archive.selectedPackages
                val local = installedByPkg[entry.packageName]
                val statusLabel = when {
                    local == null || !local.isInstalled -> "Da scaricare e installare"
                    !local.backupStatus.available -> "Da aggiornare per il restore"
                    else -> "Pronta al restore"
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !state.restoreInProgress) {
                            viewModel.toggleArchiveAppSelection(entry.packageName)
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = checked,
                        enabled = !state.restoreInProgress,
                        onCheckedChange = { viewModel.toggleArchiveAppSelection(entry.packageName) },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${entry.displayName} · v${entry.versionName.ifBlank { "?" }}",
                            style = HubType.rowTitle,
                            color = colors.ink,
                        )
                        Text(
                            text = statusLabel,
                            style = HubType.caption,
                            color = colors.muted,
                        )
                    }
                    Text(
                        text = formatBytes(entry.sizeBytes),
                        style = HubType.monoMedium,
                        color = colors.ink2,
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }
        }

        if (state.restoreLogs.isNotEmpty()) {
            item {
                Text(
                    text = "Esito ripristino",
                    style = HubType.label,
                    color = colors.ink2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                )
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }
            items(state.restoreLogs) { log ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (log.isError) Icons.Rounded.Error else Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = if (log.isError) colors.danger else colors.accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Column {
                        Text(log.displayName, style = HubType.label, color = colors.ink)
                        Text(
                            text = log.status,
                            style = HubType.caption,
                            color = if (log.isError) colors.danger else colors.muted,
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }
        }
    }

    if (showPasswordPrompt && pendingUri != null) {
        PassphrasePromptDialog(
            title = "Decifra archivio .apphub",
            subtitle = "Inserisci la password impostata durante il backup.",
            initialValue = viewModel.savedPassphraseOrNull().orEmpty(),
            showRememberOption = false,
            rememberChecked = false,
            onRememberChanged = {},
            onDismiss = { showPasswordPrompt = false },
            onConfirm = { pass ->
                showPasswordPrompt = false
                viewModel.inspectEncryptedArchive(pendingUri!!, pass)
            },
        )
    }
}

@Composable
private fun EditorialChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = HubTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.ink else colors.paper)
            .border(1.dp, if (selected) colors.ink else colors.line, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = HubType.caption.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (selected) colors.paper else colors.ink2,
        )
    }
}

@Composable
fun PassphrasePromptDialog(
    title: String,
    subtitle: String,
    initialValue: String,
    showRememberOption: Boolean,
    rememberChecked: Boolean,
    onRememberChanged: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val colors = HubTheme.colors
    var pass by remember { mutableStateOf(initialValue) }
    var visible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.paper,
        title = { Text(title, style = HubType.sectionTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, style = HubType.body, color = colors.muted)
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("Password archivio") },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = null,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (showRememberOption) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { onRememberChanged(!rememberChecked) },
                    ) {
                        Checkbox(checked = rememberChecked, onCheckedChange = onRememberChanged)
                        Text("Ricorda password cifrata su questo telefono", style = HubType.caption)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(pass) },
                enabled = pass.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
            ) {
                Text("Continua")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla") }
        },
    )
}

private fun launchBackupShareSheet(context: Context, uri: Uri, fileName: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "application/octet-stream"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, fileName)
        clipData = ClipData.newUri(context.contentResolver, fileName, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(sendIntent, "Condividi $fileName").apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(chooser) }
}
