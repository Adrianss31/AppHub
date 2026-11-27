package io.github.adrianss31.apphub.github

object VersionComparator {

    fun normalize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('+')
            .substringBefore('-')
            .trim()
    }

    /**
     * Returns > 0 if [remote] is newer than [installed], 0 if equal, < 0 if older.
     */
    fun compare(remote: String?, installed: String?): Int {
        val rNorm = normalize(remote)
        val iNorm = normalize(installed)
        if (rNorm.isEmpty() && iNorm.isEmpty()) return 0
        if (rNorm.isEmpty()) return -1
        if (iNorm.isEmpty()) return 1

        val rParts = parseParts(rNorm)
        val iParts = parseParts(iNorm)
        if (rParts != null && iParts != null) {
            val maxLen = maxOf(rParts.size, iParts.size)
            for (idx in 0 until maxLen) {
                val r = rParts.getOrElse(idx) { 0L }
                val i = iParts.getOrElse(idx) { 0L }
                if (r != i) return r.compareTo(i)
            }
            return 0
        }
        return rNorm.compareTo(iNorm, ignoreCase = true)
    }

    fun isUpdateAvailable(remote: String?, installed: String?): Boolean {
        if (remote.isNullOrBlank() || installed.isNullOrBlank()) return false
        return compare(remote, installed) > 0
    }

    private fun parseParts(normalized: String): List<Long>? {
        val segments = normalized.split('.')
        if (segments.isEmpty()) return null
        val nums = mutableListOf<Long>()
        for (seg in segments) {
            val digits = seg.takeWhile { it.isDigit() }
            if (digits.isEmpty()) return null
            nums += digits.toLongOrNull() ?: return null
        }
        return nums
    }
}
