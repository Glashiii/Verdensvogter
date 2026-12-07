package ru.glashiii.Verdensvogter.maps

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

@Entity(tableName = "worlds")
internal data class WorldEntity(
    @PrimaryKey val id: String,
    val selectedMapId: String? = null,
)

@Entity(
    tableName = "maps",
    foreignKeys = [
        ForeignKey(
            entity = WorldEntity::class,
            parentColumns = ["id"],
            childColumns = ["worldId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("worldId")],
)
internal data class MapEntity(
    @PrimaryKey val id: String,
    val worldId: String,
    val title: String,
    val importedAt: Long,
)

@Entity(tableName = "recent_marker_colors", indices = [Index(value = ["color"], unique = true)])
internal data class RecentMarkerColor(
    val color: Int,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
)

@Entity(tableName = "custom_marker_icons")
internal data class CustomMarkerIconEntity(
    @PrimaryKey val id: String,
    val title: String,
    val png: ByteArray,
)

@Dao
internal interface MapDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertWorld(world: WorldEntity)

    @Insert
    fun insertMap(map: MapEntity)

    @Query("SELECT * FROM maps WHERE worldId = :worldId ORDER BY importedAt DESC, id")
    fun listMaps(worldId: String): List<MapEntity>

    @Query("SELECT selectedMapId FROM worlds WHERE id = :worldId")
    fun selectedMapId(worldId: String): String?

    @Query("UPDATE worlds SET selectedMapId = :mapId WHERE id = :worldId")
    fun selectMap(worldId: String, mapId: String?)

    @Query("UPDATE maps SET title = :title WHERE worldId = :worldId AND id = :mapId")
    fun renameMap(worldId: String, mapId: String, title: String)

    @Query("DELETE FROM maps WHERE worldId = :worldId AND id = :mapId")
    fun deleteMap(worldId: String, mapId: String)

    @Query("SELECT * FROM map_markers WHERE mapId = :mapId ORDER BY rowid")
    fun listMarkers(mapId: String): List<MapMarker>

    @Upsert
    fun saveMarker(marker: MapMarker)

    @Delete
    fun deleteMarker(marker: MapMarker)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun recordMarkerColor(color: RecentMarkerColor)

    @Query("SELECT color FROM recent_marker_colors ORDER BY id DESC")
    fun recentMarkerColors(): List<Int>

    @Query("DELETE FROM recent_marker_colors WHERE id NOT IN (SELECT id FROM recent_marker_colors ORDER BY id DESC LIMIT :limit)")
    fun trimRecentMarkerColors(limit: Int)

    @Insert
    fun insertCustomIcon(icon: CustomMarkerIconEntity)

    @Query("SELECT * FROM custom_marker_icons ORDER BY rowid DESC")
    fun listCustomIcons(): List<CustomMarkerIconEntity>
}

@Database(
    entities = [
        WorldEntity::class, MapEntity::class, MapMarker::class, RecentMarkerColor::class,
        CustomMarkerIconEntity::class,
    ],
    version = 5,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 3, to = 4)],
)
internal abstract class MapDatabase : RoomDatabase() {
    abstract fun maps(): MapDao

    companion object {
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "ALTER TABLE map_markers ADD COLUMN linkedMapId TEXT REFERENCES maps(id) ON DELETE SET NULL",
                )
                connection.execSQL("CREATE INDEX index_map_markers_linkedMapId ON map_markers(linkedMapId)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "CREATE TABLE custom_marker_icons (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, png BLOB NOT NULL)",
                )
                connection.execSQL(
                    "ALTER TABLE map_markers ADD COLUMN customIconId TEXT REFERENCES custom_marker_icons(id) ON DELETE SET NULL",
                )
                connection.execSQL("CREATE INDEX index_map_markers_customIconId ON map_markers(customIconId)")
            }
        }

        private var instance: MapDatabase? = null

        @Synchronized
        fun open(context: Context): MapDatabase =
            instance ?: Room.databaseBuilder(
                context.applicationContext, MapDatabase::class.java, "verdensvogter.db",
            ).addMigrations(MIGRATION_2_3, MIGRATION_4_5).build().also { instance = it }
    }
}
