package io.github.adrianss31.apphub

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.adrianss31.apphub.installer.ApkInstaller
import io.github.adrianss31.apphub.ui.AppsScreen
import io.github.adrianss31.apphub.ui.SettingsScreen
import io.github.adrianss31.apphub.ui.VaultScreen
import io.github.adrianss31.apphub.ui.theme.AppHubTheme
import io.github.adrianss31.apphub.ui.theme.HubTheme
import io.github.adrianss31.apphub.ui.theme.HubType

class MainActivity : ComponentActivity() {

    private val viewModel: AppHubViewModel by viewModels()

    private val requestNotificationPerm = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Best-effort for backup progress notification */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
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

private enum class HubTab(val label: String, val title: String, val icon: ImageVector) {
    APPS("App", "AppHub", Icons.Rounded.Apps),
    VAULT("Vault", "Vault", Icons.Rounded.Shield),
    SETTINGS("Impostazioni", "Impostazioni", Icons.Rounded.Tune),
}

@Composable
private fun AppHubRoot(
    state: MainUiState,
    viewModel: AppHubViewModel,
) {
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    val colors = HubTheme.colors

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    val currentTab = HubTab.entries[selectedTabIndex]

    Scaffold(
        containerColor = colors.paper,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.paper)
                    .statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = currentTab.title,
                        style = HubType.screenTitle,
                        color = colors.ink,
                    )
                    if (currentTab == HubTab.APPS) {
                        val updates = state.apps.count { it.updateAvailable }
                        val installed = state.apps.count { it.isInstalled }
                        Text(
                            text = if (updates > 0) "$installed/${state.apps.size} · $updates agg." else "$installed/${state.apps.size} installate",
                            style = HubType.mono,
                            color = if (updates > 0) colors.warning else colors.muted,
                        )
                    } else if (currentTab == HubTab.VAULT && (state.backupInProgress || state.autoBackupRunning)) {
                        Text(
                            text = "BACKUP ATTIVO",
                            style = HubType.monoMedium,
                            color = colors.accent,
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = colors.line)
            }
        },
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = colors.ink,
                    contentColor = colors.paper,
                    actionColor = colors.accent,
                )
            }
        },
        bottomBar = {
            EditorialBottomBar(
                selectedIndex = selectedTabIndex,
                hasBackupBadge = state.backupInProgress || state.autoBackupRunning,
                updatesBadge = state.apps.count { it.updateAvailable },
                onSelect = { selectedTabIndex = it },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (currentTab) {
                HubTab.APPS -> AppsScreen(
                    state = state,
                    viewModel = viewModel,
                    onNavigateToSettings = { selectedTabIndex = HubTab.SETTINGS.ordinal },
                )
                HubTab.VAULT -> VaultScreen(
                    state = state,
                    viewModel = viewModel,
                )
                HubTab.SETTINGS -> SettingsScreen(
                    state = state,
                    viewModel = viewModel,
                )
            }
        }
    }
}

@Composable
private fun EditorialBottomBar(
    selectedIndex: Int,
    hasBackupBadge: Boolean,
    updatesBadge: Int,
    onSelect: (Int) -> Unit,
) {
    val colors = HubTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.paper)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(thickness = 1.dp, color = colors.line)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HubTab.entries.forEachIndexed { index, tab ->
                val selected = index == selectedIndex
                val tint = if (selected) colors.ink else colors.muted
                val interaction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = { onSelect(index) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .width(28.dp)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(bottomStart = 2.dp, bottomEnd = 2.dp))
                                .background(colors.accent),
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = tint,
                                modifier = Modifier.size(20.dp),
                            )
                            val showDot = (tab == HubTab.APPS && updatesBadge > 0) ||
                                (tab == HubTab.VAULT && hasBackupBadge)
                            if (showDot) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(7.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(if (tab == HubTab.APPS) colors.warning else colors.accent),
                                )
                            }
                        }
                        Text(
                            text = tab.label,
                            style = HubType.caption.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = tint,
                        )
                    }
                }
            }
        }
    }
}
