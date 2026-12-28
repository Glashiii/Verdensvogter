package ru.glashiii.Verdensvogter.maps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.graphics.scale
import ru.glashiii.Verdensvogter.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Callable

internal class MapRepository(
    private val context: Context,
    private val database: MapDatabase,
    private val worldId: String = WORLD_ID,
) {
    private val dao = database.maps()
    private val images = File(context.filesDir, "maps")
    val archive = WorldArchive(context, database, images, ::decodePreview, worldId)

    fun listMaps(): List<MapEntity> = dao.listMaps(worldId)

    fun listArticles(): List<GlossaryArticle> = dao.listArticles(worldId)

    fun deleteArticle(id: String) = dao.deleteArticle(worldId, id)

    fun saveArticle(id: String, title: String, body: String, folderId: String? = null): GlossaryArticle {
        val article = GlossaryArticle(id, worldId, title, body, folderId)
        database.runInTransaction {
            dao.insertWorld(WorldEntity(worldId))
            dao.saveArticle(article)
        }
        return article
    }

    fun listGroups(): List<ContentGroup> = dao.listGroups(worldId)

    fun createGroup(mapId: String?, parentId: String?, title: String): ContentGroup {
        val group = ContentGroup(UUID.randomUUID().toString(), worldId, mapId, parentId, title)
        database.runInTransaction {
            dao.insertWorld(WorldEntity(worldId))
            dao.insertGroup(group)
        }
        return group
    }

    fun updateGroup(group: ContentGroup) = dao.updateGroup(group)

    fun deleteGroup(group: ContentGroup) = dao.deleteGroup(group)

    fun renameMap(id: String, title: String) = dao.renameMap(worldId, id, title)

    fun deleteMap(id: String): MapsAfterDeletion {
        val result = database.runInTransaction(Callable {
            dao.deleteMap(worldId, id)
            val maps = listMaps()
            val selected = selectedMapId().takeIf { previous -> maps.any { it.id == previous } }
                ?: maps.firstOrNull()?.id
            dao.selectMap(worldId, selected)
            MapsAfterDeletion(maps, selected, selected?.let(::listMarkers).orEmpty())
        })
        imageFile(id).delete()
        return result
    }

    fun listMarkers(mapId: String): List<MapMarker> = dao.listMarkers(mapId)

    fun recentMarkerColors(): List<Int> = dao.recentMarkerColors(worldId)

    fun saveMarker(marker: MapMarker): List<Int> = database.runInTransaction(Callable {
        dao.saveMarker(marker)
        marker.color?.let { color ->
            dao.recordMarkerColor(RecentMarkerColor(color, worldId = worldId))
            dao.trimRecentMarkerColors(worldId, RECENT_COLOR_LIMIT)
        }
        recentMarkerColors()
    })

    fun deleteMarker(marker: MapMarker) = dao.deleteMarker(marker)

    fun listCustomIcons(): List<CustomMarkerIcon> = dao.listCustomIcons(worldId).mapNotNull { icon ->
        BitmapFactory.decodeByteArray(icon.png, 0, icon.png.size)?.let {
            CustomMarkerIcon(icon.id, icon.title, it)
        }
    }

    fun importCustomIcon(uri: Uri): CustomMarkerIcon {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        fun decode() = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        decode()
        val width = options.outWidth
        val height = options.outHeight
        if (width <= 0 || height <= 0) throw IOException("Could not read the marker image")
        val longest = maxOf(width, height)
        options.inSampleSize = 1
        while (longest / options.inSampleSize > ICON_MAX_SIDE * 2) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
        val decoded = decode() ?: throw IOException("Could not decode the marker image")
        val scale = ICON_MAX_SIDE.toDouble() / maxOf(decoded.width, decoded.height)
        val bitmap = if (scale < 1) {
            decoded.scale(
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
            )
        } else {
            decoded
        }
        val data = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, data)) throw IOException("Could not save the marker image")
        val icon = CustomMarkerIcon(UUID.randomUUID().toString(), imageTitle(uri, R.string.marker_untitled_icon), bitmap)
        dao.insertCustomIcon(CustomMarkerIconEntity(icon.id, icon.title, data.toByteArray(), worldId))
        return icon
    }

    fun selectedMapId(): String? = dao.selectedMapId(worldId)

    fun selectMap(mapId: String) {
        dao.selectMap(worldId, mapId)
    }

    fun importMap(uri: Uri): ImportedMap {
        val map = MapEntity(
            id = UUID.randomUUID().toString(),
            worldId = worldId,
            title = imageTitle(uri, R.string.untitled_map),
            importedAt = System.currentTimeMillis(),
        )
        val directory = imageDirectory()
        if (!directory.mkdirs() && !directory.isDirectory) {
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
                dao.insertWorld(WorldEntity(worldId))
                dao.insertMap(map)
                selectMap(map.id)
            }
            saved = true
            return ImportedMap(map, preview)
        } finally {
            if (!saved) file.delete()
        }
    }

    fun loadPreview(mapId: String): Bitmap = decodePreview(imageFile(mapId))

    private fun decodePreview(file: File): Bitmap {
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

    private fun imageDirectory(): File = dao.world(worldId)?.imageGeneration?.let { File(images, it) } ?: images

    private fun imageFile(mapId: String): File = File(imageDirectory(), mapId)

    private fun imageTitle(uri: Uri, fallback: Int): String {
        val displayName = context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        val title = displayName?.substringBeforeLast('.')?.trim().orEmpty()
        return title.ifBlank { context.getString(fallback) }
    }

    data class ImportedMap(val map: MapEntity, val preview: Bitmap)

    data class MapsAfterDeletion(val maps: List<MapEntity>, val selectedId: String?, val markers: List<MapMarker>)

    private companion object {
        const val PREVIEW_MAX_SIDE = 2048
        const val RECENT_COLOR_LIMIT = 8
        const val ICON_MAX_SIDE = 128
    }
}
