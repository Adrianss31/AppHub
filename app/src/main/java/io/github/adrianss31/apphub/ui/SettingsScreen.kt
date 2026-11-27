package io.github.adrianss31.apphub.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.adrianss31.apphub.AppHubViewModel
import io.github.adrianss31.apphub.BuildConfig
import io.github.adrianss31.apphub.MainUiState
import io.github.adrianss31.apphub.sdk.AppHubBackupProtocol
import io.github.adrianss31.apphub.ui.theme.HubTheme
import io.github.adrianss31.apphub.ui.theme.HubType

@Composable
fun SettingsScreen(
    state: MainUiState,
    viewModel: AppHubViewModel,
    modifier: Modifier = Modifier,
) {
    val colors = HubTheme.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var username by remember(state.githubUsername) { mutableStateOf(state.githubUsername) }
    var tokenInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.paper),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Account GitHub e repository privati", style = HubType.sectionTitle, color = colors.ink)
                Text(
                    text = "Rewards Auto e Parkspot sono privati: per scaricarli serve un Personal Access Token (Contents: Read-only).",
                    style = HubType.body,
                    color = colors.muted,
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
                    Text(text = res, style = HubType.mono, color = colors.accent)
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
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Salva")
                    }
                    OutlinedButton(
                        onClick = { viewModel.testGithubToken(tokenInput) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Testa token")
                    }
                }
                if (state.hasGithubToken) {
                    TextButton(onClick = viewModel::clearGithubToken) {
                        Text("Rimuovi token salvato", color = colors.danger)
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = colors.line)
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (state.canInstallPackages) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = if (state.canInstallPackages) colors.accent else colors.warning,
                        modifier = Modifier.size(18.dp),
                    )
                    Text("Permesso installazione APK", style = HubType.sectionTitle, color = colors.ink)
                }
                Text(
                    text = if (state.canInstallPackages) {
                        "Abilitato: AppHub può installare e aggiornare le tue app."
                    } else {
                        "Non abilitato: concedi ad AppHub il permesso di installare app sconosciute."
                    },
                    style = HubType.body,
                    color = colors.muted,
                )
                OutlinedButton(
                    onClick = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${context.packageName}"),
                        )
                        context.startActivity(intent)
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Apri impostazioni sistema")
                }
            }
            HorizontalDivider(thickness = 1.dp, color = colors.line)
        }

        if (state.hasSavedPassphrase) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Password backup salvata", style = HubType.sectionTitle, color = colors.ink)
                    Text(
                        text = "Salvata cifrata nel Keystore Android per i backup rapidi e automatici.",
                        style = HubType.body,
                        color = colors.muted,
                    )
                    OutlinedButton(
                        onClick = viewModel::clearSavedPassphrase,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Dimentica password salvata", color = colors.danger)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("AppHub v${BuildConfig.VERSION_NAME}", style = HubType.sectionTitle, color = colors.ink)
                Text(
                    text = "Impronta certificato SHA-256 autorizzata:",
                    style = HubType.caption,
                    color = colors.muted,
                )
                Text(
                    text = AppHubBackupProtocol.APPHUB_RELEASE_CERT_SHA256,
                    style = HubType.mono,
                    color = colors.ink2,
                )
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(AppHubBackupProtocol.APPHUB_RELEASE_CERT_SHA256))
                        viewModel.showMessage("SHA-256 copiato")
                    },
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copia impronta")
                }
            }
        }
    }
}
