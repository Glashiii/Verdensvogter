package ru.glashiii.Verdensvogter.maps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import ru.glashiii.Verdensvogter.R
import java.io.File
import java.io.IOException
import java.util.UUID

internal class MapRepository(
    private val context: Context,
    private val database: MapDatabase,
) {
    private val dao = database.maps()
    private val images = File(context.filesDir, "maps")

    fun listMaps(): List<MapEntity> = dao.listMaps(WORLD_ID)

    fun listMarkers(mapId: String): List<MapMarker> = dao.listMarkers(mapId)

    fun saveMarker(marker: MapMarker) = dao.saveMarker(marker)

    fun deleteMarker(marker: MapMarker) = dao.deleteMarker(marker)

    fun selectedMapId(): String? = dao.selectedMapId(WORLD_ID)

    fun selectMap(mapId: String) {
        dao.selectMap(WORLD_ID, mapId)
    }

    fun importMap(uri: Uri): ImportedMap {
        val map = MapEntity(
            id = UUID.randomUUID().toString(),
            worldId = WORLD_ID,
            title = mapTitle(uri),
            importedAt = System.currentTimeMillis(),
        )
        if (!images.mkdirs() && !images.isDirectory) {
            throw IOException("Could not create the map image directory")
        }

        val file = imageFile(map.id)
        var saved = false
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Could not open the selected image")
            input.use { source -> file.outputStream().use { source.copyTo(it) } }
            val preview = loadPreview(map.id)
            // Publish the map only after the private copy can be displayed.
            database.runInTransaction {
                dao.insertWorld(WorldEntity(WORLD_ID))
                dao.insertMap(map)
                selectMap(map.id)
            }
            saved = true
            return ImportedMap(map, preview)
        } finally {
            if (!saved) file.delete()
        }
    }

    fun loadPreview(mapId: String): Bitmap {
        val file = imageFile(mapId)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                // Keep the original file and bound the size of the decoded screen preview.
                val largestSide = maxOf(info.size.width, info.size.height)
                if (largestSide > PREVIEW_MAX_SIDE) {
                    val scale = PREVIEW_MAX_SIDE.toDouble() / largestSide
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        }

        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            throw IOException("Could not read the map image")
        }
        options.inSampleSize = 1
        val largestSide = maxOf(options.outWidth, options.outHeight)
        while (largestSide / options.inSampleSize > PREVIEW_MAX_SIDE) {
            options.inSampleSize *= 2
        }
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(file.path, options)
            ?: throw IOException("Could not decode the map image")
    }

    private fun imageFile(mapId: String): File = File(images, mapId)

    private fun mapTitle(uri: Uri): String {
        val displayName = context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        val title = displayName?.substringBeforeLast('.')?.trim().orEmpty()
        return title.ifBlank { context.getString(R.string.untitled_map) }
    }

    data class ImportedMap(val map: MapEntity, val preview: Bitmap)

    private companion object {
        const val WORLD_ID = "local-world"
        const val PREVIEW_MAX_SIDE = 2048
    }
}
