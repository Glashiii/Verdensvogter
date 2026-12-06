package ru.glashiii.Verdensvogter.maps

import kotlin.math.min

internal class MapViewport {
    private var width = 0
    private var height = 0
    private var fittedWidth = 0.0
    private var fittedHeight = 0.0

    var zoom = MIN_ZOOM
        private set
    var center = MapPosition(0.5, 0.5)
        private set

    val imageWidth: Double get() = fittedWidth * zoom
    val imageHeight: Double get() = fittedHeight * zoom
    val left: Double get() = width / 2.0 - center.x * imageWidth
    val top: Double get() = height / 2.0 - center.y * imageHeight
    val hasImage: Boolean get() = fittedWidth > 0.0 && fittedHeight > 0.0

    fun resize(width: Int, height: Int, imageWidth: Int, imageHeight: Int) {
        this.width = width
        this.height = height
        val fit = if (imageWidth > 0 && imageHeight > 0) {
            min(width.toDouble() / imageWidth, height.toDouble() / imageHeight)
        } else {
            0.0
        }
        fittedWidth = imageWidth * fit
        fittedHeight = imageHeight * fit
        centerOn(center)
    }

    fun positionAt(x: Float, y: Float): MapPosition? {
        if (!hasImage) return null
        val imageX = (x - left) / imageWidth
        val imageY = (y - top) / imageHeight
        return if (imageX in 0.0..1.0 && imageY in 0.0..1.0) {
            MapPosition(imageX, imageY)
        } else {
            null
        }
    }

    fun screenX(position: MapPosition): Float = (left + position.x * imageWidth).toFloat()

    fun screenY(position: MapPosition): Float = (top + position.y * imageHeight).toFloat()

    fun panBy(dx: Float, dy: Float) {
        if (!hasImage) return
        moveCenter(center.x - dx / imageWidth, center.y - dy / imageHeight)
    }

    fun scaleBy(
        factor: Float,
        fromX: Float,
        fromY: Float,
        toX: Float = fromX,
        toY: Float = fromY,
    ) {
        if (!hasImage || !factor.isFinite() || factor <= 0f) return
        // Keep the same point of the map under the moving pinch focus.
        val imageX = (fromX - left) / imageWidth
        val imageY = (fromY - top) / imageHeight
        zoom = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        moveCenter(
            imageX - (toX - width / 2.0) / imageWidth,
            imageY - (toY - height / 2.0) / imageHeight,
        )
    }

    fun centerOn(position: MapPosition) {
        if (hasImage) moveCenter(position.x, position.y)
    }

    fun restore(zoom: Float, center: MapPosition) {
        this.zoom = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        this.center = center
        centerOn(center)
    }

    fun reset() = restore(MIN_ZOOM, MapPosition(0.5, 0.5))

    private fun moveCenter(x: Double, y: Double) {
        val insetX = min(0.5, width / (2 * imageWidth))
        val insetY = min(0.5, height / (2 * imageHeight))
        center = MapPosition(x.coerceIn(insetX, 1 - insetX), y.coerceIn(insetY, 1 - insetY))
    }

    companion object {
        const val MIN_ZOOM = 1f
        const val MAX_ZOOM = 8f
    }
}
