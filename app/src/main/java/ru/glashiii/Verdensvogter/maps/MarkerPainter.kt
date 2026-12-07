package ru.glashiii.Verdensvogter.maps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.util.AttributeSet
import android.util.LruCache
import android.view.View
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import androidx.appcompat.R as AppCompatR
import com.google.android.material.R as MaterialR

internal class MarkerPainter(view: View) {
    val radius = 11 * view.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val iconBounds = RectF()
    private val iconPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val tints = LruCache<Int, PorterDuffColorFilter>(16)
    private val defaultColor = MaterialColors.getColor(view, AppCompatR.attr.colorPrimary)
    private val defaultOutline = MaterialColors.getColor(view, MaterialR.attr.colorSurface)

    fun draw(canvas: Canvas, x: Float, y: Float, shape: MarkerShape, color: Int?, icon: Bitmap?) {
        if (icon != null) {
            val scale = radius / maxOf(icon.width, icon.height)
            val halfWidth = icon.width * scale
            val halfHeight = icon.height * scale
            iconBounds.set(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight)
            iconPaint.colorFilter = color?.let {
                tints.get(it) ?: PorterDuffColorFilter(it, PorterDuff.Mode.SRC_IN).also { tint -> tints.put(it, tint) }
            }
            canvas.drawBitmap(icon, null, iconBounds, iconPaint)
            return
        }
        val outline = when {
            color == null -> defaultOutline
            ColorUtils.calculateLuminance(color) > 0.179 -> Color.BLACK
            else -> Color.WHITE
        }
        paint.color = outline
        drawShape(canvas, x, y, radius, shape)
        paint.color = color ?: defaultColor
        drawShape(canvas, x, y, radius * (9f / 11f), shape)
        paint.color = outline
        canvas.drawCircle(x, y, radius * (3f / 11f), paint)
    }

    private fun drawShape(canvas: Canvas, x: Float, y: Float, radius: Float, shape: MarkerShape) {
        when (shape) {
            MarkerShape.CIRCLE -> canvas.drawCircle(x, y, radius, paint)
            MarkerShape.SQUARE -> canvas.drawRect(x - radius, y - radius, x + radius, y + radius, paint)
            MarkerShape.DIAMOND -> {
                path.rewind()
                path.moveTo(x, y - radius)
                path.lineTo(x + radius, y)
                path.lineTo(x, y + radius)
                path.lineTo(x - radius, y)
                path.close()
                canvas.drawPath(path, paint)
            }
            MarkerShape.TRIANGLE -> {
                path.rewind()
                path.moveTo(x, y - radius)
                path.lineTo(x + radius, y + radius)
                path.lineTo(x - radius, y + radius)
                path.close()
                canvas.drawPath(path, paint)
            }
        }
    }
}

internal class MarkerPreviewView(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val painter = MarkerPainter(this)
    private var shape = MarkerShape.CIRCLE
    private var color: Int? = null
    private var icon: Bitmap? = null

    fun show(shape: MarkerShape, color: Int?, icon: Bitmap?) {
        this.shape = shape
        this.color = color
        this.icon = icon
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        painter.draw(canvas, width / 2f, height / 2f, shape, color, icon)
    }
}
