package ru.glashiii.Verdensvogter.maps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Parcelable
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.os.BundleCompat
import androidx.core.view.ViewCompat
import ru.glashiii.Verdensvogter.R

internal class InteractiveMapView(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val viewport = MapViewport()
    private val renderer = MapRenderer(this, viewport)

    private var mapId: String? = null
    private var bitmap: Bitmap? = null
    private var markers: List<MapMarker> = emptyList()
    private var customIcons: Map<String, CustomMarkerIcon> = emptyMap()
    private var restoredCamera: Bundle? = null

    var placingMarker = false
    var onMarkerTapped: ((MapMarker) -> Unit)? = null
    var onAddMarker: ((MapPosition) -> Unit)? = null
    var onZoomChanged: (() -> Unit)? = null

    val canZoomIn: Boolean get() = viewport.zoom < MapViewport.MAX_ZOOM
    val canZoomOut: Boolean get() = viewport.zoom > MapViewport.MIN_ZOOM

    private val gestures = MapGestureHandler(
        context,
        viewport,
        onPan = ::invalidate,
        onZoom = ::redrawZoom,
        onTap = ::handleTap,
        onLongPress = ::handleLongPress,
    )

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

    fun showMap(
        id: String?,
        image: Bitmap?,
        markers: List<MapMarker>,
        customIcons: Map<String, CustomMarkerIcon> = emptyMap(),
    ) {
        val changedMap = mapId != id
        val changedImage = bitmap !== image
        mapId = id
        bitmap = image
        this.markers = markers
        this.customIcons = customIcons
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
        renderer.draw(canvas, image, markers, customIcons)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || !viewport.hasImage) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        gestures.onTouchEvent(event)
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

    private fun handleTap(x: Float, y: Float) {
        if (placingMarker) {
            val position = viewport.positionAt(x, y) ?: return
            performClick()
            onAddMarker?.invoke(position)
            return
        }
        val marker = renderer.findMarker(markers, x, y) ?: return
        performClick()
        onMarkerTapped?.invoke(marker)
    }

    private fun handleLongPress(x: Float, y: Float) {
        if (!isEnabled) return
        val position = viewport.positionAt(x, y) ?: return
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onAddMarker?.invoke(position)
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
