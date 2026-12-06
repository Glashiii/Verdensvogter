package ru.glashiii.Verdensvogter.maps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.os.Parcelable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.core.os.BundleCompat
import androidx.core.view.ViewCompat
import com.google.android.material.color.MaterialColors
import ru.glashiii.Verdensvogter.R
import androidx.appcompat.R as AppCompatR
import com.google.android.material.R as MaterialR

internal class InteractiveMapView(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val viewport = MapViewport()
    private val imageBounds = RectF()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private val pinRadius = 11 * density
    private val hitRadius = 24 * density
    private val pinColor = MaterialColors.getColor(this, AppCompatR.attr.colorPrimary)
    private val pinOutline = MaterialColors.getColor(this, MaterialR.attr.colorSurface)

    private var mapId: String? = null
    private var bitmap: Bitmap? = null
    private var markers: List<MapMarker> = emptyList()
    private var restoredCamera: Bundle? = null
    private var usedMultiplePointers = false

    var onMarkerTapped: ((MapMarker) -> Unit)? = null
    var onAddMarker: ((MapPosition) -> Unit)? = null
    var onZoomChanged: (() -> Unit)? = null

    val canZoomIn: Boolean get() = viewport.zoom < MapViewport.MAX_ZOOM
    val canZoomOut: Boolean get() = viewport.zoom > MapViewport.MIN_ZOOM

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
                redrawZoom()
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
                    invalidate()
                }
                return true
            }

            override fun onSingleTapUp(event: MotionEvent): Boolean = !usedMultiplePointers

            override fun onLongPress(event: MotionEvent) {
                if (usedMultiplePointers || !isEnabled) return
                val position = viewport.positionAt(event.x, event.y) ?: return
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onAddMarker?.invoke(position)
            }
        },
    ).apply {
        setOnDoubleTapListener(null)
    }

    init {
        ViewCompat.addAccessibilityAction(this, context.getString(R.string.marker_add_at_center)) { _, _ ->
            val addMarker = onAddMarker
            if (isEnabled && viewport.hasImage && addMarker != null) {
                addMarker(viewport.center)
                true
            } else {
                false
            }
        }
    }

    fun showMap(id: String?, image: Bitmap?, markers: List<MapMarker>) {
        val changedMap = mapId != id
        val changedImage = bitmap !== image
        mapId = id
        bitmap = image
        this.markers = markers
        if (changedMap) viewport.reset()
        if (changedMap || changedImage) {
            updateViewport()
        } else {
            invalidate()
        }
    }

    fun zoomIn() = zoomBy(ZOOM_STEP)

    fun zoomOut() = zoomBy(1f / ZOOM_STEP)

    fun resetZoom() {
        viewport.reset()
        redrawZoom()
    }

    fun centerOn(position: MapPosition) {
        viewport.centerOn(position)
        invalidate()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        updateViewport()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val image = bitmap ?: return
        if (!viewport.hasImage) return
        val left = viewport.left
        val top = viewport.top
        imageBounds.set(
            left.toFloat(),
            top.toFloat(),
            (left + viewport.imageWidth).toFloat(),
            (top + viewport.imageHeight).toFloat(),
        )
        canvas.drawBitmap(image, null, imageBounds, bitmapPaint)

        for (marker in markers) {
            val x = viewport.screenX(marker.position)
            val y = viewport.screenY(marker.position)
            if (!pinIsVisible(x, y)) continue
            pinPaint.color = pinOutline
            canvas.drawCircle(x, y, pinRadius, pinPaint)
            pinPaint.color = pinColor
            canvas.drawCircle(x, y, pinRadius - 2 * density, pinPaint)
            pinPaint.color = pinOutline
            canvas.drawCircle(x, y, 3 * density, pinPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || !viewport.hasImage) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                usedMultiplePointers = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> usedMultiplePointers = true
        }
        scaleDetector.onTouchEvent(event)
        val handled = gestureDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP && handled) {
            findMarker(event.x, event.y)?.let { marker ->
                performClick()
                onMarkerTapped?.invoke(marker)
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onSaveInstanceState(): Parcelable = Bundle().apply {
        putParcelable(SUPER_STATE, super.onSaveInstanceState())
        val savedCamera = restoredCamera ?: mapId?.let { id ->
            Bundle().apply {
                putString(CAMERA_MAP_ID, id)
                putFloat(CAMERA_ZOOM, viewport.zoom)
                putDouble(CAMERA_X, viewport.center.x)
                putDouble(CAMERA_Y, viewport.center.y)
            }
        }
        putBundle(CAMERA, savedCamera)
    }

    override fun onRestoreInstanceState(state: Parcelable?) {
        if (state !is Bundle) {
            super.onRestoreInstanceState(state)
            return
        }
        super.onRestoreInstanceState(BundleCompat.getParcelable(state, SUPER_STATE, Parcelable::class.java))
        restoredCamera = state.getBundle(CAMERA)
        updateViewport()
    }

    private fun pinIsVisible(x: Float, y: Float): Boolean =
        x > -pinRadius && y > -pinRadius && x < width + pinRadius && y < height + pinRadius

    private fun findMarker(x: Float, y: Float): MapMarker? {
        var closest: MapMarker? = null
        var bestDistance = hitRadius * hitRadius
        for (marker in markers) {
            val markerX = viewport.screenX(marker.position)
            val markerY = viewport.screenY(marker.position)
            if (!pinIsVisible(markerX, markerY)) continue
            val dx = x - markerX
            val dy = y - markerY
            val distance = dx * dx + dy * dy
            if (distance <= bestDistance) {
                closest = marker
                bestDistance = distance
            }
        }
        return closest
    }

    private fun zoomBy(factor: Float) {
        viewport.scaleBy(factor, width / 2f, height / 2f)
        redrawZoom()
    }

    private fun updateViewport() {
        viewport.resize(width, height, bitmap?.width ?: 0, bitmap?.height ?: 0)
        val camera = restoredCamera
        if (camera != null && viewport.hasImage) {
            if (camera.getString(CAMERA_MAP_ID) == mapId) {
                viewport.restore(
                    camera.getFloat(CAMERA_ZOOM, MapViewport.MIN_ZOOM),
                    MapPosition(camera.getDouble(CAMERA_X, 0.5), camera.getDouble(CAMERA_Y, 0.5)),
                )
            }
            restoredCamera = null
        }
        redrawZoom()
    }

    private fun redrawZoom() {
        invalidate()
        onZoomChanged?.invoke()
    }

    private companion object {
        const val ZOOM_STEP = 1.5f
        const val SUPER_STATE = "super_state"
        const val CAMERA = "camera"
        const val CAMERA_MAP_ID = "map_id"
        const val CAMERA_ZOOM = "zoom"
        const val CAMERA_X = "x"
        const val CAMERA_Y = "y"
    }
}
