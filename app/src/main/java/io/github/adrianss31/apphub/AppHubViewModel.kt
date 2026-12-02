package io.github.adrianss31.apphub

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.adrianss31.apphub.backup.AutoBackupWorker
import io.github.adrianss31.apphub.backup.BackupArchiveCodec
import io.github.adrianss31.apphub.backup.BackupArchiveManifest
import io.github.adrianss31.apphub.backup.BackupBridgeClient
import io.github.adrianss31.apphub.backup.BackupProviderStatus
import io.github.adrianss31.apphub.backup.StreamingAppSource
import io.github.adrianss31.apphub.backup.TrackedRepoRecord
import io.github.adrianss31.apphub.data.AppHubDatabase
import io.github.adrianss31.apphub.data.BackupRecordEntity
import io.github.adrianss31.apphub.data.DefaultCatalog
import io.github.adrianss31.apphub.data.SecurePrefs
import io.github.adrianss31.apphub.data.TrackedAppEntity
import io.github.adrianss31.apphub.github.DiscoveredRepo
import io.github.adrianss31.apphub.github.GitHubClient
import io.github.adrianss31.apphub.github.VersionComparator
import io.github.adrianss31.apphub.installer.ApkInstaller
import io.github.adrianss31.apphub.installer.InstallResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AppUiItem(
    val entity: TrackedAppEntity,
    val isInstalled: Boolean,
    val installedVersionName: String?,
    val installedVersionCode: Long?,
    val updateAvailable: Boolean,
    val backupStatus: BackupProviderStatus,
    val isBusy: Boolean = false,
    val busyMessage: String? = null,
)

data class LoadedArchiveState(
    val uri: Uri,
    val fileName: String,
    val plainZipFile: File,
    val manifest: BackupArchiveManifest,
    val selectedPackages: Set<String>,
)

data class RestoreStepLog(
    val packageName: String,
    val displayName: String,
    val status: String,
    val isError: Boolean = false,
)

data class MainUiState(
    val apps: List<AppUiItem> = emptyList(),
    val backupRecords: List<BackupRecordEntity> = emptyList(),
    val isRefreshingAll: Boolean = false,
    val isUpdatingAll: Boolean = false,
    val isDiscovering: Boolean = false,
    val discoveredRepos: List<DiscoveredRepo> = emptyList(),
    val backupInProgress: Boolean = false,
    val backupProgressText: String? = null,
    val autoBackupRunning: Boolean = false,
    val autoBackupProgressText: String? = null,
    val autoBackupError: String? = null,
    val loadedArchive: LoadedArchiveState? = null,
    val isInspectingArchive: Boolean = false,
    val restoreInProgress: Boolean = false,
    val restoreProgressText: String? = null,
    val restoreLogs: List<RestoreStepLog> = emptyList(),
    val githubUsername: String = "Adrianss31",
    val hasGithubToken: Boolean = false,
    val tokenCheckResult: String? = null,
    val hasSavedPassphrase: Boolean = false,
    val autoBackupEnabled: Boolean = false,
    val autoBackupFolderName: String? = null,
    val autoBackupIntervalHours: Int = 24,
    val autoBackupKeepCount: Int = 2,
    val autoBackupHour: Int = 3,
    val autoBackupMinute: Int = 0,
    val autoBackupRequiresCharging: Boolean = true,
    val canInstallPackages: Boolean = false,
    val snackbarMessage: String? = null,
)

class AppHubViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx = application.applicationContext
    private val db = AppHubDatabase.get(ctx)
    private val appDao = db.trackedAppDao()
    private val backupDao = db.backupRecordDao()
    private val prefs = SecurePrefs(ctx)
    private val github = GitHubClient()
    private val bridge = BackupBridgeClient(ctx)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val busyByRepo = MutableStateFlow<Map<String, String>>(emptyMap())
    private val providerCache = MutableStateFlow<Map<String, BackupProviderStatus>>(emptyMap())
    private val iconCache = mutableMapOf<String, Drawable?>()

    init {
        loadSettingsIntoState()
        viewModelScope.launch {
            appDao.insertIgnore(DefaultCatalog.seedApps())
            refreshLocalStatus()
        }
        viewModelScope.launch {
            appDao.observeAll().collect { entities ->
                rebuildAppList(entities)
            }
        }
        viewModelScope.launch {
            backupDao.observeAll().collect { records ->
                _uiState.update { it.copy(backupRecords = records) }
            }
        }
        viewModelScope.launch {
            busyByRepo.collect {
                rebuildAppList(appDao.getAll())
            }
        }
        viewModelScope.launch {
            providerCache.collect {
                rebuildAppList(appDao.getAll())
            }
        }
        viewModelScope.launch {
            val wm = WorkManager.getInstance(ctx)
            combine(
                wm.getWorkInfosForUniqueWorkFlow(AutoBackupWorker.WORK_NAME),
                wm.getWorkInfosForUniqueWorkFlow(AutoBackupWorker.WORK_NOW_NAME),
            ) { periodic, now -> periodic to now }.collect { (periodic, now) ->
                val all = periodic + now
                val active = all.firstOrNull { it.state == WorkInfo.State.RUNNING }
                periodicBackupRunning = periodic.any { it.state == WorkInfo.State.RUNNING }
                val pendingManual = now.firstOrNull {
                    it.state == WorkInfo.State.ENQUEUED &&
                        it.tags.contains(AutoBackupWorker.TAG_MANUAL_RUN) &&
                        it.runAttemptCount == 0
                }
                val failedNow = now.firstOrNull { it.state == WorkInfo.State.FAILED }
                latestFailedAutoWorkId = failedNow?.id?.toString()
                val running = active != null
                val progressText = active?.progress?.getString(AutoBackupWorker.KEY_PROGRESS_TEXT)
                    ?: if (running) {
                        "Backup automatico in corso..."
                    } else if (pendingManual != null) {
                        "Avvio backup automatico..."
                    } else {
                        null
                    }
                val workerError = failedNow?.let { info ->
                    if (info.id.toString() == dismissedFailedAutoWorkId) {
                        null
                    } else {
                        info.outputData.getString(AutoBackupWorker.KEY_ERROR)
                            ?.takeIf { it.isNotBlank() }
                            ?: "Backup automatico non riuscito"
                    }
                }
                _uiState.update { prev ->
                    prev.copy(
                        autoBackupRunning = running || pendingManual != null,
                        autoBackupProgressText = progressText,
                        autoBackupError = if (running || pendingManual != null) null else workerError,
                    )
                }
            }
        }
    }

    @Volatile
    private var periodicBackupRunning: Boolean = false

    @Volatile
    private var latestFailedAutoWorkId: String? = null

    @Volatile
    private var dismissedFailedAutoWorkId: String? = null

    fun loadSettingsIntoState() {
        val treeUri = prefs.autoBackupTreeUri
        val folderName = treeUri?.let {
            runCatching { DocumentFile.fromTreeUri(ctx, Uri.parse(it))?.name }.getOrNull()
        }
        _uiState.update {
            it.copy(
                githubUsername = prefs.githubUsername,
                hasGithubToken = prefs.githubToken.isNotBlank(),
                hasSavedPassphrase = !prefs.savedPassphrase.isNullOrEmpty(),
                autoBackupEnabled = prefs.autoBackupEnabled,
                autoBackupFolderName = folderName ?: treeUri,
                autoBackupIntervalHours = prefs.autoBackupIntervalHours,
                autoBackupKeepCount = prefs.autoBackupKeepCount,
                autoBackupHour = prefs.autoBackupHour,
                autoBackupMinute = prefs.autoBackupMinute,
                autoBackupRequiresCharging = prefs.autoBackupRequiresCharging,
                canInstallPackages = ApkInstaller.canRequestPackageInstalls(ctx),
            )
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun showMessage(msg: String) {
        _uiState.update { it.copy(snackbarMessage = msg) }
    }

    fun getAppIcon(packageName: String): Drawable? {
        if (iconCache.containsKey(packageName)) return iconCache[packageName]
        val icon = runCatching { ctx.packageManager.getApplicationIcon(packageName) }.getOrNull()
        iconCache[packageName] = icon
        return icon
    }

    fun refreshLocalStatus() {
        viewModelScope.launch {
            val apps = appDao.getAll()
            val newStatuses = mutableMapOf<String, BackupProviderStatus>()
            coroutineScope {
                apps.map { app ->
                    async(Dispatchers.IO) {
                        val pkgInfo = getInstalledPkgInfo(app.packageName)
                        val status = if (pkgInfo != null) {
                            bridge.pingApp(app.packageName)
                        } else {
                            BackupProviderStatus(available = false)
                        }
                        app.packageName to status
                    }
                }.awaitAll().forEach { (pkg, status) ->
                    newStatuses[pkg] = status
                }
            }
            iconCache.clear()
            providerCache.value = newStatuses
            _uiState.update { it.copy(canInstallPackages = ApkInstaller.canRequestPackageInstalls(ctx)) }
            rebuildAppList(apps)
            pruneMissingBackupRecords()
        }
    }

    fun pruneMissingBackupRecords() {
        viewModelScope.launch(Dispatchers.IO) {
            val records = backupDao.getAll()
            for (rec in records) {
                if (resolveExistingBackupUri(rec) == null) {
                    backupDao.deleteById(rec.id)
                }
            }
        }
    }

    fun resolveBackupUriForShare(
        record: BackupRecordEntity,
        onReady: (Uri) -> Unit,
    ) {
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) { resolveExistingBackupUri(record) }
            if (uri != null) {
                onReady(uri)
            } else {
                withContext(Dispatchers.IO) { backupDao.deleteById(record.id) }
                showMessage("Il file ${record.fileName} non esiste più ed è stato rimosso dalla cronologia")
            }
        }
    }

    private fun resolveExistingBackupUri(record: BackupRecordEntity): Uri? {
        val parsed = runCatching { Uri.parse(record.documentUri) }.getOrNull()
        if (parsed != null) {
            val exists = runCatching {
                DocumentFile.fromSingleUri(ctx, parsed)?.exists() == true
            }.getOrDefault(false)
            if (exists) return parsed
        }
        if (record.isAuto) {
            val treeStr = prefs.autoBackupTreeUri ?: return null
            val fallback = runCatching {
                DocumentFile.fromTreeUri(ctx, Uri.parse(treeStr))
                    ?.findFile(record.fileName)
                    ?.takeIf { it.isFile && it.exists() }
                    ?.uri
            }.getOrNull()
            if (fallback != null) return fallback
        }
        return null
    }

    fun refreshAllFromGitHub() {
        if (_uiState.value.isRefreshingAll) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingAll = true) }
            val apps = appDao.getAll()
            val token = prefs.githubToken.ifBlank { null }
            val sem = Semaphore(4)
            var updatedCount = 0
            var errorCount = 0
            coroutineScope {
                apps.map { app ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val res = github.fetchLatestRelease(app.repoFullName, token, app.apkAssetPattern)
                            val now = System.currentTimeMillis()
                            res.fold(
                                onSuccess = { (rel, asset) ->
                                    updatedCount++
                                    appDao.upsert(
                                        app.copy(
                                            latestTag = rel.tagName,
                                            latestVersionName = VersionComparator.normalize(rel.tagName),
                                            latestAssetName = asset.name,
                                            latestAssetUrl = asset.url,
                                            latestBrowserDownloadUrl = asset.browserDownloadUrl,
                                            latestAssetSize = asset.size,
                                            latestReleaseNotes = rel.body,
                                            latestPublishedAt = rel.publishedAt,
                                            lastCheckedAt = now,
                                            lastCheckError = null,
                                        ),
                                    )
                                },
                                onFailure = { err ->
                                    errorCount++
                                    appDao.upsert(
                                        app.copy(
                                            lastCheckedAt = now,
                                            lastCheckError = err.message ?: "Errore",
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }.awaitAll()
            }
            refreshLocalStatus()
            _uiState.update {
                it.copy(
                    isRefreshingAll = false,
                    snackbarMessage = if (errorCount == 0) {
                        "Controllate $updatedCount app su GitHub"
                    } else {
                        "Controllate $updatedCount app ($errorCount errori)"
                    },
                )
            }
        }
    }

    fun installOrUpdateApp(item: AppUiItem) {
        if (!ApkInstaller.canRequestPackageInstalls(ctx)) {
            showMessage("Abilita prima il permesso 'Installa app sconosciute' nelle Impostazioni")
            return
        }
        viewModelScope.launch {
            val app = item.entity
            setBusy(app.repoFullName, "Controllo release...")
            val token = prefs.githubToken.ifBlank { null }
            val freshApp = if (app.latestAssetUrl.isNullOrBlank() && app.latestBrowserDownloadUrl.isNullOrBlank()) {
                val relRes = github.fetchLatestRelease(app.repoFullName, token, app.apkAssetPattern)
                relRes.getOrElse { err ->
                    clearBusy(app.repoFullName)
                    showMessage("${app.displayName}: ${err.message}")
                    return@launch
                }.let { (rel, asset) ->
                    val updated = app.copy(
                        latestTag = rel.tagName,
                        latestVersionName = VersionComparator.normalize(rel.tagName),
                        latestAssetName = asset.name,
                        latestAssetUrl = asset.url,
                        latestBrowserDownloadUrl = asset.browserDownloadUrl,
                        latestAssetSize = asset.size,
                        latestReleaseNotes = rel.body,
                        latestPublishedAt = rel.publishedAt,
                        lastCheckedAt = System.currentTimeMillis(),
                        lastCheckError = null,
                    )
                    appDao.upsert(updated)
                    updated
                }
            } else {
                app
            }

            setBusy(app.repoFullName, "Download APK...")
            val apkDir = File(ctx.cacheDir, "apks").apply { mkdirs() }
            val safeFileName = (freshApp.latestAssetName ?: "${freshApp.packageName}.apk")
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val apkFile = File(apkDir, safeFileName)
            val dlRes = github.downloadApk(
                assetApiUrl = freshApp.latestAssetUrl,
                browserUrl = freshApp.latestBrowserDownloadUrl,
                isPrivate = freshApp.isPrivate,
                token = token,
                destFile = apkFile,
            ) { read, total ->
                val pct = if (total > 0) ((read * 100) / total).toInt() else -1
                val label = if (pct >= 0) "Download $pct%" else "Download ${formatBytes(read)}"
                setBusy(app.repoFullName, label)
            }

            dlRes.onFailure { err ->
                clearBusy(app.repoFullName)
                showMessage("${app.displayName}: ${err.message}")
                return@launch
            }

            setBusy(app.repoFullName, "Installazione...")
            val installRes = ApkInstaller.installApk(ctx, apkFile)
            apkFile.delete()
            clearBusy(app.repoFullName)

            when (installRes) {
                is InstallResult.Success -> {
                    refreshLocalStatus()
                    showMessage("${app.displayName} installata/aggiornata!")
                }
                is InstallResult.Failure -> {
                    showMessage("${app.displayName}: ${installRes.message}")
                }
            }
        }
    }

    fun updateAllOutdated() {
        if (!ApkInstaller.canRequestPackageInstalls(ctx)) {
            showMessage("Abilita prima il permesso 'Installa app sconosciute' nelle Impostazioni")
            return
        }
        val targets = _uiState.value.apps.filter { it.updateAvailable }
        if (targets.isEmpty()) {
            showMessage("Tutte le app sono già aggiornate")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingAll = true) }
            val token = prefs.githubToken.ifBlank { null }
            val apkDir = File(ctx.cacheDir, "apks").apply { mkdirs() }
            val sem = Semaphore(3)

            // Download APKs in parallel
            val downloaded = coroutineScope {
                targets.map { item ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val app = item.entity
                            setBusy(app.repoFullName, "Download APK...")
                            val file = File(apkDir, "${app.packageName}.apk")
                            val res = github.downloadApk(
                                assetApiUrl = app.latestAssetUrl,
                                browserUrl = app.latestBrowserDownloadUrl,
                                isPrivate = app.isPrivate,
                                token = token,
                                destFile = file,
                            )
                            if (res.isFailure) {
                                clearBusy(app.repoFullName)
                                item to null
                            } else {
                                item to file
                            }
                        }
                    }
                }.awaitAll()
            }

            var okCount = 0
            for ((item, apkFile) in downloaded) {
                if (apkFile == null) continue
                val app = item.entity
                setBusy(app.repoFullName, "Conferma installazione...")
                val result = ApkInstaller.installApk(ctx, apkFile)
                apkFile.delete()
                clearBusy(app.repoFullName)
                if (result is InstallResult.Success) okCount++
            }
            refreshLocalStatus()
            _uiState.update {
                it.copy(
                    isUpdatingAll = false,
                    snackbarMessage = "Aggiornate $okCount/${targets.size} app",
                )
            }
        }
    }

    fun addRepo(
        repoFullName: String,
        displayName: String,
        packageName: String,
        isPrivate: Boolean,
    ) {
        viewModelScope.launch {
            val cleanRepo = repoFullName.trim()
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .trim('/')
            val cleanPkg = packageName.trim()
            if (!cleanRepo.contains('/') || cleanPkg.isBlank()) {
                showMessage("Inserisci repo (es. Adrianss31/mia-app) e package name validi")
                return@launch
            }
            val label = displayName.trim().ifEmpty { cleanRepo.substringAfter('/') }
            appDao.upsert(
                TrackedAppEntity(
                    repoFullName = cleanRepo,
                    displayName = label,
                    packageName = cleanPkg,
                    isPrivate = isPrivate,
                    sortOrder = 200,
                ),
            )
            refreshAllFromGitHub()
        }
    }

    fun removeRepo(repoFullName: String) {
        viewModelScope.launch {
            appDao.deleteByRepo(repoFullName)
            showMessage("App rimossa dalla lista")
        }
    }

    fun discoverGitHubRepos() {
        viewModelScope.launch {
            _uiState.update { it.copy(isDiscovering = true, discoveredRepos = emptyList()) }
            val username = prefs.githubUsername
            val token = prefs.githubToken.ifBlank { null }
            val existing = appDao.getAll().map { it.repoFullName.lowercase() }.toSet()
            github.discoverApkRepos(username, token).fold(
                onSuccess = { repos ->
                    val filtered = repos.filter { it.repoFullName.lowercase() !in existing }
                    _uiState.update {
                        it.copy(
                            isDiscovering = false,
                            discoveredRepos = filtered,
                            snackbarMessage = if (filtered.isEmpty()) "Nessun nuovo repo con APK trovato" else null,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isDiscovering = false,
                            snackbarMessage = err.message ?: "Errore ricerca repo",
                        )
                    }
                },
            )
        }
    }

    fun launchApp(packageName: String) {
        val intent = ctx.packageManager.getLaunchIntentForPackage(packageName)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        } else {
            showMessage("App non avviabile direttamente")
        }
    }

    fun createBackupToUri(
        destUri: Uri,
        selectedPackages: Set<String>,
        passphrase: String,
        rememberPassphrase: Boolean,
    ) {
        viewModelScope.launch {
            if (passphrase.isBlank()) {
                showMessage("Inserisci una password per proteggere il backup")
                return@launch
            }
            if (rememberPassphrase) {
                prefs.savedPassphrase = passphrase
                loadSettingsIntoState()
            }

            _uiState.update {
                it.copy(backupInProgress = true, backupProgressText = "Esportazione dati app...")
            }

            val allApps = appDao.getAll()
            val targets = allApps.filter { it.packageName in selectedPackages }

            try {
                val now = System.currentTimeMillis()
                val sources = targets.mapNotNull { app ->
                    val status = bridge.pingApp(app.packageName)
                    if (!status.available) return@mapNotNull null
                    val pkgInfo = getInstalledPkgInfo(app.packageName)
                    val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        pkgInfo?.longVersionCode ?: status.versionCode
                    } else {
                        @Suppress("DEPRECATION")
                        pkgInfo?.versionCode?.toLong() ?: status.versionCode
                    }
                    val vName = pkgInfo?.versionName ?: status.versionName.ifBlank { app.latestVersionName.orEmpty() }
                    StreamingAppSource(
                        packageName = app.packageName,
                        displayName = app.displayName,
                        repoFullName = app.repoFullName,
                        versionName = vName,
                        versionCode = vCode,
                        openStream = { bridge.openExportStream(app.packageName) },
                    )
                }

                if (sources.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            backupInProgress = false,
                            backupProgressText = null,
                            snackbarMessage = "Nessuna app ha fornito dati (aggiorna le app prima del backup)",
                        )
                    }
                    return@launch
                }

                val trackedRepos = allApps.map {
                    TrackedRepoRecord(
                        repoFullName = it.repoFullName,
                        displayName = it.displayName,
                        packageName = it.packageName,
                        isPrivate = it.isPrivate,
                        apkAssetPattern = it.apkAssetPattern,
                    )
                }

                val entries = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(destUri)?.use { out ->
                        BackupArchiveCodec.packEncryptedStreaming(
                            createdAt = now,
                            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                            hubVersion = BuildConfig.VERSION_NAME,
                            trackedRepos = trackedRepos,
                            sources = sources,
                            passphrase = passphrase,
                            output = out,
                        ) { idx, total, name, bytes ->
                            _uiState.update {
                                it.copy(
                                    backupProgressText = "Backup $idx/$total: $name (${formatBytes(bytes)})",
                                )
                            }
                        }
                    } ?: throw IllegalStateException("Impossibile scrivere il file selezionato")
                }

                val totalWritten = withContext(Dispatchers.IO) {
                    queryUriSize(destUri).takeIf { it > 0L } ?: entries.sumOf { it.sizeBytes }
                }

                for (e in entries) {
                    appDao.updateBackupStats(e.packageName, now, e.sizeBytes)
                }
                runCatching {
                    ctx.contentResolver.takePersistableUriPermission(
                        destUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                val fileName = queryUriDisplayName(destUri) ?: defaultBackupFileName()
                backupDao.insert(
                    BackupRecordEntity(
                        createdAt = now,
                        fileName = fileName,
                        documentUri = destUri.toString(),
                        totalBytes = totalWritten,
                        appCount = entries.size,
                        appPackagesCsv = entries.joinToString(",") { it.packageName },
                        isAuto = false,
                    ),
                )

                _uiState.update {
                    it.copy(
                        backupInProgress = false,
                        backupProgressText = null,
                        snackbarMessage = "Backup completato: ${entries.size} app salvate (${formatBytes(totalWritten)})",
                    )
                }
            } catch (t: Throwable) {
                runCatching { DocumentFile.fromSingleUri(ctx, destUri)?.delete() }
                _uiState.update {
                    it.copy(
                        backupInProgress = false,
                        backupProgressText = null,
                        snackbarMessage = "Errore backup: ${t.message}",
                    )
                }
            }
        }
    }

    fun inspectEncryptedArchive(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isInspectingArchive = true) }
            val workDir = File(ctx.cacheDir, "restore_work").apply { mkdirs() }
            val plainZip = File(workDir, "archive_${System.currentTimeMillis()}.zip")
            try {
                val manifest = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        BackupArchiveCodec.decryptToPlainZip(input, passphrase, plainZip)
                    } ?: throw IllegalStateException("Impossibile aprire il file")
                    BackupArchiveCodec.readManifest(plainZip)
                }
                val fileName = queryUriDisplayName(uri) ?: "backup.apphub"
                _uiState.update {
                    it.copy(
                        isInspectingArchive = false,
                        loadedArchive = LoadedArchiveState(
                            uri = uri,
                            fileName = fileName,
                            plainZipFile = plainZip,
                            manifest = manifest,
                            selectedPackages = manifest.apps.map { app -> app.packageName }.toSet(),
                        ),
                        restoreLogs = emptyList(),
                        snackbarMessage = "Archivio aperto: ${manifest.apps.size} app trovate",
                    )
                }
            } catch (t: Throwable) {
                plainZip.delete()
                _uiState.update {
                    it.copy(
                        isInspectingArchive = false,
                        snackbarMessage = t.message ?: "Impossibile decifrare il backup",
                    )
                }
            }
        }
    }

    fun toggleArchiveAppSelection(packageName: String) {
        _uiState.update { state ->
            val loaded = state.loadedArchive ?: return@update state
            val updated = if (packageName in loaded.selectedPackages) {
                loaded.selectedPackages - packageName
            } else {
                loaded.selectedPackages + packageName
            }
            state.copy(loadedArchive = loaded.copy(selectedPackages = updated))
        }
    }

    fun clearLoadedArchive() {
        _uiState.value.loadedArchive?.plainZipFile?.delete()
        _uiState.update { it.copy(loadedArchive = null, restoreLogs = emptyList()) }
    }

    fun runMigrationRestore(installMissingOrOutdated: Boolean) {
        val loaded = _uiState.value.loadedArchive ?: return
        val selectedApps = loaded.manifest.apps.filter { it.packageName in loaded.selectedPackages }
        if (selectedApps.isEmpty()) {
            showMessage("Seleziona almeno un'app da ripristinare")
            return
        }
        if (installMissingOrOutdated && !ApkInstaller.canRequestPackageInstalls(ctx)) {
            showMessage("Abilita prima il permesso 'Installa app sconosciute' nelle Impostazioni")
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    restoreInProgress = true,
                    restoreProgressText = "Preparazione ripristino...",
                    restoreLogs = emptyList(),
                )
            }

            // Merge tracked repos from archive manifest into AppHub DB
            val existingRepos = appDao.getAll().associateBy { it.repoFullName }.toMutableMap()
            for (repo in loaded.manifest.trackedRepos) {
                if (repo.repoFullName !in existingRepos) {
                    appDao.upsert(
                        TrackedAppEntity(
                            repoFullName = repo.repoFullName,
                            displayName = repo.displayName,
                            packageName = repo.packageName,
                            isPrivate = repo.isPrivate,
                            apkAssetPattern = repo.apkAssetPattern,
                        ),
                    )
                }
            }

            val token = prefs.githubToken.ifBlank { null }
            val apkDir = File(ctx.cacheDir, "restore_apks").apply { mkdirs() }

            try {
                // Step 1: Download APKs in parallel for apps that need install/update
                val apksToInstall = mutableMapOf<String, File>()
                if (installMissingOrOutdated) {
                    val needInstall = selectedApps.filter { entry ->
                        if (entry.packageName == ctx.packageName) return@filter false
                        val pkgInfo = getInstalledPkgInfo(entry.packageName)
                        if (pkgInfo == null) {
                            true
                        } else {
                            // If installed app does not yet expose AppHubBackupProvider, update it!
                            !bridge.pingApp(entry.packageName).available
                        }
                    }
                    if (needInstall.isNotEmpty()) {
                        _uiState.update {
                            it.copy(restoreProgressText = "Download di ${needInstall.size} APK da GitHub...")
                        }
                        val sem = Semaphore(3)
                        coroutineScope {
                            needInstall.map { entry ->
                                async(Dispatchers.IO) {
                                    sem.withPermit {
                                        val repoInfo = loaded.manifest.trackedRepos
                                            .firstOrNull { it.packageName == entry.packageName }
                                        val repoFullName = entry.repoFullName.ifBlank {
                                            repoInfo?.repoFullName.orEmpty()
                                        }
                                        val isPrivate = repoInfo?.isPrivate ?: false
                                        val pattern = repoInfo?.apkAssetPattern ?: "*.apk"
                                        val rel = github.fetchLatestRelease(repoFullName, token, pattern)
                                        rel.fold(
                                            onSuccess = { (_, asset) ->
                                                val dest = File(apkDir, "${entry.packageName}.apk")
                                                val dl = github.downloadApk(
                                                    assetApiUrl = asset.url,
                                                    browserUrl = asset.browserDownloadUrl,
                                                    isPrivate = isPrivate,
                                                    token = token,
                                                    destFile = dest,
                                                )
                                                if (dl.isSuccess) {
                                                    entry.packageName to dest
                                                } else {
                                                    appendRestoreLog(
                                                        entry.packageName,
                                                        entry.displayName,
                                                        "Errore download: ${dl.exceptionOrNull()?.message}",
                                                        isError = true,
                                                    )
                                                    null
                                                }
                                            },
                                            onFailure = { err ->
                                                appendRestoreLog(
                                                    entry.packageName,
                                                    entry.displayName,
                                                    "Release non scaricata: ${err.message}",
                                                    isError = true,
                                                )
                                                null
                                            },
                                        )
                                    }
                                }
                            }.awaitAll().filterNotNull().forEach { (pkg, file) ->
                                apksToInstall[pkg] = file
                            }
                        }
                    }
                }

                // Step 2: Sequential install (if needed) + immediate data injection per app
                var restoredCount = 0
                for ((idx, entry) in selectedApps.withIndex()) {
                    _uiState.update {
                        it.copy(restoreProgressText = "${idx + 1}/${selectedApps.size}: ${entry.displayName}")
                    }
                    val apkFile = apksToInstall[entry.packageName]
                    if (apkFile != null) {
                        val installRes = ApkInstaller.installApk(ctx, apkFile)
                        apkFile.delete()
                        if (installRes is InstallResult.Failure) {
                            appendRestoreLog(
                                entry.packageName,
                                entry.displayName,
                                "Installazione fallita: ${installRes.message}",
                                isError = true,
                            )
                            continue
                        }
                    }

                    if (getInstalledPkgInfo(entry.packageName) == null) {
                        appendRestoreLog(
                            entry.packageName,
                            entry.displayName,
                            "App non installata, dati saltati",
                            isError = true,
                        )
                        continue
                    }

                    val importRes = bridge.importAppDataFromStream(entry.packageName) { out ->
                        BackupArchiveCodec.verifyAndStreamAppDataZip(loaded.plainZipFile, entry, out)
                    }
                    importRes.fold(
                        onSuccess = { fileCount ->
                            restoredCount++
                            appendRestoreLog(
                                entry.packageName,
                                entry.displayName,
                                "Ripristinata ($fileCount file)",
                                isError = false,
                            )
                        },
                        onFailure = { err ->
                            appendRestoreLog(
                                entry.packageName,
                                entry.displayName,
                                "Restore dati fallito: ${err.message}",
                                isError = true,
                            )
                        },
                    )
                }

                refreshLocalStatus()
                _uiState.update {
                    it.copy(
                        restoreInProgress = false,
                        restoreProgressText = null,
                        snackbarMessage = "Ripristino completato: $restoredCount/${selectedApps.size} app",
                    )
                }
            } finally {
                apkDir.deleteRecursively()
            }
        }
    }

    fun saveGithubConfig(username: String, newToken: String?) {
        prefs.githubUsername = username
        if (newToken != null) {
            prefs.githubToken = newToken
        }
        loadSettingsIntoState()
        showMessage("Impostazioni GitHub salvate")
    }

    fun clearGithubToken() {
        prefs.githubToken = ""
        loadSettingsIntoState()
        _uiState.update { it.copy(tokenCheckResult = null, snackbarMessage = "Token GitHub rimosso") }
    }

    fun testGithubToken(candidateToken: String) {
        val tokenToTest = candidateToken.trim().ifEmpty { prefs.githubToken }
        if (tokenToTest.isBlank()) {
            _uiState.update { it.copy(tokenCheckResult = "Nessun token inserito") }
            return
        }
        viewModelScope.launch {
            github.verifyToken(tokenToTest).fold(
                onSuccess = { login ->
                    _uiState.update { it.copy(tokenCheckResult = "Token valido (account: $login)") }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(tokenCheckResult = err.message ?: "Token non valido") }
                },
            )
        }
    }

    fun clearSavedPassphrase() {
        prefs.savedPassphrase = null
        prefs.autoBackupEnabled = false
        AutoBackupWorker.schedule(ctx, false, prefs.autoBackupIntervalHours)
        loadSettingsIntoState()
        showMessage("Password salvata rimossa")
    }

    fun configureAutoBackupFolder(treeUri: Uri) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            ctx.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        prefs.autoBackupTreeUri = treeUri.toString()
        loadSettingsIntoState()
        showMessage("Cartella backup automatico impostata")
    }

    fun setAutoBackupEnabled(enabled: Boolean, passphraseIfNeeded: String?) {
        if (enabled) {
            if (!passphraseIfNeeded.isNullOrBlank()) {
                prefs.savedPassphrase = passphraseIfNeeded
            }
            if (prefs.autoBackupTreeUri == null) {
                showMessage("Scegli prima una cartella di destinazione")
                return
            }
            if (prefs.savedPassphrase.isNullOrEmpty()) {
                showMessage("Serve una password salvata per il backup automatico")
                return
            }
        }
        prefs.autoBackupEnabled = enabled
        AutoBackupWorker.schedule(
            context = ctx,
            enabled = enabled,
            intervalHours = prefs.autoBackupIntervalHours,
            hour = prefs.autoBackupHour,
            minute = prefs.autoBackupMinute,
            requiresCharging = prefs.autoBackupRequiresCharging,
        )
        loadSettingsIntoState()
        showMessage(if (enabled) "Backup automatico attivato" else "Backup automatico disattivato")
    }

    fun setAutoBackupSchedule(
        intervalHours: Int = prefs.autoBackupIntervalHours,
        keepCount: Int = prefs.autoBackupKeepCount,
        hour: Int = prefs.autoBackupHour,
        minute: Int = prefs.autoBackupMinute,
        requiresCharging: Boolean = prefs.autoBackupRequiresCharging,
    ) {
        prefs.autoBackupIntervalHours = intervalHours
        prefs.autoBackupKeepCount = keepCount
        prefs.autoBackupHour = hour
        prefs.autoBackupMinute = minute
        prefs.autoBackupRequiresCharging = requiresCharging
        if (prefs.autoBackupEnabled) {
            AutoBackupWorker.schedule(
                context = ctx,
                enabled = true,
                intervalHours = prefs.autoBackupIntervalHours,
                hour = prefs.autoBackupHour,
                minute = prefs.autoBackupMinute,
                requiresCharging = prefs.autoBackupRequiresCharging,
            )
        }
        loadSettingsIntoState()
    }

    fun runAutoBackupNow() {
        if (prefs.autoBackupTreeUri == null) {
            showMessage("Scegli prima una cartella di destinazione")
            return
        }
        if (prefs.savedPassphrase.isNullOrEmpty()) {
            showMessage("Attiva prima il backup automatico con una password salvata")
            return
        }
        dismissedFailedAutoWorkId = null
        _uiState.update { it.copy(autoBackupError = null) }
        AutoBackupWorker.runNow(ctx)
        showMessage("Backup automatico avviato in background")
    }

    fun cancelAutoBackup() {
        AutoBackupWorker.cancelNow(ctx)
        if (periodicBackupRunning && prefs.autoBackupEnabled) {
            AutoBackupWorker.schedule(
                context = ctx,
                enabled = true,
                intervalHours = prefs.autoBackupIntervalHours,
                hour = prefs.autoBackupHour,
                minute = prefs.autoBackupMinute,
                requiresCharging = prefs.autoBackupRequiresCharging,
            )
        }
        showMessage("Backup automatico annullato")
    }

    fun dismissAutoBackupError() {
        dismissedFailedAutoWorkId = latestFailedAutoWorkId
        _uiState.update { it.copy(autoBackupError = null) }
    }

    fun savedPassphraseOrNull(): String? = prefs.savedPassphrase

    fun defaultBackupFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        return "apphub-backup-$stamp.apphub"
    }

    private fun appendRestoreLog(pkg: String, name: String, status: String, isError: Boolean) {
        _uiState.update { state ->
            state.copy(restoreLogs = state.restoreLogs + RestoreStepLog(pkg, name, status, isError))
        }
    }

    private fun setBusy(repo: String, msg: String) {
        busyByRepo.update { it + (repo to msg) }
    }

    private fun clearBusy(repo: String) {
        busyByRepo.update { it - repo }
    }

    private fun rebuildAppList(entities: List<TrackedAppEntity>) {
        val busy = busyByRepo.value
        val providers = providerCache.value
        val items = entities.map { entity ->
            val pkgInfo = getInstalledPkgInfo(entity.packageName)
            val vName = pkgInfo?.versionName
            val vCode = if (pkgInfo != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
                else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
            } else {
                null
            }
            val remoteVersion = entity.latestVersionName ?: entity.latestTag
            val updateAvailable = pkgInfo != null &&
                VersionComparator.isUpdateAvailable(remoteVersion, vName)
            val busyMsg = busy[entity.repoFullName]
            AppUiItem(
                entity = entity,
                isInstalled = pkgInfo != null,
                installedVersionName = vName,
                installedVersionCode = vCode,
                updateAvailable = updateAvailable,
                backupStatus = providers[entity.packageName] ?: BackupProviderStatus(available = false),
                isBusy = busyMsg != null,
                busyMessage = busyMsg,
            )
        }
        _uiState.update { it.copy(apps = items) }
    }

    private fun getInstalledPkgInfo(packageName: String) = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ctx.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            ctx.packageManager.getPackageInfo(packageName, 0)
        }
    }.getOrNull()

    private fun queryUriDisplayName(uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun queryUriSize(uri: Uri): Long = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        } ?: 0L
    }.getOrDefault(0L)

    override fun onCleared() {
        super.onCleared()
        _uiState.value.loadedArchive?.plainZipFile?.delete()
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.getDefault(), "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.getDefault(), "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.getDefault(), "%.2f GB", gb)
}

fun formatDateTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return "Mai"
    return SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.ITALIAN).format(Date(epochMillis))
}
