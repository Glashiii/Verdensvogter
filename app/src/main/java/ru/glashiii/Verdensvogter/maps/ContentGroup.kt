package ru.glashiii.Verdensvogter.maps

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "content_groups",
    foreignKeys = [
        ForeignKey(WorldEntity::class, ["id"], ["worldId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(MapEntity::class, ["id"], ["mapId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ContentGroup::class, ["id"], ["parentId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("worldId"), Index("mapId"), Index("parentId")],
)
internal data class ContentGroup(
    @PrimaryKey val id: String,
    val worldId: String,
    val mapId: String?,
    val parentId: String?,
    val title: String,
    @ColumnInfo(defaultValue = "1") val visible: Boolean = true,
)

internal sealed interface ContentRow {
    val depth: Int

    data class Group(
        val group: ContentGroup,
        override val depth: Int,
        val ancestorsVisible: Boolean,
        val hasChildren: Boolean,
        val expanded: Boolean,
    ) : ContentRow

    data class Article(val article: GlossaryArticle, override val depth: Int) : ContentRow
}

internal fun contentRows(
    groups: List<ContentGroup>,
    articles: List<GlossaryArticle> = emptyList(),
    collapsed: Set<String> = emptySet(),
): List<ContentRow> {
    val children = groups.groupBy { it.parentId }
    val articlesByFolder = articles.groupBy { it.folderId }

    return buildList {
        fun addChildren(parentId: String?, depth: Int, visible: Boolean) {
            children[parentId].orEmpty().forEach { group ->
                val hasChildren = !children[group.id].isNullOrEmpty() || !articlesByFolder[group.id].isNullOrEmpty()
                val expanded = group.id !in collapsed
                add(ContentRow.Group(group, depth, visible, hasChildren, expanded))
                if (expanded) addChildren(group.id, depth + 1, visible && group.visible)
            }
            articlesByFolder[parentId].orEmpty().forEach { add(ContentRow.Article(it, depth)) }
        }
        addChildren(null, 0, true)
    }
}

internal fun visibleMarkers(markers: List<MapMarker>, groups: List<ContentGroup>): List<MapMarker> {
    val hiddenGroups = contentRows(groups).filterIsInstance<ContentRow.Group>()
        .filter { !it.group.visible || !it.ancestorsVisible }.mapTo(mutableSetOf()) { it.group.id }
    return markers.filterNot { it.groupId in hiddenGroups }
}

internal fun matchingGroupBranches(groups: List<ContentGroup>, query: String): List<ContentGroup> {
    val name = query.trim()
    if (name.isEmpty()) return groups
    val byId = groups.associateBy { it.id }
    val visible = mutableSetOf<String>()
    for (group in groups) {
        if (!group.title.contains(name, ignoreCase = true)) continue
        var id: String? = group.id
        while (id != null && visible.add(id)) {
            id = byId[id]?.parentId
        }
    }
    return groups.filter { it.id in visible }
}

internal fun searchGlossary(
    folders: List<ContentGroup>,
    articles: List<GlossaryArticle>,
    query: String,
    collapsed: Set<String>,
): List<ContentRow> {
    val matches = articles.filter { it.title.contains(query, ignoreCase = true) }
    val byId = folders.associateBy { it.id }
    val branches = matchingGroupBranches(folders, query).mapTo(mutableSetOf()) { it.id }
    for (article in matches) {
        var id = article.folderId
        while (id != null && branches.add(id)) id = byId[id]?.parentId
    }
    return contentRows(folders.filter { it.id in branches }, matches, collapsed)
}
