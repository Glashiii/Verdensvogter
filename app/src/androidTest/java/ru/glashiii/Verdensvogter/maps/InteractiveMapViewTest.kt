package ru.glashiii.Verdensvogter.maps

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.InputDevice
import android.view.LayoutInflater
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.glashiii.Verdensvogter.R

@RunWith(AndroidJUnit4::class)
class InteractiveMapViewTest {
    @Test
    fun markerPlacementRequiresATapInsideTheImage() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val map = newMapView()
            map.showMap("map", Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888), emptyList())
            val added = mutableListOf<MapPosition>()
            map.onAddMarker = { added.add(it) }
            fun tap(y: Float) {
                val time = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(time, time, action, 270f, y, 0)
                    try {
                        map.onTouchEvent(event)
                    } finally {
                        event.recycle()
                    }
                }
            }
            tap(540f)
            map.placingMarker = true
            tap(50f)
            tap(540f)
            assertEquals(listOf(MapPosition(0.25, 0.5)), added)
        }
    }

    @Test
    fun tappingOverlappingMarkersSelectsTheTopmostMarkerAfterZooming() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val map = newMapView()
            val bottom = MapMarker("bottom", "map", MapPosition(0.65, 0.5), "Bottom", "")
            val top = bottom.copy(id = "top", title = "Top")
            map.showMap("map", Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888), listOf(bottom, top))
            map.zoomIn()
            map.centerOn(top.position)
            var tapped: MapMarker? = null
            map.onMarkerTapped = { tapped = it }

            val time = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(time, time, action, 540f, 540f, 0)
                try {
                    map.onTouchEvent(event)
                } finally {
                    event.recycle()
                }
            }

            assertEquals(top, tapped)
        }
    }

    @Test
    fun pinchChangesZoomWithoutStartingAMarkerEdit() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val map = newMapView()
            map.showMap("map", Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888), emptyList())
            var addingMarker = false
            map.onAddMarker = { addingMarker = true }
            assertFalse(map.canZoomOut)

            val downTime = SystemClock.uptimeMillis()
            var eventTime = downTime
            fun touch(action: Int, vararg xCoordinates: Float) {
                val pointers = Array(xCoordinates.size) { index ->
                    MotionEvent.PointerProperties().apply {
                        id = index
                        toolType = MotionEvent.TOOL_TYPE_FINGER
                    }
                }
                val coordinates = Array(xCoordinates.size) { index ->
                    MotionEvent.PointerCoords().apply {
                        x = xCoordinates[index]
                        y = 540f
                        pressure = 1f
                        size = 1f
                    }
                }
                val event = MotionEvent.obtain(
                    downTime, eventTime, action, pointers.size, pointers, coordinates,
                    0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
                )
                try {
                    map.onTouchEvent(event)
                } finally {
                    event.recycle()
                }
                eventTime += 16L
            }

            val secondPointer = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
            touch(MotionEvent.ACTION_DOWN, 480f)
            touch(MotionEvent.ACTION_POINTER_DOWN or secondPointer, 480f, 600f)
            for (spread in listOf(120f, 180f, 270f, 360f)) {
                touch(MotionEvent.ACTION_MOVE, 540f - spread, 540f + spread)
            }
            touch(MotionEvent.ACTION_POINTER_UP or secondPointer, 180f, 900f)
            touch(MotionEvent.ACTION_UP, 180f)

            assertTrue(map.canZoomOut)
            assertFalse(addingMarker)
        }
    }

    private fun newMapView(): InteractiveMapView {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val context = ContextThemeWrapper(target, R.style.Theme_Verdensvogter)
        return LayoutInflater.from(context).inflate(R.layout.activity_markdown, null)
            .findViewById<InteractiveMapView>(R.id.mapImage).apply { layout(0, 0, 1080, 1080) }
    }
}
