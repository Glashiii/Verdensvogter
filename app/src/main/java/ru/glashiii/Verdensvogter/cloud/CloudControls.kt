package ru.glashiii.Verdensvogter.cloud

import android.text.InputFilter
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.ActivityMarkdownBinding
import ru.glashiii.Verdensvogter.databinding.DialogRenameMapBinding
import ru.glashiii.Verdensvogter.maps.CloudAction
import ru.glashiii.Verdensvogter.maps.CloudNotice
import ru.glashiii.Verdensvogter.maps.MapsState
import ru.glashiii.Verdensvogter.maps.MapsViewModel
import java.text.DateFormat
import java.util.Date

internal class CloudControls(
    private val host: AppCompatActivity,
    private val binding: ActivityMarkdownBinding,
    private val viewModel: MapsViewModel,
    private val onRestore: () -> Unit,
) {
    private var dialog: AlertDialog? = null

    init {
        binding.cloudSave.setOnClickListener { start(CloudAction.SAVE) }
        binding.cloudRestore.setOnClickListener { start(CloudAction.BROWSE) }
        binding.projectDrawer.drawerCloudWorlds.setOnClickListener {
            binding.drawerLayout.closeDrawer(GravityCompat.START)
            start(CloudAction.BROWSE)
        }
        binding.projectDrawer.drawerCloud.setOnClickListener {
            binding.drawerLayout.closeDrawer(GravityCompat.START)
            start(null)
        }
    }

    fun render(state: MapsState) {
        val available = !state.busy && viewModel.cloudAccount.value.loaded
        binding.cloudSave.isEnabled = state.ready && available
        binding.cloudRestore.isEnabled = state.ready && available
        binding.projectDrawer.drawerCloudWorlds.isEnabled = available
        binding.projectDrawer.drawerCloud.isEnabled = available
    }

    fun showNotice(notice: CloudNotice?) {
        when (notice) {
            is CloudNotice.Message -> {
                viewModel.dismissCloudNotice(notice)
                if (notice.text == R.string.cloud_restored) onRestore()
                val message = notice.version?.let {
                    host.getString(notice.text, it.revision, date(it))
                } ?: host.getString(notice.text)
                Snackbar.make(binding.mainContent, message, Snackbar.LENGTH_LONG).show()
            }
            is CloudNotice.Library -> showLibrary(notice)
            is CloudNotice.NewWorld -> showNewWorld(notice)
            is CloudNotice.ConfirmRestore -> {
                if (dialog?.isShowing == true) return
                val world = notice.world
                dialog = MaterialAlertDialogBuilder(host)
                    .setTitle(R.string.cloud_confirm_title)
                    .setMessage(host.getString(R.string.cloud_confirm_message, world.title, date(world.version)))
                    .setNegativeButton(R.string.action_cancel) { _, _ -> viewModel.dismissCloudNotice(notice) }
                    .setOnCancelListener { viewModel.dismissCloudNotice(notice) }
                    .setPositiveButton(R.string.cloud_confirm_action) { window, _ ->
                        window.dismiss()
                        viewModel.dismissCloudNotice(notice)
                        viewModel.confirmCloudRestore(notice)
                    }
                    .show()
            }
            null -> Unit
        }
    }

    private fun showLibrary(notice: CloudNotice.Library) {
        if (dialog?.isShowing == true) return
        val builder = MaterialAlertDialogBuilder(host)
            .setTitle(R.string.cloud_worlds)
            .setNegativeButton(R.string.marker_close) { _, _ -> viewModel.dismissCloudNotice(notice) }
            .setOnCancelListener { viewModel.dismissCloudNotice(notice) }
        if (viewModel.state.value.ready) {
            builder.setNeutralButton(R.string.cloud_new_world) { window, _ ->
                window.dismiss()
                viewModel.dismissCloudNotice(notice)
                viewModel.nameNewCloudWorld()
            }
        }
        if (notice.worlds.isEmpty()) {
            builder.setMessage(R.string.cloud_empty)
        } else {
            val adapter = object : ArrayAdapter<CloudWorld>(host, android.R.layout.simple_list_item_2, notice.worlds) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val view = convertView ?: host.layoutInflater.inflate(android.R.layout.simple_list_item_2, parent, false)
                    val world = requireNotNull(getItem(position))
                    view.findViewById<TextView>(android.R.id.text1).text = world.title
                    view.findViewById<TextView>(android.R.id.text2).text =
                        host.getString(R.string.cloud_world_updated, date(world.version))
                    return view
                }
            }
            builder.setAdapter(adapter) { window, position ->
                window.dismiss()
                viewModel.dismissCloudNotice(notice)
                viewModel.selectCloudWorld(notice, notice.worlds[position])
            }
        }
        dialog = builder.show()
    }

    private fun showNewWorld(notice: CloudNotice.NewWorld) {
        if (dialog?.isShowing == true) return
        val form = DialogRenameMapBinding.inflate(host.layoutInflater)
        form.mapNameLayout.hint = host.getString(R.string.cloud_world_name)
        form.mapName.filters = arrayOf(InputFilter.LengthFilter(80))
        form.mapName.setText(notice.suggestedTitle)
        val window = MaterialAlertDialogBuilder(host)
            .setTitle(R.string.cloud_new_world)
            .setView(form.root)
            .setNegativeButton(R.string.action_cancel) { _, _ -> viewModel.dismissCloudNotice(notice) }
            .setOnCancelListener { viewModel.dismissCloudNotice(notice) }
            .setPositiveButton(R.string.marker_save, null)
            .show()
        dialog = window
        window.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val title = form.mapName.text?.toString()?.trim().orEmpty()
            if (title.isBlank()) {
                form.mapNameLayout.error = host.getString(R.string.cloud_field_required)
                form.mapName.requestFocus()
            } else {
                window.dismiss()
                viewModel.dismissCloudNotice(notice)
                viewModel.createCloudWorld(notice, title)
            }
        }
    }

    fun dismiss() {
        dialog?.dismiss()
    }

    private fun start(action: CloudAction?) {
        val account = viewModel.cloudAccount.value
        when {
            !account.configured -> Snackbar.make(binding.mainContent, R.string.cloud_unavailable, Snackbar.LENGTH_LONG).show()
            account.email == null -> {
                viewModel.resetAccountForm()
                AccountDialog.open(host.supportFragmentManager, action)
            }
            action != null -> viewModel.cloudAction(action)
            else -> {
                dialog = MaterialAlertDialogBuilder(host)
                    .setTitle(R.string.cloud_account)
                    .setMessage(account.email)
                    .setNegativeButton(R.string.action_cancel, null)
                    .setPositiveButton(R.string.cloud_logout) { _, _ -> viewModel.cloudSignOut() }
                    .show()
            }
        }
    }

    private fun date(version: CloudVersion): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(version.savedAt))
}
