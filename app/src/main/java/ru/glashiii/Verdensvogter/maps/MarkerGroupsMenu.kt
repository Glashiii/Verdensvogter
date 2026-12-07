package ru.glashiii.Verdensvogter.maps

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.LayoutInflater
import android.widget.PopupWindow
import androidx.core.view.isVisible
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.ActivityMarkdownBinding
import ru.glashiii.Verdensvogter.databinding.ViewMarkerGroupsBinding
import com.google.android.material.R as MaterialR

internal class MarkerGroupsMenu(
    inflater: LayoutInflater,
    private val binding: ActivityMarkdownBinding,
    private val mapsViewModel: MapsViewModel,
    private val collapsedGroups: Set<String>,
    private val dialogs: GroupDialogs,
    onToggleGroup: (String) -> Unit,
) {
    private val panel = ViewMarkerGroupsBinding.inflate(inflater)
    private val anchor = binding.mapGroupsButton
    private val density = anchor.resources.displayMetrics.density
    private val popup: PopupWindow
    private val tree: ContentTreeAdapter

    init {
        val shape = ShapeAppearanceModel.builder().setAllCornerSizes(20 * density).build()
        val background = MaterialShapeDrawable(shape).apply {
            fillColor = ColorStateList.valueOf(MaterialColors.getColor(anchor, MaterialR.attr.colorSurfaceContainerLow))
            setStroke(density, MaterialColors.getColor(anchor, MaterialR.attr.colorOutlineVariant))
        }
        popup = PopupWindow(panel.root, 0, 0, true).apply {
            setBackgroundDrawable(background)
            isOutsideTouchable = true
            elevation = 8 * density
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        }
        tree = ContentTreeAdapter(
            onExpand = onToggleGroup,
            onManage = { group ->
                popup.dismiss()
                dialogs.showActions(group)
            },
            onVisibility = mapsViewModel::setGroupVisible,
        )
        panel.addMarkerGroup.setOnClickListener {
            val mapId = mapsViewModel.state.value.selectedMapId ?: return@setOnClickListener
            popup.dismiss()
            dialogs.showName(R.string.group_add) { title -> mapsViewModel.createGroup(mapId, null, title) }
        }
        anchor.setOnClickListener {
            if (popup.isShowing) {
                popup.dismiss()
            } else {
                render(mapsViewModel.state.value)
                panel.markerGroupTree.adapter = tree
                popup.width = minOf((312 * density).toInt(), binding.root.width - (16 * density).toInt())
                popup.height = popupHeight()
                popup.showAsDropDown(anchor, 0, (4 * density).toInt(), Gravity.END)
            }
        }
    }

    fun dismiss() = popup.dismiss()

    fun render(state: MapsState) {
        val showGroups = binding.mapContent.isVisible && state.selectedMapId != null
        anchor.isVisible = showGroups
        anchor.isEnabled = !state.busy
        if (!showGroups) popup.dismiss()
        panel.addMarkerGroup.isEnabled = !state.busy
        tree.submit(contentRows(state.activeMapGroups, collapsed = collapsedGroups), !state.busy)
        if (popup.isShowing) {
            val height = popupHeight()
            if (height != popup.height) {
                popup.update(anchor, popup.width, height)
            }
        }
    }

    private fun popupHeight(): Int {
        val desired = ((96 + 48 * tree.count.coerceIn(1, 5)) * density).toInt()
        return minOf(desired, popup.getMaxAvailableHeight(anchor))
    }
}
