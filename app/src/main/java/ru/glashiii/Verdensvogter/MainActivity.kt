package ru.glashiii.Verdensvogter

import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import ru.glashiii.Verdensvogter.cloud.CloudControls
import ru.glashiii.Verdensvogter.databinding.ActivityMarkdownBinding
import ru.glashiii.Verdensvogter.maps.GlossaryScreen
import ru.glashiii.Verdensvogter.maps.GroupDialogs
import ru.glashiii.Verdensvogter.maps.MapScreen
import ru.glashiii.Verdensvogter.maps.MapsViewModel
import ru.glashiii.Verdensvogter.maps.MarkerGroupsMenu

class MainActivity : AppCompatActivity() {
    private val mapsViewModel: MapsViewModel by viewModels()
    private lateinit var binding: ActivityMarkdownBinding
    private lateinit var mapScreen: MapScreen
    private lateinit var cloudControls: CloudControls
    private lateinit var glossaryScreen: GlossaryScreen
    private lateinit var markerGroupsMenu: MarkerGroupsMenu
    private val collapsedGroups = mutableSetOf<String>()

    private val articleBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (binding.drawerLayout.isDrawerVisible(GravityCompat.START)) {
                binding.drawerLayout.closeDrawer(GravityCompat.START)
            } else {
                glossaryScreen.goBackFromArticle()
            }
        }
    }

    private val selectMapImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(mapsViewModel::importMap)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityMarkdownBinding.inflate(layoutInflater)
        setContentView(binding.root)
        collapsedGroups.addAll(savedInstanceState?.getStringArrayList(COLLAPSED_GROUPS).orEmpty())
        val groupDialogs = GroupDialogs(this, mapsViewModel, collapsedGroups)
        markerGroupsMenu = MarkerGroupsMenu(
            layoutInflater, binding, mapsViewModel, collapsedGroups, groupDialogs, ::toggleGroup,
        )
        glossaryScreen = GlossaryScreen(
            this, binding.glossary, mapsViewModel, collapsedGroups, groupDialogs, savedInstanceState,
            onToggleGroup = ::toggleGroup,
            onShowReader = { showMaps(false) },
            onCloseReader = ::showRoot,
        )
        mapScreen = MapScreen(
            this, binding, mapsViewModel,
            onImportMap = { selectMapImage.launch(arrayOf("image/*")) },
            onOpenArticle = { glossaryScreen.openArticle(it, fromMap = true) },
        )
        cloudControls = CloudControls(this, binding, mapsViewModel) {
            collapsedGroups.clear()
            showRoot(true)
        }
        configureDrawer()
        onBackPressedDispatcher.addCallback(this, articleBack)
        showMaps(savedInstanceState?.getBoolean(SHOW_MAPS, true) ?: true)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    mapsViewModel.state.collect { state ->
                        mapScreen.render(state)
                        markerGroupsMenu.render(state)
                        glossaryScreen.render(state)
                        cloudControls.render(state)
                    }
                }
                launch { mapsViewModel.cloudNotice.collect(cloudControls::showNotice) }
                launch { mapsViewModel.cloudAccount.collect { cloudControls.render(mapsViewModel.state.value) } }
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
            binding.projectDrawer.root.updatePadding(
                top = systemBars.top + (8 * resources.displayMetrics.density).toInt(),
                bottom = systemBars.bottom,
            )
            insets
        }

        binding.listButton.setOnClickListener {
            binding.drawerLayout.openDrawer(GravityCompat.START)
        }
    }

    private fun configureDrawer() {
        val drawer = binding.projectDrawer
        binding.drawerLayout.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerSlide(drawerView: View, slideOffset: Float) = updateBackNavigation()
        })
        drawer.drawerMap.setOnClickListener {
            showRoot(true)
            binding.drawerLayout.closeDrawer(GravityCompat.START)
        }
        drawer.drawerKnowledge.setOnClickListener {
            showRoot(false)
            binding.drawerLayout.closeDrawer(GravityCompat.START)
        }
    }

    override fun onDestroy() {
        cloudControls.dismiss()
        markerGroupsMenu.dismiss()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(SHOW_MAPS, binding.mapContent.isVisible)
        outState.putStringArrayList(COLLAPSED_GROUPS, ArrayList(collapsedGroups))
        glossaryScreen.saveNavigation(outState)
    }

    private fun updateBackNavigation() {
        articleBack.isEnabled = binding.drawerLayout.isDrawerVisible(GravityCompat.START) ||
            (binding.glossary.root.isVisible && glossaryScreen.isReading)
    }

    private fun toggleGroup(id: String) {
        if (!collapsedGroups.remove(id)) collapsedGroups.add(id)
        val state = mapsViewModel.state.value
        markerGroupsMenu.render(state)
        glossaryScreen.render(state)
    }

    private fun showRoot(map: Boolean) {
        glossaryScreen.resetNavigation()
        showMaps(map)
    }

    private fun showMaps(show: Boolean) {
        binding.mapContent.isVisible = show
        binding.mapTitle.isVisible = show
        binding.glossaryTitle.isVisible = !show
        binding.glossary.root.isVisible = !show
        binding.projectDrawer.drawerMap.isChecked = show
        binding.projectDrawer.drawerKnowledge.isChecked = !show
        updateBackNavigation()
        val state = mapsViewModel.state.value
        markerGroupsMenu.render(state)
        glossaryScreen.render(state)
    }

    private companion object {
        const val SHOW_MAPS = "show_maps"
        const val COLLAPSED_GROUPS = "collapsed_groups"
    }
}
