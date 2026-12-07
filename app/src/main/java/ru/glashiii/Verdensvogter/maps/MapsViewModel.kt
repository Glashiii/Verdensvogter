package ru.glashiii.Verdensvogter.maps

import android.app.Application
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.glashiii.Verdensvogter.R
import java.io.IOException

internal data class MapsState(
    val maps: List<MapEntity> = emptyList(),
    val selectedMapId: String? = null,
    val preview: Bitmap? = null,
    val markers: List<MapMarker> = emptyList(),
    val recentMarkerColors: List<Int> = emptyList(),
    val customIcons: Map<String, CustomMarkerIcon> = emptyMap(),
    val ready: Boolean = false,
    val busy: Boolean = false,
    @get:StringRes val error: Int? = null,
) {
    val selectedMap: MapEntity?
        get() = maps.find { it.id == selectedMapId }
}

internal class MapsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = MapRepository(application, MapDatabase.open(application))
    private val mutableState = MutableStateFlow(MapsState())
    val state = mutableState.asStateFlow()

    init {
        loadMaps()
    }

    fun loadMaps() = updateMaps(R.string.map_storage_error) { current ->
        val maps = repository.listMaps()
        val lastSelectedId = repository.selectedMapId()
        val selected = maps.find { it.id == lastSelectedId } ?: maps.firstOrNull()
        current.copy(
            maps = maps,
            selectedMapId = selected?.id,
            preview = selected?.let { previewOrNull(it.id) },
            markers = selected?.let { repository.listMarkers(it.id) }.orEmpty(),
            recentMarkerColors = repository.recentMarkerColors(),
            customIcons = repository.listCustomIcons().associateBy { it.id },
            ready = true,
        )
    }

    fun selectMap(id: String) {
        if (state.value.maps.none { it.id == id }) return
        updateMaps(R.string.map_storage_error) { current ->
            val preview = previewOrNull(id)
            val markers = repository.listMarkers(id)
            repository.selectMap(id)
            current.copy(selectedMapId = id, preview = preview, markers = markers)
        }
    }

    fun importMap(uri: Uri) = updateMaps(R.string.map_import_error) { current ->
        val imported = repository.importMap(uri)
        current.copy(
            maps = listOf(imported.map) + current.maps,
            selectedMapId = imported.map.id,
            preview = imported.preview,
            markers = emptyList(),
        )
    }

    fun renameMap(id: String, title: String) {
        val name = title.trim()
        if (name.isBlank() || state.value.maps.none { it.id == id }) return
        updateMaps(R.string.map_rename_error) { current ->
            repository.renameMap(id, name)
            current.copy(maps = current.maps.map { if (it.id == id) it.copy(title = name) else it })
        }
    }

    fun deleteMap(id: String) {
        if (state.value.maps.none { it.id == id }) return
        updateMaps(R.string.map_delete_error) { current ->
            val remaining = repository.deleteMap(id)
            current.copy(
                maps = remaining.maps,
                selectedMapId = remaining.selectedId,
                preview = if (remaining.selectedId == current.selectedMapId) {
                    current.preview
                } else {
                    remaining.selectedId?.let(::previewOrNull)
                },
                markers = remaining.markers,
            )
        }
    }

    fun importCustomIcon(uri: Uri): Deferred<String?> = viewModelScope.async {
        var id: String? = null
        val saved = runOperation(error = null) { current ->
            val icon = repository.importCustomIcon(uri)
            id = icon.id
            current.copy(customIcons = mapOf(icon.id to icon) + current.customIcons)
        }
        if (saved) id else null
    }

    fun saveMarker(marker: MapMarker): Deferred<Boolean> = viewModelScope.async {
        val stateBeforeSave = state.value
        if (stateBeforeSave.selectedMapId != marker.mapId || marker.title.isBlank()) return@async false
        if (marker.customIconId != null && marker.customIconId !in stateBeforeSave.customIcons) return@async false
        val targetId = marker.linkedMapId
        if (targetId != null && (targetId == marker.mapId || stateBeforeSave.maps.none { it.id == targetId })) {
            return@async false
        }
        runOperation(error = null) { current ->
            val recentColors = repository.saveMarker(marker)
            val markers = if (current.markers.any { it.id == marker.id }) {
                current.markers.map { if (it.id == marker.id) marker else it }
            } else {
                current.markers + marker
            }
            current.copy(markers = markers, recentMarkerColors = recentColors)
        }
    }

    fun deleteMarker(marker: MapMarker) {
        if (state.value.selectedMapId != marker.mapId) return
        updateMaps(R.string.marker_delete_error) { current ->
            repository.deleteMarker(marker)
            current.copy(markers = current.markers.filterNot { it.id == marker.id })
        }
    }

    fun dismissError() {
        mutableState.update { it.copy(error = null) }
    }

    private fun previewOrNull(id: String): Bitmap? =
        try {
            repository.loadPreview(id)
        } catch (_: IOException) {
            null
        }

    private fun updateMaps(@StringRes error: Int, operation: (MapsState) -> MapsState) {
        viewModelScope.launch { runOperation(error, operation) }
    }

    private suspend fun runOperation(
        @StringRes error: Int?,
        operation: (MapsState) -> MapsState,
    ): Boolean {
        val current = mutableState.value
        if (current.busy) return false
        val idle = current.copy(error = null)
        mutableState.value = idle.copy(busy = true)
        var result = idle
        try {
            result = withContext(Dispatchers.IO) { operation(idle) }
            return true
        } catch (failure: Exception) {
            if (failure !is IOException && failure !is SecurityException && failure !is SQLiteException) {
                throw failure
            }
            result = idle.copy(error = error)
            return false
        } finally {
            mutableState.value = result
        }
    }
}
