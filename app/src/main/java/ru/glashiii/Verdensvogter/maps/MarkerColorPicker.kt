package ru.glashiii.Verdensvogter.maps

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.SeekBar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.DialogMarkerColorBinding
import kotlin.math.roundToInt

internal fun showMarkerColorPicker(context: Context, initialColor: Int, onSelect: (Int) -> Unit) {
    val builder = MaterialAlertDialogBuilder(context)
    val binding = DialogMarkerColorBinding.inflate(LayoutInflater.from(builder.context))
    val initialHsv = FloatArray(3)
    Color.colorToHSV(initialColor, initialHsv)
    binding.markerColorGradient.setColor(initialColor)
    binding.markerHexSample.text = formatMarkerColor(initialColor)
    binding.markerColorGradient.onColorChanged = { binding.markerHexSample.text = formatMarkerColor(it) }
    binding.markerHue.progressDrawable = GradientDrawable(
        GradientDrawable.Orientation.LEFT_RIGHT,
        intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED),
    )
    binding.markerHue.progress = initialHsv[0].roundToInt().coerceAtMost(359)
    binding.markerHue.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(view: SeekBar, progress: Int, fromUser: Boolean) {
            binding.markerColorGradient.setHue(progress.toFloat())
        }

        override fun onStartTrackingTouch(view: SeekBar) = Unit
        override fun onStopTrackingTouch(view: SeekBar) = Unit
    })
    builder.setTitle(R.string.marker_color_picker)
        .setView(binding.root)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.marker_use_color) { _, _ -> onSelect(binding.markerColorGradient.color) }
        .show()
}

internal class MarkerColorGradient(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val hsv = floatArrayOf(0f, 1f, 1f)
    private val bounds = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density
    private var saturationGradient: Shader? = null
    private var brightnessGradient: Shader? = null

    val color: Int get() = Color.HSVToColor(hsv)
    var onColorChanged: ((Int) -> Unit)? = null

    fun setColor(color: Int) {
        Color.colorToHSV(color, hsv)
        updateSaturationGradient()
        invalidate()
    }

    fun setHue(hue: Float) {
        hsv[0] = hue
        updateSaturationGradient()
        notifyColorChanged()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        val inset = 9 * density
        bounds.set(inset, inset, width - inset, height - inset)
        if (bounds.isEmpty) return
        brightnessGradient = LinearGradient(
            0f, bounds.top, 0f, bounds.bottom, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP,
        )
        updateSaturationGradient()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (bounds.isEmpty) return
        paint.shader = saturationGradient
        canvas.drawRect(bounds, paint)
        paint.shader = brightnessGradient
        canvas.drawRect(bounds, paint)
        paint.shader = null
        val x = bounds.left + hsv[1] * bounds.width()
        val y = bounds.top + (1f - hsv[2]) * bounds.height()
        paint.color = Color.BLACK
        canvas.drawCircle(x, y, 7 * density, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(x, y, 6 * density, paint)
        paint.color = color
        canvas.drawCircle(x, y, 4 * density, paint)
        paint.color = Color.BLACK
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (bounds.isEmpty) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                hsv[1] = ((event.x - bounds.left) / bounds.width()).coerceIn(0f, 1f)
                hsv[2] = (1f - (event.y - bounds.top) / bounds.height()).coerceIn(0f, 1f)
                notifyColorChanged()
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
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

    private fun updateSaturationGradient() {
        if (bounds.isEmpty) return
        val fullHue = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        saturationGradient = LinearGradient(
            bounds.left, 0f, bounds.right, 0f, Color.WHITE, fullHue, Shader.TileMode.CLAMP,
        )
    }

    private fun notifyColorChanged() {
        invalidate()
        onColorChanged?.invoke(color)
    }
}
