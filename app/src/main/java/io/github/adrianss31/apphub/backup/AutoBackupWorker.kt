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
import io.github.adrianss31.apphub.data.TrackedAppEntity
import java.io.File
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
        val workDir = File(applicationContext.cacheDir, "auto_backup_${System.currentTimeMillis()}")
        workDir.mkdirs()

        return try {
            val payloads = mutableListOf<AppBackupPayload>()
            val now = System.currentTimeMillis()
            for (app in apps) {
                val status = bridge.pingApp(app.packageName)
                if (!status.available) continue
                val zipFile = File(workDir, "${app.packageName}.zip")
                val exported = bridge.exportAppData(app.packageName, zipFile).getOrNull() ?: continue
                val sha = BackupArchiveCodec.sha256File(exported)
                val pkgInfo = getInstalledPackageInfo(applicationContext, app.packageName)
                val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo?.longVersionCode ?: status.versionCode
                } else {
                    @Suppress("DEPRECATION")
                    pkgInfo?.versionCode?.toLong() ?: status.versionCode
                }
                val vName = pkgInfo?.versionName ?: status.versionName
                payloads += AppBackupPayload(
                    entry = BackedUpAppEntry(
                        packageName = app.packageName,
                        displayName = app.displayName,
                        repoFullName = app.repoFullName,
                        versionName = vName,
                        versionCode = vCode,
                        dataZipEntry = "apps/${app.packageName}/data.zip",
                        sizeBytes = exported.length(),
                        sha256 = sha,
                        backedUpAt = now,
                    ),
                    dataZipFile = exported,
                )
            }

            if (payloads.isEmpty()) return Result.success()

            val manifest = BackupArchiveManifest(
                createdAt = now,
                deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                hubVersion = BuildConfig.VERSION_NAME,
                trackedRepos = apps.map {
                    TrackedRepoRecord(
                        repoFullName = it.repoFullName,
                        displayName = it.displayName,
                        packageName = it.packageName,
                        isPrivate = it.isPrivate,
                        apkAssetPattern = it.apkAssetPattern,
                    )
                },
                apps = payloads.map { it.entry },
            )

            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now))
            val fileName = "apphub-auto-$stamp.apphub"
            val docFile = treeDir.createFile("application/octet-stream", fileName)
                ?: return Result.retry()

            applicationContext.contentResolver.openOutputStream(docFile.uri)?.use { out ->
                BackupArchiveCodec.packEncrypted(manifest, payloads, passphrase, out, workDir)
            } ?: return Result.retry()

            val sizeBytes = docFile.length().takeIf { it > 0L }
                ?: payloads.sumOf { it.entry.sizeBytes }

            for (p in payloads) {
                db.trackedAppDao().updateBackupStats(p.entry.packageName, now, p.entry.sizeBytes)
            }
            db.backupRecordDao().insert(
                BackupRecordEntity(
                    createdAt = now,
                    fileName = docFile.name ?: fileName,
                    documentUri = docFile.uri.toString(),
                    totalBytes = sizeBytes,
                    appCount = payloads.size,
                    appPackagesCsv = payloads.joinToString(",") { it.entry.packageName },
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
        } finally {
            workDir.deleteRecursively()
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
