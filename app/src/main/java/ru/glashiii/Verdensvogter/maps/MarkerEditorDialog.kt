package ru.glashiii.Verdensvogter.maps

import android.app.Dialog
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withStarted
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.DialogMarkerEditorBinding

internal class MarkerEditorDialog : DialogFragment() {
    private var linkedMapId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        linkedMapId = (savedInstanceState ?: requireArguments()).getString(LINKED_MAP_ID)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(LINKED_MAP_ID, linkedMapId)
    }

    class Submission : ViewModel() {
        var pending: Deferred<Boolean>? = null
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
        val maps = ViewModelProvider(requireActivity())[MapsViewModel::class.java]
        val submission = ViewModelProvider(this)[Submission::class.java]
        val binding = DialogMarkerEditorBinding.inflate(layoutInflater)
        binding.markerTitle.setText(original.title)
        binding.markerDescription.setText(original.description)
        fun updateMapLink(state: MapsState) {
            val target = state.maps.find { it.id == linkedMapId && it.id != original.mapId }
            binding.markerMapLink.text = target?.let { getString(R.string.marker_linked_map, it.title) }
                ?: getString(R.string.marker_no_map_link)
            binding.markerMapLink.isEnabled = !state.busy && submission.pending == null &&
                state.maps.any { it.id != original.mapId }
        }
        binding.markerMapLink.setOnClickListener {
            val candidates = maps.state.value.maps.filterNot { it.id == original.mapId }
            val labels = listOf(getString(R.string.marker_no_map_link)) + candidates.map { it.title }
            val selected = candidates.indexOfFirst { it.id == linkedMapId } + 1
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.marker_choose_map)
                .setSingleChoiceItems(labels.toTypedArray(), selected) { picker, index ->
                    linkedMapId = candidates.getOrNull(index - 1)?.id
                    updateMapLink(maps.state.value)
                    picker.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        updateMapLink(maps.state.value)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                maps.state.collect(::updateMapLink)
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
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)

            fun watchSave(pending: Deferred<Boolean>) {
                isCancelable = false
                save.isEnabled = false
                cancel.isEnabled = false
                binding.markerTitle.isEnabled = false
                binding.markerDescription.isEnabled = false
                binding.markerMapLink.isEnabled = false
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
                            updateMapLink(maps.state.value)
                            binding.markerSaveError.isVisible = true
                        }
                    }
                }
            }

            submission.pending?.let(::watchSave)
            save.setOnClickListener {
                val title = binding.markerTitle.text.toString().trim()
                if (title.isBlank()) {
                    binding.markerTitleLayout.error = getString(R.string.marker_title_required)
                    binding.markerTitle.requestFocus()
                    return@setOnClickListener
                }
                binding.markerTitleLayout.error = null
                val marker = original.copy(
                    title = title,
                    description = binding.markerDescription.text.toString(),
                    linkedMapId = linkedMapId,
                )
                val pending = maps.saveMarker(marker)
                submission.pending = pending
                watchSave(pending)
            }
        }
        return dialog
    }

    companion object {
        private const val MARKER_ID = "marker_id"
        private const val MAP_ID = "map_id"
        private const val TITLE = "title"
        private const val DESCRIPTION = "description"
        private const val LINKED_MAP_ID = "linked_map_id"
        private const val X = "x"
        private const val Y = "y"

        fun newInstance(marker: MapMarker): MarkerEditorDialog = MarkerEditorDialog().apply {
            arguments = Bundle().apply {
                putString(MARKER_ID, marker.id)
                putString(MAP_ID, marker.mapId)
                putString(TITLE, marker.title)
                putString(DESCRIPTION, marker.description)
                putString(LINKED_MAP_ID, marker.linkedMapId)
                putDouble(X, marker.position.x)
                putDouble(Y, marker.position.y)
            }
        }
    }
}
