package ru.glashiii.Verdensvogter.maps

import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.ActivityMarkdownBinding
import ru.glashiii.Verdensvogter.databinding.DialogLinkedMarkerBinding
import ru.glashiii.Verdensvogter.databinding.DialogRenameMapBinding
import ru.glashiii.Verdensvogter.databinding.ItemMapBinding
import java.util.UUID

internal class MapScreen(
    private val host: AppCompatActivity,
    private val binding: ActivityMarkdownBinding,
    private val mapsViewModel: MapsViewModel,
    private val onImportMap: () -> Unit,
    private val onOpenArticle: (String) -> Unit,
) {
    private val expandedBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = setExpanded(false)
    }
    val expanded: Boolean get() = expandedBack.isEnabled

    private val placementBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = cancelPlacement()
    }

    init {
        host.onBackPressedDispatcher.addCallback(host, expandedBack)
        host.onBackPressedDispatcher.addCallback(host, placementBack)
        binding.expandMap.setOnClickListener { setExpanded(true) }
        binding.collapseMap.setOnClickListener { setExpanded(false) }
        binding.mapViewport.clipToOutline = true
        binding.loadMapButton.setOnClickListener {
            if (mapsViewModel.state.value.ready) {
                onImportMap()
            } else {
                mapsViewModel.loadMaps()
            }
        }
        binding.mapListButton.setOnClickListener {
            cancelPlacement()
            showMapList()
        }
        binding.importMap.setOnClickListener {
            cancelPlacement()
            onImportMap()
        }
        binding.addMarkerButton.setOnClickListener { setPlacement(!binding.mapImage.placingMarker) }
        binding.markerListButton.setOnClickListener { showMarkerList() }
        binding.zoomInButton.setOnClickListener { binding.mapImage.zoomIn() }
        binding.zoomOutButton.setOnClickListener { binding.mapImage.zoomOut() }
        binding.resetZoomButton.setOnClickListener { binding.mapImage.resetZoom() }
        binding.mapImage.onZoomChanged = ::updateZoomControls
        binding.mapImage.onMarkerTapped = ::showMarker
        binding.mapImage.onAddMarker = ::addMarker
    }

    fun setExpanded(value: Boolean) {
        cancelPlacement()
        expandedBack.isEnabled = value
        binding.header.isVisible = !value
        binding.currentWorld.isVisible = !value && binding.mapContent.isVisible
        binding.navigationLine.isVisible = !value
        binding.navigation.isVisible = !value
        binding.collapseMap.isVisible = value
        binding.mapTools.isVisible = !value && binding.mapImage.isVisible
    }

    fun cancelPlacement() {
        if (binding.mapImage.placingMarker) setPlacement(false)
    }

    private fun setPlacement(active: Boolean) {
        placementBack.isEnabled = active
        binding.mapImage.placingMarker = active
        binding.markerListButton.isVisible = !active
        binding.mapAddMarkerHint.isVisible = active
        binding.addMarkerButton.apply {
            setImageResource(if (active) R.drawable.ic_close_24 else R.drawable.ic_pin_add_24)
            contentDescription = host.getString(if (active) R.string.marker_place_cancel else R.string.marker_add)
            androidx.appcompat.widget.TooltipCompat.setTooltipText(this, contentDescription)
        }
    }

    private fun showMapList() {
        val state = mapsViewModel.state.value
        if (state.busy || state.maps.isEmpty()) return
        val labels = mapListLabels(state.maps)
        lateinit var dialog: AlertDialog
        val adapter = object : BaseAdapter() {
            override fun getCount() = state.maps.size
            override fun getItem(position: Int) = state.maps[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
                val row = recycled?.let(ItemMapBinding::bind)
                    ?: ItemMapBinding.inflate(host.layoutInflater, parent, false)
                val map = getItem(position)
                val selected = map.id == state.selectedMapId && state.preview != null
                row.title.text = labels[position]
                row.current.isVisible = selected
                row.openMap.setOnClickListener {
                    dialog.dismiss()
                    if (!selected) mapsViewModel.selectMap(map.id)
                }
                row.renameMap.setOnClickListener {
                    dialog.dismiss()
                    showMapRename(map)
                }
                row.deleteMap.setOnClickListener {
                    dialog.dismiss()
                    confirmMapDeletion(map)
                }
                return row.root
            }
        }
        dialog = MaterialAlertDialogBuilder(host)
            .setTitle(R.string.map_list)
            .setAdapter(adapter, null)
            .setPositiveButton(R.string.add_map) { _, _ -> onImportMap() }
            .setNegativeButton(R.string.marker_close, null)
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
                host.getString(R.string.map_duplicate_title, map.title, index)
            }
        }.toTypedArray()
    }

    private fun showMapRename(map: MapEntity) {
        val form = DialogRenameMapBinding.inflate(host.layoutInflater)
        form.mapName.setText(map.title)
        val dialog = MaterialAlertDialogBuilder(host)
            .setTitle(R.string.map_rename)
            .setView(form.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.marker_save, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val title = form.mapName.text.toString().trim()
            if (title.isBlank()) {
                form.mapNameLayout.error = host.getString(R.string.map_name_required)
            } else {
                mapsViewModel.renameMap(map.id, title)
                dialog.dismiss()
            }
        }
    }

    private fun confirmMapDeletion(map: MapEntity) {
        MaterialAlertDialogBuilder(host)
            .setTitle(R.string.map_delete)
            .setMessage(host.getString(R.string.map_delete_confirm, map.title))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.marker_delete) { _, _ -> mapsViewModel.deleteMap(map.id) }
            .show()
    }

    private fun showMarkerList() {
        val state = mapsViewModel.state.value
        if (state.busy || state.preview == null) return
        val dialog = MaterialAlertDialogBuilder(host)
            .setTitle(R.string.marker_list)
            .setNegativeButton(R.string.marker_close, null)
        if (state.markers.isEmpty()) {
            dialog.setMessage(R.string.marker_list_empty)
            dialog.setPositiveButton(R.string.marker_add) { _, _ -> setPlacement(true) }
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
        cancelPlacement()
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
        val state = mapsViewModel.state.value
        val linkedMap = state.maps.find { it.id == marker.linkedMapId }
        val linkedArticle = state.articles.find { it.id == marker.linkedArticleId }
        val description = marker.description.ifBlank { host.getString(R.string.marker_no_description) }
        val builder = MaterialAlertDialogBuilder(host)
            .setTitle(marker.title)
            .setPositiveButton(R.string.marker_edit) { _, _ -> editMarker(marker) }
            .setNegativeButton(R.string.marker_close, null)
            .setNeutralButton(R.string.marker_delete) { _, _ ->
                MaterialAlertDialogBuilder(host)
                    .setMessage(host.getString(R.string.marker_delete_confirm, marker.title))
                    .setNegativeButton(R.string.action_cancel, null)
                    .setPositiveButton(R.string.marker_delete) { _, _ -> mapsViewModel.deleteMarker(marker) }
                    .show()
            }
        val details = DialogLinkedMarkerBinding.inflate(host.layoutInflater)
        val dialog = builder.setView(details.root).create()
        details.markerDetails.showArticleLinks(description, state.articles) { articleId ->
            dialog.dismiss()
            onOpenArticle(articleId)
        }
        details.openLinkedMap.isVisible = linkedMap != null
        if (linkedMap != null) {
            details.openLinkedMap.text = host.getString(R.string.marker_open_map, linkedMap.title)
            details.openLinkedMap.setOnClickListener {
                dialog.dismiss()
                mapsViewModel.selectMap(linkedMap.id)
            }
        }
        details.openLinkedArticle.isVisible = linkedArticle != null
        if (linkedArticle != null) {
            details.openLinkedArticle.text = host.getString(R.string.marker_open_article, linkedArticle.title)
            details.openLinkedArticle.setOnClickListener {
                dialog.dismiss()
                onOpenArticle(linkedArticle.id)
            }
        }
        dialog.show()
    }

    private fun editMarker(marker: MapMarker) {
        MarkerEditorDialog.newInstance(marker).show(host.supportFragmentManager, MARKER_EDITOR_TAG)
    }

    private fun updateZoomControls() {
        val map = binding.mapImage
        binding.zoomInButton.isEnabled = map.isEnabled && map.canZoomIn
        val zoomedIn = map.isEnabled && map.canZoomOut
        binding.zoomOutButton.isEnabled = zoomedIn
        binding.resetZoomButton.isEnabled = zoomedIn
    }

    fun render(state: MapsState) {
        binding.mapListButton.text = state.selectedMap?.title ?: host.getString(R.string.item_map)
        binding.mapListButton.contentDescription = host.getString(R.string.map_switch, binding.mapListButton.text)
        binding.importMap.isEnabled = !state.busy
        binding.mapListButton.isEnabled = !state.busy && state.maps.isNotEmpty()
        binding.loadMapButton.isEnabled = !state.busy
        binding.loadMapButton.setText(if (state.ready) R.string.add_map else R.string.retry_maps)
        binding.mapProgress.isVisible = state.busy
        binding.mapImage.isEnabled = !state.busy
        binding.mapImage.showMap(
            state.selectedMapId, state.preview, visibleMarkers(state.markers, state.activeMapGroups), state.customIcons,
        )
        binding.mapImage.isVisible = state.preview != null
        binding.expandMap.isEnabled = state.preview != null
        if (state.preview == null) {
            cancelPlacement()
            if (expanded && !state.busy) setExpanded(false)
        }
        binding.mapViewport.setBackgroundResource(if (state.preview == null) 0 else R.drawable.bg_map_viewport)
        binding.addMarkerButton.isEnabled = !state.busy
        binding.markerListButton.text = host.getString(R.string.marker_count, state.markers.size)
        binding.mapTools.isVisible = !expanded && state.preview != null
        binding.markerListButton.isEnabled = !state.busy
        updateZoomControls()
        val status = when {
            state.busy -> null
            !state.ready -> R.string.map_storage_error
            state.maps.isEmpty() -> R.string.no_maps
            state.preview == null -> R.string.map_preview_error
            else -> null
        }
        binding.mapStatusPanel.isVisible = status != null
        binding.mapIntro.isVisible = status == R.string.no_maps
        binding.mapStatusIcon.isVisible = status == R.string.no_maps
        status?.let(binding.mapStatus::setText)
        state.error?.let { error ->
            if (error != status || !binding.mapContent.isVisible) {
                Snackbar.make(binding.mainContent, error, Snackbar.LENGTH_LONG)
                    .setAnchorView(binding.navigation.takeIf { it.isVisible }).show()
            }
            mapsViewModel.dismissError()
        }
    }

    private companion object {
        const val MARKER_EDITOR_TAG = "marker_editor"
    }
}
