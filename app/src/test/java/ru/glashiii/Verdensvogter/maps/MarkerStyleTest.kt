package ru.glashiii.Verdensvogter.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarkerStyleTest {
    @Test
    fun parsesRgbWithAnOptionalHashAndFormatsItCanonically() {
        val color = 0xff00a0ff.toInt()
        assertEquals(color, parseMarkerColor(" #00a0fF "))
        assertEquals(color, parseMarkerColor("00A0FF"))
        assertEquals("#00A0FF", formatMarkerColor(color))
    }

    @Test
    fun rejectsMalformedRgb() {
        for (input in listOf("", "#F0A", "#FF00A0FF", "#00G0FF", "##00A0FF", "+00A0F")) {
            assertNull(input, parseMarkerColor(input))
        }
    }
}
