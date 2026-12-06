package ru.glashiii.Verdensvogter.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MapViewportTest {
    @Test
    fun fitsMapAndIgnoresTouchesInTheMargins() {
        val viewport = MapViewport()
        viewport.resize(width = 1000, height = 800, imageWidth = 2000, imageHeight = 1000)

        assertNull(viewport.positionAt(500f, 100f))
        assertEquals(MapPosition(0.25, 0.25), viewport.positionAt(250f, 275f))
        assertEquals(MapPosition(1.0, 1.0), viewport.positionAt(1000f, 650f))
    }

    @Test
    fun sameMapPointFollowsThePinchFocusAndPan() {
        val viewport = MapViewport()
        viewport.resize(width = 1000, height = 800, imageWidth = 2000, imageHeight = 1000)
        val marker = checkNotNull(viewport.positionAt(400f, 350f))

        viewport.scaleBy(2f, fromX = 400f, fromY = 350f, toX = 450f, toY = 360f)
        assertEquals(450f, viewport.screenX(marker), 0.001f)
        assertEquals(360f, viewport.screenY(marker), 0.001f)

        viewport.panBy(-80f, 35f)
        assertEquals(370f, viewport.screenX(marker), 0.001f)
        assertEquals(395f, viewport.screenY(marker), 0.001f)
    }

    @Test
    fun clampsPanningAndKeepsTheCameraPointOnResize() {
        val viewport = MapViewport()
        viewport.resize(width = 1000, height = 1600, imageWidth = 2000, imageHeight = 1000)
        viewport.scaleBy(4f, fromX = 500f, fromY = 800f)

        viewport.panBy(10000f, -10000f)
        assertEquals(0.0, viewport.left, 0.001)
        assertEquals(1600.0, viewport.top + viewport.imageHeight, 0.001)

        val center = MapPosition(0.63, 0.55)
        viewport.centerOn(center)
        viewport.resize(width = 1600, height = 1000, imageWidth = 2000, imageHeight = 1000)
        assertEquals(4f, viewport.zoom, 0f)
        assertEquals(800f, viewport.screenX(center), 0.001f)
        assertEquals(500f, viewport.screenY(center), 0.001f)
    }
}
