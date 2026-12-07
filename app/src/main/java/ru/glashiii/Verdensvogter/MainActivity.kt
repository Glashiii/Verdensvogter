package ru.glashiii.Verdensvogter

import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import ru.glashiii.Verdensvogter.databinding.ActivityMarkdownBinding
import ru.glashiii.Verdensvogter.databinding.DialogLinkedMarkerBinding
import ru.glashiii.Verdensvogter.databinding.DialogRenameMapBinding
import ru.glashiii.Verdensvogter.maps.MapEntity
import ru.glashiii.Verdensvogter.maps.MapMarker
import ru.glashiii.Verdensvogter.maps.MapPosition
import ru.glashiii.Verdensvogter.maps.MarkerEditorDialog
import ru.glashiii.Verdensvogter.maps.MapsState
import ru.glashiii.Verdensvogter.maps.MapsViewModel
import java.util.UUID

class MainActivity : AppCompatActivity() {
    private val mapsViewModel: MapsViewModel by viewModels()
    private lateinit var binding: ActivityMarkdownBinding

    private val selectMapImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(mapsViewModel::importMap)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityMarkdownBinding.inflate(layoutInflater)
        setContentView(binding.root)
        showMaps(savedInstanceState?.getBoolean(SHOW_MAPS, true) ?: true)
        configureMapControls()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                mapsViewModel.state.collect(::renderMaps)
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.mainContent.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                systemBars.bottom
            )
            insets
        }

        binding.modeToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                val preview = checkedId == binding.previewButton.id
                if (preview) {
                    binding.textNotEditable.text = binding.editText1.text.toString()
                }
                binding.textNotEditable.isVisible = preview
                binding.editText1.isVisible = !preview
            }
        }

        binding.listButton.setOnClickListener {
            binding.drawerLayout.openDrawer(GravityCompat.START)
        }

        binding.navigationView.setNavigationItemSelectedListener { menuItem ->
            when (menuItem.itemId) {
                R.id.nav_map -> showMaps(true)
                R.id.nav_knowledge -> showMaps(false)
                else -> return@setNavigationItemSelectedListener false
            }
            binding.drawerLayout.closeDrawer(GravityCompat.START)
            true
        }
    }

    private fun configureMapControls() {
        binding.loadMapButton.setOnClickListener {
            if (mapsViewModel.state.value.ready) {
                selectMapImage.launch(arrayOf("image/*"))
            } else {
                mapsViewModel.loadMaps()
            }
        }
        binding.mapListButton.setOnClickListener { showMapList() }
        binding.markerListButton.setOnClickListener { showMarkerList() }
        binding.zoomInButton.setOnClickListener { binding.mapImage.zoomIn() }
        binding.zoomOutButton.setOnClickListener { binding.mapImage.zoomOut() }
        binding.resetZoomButton.setOnClickListener { binding.mapImage.resetZoom() }
        binding.mapImage.onZoomChanged = ::updateZoomControls
        binding.mapImage.onMarkerTapped = ::showMarker
        binding.mapImage.onAddMarker = ::addMarker
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(SHOW_MAPS, binding.mapContent.isVisible)
    }

    private fun showMaps(show: Boolean) {
        binding.mapContent.isVisible = show
        binding.mapTitle.isVisible = show
        binding.articleTitle.isVisible = !show
        binding.knowledgeContent.isVisible = !show
    }

    private fun showMapList() {
        val state = mapsViewModel.state.value
        if (state.busy || state.maps.isEmpty()) return
        val selected = state.maps.indexOfFirst { it.id == state.selectedMapId }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.map_list)
            .setSingleChoiceItems(mapListLabels(state.maps), selected) { dialog, index ->
                dialog.dismiss()
                val mapId = state.maps[index].id
                if (mapId != state.selectedMapId || state.preview == null) {
                    mapsViewModel.selectMap(mapId)
                }
            }
            .setNeutralButton(R.string.map_manage) { _, _ -> showMapManagement() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun mapListLabels(maps: List<MapEntity>): Array<String> {
        val counts = maps.groupingBy { it.title }.eachCount()
        val numbered = mutableMapOf<String, Int>()
        return maps.map { map ->
            if (counts.getValue(map.title) == 1) {
                map.title
            } else {
                val index = numbered.getOrDefault(map.title, 0) + 1
                numbered[map.title] = index
                getString(R.string.map_duplicate_title, map.title, index)
            }
        }.toTypedArray()
    }

    private fun showMapManagement() {
        val maps = mapsViewModel.state.value.maps
        if (maps.isEmpty()) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.map_manage)
            .setItems(mapListLabels(maps)) { _, index ->
                val map = maps[index]
                MaterialAlertDialogBuilder(this)
                    .setTitle(map.title)
                    .setItems(arrayOf(getString(R.string.map_rename), getString(R.string.marker_delete))) { _, action ->
                        if (action == 0) showMapRename(map) else confirmMapDeletion(map)
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showMapRename(map: MapEntity) {
        val form = DialogRenameMapBinding.inflate(layoutInflater)
        form.mapName.setText(map.title)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.map_rename)
            .setView(form.root)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.marker_save, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val title = form.mapName.text.toString().trim()
            if (title.isBlank()) {
                form.mapNameLayout.error = getString(R.string.map_name_required)
            } else {
                mapsViewModel.renameMap(map.id, title)
                dialog.dismiss()
            }
        }
    }

    private fun confirmMapDeletion(map: MapEntity) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.map_delete)
            .setMessage(getString(R.string.map_delete_confirm, map.title))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.marker_delete) { _, _ -> mapsViewModel.deleteMap(map.id) }
            .show()
    }

    private fun showMarkerList() {
        val state = mapsViewModel.state.value
        if (state.busy || state.preview == null) return
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.marker_list)
            .setNegativeButton(R.string.marker_close, null)
        if (state.markers.isEmpty()) {
            dialog.setMessage(R.string.marker_list_empty)
        } else {
            dialog.setItems(state.markers.map { it.title }.toTypedArray()) { _, index ->
                val marker = state.markers[index]
                binding.mapImage.centerOn(marker.position)
                showMarker(marker)
            }
        }
        dialog.show()
    }

    private fun addMarker(position: MapPosition) {
        val state = mapsViewModel.state.value
        val mapId = state.selectedMapId ?: return
        if (state.busy || state.preview == null) return
        editMarker(
            MapMarker(
                id = UUID.randomUUID().toString(),
                mapId = mapId,
                position = position,
                title = "",
                description = "",
            ),
        )
    }

    private fun showMarker(marker: MapMarker) {
        val linkedMap = mapsViewModel.state.value.maps.find { it.id == marker.linkedMapId }
        val description = marker.description.ifBlank { getString(R.string.marker_no_description) }
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(marker.title)
            .setPositiveButton(R.string.marker_edit) { _, _ -> editMarker(marker) }
            .setNegativeButton(R.string.marker_close, null)
            .setNeutralButton(R.string.marker_delete) { _, _ ->
                MaterialAlertDialogBuilder(this)
                    .setMessage(getString(R.string.marker_delete_confirm, marker.title))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.marker_delete) { _, _ -> mapsViewModel.deleteMarker(marker) }
                    .show()
            }
        if (linkedMap == null) {
            builder.setMessage(description).show()
        } else {
            val details = DialogLinkedMarkerBinding.inflate(layoutInflater)
            details.markerDetails.text = description
            details.openLinkedMap.text = getString(R.string.marker_open_map, linkedMap.title)
            val dialog = builder.setView(details.root).create()
            details.openLinkedMap.setOnClickListener {
                dialog.dismiss()
                mapsViewModel.selectMap(linkedMap.id)
            }
            dialog.show()
        }
    }

    private fun editMarker(marker: MapMarker) {
        MarkerEditorDialog.newInstance(marker).show(supportFragmentManager, MARKER_EDITOR_TAG)
    }

    private fun updateZoomControls() {
        val map = binding.mapImage
        binding.zoomInButton.isEnabled = map.isEnabled && map.canZoomIn
        val zoomedIn = map.isEnabled && map.canZoomOut
        binding.zoomOutButton.isEnabled = zoomedIn
        binding.resetZoomButton.isEnabled = zoomedIn
    }

    private fun renderMaps(state: MapsState) {
        binding.mapTitle.text = state.selectedMap?.title ?: getString(R.string.item_map)
        binding.mapListButton.isEnabled = !state.busy && state.maps.isNotEmpty()
        binding.loadMapButton.isEnabled = !state.busy
        binding.loadMapButton.setText(if (state.ready) R.string.add_map else R.string.retry_maps)
        binding.mapProgress.isVisible = state.busy
        binding.mapImage.isEnabled = !state.busy
        binding.mapImage.showMap(state.selectedMapId, state.preview, state.markers, state.customIcons)
        binding.mapImage.isVisible = state.preview != null
        binding.mapTools.isVisible = state.preview != null
        binding.markerListButton.isEnabled = !state.busy
        updateZoomControls()
        val status = when {
            state.busy -> null
            !state.ready -> R.string.map_storage_error
            state.maps.isEmpty() -> R.string.no_maps
            state.preview == null -> R.string.map_preview_error
            else -> null
        }
        binding.mapStatus.isVisible = status != null
        status?.let(binding.mapStatus::setText)
        state.error?.let { error ->
            if (error != status || !binding.mapContent.isVisible) {
                Snackbar.make(binding.mainContent, error, Snackbar.LENGTH_LONG).show()
            }
            mapsViewModel.dismissError()
        }
    }

    private companion object {
        const val SHOW_MAPS = "show_maps"
        const val MARKER_EDITOR_TAG = "marker_editor"
    }
}
