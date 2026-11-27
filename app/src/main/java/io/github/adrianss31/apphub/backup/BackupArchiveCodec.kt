package io.github.adrianss31.apphub.backup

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

object BackupArchiveCodec {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private const val MANIFEST_ENTRY = "manifest.json"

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
