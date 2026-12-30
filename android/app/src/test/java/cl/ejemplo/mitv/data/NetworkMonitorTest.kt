package cl.ejemplo.mitv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkMonitorTest {
    @Test
    fun allowsStreamResolutionAndBitrateForAdaptivePlayback() {
        val parameters = trackParamsFor()

        assertEquals(Int.MAX_VALUE, parameters.maxVideoHeight)
        assertEquals(Int.MAX_VALUE, parameters.maxVideoBitrate)
    }
}
