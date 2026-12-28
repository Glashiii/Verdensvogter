package ru.glashiii.Verdensvogter.maps

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.ViewGlossaryBinding

internal class GlossaryScreen(
    private val host: AppCompatActivity,
    private val glossary: ViewGlossaryBinding,
    private val mapsViewModel: MapsViewModel,
    private val collapsedGroups: Set<String>,
    dialogs: GroupDialogs,
    savedInstanceState: Bundle?,
    onToggleGroup: (String) -> Unit,
    private val onShowReader: () -> Unit,
    private val onCloseReader: (Boolean) -> Unit,
) {
    private val searchCollapsed = mutableSetOf<String>()
    private val articleTree: ContentTreeAdapter
    private var openArticleId = savedInstanceState?.getString(OPEN_ARTICLE)
    private var articleOpenedFromMap = savedInstanceState?.getBoolean(ARTICLE_FROM_MAP) ?: false
    private val articleHistory = savedInstanceState?.getStringArrayList(ARTICLE_HISTORY).orEmpty().toMutableList()
    private var deletingArticleId = savedInstanceState?.getString(DELETING_ARTICLE)

    val isReading: Boolean get() = openArticleId != null

    init {
        glossary.articleList.clipToOutline = true
        glossary.articleScroll.clipToOutline = true
        ViewCompat.setAccessibilityHeading(glossary.articleHeading, true)
        articleTree = ContentTreeAdapter(
            onExpand = { id ->
                if (glossary.search.text.isNullOrBlank()) {
                    onToggleGroup(id)
                } else {
                    if (!searchCollapsed.remove(id)) searchCollapsed.add(id)
                    render(mapsViewModel.state.value)
                }
            },
            onManage = dialogs::showActions,
            onOpenArticle = { openArticle(it, fromMap = false) },
        )
        glossary.articleList.adapter = articleTree
        glossary.search.doAfterTextChanged {
            searchCollapsed.clear()
            render(mapsViewModel.state.value)
            glossary.articleList.setSelection(0)
        }
        glossary.addGlossaryFolder.setOnClickListener {
            dialogs.showName(R.string.folder_add) { title -> mapsViewModel.createGroup(null, null, title) }
        }
        glossary.addArticle.setOnClickListener {
            if (mapsViewModel.state.value.ready) {
                ArticleEditorDialog.newInstance(null).show(host.supportFragmentManager, ARTICLE_EDITOR_TAG)
            } else {
                mapsViewModel.loadMaps()
            }
        }
        glossary.editArticle.setOnClickListener {
            val article = mapsViewModel.state.value.articles.find { it.id == openArticleId }
            if (article != null) {
                ArticleEditorDialog.newInstance(article).show(host.supportFragmentManager, ARTICLE_EDITOR_TAG)
            }
        }
        glossary.deleteArticle.setOnClickListener {
            val state = mapsViewModel.state.value
            val article = state.articles.find { it.id == openArticleId }
            if (!state.busy && article != null) confirmDeletion(article)
        }
        glossary.backFromArticle.setOnClickListener { goBackFromArticle() }
        host.supportFragmentManager.setFragmentResultListener(ArticleEditorDialog.RESULT, host) { _, result ->
            val id = result.getString(ArticleEditorDialog.ARTICLE_ID)
            if (id != null) openArticle(id, fromMap = articleOpenedFromMap)
        }
    }

    fun closeSearch() {
        if (glossary.search.hasFocus()) {
            WindowCompat.getInsetsController(host.window, glossary.search).hide(WindowInsetsCompat.Type.ime())
            glossary.search.clearFocus()
        }
    }

    fun openArticle(id: String, fromMap: Boolean) {
        closeSearch()
        if (openArticleId != id) glossary.articleScroll.scrollTo(0, 0)
        openArticleId = id
        articleOpenedFromMap = fromMap
        onShowReader()
    }

    private fun followArticleLink(id: String) {
        val current = openArticleId ?: return
        if (id == current) return
        articleHistory.add(current)
        openArticle(id, articleOpenedFromMap)
    }

    fun goBackFromArticle() {
        val previous = articleHistory.removeLastOrNull()
        if (previous == null) onCloseReader(articleOpenedFromMap)
        else openArticle(previous, articleOpenedFromMap)
    }

    private fun confirmDeletion(article: GlossaryArticle) {
        MaterialAlertDialogBuilder(host)
            .setTitle(R.string.glossary_delete_article)
            .setMessage(host.getString(R.string.glossary_delete_confirm, article.title))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.marker_delete) { _, _ ->
                if (!mapsViewModel.state.value.busy) {
                    deletingArticleId = article.id
                    mapsViewModel.deleteArticle(article.id)
                }
            }
            .show()
    }

    fun render(state: MapsState) {
        val deletingId = deletingArticleId
        if (deletingId != null && state.ready && !state.busy) {
            deletingArticleId = null
            if (state.articles.none { it.id == deletingId }) {
                articleHistory.removeAll { it == deletingId }
                if (openArticleId == deletingId) {
                    goBackFromArticle()
                    return
                }
            }
        }
        val folders = state.groups.filter { it.mapId == null }
        val query = glossary.search.text.toString().trim()
        val rows = if (query.isEmpty()) {
            contentRows(folders, state.articles, collapsedGroups)
        } else {
            searchGlossary(folders, state.articles, query, searchCollapsed)
        }
        glossary.searchBox.isVisible = folders.isNotEmpty() || state.articles.isNotEmpty() || query.isNotEmpty()
        glossary.articleIntro.isVisible = state.ready && query.isEmpty()
        articleTree.submit(rows, !state.busy)
        val reading = isReading
        glossary.glossaryReader.isVisible = reading
        glossary.glossaryIndex.isVisible = !reading
        glossary.addArticle.isEnabled = !state.busy
        glossary.addGlossaryFolder.isEnabled = state.ready && !state.busy
        glossary.addArticle.setText(if (state.ready) R.string.glossary_add_article else R.string.retry_maps)
        glossary.articleList.isVisible = rows.isNotEmpty()
        glossary.articleListEmpty.isVisible = rows.isEmpty()
        if (reading) {
            val article = state.articles.find { it.id == openArticleId }
            glossary.articleHeading.text = article?.title.orEmpty()
            val body = when {
                article != null -> article.body.ifBlank { host.getString(R.string.glossary_empty_body) }
                !state.ready && state.busy -> host.getString(R.string.glossary_loading)
                else -> host.getString(R.string.glossary_article_unavailable)
            }
            glossary.articleBody.showArticleLinks(body, state.articles, ::followArticleLink)
            glossary.editArticle.isEnabled = article != null && !state.busy
            glossary.deleteArticle.isVisible = article != null
            glossary.deleteArticle.isEnabled = !state.busy
            glossary.backFromArticle.setText(
                when {
                    articleHistory.isNotEmpty() -> R.string.glossary_back_to_article
                    articleOpenedFromMap -> R.string.glossary_back_to_map
                    else -> R.string.glossary_back_to_list
                },
            )
        } else {
            glossary.articleListStatus.setText(when {
                state.ready && query.isNotEmpty() -> R.string.glossary_no_results
                state.ready -> R.string.glossary_empty
                state.busy -> R.string.glossary_loading
                else -> R.string.map_storage_error
            })
        }
    }

    fun resetNavigation() {
        openArticleId = null
        articleOpenedFromMap = false
        articleHistory.clear()
    }

    fun saveNavigation(outState: Bundle) {
        outState.putString(OPEN_ARTICLE, openArticleId)
        outState.putBoolean(ARTICLE_FROM_MAP, articleOpenedFromMap)
        outState.putStringArrayList(ARTICLE_HISTORY, ArrayList(articleHistory))
        outState.putString(DELETING_ARTICLE, deletingArticleId)
    }

    private companion object {
        const val OPEN_ARTICLE = "open_article"
        const val ARTICLE_FROM_MAP = "article_from_map"
        const val ARTICLE_HISTORY = "article_history"
        const val DELETING_ARTICLE = "deleting_article"
        const val ARTICLE_EDITOR_TAG = "article_editor"
    }
}
