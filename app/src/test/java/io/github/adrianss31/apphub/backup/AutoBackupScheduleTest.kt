package io.github.adrianss31.apphub.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AutoBackupScheduleTest {

    private data class FakeDoc(val name: String, val lastModified: Long)

    @Test
    fun computeInitialDelayTargetsSameDayWhenInFuture() {
        val zone = TimeZone.getTimeZone("UTC")
        val now = Calendar.getInstance(zone).apply {
            set(2026, Calendar.NOVEMBER, 27, 1, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val delay = AutoBackupWorker.computeInitialDelayMillis(now, hour = 3, minute = 0, zone = zone)
        assertEquals(2 * 60 * 60 * 1000L, delay)
    }

    @Test
    fun computeInitialDelayWrapsToNextDayWhenPassed() {
        val zone = TimeZone.getTimeZone("UTC")
        val now = Calendar.getInstance(zone).apply {
            set(2026, Calendar.NOVEMBER, 27, 14, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val delay = AutoBackupWorker.computeInitialDelayMillis(now, hour = 3, minute = 0, zone = zone)
        assertEquals(13 * 60 * 60 * 1000L, delay)
    }

    @Test
    fun tempAndCompletedFileClassifiersAreDisjoint() {
        assertTrue(AutoBackupWorker.isAutoBackupTempFile("apphub-auto-20261202-085155.apphub.tmp"))
        assertFalse(AutoBackupWorker.isCompletedAutoBackupFile("apphub-auto-20261202-085155.apphub.tmp"))

        assertTrue(AutoBackupWorker.isCompletedAutoBackupFile("apphub-auto-20261129-232236.apphub"))
        assertFalse(AutoBackupWorker.isAutoBackupTempFile("apphub-auto-20261129-232236.apphub"))

        assertFalse(AutoBackupWorker.isCompletedAutoBackupFile("manual-backup.apphub"))
        assertFalse(AutoBackupWorker.isAutoBackupTempFile("manual-backup.apphub.tmp"))
        assertFalse(AutoBackupWorker.isCompletedAutoBackupFile(null))
    }

    @Test
    fun retentionIgnoresTempAndManualFilesAndPrunesOnlyOldestCompleted() {
        val docs = listOf(
            FakeDoc("apphub-auto-20261128-030000.apphub", 1000L),
            FakeDoc("apphub-auto-20261129-232236.apphub", 2000L),
            FakeDoc("apphub-auto-20261202-085155.apphub.tmp", 3000L),
            FakeDoc("apphub-auto-20261202-085829.apphub", 4000L),
            FakeDoc("manual-export.apphub", 5000L),
        )

        val expired = AutoBackupWorker.selectExpiredAutoBackups(
            files = docs,
            keepCount = 2,
            nameOf = { it.name },
            lastModifiedOf = { it.lastModified },
        )

        assertEquals(listOf("apphub-auto-20261128-030000.apphub"), expired.map { it.name })
    }

    @Test
    fun retentionAlwaysKeepsAtLeastOneBackupEvenIfKeepCountIsZero() {
        val docs = listOf(
            FakeDoc("apphub-auto-20261129-232236.apphub", 2000L),
            FakeDoc("apphub-auto-20261202-085829.apphub", 4000L),
        )

        val expired = AutoBackupWorker.selectExpiredAutoBackups(
            files = docs,
            keepCount = 0,
            nameOf = { it.name },
            lastModifiedOf = { it.lastModified },
        )

        assertEquals(listOf("apphub-auto-20261129-232236.apphub"), expired.map { it.name })
    }
}
