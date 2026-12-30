package cl.ejemplo.mitv

import cl.ejemplo.mitv.data.AppUpdateManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {
    @Test
    fun comparesReleaseVersionsWithoutTreatingOlderTagsAsUpdates() {
        assertTrue(AppUpdateManager.isVersionNewer("v1.2", "1.1"))
        assertTrue(AppUpdateManager.isVersionNewer("v2.0.1", "1.9.9"))
        assertFalse(AppUpdateManager.isVersionNewer("v1.0-test", "1.1"))
        assertFalse(AppUpdateManager.isVersionNewer("v1.1", "1.1"))
    }
}
