package io.github.adrianss31.apphub.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.adrianss31.apphub.AppHubViewModel
import io.github.adrianss31.apphub.MainUiState
import io.github.adrianss31.apphub.formatBytes
import io.github.adrianss31.apphub.formatDateTime

@Composable
fun RestoreScreen(
    state: MainUiState,
    viewModel: AppHubViewModel,
    modifier: Modifier = Modifier,
) {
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
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                ),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Ripristino rapido su nuovo telefono",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Seleziona il file .apphub (da Drive o memoria locale): AppHub scaricherà gli APK mancanti da GitHub e inietterà i dati automaticamente.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (state.isInspectingArchive) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text("Decifratura archivio in corso...", style = MaterialTheme.typography.labelMedium)
                    } else {
                        Button(
                            onClick = { openArchiveLauncher.launch(arrayOf("*/*")) },
                            enabled = !state.restoreInProgress,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (state.loadedArchive == null) "Seleziona file .apphub" else "Scegli un altro archivio")
                        }
                    }
                }
            }
        }

        val archive = state.loadedArchive
        if (archive != null) {
            item {
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(archive.fileName, fontWeight = FontWeight.Bold)
                                Text(
                                    "${archive.manifest.deviceModel} · ${formatDateTime(archive.manifest.createdAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = viewModel::clearLoadedArchive,
                                enabled = !state.restoreInProgress,
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Chiudi archivio")
                            }
                        }

                        if (state.restoreInProgress) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = state.restoreProgressText ?: "Ripristino in corso...",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { viewModel.runMigrationRestore(installMissingOrOutdated = true) },
                                    enabled = archive.selectedPackages.isNotEmpty(),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.DownloadDone, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Installa e Ripristina")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.runMigrationRestore(installMissingOrOutdated = false) },
                                    enabled = archive.selectedPackages.isNotEmpty(),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Solo Dati")
                                }
                            }
                        }
                    }
                }
            }

            items(archive.manifest.apps, key = { it.packageName }) { entry ->
                val checked = entry.packageName in archive.selectedPackages
                val local = installedByPkg[entry.packageName]
                val statusLabel = when {
                    local == null || !local.isInstalled -> "Da scaricare e installare"
                    !local.backupStatus.available -> "Da aggiornare per il restore"
                    else -> "Già installata · pronto"
                }

                Card(
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !state.restoreInProgress) {
                            viewModel.toggleArchiveAppSelection(entry.packageName)
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            enabled = !state.restoreInProgress,
                            onCheckedChange = { viewModel.toggleArchiveAppSelection(entry.packageName) },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${entry.displayName} (v${entry.versionName.ifBlank { "?" }})",
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                "$statusLabel · ${formatBytes(entry.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        if (state.restoreLogs.isNotEmpty()) {
            item {
                Text(
                    text = "Risultato ripristino",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            items(state.restoreLogs) { log ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (log.isError) {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (log.isError) Icons.Rounded.Error else Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = if (log.isError) MaterialTheme.colorScheme.error else Color(0xFF059669),
                            modifier = Modifier.size(20.dp),
                        )
                        Column {
                            Text(log.displayName, fontWeight = FontWeight.SemiBold)
                            Text(log.status, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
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
