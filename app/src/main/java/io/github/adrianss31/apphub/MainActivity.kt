package io.github.adrianss31.apphub

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.adrianss31.apphub.installer.ApkInstaller
import io.github.adrianss31.apphub.ui.AppsScreen
import io.github.adrianss31.apphub.ui.BackupScreen
import io.github.adrianss31.apphub.ui.RestoreScreen
import io.github.adrianss31.apphub.ui.SettingsScreen
import io.github.adrianss31.apphub.ui.theme.AppHubTheme

class MainActivity : ComponentActivity() {

    private val viewModel: AppHubViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppHubTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()

                LaunchedEffect(Unit) {
                    ApkInstaller.userActionIntents.collect { confirmIntent ->
                        runCatching { startActivity(confirmIntent) }
                    }
                }

                AppHubRoot(state = state, viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshLocalStatus()
    }
}

private enum class HubTab(val label: String, val icon: ImageVector) {
    APPS("App", Icons.Rounded.Apps),
    BACKUP("Backup", Icons.Rounded.Backup),
    RESTORE("Ripristino", Icons.Rounded.Restore),
    SETTINGS("Impostazioni", Icons.Rounded.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppHubRoot(
    state: MainUiState,
    viewModel: AppHubViewModel,
) {
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = when (HubTab.entries[selectedTabIndex]) {
                            HubTab.APPS -> "AppHub"
                            HubTab.BACKUP -> "Backup Dati"
                            HubTab.RESTORE -> "Ripristino Telefono"
                            HubTab.SETTINGS -> "Impostazioni"
                        },
                        fontWeight = FontWeight.Bold,
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                HubTab.entries.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        when (HubTab.entries[selectedTabIndex]) {
            HubTab.APPS -> AppsScreen(
                state = state,
                viewModel = viewModel,
                onNavigateToSettings = { selectedTabIndex = HubTab.SETTINGS.ordinal },
                modifier = Modifier.padding(innerPadding),
            )
            HubTab.BACKUP -> BackupScreen(
                state = state,
                viewModel = viewModel,
                modifier = Modifier.padding(innerPadding),
            )
            HubTab.RESTORE -> RestoreScreen(
                state = state,
                viewModel = viewModel,
                modifier = Modifier.padding(innerPadding),
            )
            HubTab.SETTINGS -> SettingsScreen(
                state = state,
                viewModel = viewModel,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }
}
