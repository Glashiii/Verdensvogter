package ru.glashiii.Verdensvogter

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.TooltipCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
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
import ru.glashiii.Verdensvogter.maps.MapsState
import ru.glashiii.Verdensvogter.maps.WorldsScreen
import ru.glashiii.Verdensvogter.maps.MarkerGroupsMenu

class MainActivity : AppCompatActivity() {
    private val mapsViewModel: MapsViewModel by viewModels()
    private lateinit var binding: ActivityMarkdownBinding
    private lateinit var mapScreen: MapScreen
    private lateinit var cloudControls: CloudControls
    private lateinit var glossaryScreen: GlossaryScreen
    private lateinit var markerGroupsMenu: MarkerGroupsMenu
    private lateinit var worldsScreen: WorldsScreen
    private var renderedWorldId: String? = null
    private val collapsedGroups = mutableSetOf<String>()

    private val sectionBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (binding.glossary.root.isVisible && glossaryScreen.isReading) {
                glossaryScreen.goBackFromArticle()
            } else {
                showRoot(true)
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
            onShowReader = { showSection(R.id.drawerKnowledge) },
            onCloseReader = ::showRoot,
        )
        mapScreen = MapScreen(
            this, binding, mapsViewModel,
            onImportMap = { selectMapImage.launch(arrayOf("image/*")) },
            onOpenArticle = { glossaryScreen.openArticle(it, fromMap = true) },
        )
        worldsScreen = WorldsScreen(this, binding.worlds, mapsViewModel) { showRoot(true) }
        cloudControls = CloudControls(this, binding, mapsViewModel) { showRoot(true) }
        binding.currentWorld.setOnClickListener {
            glossaryScreen.resetNavigation()
            showSection(R.id.drawerLocalWorlds)
        }
        with(binding) {
            listOf(
                importMap, accountButton, mapGroupsButton, zoomInButton, zoomOutButton,
                resetZoomButton, addMarkerButton, expandMap, collapseMap,
            ).forEach { TooltipCompat.setTooltipText(it, it.contentDescription) }
        }
        binding.navigation.setOnItemSelectedListener { item ->
            glossaryScreen.resetNavigation()
            showSection(item.itemId)
            true
        }
        binding.cloudRestore.setOnClickListener { showSection(R.id.drawerCloudWorlds) }
        onBackPressedDispatcher.addCallback(this, sectionBack)
        showSection(savedInstanceState?.getInt(SECTION, R.id.drawerMap) ?: R.id.drawerMap)
        if (savedInstanceState?.getBoolean(EXPANDED) == true) mapScreen.setExpanded(true)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    mapsViewModel.state.collect { state ->
                        if (state.ready && renderedWorldId != state.worldId) {
                            if (renderedWorldId != null) {
                                collapsedGroups.clear()
                                binding.glossary.search.text?.clear()
                                mapScreen.cancelPlacement()
                                showRoot(true)
                            }
                            renderedWorldId = state.worldId
                        }
                        renderHeader(state)
                        worldsScreen.render(state)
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
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime(),
            )
            binding.root.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            val keyboard = insets.isVisible(WindowInsetsCompat.Type.ime())
            binding.navigation.isVisible = !mapScreen.expanded && !keyboard
            binding.glossary.createActions.isVisible = !keyboard
            WindowInsetsCompat.CONSUMED
        }
    }

    override fun onDestroy() {
        worldsScreen.dismiss()
        cloudControls.dismiss()
        markerGroupsMenu.dismiss()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(EXPANDED, mapScreen.expanded)
        outState.putInt(SECTION, binding.navigation.selectedItemId)
        outState.putStringArrayList(COLLAPSED_GROUPS, ArrayList(collapsedGroups))
        glossaryScreen.saveNavigation(outState)
    }

    private fun toggleGroup(id: String) {
        if (!collapsedGroups.remove(id)) collapsedGroups.add(id)
        val state = mapsViewModel.state.value
        markerGroupsMenu.render(state)
        glossaryScreen.render(state)
    }

    private fun showRoot(map: Boolean) {
        glossaryScreen.resetNavigation()
        showSection(if (map) R.id.drawerMap else R.id.drawerKnowledge)
    }

    private fun renderHeader(state: MapsState) {
        val switcher = binding.mapContent.isVisible && state.maps.isNotEmpty()
        binding.currentWorld.isVisible = state.ready && !mapScreen.expanded &&
            (binding.mapContent.isVisible || binding.glossary.root.isVisible)
        val worldTitle = state.world?.title ?: getString(R.string.world_default)
        binding.currentWorld.text = worldTitle
        binding.currentWorld.contentDescription = getString(R.string.world_switch, worldTitle)
        binding.currentWorld.isEnabled = !state.busy
        binding.compass.isVisible = !switcher
        binding.expandMap.isVisible = switcher
        binding.mapListButton.isVisible = switcher
        binding.importMap.isVisible = switcher
        binding.screenTitle.isVisible = !switcher
        binding.accountButton.isVisible = !switcher
    }

    private fun showSection(section: Int) {
        if (binding.glossary.root.isVisible && section != R.id.drawerKnowledge) {
            glossaryScreen.closeSearch()
        }
        binding.navigation.menu.findItem(section).isChecked = true
        binding.mapContent.isVisible = section == R.id.drawerMap
        binding.glossary.root.isVisible = section == R.id.drawerKnowledge
        binding.worlds.root.isVisible = section == R.id.drawerLocalWorlds
        binding.cloud.root.isVisible = section == R.id.drawerCloudWorlds
        binding.screenTitle.setText(when (section) {
            R.id.drawerLocalWorlds -> R.string.local_worlds_title
            R.id.drawerKnowledge -> R.string.glossary_title
            R.id.drawerCloudWorlds -> R.string.cloud_tab
            else -> R.string.app_name
        })
        if (!binding.mapContent.isVisible) {
            mapScreen.cancelPlacement()
            if (mapScreen.expanded) mapScreen.setExpanded(false)
        }
        sectionBack.isEnabled = !binding.mapContent.isVisible
        val state = mapsViewModel.state.value
        renderHeader(state)
        cloudControls.render(state)
        markerGroupsMenu.render(state)
        glossaryScreen.render(state)
    }

    private companion object {
        const val EXPANDED = "map_expanded"
        const val SECTION = "section"
        const val COLLAPSED_GROUPS = "collapsed_groups"
    }
}
