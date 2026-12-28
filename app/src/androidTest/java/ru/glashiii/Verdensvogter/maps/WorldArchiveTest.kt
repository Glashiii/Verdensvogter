package ru.glashiii.Verdensvogter.maps

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class WorldArchiveTest {
    @Test
    fun restoresWholeWorldAndLeavesPreviousWorldUsableOnInvalidRestore() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File.createTempFile("world-archive-", ".test", app.cacheDir).apply {
            delete()
            mkdir()
        }
        val source = Room.inMemoryDatabaseBuilder(app, MapDatabase::class.java).build()
        val target = Room.inMemoryDatabaseBuilder(app, MapDatabase::class.java).build()
        try {
            val original = MapRepository(testContext(app, root, "original"), source)
            val restored = MapRepository(testContext(app, root, "restored"), target)
            val image = File(root, "map.png")
            val bitmap = Bitmap.createBitmap(10, 5, Bitmap.Config.ARGB_8888)
            image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            val uri = Uri.fromFile(image)
            val map = original.importMap(uri).map
            val linkedMap = original.importMap(uri).map
            val icon = original.importCustomIcon(uri)
            val folder = original.createGroup(null, null, "Глоссарий")
            val child = original.createGroup(null, folder.id, "Города")
            val article = original.saveArticle("article-1", "Порт", "Описание", child.id)
            val group = original.createGroup(map.id, null, "Скрытые метки").copy(visible = false)
            original.updateGroup(group)
            val marker = MapMarker(
                "marker-1", map.id, MapPosition(0.5, 0.6), "Порт", "<a href=\"article:${article.id}\">Статья</a>",
                linkedMapId = linkedMap.id, color = 0xff224466.toInt(), customIconId = icon.id,
                linkedArticleId = article.id, groupId = group.id,
            )
            original.saveMarker(marker)
            original.selectMap(map.id)
            val archive = File(root, "world.zip")
            val link = CloudLink("647d36e5-e5dc-4bd9-bdfa-62bb40ff4a99", 1)
            val fingerprint = original.archive.export(archive)
            original.archive.recordUpload("account-1", link, fingerprint)
            assertFalse(original.archive.hasLocalChanges("account-1"))
            assertTrue(original.archive.hasLocalChanges("account-2"))

            restored.importMap(uri)
            restored.archive.restore(archive, "account-1", link)
            assertEquals(original.listMaps(), restored.listMaps())
            assertEquals(map.id, restored.selectedMapId())
            assertEquals(listOf(marker), restored.listMarkers(map.id))
            assertEquals(listOf(folder, child, group), restored.listGroups())
            assertEquals(listOf(article), restored.listArticles())
            assertEquals(icon.id, restored.listCustomIcons().single().id)
            assertEquals(10, restored.loadPreview(linkedMap.id).width)
            assertEquals(link, restored.archive.cloudLink("account-1"))
            assertFalse(restored.archive.hasLocalChanges("account-1"))
            restored.renameMap(linkedMap.id, "Новое название")
            assertTrue(restored.archive.hasLocalChanges("account-1"))

            val invalid = File(root, "invalid.zip").apply { writeText("not an archive") }
            assertThrows(IOException::class.java) { restored.archive.restore(invalid, "account-1", link.copy(revision = 2)) }
            assertEquals(link, restored.archive.cloudLink("account-1"))
            assertEquals("Новое название", restored.listMaps().first { it.id == linkedMap.id }.title)
            assertEquals(10, restored.loadPreview(map.id).width)

            val anotherWorld = MapRepository(testContext(app, root, "original"), source, "another-world")
            assertTrue(anotherWorld.listMaps().isEmpty())
            assertTrue(anotherWorld.listArticles().isEmpty())
            assertTrue(anotherWorld.listCustomIcons().isEmpty())
            val separateLink = link.copy(worldId = "47720e12-7db4-4139-b454-6ca920e53d94")
            anotherWorld.archive.restore(archive, "account-1", separateLink, "Второй мир")
            val newMap = anotherWorld.listMaps().single { it.id == anotherWorld.selectedMapId() }
            val newMarker = anotherWorld.listMarkers(newMap.id).single()
            val newArticle = anotherWorld.listArticles().single()
            assertTrue(newMap.id != map.id)
            assertEquals(10, anotherWorld.loadPreview(newMap.id).width)
            assertEquals(10, anotherWorld.loadPreview(checkNotNull(newMarker.linkedMapId)).width)
            assertEquals(newArticle.id, newMarker.linkedArticleId)
            assertEquals(newArticle.id, ArticleLinks.read(newMarker.description).links.single().articleId)
            assertEquals(anotherWorld.listCustomIcons().single().id, newMarker.customIconId)
            assertEquals(original.recentMarkerColors(), anotherWorld.recentMarkerColors())
            assertEquals("Второй мир", source.maps().world("another-world")?.title)
            assertFalse(anotherWorld.archive.hasLocalChanges("account-1"))
            assertFalse(original.archive.hasLocalChanges("account-1"))
            assertEquals(listOf(marker), original.listMarkers(map.id))
            anotherWorld.renameMap(newMap.id, "Другая карта")
            assertEquals(map.title, original.listMaps().first { it.id == map.id }.title)
        } finally {
            source.close()
            target.close()
            root.deleteRecursively()
        }
    }

    private fun testContext(app: Context, root: File, name: String): Context =
        object : ContextWrapper(app) {
            override fun getFilesDir(): File = File(root, name).apply { mkdirs() }
        }
}
