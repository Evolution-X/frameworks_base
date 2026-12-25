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

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastMap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.ContentScope
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.grid.ui.compose.VerticalSpannedGrid
import com.android.systemui.qs.composefragment.ui.GridAnchor
import com.android.systemui.qs.panels.shared.model.LocalQsStyle
import com.android.systemui.qs.panels.shared.model.LocalQsTweaks
import com.android.systemui.qs.panels.shared.model.QsMediaTileSize
import com.android.systemui.qs.panels.shared.model.QsModuleSlot
import com.android.systemui.qs.panels.shared.model.QsModules
import com.android.systemui.qs.panels.shared.model.SizedTileImpl
import com.android.systemui.qs.panels.shared.model.isBeside
import com.android.systemui.qs.panels.shared.model.remixColumns
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalQsBrightness
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalQsCollapsed
import com.android.systemui.qs.panels.ui.compose.infinitegrid.LocalRemixQsStyle
import com.android.systemui.qs.panels.ui.compose.infinitegrid.PerTileLook
import com.android.systemui.qs.panels.ui.compose.infinitegrid.Tile
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TilePlacementGrid
import com.android.systemui.qs.panels.ui.compose.infinitegrid.tileLook
import com.android.systemui.qs.panels.ui.compose.infinitegrid.tileShapeStyle
import com.android.systemui.qs.panels.ui.viewmodel.BounceableTileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.QuickQuickSettingsViewModel
import com.android.systemui.qs.shared.style.GlassFade
import com.android.systemui.qs.shared.ui.QuickSettings.Elements.toElementKey
import com.android.systemui.res.R

@Composable
fun ContentScope.QuickQuickSettings(
    viewModel: QuickQuickSettingsViewModel,
    modifier: Modifier = Modifier,
    listening: () -> Boolean,
    enableRevealEffect: Boolean = false,
) {
    if (LocalRemixQsStyle.current) {
        CompositionLocalProvider(
            LocalQsCollapsed provides true,
            LocalQsBrightness provides viewModel.brightnessSliderViewModel,
        ) {
            RemixQuickQuickSettings(viewModel, modifier, listening, enableRevealEffect)
        }
        return
    }

    val columns = viewModel.columns
    val sizedTiles = viewModel.tileViewModels
    val tiles = sizedTiles.fastMap { it.tile }
    val squishiness by viewModel.squishinessViewModel.squishiness.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Box(modifier = modifier) {
        GridAnchor()

        val bounceables =
            remember(sizedTiles) { List(sizedTiles.size) { BounceableTileViewModel() } }
        val spans by remember(sizedTiles) { derivedStateOf { sizedTiles.fastMap { it.width } } }
        VerticalSpannedGrid(
            columns = columns,
            columnSpacing = dimensionResource(R.dimen.qs_tile_margin_horizontal),
            rowSpacing = dimensionResource(R.dimen.qs_tile_margin_vertical),
            spans = spans,
            modifier = Modifier.sysuiResTag("qqs_tile_layout"),
            keys = { sizedTiles[it].tile.spec },
        ) { spanIndex, column, isFirstInColumn, isLastInColumn ->
            val it = sizedTiles[spanIndex]
            // The glass is a blur region of the window, which ignores the fade of the element.
            val key = it.tile.spec.toElementKey(enableRevealEffect)
            Element(key, Modifier) {
                GlassFade({ key.currentAlpha() ?: 1f }) {
                    Tile(
                        tile = it.tile,
                        iconOnly = it.isIcon,
                        squishiness = { squishiness },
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
                        tileHapticsViewModelFactory = viewModel.tileHapticsViewModelFactory,
                        // There should be no QuickQuickSettings when the details view is enabled.
                        detailsViewModel = null,
                        isVisible = listening,
                        enableRevealEffect = enableRevealEffect,
                    )
                }
            }
        }
    }

    TileListener(tiles, listening)
}

/**
 * Remix style QQS: the first rows of the first QS page, in the same cells as the expanded panel, so
 * a tile that spans rows, like the player, stays where it is while the panel expands.
 */
@Composable
private fun ContentScope.RemixQuickQuickSettings(
    viewModel: QuickQuickSettingsViewModel,
    modifier: Modifier,
    listening: () -> Boolean,
    enableRevealEffect: Boolean,
) {
    val tweaks = LocalQsTweaks.current
    val theme = LocalQsStyle.current
    val columns = tweaks.remixColumns(theme, viewModel.columns)
    val free = remixFreePlacement()
    val placedTiles by
        remember(viewModel, tweaks, theme, columns, free) {
            derivedStateOf { viewModel.placedTiles(tweaks, theme, columns, free) }
        }
    val tiles = placedTiles.fastMap { it.tile }
    val placements = remember(placedTiles) { placedTiles.fastMap { it.place } }
    val squishiness by viewModel.squishinessViewModel.squishiness.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val look = tileLook(tileShapeStyle())
    val tileHeight = look.height
    // Share the QS spacing so tiles don't shift when the panel expands.
    val columnSpacing =
        tweaks.spacing?.dp ?: look.spacing ?: dimensionResource(R.dimen.qs_tile_margin_horizontal)
    val rowSpacing =
        tweaks.spacing?.dp ?: look.spacing ?: dimensionResource(R.dimen.qs_tile_margin_vertical)
    val rowGap = with(LocalDensity.current) { rowSpacing.roundToPx() }

    Box(modifier = modifier) {
        GridAnchor()

        val bounceables =
            remember(placedTiles) { List(placedTiles.size) { BounceableTileViewModel() } }
        TilePlacementGrid(
            placements = placements,
            columns = columns,
            columnSpacing = columnSpacing,
            rowSpacing = rowSpacing,
            keys = { placedTiles[it].tile.spec },
            // A row that free placement left empty keeps its height, as in the expanded panel.
            emptyRowHeight = if (free) tileHeight else 0.dp,
            modifier = Modifier.sysuiResTag("qqs_tile_layout"),
        ) { index ->
            val placed = placedTiles[index]
            val place = placed.place
            val height = tileHeight * place.rows + rowSpacing * (place.rows - 1)
            // The glass is a blur region of the window, which ignores the fade of the element.
            val key = placed.tile.spec.toElementKey(enableRevealEffect)
            Element(key, Modifier) {
                GlassFade({ key.currentAlpha() ?: 1f }) {
                    val draw = QsModules[placed.tile.spec.spec]?.draw
                    if (draw != null) {
                        draw(
                            QsModuleSlot(
                                columns = place.columns,
                                rows = place.rows,
                                cut = placed.cut,
                                gridColumns = columns,
                                modifier = Modifier.fillMaxWidth().height(height),
                                squishGaps = { rowGap * (place.rows - 1) },
                                squishiness = { squishiness },
                                mediaViewModelFactory = viewModel.mediaViewModelFactory,
                            )
                        )
                    } else {
                        PerTileLook(placed.tile.spec) {
                            Tile(
                                tile = placed.tile,
                                iconOnly = place.columns == 1,
                                squishiness = { squishiness },
                                coroutineScope = scope,
                                bounceableInfo =
                                    bounceables.bounceableInfo(
                                        SizedTileImpl(placed.tile, place.columns),
                                        index = index,
                                        column = place.column,
                                        columns = columns,
                                        isFirstInRow = !placements.isBeside(index, index - 1),
                                        isLastInRow = !placements.isBeside(index, index + 1),
                                        // Icon tiles bounce their content instead of their
                                        // container, and the player does not bounce.
                                        bouncesContainer = { other ->
                                            placements[other].columns > 1 &&
                                                QsModules[tiles[other].spec.spec]?.draw == null
                                        },
                                    ),
                                tileHapticsViewModelFactory = viewModel.tileHapticsViewModelFactory,
                                // There should be no QuickQuickSettings when the details view is
                                // enabled.
                                detailsViewModel = null,
                                isVisible = listening,
                                enableRevealEffect = enableRevealEffect,
                                rows = place.rows,
                                height = height,
                            )
                        }
                    }
                }
            }
        }
    }

    TileListener(tiles, listening)
}

/** Whether the player of the Remix style is in the rows of the collapsed panel. */
@Composable
fun remixPlayerInQqs(viewModel: QuickQuickSettingsViewModel): Boolean {
    if (LocalRemixQsPanel.current?.mediaInGrid != true) return false
    val tweaks = LocalQsTweaks.current
    val theme = LocalQsStyle.current
    val free = remixFreePlacement()
    val shown by
        remember(viewModel, tweaks, theme, free) {
            derivedStateOf {
                val columns = tweaks.remixColumns(theme, viewModel.columns)
                viewModel.placedTiles(tweaks, theme, columns, free).any {
                    it.tile.spec.spec == QsMediaTileSize.TILE_SPEC
                }
            }
        }
    return shown
}
