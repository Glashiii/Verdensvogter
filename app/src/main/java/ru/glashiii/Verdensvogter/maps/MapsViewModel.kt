package ru.glashiii.Verdensvogter.maps

import android.app.Application
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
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
            ready = true,
        )
    }

    fun selectMap(id: String) {
        if (state.value.maps.none { it.id == id }) return
        updateMaps(R.string.map_storage_error) { current ->
            val preview = previewOrNull(id)
            repository.selectMap(id)
            current.copy(selectedMapId = id, preview = preview)
        }
    }

    fun importMap(uri: Uri) = updateMaps(R.string.map_import_error) { current ->
        val imported = repository.importMap(uri)
        current.copy(
            maps = listOf(imported.map) + current.maps,
            selectedMapId = imported.map.id,
            preview = imported.preview,
        )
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
        val current = mutableState.value
        if (current.busy) return
        mutableState.value = current.copy(busy = true, error = null)
        viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { operation(current.copy(error = null)) }
            } catch (_: IOException) {
                current.copy(error = error)
            } catch (_: SecurityException) {
                current.copy(error = error)
            } catch (_: SQLiteException) {
                current.copy(error = error)
            }
            mutableState.value = result.copy(busy = false)
        }
    }
}
