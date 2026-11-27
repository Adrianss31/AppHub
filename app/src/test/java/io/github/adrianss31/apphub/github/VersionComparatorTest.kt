package io.github.adrianss31.apphub.github

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {

    @Test
    fun comparesSemanticVersionsCorrectly() {
        assertTrue(VersionComparator.isUpdateAvailable("v1.2.1", "1.2.0"))
        assertTrue(VersionComparator.isUpdateAvailable("v1.3.1", "1.3"))
        assertTrue(VersionComparator.isUpdateAvailable("v1.0.24", "1.0.23"))
        assertFalse(VersionComparator.isUpdateAvailable("v1.7.1", "1.7.1"))
        assertFalse(VersionComparator.isUpdateAvailable("v1.7.0", "1.7.1"))
    }
}
