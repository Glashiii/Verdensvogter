package ru.glashiii.Verdensvogter

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import ru.glashiii.Verdensvogter.databinding.ActivityMarkdownBinding
import ru.glashiii.Verdensvogter.maps.MapsState
import ru.glashiii.Verdensvogter.maps.MapsViewModel

class MainActivity : AppCompatActivity() {
    private val mapsViewModel: MapsViewModel by viewModels()
    private lateinit var binding: ActivityMarkdownBinding

    private val selectMapImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(mapsViewModel::importMap)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityMarkdownBinding.inflate(layoutInflater)
        setContentView(binding.root)
        showMaps(savedInstanceState?.getBoolean(SHOW_MAPS, true) ?: true)
        binding.loadMapButton.setOnClickListener {
            if (mapsViewModel.state.value.ready) {
                selectMapImage.launch(arrayOf("image/*"))
            } else {
                mapsViewModel.loadMaps()
            }
        }
        binding.mapListButton.setOnClickListener { showMapList() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                mapsViewModel.state.collect(::renderMaps)
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.mainContent.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                systemBars.bottom
            )
            insets
        }

        binding.modeToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                val preview = checkedId == binding.previewButton.id
                if (preview) {
                    binding.textNotEditable.text = binding.editText1.text.toString()
                }
                binding.textNotEditable.isVisible = preview
                binding.editText1.isVisible = !preview
            }
        }

        binding.listButton.setOnClickListener {
            binding.drawerLayout.openDrawer(GravityCompat.START)
        }

        binding.navigationView.setNavigationItemSelectedListener { menuItem ->
            when (menuItem.itemId) {
                R.id.nav_map -> showMaps(true)
                R.id.nav_knowledge -> showMaps(false)
                else -> return@setNavigationItemSelectedListener false
            }
            binding.drawerLayout.closeDrawer(GravityCompat.START)
            true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(SHOW_MAPS, binding.mapContent.isVisible)
    }

    private fun showMaps(show: Boolean) {
        binding.mapContent.isVisible = show
        binding.mapTitle.isVisible = show
        binding.articleTitle.isVisible = !show
        binding.knowledgeContent.isVisible = !show
    }

    private fun showMapList() {
        val state = mapsViewModel.state.value
        if (state.busy || state.maps.isEmpty()) return
        val selected = state.maps.indexOfFirst { it.id == state.selectedMapId }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.map_list)
            .setSingleChoiceItems(state.maps.map { it.title }.toTypedArray(), selected) { dialog, index ->
                dialog.dismiss()
                val mapId = state.maps[index].id
                if (mapId != state.selectedMapId || state.preview == null) {
                    mapsViewModel.selectMap(mapId)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun renderMaps(state: MapsState) {
        binding.mapTitle.text = state.selectedMap?.title ?: getString(R.string.item_map)
        binding.mapListButton.isEnabled = !state.busy && state.maps.isNotEmpty()
        binding.loadMapButton.isEnabled = !state.busy
        binding.loadMapButton.setText(if (state.ready) R.string.add_map else R.string.retry_maps)
        binding.mapProgress.isVisible = state.busy
        binding.mapImage.setImageBitmap(state.preview)
        binding.mapImage.isVisible = state.preview != null
        val status = when {
            state.busy -> null
            !state.ready -> R.string.map_storage_error
            state.maps.isEmpty() -> R.string.no_maps
            state.preview == null -> R.string.map_preview_error
            else -> null
        }
        binding.mapStatus.isVisible = status != null
        status?.let(binding.mapStatus::setText)
        state.error?.let { error ->
            if (error != status || !binding.mapContent.isVisible) {
                Snackbar.make(binding.mainContent, error, Snackbar.LENGTH_LONG).show()
            }
            mapsViewModel.dismissError()
        }
    }

    private companion object {
        const val SHOW_MAPS = "show_maps"
    }
}
