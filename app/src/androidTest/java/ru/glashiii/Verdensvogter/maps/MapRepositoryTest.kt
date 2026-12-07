package ru.glashiii.Verdensvogter.maps

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MapRepositoryTest {
    @Test
    fun restoresMapsSelectionAndTheirOwnMarkersAfterReopeningDatabase() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseName = "maps-test-${UUID.randomUUID()}.db"
        val testFiles = File(app.cacheDir, databaseName).apply { mkdirs() }
        val context = object : ContextWrapper(app) {
            override fun getFilesDir(): File = testFiles
        }

        val builder = Room.databaseBuilder(app, MapDatabase::class.java, databaseName)
        var database = builder.build()
        try {
            val source = File(testFiles, "source.png")
            val bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
            bitmap.setPixel(1, 1, 0xff335500.toInt())
            source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

            val repository = MapRepository(context, database)
            val articleId = UUID.randomUUID().toString()
            val article = repository.saveArticle(articleId, "Harbor", "Ships arrive at dusk.\nThe gate closes at night.")
            assertEquals(listOf(article), repository.listArticles())
            assertEquals(emptyList<MapEntity>(), repository.listMaps())
            val icon = repository.importCustomIcon(Uri.fromFile(source))
            val firstId = repository.importMap(Uri.fromFile(source)).map.id
            val secondId = repository.importMap(Uri.fromFile(source)).map.id
            repository.selectMap(firstId)
            val parent = repository.createGroup(firstId, null, "Ports")
            val group = repository.createGroup(firstId, parent.id, "North")
            repository.updateGroup(parent.copy(visible = false))
            val folder = repository.createGroup(null, null, "Places")
            val subfolder = repository.createGroup(null, folder.id, "Towns")
            val filedArticle = repository.saveArticle(articleId, article.title, article.body, subfolder.id)

            val marker = MapMarker(
                id = UUID.randomUUID().toString(),
                mapId = firstId,
                position = MapPosition(0.25, 0.72),
                title = "Harbor",
                description = "",
            )
            val otherMarker = marker.copy(id = UUID.randomUUID().toString(), mapId = secondId)
            val colors = (0..8).map { 0xff335500.toInt() + it }
            val editedMarker = marker.copy(
                title = "Old Harbor",
                description = "A port in the north.",
                linkedMapId = secondId,
                shape = MarkerShape.DIAMOND,
                color = colors.first(),
                customIconId = icon.id,
                linkedArticleId = articleId,
                groupId = group.id,
            )
            repository.saveMarker(marker)
            repository.saveMarker(otherMarker)
            colors.forEach { repository.saveMarker(editedMarker.copy(color = it)) }
            repository.saveMarker(editedMarker)

            val invalidImage = File(testFiles, "invalid.png").apply { writeText("invalid image") }
            assertThrows(IOException::class.java) {
                repository.importMap(Uri.fromFile(invalidImage))
            }
            assertEquals(2, File(testFiles, "maps").listFiles()?.size)

            database.close()
            source.delete()
            database = builder.build()
            val reopened = MapRepository(context, database)
            assertEquals(setOf(firstId, secondId), reopened.listMaps().map { it.id }.toSet())
            assertEquals(firstId, reopened.selectedMapId())
            val restored = reopened.loadPreview(firstId)
            assertEquals(40, restored.width)
            assertEquals(20, restored.height)
            assertEquals(40, reopened.loadPreview(secondId).width)
            assertEquals(listOf(editedMarker), reopened.listMarkers(firstId))
            assertEquals(listOf(filedArticle), reopened.listArticles())
            assertEquals(listOf(parent.copy(visible = false), group, folder, subfolder), reopened.listGroups())
            assertEquals(emptyList<MapMarker>(), visibleMarkers(reopened.listMarkers(firstId), listOf(parent.copy(visible = false), group)))
            val editedArticle = reopened.saveArticle(articleId, "Old Harbor", article.body, subfolder.id)
            assertEquals(listOf(editedArticle), reopened.listArticles())
            assertEquals(articleId, reopened.listMarkers(firstId).single().linkedArticleId)
            val restoredIcon = reopened.listCustomIcons().single()
            assertEquals(icon.id, restoredIcon.id)
            assertEquals(0, restoredIcon.bitmap.getPixel(0, 0))
            assertEquals(0xff335500.toInt(), restoredIcon.bitmap.getPixel(1, 1))
            assertEquals(listOf(colors.first()) + colors.drop(2).reversed(), reopened.recentMarkerColors())
            assertEquals(listOf(otherMarker), reopened.listMarkers(secondId))
            val articleToDelete = reopened.saveArticle(UUID.randomUUID().toString(), "Temporary article", "")
            reopened.saveMarker(otherMarker.copy(linkedArticleId = articleToDelete.id))
            reopened.deleteArticle(articleToDelete.id)
            assertEquals(listOf(editedArticle), reopened.listArticles())
            assertEquals(listOf(otherMarker), reopened.listMarkers(secondId))
            reopened.renameMap(secondId, "Renamed city")
            assertEquals("Renamed city", reopened.listMaps().first { it.id == secondId }.title)
            assertEquals(secondId, reopened.listMarkers(firstId).single().linkedMapId)
            reopened.selectMap(secondId)
            val remaining = reopened.deleteMap(secondId)
            assertEquals(listOf(firstId), remaining.maps.map { it.id })
            assertEquals(firstId, remaining.selectedId)
            assertEquals(emptyList<MapMarker>(), reopened.listMarkers(secondId))
            assertEquals(listOf(editedMarker.copy(linkedMapId = null)), remaining.markers)
            assertEquals(listOf(firstId), File(testFiles, "maps").list()?.toList())
            assertEquals(null, reopened.deleteMap(firstId).selectedId)
            assertEquals(null, reopened.selectedMapId())
            assertEquals(0, File(testFiles, "maps").listFiles()?.size)
            assertEquals(listOf(editedArticle), reopened.listArticles())
            assertEquals(listOf(folder, subfolder), reopened.listGroups())
            reopened.deleteGroup(folder)
            assertEquals(listOf(subfolder.copy(parentId = null)), reopened.listGroups())
            reopened.deleteGroup(subfolder)
            assertEquals(listOf(editedArticle.copy(folderId = null)), reopened.listArticles())
        } finally {
            database.close()
            app.deleteDatabase(databaseName)
            testFiles.deleteRecursively()
        }
    }
}
