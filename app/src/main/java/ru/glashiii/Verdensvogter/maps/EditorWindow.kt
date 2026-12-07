package ru.glashiii.Verdensvogter.maps

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.R as MaterialR

internal fun AlertDialog.fitEditorWindow(
    hideKeyboardOnOpen: Boolean = false,
    canCancel: () -> Boolean = { true },
) {
    val window = window ?: return
    val initialState = if (hideKeyboardOnOpen) {
        WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
    } else {
        WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
    }

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        window.setSoftInputMode(initialState or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        return
    }

    val container = window.findViewById<ViewGroup>(android.R.id.content)
    val panel = container.getChildAt(0) ?: return
    val density = context.resources.displayMetrics.density
    val margin = (16 * density).toInt()
    val maxWidth = (440 * density).toInt()
    val cardShape = ShapeAppearanceModel.builder().setAllCornerSizes(24 * density).build()
    panel.background = MaterialShapeDrawable(cardShape).apply {
        fillColor = ColorStateList.valueOf(MaterialColors.getColor(panel, MaterialR.attr.colorSurfaceContainerHigh))
    }
    panel.isClickable = true
    val overlay = FrameLayout(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnClickListener { if (canCancel()) cancel() }
    }

    // Keep the window in place while the scrollable panel fits above the IME.
    container.removeView(panel)
    container.addView(overlay, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    overlay.addView(
        panel,
        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
    )
    window.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
    WindowCompat.setDecorFitsSystemWindows(window, false)
    window.setSoftInputMode(initialState or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
    window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    ViewCompat.setOnApplyWindowInsetsListener(overlay) { view, insets ->
        val safe = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime(),
        )
        val windowWidth = window.windowManager.currentWindowMetrics.bounds.width()
        val horizontal = maxOf(margin, (windowWidth - safe.left - safe.right - maxWidth) / 2)
        view.updatePadding(
            left = safe.left + horizontal,
            top = safe.top + margin,
            right = safe.right + horizontal,
            bottom = safe.bottom + margin,
        )
        WindowInsetsCompat.CONSUMED
    }
    ViewCompat.requestApplyInsets(overlay)
}
