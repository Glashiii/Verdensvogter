package ru.glashiii.Verdensvogter.maps

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "glossary_articles",
    foreignKeys = [
        ForeignKey(
            entity = WorldEntity::class,
            parentColumns = ["id"],
            childColumns = ["worldId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(ContentGroup::class, ["id"], ["folderId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("worldId"), Index("folderId")],
)
internal data class GlossaryArticle(
    @PrimaryKey val id: String,
    val worldId: String,
    val title: String,
    val body: String,
    val folderId: String? = null,
)
