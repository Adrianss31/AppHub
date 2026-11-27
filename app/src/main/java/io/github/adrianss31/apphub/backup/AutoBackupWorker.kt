package io.github.adrianss31.apphub.backup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.adrianss31.apphub.BuildConfig
import io.github.adrianss31.apphub.data.AppHubDatabase
import io.github.adrianss31.apphub.data.BackupRecordEntity
import io.github.adrianss31.apphub.data.SecurePrefs
import io.github.adrianss31.apphub.formatBytes
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = SecurePrefs(applicationContext)
        if (!prefs.autoBackupEnabled && !tags.contains(TAG_MANUAL_RUN)) return Result.success()

        val treeUriStr = prefs.autoBackupTreeUri ?: return Result.success()
        val passphrase = prefs.savedPassphrase ?: return Result.success()
        val treeDir = DocumentFile.fromTreeUri(applicationContext, Uri.parse(treeUriStr))
            ?: return Result.retry()
        if (!treeDir.canWrite()) return Result.failure()

        ensureNotificationChannel()
        runCatching { setForeground(createForegroundInfo("Preparazione backup...")) }
        setProgressAsync(workDataOf(KEY_PROGRESS_TEXT to "Preparazione backup...", KEY_PROGRESS_BYTES to 0L))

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

            var lastNotifiedAt = 0L
            val entries = applicationContext.contentResolver.openOutputStream(docFile.uri)?.use { out ->
                BackupArchiveCodec.packEncryptedStreaming(
                    createdAt = now,
                    deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                    hubVersion = BuildConfig.VERSION_NAME,
                    trackedRepos = trackedRepos,
                    sources = sources,
                    passphrase = passphrase,
                    output = out,
                ) { idx, total, name, bytes ->
                    val text = "Backup $idx/$total: $name (${formatBytes(bytes)})"
                    setProgressAsync(workDataOf(KEY_PROGRESS_TEXT to text, KEY_PROGRESS_BYTES to bytes))
                    val t = System.currentTimeMillis()
                    if (t - lastNotifiedAt >= 900L || bytes == 0L) {
                        lastNotifiedAt = t
                        runCatching { setForegroundAsync(createForegroundInfo(text)) }
                    }
                }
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

            postResultNotification("Backup completato", "${entries.size} app salvate (${formatBytes(sizeBytes)})")
            Result.success()
        } catch (t: Throwable) {
            postResultNotification("Backup automatico non riuscito", t.message ?: "Verrà ritentato")
            Result.retry()
        }
    }

    private fun ensureNotificationChannel() {
        val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Backup AppHub",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Avanzamento e stato dei backup automatici"
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun createForegroundInfo(text: String): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("AppHub · Backup in corso")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(0, 0, true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIF_ID_PROGRESS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIF_ID_PROGRESS, notification)
        }
    }

    private fun postResultNotification(title: String, text: String) {
        runCatching {
            val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
            val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIF_ID_RESULT, notification)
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
        const val WORK_NAME = "apphub_auto_backup"
        const val WORK_NOW_NAME = "apphub_auto_backup_now"
        const val KEY_PROGRESS_TEXT = "progress_text"
        const val KEY_PROGRESS_BYTES = "progress_bytes"
        private const val TAG_MANUAL_RUN = "apphub_manual_auto_run"
        private const val CHANNEL_ID = "apphub_backup"
        private const val NOTIF_ID_PROGRESS = 4101
        private const val NOTIF_ID_RESULT = 4102

        fun computeInitialDelayMillis(
            nowMillis: Long,
            hour: Int,
            minute: Int,
            zone: TimeZone = TimeZone.getDefault(),
        ): Long {
            val cal = Calendar.getInstance(zone).apply {
                timeInMillis = nowMillis
                set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(Calendar.MINUTE, minute.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (cal.timeInMillis <= nowMillis + 60_000L) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            return (cal.timeInMillis - nowMillis).coerceAtLeast(60_000L)
        }

        fun schedule(
            context: Context,
            enabled: Boolean,
            intervalHours: Int,
            hour: Int = 3,
            minute: Int = 0,
            requiresCharging: Boolean = true,
        ) {
            val wm = WorkManager.getInstance(context.applicationContext)
            if (!enabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiresCharging(requiresCharging)
                .setRequiresStorageNotLow(true)
                .build()
            val delayMs = computeInitialDelayMillis(System.currentTimeMillis(), hour, minute)
            val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(
                intervalHours.toLong().coerceAtLeast(12L),
                TimeUnit.HOURS,
            )
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
                req,
            )
        }

        fun runNow(context: Context) {
            val wm = WorkManager.getInstance(context.applicationContext)
            val req = OneTimeWorkRequestBuilder<AutoBackupWorker>()
                .addTag(TAG_MANUAL_RUN)
                .build()
            wm.enqueueUniqueWork(WORK_NOW_NAME, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
