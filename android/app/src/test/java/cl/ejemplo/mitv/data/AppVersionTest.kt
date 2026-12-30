package cl.ejemplo.mitv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionTest {
    @Test
    fun parsesTagsAndComparesNumericVersions() {
        val current = AppVersion.parse("1.0")!!
        val sameRelease = AppVersion.parse("v1.0-test")!!
        val nextRelease = AppVersion.parse("v1.1.0")!!

        assertEquals(0, AppVersion.compare(sameRelease, current))
        assertTrue(AppVersion.compare(nextRelease, current) > 0)
    }

    @Test
    fun rejectsNonVersionTags() {
        assertNull(AppVersion.parse("latest"))
    }
}
