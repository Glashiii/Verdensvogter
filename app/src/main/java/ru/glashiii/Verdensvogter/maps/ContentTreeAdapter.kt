package ru.glashiii.Verdensvogter.maps

import android.content.Context
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePaddingRelative
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.DialogContentGroupPickerBinding
import ru.glashiii.Verdensvogter.databinding.ItemContentTreeBinding

internal class ContentTreeAdapter(
    private val onExpand: (String) -> Unit,
    private val onManage: ((ContentGroup) -> Unit)? = null,
    private val onOpenArticle: (String) -> Unit = {},
    private val onVisibility: ((String, Boolean) -> Unit)? = null,
    private val onChooseGroup: ((String) -> Unit)? = null,
    private val chosenGroupId: String? = null,
) : BaseAdapter() {
    private var rows = emptyList<ContentRow>()
    private var editable = true

    fun submit(rows: List<ContentRow>, editable: Boolean) {
        if (this.rows == rows && this.editable == editable) return
        this.rows = rows
        this.editable = editable
        notifyDataSetChanged()
    }

    override fun getCount(): Int = rows.size
    override fun getItem(position: Int): ContentRow = rows[position]
    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
        val view = if (recycled == null) {
            ItemContentTreeBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        } else {
            ItemContentTreeBinding.bind(recycled)
        }
        val context = parent.context
        val row = getItem(position)
        val indent = ((row.depth.coerceAtMost(7) * 12 + 4) * context.resources.displayMetrics.density).toInt()
        view.root.updatePaddingRelative(start = indent)
        view.treeVisible.setOnCheckedChangeListener(null)
        when (row) {
            is ContentRow.Group -> {
                val group = row.group
                view.treeLabel.text = group.title
                view.treeLabel.setTypeface(null, Typeface.BOLD)
                view.treeLabel.setOnClickListener(when {
                    onChooseGroup != null -> View.OnClickListener { onChooseGroup.invoke(group.id) }
                    row.hasChildren -> View.OnClickListener { onExpand(group.id) }
                    else -> null
                })
                view.treeExpand.isInvisible = !row.hasChildren
                view.treeExpand.text = context.getString(
                    if (row.expanded) R.string.group_expanded_symbol else R.string.group_collapsed_symbol,
                )
                view.treeExpand.contentDescription = context.getString(
                    if (row.expanded) R.string.group_collapse else R.string.group_expand, group.title,
                )
                view.treeExpand.setOnClickListener { onExpand(group.id) }
                view.treeOptions.isVisible = onManage != null
                view.treeOptions.isEnabled = editable
                view.treeOptions.contentDescription = context.getString(R.string.group_options, group.title)
                view.treeOptions.setOnClickListener { onManage?.invoke(group) }
                view.treeVisible.isVisible = onVisibility != null
                view.treeVisible.isChecked = group.visible
                view.treeVisible.isEnabled = editable && row.ancestorsVisible
                view.treeVisible.contentDescription = context.getString(R.string.group_visibility, group.title)
                view.treeVisible.setOnCheckedChangeListener { _, visible -> onVisibility?.invoke(group.id, visible) }
                view.treeChoice.isVisible = onChooseGroup != null
                view.treeChoice.isChecked = group.id == chosenGroupId
                view.treeChoice.contentDescription = context.getString(R.string.group_pick_entry, group.title)
                view.treeChoice.setOnClickListener { onChooseGroup?.invoke(group.id) }
            }
            is ContentRow.Article -> {
                view.treeLabel.text = row.article.title
                view.treeLabel.setTypeface(null, Typeface.NORMAL)
                view.treeLabel.setOnClickListener { onOpenArticle(row.article.id) }
                view.treeExpand.isInvisible = true
                view.treeVisible.isVisible = false
                view.treeOptions.isVisible = false
                view.treeChoice.isVisible = false
            }
        }
        return view.root
    }
}

internal fun chooseContentGroup(
    context: Context,
    groups: List<ContentGroup>,
    selectedId: String?,
    glossary: Boolean,
    onSelect: (String?) -> Unit,
) {
    val builder = MaterialAlertDialogBuilder(context)
    val form = DialogContentGroupPickerBinding.inflate(LayoutInflater.from(builder.context))
    val collapsed = groups.mapNotNullTo(mutableSetOf()) { it.parentId }
    val byId = groups.associateBy { it.id }
    var parent = byId[selectedId]?.parentId
    while (parent != null && collapsed.remove(parent)) parent = byId[parent]?.parentId
    val searchCollapsed = mutableSetOf<String>()
    val dialog = builder
        .setTitle(if (glossary) R.string.folder_choose else R.string.group_choose)
        .setView(form.root)
        .setNegativeButton(android.R.string.cancel, null)
        .create()
    fun pick(id: String?) {
        onSelect(id)
        dialog.dismiss()
    }

    fun activeCollapse(): MutableSet<String> =
        if (form.groupSearch.text.isNullOrBlank()) collapsed else searchCollapsed

    lateinit var adapter: ContentTreeAdapter
    fun render() {
        val matching = matchingGroupBranches(groups, form.groupSearch.text.toString())
        form.groupSearchEmpty.isVisible = matching.isEmpty()
        form.groupPickerTree.isVisible = matching.isNotEmpty()
        adapter.submit(contentRows(matching, collapsed = activeCollapse()), editable = true)
    }
    adapter = ContentTreeAdapter(
        onExpand = { id ->
            val active = activeCollapse()
            if (!active.remove(id)) active.add(id)
            render()
        },
        onChooseGroup = ::pick,
        chosenGroupId = selectedId,
    )
    form.groupPickerTree.adapter = adapter
    form.groupSearchLayout.hint = context.getString(if (glossary) R.string.folder_search else R.string.group_search)
    form.groupSearchEmpty.setText(if (glossary) R.string.folder_search_empty else R.string.group_search_empty)
    form.groupPickerRoot.setText(if (glossary) R.string.folder_root else R.string.group_none)
    form.groupPickerRoot.isChecked = selectedId == null
    form.groupPickerRoot.setOnClickListener { pick(null) }
    form.groupSearch.doAfterTextChanged {
        searchCollapsed.clear()
        render()
    }
    form.root.requestFocus()
    render()
    dialog.setOnShowListener {
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
    }
    dialog.show()
}
