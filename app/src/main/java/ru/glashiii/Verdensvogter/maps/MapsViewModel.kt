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
    val articles: List<GlossaryArticle> = emptyList(),
    val groups: List<ContentGroup> = emptyList(),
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

    val activeMapGroups: List<ContentGroup>
        get() = selectedMapId?.let { id -> groups.filter { it.mapId == id } }.orEmpty()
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
            articles = repository.listArticles(),
            groups = repository.listGroups(),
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
                groups = current.groups.filterNot { it.mapId == id },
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

    fun createGroup(mapId: String?, parentId: String?, title: String) {
        val stateBeforeSave = state.value
        val name = title.trim()
        if (!stateBeforeSave.ready || name.isBlank()) return
        if (mapId != null && stateBeforeSave.maps.none { it.id == mapId }) return
        if (!stateBeforeSave.containsGroup(parentId, mapId)) return
        updateMaps(R.string.group_save_error) { current ->
            current.copy(groups = current.groups + repository.createGroup(mapId, parentId, name))
        }
    }

    fun renameGroup(id: String, title: String) {
        val name = title.trim()
        if (name.isBlank()) return
        val group = state.value.groups.find { it.id == id } ?: return
        updateGroup(group.copy(title = name))
    }

    fun setGroupVisible(id: String, visible: Boolean) {
        val group = state.value.groups.find { it.id == id && it.mapId != null } ?: return
        updateGroup(group.copy(visible = visible))
    }

    private fun updateGroup(group: ContentGroup) = updateMaps(R.string.group_save_error) { current ->
        repository.updateGroup(group)
        current.copy(groups = current.groups.map { if (it.id == group.id) group else it })
    }

    fun deleteGroup(id: String) {
        val group = state.value.groups.find { it.id == id } ?: return
        updateMaps(R.string.group_save_error) { current ->
            repository.deleteGroup(group)
            current.copy(
                groups = current.groups.filterNot { it.id == id }
                    .map { if (it.parentId == id) it.copy(parentId = null) else it },
                markers = current.markers.map { if (it.groupId == id) it.copy(groupId = null) else it },
                articles = current.articles.map { if (it.folderId == id) it.copy(folderId = null) else it },
            )
        }
    }

    fun saveArticle(id: String, title: String, body: String, folderId: String?): Deferred<Boolean> = viewModelScope.async {
        val name = title.trim()
        if (name.isBlank() || !state.value.ready || !state.value.containsGroup(folderId, mapId = null)) {
            return@async false
        }
        runOperation(error = null) { current ->
            val saved = repository.saveArticle(id, name, body, folderId)
            val articles = if (current.articles.any { it.id == id }) {
                current.articles.map { if (it.id == id) saved else it }
            } else {
                listOf(saved) + current.articles
            }
            current.copy(articles = articles)
        }
    }

    fun deleteArticle(id: String) {
        if (state.value.articles.none { it.id == id }) return
        updateMaps(R.string.glossary_delete_error) { current ->
            repository.deleteArticle(id)
            current.copy(
                articles = current.articles.filterNot { it.id == id },
                markers = current.markers.map { marker ->
                    if (marker.linkedArticleId == id) marker.copy(linkedArticleId = null) else marker
                },
            )
        }
    }

    fun saveMarker(marker: MapMarker): Deferred<Boolean> = viewModelScope.async {
        val stateBeforeSave = state.value
        if (stateBeforeSave.selectedMapId != marker.mapId || marker.title.isBlank()) return@async false
        if (!stateBeforeSave.containsGroup(marker.groupId, marker.mapId)) return@async false
        if (marker.customIconId != null && marker.customIconId !in stateBeforeSave.customIcons) return@async false
        if (marker.linkedArticleId != null && stateBeforeSave.articles.none { it.id == marker.linkedArticleId }) {
            return@async false
        }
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

    private fun MapsState.containsGroup(id: String?, mapId: String?): Boolean =
        id == null || groups.any { it.id == id && it.mapId == mapId }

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
