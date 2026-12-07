package ru.glashiii.Verdensvogter.maps

import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector

internal class MapGestureHandler(
    context: Context,
    private val viewport: MapViewport,
    private val onPan: () -> Unit,
    private val onZoom: () -> Unit,
    private val onTap: (Float, Float) -> Unit,
    private val onLongPress: (Float, Float) -> Unit,
) {
    private var usedMultiplePointers = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            private var lastX = 0f
            private var lastY = 0f

            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                lastX = detector.focusX
                lastY = detector.focusY
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val x = detector.focusX
                val y = detector.focusY
                viewport.scaleBy(detector.scaleFactor, lastX, lastY, x, y)
                lastX = x
                lastY = y
                onZoom()
                return true
            }
        },
    ).apply {
        isQuickScaleEnabled = false
        isStylusScaleEnabled = false
    }

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent): Boolean = true

            override fun onScroll(
                start: MotionEvent?,
                event: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                if (event.pointerCount == 1 && !scaleDetector.isInProgress) {
                    viewport.panBy(-distanceX, -distanceY)
                    onPan()
                }
                return true
            }

            override fun onSingleTapUp(event: MotionEvent): Boolean = !usedMultiplePointers

            override fun onLongPress(event: MotionEvent) {
                if (!usedMultiplePointers) this@MapGestureHandler.onLongPress(event.x, event.y)
            }
        },
    ).apply {
        setOnDoubleTapListener(null)
    }

    fun onTouchEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> usedMultiplePointers = false
            MotionEvent.ACTION_POINTER_DOWN -> usedMultiplePointers = true
        }
        scaleDetector.onTouchEvent(event)
        val handled = gestureDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP && handled) {
            onTap(event.x, event.y)
        }
    }
}
