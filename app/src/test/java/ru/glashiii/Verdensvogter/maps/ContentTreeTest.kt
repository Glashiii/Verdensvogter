package ru.glashiii.Verdensvogter.maps

import org.junit.Assert.assertEquals
import org.junit.Test

class ContentTreeTest {
    @Test
    fun searchingTitlesShowsNestedMatchesAndTheirParents() {
        val root = ContentGroup("root", "world", null, null, "География")
        val city = root.copy(id = "city", parentId = root.id, title = "Города")
        val port = GlossaryArticle("a", "world", "Северный порт", "", city.id)
        val fort = port.copy(id = "b", title = "Крепость")
        val folders = listOf(root, city)
        val articles = listOf(fort, port)
        assertEquals(
            contentRows(folders, listOf(port)),
            searchGlossary(folders, articles, "ПОРТ", emptySet()),
        )
        assertEquals(
            contentRows(folders),
            searchGlossary(folders, articles, "город", emptySet()),
        )
        assertEquals(emptyList<ContentRow>(), searchGlossary(folders, articles, "река", emptySet()))
    }

    @Test
    fun findingANestedFolderKeepsItsAncestorsAndOmitsOtherBranches() {
        val root = ContentGroup("root", "world", null, null, "География")
        val region = root.copy(id = "region", parentId = root.id, title = "Регионы")
        val city = root.copy(id = "city", parentId = region.id, title = "Северный порт")
        val other = root.copy(id = "other", parentId = root.id, title = "Горы")
        val groups = listOf(root, region, city, other)

        assertEquals(listOf(root, region, city), matchingGroupBranches(groups, "  ПОРТ "))
        assertEquals(emptyList<ContentGroup>(), matchingGroupBranches(groups, "озеро"))
        assertEquals(groups, matchingGroupBranches(groups, "   "))
    }

    @Test
    fun hiddenParentHidesDescendantsWithoutChangingTheirOwnVisibility() {
        val group = ContentGroup("root", "world", "map", null, "Root", visible = false)
        val child = group.copy(id = "child", parentId = group.id, title = "Child", visible = true)
        val marker = MapMarker("marker", "map", MapPosition(0.5, 0.5), "Port", "", groupId = child.id)
        val ungrouped = marker.copy(id = "other", groupId = null)
        val markers = listOf(marker, ungrouped)

        assertEquals(listOf(ungrouped), visibleMarkers(markers, listOf(group, child)))
        assertEquals(markers, visibleMarkers(markers, listOf(group.copy(visible = true), child)))
        assertEquals(listOf(ungrouped), visibleMarkers(markers, listOf(group.copy(visible = true), child.copy(visible = false))))
    }

    @Test
    fun collapsingAFolderHidesItsSubtreeButKeepsRootArticles() {
        val root = ContentGroup("root", "world", null, null, "Root")
        val child = root.copy(id = "child", parentId = root.id, title = "Child")
        val article = GlossaryArticle("a", "world", "In folder", "", child.id)
        val outside = article.copy(id = "b", title = "At root", folderId = null)
        val groups = listOf(root, child)
        val articles = listOf(article, outside)

        assertEquals(
            listOf(
                ContentRow.Group(root, 0, true, true, true),
                ContentRow.Group(child, 1, true, true, true),
                ContentRow.Article(article, 2),
                ContentRow.Article(outside, 0),
            ),
            contentRows(groups, articles),
        )
        assertEquals(
            listOf(ContentRow.Group(root, 0, true, true, false), ContentRow.Article(outside, 0)),
            contentRows(groups, articles, setOf(root.id)),
        )
    }
}
