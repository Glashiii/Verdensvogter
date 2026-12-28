package ru.glashiii.Verdensvogter.maps

import android.text.InputFilter
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.TooltipCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.DialogRenameMapBinding
import ru.glashiii.Verdensvogter.databinding.ItemLocalWorldBinding
import ru.glashiii.Verdensvogter.databinding.ViewLocalWorldsBinding

internal class WorldsScreen(
    private val host: AppCompatActivity,
    private val binding: ViewLocalWorldsBinding,
    private val viewModel: MapsViewModel,
    private val onOpenCurrent: () -> Unit,
) {
    private val adapter = WorldsAdapter()
    private var dialog: AlertDialog? = null

    init {
        binding.localWorldList.adapter = adapter
        binding.addWorld.setOnClickListener { showNameDialog(null) }
    }

    fun render(state: MapsState) {
        val enabled = state.ready && !state.busy
        binding.addWorld.isEnabled = enabled
        adapter.submit(state.worlds, state.worldId, enabled)
    }

    fun dismiss() {
        dialog?.dismiss()
    }

    private fun title(world: WorldEntity): String = world.title ?: host.getString(R.string.world_default)

    private fun showNameDialog(world: WorldEntity?) {
        val form = DialogRenameMapBinding.inflate(host.layoutInflater)
        form.mapNameLayout.setHint(host.getString(R.string.cloud_world_name))
        form.mapName.filters = arrayOf(InputFilter.LengthFilter(80))
        if (world != null) form.mapName.setText(title(world))
        form.mapName.selectAll()
        val window = MaterialAlertDialogBuilder(host)
            .setTitle(if (world == null) R.string.world_add else R.string.world_rename)
            .setView(form.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(if (world == null) R.string.world_add else R.string.marker_save, null)
            .create()
        window.setOnShowListener { window.fitEditorWindow() }
        window.show()
        dialog = window
        window.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = form.mapName.text.toString().trim()
            if (name.isBlank()) {
                form.mapNameLayout.error = host.getString(R.string.cloud_field_required)
                form.mapName.requestFocus()
                return@setOnClickListener
            }
            if (world == null) viewModel.createWorld(name) else viewModel.renameWorld(world.id, name)
            window.dismiss()
        }
    }

    private inner class WorldsAdapter : BaseAdapter() {
        private var worlds = emptyList<WorldEntity>()
        private var activeId = WORLD_ID
        private var enabled = false

        fun submit(worlds: List<WorldEntity>, activeId: String, enabled: Boolean) {
            if (worlds == this.worlds && activeId == this.activeId && enabled == this.enabled) return
            this.worlds = worlds
            this.activeId = activeId
            this.enabled = enabled
            notifyDataSetChanged()
        }

        override fun getCount() = worlds.size
        override fun getItem(position: Int) = worlds[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
            val row = recycled?.let(ItemLocalWorldBinding::bind)
                ?: ItemLocalWorldBinding.inflate(host.layoutInflater, parent, false)
            val world = getItem(position)
            val open = world.id == activeId
            val name = title(world)
            row.openWorld.text = if (open) host.getString(R.string.world_opened, name) else name
            row.openWorld.isEnabled = enabled
            row.renameWorld.isEnabled = enabled
            TooltipCompat.setTooltipText(row.renameWorld, row.renameWorld.contentDescription)
            row.openWorld.setOnClickListener {
                if (open) onOpenCurrent() else viewModel.openWorld(world.id)
            }
            row.renameWorld.setOnClickListener { showNameDialog(world) }
            return row.root
        }
    }
}
