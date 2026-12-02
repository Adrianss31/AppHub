package io.github.adrianss31.apphub

import android.app.Application
import io.github.adrianss31.apphub.backup.AutoBackupWorker
import io.github.adrianss31.apphub.data.AppHubDatabase
import io.github.adrianss31.apphub.data.DefaultCatalog
import io.github.adrianss31.apphub.data.SecurePrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppHubApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        val db = AppHubDatabase.get(this)
        val prefs = SecurePrefs(this)
        appScope.launch {
            db.trackedAppDao().insertIgnore(DefaultCatalog.seedApps())
        }
        if (prefs.autoBackupEnabled && prefs.autoBackupTreeUri != null && !prefs.savedPassphrase.isNullOrEmpty()) {
            AutoBackupWorker.schedule(
                context = this,
                enabled = true,
                intervalHours = prefs.autoBackupIntervalHours,
                hour = prefs.autoBackupHour,
                minute = prefs.autoBackupMinute,
                requiresCharging = prefs.autoBackupRequiresCharging,
                replaceExisting = false,
            )
        }
    }
}
