package de.meshcore.pocketmonitor

import de.meshcore.pocketmonitor.ui.snrBarCount
import org.junit.Assert.assertEquals
import org.junit.Test

class SnrBarsTest {
    @Test
    fun thresholdsIncludeTheirUpperBound() {
        assertEquals(0, snrBarCount(null))
        assertEquals(0, snrBarCount(Double.NaN))
        assertEquals(1, snrBarCount(-3.25))
        assertEquals(1, snrBarCount(-3.0))
        assertEquals(2, snrBarCount(-2.75))
        assertEquals(2, snrBarCount(0.0))
        assertEquals(3, snrBarCount(0.25))
    }
}
