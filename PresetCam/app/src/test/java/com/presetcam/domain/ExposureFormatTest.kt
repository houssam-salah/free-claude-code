package com.presetcam.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ExposureFormatTest {
    @Test
    fun `shutter formats fractions and seconds`() {
        assertEquals("1/1000", ExposureFormat.shutter(1_000_000L))
        assertEquals("1/125", ExposureFormat.shutter(8_000_000L))
        assertEquals("1/48", ExposureFormat.shutter(20_833_333L))
        assertEquals("0.5s", ExposureFormat.shutter(500_000_000L))
        assertEquals("2s", ExposureFormat.shutter(2_000_000_000L))
    }

    @Test
    fun `ev formats thirds`() {
        assertEquals("±0", ExposureFormat.ev(0))
        assertEquals("+1", ExposureFormat.ev(3))
        assertEquals("−1/3", ExposureFormat.ev(-1))
        assertEquals("+1 2/3", ExposureFormat.ev(5))
        assertEquals("−2 1/3", ExposureFormat.ev(-7))
    }

    @Test
    fun `shutter stops are sorted fast to slow`() {
        assertEquals(ExposureFormat.SHUTTER_STOPS_NANOS.sorted(), ExposureFormat.SHUTTER_STOPS_NANOS)
    }
}
