package ru.glashiii.Verdensvogter.maps

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.InputDevice
import android.view.LayoutInflater
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.glashiii.Verdensvogter.R

@RunWith(AndroidJUnit4::class)
class InteractiveMapViewTest {
    @Test
    fun pinchChangesZoomWithoutStartingAMarkerEdit() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = ContextThemeWrapper(instrumentation.targetContext, R.style.Theme_Verdensvogter)
            val map = LayoutInflater.from(context).inflate(R.layout.activity_markdown, null)
                .findViewById<InteractiveMapView>(R.id.mapImage)
            map.layout(0, 0, 1080, 1080)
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
}
