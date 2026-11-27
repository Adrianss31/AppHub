package io.github.adrianss31.apphub.backup

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AutoBackupScheduleTest {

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
}
