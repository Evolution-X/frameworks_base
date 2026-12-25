/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.qs.panels.ui.compose.infinitegrid

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.nonInteractiveScrollbar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastMap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.ContentScope
import com.android.compose.modifiers.thenIf
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.grid.ui.compose.VerticalSpannedGrid
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.qs.panels.shared.model.LocalQsStyle
import com.android.systemui.qs.panels.shared.model.LocalQsTweaks
import com.android.systemui.qs.panels.shared.model.ONE_PAGE_ROWS
import com.android.systemui.qs.panels.shared.model.QsModuleSlot
import com.android.systemui.qs.panels.shared.model.QsModules
import com.android.systemui.qs.panels.shared.model.SizedTileImpl
import com.android.systemui.qs.panels.shared.model.TileCells
import com.android.systemui.qs.panels.shared.model.TileMetrics
import com.android.systemui.qs.panels.shared.model.cellsOf
import com.android.systemui.qs.panels.shared.model.freeSpot
import com.android.systemui.qs.panels.shared.model.isBeside
import com.android.systemui.qs.panels.shared.model.isInGrid
import com.android.systemui.qs.panels.shared.model.packTiles
import com.android.systemui.qs.panels.shared.model.placeTiles
import com.android.systemui.qs.panels.shared.model.remixColumns
import com.android.systemui.qs.panels.ui.compose.EditTileListState
import com.android.systemui.qs.panels.ui.compose.LocalQsEditPreview
import com.android.systemui.qs.panels.ui.compose.LocalQsPreviewPage
import com.android.systemui.qs.panels.ui.compose.LocalQsPreviewTiles
import com.android.systemui.qs.panels.ui.compose.LocalQsTilePlaces
import com.android.systemui.qs.panels.ui.compose.LocalRemixQsInteractor
import com.android.systemui.qs.panels.ui.compose.PaginatableGridLayout
import com.android.systemui.qs.panels.ui.compose.QsPlusTile
import com.android.systemui.qs.panels.ui.compose.QsPreviewGrid
import com.android.systemui.qs.panels.ui.compose.QsPreviewTile
import com.android.systemui.qs.panels.ui.compose.TileListener
import com.android.systemui.qs.panels.ui.compose.bounceableInfo
import com.android.systemui.qs.panels.ui.compose.remixFreePlacement
import com.android.systemui.qs.panels.ui.viewmodel.BounceableTileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.DetailsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.EditModeHapticsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.EditTileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.IconTilesViewModel
import com.android.systemui.qs.panels.ui.viewmodel.InfiniteGridViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TextFeedbackContentViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.shared.style.GlassFade
import com.android.systemui.qs.shared.ui.QuickSettings.Elements.toElementKey
import com.android.systemui.qs.ui.composable.QuickSettingsShade
import com.android.systemui.res.R
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.shade.shared.flag.DualShadeFlag
import javax.inject.Inject
import kotlinx.coroutines.launch

@SysUISingleton
class InfiniteGridLayout
@Inject
constructor(
    private val detailsViewModel: DetailsViewModel,
    private val iconTilesViewModel: IconTilesViewModel,
    override val viewModelFactory: InfiniteGridViewModel.Factory,
    private val textFeedbackContentViewModelFactory: TextFeedbackContentViewModel.Factory,
    private val tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    private val shadeModeInteractor: ShadeModeInteractor,
    private val editModeHapticsViewModel: EditModeHapticsViewModel,
    private val mediaViewModelFactory: MediaViewModel.Factory,
) : PaginatableGridLayout {

    @Composable
    override fun ContentScope.TileGrid(
        tiles: List<TileViewModel>,
        modifier: Modifier,
        listening: () -> Boolean,
        enableRevealEffect: Boolean,
    ) {
        val viewModel =
            rememberViewModel(traceName = "InfiniteGridLayout.TileGrid") {
                viewModelFactory.create()
            }

        val context = LocalContext.current
        val textFeedbackViewModel =
            rememberViewModel(traceName = "InfiniteGridLayout.TileGrid", key = context) {
                textFeedbackContentViewModelFactory.create(context)
            }

        if (LocalRemixQsStyle.current) {
            RemixTileGrid(
                tiles = tiles,
                viewModel = viewModel,
                textFeedbackViewModel = textFeedbackViewModel,
                modifier = modifier,
                listening = listening,
                enableRevealEffect = enableRevealEffect,
            )
            return
        }

        val columns = viewModel.columnsWithMediaViewModel.columns
        val largeTilesSpan = viewModel.columnsWithMediaViewModel.largeSpan
        val largeTiles by viewModel.iconTilesViewModel.largeTilesState
        // Tiles or largeTiles may be updated while this is composed, so listen to any changes
        val sizedTiles =
            remember(tiles, largeTiles, largeTilesSpan) {
                tiles.map {
                    SizedTileImpl(it, if (largeTiles.contains(it.spec)) largeTilesSpan else 1)
                }
            }
        val squishiness by viewModel.squishinessViewModel.squishiness.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()

        val bounceables =
            remember(sizedTiles) { List(sizedTiles.size) { BounceableTileViewModel() } }
        val spans by remember(sizedTiles) { derivedStateOf { sizedTiles.fastMap { it.width } } }
        VerticalSpannedGrid(
            columns = columns,
            columnSpacing = dimensionResource(R.dimen.qs_tile_margin_horizontal),
            rowSpacing = dimensionResource(R.dimen.qs_tile_margin_vertical),
            spans = spans,
            keys = { sizedTiles[it].tile.spec },
            modifier = modifier,
        ) { spanIndex, column, isFirstInColumn, isLastInColumn ->
            val it = sizedTiles[spanIndex]

            // The glass is a blur region of the window, which ignores the fade of the element.
            val key = it.tile.spec.toElementKey(enableRevealEffect)
            Element(key, Modifier) {
                GlassFade({ key.currentAlpha() ?: 1f }) {
                    Tile(
                        tile = it.tile,
                        iconOnly = iconTilesViewModel.isIconTile(it.tile.spec),
                        squishiness = { squishiness },
                        tileHapticsViewModelFactory = tileHapticsViewModelFactory,
                        coroutineScope = scope,
                        bounceableInfo =
                            bounceables.bounceableInfo(
                                it,
                                index = spanIndex,
                                column = column,
                                columns = columns,
                                isFirstInRow = isFirstInColumn,
                                isLastInRow = isLastInColumn,
                            ),
                        detailsViewModel = detailsViewModel,
                        isVisible = listening,
                        requestToggleTextFeedback = textFeedbackViewModel::requestShowFeedback,
                        enableRevealEffect = enableRevealEffect,
                    )
                }
            }
        }

        TileListener(tiles, listening)
    }

    /**
     * Remix style: places the tiles of a page on a grid of cells. The player takes the cells of its
     * size, and a look that makes every tile one column draws only icon tiles. In the editor this is
     * the preview, whose tiles can be picked, moved and resized.
     */
    @Composable
    private fun ContentScope.RemixTileGrid(
        tiles: List<TileViewModel>,
        viewModel: InfiniteGridViewModel,
        textFeedbackViewModel: TextFeedbackContentViewModel,
        modifier: Modifier,
        listening: () -> Boolean,
        enableRevealEffect: Boolean,
    ) {
        val tweaks = LocalQsTweaks.current
        val theme = LocalQsStyle.current
        val columns = tweaks.remixColumns(theme, viewModel.columnsWithMediaViewModel.columns)
        val largeTilesSpan = viewModel.columnsWithMediaViewModel.largeSpan
        val largeTiles by viewModel.iconTilesViewModel.largeTilesState
        val look = tileLook(tileShapeStyle())
        val tileHeight = look.height
        val preview = LocalQsPreviewTiles.current
        val previewPage = LocalQsPreviewPage.current
        val free = remixFreePlacement()
        val shownTiles =
            remember(tiles, tweaks, theme) { tiles.filter { tweaks.isInGrid(it.spec, theme) } }
        val cells =
            remember(shownTiles, tweaks, theme, largeTiles, largeTilesSpan, columns) {
                shownTiles.map {
                    tweaks.cellsOf(
                        spec = it.spec.spec,
                        theme = theme,
                        isLarge = largeTiles.contains(it.spec),
                        largeSpan = largeTilesSpan,
                        columns = columns,
                    )
                }
            }
        // The pager says where the tiles are. The Dual Shade panel has no pager, so it is all here.
        val pagerPlaces = LocalQsTilePlaces.current
        val unpaged = preview != null && previewPage == null
        val ownPlaces =
            remember(shownTiles, tweaks, theme, largeTiles, largeTilesSpan, columns, free, unpaged) {
                if (pagerPlaces == null && (free || unpaged)) {
                    viewModel.remixPlaces(shownTiles, ONE_PAGE_ROWS, theme, tweaks, free)
                } else {
                    null
                }
            }
        val places = pagerPlaces ?: ownPlaces.takeIf { free }
        // In the editor the last page ends with the plus tile, when a cell is left for it.
        val plus = preview != null && previewPage?.last != false
        val grid = remember { QsPreviewGrid() }
        val pushed =
            if (preview != null) grid.pushed?.takeIf { places == grid.pushedFrom } else null
        val shoved =
            pushed?.let {
                shownTiles.mapIndexed { index, tile ->
                    it[tile.spec]?.takeIf { place ->
                        place.columns == cells[index].columns &&
                            place.rows == cells[index].rows &&
                            place.column + place.columns <= columns
                    } ?: return@let null
                }
            }
        val packed =
            remember(shownTiles, cells, columns, plus, places, pushed) {
                val all = if (plus) cells + TileCells(1, 1) else cells
                if (shoved != null) {
                    val taken = pushed.orEmpty().values.filter { it.column + it.columns <= columns }
                    if (plus) shoved + taken.freeSpot(TileCells(1, 1), columns) else shoved
                } else if (places == null) {
                    packTiles(all, columns)
                } else {
                    val shown = shownTiles.map { places[it.spec]?.slot }
                    val top = shown.mapNotNull { it?.row }.minOrNull() ?: 0
                    val slots = shown.map { it?.copy(row = it.row - top) }
                    placeTiles(all, if (plus) slots + listOf(null) else slots, columns)
                }
            }
        val plusPlace =
            packed.getOrNull(cells.size)?.takeIf {
                previewPage == null || it.row < previewPage.rows
            }
        val placements = if (plusPlace != null) packed else packed.take(cells.size)
        val squishiness by viewModel.squishinessViewModel.squishiness.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        val columnSpacing =
            tweaks.spacing?.dp
                ?: look.spacing
                ?: dimensionResource(R.dimen.qs_tile_margin_horizontal)
        val rowSpacing =
            tweaks.spacing?.dp ?: look.spacing ?: dimensionResource(R.dimen.qs_tile_margin_vertical)
        val rowGap = with(LocalDensity.current) { rowSpacing.roundToPx() }

        // One cell with its gap, for the resize handle to snap to.
        var gridWidth by remember { mutableIntStateOf(0) }
        val (cellWidth, rowHeight) =
            with(LocalDensity.current) {
                val gapX = columnSpacing.toPx()
                val cell = if (gridWidth > 0) (gridWidth - gapX * (columns - 1)) / columns else 0f
                (if (cell > 0f) cell + gapX else 0f) to tileHeight.toPx() + rowSpacing.toPx()
            }
        if (preview != null) {
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val metrics =
                with(LocalDensity.current) {
                    val gapX = columnSpacing.toPx()
                    TileMetrics(cellWidth - gapX, tileHeight.toPx(), gapX, rowSpacing.toPx())
                }
            SideEffect {
                grid.tiles = shownTiles.map { it.spec }
                grid.columns = columns
                grid.rows = previewPage?.rows ?: ONE_PAGE_ROWS
                grid.metrics = metrics
                grid.rtl = rtl
                if (unpaged) preview.places = ownPlaces.orEmpty()
            }
            DisposableEffect(preview, unpaged) {
                preview.grids.add(grid)
                if (unpaged) preview.canFlip = { false }
                onDispose {
                    preview.grids.remove(grid)
                    if (unpaged) preview.canFlip = { true }
                }
            }
        }

        val bounceables =
            remember(shownTiles) { List(shownTiles.size) { BounceableTileViewModel() } }
        TilePlacementGrid(
            placements = placements,
            columns = columns,
            columnSpacing = columnSpacing,
            rowSpacing = rowSpacing,
            keys = { if (it < shownTiles.size) shownTiles[it].spec else PlusTileKey },
            raised = {
                preview != null && it < shownTiles.size && shownTiles[it].spec == preview.dragging
            },
            animate = preview?.settling == true,
            emptyRowHeight = if (places != null) tileHeight else 0.dp,
            modifier =
                modifier.thenIf(preview != null) {
                    Modifier.onSizeChanged { gridWidth = it.width }
                        .onGloballyPositioned {
                            grid.coordinates = it
                            if (unpaged) preview?.pager = it.boundsInRoot()
                        }
                },
        ) { index ->
            if (index >= shownTiles.size) {
                if (preview != null) {
                    QsPlusTile(
                        preview = preview,
                        radius = look.inactiveRadius,
                        modifier = Modifier.fillMaxWidth().height(tileHeight),
                    )
                }
                return@TilePlacementGrid
            }
            val tile = shownTiles[index]
            val place = placements[index]
            val height = tileHeight * place.rows + rowSpacing * (place.rows - 1)
            val draw = QsModules[tile.spec.spec]?.draw
            val content: @Composable () -> Unit = {
                if (draw != null) {
                    draw(
                        QsModuleSlot(
                            columns = place.columns,
                            rows = place.rows,
                            cut = false,
                            gridColumns = columns,
                            modifier = Modifier.fillMaxWidth().height(height),
                            squishGaps = { rowGap * (place.rows - 1) },
                            squishiness = { squishiness },
                            mediaViewModelFactory = mediaViewModelFactory,
                        )
                    )
                } else {
                    PerTileLook(tile.spec) {
                        Tile(
                            tile = tile,
                            iconOnly = place.columns == 1,
                            squishiness = { squishiness },
                            tileHapticsViewModelFactory = tileHapticsViewModelFactory,
                            coroutineScope = scope,
                            bounceableInfo =
                                bounceables.bounceableInfo(
                                    SizedTileImpl(tile, place.columns),
                                    index = index,
                                    column = place.column,
                                    columns = columns,
                                    isFirstInRow = !placements.isBeside(index, index - 1),
                                    isLastInRow = !placements.isBeside(index, index + 1),
                                    // Icon tiles bounce their content instead of their container, and
                                    // the player does not bounce.
                                    bouncesContainer = { other ->
                                        placements[other].columns > 1 &&
                                            shownTiles.getOrNull(other)?.let {
                                                QsModules[it.spec.spec]?.draw == null
                                            } == true
                                    },
                                ),
                            detailsViewModel = detailsViewModel,
                            isVisible = listening,
                            requestToggleTextFeedback = textFeedbackViewModel::requestShowFeedback,
                            enableRevealEffect = enableRevealEffect,
                            rows = place.rows,
                            height = height,
                        )
                    }
                }
            }
            if (preview != null) {
                QsPreviewTile(
                    preview = preview,
                    spec = tile.spec,
                    columns = place.columns,
                    rows = place.rows,
                    maxColumns = columns,
                    cellWidth = cellWidth,
                    rowHeight = rowHeight,
                    radius = look.activeRadius,
                    content = content,
                )
            } else {
                // The glass is a blur region of the window, which ignores the fade of the element.
                val key = tile.spec.toElementKey(enableRevealEffect)
                Element(key, Modifier) { GlassFade({ key.currentAlpha() ?: 1f }) { content() } }
            }
        }

        TileListener(tiles, listening)
    }

    @Composable
    override fun EditTileGrid(
        tiles: List<EditTileViewModel>,
        modifier: Modifier,
        onAddTile: (TileSpec, Int) -> Unit,
        onRemoveTile: (TileSpec) -> Unit,
        onSetTiles: (List<TileSpec>) -> Unit,
        onStopEditing: () -> Unit,
    ) {
        val viewModel =
            rememberViewModel(traceName = "InfiniteGridLayout.EditTileGrid") {
                viewModelFactory.create()
            }
        val showDualShadeScrollbar =
            shadeModeInteractor.isDualShade &&
                booleanResource(R.bool.config_enableScrollbarInDualShadeQSEditMode)
        val dualShadeHorizontalPadding = QuickSettingsShade.Dimensions.HorizontalPadding

        val scrollbarModifierFactory: (@Composable (ScrollState) -> Modifier)? =
            remember(showDualShadeScrollbar, dualShadeHorizontalPadding) {
                if (showDualShadeScrollbar) {
                    @Composable { scrollState: ScrollState ->
                        val scrollIndicatorState = scrollState.scrollIndicatorState
                        if (scrollIndicatorState != null) {
                            Modifier.nonInteractiveScrollbar(
                                    state = scrollIndicatorState,
                                    orientation = Orientation.Vertical,
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.secondaryContainer,
                                    thickness = 4.dp,
                                    isFadeEnabled = false,
                                )
                                .padding(horizontal = dualShadeHorizontalPadding)
                        } else {
                            Modifier
                        }
                    }
                } else {
                    null
                }
            }
        // If the scrollbar is enabled, the horizontal padding is not set in the container so that
        // to position the scrollbar at the edge. Therefore, we need to add the horizontal padding
        // to the top bar.
        val topBarModifier =
            remember(showDualShadeScrollbar, dualShadeHorizontalPadding) {
                if (showDualShadeScrollbar) {
                    Modifier.padding(horizontal = dualShadeHorizontalPadding)
                } else {
                    Modifier
                }
            }
        val isLayoutModeEnabled = viewModel.isLayoutModeEnabled
        val layoutTabViewModel =
            rememberViewModel(traceName = "InfiniteGridLayout.EditTileGrid") {
                viewModel.editModeLayoutTabViewModelFactory.create(
                    isDualShade = shadeModeInteractor.isDualShade
                )
            }
        val columnsViewModel =
            rememberViewModel(traceName = "InfiniteGridLayout.EditTileGrid") {
                viewModel.columnsWithMediaViewModelFactory.createWithoutMediaTracking()
            }
        val snapshotViewModel =
            rememberViewModel("InfiniteGridLayout.EditTileGrid") {
                viewModel.snapshotViewModelFactory.create()
            }
        val topBarActionsViewModel =
            rememberViewModel("InfiniteGridLayout.EditTileGrid") {
                viewModel.editTopBarActionsViewModelFactory.create()
            }
        val scrollState = rememberScrollState()
        val coroutineScope = rememberCoroutineScope()
        val dialogDelegate =
            rememberViewModel("InfiniteGridLayout.EditTileGrid") {
                viewModel.resetDialogDelegateFactory.create {
                    // Clear the stack of snapshots on reset
                    snapshotViewModel.clearStack()

                    // Automatically scroll to the top on reset
                    coroutineScope.launch { scrollState.animateScrollTo(0) }
                }
            }
        val showDualShadeSetting =
            DualShadeFlag.isEnabled &&
                LocalResources.current.getBoolean(
                    com.android.settingslib.R.bool.config_useDualShadeSetting
                )
        val actions =
            remember(topBarActionsViewModel, showDualShadeSetting) {
                topBarActionsViewModel.actions(showDualShadeSetting).toMutableStateList()
            }
        val columns = columnsViewModel.columns
        val largeTilesSpan = columnsViewModel.largeSpan
        val largeTiles by viewModel.iconTilesViewModel.largeTilesState

        val currentTiles by rememberUpdatedState(tiles.filter { it.isCurrent })
        val listState =
            remember(columns, largeTilesSpan, isLayoutModeEnabled) {
                EditTileListState(
                    currentTiles,
                    largeTiles,
                    columns = columns,
                    largeTilesSpan = largeTilesSpan,
                    hapticsViewModel = editModeHapticsViewModel.takeIf { isLayoutModeEnabled },
                )
            }
        LaunchedEffect(currentTiles, largeTiles) { listState.updateTiles(currentTiles, largeTiles) }

        val remix = LocalRemixQsInteractor.current
        if (LocalRemixQsStyle.current && LocalQsEditPreview.current != null && remix != null) {
            // The Remix editor is the panel itself, which draws the tiles on its own columns.
            RemixEditTileGrid(
                tiles =
                    RemixEditTiles(
                        specs = currentTiles.map { it.tileSpec },
                        columns = LocalQsTweaks.current.remixColumns(LocalQsStyle.current, columns),
                        largeTilesSpecs = largeTiles,
                        largeTilesSpan = largeTilesSpan,
                    ),
                allTiles = tiles,
                modifier = modifier,
                snapshotViewModel = snapshotViewModel,
                qsStyleRepository = remix.repository,
                onStopEditing = onStopEditing,
                topBarActions = actions,
            ) { action ->
                // Opening the dialog doesn't require a snapshot
                if (action != EditAction.ResetGrid) {
                    snapshotViewModel.takeSnapshot(
                        currentTiles.map { it.tileSpec },
                        largeTiles,
                        (action as? EditAction.SetTiles)?.undo,
                    )
                }

                when (action) {
                    is EditAction.AddTile -> onAddTile(action.tileSpec, currentTiles.size)
                    is EditAction.InsertTile -> onAddTile(action.tileSpec, action.position)
                    is EditAction.RemoveTile -> onRemoveTile(action.tileSpec)
                    EditAction.ResetGrid -> dialogDelegate.showDialog()
                    is EditAction.ResizeTile ->
                        iconTilesViewModel.resize(action.tileSpec, action.toIcon)
                    is EditAction.SetTiles -> onSetTiles(action.tileSpecs)
                }
            }
            return
        }

        DefaultEditTileGrid(
            listState = listState,
            allTiles = tiles,
            modifier = modifier,
            scrollState = scrollState,
            snapshotViewModel = snapshotViewModel,
            onStopEditing = onStopEditing,
            topBarActions = actions,
            useSingleLineTopBar = shadeModeInteractor.isDualShade,
            isLayoutModeEnabled = isLayoutModeEnabled,
            layoutTabViewModel = layoutTabViewModel,
            layoutTabComposer = viewModel.editModeLayoutTabComposer,
            editModeTabsComposer = viewModel.editModeTabsComposer,
            scrollbarModifierFactory = scrollbarModifierFactory,
            topBarModifier = topBarModifier,
        ) { action ->
            // Opening the dialog doesn't require a snapshot
            if (action != EditAction.ResetGrid) {
                snapshotViewModel.takeSnapshot(currentTiles.map { it.tileSpec }, largeTiles)
            }

            when (action) {
                is EditAction.AddTile -> {
                    onAddTile(action.tileSpec, listState.tileSpecs().size)
                }
                is EditAction.InsertTile -> {
                    onAddTile(action.tileSpec, action.position)
                }
                is EditAction.RemoveTile -> {
                    onRemoveTile(action.tileSpec)
                }
                EditAction.ResetGrid -> {
                    dialogDelegate.showDialog()
                }
                is EditAction.ResizeTile -> {
                    iconTilesViewModel.resize(action.tileSpec, action.toIcon)
                }
                is EditAction.SetTiles -> {
                    onSetTiles(action.tileSpecs)
                }
            }
        }
    }
}

private object PlusTileKey
