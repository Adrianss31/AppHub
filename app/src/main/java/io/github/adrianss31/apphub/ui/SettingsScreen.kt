package io.github.adrianss31.apphub.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.adrianss31.apphub.AppHubViewModel
import io.github.adrianss31.apphub.BuildConfig
import io.github.adrianss31.apphub.MainUiState
import io.github.adrianss31.apphub.sdk.AppHubBackupProtocol

@Composable
fun SettingsScreen(
    state: MainUiState,
    viewModel: AppHubViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var username by remember(state.githubUsername) { mutableStateOf(state.githubUsername) }
    var tokenInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Account GitHub e Repo Privati", fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "Rewards Auto e Parkspot sono repository privati: per scaricare gli APK serve un Personal Access Token (scope: repo).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username GitHub") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = {
                            Text(if (state.hasGithubToken) "Token già salvato (inserisci per sostituire)" else "GitHub Personal Access Token")
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    state.tokenCheckResult?.let { res ->
                        Text(
                            text = res,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                viewModel.saveGithubConfig(
                                    username = username,
                                    newToken = tokenInput.takeIf { it.isNotBlank() },
                                )
                                tokenInput = ""
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Salva")
                        }
                        OutlinedButton(
                            onClick = { viewModel.testGithubToken(tokenInput) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Testa token")
                        }
                    }
                    if (state.hasGithubToken) {
                        TextButton(onClick = viewModel::clearGithubToken) {
                            Text("Rimuovi token salvato")
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = if (state.canInstallPackages) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (state.canInstallPackages) Color(0xFF059669) else MaterialTheme.colorScheme.tertiary,
                        )
                        Text("Permesso installazione APK", fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = if (state.canInstallPackages) {
                            "Abilitato: AppHub può installare e aggiornare le tue app."
                        } else {
                            "Non abilitato: concedi ad AppHub il permesso di installare app sconosciute."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${context.packageName}"),
                            )
                            context.startActivity(intent)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Apri impostazioni sistema")
                    }
                }
            }
        }

        if (state.hasSavedPassphrase) {
            item {
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Password backup salvata", fontWeight = FontWeight.Bold)
                        Text(
                            text = "Una password è salvata cifrata nel Keystore per i backup rapidi e automatici.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = viewModel::clearSavedPassphrase,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Dimentica password salvata")
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("AppHub v${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "Impronta SHA-256 autorizzata dalle tue app:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = AppHubBackupProtocol.APPHUB_RELEASE_CERT_SHA256,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                    )
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(AppHubBackupProtocol.APPHUB_RELEASE_CERT_SHA256))
                            viewModel.showMessage("SHA-256 copiato")
                        },
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copia impronta")
                    }
                }
            }
        }
    }
}
