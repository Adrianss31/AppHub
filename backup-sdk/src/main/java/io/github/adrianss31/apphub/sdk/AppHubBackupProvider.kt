package io.github.adrianss31.apphub.sdk

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Export/restore bridge exposed by managed apps to AppHub.
 *
 * Security: Every IPC entry point verifies that the caller's APK signing certificate matches
 * AppHub's pinned release certificate (or same-UID for tests).
 */
open class AppHubBackupProvider : ContentProvider() {

    /** Override in tests to avoid killing the Robolectric JVM process. */
    protected open val killProcessOnRestore: Boolean
        get() = true

    /** Override to include non-cache files inside app_webview (e.g., WebView login cookies). */
    protected open val includeAppWebView: Boolean
        get() = false

    /** Additional trusted caller SHA-256 certificate digests (lowercase hex, no colons). */
    protected open fun extraAllowedCertSha256s(): Set<String> = emptySet()

    /** Override to exclude specific large/transient files from backup and restore. */
    protected open fun shouldIncludeFile(relativePath: String, file: File): Boolean = true

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = "application/zip"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: throw IllegalStateException("Context not available")
        enforceTrustedCaller(ctx)
        return when (method) {
            AppHubBackupProtocol.METHOD_PING -> handlePing(ctx)
            AppHubBackupProtocol.METHOD_COMMIT_RESTORE -> handleCommitRestore(ctx)
            else -> Bundle().apply {
                putBoolean(AppHubBackupProtocol.KEY_OK, false)
                putString(AppHubBackupProtocol.KEY_ERROR, "Unknown method: $method")
            }
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("Context not available")
        enforceTrustedCaller(ctx)
        val segment = uri.lastPathSegment
        return when {
            segment == AppHubBackupProtocol.PATH_EXPORT && mode.contains("r") -> startExportPipe(ctx)
            segment == AppHubBackupProtocol.PATH_IMPORT && mode.contains("w") -> startImportPipe(ctx)
            else -> throw FileNotFoundException("Unsupported URI or mode: $uri ($mode)")
        }
    }

    private fun handlePing(ctx: Context): Bundle {
        val pkgInfo = getOwnPackageInfo(ctx)
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo?.longVersionCode ?: 0L
        } else {
            @Suppress("DEPRECATION")
            pkgInfo?.versionCode?.toLong() ?: 0L
        }
        val estimatedBytes = collectBackupEntries(ctx).sumOf { (_, file) -> file.length() }
        return Bundle().apply {
            putBoolean(AppHubBackupProtocol.KEY_OK, true)
            putInt(AppHubBackupProtocol.KEY_PROTOCOL_VERSION, AppHubBackupProtocol.PROTOCOL_VERSION)
            putString(AppHubBackupProtocol.KEY_PACKAGE_NAME, ctx.packageName)
            putString(AppHubBackupProtocol.KEY_VERSION_NAME, pkgInfo?.versionName.orEmpty())
            putLong(AppHubBackupProtocol.KEY_VERSION_CODE, versionCode)
            putLong(AppHubBackupProtocol.KEY_ESTIMATED_BYTES, estimatedBytes)
        }
    }

    private fun startExportPipe(ctx: Context): ParcelFileDescriptor {
        if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) {
            val exportFile = File(ctx.cacheDir, EXPORT_ZIP_NAME)
            val tmpFile = File(ctx.cacheDir, "$EXPORT_ZIP_NAME.tmp")
            exportFile.parentFile?.mkdirs()
            tmpFile.delete()
            FileOutputStream(tmpFile).use { out ->
                writeExportZip(ctx, BufferedOutputStream(out, 64 * 1024))
            }
            if (exportFile.exists()) exportFile.delete()
            if (!tmpFile.renameTo(exportFile)) {
                tmpFile.copyTo(exportFile, overwrite = true)
                tmpFile.delete()
            }
            return ParcelFileDescriptor.open(exportFile, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        val pipe = ParcelFileDescriptor.createPipe()
        val readSide = pipe[0]
        val writeSide = pipe[1]
        Thread({
            var rawOut: ParcelFileDescriptor.AutoCloseOutputStream? = null
            try {
                rawOut = ParcelFileDescriptor.AutoCloseOutputStream(writeSide)
                writeExportZip(ctx, BufferedOutputStream(rawOut, 64 * 1024))
            } catch (t: Throwable) {
                Log.e(LOG_TAG, "Export pipe failed for ${ctx.packageName}", t)
                runCatching { writeSide.closeWithError(t.message ?: t.javaClass.simpleName) }
                    .onFailure {
                        runCatching { rawOut?.close() ?: writeSide.close() }
                    }
            }
        }, "AppHubBackupExport").apply {
            isDaemon = true
            start()
        }
        return readSide
    }

    private fun writeExportZip(ctx: Context, rawOut: BufferedOutputStream) {
        checkpointWalDatabases(ctx)
        val entries = collectBackupEntries(ctx)
        ZipOutputStream(rawOut).use { zos ->
            val buffer = ByteArray(64 * 1024)
            for ((relPath, file) in entries) {
                if (!file.isFile) continue
                zos.setLevel(compressionLevelFor(relPath))
                val entry = ZipEntry(relPath).apply { time = file.lastModified() }
                zos.putNextEntry(entry)
                FileInputStream(file).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        zos.write(buffer, 0, read)
                    }
                }
                zos.closeEntry()
            }
        }
    }

    private fun compressionLevelFor(relPath: String): Int {
        val ext = relPath.substringAfterLast('.', "").lowercase()
        return if (ext in PRECOMPRESSED_EXTENSIONS) Deflater.NO_COMPRESSION else Deflater.BEST_SPEED
    }

    private fun startImportPipe(ctx: Context): ParcelFileDescriptor {
        val staging = File(ctx.cacheDir, STAGING_ZIP_NAME)
        staging.parentFile?.mkdirs()
        staging.delete()
        staging.createNewFile()
        return ParcelFileDescriptor.open(
            staging,
            ParcelFileDescriptor.MODE_WRITE_ONLY or
                ParcelFileDescriptor.MODE_TRUNCATE or
                ParcelFileDescriptor.MODE_CREATE,
        )
    }

    private fun handleCommitRestore(ctx: Context): Bundle {
        val stagingFile = File(ctx.cacheDir, STAGING_ZIP_NAME)
        if (!stagingFile.isFile || stagingFile.length() == 0L) {
            return errorBundle("Archivio di ripristino vuoto o mancante")
        }

        val dataRoot = dataRootDir(ctx)
        val allowedRoots = allowedRestoreRoots()

        return try {
            // Pass 1: validate every entry for Zip Slip and allowed root folders
            ZipInputStream(BufferedInputStream(FileInputStream(stagingFile))).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.replace('\\', '/')
                    if (!entry.isDirectory) {
                        val rootFolder = name.substringBefore('/', "")
                        require(rootFolder in allowedRoots) { "Percorso non consentito: $name" }
                        resolveSafeTarget(dataRoot, name)
                    }
                    zis.closeEntry()
                }
            }

            // Pass 2: clean stale WAL/SHM/journal files for databases being restored, then extract
            val restoredDatabases = mutableSetOf<String>()
            ZipInputStream(BufferedInputStream(FileInputStream(stagingFile))).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.replace('\\', '/')
                    if (name.startsWith("databases/") && !entry.isDirectory) {
                        val dbName = name.removePrefix("databases/")
                        if (!dbName.contains('/') &&
                            !dbName.endsWith("-wal") &&
                            !dbName.endsWith("-shm") &&
                            !dbName.endsWith("-journal")
                        ) {
                            restoredDatabases += dbName
                        }
                    }
                    zis.closeEntry()
                }
            }
            val dbDir = File(dataRoot, "databases")
            for (dbName in restoredDatabases) {
                File(dbDir, "$dbName-wal").delete()
                File(dbDir, "$dbName-shm").delete()
                File(dbDir, "$dbName-journal").delete()
            }

            var filesRestored = 0
            val buffer = ByteArray(16 * 1024)
            ZipInputStream(BufferedInputStream(FileInputStream(stagingFile))).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.replace('\\', '/')
                    if (!entry.isDirectory) {
                        val target = resolveSafeTarget(dataRoot, name)
                        target.parentFile?.mkdirs()
                        val tmp = File(target.parentFile, "${target.name}.apphub_tmp")
                        FileOutputStream(tmp).use { out ->
                            while (true) {
                                val read = zis.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                            }
                            out.fd.sync()
                        }
                        if (target.exists()) target.delete()
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                        filesRestored++
                    }
                    zis.closeEntry()
                }
            }

            stagingFile.delete()
            File(ctx.cacheDir, EXPORT_ZIP_NAME).delete()

            if (killProcessOnRestore) {
                Handler(Looper.getMainLooper()).postDelayed({
                    Process.killProcess(Process.myPid())
                }, 300L)
            }

            Bundle().apply {
                putBoolean(AppHubBackupProtocol.KEY_OK, true)
                putInt(AppHubBackupProtocol.KEY_FILES_RESTORED, filesRestored)
            }
        } catch (t: Throwable) {
            runCatching { stagingFile.delete() }
            errorBundle(t.message ?: "Errore durante il ripristino")
        }
    }

    private fun errorBundle(message: String): Bundle = Bundle().apply {
        putBoolean(AppHubBackupProtocol.KEY_OK, false)
        putString(AppHubBackupProtocol.KEY_ERROR, message)
    }

    private fun dataRootDir(ctx: Context): File =
        ctx.filesDir.parentFile ?: ctx.dataDir

    private fun allowedRestoreRoots(): Set<String> = buildSet {
        add("databases")
        add("shared_prefs")
        add("files")
        if (includeAppWebView) add("app_webview")
    }

    private fun resolveSafeTarget(root: File, relativePath: String): File {
        require(!relativePath.startsWith("/") && !relativePath.contains("..")) {
            "Percorso ZIP non sicuro: $relativePath"
        }
        val rootCanonical = root.canonicalPath + File.separator
        val target = File(root, relativePath)
        require(target.canonicalPath.startsWith(rootCanonical)) {
            "Zip Slip rilevato: $relativePath"
        }
        return target
    }

    private fun collectBackupEntries(ctx: Context): List<Pair<String, File>> {
        val root = dataRootDir(ctx)
        val result = mutableListOf<Pair<String, File>>()
        for (folder in allowedRestoreRoots()) {
            val dir = File(root, folder)
            if (!dir.isDirectory) continue
            dir.walkTopDown()
                .filter { it.isFile }
                .forEach { file ->
                    val relPath = file.relativeTo(root).path.replace('\\', '/')
                    if (!isDefaultExcluded(relPath, file) && shouldIncludeFile(relPath, file)) {
                        result += relPath to file
                    }
                }
        }
        return result
    }

    private fun isDefaultExcluded(relPath: String, file: File): Boolean {
        val name = file.name
        if (name == STAGING_ZIP_NAME || name == EXPORT_ZIP_NAME || name.startsWith("$EXPORT_ZIP_NAME.") || name.endsWith(".apphub_tmp") || name.endsWith(".part")) {
            return true
        }
        if (relPath.startsWith("databases/")) {
            if (name.startsWith("androidx.work.workdb") ||
                name.startsWith("com.google.android.datatransport") ||
                name.startsWith("com.google.firebase") ||
                name.endsWith("-journal")
            ) {
                return true
            }
        }
        if (relPath.startsWith("shared_prefs/")) {
            if (name.startsWith("androidx.work.util.") ||
                name.startsWith("com.google.android.gms.") ||
                name == "WebViewChromiumPrefs.xml" ||
                name.endsWith(".bak")
            ) {
                return true
            }
        }
        if (relPath.startsWith("files/")) {
            if (name == "generatefid.lock" ||
                name.startsWith("PersistedInstallation") ||
                name == "profileInstalled" ||
                name == "rList" ||
                name == "before-restore.json" ||
                name.endsWith(".lock")
            ) {
                return true
            }
        }
        if (relPath.startsWith("app_webview/")) {
            val excludedSegments = listOf(
                "/Cache/",
                "/Code Cache/",
                "/GPUCache/",
                "/ShaderCache/",
                "/GrShaderCache/",
                "/DawnCache/",
                "/Service Worker/",
            )
            if (excludedSegments.any { relPath.contains(it) }) return true
        }
        return false
    }

    private fun checkpointWalDatabases(ctx: Context) {
        val dbDir = File(dataRootDir(ctx), "databases")
        if (!dbDir.isDirectory) return
        dbDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name
            if (name.endsWith("-wal") || name.endsWith("-shm") || name.endsWith("-journal")) return@forEach
            if (name.startsWith("androidx.work.workdb")) return@forEach
            if (!hasSqliteHeader(file)) return@forEach
            runCatching {
                SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                    db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { cursor ->
                        cursor.moveToFirst()
                    }
                }
            }
        }
    }

    private fun hasSqliteHeader(file: File): Boolean {
        if (file.length() < 16) return false
        return runCatching {
            val header = ByteArray(16)
            FileInputStream(file).use { it.read(header) }
            String(header, Charsets.US_ASCII) == "SQLite format 3\u0000"
        }.getOrDefault(false)
    }

    private fun enforceTrustedCaller(ctx: Context) {
        val callingUid = Binder.getCallingUid()
        if (callingUid == Process.myUid()) return

        val pm = ctx.packageManager
        val packages = pm.getPackagesForUid(callingUid)
        if (packages.isNullOrEmpty()) {
            throw SecurityException("Unauthorized backup caller (uid=$callingUid)")
        }

        val allowed = buildSet {
            add(AppHubBackupProtocol.APPHUB_RELEASE_CERT_SHA256)
            addAll(extraAllowedCertSha256s().map { it.lowercase() })
        }

        for (pkg in packages) {
            val certs = getPackageSigningCertSha256s(pm, pkg)
            if (certs.any { it in allowed }) return
        }

        throw SecurityException("Unauthorized backup caller: ${packages.joinToString()}")
    }

    private fun getPackageSigningCertSha256s(pm: PackageManager, packageName: String): List<String> {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        packageName,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                val signers = info.signingInfo?.apkContentsSigners.orEmpty()
                signers.map { sha256Hex(it.toByteArray()) }
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures.orEmpty().map { sha256Hex(it.toByteArray()) }
            }
        }.getOrDefault(emptyList())
    }

    private fun getOwnPackageInfo(ctx: Context): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ctx.packageManager.getPackageInfo(
                ctx.packageName,
                PackageManager.PackageInfoFlags.of(0L),
            )
        } else {
            @Suppress("DEPRECATION")
            ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        }
    }.getOrNull()

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val LOG_TAG = "AppHubBackupProvider"
        private const val STAGING_ZIP_NAME = "apphub_restore_staging.zip"
        private const val EXPORT_ZIP_NAME = "apphub_export_staging.zip"
        private val PRECOMPRESSED_EXTENSIONS = setOf(
            "mp4", "m4v", "mov", "mkv", "webm", "3gp", "avi",
            "mp3", "m4a", "m4b", "ogg", "opus", "aac", "flac", "wav",
            "jpg", "jpeg", "png", "webp", "gif", "zip", "gz", "apphub",
        )
    }
}
