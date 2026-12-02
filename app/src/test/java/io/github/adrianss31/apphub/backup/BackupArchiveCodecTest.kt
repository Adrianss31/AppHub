package io.github.adrianss31.apphub.backup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveCodecTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun packInspectAndExtractRoundtrip() {
        val workDir = tempFolder.newFolder("work")
        val appZip = tempFolder.newFile("app1.zip")
        val sampleData = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        appZip.writeBytes(sampleData)
        val sha = BackupArchiveCodec.sha256File(appZip)

        val manifest = BackupArchiveManifest(
            createdAt = 1_700_000_000_000L,
            deviceModel = "Pixel Test",
            hubVersion = "1.0.0",
            trackedRepos = listOf(
                TrackedRepoRecord("Adrianss31/mithril", "Mithril", "it.mithril.app", isPrivate = false),
            ),
            apps = listOf(
                BackedUpAppEntry(
                    packageName = "it.mithril.app",
                    displayName = "Mithril",
                    repoFullName = "Adrianss31/mithril",
                    versionName = "1.7.2",
                    versionCode = 15L,
                    dataZipEntry = "apps/it.mithril.app/data.zip",
                    sizeBytes = sampleData.size.toLong(),
                    sha256 = sha,
                    backedUpAt = 1_700_000_000_000L,
                ),
            ),
        )

        val archiveFile = File(tempFolder.root, "backup.apphub")
        FileOutputStream(archiveFile).use { out ->
            BackupArchiveCodec.packEncrypted(
                manifest = manifest,
                payloads = listOf(AppBackupPayload(manifest.apps.first(), appZip)),
                passphrase = "test-password",
                output = out,
                workDir = workDir,
            )
        }

        val plainZip = File(tempFolder.root, "decrypted.zip")
        FileInputStream(archiveFile).use { input ->
            BackupArchiveCodec.decryptToPlainZip(input, "test-password", plainZip)
        }
        val readManifest = BackupArchiveCodec.readManifest(plainZip)
        assertEquals("Pixel Test", readManifest.deviceModel)
        assertEquals(1, readManifest.apps.size)

        val extracted = File(tempFolder.root, "extracted.zip")
        BackupArchiveCodec.extractAppDataZip(plainZip, readManifest.apps.first(), extracted)
        assertArrayEquals(sampleData, extracted.readBytes())
    }

    @Test
    fun streamingPackAndVerifyRoundtrip() = runBlocking {
        val payload = buildSampleZip(128 * 1024)
        val archiveFile = File(tempFolder.root, "stream.apphub")
        val entries = FileOutputStream(archiveFile).use { out ->
            BackupArchiveCodec.packEncryptedStreaming(
                createdAt = 1_700_000_000_000L,
                deviceModel = "Pixel Stream",
                hubVersion = "1.1.0",
                trackedRepos = listOf(
                    TrackedRepoRecord("Adrianss31/sottovoce", "Sottovoce", "it.sottovoce.app", isPrivate = false),
                ),
                sources = listOf(
                    StreamingAppSource(
                        packageName = "it.sottovoce.app",
                        displayName = "Sottovoce",
                        repoFullName = "Adrianss31/sottovoce",
                        versionName = "0.7.5",
                        versionCode = 30L,
                        openStream = { ByteArrayInputStream(payload) },
                    ),
                ),
                passphrase = "stream-password",
                output = out,
            )
        }
        assertEquals(1, entries.size)
        assertEquals(payload.size.toLong(), entries.first().sizeBytes)

        val plainZip = File(tempFolder.root, "stream_dec.zip")
        FileInputStream(archiveFile).use { input ->
            BackupArchiveCodec.decryptToPlainZip(input, "stream-password", plainZip)
        }
        val manifest = BackupArchiveCodec.readManifest(plainZip)
        assertEquals("Pixel Stream", manifest.deviceModel)
        val outBytes = ByteArrayOutputStream()
        BackupArchiveCodec.verifyAndStreamAppDataZip(plainZip, manifest.apps.first(), outBytes)
        assertArrayEquals(payload, outBytes.toByteArray())
    }

    @Test
    fun streamingPackRejectsTruncatedZipStream() = runBlocking {
        val validZip = buildSampleZip(128 * 1024)
        val truncatedZip = validZip.copyOf(validZip.size / 2)
        val archiveFile = File(tempFolder.root, "truncated.apphub.tmp")
        try {
            FileOutputStream(archiveFile).use { out ->
                BackupArchiveCodec.packEncryptedStreaming(
                    createdAt = 1_700_000_000_000L,
                    deviceModel = "Pixel Stream",
                    hubVersion = "1.2.2",
                    trackedRepos = emptyList(),
                    sources = listOf(
                        StreamingAppSource(
                            packageName = "it.sottovoce.app",
                            displayName = "Sottovoce",
                            repoFullName = "Adrianss31/sottovoce",
                            versionName = "0.7.5",
                            versionCode = 30L,
                            openStream = { ByteArrayInputStream(truncatedZip) },
                        ),
                    ),
                    passphrase = "stream-password",
                    output = out,
                )
            }
            fail("Expected IOException for truncated ZIP stream")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("incompleto", ignoreCase = true))
        }
    }

    @Test
    fun streamingPackRespectsCancellation() = runBlocking {
        val validZip = buildSampleZip(256 * 1024)
        val archiveFile = File(tempFolder.root, "cancelled.apphub.tmp")
        var reads = 0
        try {
            FileOutputStream(archiveFile).use { out ->
                BackupArchiveCodec.packEncryptedStreaming(
                    createdAt = 1_700_000_000_000L,
                    deviceModel = "Pixel Stream",
                    hubVersion = "1.2.2",
                    trackedRepos = emptyList(),
                    sources = listOf(
                        StreamingAppSource(
                            packageName = "it.sottovoce.app",
                            displayName = "Sottovoce",
                            repoFullName = "Adrianss31/sottovoce",
                            versionName = "0.7.5",
                            versionCode = 30L,
                            openStream = { ByteArrayInputStream(validZip) },
                        ),
                    ),
                    passphrase = "stream-password",
                    output = out,
                    isCancelled = { ++reads >= 2 },
                )
            }
            fail("Expected CancellationException when isCancelled returns true")
        } catch (_: CancellationException) {
            // Expected
        }
    }

    @Test
    fun hasValidZipEndOfCentralDirectoryChecksCompleteAndTruncatedZips() {
        val validZip = buildSampleZip(4096)
        assertTrue(BackupArchiveCodec.hasValidZipEndOfCentralDirectory(validZip))
        assertFalse(BackupArchiveCodec.hasValidZipEndOfCentralDirectory(validZip.copyOf(validZip.size - 1)))
        assertFalse(BackupArchiveCodec.hasValidZipEndOfCentralDirectory(ByteArray(10)))
    }

    private fun buildSampleZip(payloadSize: Int): ByteArray {
        val data = ByteArray(payloadSize) { (it % 251).toByte() }
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("files/sample.bin"))
            zos.write(data)
            zos.closeEntry()
        }
        return baos.toByteArray()
    }
}
