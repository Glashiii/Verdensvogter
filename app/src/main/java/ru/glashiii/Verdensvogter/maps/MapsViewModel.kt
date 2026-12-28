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
import org.json.JSONException
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.cloud.CloudClient
import ru.glashiii.Verdensvogter.cloud.CloudHttpException
import ru.glashiii.Verdensvogter.cloud.CloudVersion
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
    private val cloud = CloudClient(application)
    private val mutableState = MutableStateFlow(MapsState())
    val state = mutableState.asStateFlow()
    private val mutableCloudNotice = MutableStateFlow<CloudNotice?>(null)
    val cloudNotice = mutableCloudNotice.asStateFlow()

    init {
        loadMaps()
    }

    fun loadMaps() = updateMaps(R.string.map_storage_error, ::readWorld)

    private fun readWorld(current: MapsState): MapsState {
        val maps = repository.listMaps()
        val lastSelectedId = repository.selectedMapId()
        val selected = maps.find { it.id == lastSelectedId } ?: maps.firstOrNull()
        return current.copy(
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

    fun cloudSignedIn(): Boolean = cloud.signedIn()

    fun cloudLogin(authUrl: String, backupUrl: String, email: String, password: String, action: CloudAction?) =
        cloudOperation { current ->
            try {
                cloud.login(authUrl, backupUrl, email, password)
            } catch (failure: CloudHttpException) {
                if (failure.status in setOf(400, 401, 403)) {
                    return@cloudOperation current to CloudNotice.Message(R.string.cloud_login_failed)
                }
                throw failure
            }
            if (action == null) current to CloudNotice.Message(R.string.cloud_login_ok)
            else performCloudAction(current, action)
        }

    fun cloudSignOut() = cloudOperation { current ->
        cloud.signOut()
        current to CloudNotice.Message(R.string.cloud_signed_out)
    }

    fun cloudAction(action: CloudAction) = cloudOperation { current -> performCloudAction(current, action) }

    fun confirmCloudRestore(restore: CloudNotice.ConfirmRestore) = cloudOperation { current ->
        val account = cloud.account()
        if (account != restore.account) return@cloudOperation current to CloudNotice.Message(R.string.cloud_login_required)
        restoreCloud(current, account, restore.version)
    }

    fun dismissCloudNotice(notice: CloudNotice) {
        mutableCloudNotice.compareAndSet(notice, null)
    }

    private fun performCloudAction(current: MapsState, action: CloudAction): Pair<MapsState, CloudNotice> {
        val archive = repository.archive
        val account = cloud.account()
        val base = archive.baseRevision(account)
        if (action == CloudAction.SAVE) {
            val file = archive.temporaryFile()
            try {
                val fingerprint = archive.export(file)
                val saved = cloud.upload(file, base)
                archive.recordUpload(account, saved.revision, fingerprint)
                return current to CloudNotice.Message(R.string.cloud_saved, saved)
            } finally {
                file.delete()
            }
        }
        val latest = cloud.latest() ?: return current to CloudNotice.Message(R.string.cloud_empty)
        if (archive.hasLocalChanges(account)) {
            return current to CloudNotice.ConfirmRestore(account, latest)
        }
        if (latest.revision == base) return current to CloudNotice.Message(R.string.cloud_up_to_date)
        return restoreCloud(current, account, latest)
    }

    private fun restoreCloud(current: MapsState, account: String, version: CloudVersion): Pair<MapsState, CloudNotice> {
        val archive = repository.archive
        val file = archive.temporaryFile()
        try {
            cloud.download(version.revision, file)
            archive.restore(file, account, version.revision)
            return readWorld(current) to CloudNotice.Message(R.string.cloud_restored, version)
        } finally {
            file.delete()
        }
    }

    private fun cloudOperation(operation: (MapsState) -> Pair<MapsState, CloudNotice>) {
        viewModelScope.launch {
            runOperation(error = R.string.cloud_error) { current ->
                val (result, notice) = try {
                    operation(current)
                } catch (failure: CloudHttpException) {
                    when (failure.status) {
                        401, 403 -> current to CloudNotice.Message(R.string.cloud_login_required)
                        409 -> current to if (failure.version == null) {
                            CloudNotice.Message(R.string.cloud_conflict)
                        } else {
                            CloudNotice.Message(R.string.cloud_conflict_version, failure.version)
                        }
                        413 -> current to CloudNotice.Message(R.string.cloud_too_large)
                        else -> throw failure
                    }
                } catch (failure: JSONException) {
                    throw IOException("Invalid response from the cloud", failure)
                } catch (failure: IllegalArgumentException) {
                    throw IOException("Invalid cloud data", failure)
                }
                mutableCloudNotice.value = notice
                result
            }
        }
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

internal enum class CloudAction { SAVE, RESTORE }

internal sealed interface CloudNotice {
    data class Message(@get:StringRes val text: Int, val version: CloudVersion? = null) : CloudNotice

    data class ConfirmRestore(val account: String, val version: CloudVersion) : CloudNotice
}
