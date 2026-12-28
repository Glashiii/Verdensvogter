package ru.glashiii.Verdensvogter.maps

import android.app.Dialog
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withStarted
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.DialogArticleEditorBinding
import java.util.UUID

internal class ArticleEditorDialog : DialogFragment() {
    private var folderId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folderId = (savedInstanceState ?: requireArguments()).getString(FOLDER_ID)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(FOLDER_ID, folderId)
    }

    class Submission : ViewModel() {
        var pending: Deferred<Boolean>? = null
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val args = requireArguments()
        val id = checkNotNull(args.getString(ARTICLE_ID))
        val title = args.getString(TITLE)
        val form = DialogArticleEditorBinding.inflate(layoutInflater)
        form.articleTitleInput.setText(title)
        form.articleBodyInput.setText(args.getString(BODY))
        val maps = ViewModelProvider(requireActivity())[MapsViewModel::class.java]
        form.articleInsertLink.setOnClickListener {
            form.articleBodyInput.insertArticleLink(maps.state.value.articles.filterNot { it.id == id })
        }
        val submission = ViewModelProvider(this)[Submission::class.java]
        fun updateFolder(state: MapsState) {
            val folders = state.groups.filter { it.mapId == null }
            val folder = folders.find { it.id == folderId }
            form.articleFolder.text = folder?.let { getString(R.string.folder_assigned, it.title) }
                ?: getString(R.string.folder_choose)
            form.articleFolder.isVisible = folders.isNotEmpty()
            form.articleInsertLink.isVisible = state.articles.any { it.id != id }
            form.articleFolder.isEnabled = !state.busy && submission.pending == null && folders.isNotEmpty()
        }
        form.articleFolder.setOnClickListener {
            chooseContentGroup(requireContext(), maps.state.value.groups.filter { it.mapId == null }, folderId, true) {
                folderId = it
                updateFolder(maps.state.value)
            }
        }
        updateFolder(maps.state.value)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { maps.state.collect(::updateFolder) }
        }
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (title == null) R.string.glossary_add_article else R.string.glossary_edit_article)
            .setView(form.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.marker_save, null)
            .create()
        dialog.setOnShowListener {
            dialog.fitEditorWindow(canCancel = { isCancelable })
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)

            fun setEditing(enabled: Boolean) {
                isCancelable = enabled
                save.isEnabled = enabled
                cancel.isEnabled = enabled
                form.articleTitleLayout.isEnabled = enabled
                form.articleBodyInput.isEnabled = enabled
                form.articleInsertLink.isEnabled = enabled
                updateFolder(maps.state.value)
            }

            fun watch(pending: Deferred<Boolean>) {
                setEditing(false)
                form.articleSaveError.isVisible = false
                lifecycleScope.launch {
                    val saved = pending.await()
                    lifecycle.withStarted {
                        submission.pending = null
                        if (saved) {
                            parentFragmentManager.setFragmentResult(
                                RESULT, Bundle().apply { putString(ARTICLE_ID, id) },
                            )
                            dismiss()
                        } else {
                            setEditing(true)
                            form.articleSaveError.isVisible = true
                        }
                    }
                }
            }

            submission.pending?.let(::watch)
            save.setOnClickListener {
                val enteredTitle = form.articleTitleInput.text.toString().trim()
                if (enteredTitle.isBlank()) {
                    form.articleTitleLayout.error = getString(R.string.glossary_title_required)
                    form.articleTitleInput.requestFocus()
                    return@setOnClickListener
                }
                form.articleTitleLayout.error = null
                val pending = maps.saveArticle(id, enteredTitle, form.articleBodyInput.text.toString(), folderId)
                submission.pending = pending
                watch(pending)
            }
        }
        return dialog
    }

    companion object {
        const val RESULT = "article_saved"
        const val ARTICLE_ID = "article_id"
        private const val TITLE = "title"
        private const val BODY = "body"
        private const val FOLDER_ID = "folder_id"

        fun newInstance(article: GlossaryArticle?): ArticleEditorDialog = ArticleEditorDialog().apply {
            arguments = Bundle().apply {
                putString(ARTICLE_ID, article?.id ?: UUID.randomUUID().toString())
                putString(TITLE, article?.title)
                putString(BODY, article?.body)
                putString(FOLDER_ID, article?.folderId)
            }
        }
    }
}
