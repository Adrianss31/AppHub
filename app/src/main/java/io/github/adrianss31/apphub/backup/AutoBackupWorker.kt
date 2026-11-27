package io.github.adrianss31.apphub.backup

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.adrianss31.apphub.BuildConfig
import io.github.adrianss31.apphub.data.AppHubDatabase
import io.github.adrianss31.apphub.data.BackupRecordEntity
import io.github.adrianss31.apphub.data.SecurePrefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = SecurePrefs(applicationContext)
        if (!prefs.autoBackupEnabled) return Result.success()

        val treeUriStr = prefs.autoBackupTreeUri ?: return Result.success()
        val passphrase = prefs.savedPassphrase ?: return Result.success()
        val treeDir = DocumentFile.fromTreeUri(applicationContext, Uri.parse(treeUriStr))
            ?: return Result.retry()
        if (!treeDir.canWrite()) return Result.failure()

        val db = AppHubDatabase.get(applicationContext)
        val apps = db.trackedAppDao().getAll()
        val bridge = BackupBridgeClient(applicationContext)

        return try {
            val now = System.currentTimeMillis()
            val sources = apps.mapNotNull { app ->
                val status = bridge.pingApp(app.packageName)
                if (!status.available) return@mapNotNull null
                val pkgInfo = getInstalledPackageInfo(applicationContext, app.packageName)
                val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo?.longVersionCode ?: status.versionCode
                } else {
                    @Suppress("DEPRECATION")
                    pkgInfo?.versionCode?.toLong() ?: status.versionCode
                }
                val vName = pkgInfo?.versionName ?: status.versionName
                StreamingAppSource(
                    packageName = app.packageName,
                    displayName = app.displayName,
                    repoFullName = app.repoFullName,
                    versionName = vName,
                    versionCode = vCode,
                    openStream = { bridge.openExportStream(app.packageName) },
                )
            }

            if (sources.isEmpty()) return Result.success()

            val trackedRepos = apps.map {
                TrackedRepoRecord(
                    repoFullName = it.repoFullName,
                    displayName = it.displayName,
                    packageName = it.packageName,
                    isPrivate = it.isPrivate,
                    apkAssetPattern = it.apkAssetPattern,
                )
            }

            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now))
            val fileName = "apphub-auto-$stamp.apphub"
            val docFile = treeDir.createFile("application/octet-stream", fileName)
                ?: return Result.retry()

            val entries = applicationContext.contentResolver.openOutputStream(docFile.uri)?.use { out ->
                BackupArchiveCodec.packEncryptedStreaming(
                    createdAt = now,
                    deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                    hubVersion = BuildConfig.VERSION_NAME,
                    trackedRepos = trackedRepos,
                    sources = sources,
                    passphrase = passphrase,
                    output = out,
                )
            } ?: return Result.retry()

            val sizeBytes = docFile.length().takeIf { it > 0L }
                ?: entries.sumOf { it.sizeBytes }

            for (e in entries) {
                db.trackedAppDao().updateBackupStats(e.packageName, now, e.sizeBytes)
            }
            db.backupRecordDao().insert(
                BackupRecordEntity(
                    createdAt = now,
                    fileName = docFile.name ?: fileName,
                    documentUri = docFile.uri.toString(),
                    totalBytes = sizeBytes,
                    appCount = entries.size,
                    appPackagesCsv = entries.joinToString(",") { it.packageName },
                    isAuto = true,
                ),
            )

            // Prune oldest auto backups beyond retention count
            val keep = prefs.autoBackupKeepCount
            val existingAutos = treeDir.listFiles()
                .filter { it.isFile && (it.name?.startsWith("apphub-auto-") == true) }
                .sortedByDescending { it.lastModified() }
            existingAutos.drop(keep).forEach { old -> runCatching { old.delete() } }

            Result.success()
        } catch (_: Throwable) {
            Result.retry()
        }
    }

    private fun getInstalledPackageInfo(ctx: Context, packageName: String) = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ctx.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            ctx.packageManager.getPackageInfo(packageName, 0)
        }
    }.getOrNull()

    companion object {
        private const val WORK_NAME = "apphub_auto_backup"

        fun schedule(context: Context, enabled: Boolean, intervalHours: Int) {
            val wm = WorkManager.getInstance(context.applicationContext)
            if (!enabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(
                intervalHours.toLong().coerceAtLeast(12L),
                TimeUnit.HOURS,
            ).build()
            wm.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                req,
            )
        }
    }
}
