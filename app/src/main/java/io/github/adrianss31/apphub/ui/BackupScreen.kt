package io.github.adrianss31.apphub.ui

import android.app.TimePickerDialog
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
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.adrianss31.apphub.AppHubViewModel
import io.github.adrianss31.apphub.MainUiState
import io.github.adrianss31.apphub.formatBytes
import io.github.adrianss31.apphub.formatDateTime
import java.util.Locale

@Composable
fun BackupScreen(
    state: MainUiState,
    viewModel: AppHubViewModel,
    modifier: Modifier = Modifier,
) {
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

    LaunchedEffect(Unit) {
        viewModel.refreshLocalStatus()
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
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                ),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Backup completo cifrato (.apphub)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Esporta database, preferenze e lista repository in un unico archivio AES-256 salvabile in locale o su Google Drive.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (state.backupInProgress) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = state.backupProgressText ?: "Creazione backup...",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Button(
                            onClick = {
                                pendingPassphrase = viewModel.savedPassphraseOrNull().orEmpty()
                                showPasswordDialog = true
                            },
                            enabled = selectedPackages.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Crea backup (${selectedPackages.size} app)")
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "App incluse (${backupReadyApps.size} compatibili)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (backupReadyApps.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Text(
                        text = "Nessuna app compatibile rilevata. Aggiorna le tue app dalla scheda App per attivare il protocollo backup.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        } else {
            items(backupReadyApps, key = { it.entity.packageName }) { item ->
                val pkg = item.entity.packageName
                val checked = pkg in selectedPackages
                Card(
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            selectedPackages = if (checked) selectedPackages - pkg else selectedPackages + pkg
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { on ->
                                selectedPackages = if (on) selectedPackages + pkg else selectedPackages - pkg
                            },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.entity.displayName, fontWeight = FontWeight.Medium)
                            Text(
                                "${formatBytes(item.backupStatus.estimatedBytes)} · Ultimo: ${formatDateTime(item.entity.lastBackupAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text("Backup automatico periodico", fontWeight = FontWeight.SemiBold)
                                Text(
                                    state.autoBackupFolderName?.let { "Cartella: $it" } ?: "Nessuna cartella scelta",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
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

                    val context = LocalContext.current
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { pickAutoFolderLauncher.launch(null) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Cartella")
                        }
                        OutlinedButton(
                            onClick = viewModel::runAutoBackupNow,
                            enabled = state.autoBackupFolderName != null && state.hasSavedPassphrase,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Esegui ora")
                        }
                    }

                    Text("Frequenza", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(24 to "Ogni giorno", 72 to "Ogni 3 gg", 168 to "Settimanale").forEach { (hours, label) ->
                            FilterChip(
                                selected = state.autoBackupIntervalHours == hours,
                                onClick = { viewModel.setAutoBackupSchedule(intervalHours = hours) },
                                label = { Text(label) },
                            )
                        }
                    }

                    Text("Copie automatiche da conservare", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 3, 5).forEach { count ->
                            FilterChip(
                                selected = state.autoBackupKeepCount == count,
                                onClick = { viewModel.setAutoBackupSchedule(keepCount = count) },
                                label = { Text(if (count == 1) "1 copia" else "$count copie") },
                            )
                        }
                    }

                    HorizontalDivider()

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
                            Text("Orario preferito: $formattedTime", fontWeight = FontWeight.Medium)
                            Text(
                                text = "Android esegue il backup nella prima finestra utile dopo quest'ora.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            Text("Solo sotto carica", fontWeight = FontWeight.Medium)
                            Text(
                                text = "Consigliato per backup con video e audiolibri.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.autoBackupRequiresCharging,
                            onCheckedChange = { req -> viewModel.setAutoBackupSchedule(requiresCharging = req) },
                        )
                    }
                }
            }
        }

        if (state.backupRecords.isNotEmpty()) {
            item {
                Text(
                    text = "Cronologia backup",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            items(state.backupRecords, key = { it.id }) { rec ->
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(rec.fileName, fontWeight = FontWeight.Medium)
                        Text(
                            "${formatDateTime(rec.createdAt)} · ${rec.appCount} app · ${formatBytes(rec.totalBytes)}" +
                                if (rec.isAuto) " · Automatico" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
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
    var pass by remember { mutableStateOf(initialValue) }
    var visible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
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
                        Text("Ricorda password cifrata su questo telefono", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(pass) },
                enabled = pass.isNotBlank(),
            ) {
                Text("Continua")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla") }
        },
    )
}
