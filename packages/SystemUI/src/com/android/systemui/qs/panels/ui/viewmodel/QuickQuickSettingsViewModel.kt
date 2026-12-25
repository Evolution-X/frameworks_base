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

import android.view.Display
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.display.data.repository.DisplayTypeRepository
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.media.controls.ui.controller.MediaHierarchyManager.Companion.LOCATION_QQS
import com.android.systemui.media.remedia.ui.compose.MediaUiBehavior
import com.android.systemui.media.remedia.ui.viewmodel.MediaCarouselVisibility
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.qs.panels.data.repository.QSBrightnessSliderSettingsRepository
import com.android.systemui.qs.panels.domain.interactor.QSPaginatedRowsInteractor
import com.android.systemui.qs.panels.domain.interactor.QuickQuickSettingsRowInteractor
import com.android.systemui.qs.panels.shared.model.BrightnessSliderPosition
import com.android.systemui.qs.panels.shared.model.BrightnessSliderVisibility
import com.android.systemui.qs.panels.shared.model.QsStyle
import com.android.systemui.qs.panels.shared.model.QsTweaks
import com.android.systemui.qs.panels.shared.model.SizedTileImpl
import com.android.systemui.qs.panels.shared.model.TilePlacement
import com.android.systemui.qs.panels.shared.model.cellsOf
import com.android.systemui.qs.panels.shared.model.isInGrid
import com.android.systemui.qs.panels.shared.model.packTiles
import com.android.systemui.qs.panels.shared.model.pageTiles
import com.android.systemui.qs.panels.shared.model.paginateTiles
import com.android.systemui.qs.panels.shared.model.placeTiles
import com.android.systemui.qs.panels.shared.model.remixRowsPerPage
import com.android.systemui.qs.panels.shared.model.splitInRowsSequence
import com.android.systemui.qs.pipeline.domain.interactor.CurrentTilesInteractor
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.shade.ShadeDisplayAware
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class QuickQuickSettingsViewModel
@AssistedInject
constructor(
    tilesInteractor: CurrentTilesInteractor,
    qsColumnsViewModelFactory: QSColumnsViewModel.Factory,
    quickQuickSettingsRowInteractor: QuickQuickSettingsRowInteractor,
    mediaInRowInLandscapeViewModelFactory: MediaInRowInLandscapeViewModel.Factory,
    val squishinessViewModel: TileSquishinessViewModel,
    iconTilesViewModel: IconTilesViewModel,
    val tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    brightnessSliderViewModelFactory: BrightnessSliderViewModel.Factory,
    brightnessSliderSettingsRepository: QSBrightnessSliderSettingsRepository,
    @ShadeDisplayAware shadeDisplayTypeRepository: DisplayTypeRepository,
    qsRowsInteractor: QSPaginatedRowsInteractor,
    val mediaViewModelFactory: MediaViewModel.Factory,
) : HydratedActivatable() {

    private val qsColumnsViewModel = qsColumnsViewModelFactory.create(LOCATION_QQS, mediaUiBehavior)
    private val mediaInRowViewModel =
        mediaInRowInLandscapeViewModelFactory.create(LOCATION_QQS, mediaUiBehavior)

    val columns: Int
        get() = qsColumnsViewModel.columns

    private val largeTiles by iconTilesViewModel.largeTiles.hydratedStateOf()

    private val rows: Int
        get() =
            if (mediaInRowViewModel.shouldMediaShowInRow) {
                rowsWithoutMedia * 2
            } else {
                rowsWithoutMedia
            }

    private val rowsWithoutMedia by
        quickQuickSettingsRowInteractor.rows.hydratedStateOf(
            initialValue = quickQuickSettingsRowInteractor.defaultRows
        )

    private val largeTilesSpan: Int
        get() = qsColumnsViewModel.largeSpan

    /** The rows of a page of the expanded panel, which the first rows of this panel come from. */
    private val pageRows by qsRowsInteractor.rows.hydratedStateOf<Int>()

    private val currentTiles by tilesInteractor.currentTiles.hydratedStateOf()

    val tileViewModels by derivedStateOf {
        currentTiles
            .map { SizedTileImpl(TileViewModel(it.tile, it.spec, it.expandable), it.spec.width()) }
            .let { splitInRowsSequence(it, columns).take(rows).toList().flatten() }
    }

    val brightnessSliderViewModel =
        brightnessSliderViewModelFactory.create(supportsMirroring = false)

    val isBrightnessSliderVisible by
        combine(
                shadeDisplayTypeRepository.displayType,
                brightnessSliderSettingsRepository.visibility,
            ) { displayType, visibility ->
                displayType == Display.TYPE_INTERNAL &&
                    visibility == BrightnessSliderVisibility.QS_AND_QQS
            }
            .hydratedStateOf(initialValue = false)

    val isBrightnessSliderAtBottom by
        brightnessSliderSettingsRepository.position
            .map { it == BrightnessSliderPosition.BOTTOM }
            .hydratedStateOf(initialValue = false)

    /** A tile of the collapsed Remix panel, and whether it lost rows to fit there. */
    data class PlacedTile(val tile: TileViewModel, val place: TilePlacement, val cut: Boolean)

    /**
     * The tiles in the first rows of the first Remix QS page, where QS puts them, so they stay in
     * place while the panel expands. [columns] are the columns of the Remix grid. With [free] the
     * tiles are in the cells they were put in.
     */
    fun placedTiles(
        tweaks: QsTweaks,
        theme: QsStyle,
        columns: Int,
        free: Boolean,
    ): List<PlacedTile> {
        val shown = currentTiles.filter { tweaks.isInGrid(it.spec, theme) }
        val cells =
            shown.map {
                tweaks.cellsOf(it.spec.spec, theme, largeTiles.contains(it.spec), largeTilesSpan, columns)
            }
        val places =
            if (free) {
                placeTiles(cells, shown.map { tweaks.tiles[it.spec.spec]?.slot }, columns)
            } else {
                null
            }
        val rowsPerPage = tweaks.remixRowsPerPage(pageRows)
        val pages =
            if (places != null) pageTiles(places, rowsPerPage)
            else paginateTiles(cells, columns, rowsPerPage)
        val page = pages.firstOrNull() ?: return emptyList()
        var pageCells = page.map { cells[it] }
        val first = pageCells.firstOrNull() ?: return emptyList()
        if (rows > 1 && page.size > 1 && first.columns >= columns && first.rows >= rows) {
            pageCells = listOf(first.copy(rows = 1)) + pageCells.drop(1)
        }
        val placed =
            if (places != null) placeTiles(pageCells, page.map { places[it].slot }, columns)
            else packTiles(pageCells, columns)
        return placed.mapIndexedNotNull { index, place ->
            if (place.row >= rows) return@mapIndexedNotNull null
            val tile = shown[page[index]]
            val kept = place.rows.coerceAtMost(rows - place.row)
            PlacedTile(
                TileViewModel(tile.tile, tile.spec, tile.expandable),
                place.copy(rows = kept),
                cut = kept < cells[page[index]].rows,
            )
        }
    }

    override suspend fun onActivated() {
        coroutineScope {
            launch { qsColumnsViewModel.activate() }
            launch { mediaInRowViewModel.activate() }
            launch { brightnessSliderViewModel.activate() }
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(): QuickQuickSettingsViewModel
    }

    private fun TileSpec.width(): Int = if (largeTiles.contains(this)) largeTilesSpan else 1

    companion object {
        /** Behavior of the media carousel in quick quick settings */
        @VisibleForTesting
        val mediaUiBehavior: MediaUiBehavior
            get() =
                MediaUiBehavior(
                    isCarouselDismissible = true,
                    carouselVisibility = MediaCarouselVisibility.WhenAnyCardIsActive,
                )
    }
}
