package io.github.adrianss31.apphub.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@Serializable
data class BackupArchiveManifest(
    val formatVersion: Int = 1,
    val createdAt: Long,
    val deviceModel: String,
    val hubVersion: String,
    val trackedRepos: List<TrackedRepoRecord>,
    val apps: List<BackedUpAppEntry>,
)

@Serializable
data class TrackedRepoRecord(
    val repoFullName: String,
    val displayName: String,
    val packageName: String,
    val isPrivate: Boolean = false,
    val apkAssetPattern: String = "*.apk",
)

@Serializable
data class BackedUpAppEntry(
    val packageName: String,
    val displayName: String,
    val repoFullName: String,
    val versionName: String,
    val versionCode: Long,
    val dataZipEntry: String,
    val sizeBytes: Long,
    val sha256: String,
    val backedUpAt: Long,
)

data class AppBackupPayload(
    val entry: BackedUpAppEntry,
    val dataZipFile: File,
)

data class StreamingAppSource(
    val packageName: String,
    val displayName: String,
    val repoFullName: String,
    val versionName: String,
    val versionCode: Long,
    val openStream: suspend () -> InputStream,
)

object BackupArchiveCodec {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private const val MANIFEST_ENTRY = "manifest.json"
    private const val ZIP_EOCD_MIN_BYTES = 22
    private const val ZIP_EOCD_MAX_TAIL_BYTES = 65_557 // 22-byte EOCD + max 65535-byte ZIP comment

    suspend fun packEncryptedStreaming(
        createdAt: Long,
        deviceModel: String,
        hubVersion: String,
        trackedRepos: List<TrackedRepoRecord>,
        sources: List<StreamingAppSource>,
        passphrase: String,
        output: OutputStream,
        verifyZipTail: Boolean = true,
        isCancelled: () -> Boolean = { false },
        onProgress: (index: Int, total: Int, appName: String, bytesCopied: Long) -> Unit = { _, _, _, _ -> },
    ): List<BackedUpAppEntry> = withContext(Dispatchers.IO) {
        val entries = mutableListOf<BackedUpAppEntry>()
        ArchiveCrypto.openEncryptingStream(output, passphrase).use { encOut ->
            ZipOutputStream(BufferedOutputStream(encOut, 64 * 1024)).use { zos ->
                val buffer = ByteArray(64 * 1024)
                for ((idx, src) in sources.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    if (isCancelled()) throw kotlinx.coroutines.CancellationException("Backup annullato")
                    val dataEntryPath = "apps/${src.packageName}/data.zip"
                    onProgress(idx + 1, sources.size, src.displayName, 0L)
                    zos.setLevel(Deflater.NO_COMPRESSION)
                    zos.putNextEntry(ZipEntry(dataEntryPath))
                    val digest = MessageDigest.getInstance("SHA-256")
                    val tailBuffer = if (verifyZipTail) RingTailBuffer(ZIP_EOCD_MAX_TAIL_BYTES) else null
                    var totalBytes = 0L
                    var lastReported = 0L
                    src.openStream().use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (isCancelled()) throw kotlinx.coroutines.CancellationException("Backup annullato")
                            val read = input.read(buffer)
                            if (read <= 0) break
                            zos.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            tailBuffer?.append(buffer, 0, read)
                            totalBytes += read
                            if (totalBytes - lastReported >= 256 * 1024) {
                                lastReported = totalBytes
                                onProgress(idx + 1, sources.size, src.displayName, totalBytes)
                            }
                        }
                    }
                    if (tailBuffer != null && !hasValidZipEndOfCentralDirectory(tailBuffer.toByteArray())) {
                        throw IOException("Flusso di backup incompleto o troncato per ${src.displayName}")
                    }
                    zos.closeEntry()
                    onProgress(idx + 1, sources.size, src.displayName, totalBytes)
                    val sha = digest.digest().joinToString("") { "%02x".format(it) }
                    entries += BackedUpAppEntry(
                        packageName = src.packageName,
                        displayName = src.displayName,
                        repoFullName = src.repoFullName,
                        versionName = src.versionName,
                        versionCode = src.versionCode,
                        dataZipEntry = dataEntryPath,
                        sizeBytes = totalBytes,
                        sha256 = sha,
                        backedUpAt = createdAt,
                    )
                }

                currentCoroutineContext().ensureActive()
                if (isCancelled()) throw kotlinx.coroutines.CancellationException("Backup annullato")

                val manifest = BackupArchiveManifest(
                    createdAt = createdAt,
                    deviceModel = deviceModel,
                    hubVersion = hubVersion,
                    trackedRepos = trackedRepos,
                    apps = entries,
                )
                zos.setLevel(Deflater.BEST_SPEED)
                zos.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                zos.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        entries
    }

    internal fun hasValidZipEndOfCentralDirectory(tail: ByteArray): Boolean {
        if (tail.size < ZIP_EOCD_MIN_BYTES) return false
        for (i in tail.size - ZIP_EOCD_MIN_BYTES downTo 0) {
            if (tail[i] == 0x50.toByte() &&
                tail[i + 1] == 0x4B.toByte() &&
                tail[i + 2] == 0x05.toByte() &&
                tail[i + 3] == 0x06.toByte()
            ) {
                val commentLen = (tail[i + 20].toInt() and 0xFF) or
                    ((tail[i + 21].toInt() and 0xFF) shl 8)
                if (i + ZIP_EOCD_MIN_BYTES + commentLen == tail.size) {
                    return true
                }
            }
        }
        return false
    }

    private class RingTailBuffer(private val capacity: Int) {
        private val buf = ByteArray(capacity)
        private var pos = 0
        private var filled = 0

        fun append(src: ByteArray, offset: Int, len: Int) {
            if (len <= 0) return
            if (len >= capacity) {
                System.arraycopy(src, offset + len - capacity, buf, 0, capacity)
                pos = 0
                filled = capacity
                return
            }
            val firstPart = minOf(len, capacity - pos)
            System.arraycopy(src, offset, buf, pos, firstPart)
            val remaining = len - firstPart
            if (remaining > 0) {
                System.arraycopy(src, offset + firstPart, buf, 0, remaining)
            }
            pos = (pos + len) % capacity
            filled = minOf(capacity, filled + len)
        }

        fun toByteArray(): ByteArray {
            val out = ByteArray(filled)
            if (filled < capacity) {
                System.arraycopy(buf, 0, out, 0, filled)
            } else {
                val tailLen = capacity - pos
                System.arraycopy(buf, pos, out, 0, tailLen)
                if (pos > 0) {
                    System.arraycopy(buf, 0, out, tailLen, pos)
                }
            }
            return out
        }
    }

    fun verifyAndStreamAppDataZip(
        plainZipFile: File,
        appEntry: BackedUpAppEntry,
        destOut: OutputStream,
    ): Long {
        ZipFile(plainZipFile).use { zip ->
            val zipEntry = zip.getEntry(appEntry.dataZipEntry)
                ?: throw IOException("Dati di ${appEntry.displayName} non trovati nell'archivio")
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var totalBytes = 0L
            zip.getInputStream(zipEntry).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                    destOut.write(buffer, 0, read)
                    totalBytes += read
                }
            }
            destOut.flush()
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (appEntry.sha256.isNotBlank() && !actualSha.equals(appEntry.sha256, ignoreCase = true)) {
                throw IOException("Checksum corrotto per ${appEntry.displayName}")
            }
            return totalBytes
        }
    }

    fun packEncrypted(
        manifest: BackupArchiveManifest,
        payloads: List<AppBackupPayload>,
        passphrase: String,
        output: OutputStream,
        workDir: File,
    ) {
        workDir.mkdirs()
        val plainZip = File(workDir, "archive_plain_${System.nanoTime()}.zip")
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(plainZip))).use { zos ->
                zos.putNextEntry(ZipEntry(MANIFEST_ENTRY))
                zos.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                val buffer = ByteArray(16 * 1024)
                for (payload in payloads) {
                    if (!payload.dataZipFile.isFile) continue
                    zos.putNextEntry(ZipEntry(payload.entry.dataZipEntry))
                    FileInputStream(payload.dataZipFile).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            zos.write(buffer, 0, read)
                        }
                    }
                    zos.closeEntry()
                }
            }
            ArchiveCrypto.encryptFile(plainZip, output, passphrase)
        } finally {
            plainZip.delete()
        }
    }

    fun decryptToPlainZip(
        encryptedInput: InputStream,
        passphrase: String,
        destPlainZip: File,
    ) {
        BufferedInputStream(encryptedInput).use { bufIn ->
            ArchiveCrypto.decryptToFile(bufIn, destPlainZip, passphrase)
        }
    }

    fun readManifest(plainZipFile: File): BackupArchiveManifest {
        ZipFile(plainZipFile).use { zip ->
            val entry = zip.getEntry(MANIFEST_ENTRY)
                ?: throw IOException("manifest.json non trovato nell'archivio")
            val text = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
            return json.decodeFromString(BackupArchiveManifest.serializer(), text)
        }
    }

    fun extractAppDataZip(
        plainZipFile: File,
        appEntry: BackedUpAppEntry,
        destFile: File,
    ): File {
        destFile.parentFile?.mkdirs()
        ZipFile(plainZipFile).use { zip ->
            val zipEntry = zip.getEntry(appEntry.dataZipEntry)
                ?: throw IOException("Dati di ${appEntry.displayName} non trovati nell'archivio")
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(16 * 1024)
            zip.getInputStream(zipEntry).use { input ->
                FileOutputStream(destFile).use { out ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                    }
                    out.fd.sync()
                }
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (appEntry.sha256.isNotBlank() && !actualSha.equals(appEntry.sha256, ignoreCase = true)) {
                destFile.delete()
                throw IOException("Checksum corrotto per ${appEntry.displayName}")
            }
        }
        return destFile
    }

    fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
