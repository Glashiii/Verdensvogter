package ru.glashiii.Verdensvogter.maps

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.DialogRenameMapBinding

internal class GroupDialogs(
    private val host: AppCompatActivity,
    private val mapsViewModel: MapsViewModel,
    private val collapsedGroups: MutableSet<String>,
) {
    fun showName(title: Int, initial: String = "", onSave: (String) -> Unit) {
        val form = DialogRenameMapBinding.inflate(host.layoutInflater)
        form.mapNameLayout.hint = host.getString(R.string.group_name)
        form.mapName.setText(initial)
        val dialog = MaterialAlertDialogBuilder(host)
            .setTitle(title)
            .setView(form.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.marker_save, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = form.mapName.text.toString().trim()
            if (name.isBlank()) {
                form.mapNameLayout.error = host.getString(R.string.group_name_required)
            } else {
                onSave(name)
                dialog.dismiss()
            }
        }
    }

    fun showActions(group: ContentGroup) {
        val childTitle = if (group.mapId == null) R.string.folder_add_child else R.string.group_add_child
        MaterialAlertDialogBuilder(host)
            .setTitle(group.title)
            .setItems(arrayOf(host.getString(childTitle), host.getString(R.string.group_rename), host.getString(R.string.marker_delete))) { _, index ->
                when (index) {
                    0 -> showName(childTitle) { name ->
                        collapsedGroups.remove(group.id)
                        mapsViewModel.createGroup(group.mapId, group.id, name)
                    }
                    1 -> showName(R.string.group_rename, group.title) { mapsViewModel.renameGroup(group.id, it) }
                    2 -> MaterialAlertDialogBuilder(host)
                        .setMessage(host.getString(R.string.group_delete_confirm, group.title))
                        .setNegativeButton(R.string.action_cancel, null)
                        .setPositiveButton(R.string.marker_delete) { _, _ ->
                            collapsedGroups.remove(group.id)
                            mapsViewModel.deleteGroup(group.id)
                        }
                        .show()
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }
}
