package io.github.adrianss31.apphub.installer

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.ConcurrentHashMap

sealed interface InstallResult {
    data object Success : InstallResult
    data class Failure(val message: String) : InstallResult
}

object ApkInstaller {

    private val pendingSessions = ConcurrentHashMap<Int, CompletableDeferred<InstallResult>>()
    private val _userActionIntents = MutableSharedFlow<Intent>(extraBufferCapacity = 8)
    val userActionIntents = _userActionIntents.asSharedFlow()

    fun canRequestPackageInstalls(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    suspend fun installApk(context: Context, apkFile: File): InstallResult = withContext(Dispatchers.IO) {
        if (!apkFile.isFile || apkFile.length() == 0L) {
            return@withContext InstallResult.Failure("File APK non valido")
        }

        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setSize(apkFile.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

        val sessionId = try {
            installer.createSession(params)
        } catch (t: Throwable) {
            return@withContext InstallResult.Failure(t.message ?: "Impossibile avviare la sessione di installazione")
        }

        val deferred = CompletableDeferred<InstallResult>()
        pendingSessions[sessionId] = deferred

        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apkFile.length()).use { out ->
                    FileInputStream(apkFile).use { input ->
                        input.copyTo(out, 32 * 1024)
                    }
                    session.fsync(out)
                }

                val callbackIntent = Intent(context, InstallResultReceiver::class.java).apply {
                    action = ACTION_INSTALL_STATUS
                }
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)
                session.commit(pendingIntent.intentSender)
            }

            withTimeoutOrNull(5 * 60 * 1000L) {
                deferred.await()
            } ?: InstallResult.Failure("Installazione annullata o scaduta")
        } catch (t: Throwable) {
            InstallResult.Failure(t.message ?: "Errore durante l'installazione")
        } finally {
            pendingSessions.remove(sessionId)
        }
    }

    internal fun onStatusReceived(
        context: Context,
        sessionId: Int,
        status: Int,
        message: String?,
        confirmIntent: Intent?,
    ) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                if (confirmIntent != null) {
                    if (!_userActionIntents.tryEmit(confirmIntent)) {
                        runCatching {
                            confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(confirmIntent)
                        }
                    }
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                pendingSessions[sessionId]?.complete(InstallResult.Success)
            }

            else -> {
                val reason = when (status) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "Installazione annullata dall'utente"
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> "Firma APK incompatibile con la versione installata"
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "APK incompatibile con questo dispositivo"
                    PackageInstaller.STATUS_FAILURE_INVALID -> "Pacchetto APK non valido"
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "Spazio insufficiente"
                    else -> message?.takeIf { it.isNotBlank() } ?: "Installazione fallita ($status)"
                }
                pendingSessions[sessionId]?.complete(InstallResult.Failure(reason))
            }
        }
    }

    const val ACTION_INSTALL_STATUS = "io.github.adrianss31.apphub.INSTALL_STATUS"
}
