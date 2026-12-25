/*
 * SPDX-FileCopyrightText: The Android Open Source Project
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose.infinitegrid

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.systemui.common.ui.icons.Undo
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.qs.panels.data.repository.RemixStyleRepository
import com.android.systemui.qs.panels.shared.model.LocalQsStyle
import com.android.systemui.qs.panels.shared.model.LocalQsTweaks
import com.android.systemui.qs.panels.shared.model.OriginModules
import com.android.systemui.qs.panels.shared.model.QsStyle
import com.android.systemui.qs.panels.shared.model.QsTweaks
import com.android.systemui.qs.panels.shared.model.TileCells
import com.android.systemui.qs.panels.shared.model.TilePlacement
import com.android.systemui.qs.panels.shared.model.cellsOf
import com.android.systemui.qs.panels.shared.model.dragTile
import com.android.systemui.qs.panels.shared.model.pageLayout
import com.android.systemui.qs.panels.shared.model.pageTiles
import com.android.systemui.qs.panels.shared.model.placePage
import com.android.systemui.qs.panels.shared.model.resizeTile
import com.android.systemui.qs.panels.shared.model.resized
import com.android.systemui.qs.panels.shared.model.snapTile
import com.android.systemui.qs.panels.shared.model.withLayoutOf
import com.android.systemui.qs.panels.shared.model.withOriginLayout
import com.android.systemui.qs.panels.ui.compose.LocalQsEditPreview
import com.android.systemui.qs.panels.ui.compose.LocalQsPreviewTiles
import com.android.systemui.qs.panels.ui.compose.QsFitToHeight
import com.android.systemui.qs.panels.ui.compose.QsPreviewGrid
import com.android.systemui.qs.panels.ui.compose.QsPreviewHost
import com.android.systemui.qs.panels.ui.compose.QsPreviewTiles
import com.android.systemui.qs.panels.ui.compose.qsPreviewDrag
import com.android.systemui.qs.panels.ui.viewmodel.EditTileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.EditTopBarActionViewModel
import com.android.systemui.qs.panels.ui.viewmodel.InfiniteGridSnapshotViewModel
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.res.R
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The tiles of the panel and the columns and sizes that the editor lays them out with. */
internal class RemixEditTiles(
    val specs: List<TileSpec>,
    val columns: Int,
    val largeTilesSpecs: Set<TileSpec>,
    val largeTilesSpan: Int,
)

/**
 * Edit mode is the open panel itself: a tap picks a tile, a hold moves it, its corner resizes it
 * and the plus tile adds one, with the customizer docked underneath.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemixEditTileGrid(
    tiles: RemixEditTiles,
    allTiles: List<EditTileViewModel>,
    snapshotViewModel: InfiniteGridSnapshotViewModel,
    topBarActions: SnapshotStateList<EditTopBarActionViewModel>,
    qsStyleRepository: RemixStyleRepository,
    modifier: Modifier = Modifier,
    onStopEditing: () -> Unit = {},
    onEditAction: (EditAction) -> Unit = {},
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val currentTiles by rememberUpdatedState(tiles)
    val currentAction by rememberUpdatedState(onEditAction)
    val theme by rememberUpdatedState(LocalQsStyle.current)
    val scope = rememberCoroutineScope()
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    val portrait by rememberUpdatedState(!landscape)
    val free by rememberUpdatedState(LocalQsTweaks.current.freePlacement && portrait)
    val edge = with(LocalDensity.current) { EdgeFlipWidth.toPx() }
    var topBarBottom by remember { mutableFloatStateOf(0f) }
    var tapped by remember { mutableStateOf<TileSpec?>(null) }
    var tab by remember { mutableStateOf<CustomizerTab?>(null) }

    val preview = remember {
        QsPreviewTiles().also { p ->
            var edgeJob: Job? = null
            var edgeDirection = 0
            var lastPointer = Offset.Unspecified
            var liftPlaces = emptyMap<TileSpec, TilePlacement>()
            var startedFree = false
            var resizeFrom: Map<TileSpec, TilePlacement>? = null
            var shoved: QsPreviewGrid? = null
            var shovedTo: TilePlacement? = null
            var tried: Pair<QsPreviewGrid, TilePlacement>? = null
            var settleJob: Job? = null
            fun settle() {
                settleJob?.cancel()
                p.settling = true
                settleJob =
                    scope.launch {
                        delay(SettleMillis)
                        if (p.dragging == null) p.settling = false
                    }
            }
            fun retarget() {
                val moving = p.dragging ?: return
                val (target, after) = p.targetFor(moving, lastPointer) ?: return
                val order = p.order.toMutableList()
                if (!order.remove(moving)) return
                val at = order.indexOf(target) + (if (after) 1 else 0)
                order.add(at.coerceIn(0, order.size), moving)
                if (order != p.order) p.order = order
            }
            fun unshove() {
                shoved?.pushed = null
                shoved = null
                shovedTo = null
                tried = null
            }
            fun shove() {
                val moving = p.dragging ?: return
                val place = liftPlaces[moving] ?: return
                val grid = p.gridAt(lastPointer) ?: return
                val page = pageLayout(liftPlaces, grid.tiles)
                val layout = page - moving
                val cells = TileCells(place.columns, place.rows)
                val ghost = grid.ghost(p.dragCorner, cells) ?: return
                val rows = maxOf(grid.rows, page.values.maxOfOrNull { it.row + it.rows } ?: 0)
                val to = grid.metrics.snapTile(layout, ghost, cells, grid.columns, rows)
                val from = if (shoved == null) page[moving] else shovedTo.takeIf { shoved === grid }
                if (to == from || tried == grid to to) return
                val pushed = grid.metrics.dragTile(layout, from, to, ghost, grid.columns, rows)
                if (pushed == null && shoved !== grid) unshove()
                tried = grid to to
                if (pushed == null) return
                if (shoved !== grid) shoved?.pushed = null
                shoved = grid
                shovedTo = to
                grid.pushedFrom = liftPlaces
                grid.pushed = pushed + (moving to to)
            }
            fun follow() {
                if (free != startedFree) return
                if (free) shove() else retarget()
            }
            fun drop(moving: TileSpec, remove: Boolean, keepOrder: Boolean) {
                val order = p.order
                p.dragging = null
                p.dragCorner = Offset.Unspecified
                p.removeArmed = false
                settle()
                when {
                    remove -> currentAction(EditAction.RemoveTile(moving))
                    keepOrder -> p.order = currentTiles.specs
                    order != currentTiles.specs ->
                        currentAction(EditAction.SetTiles(order))
                }
                if (remove) {
                    if (tapped == moving) tapped = null
                } else if (tapped != null) {
                    tapped = moving
                }
            }
            p.host =
                object : QsPreviewHost {
                    override fun onTap(spec: TileSpec) {
                        tapped = spec
                    }

                    override fun onAdd() {
                        tapped = null
                        tab = CustomizerTab.Add
                    }

                    override fun onDragStart(spec: TileSpec) {
                        p.order = currentTiles.specs
                        liftPlaces = p.places
                        startedFree = free
                        unshove()
                        p.dragging = spec
                        p.removeArmed = false
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        settle()
                    }

                    override fun onDragTo(pointer: Offset) {
                        val moving = p.dragging ?: return
                        lastPointer = pointer
                        p.dragCorner = pointer - p.grab
                        p.removeArmed = pointer.y < topBarBottom
                        val pager = p.pager
                        val direction =
                            when {
                                p.removeArmed -> 0
                                pointer.x < pager.left + edge && p.canFlip(-1) -> -1
                                pointer.x > pager.right - edge && p.canFlip(1) -> 1
                                else -> 0
                            }
                        if (direction != edgeDirection) {
                            edgeJob?.cancel()
                            edgeDirection = direction
                            edgeJob =
                                if (direction == 0) {
                                    null
                                } else {
                                    scope.launch {
                                        while (p.canFlip(direction)) {
                                            delay(EdgeFlipDelayMillis)
                                            p.flips.trySend(direction)
                                            delay(EdgeFlipPauseMillis)
                                            follow()
                                        }
                                    }
                                }
                        }
                        if (p.removeArmed) unshove()
                        val onPage = p.bounds[moving]?.let { pager.contains(it.center) } == true
                        if ((direction != 0 && onPage) || p.removeArmed) return
                        follow()
                    }

                    override fun onDragEnd(cancelled: Boolean) {
                        val moving = p.dragging ?: return
                        edgeJob?.cancel()
                        edgeJob = null
                        edgeDirection = 0
                        val turned = free != startedFree
                        val remove = p.removeArmed && !cancelled
                        val grid = shoved.takeIf { free && !remove && !cancelled }
                        val pushed = grid?.pushed
                        val places =
                            if (grid == null || pushed == null) {
                                liftPlaces
                            } else {
                                placePage(liftPlaces, grid.tiles, pushed)
                            }
                        if (!free || remove || turned) {
                            unshove()
                            drop(moving, remove, keepOrder = cancelled || turned)
                            return
                        }
                        if (places == liftPlaces) {
                            unshove()
                        } else {
                            qsStyleRepository.editTweaks { it.placed(places) }
                        }
                        scope.launch {
                            withTimeoutOrNull(PlaceWaitMillis) {
                                snapshotFlow { p.places }.first { it == places }
                            }
                            repeat(2) { withFrameNanos {} }
                            unshove()
                            drop(moving, remove = false, keepOrder = true)
                        }
                    }

                    override fun onResizeStart(spec: TileSpec) {
                        startedFree = free
                        val grid = p.grids.firstOrNull { spec in it.tiles }
                        resizeFrom = grid?.let { pageLayout(p.places, it.tiles) }
                    }

                    override fun onResize(spec: TileSpec, columns: Int, rows: Int) {
                        if (free != startedFree) return
                        settle()
                        val list = currentTiles
                        qsStyleRepository.editTweaks {
                            val resized = it.resized(spec.spec, theme, columns, rows, list.columns)
                            if (it.freePlacement && portrait) {
                                p.resizedInPlace(spec, resized, theme, list, resizeFrom) ?: it
                            } else {
                                resized
                            }
                        }
                    }
                }
        }
    }

    val specs = tiles.specs
    val tappedTile = allTiles.find { it.tileSpec == tapped }?.takeIf { it.tileSpec in specs }
    SideEffect { preview.selected = tappedTile?.tileSpec }
    LaunchedEffect(specs) { if (preview.dragging == null) preview.order = specs }

    val undoAction: @Composable RowScope.() -> Unit = {
        AnimatedVisibility(snapshotViewModel.canUndo, enter = fadeIn(), exit = fadeOut()) {
            IconButton(
                enabled = snapshotViewModel.canUndo,
                onClick = snapshotViewModel::undo,
                colors =
                    IconButtonDefaults.iconButtonColors(
                        containerColor = LocalAndroidColorScheme.current.surfaceEffect1,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
            ) {
                Icon(
                    Undo,
                    contentDescription = stringResource(id = com.android.internal.R.string.undo),
                )
            }
        }
    }
    val resetAction: @Composable RowScope.() -> Unit = {
        IconButton(
            onClick = { onEditAction(EditAction.ResetGrid) },
            colors =
                IconButtonDefaults.iconButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
        ) {
            Icon(
                Icons.Default.Refresh,
                contentDescription = stringResource(R.string.qs_custom_reset_tiles),
            )
        }
    }

    // The bar stays on its compact row, so the panel keeps the room.
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    LaunchedEffect(scrollBehavior) {
        snapshotFlow { scrollBehavior.state.heightOffsetLimit }
            .collect { scrollBehavior.state.heightOffset = it }
    }
    Scaffold(
        modifier =
            modifier
                .consumeWindowInsets(WindowInsets.displayCutout)
                .sysuiResTag(EDIT_MODE_ROOT_TEST_TAG),
        containerColor = Color.Transparent,
        topBar = {
            EditModeExpandableTopBar(
                onStopEditing = onStopEditing,
                useSingleLineTopBar = false,
                subtitle = {
                    Text(
                        text = stringResource(R.string.qs_custom_hint),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                modifier =
                    Modifier.onGloballyPositioned {
                        topBarBottom = it.boundsInRoot().bottom
                    },
                scrollBehavior = scrollBehavior,
                collapsibleActions = topBarActions,
                dragging = preview.dragging != null,
                removeArmed = preview.removeArmed,
                actions = {
                    undoAction()
                    resetAction()
                },
            )
        },
        bottomBar = {
            QsCustomizerDock(
                repository = qsStyleRepository,
                tile = tappedTile,
                allTiles = allTiles,
                columns = tiles.columns,
                tab = tab,
                onTabChange = { tab = it },
                onRemoveTile = { tile ->
                    tapped = null
                    onEditAction(EditAction.RemoveTile(tile.tileSpec))
                },
                onCloseTile = { tapped = null },
                onAddTile = { spec ->
                    if (free) {
                        qsStyleRepository.editTweaks {
                            it.withTile(spec.spec) { tile -> tile.copy(slot = null) }
                        }
                    }
                    onEditAction(EditAction.AddTile(spec))
                    preview.reveal = spec
                },
                currentTiles = specs,
                onSetTiles = { onEditAction(EditAction.SetTiles(it)) },
                onFreePlacement = { on ->
                    qsStyleRepository.editTweaks {
                        val tweaks = it.copy(freePlacement = on)
                        when {
                            !on -> tweaks.withoutSlots()
                            portrait -> tweaks.placed(preview.places)
                            else -> tweaks
                        }
                    }
                },
                onOriginLayout = {
                    val style = theme
                    val places = preview.places
                    val order =
                        OriginModules.map { TileSpec.create(it) } +
                            currentTiles.specs
                                .filter { it.spec !in OriginModules }
                                .sortedWith(compareBy({ places[it]?.row }, { places[it]?.column }))
                    var before = QsTweaks()
                    qsStyleRepository.editTweaks(style) {
                        before = it
                        it.withOriginLayout(style, order.map { spec -> spec.spec })
                    }
                    onEditAction(
                        EditAction.SetTiles(order) {
                            qsStyleRepository.editTweaks(style) { it.withLayoutOf(before) }
                        }
                    )
                },
                onResizeTile = { spec, change ->
                    qsStyleRepository.editTweaks {
                        val sized = change(it)
                        if (it.freePlacement && portrait) {
                            preview.resizedInPlace(spec, sized, theme, currentTiles) ?: it
                        } else {
                            sized
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        val panel = LocalQsEditPreview.current ?: return@Scaffold
        // A theme change relays the panel out at once; it fades in instead of tumbling.
        val style = LocalQsStyle.current
        val fade = remember { Animatable(1f) }
        var shownStyle by remember { mutableStateOf(style) }
        LaunchedEffect(style) {
            if (style != shownStyle) {
                shownStyle = style
                fade.snapTo(0.3f)
                fade.animateTo(1f, tween(ThemeFadeMillis))
            }
        }
        var area by remember { mutableStateOf<LayoutCoordinates?>(null) }
        CompositionLocalProvider(LocalQsPreviewTiles provides preview) {
            QsFitToHeight(
                Modifier.fillMaxSize()
                    .padding(innerPadding)
                    .graphicsLayer { alpha = fade.value }
                    .onGloballyPositioned { area = it }
                    .qsPreviewDrag(preview) { area },
                panel,
            )
        }
    }
}

/**
 * The tile under [pointer] and whether [moving] goes after it. In free space that is the last
 * tile in order that sits before the pointer, or the first tile of the page to go before.
 */
private fun QsPreviewTiles.targetFor(moving: TileSpec, pointer: Offset): Pair<TileSpec, Boolean>? {
    val onPage =
        bounds.entries.filter { (spec, rect) -> spec != moving && pager.contains(rect.center) }
    onPage
        .firstOrNull { it.value.contains(pointer) }
        ?.let {
            return it.key to (pointer.x > it.value.center.x)
        }
    onPage
        .filter { (_, rect) ->
            rect.bottom <= pointer.y || (rect.top <= pointer.y && rect.right <= pointer.x)
        }
        .maxByOrNull { order.indexOf(it.key) }
        ?.let {
            return it.key to true
        }
    return onPage.minByOrNull { order.indexOf(it.key) }?.let { it.key to false }
}

private fun QsPreviewTiles.gridAt(pointer: Offset): QsPreviewGrid? =
    grids.filter { !it.bounds.isEmpty }.minByOrNull { abs(pointer.x - it.bounds.center.x) }

private fun QsPreviewTiles.pageOf(spec: TileSpec, rows: Int): List<TileSpec>? {
    val shown = places.keys.toList()
    return pageTiles(shown.map { places.getValue(it) }, rows)
        .map { page -> page.map { shown[it] } }
        .firstOrNull { spec in it }
}

private fun QsPreviewTiles.resizedInPlace(
    spec: TileSpec,
    resized: QsTweaks,
    theme: QsStyle,
    list: RemixEditTiles,
    from: Map<TileSpec, TilePlacement>? = null,
): QsTweaks? {
    val grid = grids.firstOrNull() ?: return resized
    val tiles = pageOf(spec, grid.rows) ?: return resized
    val page = from ?: pageLayout(places, tiles)
    val cells =
        resized.cellsOf(
            spec.spec,
            theme,
            spec in list.largeTilesSpecs,
            list.largeTilesSpan,
            grid.columns,
        )
    val place = places[spec] ?: return resized
    if (place.columns == cells.columns && place.rows == cells.rows) return resized
    val rows = maxOf(grid.rows, page.values.maxOfOrNull { it.row + it.rows } ?: 0)
    val sized = resizeTile(page, spec, cells, grid.columns, rows) ?: return null
    return resized.placed(placePage(places, page.keys, sized))
}

private fun QsTweaks.placed(places: Map<TileSpec, TilePlacement>): QsTweaks =
    withSlots(places.entries.associate { (spec, place) -> spec.spec to place.slot })

private val EdgeFlipWidth = 24.dp
private const val EdgeFlipDelayMillis = 450L
private const val EdgeFlipPauseMillis = 500L

/** How long the tiles keep gliding after a drop or a resize. */
private const val SettleMillis = 500L
private const val PlaceWaitMillis = 250L
private const val ThemeFadeMillis = 240
private const val EDIT_MODE_ROOT_TEST_TAG = "EditModeRoot"
