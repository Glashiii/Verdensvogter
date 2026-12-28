package ru.glashiii.Verdensvogter.maps

import android.text.SpannableString
import android.text.Spanned
import android.text.method.ArrowKeyMovementMethod
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.widget.EditText
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import ru.glashiii.Verdensvogter.R

internal object ArticleLinks {
    private val anchor = Regex("""<a\s+href=(["'])article:([\w-]+)\1\s*>([^<]*)</a>""")
    private val entities = mapOf("&" to "&amp;", "<" to "&lt;", ">" to "&gt;", "\"" to "&quot;", "'" to "&#39;")
    private val decoded = entities.entries.associate { (character, entity) -> entity to character }
    private val encodedEntity = Regex("&(?:amp|lt|gt|quot|#39);")

    data class Link(val start: Int, val end: Int, val articleId: String)
    data class Readable(val text: String, val links: List<Link>)
    data class Replacement(val start: Int, val end: Int, val markup: String)

    fun read(source: String): Readable {
        val text = StringBuilder()
        val links = mutableListOf<Link>()
        var offset = 0
        for (match in anchor.findAll(source)) {
            text.append(source, offset, match.range.first)
            val start = text.length
            text.append(encodedEntity.replace(match.groupValues[3]) { decoded.getValue(it.value) })
            if (text.length > start) links += Link(start, text.length, match.groupValues[2])
            offset = match.range.last + 1
        }
        text.append(source, offset, source.length)
        return Readable(text.toString(), links)
    }

    fun remap(source: String, ids: Map<String, String>): String = anchor.replace(source) { match ->
        val id = match.groups[2]!!
        val offset = id.range.first - match.range.first
        ids[id.value]?.let { match.value.replaceRange(offset, offset + id.value.length, it) } ?: match.value
    }

    fun replaceSelection(
        source: String, selectionStart: Int, selectionEnd: Int, articleId: String, title: String,
    ): Replacement {
        var start = minOf(selectionStart, selectionEnd).coerceIn(0, source.length)
        var end = maxOf(selectionStart, selectionEnd).coerceIn(0, source.length)
        for (match in anchor.findAll(source)) {
            val after = match.range.last + 1
            if (start < after && end > match.range.first) {
                start = minOf(start, match.range.first)
                end = maxOf(end, after)
            }
        }
        val label = read(source.substring(start, end)).text.ifBlank { title }
        val escaped = buildString {
            for (character in label) append(entities[character.toString()] ?: character)
        }
        return Replacement(start, end, "<a href=\"article:$articleId\">$escaped</a>")
    }
}

internal fun TextView.showArticleLinks(
    source: String,
    articles: List<GlossaryArticle>,
    onArticle: (String) -> Unit,
) {
    val readable = ArticleLinks.read(source)
    val links = readable.links.filter { link -> articles.any { it.id == link.articleId } }
    if (links.isEmpty()) {
        text = readable.text
        movementMethod = if (isTextSelectable) ArrowKeyMovementMethod.getInstance() else null
        return
    }
    val styled = SpannableString(readable.text)
    for (link in links) {
        styled.setSpan(object : ClickableSpan() {
            override fun onClick(widget: View) = onArticle(link.articleId)
        }, link.start, link.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    text = styled
    movementMethod = LinkMovementMethod.getInstance()
}

internal fun EditText.insertArticleLink(articles: List<GlossaryArticle>) {
    val editor = this
    val builder = MaterialAlertDialogBuilder(context).setTitle(R.string.marker_choose_article)
    if (articles.isEmpty()) {
        builder.setMessage(R.string.glossary_no_link_targets).setPositiveButton(R.string.action_got_it, null).show()
        return
    }
    val start = selectionStart.takeIf { it >= 0 } ?: length()
    val end = selectionEnd.takeIf { it >= 0 } ?: start
    builder.setItems(articles.map { it.title }.toTypedArray()) { _, index ->
        val article = articles[index]
        val insertion = ArticleLinks.replaceSelection(text.toString(), start, end, article.id, article.title)
        text.replace(insertion.start, insertion.end, insertion.markup)
        editor.setSelection(insertion.start + insertion.markup.length)
    }.setNegativeButton(R.string.action_cancel, null).show()
}
