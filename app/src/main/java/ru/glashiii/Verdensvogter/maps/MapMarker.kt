package ru.glashiii.Verdensvogter.maps

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

internal data class MapPosition(val x: Double, val y: Double) {
    init {
        require(x in 0.0..1.0 && y in 0.0..1.0)
    }
}

@Entity(
    tableName = "map_markers",
    foreignKeys = [
        ForeignKey(
            entity = MapEntity::class,
            parentColumns = ["id"],
            childColumns = ["mapId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MapEntity::class,
            parentColumns = ["id"],
            childColumns = ["linkedMapId"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = CustomMarkerIconEntity::class,
            parentColumns = ["id"],
            childColumns = ["customIconId"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = GlossaryArticle::class,
            parentColumns = ["id"],
            childColumns = ["linkedArticleId"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(ContentGroup::class, ["id"], ["groupId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("mapId"), Index("linkedMapId"), Index("customIconId"), Index("linkedArticleId"), Index("groupId")],
)
internal data class MapMarker(
    @PrimaryKey val id: String,
    val mapId: String,
    @Embedded val position: MapPosition,
    val title: String,
    val description: String,
    val linkedMapId: String? = null,
    @ColumnInfo(defaultValue = "'CIRCLE'") val shape: MarkerShape = MarkerShape.CIRCLE,
    val color: Int? = null,
    val customIconId: String? = null,
    val linkedArticleId: String? = null,
    val groupId: String? = null,
)
