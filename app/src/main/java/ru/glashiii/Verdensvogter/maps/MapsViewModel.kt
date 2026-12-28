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
import ru.glashiii.Verdensvogter.cloud.CloudEmailInUse
import ru.glashiii.Verdensvogter.cloud.CloudHttpException
import ru.glashiii.Verdensvogter.cloud.CloudVersion
import ru.glashiii.Verdensvogter.cloud.CloudWorld
import java.io.IOException
import java.util.UUID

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
    private val mutableCloudAccount = MutableStateFlow(CloudAccount(configured = cloud.configured))
    val cloudAccount = mutableCloudAccount.asStateFlow()
    private val mutableAccountForm = MutableStateFlow<AccountFormState>(AccountFormState.Idle)
    val accountForm = mutableAccountForm.asStateFlow()

    init {
        loadMaps()
        viewModelScope.launch {
            val email = withContext(Dispatchers.IO) { cloud.signedInEmail() }
            mutableCloudAccount.update { it.copy(loaded = true, email = email) }
        }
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

    fun submitCloudAccount(email: String, password: String, name: String?, action: CloudAction?) {
        if (state.value.busy || !cloud.configured || accountForm.value == AccountFormState.Submitting) return
        mutableAccountForm.value = AccountFormState.Submitting
        viewModelScope.launch {
            val genericFailure = AccountFormState.Error(R.string.cloud_auth_error)
            var failure = genericFailure
            var signedInEmail: String? = null
            var registered = false
            runOperation(error = null) { current ->
                try {
                    if (name != null) {
                        cloud.register(name, email, password)
                        registered = true
                    }
                    signedInEmail = cloud.login(email, password)
                } catch (_: CloudEmailInUse) {
                    failure = AccountFormState.Error(R.string.cloud_email_in_use)
                } catch (response: CloudHttpException) {
                    failure = when {
                        response.status == 429 -> AccountFormState.Error(R.string.cloud_auth_rate_limited)
                        name == null && response.status in setOf(400, 401, 403) ->
                            AccountFormState.Error(R.string.cloud_login_failed)
                        name != null && response.status == 400 -> AccountFormState.Error(R.string.cloud_register_invalid)
                        else -> genericFailure
                    }
                } catch (error: Exception) {
                    if (error !is IOException && error !is JSONException && error !is IllegalArgumentException) throw error
                }
                current
            }
            val accountEmail = signedInEmail
            if (accountEmail == null) {
                if (registered) failure = AccountFormState.Error(R.string.cloud_registered_retry, accountCreated = true)
                mutableAccountForm.value = failure
                return@launch
            }
            mutableCloudAccount.update { it.copy(email = accountEmail) }
            mutableAccountForm.value = AccountFormState.Success
            if (action == null) {
                mutableCloudNotice.value = CloudNotice.Message(
                    if (registered) R.string.cloud_register_ok else R.string.cloud_login_ok,
                )
            } else {
                cloudAction(action)
            }
        }
    }

    fun resetAccountForm() {
        if (accountForm.value != AccountFormState.Submitting) mutableAccountForm.value = AccountFormState.Idle
    }

    fun cloudSignOut() = cloudOperation { current ->
        cloud.signOut()
        mutableCloudAccount.update { it.copy(email = null) }
        current to CloudNotice.Message(R.string.cloud_signed_out)
    }

    fun cloudAction(action: CloudAction) = cloudOperation { current -> performCloudAction(current, action) }

    fun nameNewCloudWorld() = cloudOperation { current ->
        current to newWorldNotice(current, cloud.account())
    }

    fun createCloudWorld(request: CloudNotice.NewWorld, title: String) = cloudOperation { current ->
        val account = cloud.account()
        if (account != request.account) return@cloudOperation current to CloudNotice.Message(R.string.cloud_login_required)
        saveCloud(current, account, CloudLink(request.id, 0), title)
    }

    fun selectCloudWorld(library: CloudNotice.Library, world: CloudWorld) = cloudOperation { current ->
        val account = cloud.account()
        if (account != library.account) return@cloudOperation current to CloudNotice.Message(R.string.cloud_login_required)
        val archive = repository.archive
        if (archive.hasLocalChanges(account)) {
            return@cloudOperation current to CloudNotice.ConfirmRestore(account, world)
        }
        if (archive.cloudLink(account) == world.link()) {
            return@cloudOperation current to CloudNotice.Message(R.string.cloud_up_to_date)
        }
        restoreCloud(current, account, world)
    }

    fun confirmCloudRestore(restore: CloudNotice.ConfirmRestore) = cloudOperation { current ->
        val account = cloud.account()
        if (account != restore.account) return@cloudOperation current to CloudNotice.Message(R.string.cloud_login_required)
        restoreCloud(current, account, restore.world)
    }

    fun dismissCloudNotice(notice: CloudNotice) {
        mutableCloudNotice.compareAndSet(notice, null)
    }

    private fun performCloudAction(current: MapsState, action: CloudAction): Pair<MapsState, CloudNotice> {
        val account = cloud.account()
        if (action == CloudAction.BROWSE) {
            return current to CloudNotice.Library(account, cloud.worlds())
        }
        val link = repository.archive.cloudLink(account)
            ?: return current to newWorldNotice(current, account)
        return saveCloud(current, account, link)
    }

    private fun newWorldNotice(current: MapsState, account: String): CloudNotice.NewWorld =
        CloudNotice.NewWorld(account, UUID.randomUUID().toString(), current.selectedMap?.title.orEmpty())

    private fun saveCloud(
        current: MapsState, account: String, link: CloudLink, title: String? = null,
    ): Pair<MapsState, CloudNotice> {
        val archive = repository.archive
        val file = archive.temporaryFile()
        try {
            val fingerprint = archive.export(file)
            val saved = cloud.upload(file, link.worldId, link.revision, title)
            archive.recordUpload(account, saved.link(), fingerprint)
            return current to CloudNotice.Message(R.string.cloud_saved, saved.version)
        } finally {
            file.delete()
        }
    }

    private fun restoreCloud(current: MapsState, account: String, world: CloudWorld): Pair<MapsState, CloudNotice> {
        val archive = repository.archive
        val file = archive.temporaryFile()
        try {
            cloud.download(world, file)
            archive.restore(file, account, world.link())
            return readWorld(current) to CloudNotice.Message(R.string.cloud_restored, world.version)
        } finally {
            file.delete()
        }
    }

    private fun CloudWorld.link(): CloudLink = CloudLink(id, version.revision)

    private fun cloudOperation(operation: (MapsState) -> Pair<MapsState, CloudNotice>) {
        viewModelScope.launch {
            runOperation(error = R.string.cloud_error) { current ->
                val (result, notice) = try {
                    operation(current)
                } catch (failure: CloudHttpException) {
                    when (failure.status) {
                        401 -> {
                            cloud.signOut()
                            mutableCloudAccount.update { it.copy(email = null) }
                            current to CloudNotice.Message(R.string.cloud_login_required)
                        }
                        403 -> current to CloudNotice.Message(R.string.cloud_access_denied)
                        404 -> current to CloudNotice.Message(R.string.cloud_world_missing)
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

internal enum class CloudAction { SAVE, BROWSE }

internal data class CloudAccount(val configured: Boolean, val loaded: Boolean = false, val email: String? = null)

internal sealed interface AccountFormState {
    data object Idle : AccountFormState
    data object Submitting : AccountFormState
    data object Success : AccountFormState
    data class Error(@get:StringRes val text: Int, val accountCreated: Boolean = false) : AccountFormState
}

internal sealed interface CloudNotice {
    data class Message(@get:StringRes val text: Int, val version: CloudVersion? = null) : CloudNotice

    data class Library(val account: String, val worlds: List<CloudWorld>) : CloudNotice

    data class NewWorld(val account: String, val id: String, val suggestedTitle: String) : CloudNotice

    data class ConfirmRestore(val account: String, val world: CloudWorld) : CloudNotice
}
