package ru.glashiii.Verdensvogter.maps

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

internal class MapRenderer(private val view: View, private val viewport: MapViewport) {
    private val imageBounds = RectF()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val markerPainter = MarkerPainter(view)
    private val hitRadius = 24 * view.resources.displayMetrics.density

    fun draw(
        canvas: Canvas,
        image: Bitmap,
        markers: List<MapMarker>,
        customIcons: Map<String, CustomMarkerIcon>,
    ) {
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
            markerPainter.draw(canvas, x, y, marker.shape, marker.color, customIcons[marker.customIconId]?.bitmap)
        }
    }

    fun findMarker(markers: List<MapMarker>, x: Float, y: Float): MapMarker? {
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

    private fun pinIsVisible(x: Float, y: Float): Boolean {
        val radius = markerPainter.radius
        return x > -radius && y > -radius && x < view.width + radius && y < view.height + radius
    }
}
