package ru.glashiii.Verdensvogter.maps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal const val WORLD_ID = "local-world"
internal const val MAX_ARCHIVE_BYTES = 64L * 1024 * 1024
private const val LEGACY_CLOUD_WORLD_ID = "00000000-0000-0000-0000-000000000000"

internal data class CloudLink(val worldId: String, val revision: Long)

internal fun WorldEntity.cloudLink(account: String): CloudLink? =
    cloudRevision?.takeIf { cloudAccount == account }?.let {
        CloudLink(cloudWorldId ?: LEGACY_CLOUD_WORLD_ID, it)
    }

internal class WorldArchive(
    private val context: Context,
    private val database: MapDatabase,
    private val images: File,
    private val decodePreview: (File) -> Bitmap,
    private val worldId: String,
) {
    private val dao = database.maps()

    fun temporaryFile(): File = File.createTempFile("world-", ".zip", context.cacheDir)

    fun cloudLink(account: String): CloudLink? = dao.world(worldId)?.cloudLink(account)

    fun hasLocalChanges(account: String): Boolean {
        val world = dao.world(worldId)
        val data = readLocal()
        val baseline = world?.takeIf { it.cloudAccount == account }?.cloudFingerprint
        if (baseline == null) return data.maps.isNotEmpty() || data.articles.isNotEmpty() ||
            data.groups.isNotEmpty() || data.icons.isNotEmpty()
        return data.fingerprint() != baseline
    }

    fun export(file: File): String {
        val data = readLocal()
        val manifest = data.toJson().apply { put("selectedMapId", data.selectedMapId) }
            .toString().toByteArray(Charsets.UTF_8)
        if (manifest.size > MAX_MANIFEST_BYTES) throw IOException("World manifest is too large")
        val directory = directory(dao.world(worldId)?.imageGeneration)
        var imageBudget = MAX_IMAGE_BYTES
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("world.json"))
            zip.write(manifest)
            zip.closeEntry()
            for (map in data.maps) {
                zip.putNextEntry(ZipEntry("maps/${map.id}"))
                imageBudget -= File(directory, map.id).inputStream().use { it.copyBounded(zip, imageBudget) }
                zip.closeEntry()
            }
        }
        if (file.length() > MAX_ARCHIVE_BYTES) throw IOException("World archive is too large")
        return data.fingerprint()
    }

    fun recordUpload(account: String, link: CloudLink, fingerprint: String) {
        database.runInTransaction {
            dao.insertWorld(WorldEntity(worldId))
            dao.recordCloudVersion(worldId, account, link.worldId, link.revision, fingerprint)
        }
    }

    fun restore(file: File, account: String, link: CloudLink, title: String? = null) {
        val generation = UUID.randomUUID().toString()
        val staged = directory(generation)
        if (!staged.mkdirs()) throw IOException("Could not stage map images")
        val previous = dao.world(worldId)
        val previousMaps = dao.listMaps(worldId)
        var committed = false
        try {
            val extracted = extract(file, staged)
            database.runInTransaction {
                val data = extracted.avoidCollisions(dao.otherWorldContentIds(worldId).toSet(), staged)
                dao.deleteWorld(worldId)
                dao.clearCustomIcons(worldId)
                dao.clearRecentColors(worldId)
                dao.insertWorld(
                    WorldEntity(
                        id = worldId,
                        selectedMapId = data.selectedMapId,
                        imageGeneration = generation,
                        title = previous?.title ?: title,
                    ),
                )
                data.maps.forEach(dao::insertMap)
                data.groups.forEach { dao.insertGroup(it.copy(parentId = null)) }
                data.groups.filter { it.parentId != null }.forEach(dao::updateGroup)
                data.articles.asReversed().forEach(dao::saveArticle)
                data.icons.asReversed().forEach(dao::insertCustomIcon)
                data.markers.forEach(dao::saveMarker)
                data.recentColors.asReversed().forEach {
                    dao.recordMarkerColor(RecentMarkerColor(it, worldId = worldId))
                }
                dao.recordCloudVersion(worldId, account, link.worldId, link.revision, readLocal().fingerprint())
            }
            committed = true
        } finally {
            if (!committed) staged.deleteRecursively()
        }
        val previousGeneration = previous?.imageGeneration
        if (previousGeneration != null) {
            directory(previousGeneration).deleteRecursively()
        } else {
            previousMaps.forEach { File(images, it.id).delete() }
        }
    }

    private fun extract(file: File, staged: File): Snapshot {
        try {
            ZipFile(file).use { zip -> require(zip.getEntry("world.json") != null) }
            ZipInputStream(file.inputStream().buffered()).use { zip ->
                require(zip.nextEntry?.name == "world.json")
                val json = ByteArrayOutputStream()
                zip.copyBounded(json, MAX_MANIFEST_BYTES.toLong())
                zip.closeEntry()
                val data = Snapshot.fromJson(JSONObject(json.toString(Charsets.UTF_8.name())), worldId)
                val remaining = data.maps.associateBy { "maps/${it.id}" }.toMutableMap()
                var budget = MAX_IMAGE_BYTES
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val map = requireNotNull(remaining.remove(entry.name))
                    require(!entry.isDirectory)
                    val destination = File(staged, map.id)
                    destination.outputStream().use { output ->
                        budget -= zip.copyBounded(output, budget)
                        output.fd.sync()
                    }
                    decodePreview(destination).recycle()
                    zip.closeEntry()
                }
                require(remaining.isEmpty())
                return data
            }
        } catch (failure: JSONException) {
            throw IOException("Invalid world manifest", failure)
        } catch (failure: IllegalArgumentException) {
            throw IOException("Invalid world archive", failure)
        }
    }

    private fun directory(generation: String?): File = generation?.let { File(images, it) } ?: images

    private fun readLocal(): Snapshot {
        val maps = dao.listMaps(worldId)
        return Snapshot(
            maps, dao.listGroups(worldId), dao.listArticles(worldId), dao.listCustomIcons(worldId),
            maps.flatMap { dao.listMarkers(it.id) }, dao.recentMarkerColors(worldId), dao.selectedMapId(worldId),
        )
    }

    private data class Snapshot(
        val maps: List<MapEntity>,
        val groups: List<ContentGroup>,
        val articles: List<GlossaryArticle>,
        val icons: List<CustomMarkerIconEntity>,
        val markers: List<MapMarker>,
        val recentColors: List<Int>,
        val selectedMapId: String?,
    ) {
        fun fingerprint(): String = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(toJson().toString().toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP,
        )

        fun toJson(): JSONObject = JSONObject().apply {
            put("version", 1)
            put("maps", maps.encode { map ->
                put("id", map.id).put("title", map.title).put("importedAt", map.importedAt)
            })
            put("groups", groups.encode { group ->
                put("id", group.id).put("title", group.title).put("mapId", group.mapId)
                    .put("parentId", group.parentId).put("visible", group.visible)
            })
            put("articles", articles.encode { article ->
                put("id", article.id).put("title", article.title).put("body", article.body)
                    .put("folderId", article.folderId)
            })
            put("icons", icons.encode { icon ->
                put("id", icon.id).put("title", icon.title).put("png", Base64.encodeToString(icon.png, Base64.NO_WRAP))
            })
            put("markers", markers.encode { marker ->
                put("id", marker.id).put("mapId", marker.mapId).put("title", marker.title)
                    .put("description", marker.description).put("x", marker.position.x).put("y", marker.position.y)
                    .put("shape", marker.shape.name).put("color", marker.color).put("customIconId", marker.customIconId)
                    .put("linkedMapId", marker.linkedMapId).put("linkedArticleId", marker.linkedArticleId)
                    .put("groupId", marker.groupId)
            })
            put("recentColors", JSONArray(recentColors))
        }

        companion object {
            fun fromJson(json: JSONObject, worldId: String): Snapshot {
                require(json.getInt("version") == 1)
                val maps = json.decode("maps") {
                    val id = getString("id")
                    require(UUID.fromString(id).toString() == id)
                    MapEntity(id, worldId, getString("title"), getLong("importedAt"))
                }
                val groups = json.decode("groups") {
                    ContentGroup(
                        getString("id"), worldId, nullableString("mapId"), nullableString("parentId"),
                        getString("title"), getBoolean("visible"),
                    )
                }
                val articles = json.decode("articles") {
                    GlossaryArticle(getString("id"), worldId, getString("title"), getString("body"), nullableString("folderId"))
                }
                val icons = json.decode("icons") {
                    val png = Base64.decode(getString("png"), Base64.NO_WRAP)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(png, 0, png.size, bounds)
                    require(bounds.outWidth in 1..128 && bounds.outHeight in 1..128 && bounds.outMimeType == "image/png")
                    requireNotNull(BitmapFactory.decodeByteArray(png, 0, png.size)).recycle()
                    CustomMarkerIconEntity(getString("id"), getString("title"), png, worldId)
                }
                val markers = json.decode("markers") {
                    MapMarker(
                        getString("id"), getString("mapId"), MapPosition(getDouble("x"), getDouble("y")),
                        getString("title"), getString("description"), nullableString("linkedMapId"),
                        MarkerShape.valueOf(getString("shape")), if (isNull("color")) null else getInt("color"),
                        nullableString("customIconId"), nullableString("linkedArticleId"), nullableString("groupId"),
                    )
                }
                val colors = json.getJSONArray("recentColors")
                require(colors.length() <= 8)
                return Snapshot(
                    maps, groups, articles, icons, markers, List(colors.length(), colors::getInt),
                    json.nullableString("selectedMapId"),
                ).also { it.validateReferences() }
            }
        }

        fun avoidCollisions(reservedIds: Set<String>, staged: File): Snapshot {
            val ids = maps.map { it.id } + groups.map { it.id } + articles.map { it.id } +
                icons.map { it.id } + markers.map { it.id }
            val replacements = ids.filter { it in reservedIds }.distinct().associateWith { UUID.randomUUID().toString() }
            if (replacements.isEmpty()) return this
            fun remap(id: String): String = replacements[id] ?: id
            fun optional(id: String?): String? = id?.let(::remap)
            val articleIds = articles.associate { it.id to remap(it.id) }
            return copy(
                maps = maps.map { map ->
                    val id = remap(map.id)
                    if (id != map.id && !File(staged, map.id).renameTo(File(staged, id))) {
                        throw IOException("Could not stage the map image")
                    }
                    map.copy(id = id)
                },
                groups = groups.map { group ->
                    group.copy(id = remap(group.id), mapId = optional(group.mapId), parentId = optional(group.parentId))
                },
                articles = articles.map { article ->
                    article.copy(
                        id = remap(article.id), folderId = optional(article.folderId),
                        body = ArticleLinks.remap(article.body, articleIds),
                    )
                },
                icons = icons.map { it.copy(id = remap(it.id)) },
                markers = markers.map { marker ->
                    marker.copy(
                        id = remap(marker.id), mapId = remap(marker.mapId), groupId = optional(marker.groupId),
                        customIconId = optional(marker.customIconId), linkedMapId = optional(marker.linkedMapId),
                        linkedArticleId = optional(marker.linkedArticleId),
                        description = ArticleLinks.remap(marker.description, articleIds),
                    )
                },
                selectedMapId = optional(selectedMapId),
            )
        }

        private fun validateReferences() {
            val mapIds = maps.map { it.id }.toSet()
            val groupById = groups.associateBy { it.id }
            val articleIds = articles.map { it.id }.toSet()
            val iconIds = icons.map { it.id }.toSet()
            require(mapIds.size == maps.size && groupById.size == groups.size)
            require(articleIds.size == articles.size && iconIds.size == icons.size)
            require(markers.map { it.id }.toSet().size == markers.size)
            require(selectedMapId == null || selectedMapId in mapIds)
            val depths = mutableMapOf<String, Int>()
            for (group in groups) {
                require(group.mapId == null || group.mapId in mapIds)
                val path = mutableSetOf<String>()
                var current: ContentGroup? = group
                while (current != null && current.id !in depths) {
                    require(path.add(current.id) && path.size <= MAX_GROUP_DEPTH)
                    val parent = current.parentId?.let { requireNotNull(groupById[it]) }
                    require(parent == null || parent.mapId == current.mapId)
                    current = parent
                }
                var depth = current?.let { depths.getValue(it.id) } ?: 0
                for (id in path.reversed()) {
                    depth += 1
                    require(depth <= MAX_GROUP_DEPTH)
                    depths[id] = depth
                }
            }
            for (article in articles) {
                require(article.folderId == null || groupById[article.folderId]?.let { it.mapId == null } == true)
            }
            for (marker in markers) {
                require(marker.mapId in mapIds && (marker.linkedMapId == null || marker.linkedMapId in mapIds))
                require(marker.linkedArticleId == null || marker.linkedArticleId in articleIds)
                require(marker.customIconId == null || marker.customIconId in iconIds)
                require(marker.groupId == null || groupById[marker.groupId]?.mapId == marker.mapId)
            }
        }
    }

    private companion object {
        const val MAX_MANIFEST_BYTES = 16 * 1024 * 1024
        const val MAX_IMAGE_BYTES = 128L * 1024 * 1024
        const val MAX_GROUP_DEPTH = 256
    }
}

private fun JSONObject.nullableString(key: String): String? = if (isNull(key)) null else getString(key)

private fun <T> List<T>.encode(write: JSONObject.(T) -> Unit): JSONArray =
    JSONArray().also { array -> forEach { array.put(JSONObject().apply { write(it) }) } }

private fun <T> JSONObject.decode(key: String, read: JSONObject.() -> T): List<T> =
    getJSONArray(key).let { array -> List(array.length()) { read(array.getJSONObject(it)) } }

internal fun InputStream.copyBounded(output: OutputStream, limit: Long): Long {
    var total = 0L
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = read(buffer)
        if (count == -1) return total
        total += count
        if (total > limit) throw IOException("Cloud data exceeds its size limit")
        output.write(buffer, 0, count)
    }
}
