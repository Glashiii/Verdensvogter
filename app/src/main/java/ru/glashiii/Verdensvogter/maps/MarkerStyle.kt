package ru.glashiii.Verdensvogter.maps

import android.graphics.Bitmap
import androidx.annotation.StringRes
import ru.glashiii.Verdensvogter.R
import java.util.Locale

internal data class CustomMarkerIcon(val id: String, val title: String, val bitmap: Bitmap)

internal enum class MarkerShape(@get:StringRes val label: Int) {
    CIRCLE(R.string.marker_shape_circle),
    SQUARE(R.string.marker_shape_square),
    DIAMOND(R.string.marker_shape_diamond),
    TRIANGLE(R.string.marker_shape_triangle),
}

private val hexRgb = Regex("[0-9a-fA-F]{6}")

internal fun parseMarkerColor(input: String): Int? {
    val rgb = input.trim().removePrefix("#")
    return if (hexRgb.matches(rgb)) rgb.toInt(16) or 0xff000000.toInt() else null
}

internal fun formatMarkerColor(color: Int): String =
    String.format(Locale.ROOT, "#%06X", color and 0xffffff)
