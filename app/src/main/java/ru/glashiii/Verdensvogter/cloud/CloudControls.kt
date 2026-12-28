package ru.glashiii.Verdensvogter.cloud

import android.text.InputFilter
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.TooltipCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.ActivityMarkdownBinding
import ru.glashiii.Verdensvogter.databinding.CloudHeaderBinding
import ru.glashiii.Verdensvogter.databinding.DialogRenameMapBinding
import ru.glashiii.Verdensvogter.databinding.ItemWorldBinding
import ru.glashiii.Verdensvogter.maps.CloudAction
import ru.glashiii.Verdensvogter.maps.CloudLibrary
import ru.glashiii.Verdensvogter.maps.CloudNotice
import ru.glashiii.Verdensvogter.maps.MapsState
import ru.glashiii.Verdensvogter.maps.MapsViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class CloudControls(
    private val host: AppCompatActivity,
    private val binding: ActivityMarkdownBinding,
    private val viewModel: MapsViewModel,
    private val onRestore: () -> Unit,
) {
    private var dialog: AlertDialog? = null

    private val screen = binding.cloud
    private val header = CloudHeaderBinding.inflate(host.layoutInflater, screen.worldList, false)
    private val worlds = WorldsAdapter()
    private var requested = false
    private val dateFormat = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.forLanguageTag("ru"))

    init {
        screen.worldList.addHeaderView(header.root, null, false)
        screen.worldList.adapter = worlds
        screen.worldList.setOnItemClickListener { list, _, position, _ ->
            val world = list.getItemAtPosition(position) as? CloudWorld ?: return@setOnItemClickListener
            val library = worlds.library ?: return@setOnItemClickListener
            viewModel.selectCloudWorld(library, world)
        }
        header.cloudSave.setOnClickListener { viewModel.cloudAction(CloudAction.SAVE) }
        header.cloudCopy.setOnClickListener { viewModel.nameNewCloudWorld() }
        TooltipCompat.setTooltipText(header.refresh, header.refresh.contentDescription)
        header.refresh.setOnClickListener { viewModel.cloudAction(CloudAction.BROWSE) }
        screen.signIn.setOnClickListener { openAccount() }
        screen.register.setOnClickListener { openAccount(register = true) }
        binding.accountButton.setOnClickListener { openAccount() }
    }

    fun render(state: MapsState) {
        val account = viewModel.cloudAccount.value
        val available = !state.busy && account.loaded
        val signedIn = account.email != null
        binding.accountButton.isEnabled = available
        binding.cloudRestore.isVisible = account.configured
        binding.cloudRestore.isEnabled = available
        screen.guest.isVisible = !signedIn
        screen.guestMessage.setText(if (account.configured) R.string.cloud_description else R.string.cloud_unavailable)
        screen.signIn.isVisible = account.configured
        screen.register.isVisible = account.configured
        screen.signIn.isEnabled = available
        screen.register.isEnabled = available
        screen.worldList.isVisible = signedIn
        screen.worldList.isEnabled = available
        val library = state.library.takeIf { signedIn }
        worlds.submit(library)
        header.email.text = account.email
        header.backupDescription.text = host.getString(R.string.cloud_local, state.world?.title ?: host.getString(R.string.world_default))
        header.refresh.isEnabled = available
        header.cloudSave.isEnabled = available && state.ready
        header.cloudCopy.isEnabled = available && state.ready
        val current = library?.worlds?.find { it.id == library.currentId }
        header.cloudSave.text = current?.let { host.getString(R.string.cloud_save_to, it.title) }
            ?: host.getString(R.string.cloud_save)
        header.cloudCopy.isVisible = library == null || current != null
        header.libraryStatus.isVisible = !state.busy && library?.worlds.isNullOrEmpty()
        header.libraryStatus.setText(if (library == null) R.string.cloud_list_retry else R.string.cloud_empty)
        if (!signedIn || !screen.root.isVisible) {
            requested = false
        } else if (available && !requested && viewModel.cloudNotice.value == null) {
            requested = true
            viewModel.cloudAction(CloudAction.BROWSE)
        }
    }

    private inner class WorldsAdapter : BaseAdapter() {
        var library: CloudLibrary? = null
            private set

        fun submit(value: CloudLibrary?) {
            if (value == library) return
            library = value
            notifyDataSetChanged()
        }

        override fun getCount() = library?.worlds?.size ?: 0
        override fun getItem(position: Int) = requireNotNull(library).worlds[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
            val row = recycled?.let(ItemWorldBinding::bind)
                ?: ItemWorldBinding.inflate(host.layoutInflater, parent, false)
            val world = getItem(position)
            row.title.text = world.title
            row.current.isVisible = world.id == library?.currentId
            row.updated.text = host.getString(R.string.cloud_world_updated, date(world.version))
            row.download.contentDescription = host.getString(R.string.cloud_choose, world.title)
            return row.root
        }
    }

    fun showNotice(notice: CloudNotice?) {
        when (notice) {
            is CloudNotice.Message -> {
                viewModel.dismissCloudNotice(notice)
                if (notice.text == R.string.cloud_restored || notice.text == R.string.cloud_opened) onRestore()
                val message = notice.version?.let {
                    host.getString(notice.text, it.revision, date(it))
                } ?: host.getString(notice.text)
                Snackbar.make(binding.mainContent, message, Snackbar.LENGTH_LONG)
                    .setAnchorView(binding.navigation).show()
                render(viewModel.state.value)
            }
            is CloudNotice.NewWorld -> showNewWorld(notice)
            is CloudNotice.ConfirmRestore -> {
                if (dialog?.isShowing == true) return
                val world = notice.world
                dialog = MaterialAlertDialogBuilder(host)
                    .setTitle(R.string.cloud_confirm_title)
                    .setMessage(host.getString(R.string.cloud_confirm_message, world.title, date(world.version), notice.localTitle))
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

    private fun showNewWorld(notice: CloudNotice.NewWorld) {
        if (dialog?.isShowing == true) return
        val form = DialogRenameMapBinding.inflate(host.layoutInflater)
        form.mapNameLayout.hint = host.getString(R.string.cloud_world_name)
        form.mapName.filters = arrayOf(InputFilter.LengthFilter(80))
        form.mapName.setText(notice.suggestedTitle)
        form.mapName.selectAll()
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

    private fun openAccount(register: Boolean = false) {
        val account = viewModel.cloudAccount.value
        when {
            !account.configured -> Snackbar.make(binding.mainContent, R.string.cloud_unavailable, Snackbar.LENGTH_LONG)
                .setAnchorView(binding.navigation).show()
            account.email == null -> {
                viewModel.resetAccountForm()
                AccountDialog.open(host.supportFragmentManager, register)
            }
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
        dateFormat.format(Date(version.savedAt))
}
