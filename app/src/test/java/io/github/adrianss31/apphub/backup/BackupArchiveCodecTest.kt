package io.github.adrianss31.apphub.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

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
}
