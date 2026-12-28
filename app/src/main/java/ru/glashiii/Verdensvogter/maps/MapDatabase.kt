package ru.glashiii.Verdensvogter.maps

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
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
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

@Entity(tableName = "worlds")
internal data class WorldEntity(
    @PrimaryKey val id: String,
    val selectedMapId: String? = null,
    val imageGeneration: String? = null,
    val cloudAccount: String? = null,
    val cloudRevision: Long? = null,
    val cloudFingerprint: String? = null,
    val cloudWorldId: String? = null,
    val title: String? = null,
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

@Entity(tableName = "recent_marker_colors", indices = [Index(value = ["worldId", "color"], unique = true)])
internal data class RecentMarkerColor(
    val color: Int,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(defaultValue = "'local-world'") val worldId: String = WORLD_ID,
)

@Entity(tableName = "custom_marker_icons", indices = [Index("worldId")])
internal data class CustomMarkerIconEntity(
    @PrimaryKey val id: String,
    val title: String,
    val png: ByteArray,
    @ColumnInfo(defaultValue = "'local-world'") val worldId: String = WORLD_ID,
)

@Dao
internal interface MapDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertWorld(world: WorldEntity)

    @Query("SELECT * FROM worlds WHERE id = :id")
    fun world(id: String): WorldEntity?

    @Query("SELECT * FROM worlds ORDER BY rowid")
    fun listWorlds(): List<WorldEntity>

    @Query("UPDATE worlds SET title = :title WHERE id = :id")
    fun renameWorld(id: String, title: String)

    @Query("""
        SELECT id FROM maps WHERE worldId != :id
        UNION SELECT id FROM content_groups WHERE worldId != :id
        UNION SELECT id FROM glossary_articles WHERE worldId != :id
        UNION SELECT id FROM custom_marker_icons WHERE worldId != :id
        UNION SELECT map_markers.id FROM map_markers JOIN maps ON maps.id = map_markers.mapId
            WHERE maps.worldId != :id
    """)
    fun otherWorldContentIds(id: String): List<String>

    @Query("DELETE FROM worlds WHERE id = :id")
    fun deleteWorld(id: String)

    @Query("UPDATE worlds SET cloudAccount = :account, cloudWorldId = :worldId, cloudRevision = :revision, cloudFingerprint = :fingerprint WHERE id = :id")
    fun recordCloudVersion(id: String, account: String, worldId: String, revision: Long, fingerprint: String)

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

    @Query("SELECT color FROM recent_marker_colors WHERE worldId = :worldId ORDER BY id DESC")
    fun recentMarkerColors(worldId: String): List<Int>

    @Query("DELETE FROM recent_marker_colors WHERE worldId = :worldId AND id NOT IN (SELECT id FROM recent_marker_colors WHERE worldId = :worldId ORDER BY id DESC LIMIT :limit)")
    fun trimRecentMarkerColors(worldId: String, limit: Int)

    @Insert
    fun insertCustomIcon(icon: CustomMarkerIconEntity)

    @Query("SELECT * FROM custom_marker_icons WHERE worldId = :worldId ORDER BY rowid DESC")
    fun listCustomIcons(worldId: String): List<CustomMarkerIconEntity>

    @Query("DELETE FROM custom_marker_icons WHERE worldId = :worldId")
    fun clearCustomIcons(worldId: String)

    @Query("DELETE FROM recent_marker_colors WHERE worldId = :worldId")
    fun clearRecentColors(worldId: String)

    @Query("SELECT * FROM glossary_articles WHERE worldId = :worldId ORDER BY rowid DESC")
    fun listArticles(worldId: String): List<GlossaryArticle>

    @Upsert
    fun saveArticle(article: GlossaryArticle)

    @Query("DELETE FROM glossary_articles WHERE worldId = :worldId AND id = :articleId")
    fun deleteArticle(worldId: String, articleId: String)

    @Query("SELECT * FROM content_groups WHERE worldId = :worldId ORDER BY rowid")
    fun listGroups(worldId: String): List<ContentGroup>

    @Insert
    fun insertGroup(group: ContentGroup)

    @Update
    fun updateGroup(group: ContentGroup)

    @Delete
    fun deleteGroup(group: ContentGroup)
}

@Database(
    entities = [
        WorldEntity::class, MapEntity::class, MapMarker::class, RecentMarkerColor::class,
        CustomMarkerIconEntity::class, GlossaryArticle::class, ContentGroup::class,
    ],
    version = 10,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 3, to = 4)],
)
internal abstract class MapDatabase : RoomDatabase() {
    abstract fun maps(): MapDao

    companion object {
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE worlds ADD COLUMN title TEXT")
                connection.execSQL("ALTER TABLE custom_marker_icons ADD COLUMN worldId TEXT NOT NULL DEFAULT 'local-world'")
                connection.execSQL("CREATE INDEX index_custom_marker_icons_worldId ON custom_marker_icons(worldId)")
                connection.execSQL("ALTER TABLE recent_marker_colors ADD COLUMN worldId TEXT NOT NULL DEFAULT 'local-world'")
                connection.execSQL("DROP INDEX index_recent_marker_colors_color")
                connection.execSQL(
                    "CREATE UNIQUE INDEX index_recent_marker_colors_worldId_color ON recent_marker_colors(worldId, color)",
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE worlds ADD COLUMN cloudWorldId TEXT")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE worlds ADD COLUMN imageGeneration TEXT")
                connection.execSQL("ALTER TABLE worlds ADD COLUMN cloudAccount TEXT")
                connection.execSQL("ALTER TABLE worlds ADD COLUMN cloudRevision INTEGER")
                connection.execSQL("ALTER TABLE worlds ADD COLUMN cloudFingerprint TEXT")
            }
        }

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

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """
                    CREATE TABLE glossary_articles (
                        id TEXT NOT NULL PRIMARY KEY, worldId TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL,
                        FOREIGN KEY(worldId) REFERENCES worlds(id) ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                connection.execSQL("CREATE INDEX index_glossary_articles_worldId ON glossary_articles(worldId)")
                connection.execSQL(
                    "ALTER TABLE map_markers ADD COLUMN linkedArticleId TEXT REFERENCES glossary_articles(id) ON DELETE SET NULL",
                )
                connection.execSQL("CREATE INDEX index_map_markers_linkedArticleId ON map_markers(linkedArticleId)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """
                    CREATE TABLE content_groups (
                        id TEXT NOT NULL PRIMARY KEY, worldId TEXT NOT NULL, mapId TEXT, parentId TEXT,
                        title TEXT NOT NULL, visible INTEGER NOT NULL DEFAULT 1,
                        FOREIGN KEY(worldId) REFERENCES worlds(id) ON DELETE CASCADE,
                        FOREIGN KEY(mapId) REFERENCES maps(id) ON DELETE CASCADE,
                        FOREIGN KEY(parentId) REFERENCES content_groups(id) ON DELETE SET NULL
                    )
                    """.trimIndent(),
                )
                connection.execSQL("CREATE INDEX index_content_groups_worldId ON content_groups(worldId)")
                connection.execSQL("CREATE INDEX index_content_groups_mapId ON content_groups(mapId)")
                connection.execSQL("CREATE INDEX index_content_groups_parentId ON content_groups(parentId)")
                connection.execSQL(
                    "ALTER TABLE map_markers ADD COLUMN groupId TEXT REFERENCES content_groups(id) ON DELETE SET NULL",
                )
                connection.execSQL("CREATE INDEX index_map_markers_groupId ON map_markers(groupId)")
                connection.execSQL(
                    "ALTER TABLE glossary_articles ADD COLUMN folderId TEXT REFERENCES content_groups(id) ON DELETE SET NULL",
                )
                connection.execSQL("CREATE INDEX index_glossary_articles_folderId ON glossary_articles(folderId)")
            }
        }

        private var instance: MapDatabase? = null

        @Synchronized
        fun open(context: Context): MapDatabase =
            instance ?: Room.databaseBuilder(
                context.applicationContext, MapDatabase::class.java, "verdensvogter.db",
            ).addMigrations(MIGRATION_2_3, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
                .build().also { instance = it }
    }
}
