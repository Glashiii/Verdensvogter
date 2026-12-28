package ru.glashiii.Verdensvogter.cloud

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.ActivityMarkdownBinding
import ru.glashiii.Verdensvogter.databinding.DialogCloudLoginBinding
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
        binding.cloudRestore.setOnClickListener { start(CloudAction.RESTORE) }
        binding.projectDrawer.drawerCloud.setOnClickListener {
            binding.drawerLayout.closeDrawer(GravityCompat.START)
            if (viewModel.cloudSignedIn()) {
                dialog = MaterialAlertDialogBuilder(host)
                    .setTitle(R.string.cloud_account)
                    .setMessage(R.string.cloud_account_active)
                    .setNegativeButton(R.string.action_cancel, null)
                    .setPositiveButton(R.string.cloud_logout) { _, _ -> viewModel.cloudSignOut() }
                    .show()
            } else {
                login(null)
            }
        }
    }

    fun render(state: MapsState) {
        binding.cloudSave.isEnabled = state.ready && !state.busy
        binding.cloudRestore.isEnabled = state.ready && !state.busy
        binding.projectDrawer.drawerCloud.isEnabled = !state.busy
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
            is CloudNotice.ConfirmRestore -> {
                if (dialog?.isShowing == true) return
                dialog = MaterialAlertDialogBuilder(host)
                    .setTitle(R.string.cloud_confirm_title)
                    .setMessage(host.getString(R.string.cloud_confirm_message, notice.version.revision, date(notice.version)))
                    .setNegativeButton(R.string.action_cancel) { _, _ -> viewModel.dismissCloudNotice(notice) }
                    .setOnCancelListener { viewModel.dismissCloudNotice(notice) }
                    .setPositiveButton(R.string.cloud_confirm_action) { _, _ ->
                        viewModel.dismissCloudNotice(notice)
                        viewModel.confirmCloudRestore(notice)
                    }
                    .show()
            }
            null -> Unit
        }
    }

    fun dismiss() {
        dialog?.dismiss()
    }

    private fun start(action: CloudAction) {
        if (viewModel.cloudSignedIn()) viewModel.cloudAction(action) else login(action)
    }

    private fun login(action: CloudAction?) {
        val form = DialogCloudLoginBinding.inflate(host.layoutInflater)
        form.cloudAuthUrl.setText(R.string.cloud_auth_default)
        form.cloudBackupUrl.setText(R.string.cloud_backup_default)
        val login = MaterialAlertDialogBuilder(host)
            .setTitle(R.string.cloud_account)
            .setView(form.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.cloud_login, null)
            .show()
        dialog = login
        login.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val fields = listOf(form.cloudEmail, form.cloudPassword, form.cloudAuthUrl, form.cloudBackupUrl)
            val missing = fields.firstOrNull { it.text.isNullOrBlank() }
            if (missing != null) {
                missing.error = host.getString(R.string.cloud_field_required)
                missing.requestFocus()
            } else {
                viewModel.cloudLogin(
                    form.cloudAuthUrl.text.toString(), form.cloudBackupUrl.text.toString(),
                    form.cloudEmail.text.toString().trim(), form.cloudPassword.text.toString(), action,
                )
                login.dismiss()
            }
        }
    }

    private fun date(version: CloudVersion): String = DateFormat.getDateTimeInstance().format(Date(version.savedAt))
}
