package ru.glashiii.Verdensvogter.cloud

import android.app.Dialog
import android.os.Bundle
import android.util.Patterns
import android.view.inputmethod.EditorInfo
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch
import ru.glashiii.Verdensvogter.R
import ru.glashiii.Verdensvogter.databinding.DialogCloudLoginBinding
import ru.glashiii.Verdensvogter.maps.AccountFormState
import ru.glashiii.Verdensvogter.maps.MapsViewModel
import ru.glashiii.Verdensvogter.maps.fitEditorWindow

internal class AccountDialog : DialogFragment() {
    private val viewModel by lazy { ViewModelProvider(requireActivity())[MapsViewModel::class.java] }
    private var form: DialogCloudLoginBinding? = null
    private var registration = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registration = savedInstanceState?.getBoolean(REGISTRATION) ?: requireArguments().getBoolean(REGISTRATION)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.accountForm.collect(::render)
            }
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val binding = DialogCloudLoginBinding.inflate(layoutInflater)
        form = binding
        binding.cloudPassword.setOnEditorActionListener { _, action, _ ->
            if (!registration && action == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else false
        }
        binding.cloudConfirmation.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else false
        }
        binding.cloudAuthSwitch.setOnClickListener {
            registration = !registration
            binding.cloudConfirmation.text?.clear()
            fields(binding).forEach { it.error = null }
            viewModel.resetAccountForm()
            render(AccountFormState.Idle)
        }
        return MaterialAlertDialogBuilder(requireContext())
            .setView(binding.root)
            .setTitle(R.string.cloud_login_title)
            .setPositiveButton(R.string.cloud_login, null)
            .setNegativeButton(R.string.action_cancel, null)
            .create().apply { setOnShowListener { fitEditorWindow { isCancelable } } }
    }

    override fun onStart() {
        super.onStart()
        (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener { submit() }
        render(viewModel.accountForm.value)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(REGISTRATION, registration)
    }

    override fun onDestroyView() {
        form = null
        super.onDestroyView()
    }

    private fun render(state: AccountFormState) {
        val binding = form ?: return
        val window = dialog as? AlertDialog ?: return
        if (state == AccountFormState.Success) {
            dismiss()
            return
        }
        if (state is AccountFormState.Error && state.accountCreated) registration = false
        val busy = state == AccountFormState.Submitting
        isCancelable = !busy
        window.setTitle(if (registration) R.string.cloud_register_title else R.string.cloud_login_title)
        window.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
            setText(if (registration) R.string.cloud_register else R.string.cloud_login)
            isEnabled = !busy
        }
        window.getButton(AlertDialog.BUTTON_NEGATIVE)?.isEnabled = !busy
        binding.cloudNameField.isVisible = registration
        binding.cloudConfirmationField.isVisible = registration
        binding.cloudPasswordField.helperText = if (registration) getString(R.string.cloud_password_hint) else null
        binding.cloudPassword.imeOptions = if (registration) EditorInfo.IME_ACTION_NEXT else EditorInfo.IME_ACTION_DONE
        fields(binding).forEach { it.isEnabled = !busy }
        binding.cloudAuthSwitch.isEnabled = !busy
        binding.cloudAuthSwitch.setText(if (registration) R.string.cloud_login_switch else R.string.cloud_register)
        binding.cloudAuthProgress.isVisible = busy
        binding.cloudAuthFeedback.isVisible = state is AccountFormState.Error
        if (state is AccountFormState.Error) binding.cloudAuthFeedback.setText(state.text)
    }

    private fun submit() {
        val binding = form ?: return
        fields(binding).forEach { it.error = null }
        viewModel.resetAccountForm()
        val email = binding.cloudEmail.text.toString().trim()
        val password = binding.cloudPassword.text.toString()
        val name = binding.cloudName.text.toString().trim().takeIf { registration }
        val invalid = when {
            name?.isBlank() == true -> binding.cloudNameField to R.string.cloud_field_required
            email.length > 255 || !Patterns.EMAIL_ADDRESS.matcher(email).matches() ->
                binding.cloudEmailField to R.string.cloud_invalid_email
            password.isBlank() -> binding.cloudPasswordField to R.string.cloud_field_required
            registration && password.length !in 8..64 -> binding.cloudPasswordField to R.string.cloud_password_length
            registration && password.toByteArray(Charsets.UTF_8).size > 72 ->
                binding.cloudPasswordField to R.string.cloud_password_bytes
            registration && password != binding.cloudConfirmation.text.toString() ->
                binding.cloudConfirmationField to R.string.cloud_password_mismatch
            else -> null
        }
        if (invalid != null) {
            val (field, message) = invalid
            field.error = getString(message)
            field.editText?.requestFocus()
            return
        }
        viewModel.submitCloudAccount(email, password, name)
    }

    private fun fields(binding: DialogCloudLoginBinding): List<TextInputLayout> =
        listOf(binding.cloudNameField, binding.cloudEmailField, binding.cloudPasswordField, binding.cloudConfirmationField)

    companion object {
        private const val TAG = "cloud-account"
        private const val REGISTRATION = "registration"

        fun open(manager: FragmentManager, register: Boolean) {
            if (manager.isStateSaved || manager.findFragmentByTag(TAG) != null) return
            val dialog = AccountDialog()
            dialog.arguments = Bundle().apply { putBoolean(REGISTRATION, register) }
            dialog.showNow(manager, TAG)
        }
    }
}
