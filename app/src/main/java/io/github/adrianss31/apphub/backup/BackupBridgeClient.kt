package io.github.adrianss31.apphub.backup

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import io.github.adrianss31.apphub.sdk.AppHubBackupProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

data class BackupProviderStatus(
    val available: Boolean,
    val protocolVersion: Int = 0,
    val versionName: String = "",
    val versionCode: Long = 0L,
    val estimatedBytes: Long = 0L,
    val error: String? = null,
)

class BackupBridgeClient(private val context: Context) {

    suspend fun pingApp(packageName: String): BackupProviderStatus = withContext(Dispatchers.IO) {
        val authority = "$packageName${AppHubBackupProtocol.AUTHORITY_SUFFIX}"
        val uri = Uri.parse("content://$authority")
        runCatching {
            val client = context.contentResolver.acquireUnstableContentProviderClient(authority)
                ?: return@runCatching BackupProviderStatus(available = false)
            client.use { cp ->
                val result = cp.call(AppHubBackupProtocol.METHOD_PING, null, null)
                if (result == null || !result.getBoolean(AppHubBackupProtocol.KEY_OK, false)) {
                    BackupProviderStatus(
                        available = false,
                        error = result?.getString(AppHubBackupProtocol.KEY_ERROR),
                    )
                } else {
                    BackupProviderStatus(
                        available = true,
                        protocolVersion = result.getInt(AppHubBackupProtocol.KEY_PROTOCOL_VERSION, 1),
                        versionName = result.getString(AppHubBackupProtocol.KEY_VERSION_NAME).orEmpty(),
                        versionCode = result.getLong(AppHubBackupProtocol.KEY_VERSION_CODE, 0L),
                        estimatedBytes = result.getLong(AppHubBackupProtocol.KEY_ESTIMATED_BYTES, 0L),
                    )
                }
            }
        }.getOrElse { err ->
            BackupProviderStatus(
                available = false,
                error = err.message,
            )
        }
    }

    suspend fun openExportStream(packageName: String): InputStream = withContext(Dispatchers.IO) {
        val authority = "$packageName${AppHubBackupProtocol.AUTHORITY_SUFFIX}"
        val exportUri = Uri.parse("content://$authority/${AppHubBackupProtocol.PATH_EXPORT}")
        val client = context.contentResolver.acquireUnstableContentProviderClient(authority)
            ?: throw IOException("Provider backup non trovato per $packageName")
        val pfd = try {
            client.openFile(exportUri, "r")
                ?: throw IOException("Impossibile aprire flusso export per $packageName")
        } catch (t: Throwable) {
            runCatching { client.close() }
            throw t
        }
        val baseStream = ParcelFileDescriptor.AutoCloseInputStream(pfd)
        object : InputStream() {
            override fun read(): Int = baseStream.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int = baseStream.read(b, off, len)
            override fun close() {
                try {
                    baseStream.close()
                } finally {
                    runCatching { client.close() }
                }
            }
        }
    }

    suspend fun importAppDataFromStream(
        packageName: String,
        streamWriter: (OutputStream) -> Unit,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val authority = "$packageName${AppHubBackupProtocol.AUTHORITY_SUFFIX}"
            val importUri = Uri.parse("content://$authority/${AppHubBackupProtocol.PATH_IMPORT}")
            val client = context.contentResolver.acquireUnstableContentProviderClient(authority)
                ?: throw IOException("Provider backup non trovato per $packageName (installa l'ultima versione)")
            client.use { cp ->
                val pfd = cp.openFile(importUri, "w")
                    ?: throw IOException("Impossibile aprire flusso import per $packageName")
                ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
                    streamWriter(out)
                    out.flush()
                }
                val commit = cp.call(AppHubBackupProtocol.METHOD_COMMIT_RESTORE, null, null)
                    ?: throw IOException("Nessuna risposta da commit_restore per $packageName")
                if (!commit.getBoolean(AppHubBackupProtocol.KEY_OK, false)) {
                    val msg = commit.getString(AppHubBackupProtocol.KEY_ERROR)
                        ?: "Ripristino rifiutato da $packageName"
                    throw IOException(msg)
                }
                commit.getInt(AppHubBackupProtocol.KEY_FILES_RESTORED, 0)
            }
        }
    }

    suspend fun exportAppData(packageName: String, destZip: File): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                destZip.parentFile?.mkdirs()
                val authority = "$packageName${AppHubBackupProtocol.AUTHORITY_SUFFIX}"
                val exportUri = Uri.parse("content://$authority/${AppHubBackupProtocol.PATH_EXPORT}")
                val client = context.contentResolver.acquireUnstableContentProviderClient(authority)
                    ?: throw IOException("Provider backup non trovato per $packageName")
                client.use { cp ->
                    val pfd = cp.openFile(exportUri, "r")
                        ?: throw IOException("Impossibile aprire flusso export per $packageName")
                    ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                        FileOutputStream(destZip).use { out ->
                            input.copyTo(out, 16 * 1024)
                            out.fd.sync()
                        }
                    }
                }
                if (!destZip.isFile || destZip.length() == 0L) {
                    throw IOException("Backup vuoto per $packageName")
                }
                destZip
            }
        }

    suspend fun importAppData(packageName: String, srcZip: File): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val authority = "$packageName${AppHubBackupProtocol.AUTHORITY_SUFFIX}"
                val importUri = Uri.parse("content://$authority/${AppHubBackupProtocol.PATH_IMPORT}")
                val client = context.contentResolver.acquireUnstableContentProviderClient(authority)
                    ?: throw IOException("Provider backup non trovato per $packageName (installa l'ultima versione)")
                client.use { cp ->
                    val pfd = cp.openFile(importUri, "w")
                        ?: throw IOException("Impossibile aprire flusso import per $packageName")
                    ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
                        FileInputStream(srcZip).use { input ->
                            input.copyTo(out, 16 * 1024)
                        }
                        out.flush()
                    }
                    val commit = cp.call(AppHubBackupProtocol.METHOD_COMMIT_RESTORE, null, null)
                        ?: throw IOException("Nessuna risposta da commit_restore per $packageName")
                    if (!commit.getBoolean(AppHubBackupProtocol.KEY_OK, false)) {
                        val msg = commit.getString(AppHubBackupProtocol.KEY_ERROR)
                            ?: "Ripristino rifiutato da $packageName"
                        throw IOException(msg)
                    }
                    commit.getInt(AppHubBackupProtocol.KEY_FILES_RESTORED, 0)
                }
            }
        }
}
