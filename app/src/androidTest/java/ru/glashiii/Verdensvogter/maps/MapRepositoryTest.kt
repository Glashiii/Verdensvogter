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
    fun savesBothMapsAndRestoresSelectionAfterReopeningDatabase() {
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
            source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

            val repository = MapRepository(context, database)
            val firstId = repository.importMap(Uri.fromFile(source)).map.id
            val secondId = repository.importMap(Uri.fromFile(source)).map.id
            repository.selectMap(firstId)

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
        } finally {
            database.close()
            app.deleteDatabase(databaseName)
            testFiles.deleteRecursively()
        }
    }
}
