package ru.glashiii.Verdensvogter.maps

import org.junit.Assert.assertEquals
import org.junit.Test

class ArticleLinksTest {
    @Test
    fun makesOnlyTheSelectedWordsLinkableAndPreservesPlainText() {
        val source = "Read Harbor & Port.\nUse <b>plain text</b>."
        val insertion = ArticleLinks.replaceSelection(source, 5, 18, "harbor-id", "Article title")
        val contents = source.replaceRange(insertion.start, insertion.end, insertion.markup)
        val readable = ArticleLinks.read(contents)

        assertEquals(source, readable.text)
        assertEquals(listOf(ArticleLinks.Link(5, 18, "harbor-id")), readable.links)
    }

    @Test
    fun canRelinkAnExistingLabelWithoutNestingMarkup() {
        val source = """See <a href="article:old-id">Harbor</a>."""
        val caret = source.indexOf("Harbor") + 2
        val insertion = ArticleLinks.replaceSelection(source, caret, caret, "new-id", "Other title")
        val contents = source.replaceRange(insertion.start, insertion.end, insertion.markup)

        assertEquals("""See <a href="article:new-id">Harbor</a>.""", contents)
    }

    @Test
    fun leavesExternalAnchorsAsPlainTextAndUsesTitleForAnEmptySelection() {
        val literal = """<a href="https://example.test">Example</a> """
        val insertion = ArticleLinks.replaceSelection(literal, literal.length, literal.length, "article-id", "A < B")
        val readable = ArticleLinks.read(literal + insertion.markup)

        assertEquals(literal + "A < B", readable.text)
        assertEquals(listOf(ArticleLinks.Link(literal.length, literal.length + 5, "article-id")), readable.links)
    }
}
