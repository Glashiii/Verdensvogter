package ru.glashiii.Verdensvogter.maps

import android.app.Dialog
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withStarted
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.DialogMarkerEditorBinding
import androidx.appcompat.R as AppCompatR

internal class MarkerEditorDialog : DialogFragment() {
    private var linkedMapId: String? = null
    private var linkedArticleId: String? = null
    private var groupId: String? = null
    private var shape = MarkerShape.CIRCLE
    private val customIconId = MutableStateFlow<String?>(null)
    private val maps by lazy { ViewModelProvider(requireActivity())[MapsViewModel::class.java] }
    private val submission by lazy { ViewModelProvider(this)[Submission::class.java] }
    private val selectIcon = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) submission.iconImport.value = maps.importCustomIcon(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = savedInstanceState ?: requireArguments()
        linkedMapId = state.getString(LINKED_MAP_ID)
        linkedArticleId = state.getString(LINKED_ARTICLE_ID)
        groupId = state.getString(GROUP_ID)
        shape = state.getString(SHAPE)?.let(MarkerShape::valueOf) ?: MarkerShape.CIRCLE
        customIconId.value = state.getString(CUSTOM_ICON_ID)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(LINKED_MAP_ID, linkedMapId)
        outState.putString(LINKED_ARTICLE_ID, linkedArticleId)
        outState.putString(GROUP_ID, groupId)
        outState.putString(SHAPE, shape.name)
        outState.putString(CUSTOM_ICON_ID, customIconId.value)
    }

    class Submission : ViewModel() {
        var pending: Deferred<Boolean>? = null
        val iconImport = MutableStateFlow<Deferred<String?>?>(null)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val arguments = requireArguments()
        val original = MapMarker(
            id = checkNotNull(arguments.getString(MARKER_ID)),
            mapId = checkNotNull(arguments.getString(MAP_ID)),
            position = MapPosition(arguments.getDouble(X), arguments.getDouble(Y)),
            title = arguments.getString(TITLE).orEmpty(),
            description = arguments.getString(DESCRIPTION).orEmpty(),
        )
        val binding = DialogMarkerEditorBinding.inflate(layoutInflater)
        binding.markerTitle.setText(original.title)
        binding.markerDescription.setText(original.description)
        binding.markerInsertLink.setOnClickListener {
            binding.markerDescription.insertArticleLink(maps.state.value.articles)
        }
        binding.markerColor.setText(arguments.getString(COLOR).orEmpty())
        fun updatePreview() {
            val icon = maps.state.value.customIcons[customIconId.value]
            binding.markerShape.text = getString(R.string.marker_shape, icon?.title ?: getString(shape.label))
            binding.markerStylePreview.show(shape, parseMarkerColor(binding.markerColor.text.toString()), icon?.bitmap)
            binding.markerColorLayout.helperText = getString(
                if (icon == null) R.string.marker_color_default else R.string.marker_icon_color_default,
            )
        }
        binding.markerColor.doAfterTextChanged {
            binding.markerColorLayout.error = null
            updatePreview()
        }
        updatePreview()
        binding.markerShape.setOnClickListener {
            val shapes = MarkerShape.entries
            val icons = maps.state.value.customIcons.values.toList()
            val selected = if (customIconId.value == null) shape.ordinal
                else icons.indexOfFirst { it.id == customIconId.value }.let { if (it < 0) -1 else shapes.size + it }
            val labels = shapes.map { getString(it.label) } + icons.map { it.title }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.marker_choose_shape)
                .setSingleChoiceItems(labels.toTypedArray(), selected) { picker, index ->
                    shapes.getOrNull(index)?.let { shape = it }
                    customIconId.value = icons.getOrNull(index - shapes.size)?.id
                    updatePreview()
                    picker.dismiss()
                }
                .setNeutralButton(R.string.marker_import_icon) { _, _ -> selectIcon.launch(arrayOf("image/*")) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        binding.markerGradientPicker.setOnClickListener {
            val color = parseMarkerColor(binding.markerColor.text.toString())
                ?: MaterialColors.getColor(binding.root, AppCompatR.attr.colorPrimary)
            showMarkerColorPicker(requireContext(), color) {
                binding.markerColor.setText(formatMarkerColor(it))
            }
        }
        binding.markerRecentColors.setOnClickListener {
            showRecentColors(maps.state.value.recentMarkerColors) { color ->
                binding.markerColor.setText(formatMarkerColor(color))
            }
        }
        fun updateEditorOptions(state: MapsState) {
            val groups = state.groups.filter { it.mapId == original.mapId }
            val group = groups.find { it.id == groupId }
            binding.markerGroup.text = group?.let { getString(R.string.group_assigned, it.title) }
                ?: getString(R.string.group_none)
            val target = state.maps.find { it.id == linkedMapId && it.id != original.mapId }
            binding.markerMapLink.text = target?.let { getString(R.string.marker_linked_map, it.title) }
                ?: getString(R.string.marker_no_map_link)
            val article = state.articles.find { it.id == linkedArticleId }
            binding.markerArticleLink.text = article?.let { getString(R.string.marker_linked_article, it.title) }
                ?: getString(R.string.marker_no_article_link)
            val editable = !state.busy && submission.pending == null && submission.iconImport.value == null
            binding.markerMapLink.isEnabled = editable && state.maps.any { it.id != original.mapId }
            binding.markerArticleLink.isEnabled = editable && state.articles.isNotEmpty()
            binding.markerInsertLink.isEnabled = editable
            binding.markerGroup.isEnabled = editable && groups.isNotEmpty()
            binding.markerShape.isEnabled = editable
            binding.markerColorLayout.isEnabled = editable
            binding.markerRecentColors.isEnabled = editable
            binding.markerGradientPicker.isEnabled = editable
            binding.markerRecentColors.isVisible = state.recentMarkerColors.isNotEmpty()
            (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = editable
        }
        binding.markerGroup.setOnClickListener {
            val groups = maps.state.value.groups.filter { it.mapId == original.mapId }
            chooseContentGroup(requireContext(), groups, groupId, false) {
                groupId = it
                updateEditorOptions(maps.state.value)
            }
        }
        binding.markerMapLink.setOnClickListener {
            val candidates = maps.state.value.maps.filterNot { it.id == original.mapId }
            val labels = listOf(getString(R.string.marker_no_map_link)) + candidates.map { it.title }
            val selected = candidates.indexOfFirst { it.id == linkedMapId } + 1
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.marker_choose_map)
                .setSingleChoiceItems(labels.toTypedArray(), selected) { picker, index ->
                    linkedMapId = candidates.getOrNull(index - 1)?.id
                    updateEditorOptions(maps.state.value)
                    picker.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        binding.markerArticleLink.setOnClickListener {
            val articles = maps.state.value.articles
            val labels = listOf(getString(R.string.marker_no_article_link)) + articles.map { it.title }
            val selected = articles.indexOfFirst { it.id == linkedArticleId } + 1
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.marker_choose_article)
                .setSingleChoiceItems(labels.toTypedArray(), selected) { picker, index ->
                    linkedArticleId = articles.getOrNull(index - 1)?.id
                    updateEditorOptions(maps.state.value)
                    picker.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        updateEditorOptions(maps.state.value)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(maps.state, customIconId, submission.iconImport) { state, _, _ -> state }.collect {
                        updateEditorOptions(it)
                        updatePreview()
                    }
                }
                launch {
                    submission.iconImport.filterNotNull().collect { request ->
                        val id = request.await()
                        if (id == null) {
                            binding.markerSaveError.setText(R.string.marker_icon_error)
                            binding.markerSaveError.isVisible = true
                        } else {
                            customIconId.value = id
                            binding.markerSaveError.isVisible = false
                        }
                        submission.iconImport.value = null
                    }
                }
            }
        }
        val dialogTitle = if (original.title.isEmpty()) R.string.marker_add else R.string.marker_edit
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(dialogTitle)
            .setView(binding.root)
            .setPositiveButton(R.string.marker_save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)

            fun watchSave(pending: Deferred<Boolean>) {
                isCancelable = false
                save.isEnabled = false
                cancel.isEnabled = false
                binding.markerTitle.isEnabled = false
                binding.markerDescription.isEnabled = false
                updateEditorOptions(maps.state.value)
                binding.markerSaveError.isVisible = false
                lifecycleScope.launch {
                    val saved = pending.await()
                    lifecycle.withStarted {
                        submission.pending = null
                        if (saved) {
                            dismiss()
                        } else {
                            isCancelable = true
                            save.isEnabled = true
                            cancel.isEnabled = true
                            binding.markerTitle.isEnabled = true
                            binding.markerDescription.isEnabled = true
                            updateEditorOptions(maps.state.value)
                            binding.markerSaveError.setText(R.string.marker_save_error)
                            binding.markerSaveError.isVisible = true
                        }
                    }
                }
            }

            submission.pending?.let(::watchSave)
            save.setOnClickListener {
                if (maps.state.value.busy || submission.iconImport.value != null) return@setOnClickListener
                val title = binding.markerTitle.text.toString().trim()
                if (title.isBlank()) {
                    binding.markerTitleLayout.error = getString(R.string.marker_title_required)
                    binding.markerTitle.requestFocus()
                    return@setOnClickListener
                }
                binding.markerTitleLayout.error = null
                val colorInput = binding.markerColor.text.toString()
                val color = parseMarkerColor(colorInput)
                if (colorInput.isNotBlank() && color == null) {
                    binding.markerColorLayout.error = getString(R.string.marker_color_invalid)
                    binding.markerColor.requestFocus()
                    return@setOnClickListener
                }
                val marker = original.copy(
                    title = title,
                    description = binding.markerDescription.text.toString(),
                    linkedMapId = linkedMapId,
                    shape = shape,
                    color = color,
                    customIconId = customIconId.value,
                    linkedArticleId = linkedArticleId,
                    groupId = groupId,
                )
                val pending = maps.saveMarker(marker)
                submission.pending = pending
                watchSave(pending)
            }
        }
        return dialog
    }

    private fun showRecentColors(colors: List<Int>, onSelect: (Int) -> Unit) {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val size = (24 * resources.displayMetrics.density).toInt()
        val adapter = object : ArrayAdapter<Int>(builder.context, android.R.layout.simple_list_item_1, colors) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = super.getView(position, convertView, parent) as TextView
                val color = colors[position]
                val swatch = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setSize(size, size)
                    setColor(color)
                    setStroke(1, row.currentTextColor)
                }
                row.text = formatMarkerColor(color)
                row.compoundDrawablePadding = size / 2
                row.setCompoundDrawablesRelativeWithIntrinsicBounds(swatch, null, null, null)
                return row
            }
        }
        builder
            .setTitle(R.string.marker_recent_colors)
            .setAdapter(adapter) { _, index -> onSelect(colors[index]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        private const val MARKER_ID = "marker_id"
        private const val MAP_ID = "map_id"
        private const val TITLE = "title"
        private const val DESCRIPTION = "description"
        private const val LINKED_MAP_ID = "linked_map_id"
        private const val LINKED_ARTICLE_ID = "linked_article_id"
        private const val GROUP_ID = "group_id"
        private const val SHAPE = "shape"
        private const val COLOR = "color"
        private const val CUSTOM_ICON_ID = "custom_icon_id"
        private const val X = "x"
        private const val Y = "y"

        fun newInstance(marker: MapMarker): MarkerEditorDialog = MarkerEditorDialog().apply {
            arguments = Bundle().apply {
                putString(MARKER_ID, marker.id)
                putString(MAP_ID, marker.mapId)
                putString(TITLE, marker.title)
                putString(DESCRIPTION, marker.description)
                putString(LINKED_MAP_ID, marker.linkedMapId)
                putString(LINKED_ARTICLE_ID, marker.linkedArticleId)
                putString(GROUP_ID, marker.groupId)
                putString(SHAPE, marker.shape.name)
                putString(COLOR, marker.color?.let(::formatMarkerColor))
                putString(CUSTOM_ICON_ID, marker.customIconId)
                putDouble(X, marker.position.x)
                putDouble(Y, marker.position.y)
            }
        }
    }
}
