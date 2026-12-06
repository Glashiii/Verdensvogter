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
    fun selectMap(worldId: String, mapId: String)

    @Query("SELECT * FROM map_markers WHERE mapId = :mapId ORDER BY rowid")
    fun listMarkers(mapId: String): List<MapMarker>

    @Upsert
    fun saveMarker(marker: MapMarker)

    @Delete
    fun deleteMarker(marker: MapMarker)
}

@Database(
    entities = [WorldEntity::class, MapEntity::class, MapMarker::class],
    version = 3,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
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

        private var instance: MapDatabase? = null

        @Synchronized
        fun open(context: Context): MapDatabase =
            instance ?: Room.databaseBuilder(
                context.applicationContext, MapDatabase::class.java, "verdensvogter.db",
            ).addMigrations(MIGRATION_2_3).build().also { instance = it }
    }
}
