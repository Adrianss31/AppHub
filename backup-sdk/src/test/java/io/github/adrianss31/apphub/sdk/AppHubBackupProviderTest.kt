package io.github.adrianss31.apphub.sdk

import android.content.Context
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class AppHubBackupProviderTest {

    class TestBackupProvider : AppHubBackupProvider() {
        override val killProcessOnRestore: Boolean = false
    }

    private fun createProvider(ctx: Context): AppHubBackupProvider {
        val info = ProviderInfo().apply {
            authority = "${ctx.packageName}${AppHubBackupProtocol.AUTHORITY_SUFFIX}"
        }
        return Robolectric.buildContentProvider(TestBackupProvider::class.java)
            .create(info)
            .get()
    }

    @Test
    fun pingExportAndRestoreRoundtrip() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val root = ctx.filesDir.parentFile!!

        // Seed shared_prefs, databases, files/datastore
        File(root, "shared_prefs").mkdirs()
        File(root, "shared_prefs/user_prefs.xml").writeText("<map><string name=\"k\">v1</string></map>")
        File(root, "shared_prefs/androidx.work.util.preferences.xml").writeText("ignored")

        File(root, "databases").mkdirs()
        File(root, "databases/app.db").writeBytes(byteArrayOf(1, 2, 3, 4))
        File(root, "databases/androidx.work.workdb").writeBytes(byteArrayOf(9, 9))

        File(root, "files/datastore").mkdirs()
        File(root, "files/datastore/settings.preferences_pb").writeBytes(byteArrayOf(10, 20, 30))

        val provider = createProvider(ctx)
        val authority = "${ctx.packageName}${AppHubBackupProtocol.AUTHORITY_SUFFIX}"

        // 1. Ping
        val ping = provider.call(AppHubBackupProtocol.METHOD_PING, null, null)
        assertTrue(ping.getBoolean(AppHubBackupProtocol.KEY_OK))
        assertEquals(ctx.packageName, ping.getString(AppHubBackupProtocol.KEY_PACKAGE_NAME))
        assertTrue(ping.getLong(AppHubBackupProtocol.KEY_ESTIMATED_BYTES) > 0L)

        // 2. Export
        val exportUri = Uri.parse("content://$authority/${AppHubBackupProtocol.PATH_EXPORT}")
        val zipBytes = ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(exportUri, "r")).use {
            it.readBytes()
        }
        val exportedNames = mutableSetOf<String>()
        ZipInputStream(zipBytes.inputStream()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                exportedNames += entry.name
                zis.closeEntry()
            }
        }
        assertTrue("shared_prefs/user_prefs.xml" in exportedNames)
        assertTrue("databases/app.db" in exportedNames)
        assertTrue("files/datastore/settings.preferences_pb" in exportedNames)
        assertFalse("databases/androidx.work.workdb" in exportedNames)
        assertFalse("shared_prefs/androidx.work.util.preferences.xml" in exportedNames)

        // 3. Mutate/delete data, then restore
        File(root, "shared_prefs/user_prefs.xml").writeText("<map><string name=\"k\">modified</string></map>")
        File(root, "databases/app.db-wal").writeBytes(byteArrayOf(99))
        File(root, "files/datastore/settings.preferences_pb").delete()

        val importUri = Uri.parse("content://$authority/${AppHubBackupProtocol.PATH_IMPORT}")
        ParcelFileDescriptor.AutoCloseOutputStream(provider.openFile(importUri, "w")).use { out ->
            out.write(zipBytes)
        }
        val commit = provider.call(AppHubBackupProtocol.METHOD_COMMIT_RESTORE, null, null)
        assertTrue(commit.getBoolean(AppHubBackupProtocol.KEY_OK))
        assertEquals(3, commit.getInt(AppHubBackupProtocol.KEY_FILES_RESTORED))

        assertEquals("<map><string name=\"k\">v1</string></map>", File(root, "shared_prefs/user_prefs.xml").readText())
        assertFalse(File(root, "databases/app.db-wal").exists())
        assertTrue(File(root, "files/datastore/settings.preferences_pb").exists())
    }

    @Test
    fun restoreRejectsZipSlip() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val provider = createProvider(ctx)
        val authority = "${ctx.packageName}${AppHubBackupProtocol.AUTHORITY_SUFFIX}"

        val maliciousZip = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("files/../../evil.txt"))
                zos.write("pwn".toByteArray())
                zos.closeEntry()
            }
        }.toByteArray()

        val importUri = Uri.parse("content://$authority/${AppHubBackupProtocol.PATH_IMPORT}")
        ParcelFileDescriptor.AutoCloseOutputStream(provider.openFile(importUri, "w")).use { out ->
            out.write(maliciousZip)
        }
        val commit = provider.call(AppHubBackupProtocol.METHOD_COMMIT_RESTORE, null, null)
        assertFalse(commit.getBoolean(AppHubBackupProtocol.KEY_OK))
        assertTrue(commit.getString(AppHubBackupProtocol.KEY_ERROR).orEmpty().isNotBlank())
    }
}
