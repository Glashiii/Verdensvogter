package ru.glashiii.Verdensvogter

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import ru.glashiii.Verdensvogter.databinding.ActivityMarkdownBinding
import ru.glashiii.Verdensvogter.databinding.DialogLinkedMarkerBinding
import ru.glashiii.Verdensvogter.databinding.DialogRenameMapBinding
import ru.glashiii.Verdensvogter.databinding.ViewMarkerGroupsBinding
import ru.glashiii.Verdensvogter.maps.ArticleEditorDialog
import ru.glashiii.Verdensvogter.maps.ContentGroup
import ru.glashiii.Verdensvogter.maps.ContentTreeAdapter
import ru.glashiii.Verdensvogter.maps.MapEntity
import ru.glashiii.Verdensvogter.maps.MapMarker
import ru.glashiii.Verdensvogter.maps.MapPosition
import ru.glashiii.Verdensvogter.maps.MarkerEditorDialog
import ru.glashiii.Verdensvogter.maps.MapsState
import ru.glashiii.Verdensvogter.maps.MapsViewModel
import ru.glashiii.Verdensvogter.maps.contentRows
import ru.glashiii.Verdensvogter.maps.showArticleLinks
import ru.glashiii.Verdensvogter.maps.visibleMarkers
import java.util.UUID
import com.google.android.material.R as MaterialR

class MainActivity : AppCompatActivity() {
    private val mapsViewModel: MapsViewModel by viewModels()
    private lateinit var binding: ActivityMarkdownBinding
    private lateinit var articleTree: ContentTreeAdapter
    private lateinit var markerGroupTree: ContentTreeAdapter
    private lateinit var markerGroupsPanel: ViewMarkerGroupsBinding
    private lateinit var markerGroupsPopup: PopupWindow
    private val collapsedGroups = mutableSetOf<String>()
    private var openArticleId: String? = null
    private var articleOpenedFromMap = false
    private val articleHistory = arrayListOf<String>()
    private val articleBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (binding.drawerLayout.isDrawerVisible(GravityCompat.START)) {
                binding.drawerLayout.closeDrawer(GravityCompat.START)
            } else {
                goBackFromArticle()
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
        configureDrawer()
        configureMarkerGroups()
        configureGlossary()
        collapsedGroups.addAll(savedInstanceState?.getStringArrayList(COLLAPSED_GROUPS).orEmpty())
        openArticleId = savedInstanceState?.getString(OPEN_ARTICLE)
        articleOpenedFromMap = savedInstanceState?.getBoolean(ARTICLE_FROM_MAP) ?: false
        articleHistory.addAll(savedInstanceState?.getStringArrayList(ARTICLE_HISTORY).orEmpty())
        showMaps(savedInstanceState?.getBoolean(SHOW_MAPS, true) ?: true)
        configureMapControls()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                mapsViewModel.state.collect {
                    renderMaps(it)
                    renderMarkerGroups(it)
                    renderGlossary(it)
                }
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
            binding.projectDrawer.root.updatePadding(top = systemBars.top, bottom = systemBars.bottom)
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

    private fun configureMarkerGroups() {
        markerGroupsPanel = ViewMarkerGroupsBinding.inflate(layoutInflater)
        val anchor = binding.mapGroupsButton
        val density = resources.displayMetrics.density
        val shape = ShapeAppearanceModel.builder().setAllCornerSizes(12 * density).build()
        val background = MaterialShapeDrawable(shape).apply {
            fillColor = ColorStateList.valueOf(MaterialColors.getColor(anchor, MaterialR.attr.colorSurface))
        }
        markerGroupsPopup = PopupWindow(markerGroupsPanel.root, 0, 0, true).apply {
            setBackgroundDrawable(background)
            isOutsideTouchable = true
            elevation = 8 * density
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        }
        markerGroupTree = ContentTreeAdapter(
            onExpand = ::toggleGroup,
            onManage = { group ->
                markerGroupsPopup.dismiss()
                showGroupActions(group)
            },
            onVisibility = mapsViewModel::setGroupVisible,
        )
        markerGroupsPanel.addMarkerGroup.setOnClickListener {
            val mapId = mapsViewModel.state.value.selectedMapId ?: return@setOnClickListener
            markerGroupsPopup.dismiss()
            showGroupName(R.string.group_add) { title -> mapsViewModel.createGroup(mapId, null, title) }
        }
        anchor.setOnClickListener {
            if (markerGroupsPopup.isShowing) {
                markerGroupsPopup.dismiss()
            } else {
                renderMarkerGroups(mapsViewModel.state.value)
                markerGroupsPanel.markerGroupTree.adapter = markerGroupTree
                markerGroupsPopup.width = minOf((312 * density).toInt(), binding.root.width - (16 * density).toInt())
                markerGroupsPopup.height = markerGroupsHeight()
                markerGroupsPopup.showAsDropDown(anchor, 0, 0, Gravity.END)
            }
        }
    }

    override fun onDestroy() {
        markerGroupsPopup.dismiss()
        super.onDestroy()
    }

    private fun markerGroupsHeight(): Int {
        val density = resources.displayMetrics.density
        val desired = ((96 + 48 * markerGroupTree.count.coerceIn(1, 5)) * density).toInt()
        return minOf(desired, markerGroupsPopup.getMaxAvailableHeight(binding.mapGroupsButton))
    }

    private fun updateBackNavigation() {
        articleBack.isEnabled = binding.drawerLayout.isDrawerVisible(GravityCompat.START) ||
            (binding.glossary.root.isVisible && openArticleId != null)
    }

    private fun toggleGroup(id: String) {
        if (!collapsedGroups.remove(id)) collapsedGroups.add(id)
        val state = mapsViewModel.state.value
        renderMarkerGroups(state)
        renderGlossary(state)
    }

    private fun renderMarkerGroups(state: MapsState) {
        val showGroups = binding.mapContent.isVisible && state.selectedMapId != null
        binding.mapGroupsButton.isVisible = showGroups
        binding.mapGroupsButton.isEnabled = !state.busy
        if (!showGroups) markerGroupsPopup.dismiss()
        markerGroupsPanel.addMarkerGroup.isEnabled = !state.busy
        markerGroupTree.submit(contentRows(state.activeMapGroups, collapsed = collapsedGroups), !state.busy)
        if (markerGroupsPopup.isShowing) {
            val height = markerGroupsHeight()
            if (height != markerGroupsPopup.height) {
                markerGroupsPopup.update(binding.mapGroupsButton, markerGroupsPopup.width, height)
            }
        }
    }

    private fun showGroupName(title: Int, initial: String = "", onSave: (String) -> Unit) {
        val form = DialogRenameMapBinding.inflate(layoutInflater)
        form.mapNameLayout.hint = getString(R.string.group_name)
        form.mapName.setText(initial)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(form.root)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.marker_save, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = form.mapName.text.toString().trim()
            if (name.isBlank()) {
                form.mapNameLayout.error = getString(R.string.group_name_required)
            } else {
                onSave(name)
                dialog.dismiss()
            }
        }
    }

    private fun showGroupActions(group: ContentGroup) {
        val childTitle = if (group.mapId == null) R.string.folder_add_child else R.string.group_add_child
        MaterialAlertDialogBuilder(this)
            .setTitle(group.title)
            .setItems(arrayOf(getString(childTitle), getString(R.string.group_rename), getString(R.string.marker_delete))) { _, index ->
                when (index) {
                    0 -> showGroupName(childTitle) { name ->
                        collapsedGroups.remove(group.id)
                        mapsViewModel.createGroup(group.mapId, group.id, name)
                    }
                    1 -> showGroupName(R.string.group_rename, group.title) { mapsViewModel.renameGroup(group.id, it) }
                    2 -> MaterialAlertDialogBuilder(this)
                        .setMessage(getString(R.string.group_delete_confirm, group.title))
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.marker_delete) { _, _ ->
                            collapsedGroups.remove(group.id)
                            mapsViewModel.deleteGroup(group.id)
                        }
                        .show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun configureMapControls() {
        binding.loadMapButton.setOnClickListener {
            if (mapsViewModel.state.value.ready) {
                selectMapImage.launch(arrayOf("image/*"))
            } else {
                mapsViewModel.loadMaps()
            }
        }
        binding.mapListButton.setOnClickListener { showMapList() }
        binding.markerListButton.setOnClickListener { showMarkerList() }
        binding.zoomInButton.setOnClickListener { binding.mapImage.zoomIn() }
        binding.zoomOutButton.setOnClickListener { binding.mapImage.zoomOut() }
        binding.resetZoomButton.setOnClickListener { binding.mapImage.resetZoom() }
        binding.mapImage.onZoomChanged = ::updateZoomControls
        binding.mapImage.onMarkerTapped = ::showMarker
        binding.mapImage.onAddMarker = ::addMarker
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(SHOW_MAPS, binding.mapContent.isVisible)
        outState.putString(OPEN_ARTICLE, openArticleId)
        outState.putBoolean(ARTICLE_FROM_MAP, articleOpenedFromMap)
        outState.putStringArrayList(ARTICLE_HISTORY, ArrayList(articleHistory))
        outState.putStringArrayList(COLLAPSED_GROUPS, ArrayList(collapsedGroups))
    }

    private fun showRoot(map: Boolean) {
        openArticleId = null
        articleOpenedFromMap = false
        articleHistory.clear()
        showMaps(map)
    }

    private fun showMaps(show: Boolean) {
        binding.mapContent.isVisible = show
        binding.mapTitle.isVisible = show
        binding.glossaryTitle.isVisible = !show
        binding.glossary.root.isVisible = !show
        updateBackNavigation()
        renderMarkerGroups(mapsViewModel.state.value)
        renderGlossary(mapsViewModel.state.value)
    }

    private fun configureGlossary() {
        val glossary = binding.glossary
        ViewCompat.setAccessibilityHeading(glossary.articleHeading, true)
        articleTree = ContentTreeAdapter(
            onExpand = ::toggleGroup,
            onManage = ::showGroupActions,
            onOpenArticle = { openArticle(it, fromMap = false) },
        )
        glossary.articleList.adapter = articleTree
        glossary.addGlossaryFolder.setOnClickListener {
            showGroupName(R.string.folder_add) { title -> mapsViewModel.createGroup(null, null, title) }
        }
        glossary.addArticle.setOnClickListener {
            if (mapsViewModel.state.value.ready) {
                ArticleEditorDialog.newInstance(null).show(supportFragmentManager, ARTICLE_EDITOR_TAG)
            } else {
                mapsViewModel.loadMaps()
            }
        }
        glossary.editArticle.setOnClickListener {
            val article = mapsViewModel.state.value.articles.find { it.id == openArticleId }
            if (article != null) {
                ArticleEditorDialog.newInstance(article).show(supportFragmentManager, ARTICLE_EDITOR_TAG)
            }
        }
        glossary.backFromArticle.setOnClickListener { goBackFromArticle() }
        onBackPressedDispatcher.addCallback(this, articleBack)
        supportFragmentManager.setFragmentResultListener(ArticleEditorDialog.RESULT, this) { _, result ->
            val id = result.getString(ArticleEditorDialog.ARTICLE_ID)
            if (id != null) openArticle(id, fromMap = articleOpenedFromMap)
        }
    }

    private fun openArticle(id: String, fromMap: Boolean) {
        if (openArticleId != id) binding.glossary.articleScroll.scrollTo(0, 0)
        openArticleId = id
        articleOpenedFromMap = fromMap
        showMaps(false)
    }

    private fun followArticleLink(id: String) {
        val current = openArticleId ?: return
        if (id == current) return
        articleHistory.add(current)
        openArticle(id, articleOpenedFromMap)
    }

    private fun goBackFromArticle() {
        val previous = articleHistory.removeLastOrNull()
        if (previous == null) showRoot(articleOpenedFromMap)
        else openArticle(previous, articleOpenedFromMap)
    }

    private fun renderGlossary(state: MapsState) {
        val glossary = binding.glossary
        val rows = contentRows(state.groups.filter { it.mapId == null }, state.articles, collapsedGroups)
        articleTree.submit(rows, !state.busy)
        val reading = openArticleId != null
        glossary.glossaryReader.isVisible = reading
        glossary.glossaryIndex.isVisible = !reading
        glossary.addArticle.isEnabled = !state.busy
        glossary.addGlossaryFolder.isEnabled = state.ready && !state.busy
        glossary.addArticle.setText(if (state.ready) R.string.glossary_add_article else R.string.retry_maps)
        glossary.articleList.isVisible = rows.isNotEmpty()
        glossary.articleListStatus.isVisible = rows.isEmpty()
        if (reading) {
            val article = state.articles.find { it.id == openArticleId }
            glossary.articleHeading.text = article?.title.orEmpty()
            val body = when {
                article != null -> article.body.ifBlank { getString(R.string.glossary_empty_body) }
                !state.ready && state.busy -> getString(R.string.glossary_loading)
                else -> getString(R.string.glossary_article_unavailable)
            }
            glossary.articleBody.showArticleLinks(body, state.articles, ::followArticleLink)
            glossary.editArticle.isEnabled = article != null && !state.busy
            glossary.backFromArticle.setText(
                when {
                    articleHistory.isNotEmpty() -> R.string.glossary_back_to_article
                    articleOpenedFromMap -> R.string.glossary_back_to_map
                    else -> R.string.glossary_back_to_list
                },
            )
        } else {
            glossary.articleListStatus.setText(when {
                state.ready -> R.string.glossary_empty
                state.busy -> R.string.glossary_loading
                else -> R.string.map_storage_error
            })
        }
    }

    private fun showMapList() {
        val state = mapsViewModel.state.value
        if (state.busy || state.maps.isEmpty()) return
        val selected = state.maps.indexOfFirst { it.id == state.selectedMapId }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.map_list)
            .setSingleChoiceItems(mapListLabels(state.maps), selected) { dialog, index ->
                dialog.dismiss()
                val mapId = state.maps[index].id
                if (mapId != state.selectedMapId || state.preview == null) {
                    mapsViewModel.selectMap(mapId)
                }
            }
            .setNeutralButton(R.string.map_manage) { _, _ -> showMapManagement() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun mapListLabels(maps: List<MapEntity>): Array<String> {
        val counts = maps.groupingBy { it.title }.eachCount()
        val numbered = mutableMapOf<String, Int>()
        return maps.map { map ->
            if (counts.getValue(map.title) == 1) {
                map.title
            } else {
                val index = numbered.getOrDefault(map.title, 0) + 1
                numbered[map.title] = index
                getString(R.string.map_duplicate_title, map.title, index)
            }
        }.toTypedArray()
    }

    private fun showMapManagement() {
        val maps = mapsViewModel.state.value.maps
        if (maps.isEmpty()) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.map_manage)
            .setItems(mapListLabels(maps)) { _, index ->
                val map = maps[index]
                MaterialAlertDialogBuilder(this)
                    .setTitle(map.title)
                    .setItems(arrayOf(getString(R.string.map_rename), getString(R.string.marker_delete))) { _, action ->
                        if (action == 0) showMapRename(map) else confirmMapDeletion(map)
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showMapRename(map: MapEntity) {
        val form = DialogRenameMapBinding.inflate(layoutInflater)
        form.mapName.setText(map.title)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.map_rename)
            .setView(form.root)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.marker_save, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val title = form.mapName.text.toString().trim()
            if (title.isBlank()) {
                form.mapNameLayout.error = getString(R.string.map_name_required)
            } else {
                mapsViewModel.renameMap(map.id, title)
                dialog.dismiss()
            }
        }
    }

    private fun confirmMapDeletion(map: MapEntity) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.map_delete)
            .setMessage(getString(R.string.map_delete_confirm, map.title))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.marker_delete) { _, _ -> mapsViewModel.deleteMap(map.id) }
            .show()
    }

    private fun showMarkerList() {
        val state = mapsViewModel.state.value
        if (state.busy || state.preview == null) return
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.marker_list)
            .setNegativeButton(R.string.marker_close, null)
        if (state.markers.isEmpty()) {
            dialog.setMessage(R.string.marker_list_empty)
        } else {
            dialog.setItems(state.markers.map { it.title }.toTypedArray()) { _, index ->
                val marker = state.markers[index]
                binding.mapImage.centerOn(marker.position)
                showMarker(marker)
            }
        }
        dialog.show()
    }

    private fun addMarker(position: MapPosition) {
        val state = mapsViewModel.state.value
        val mapId = state.selectedMapId ?: return
        if (state.busy || state.preview == null) return
        editMarker(
            MapMarker(
                id = UUID.randomUUID().toString(),
                mapId = mapId,
                position = position,
                title = "",
                description = "",
            ),
        )
    }

    private fun showMarker(marker: MapMarker) {
        val state = mapsViewModel.state.value
        val linkedMap = state.maps.find { it.id == marker.linkedMapId }
        val linkedArticle = state.articles.find { it.id == marker.linkedArticleId }
        val description = marker.description.ifBlank { getString(R.string.marker_no_description) }
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(marker.title)
            .setPositiveButton(R.string.marker_edit) { _, _ -> editMarker(marker) }
            .setNegativeButton(R.string.marker_close, null)
            .setNeutralButton(R.string.marker_delete) { _, _ ->
                MaterialAlertDialogBuilder(this)
                    .setMessage(getString(R.string.marker_delete_confirm, marker.title))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.marker_delete) { _, _ -> mapsViewModel.deleteMarker(marker) }
                    .show()
            }
        val details = DialogLinkedMarkerBinding.inflate(layoutInflater)
        val dialog = builder.setView(details.root).create()
        details.markerDetails.showArticleLinks(description, state.articles) { articleId ->
            dialog.dismiss()
            openArticle(articleId, fromMap = true)
        }
        details.openLinkedMap.isVisible = linkedMap != null
        if (linkedMap != null) {
            details.openLinkedMap.text = getString(R.string.marker_open_map, linkedMap.title)
            details.openLinkedMap.setOnClickListener {
                dialog.dismiss()
                mapsViewModel.selectMap(linkedMap.id)
            }
        }
        details.openLinkedArticle.isVisible = linkedArticle != null
        if (linkedArticle != null) {
            details.openLinkedArticle.text = getString(R.string.marker_open_article, linkedArticle.title)
            details.openLinkedArticle.setOnClickListener {
                dialog.dismiss()
                openArticle(linkedArticle.id, fromMap = true)
            }
        }
        dialog.show()
    }

    private fun editMarker(marker: MapMarker) {
        MarkerEditorDialog.newInstance(marker).show(supportFragmentManager, MARKER_EDITOR_TAG)
    }

    private fun updateZoomControls() {
        val map = binding.mapImage
        binding.zoomInButton.isEnabled = map.isEnabled && map.canZoomIn
        val zoomedIn = map.isEnabled && map.canZoomOut
        binding.zoomOutButton.isEnabled = zoomedIn
        binding.resetZoomButton.isEnabled = zoomedIn
    }

    private fun renderMaps(state: MapsState) {
        binding.mapTitle.text = state.selectedMap?.title ?: getString(R.string.item_map)
        binding.mapListButton.isEnabled = !state.busy && state.maps.isNotEmpty()
        binding.loadMapButton.isEnabled = !state.busy
        binding.loadMapButton.setText(if (state.ready) R.string.add_map else R.string.retry_maps)
        binding.mapProgress.isVisible = state.busy
        binding.mapImage.isEnabled = !state.busy
        binding.mapImage.showMap(
            state.selectedMapId, state.preview, visibleMarkers(state.markers, state.activeMapGroups), state.customIcons,
        )
        binding.mapImage.isVisible = state.preview != null
        binding.mapTools.isVisible = state.preview != null
        binding.markerListButton.isEnabled = !state.busy
        updateZoomControls()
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
        const val OPEN_ARTICLE = "open_article"
        const val ARTICLE_FROM_MAP = "article_from_map"
        const val ARTICLE_HISTORY = "article_history"
        const val COLLAPSED_GROUPS = "collapsed_groups"
        const val ARTICLE_EDITOR_TAG = "article_editor"
        const val MARKER_EDITOR_TAG = "marker_editor"
    }
}
