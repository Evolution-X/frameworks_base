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

package com.android.systemui.qs.panels.ui.viewmodel

import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.lifecycle.Hydrator
import com.android.systemui.media.controls.ui.controller.MediaHierarchyManager.Companion.LOCATION_QS
import com.android.systemui.qs.panels.domain.interactor.QsShadeComponentsInteractor
import com.android.systemui.qs.panels.shared.model.QsStyle
import com.android.systemui.qs.panels.shared.model.QsTweaks
import com.android.systemui.qs.panels.shared.model.SizedTileImpl
import com.android.systemui.qs.panels.shared.model.TileCells
import com.android.systemui.qs.panels.shared.model.TilePlacement
import com.android.systemui.qs.panels.shared.model.cellsOf
import com.android.systemui.qs.panels.shared.model.isInGrid
import com.android.systemui.qs.panels.shared.model.packPages
import com.android.systemui.qs.panels.shared.model.pageTiles
import com.android.systemui.qs.panels.shared.model.paginateTiles
import com.android.systemui.qs.panels.shared.model.placeTiles
import com.android.systemui.qs.panels.shared.model.remixColumns
import com.android.systemui.qs.panels.ui.compose.infinitegrid.EditModeLayoutTab
import com.android.systemui.qs.panels.ui.compose.infinitegrid.EditModeTabs
import com.android.systemui.qs.panels.ui.dialog.QSResetDialogDelegate
import com.android.systemui.qs.panels.ui.viewmodel.PaginatableViewModel.Companion.splitInRows
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.ui.viewmodel.QuickSettingsContainerViewModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

class InfiniteGridViewModel
@AssistedInject
constructor(
    dynamicIconTilesViewModelFactory: DynamicIconTilesViewModel.Factory,
    val columnsWithMediaViewModelFactory: QSColumnsViewModel.Factory,
    val squishinessViewModel: TileSquishinessViewModel,
    val snapshotViewModelFactory: InfiniteGridSnapshotViewModel.Factory,
    val resetDialogDelegateFactory: QSResetDialogDelegate.Factory,
    val editTopBarActionsViewModelFactory: EditTopBarActionsViewModel.Factory,
    val editModeLayoutTabViewModelFactory: EditModeLayoutTabViewModel.Factory,
    val editModeLayoutTabComposer: EditModeLayoutTab,
    val editModeTabsComposer: EditModeTabs,
    qsShadeComponentsInteractor: QsShadeComponentsInteractor,
) : ExclusiveActivatable(), PaginatableViewModel {
    private val hydrator = Hydrator("InfiniteGridViewModel.hydrator")

    val isLayoutModeEnabled: Boolean by
        hydrator.hydratedStateOf(
            initialValue = false,
            source = qsShadeComponentsInteractor.isLayoutModeEnabled,
        )

    val iconTilesViewModel = dynamicIconTilesViewModelFactory.create()
    val columnsWithMediaViewModel =
        columnsWithMediaViewModelFactory.create(
            LOCATION_QS,
            QuickSettingsContainerViewModel.mediaUiBehavior,
        )

    override val pageKeys: Array<Any>
        get() =
            arrayOf(
                columnsWithMediaViewModel.columns,
                columnsWithMediaViewModel.largeSpan,
                iconTilesViewModel.largeTilesState.value,
            )

    override fun splitIntoPages(tiles: List<TileViewModel>, rows: Int): List<List<TileViewModel>> {
        return splitInRows(
                tiles.map { SizedTileImpl(it, widthOf(it.spec)) },
                columnsWithMediaViewModel.columns,
            )
            .chunked(rows)
            .map { it.flatten().map { it.tile } }
    }

    /**
     * The pages of the Remix grid. A tile can take several rows and columns, so the pages are cut
     * by cells and not by rows of tiles. With [free] the tiles stay in the cells they were put in.
     */
    fun splitIntoRemixPages(
        tiles: List<TileViewModel>,
        rows: Int,
        theme: QsStyle,
        tweaks: QsTweaks,
        free: Boolean,
    ): List<List<TileViewModel>> {
        val shown = tiles.filter { tweaks.isInGrid(it.spec, theme) }
        val pages =
            if (free) {
                pageTiles(placeFreely(shown, theme, tweaks), rows)
            } else {
                paginateTiles(remixCells(shown, theme, tweaks), remixColumns(theme, tweaks), rows)
            }
        return pages.map { page -> page.map { shown[it] } }
    }

    /** Where each tile of the Remix grid is, with the rows of its pages under each other. */
    fun remixPlaces(
        tiles: List<TileViewModel>,
        rows: Int,
        theme: QsStyle,
        tweaks: QsTweaks,
        free: Boolean,
    ): Map<TileSpec, TilePlacement> {
        val shown = tiles.filter { tweaks.isInGrid(it.spec, theme) }
        val places =
            if (free) {
                placeFreely(shown, theme, tweaks)
            } else {
                packPages(remixCells(shown, theme, tweaks), remixColumns(theme, tweaks), rows)
            }
        return shown.map { it.spec }.zip(places).toMap()
    }

    private fun placeFreely(tiles: List<TileViewModel>, theme: QsStyle, tweaks: QsTweaks) =
        placeTiles(
            remixCells(tiles, theme, tweaks),
            tiles.map { tweaks.tiles[it.spec.spec]?.slot },
            remixColumns(theme, tweaks),
        )

    private fun remixColumns(theme: QsStyle, tweaks: QsTweaks): Int =
        tweaks.remixColumns(theme, columnsWithMediaViewModel.columns)

    private fun remixCells(
        tiles: List<TileViewModel>,
        theme: QsStyle,
        tweaks: QsTweaks,
    ): List<TileCells> {
        val columns = remixColumns(theme, tweaks)
        val largeTiles = iconTilesViewModel.largeTilesState.value
        return tiles.map {
            tweaks.cellsOf(
                spec = it.spec.spec,
                theme = theme,
                isLarge = largeTiles.contains(it.spec),
                largeSpan = columnsWithMediaViewModel.largeSpan,
                columns = columns,
            )
        }
    }

    private fun widthOf(spec: TileSpec): Int {
        return if (iconTilesViewModel.largeTilesState.value.contains(spec))
            columnsWithMediaViewModel.largeSpan
        else 1
    }

    override suspend fun onActivated(): Nothing {
        coroutineScope {
            launch { iconTilesViewModel.activate() }
            launch { columnsWithMediaViewModel.activate() }
            launch { hydrator.activate() }
            awaitCancellation()
        }
    }

    @AssistedFactory
    interface Factory : PaginatableViewModel.Factory {
        override fun create(): InfiniteGridViewModel
    }
}
