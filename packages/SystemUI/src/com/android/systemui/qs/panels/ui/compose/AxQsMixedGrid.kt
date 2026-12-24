/*
 * Copyright 2025-2026 AxionOS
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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height as layoutHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.qs.panels.shared.model.AxMediaSurface
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.shared.model.AxQsGridLayout
import com.android.systemui.qs.panels.shared.model.AxQsGridSection
import com.android.systemui.qs.panels.shared.model.AxQsGridValue
import com.android.systemui.qs.panels.shared.model.AxQsLayout
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsVerticalSliderStyle
import com.android.systemui.qs.panels.shared.model.CONNECTIVITY_TILE_SPECS
import com.android.systemui.qs.panels.ui.media.AxMediaPanel
import com.android.systemui.qs.panels.ui.media.nonQsGridMediaHeight
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import com.android.systemui.qs.panels.ui.viewmodel.AxQsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.DetailsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.qs.shared.style.GlassFade
import com.android.systemui.qs.shared.ui.QuickSettings.Elements
import com.android.systemui.qs.shared.ui.QuickSettings.Elements.toElementKey
import com.android.systemui.qs.tiles.ringer.RingerSliderTileContent
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.AudioStreamSliderViewModel

/**
 * The tiles and controls of the modular panel in their grid. It is as high as its content, so that
 * whatever hosts it can scroll it together with what is around it.
 *
 * @param compact whether these are the rows above the notifications of the combined shade
 * @param inset the space that the host already leaves at each side
 */
@Composable
internal fun ContentScope.AxQsMixedGrid(
    tiles: List<TileViewModel>,
    toolbarViewModel: ToolbarViewModel,
    axQsViewModel: AxQsViewModel,
    mediaViewModel: AxMediaViewModel,
    mediaViewModelFactory: MediaViewModel.Factory,
    tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    detailsViewModel: DetailsViewModel,
    brightnessSliderViewModel: BrightnessSliderViewModel,
    volumeSliderViewModel: AudioStreamSliderViewModel,
    compact: Boolean,
    listening: () -> Boolean,
    inset: Dp,
    modifier: Modifier = Modifier,
) {
    val values = LinkedHashMap<String, AxQsGridValue>()
    tiles.forEach { tile -> values[tile.spec.spec] = AxQsGridValue.Tile(tile) }
    AxQsControl.entries.forEach { control -> values[control.id] = AxQsGridValue.Control(control) }
    val layout = if (compact) AxQsLayout.QQS else AxQsLayout.QS
    val controlColumns =
        axQsViewModel.columns(AxQsGridLayout.from(layout, AxQsGridSection.CONTROLS))
    val tileColumns = axQsViewModel.columns(AxQsGridLayout.from(layout, AxQsGridSection.TILES))
    val showTileLabels = axQsViewModel.showTileLabels()
    val controlPositions = axQsViewModel.controlPositions()
    val tileSpecs = tiles.map { it.spec.spec }
    val controlIds =
        axQsViewModel.orderedIds(
            layout = layout,
            section = AxQsGridSection.CONTROLS,
            availableIds = values.keys.toList(),
            defaultIds = tileSpecs,
        )
    val hasTilesCard = AxQsControl.TILES.id in controlIds
    val tileIds =
        axQsViewModel
            .orderedIds(
                layout = AxQsLayout.QS,
                section = AxQsGridSection.TILES,
                availableIds =
                    tileSpecs +
                        AxQsControl.entries.filter { it.canUseTileGrid }.map(AxQsControl::id),
                defaultIds = tileSpecs,
            )
            .filterNot(controlIds.toSet()::contains)
            .takeIf { !compact || hasTilesCard }
            .orEmpty()
    val controlItems: List<AxQsGridItem<AxQsGridValue>> =
        fitAxQsGridItems(
            controlIds.map { id ->
                when (val value = values.getValue(id)) {
                    is AxQsGridValue.Tile ->
                        AxQsGridItem<AxQsGridValue>(
                            id = id,
                            span =
                                axQsViewModel
                                    .span(id, AxQsSpan.TileDefault)
                                    .coerceForControlTile(controlColumns),
                            minSpan = AxQsSpan.ControlTileMin,
                            maxSpan = AxQsSpan.controlTileMax(controlColumns),
                            value = value,
                            position = controlPositions[id],
                        )
                    is AxQsGridValue.Control -> {
                        val spans = value.control.spans(controlColumns)
                        AxQsGridItem<AxQsGridValue>(
                            id = id,
                            span =
                                value.control.coerceSpan(
                                    axQsViewModel.span(id, spans.default),
                                    controlColumns,
                                ),
                            minSpan = spans.min,
                            maxSpan = spans.max,
                            value = value,
                            position = controlPositions[id],
                        )
                    }
                }
            },
            controlColumns,
            if (compact) COMPACT_ROWS else null,
        )
    val tileItems: List<AxQsGridItem<AxQsGridValue>> =
        tileIds.map { id ->
            AxQsGridItem<AxQsGridValue>(
                id = id,
                span = AxQsSpan.TileDefault,
                minSpan = AxQsSpan.TileDefault,
                maxSpan = AxQsSpan.TileDefault,
                value = values.getValue(id),
            )
        }
    val connectivityTiles =
        tiles
            .filter { it.spec.spec in CONNECTIVITY_TILE_SPECS }
            .sortedBy { CONNECTIVITY_TILE_SPECS.indexOf(it.spec.spec) }
            .take(3)
            .takeIf { AxQsControl.CONNECTIVITY.id in controlIds }
            .orEmpty()
    val bluetoothTile = tiles.firstOrNull { it.spec.spec == BLUETOOTH_TILE_SPEC }
    val visibleTiles =
        ((controlItems + tileItems).mapNotNull { (it.value as? AxQsGridValue.Tile)?.viewModel } +
                connectivityTiles)
            .distinct()

    val tileContent: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit = { item ->
        (item.value as? AxQsGridValue.Tile)?.let { value ->
            // The same element in both panels of the combined shade, so that a tile moves from its
            // place in one to its place in the other.
            val key = value.viewModel.spec.toElementKey(enableRevealEffect = false)
            Element(key, Modifier.fillMaxSize()) {
                GlassFade({ key.currentAlpha() ?: 1f }) {
                    this@AxQsMixedGrid.AxLiveTile(
                        tile = value.viewModel,
                        item = item,
                        listening = listening,
                        detailsViewModel = detailsViewModel.takeUnless { compact },
                        tileHapticsViewModelFactory = tileHapticsViewModelFactory,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
    val itemContent: @Composable (AxQsGridItem<AxQsGridValue>) -> Unit = { item ->
        when (val value = item.value) {
            is AxQsGridValue.Tile -> tileContent(item)
            is AxQsGridValue.Control -> {
                val key = CONTROL_ELEMENTS.getValue(value.control)
                Element(key, Modifier.fillMaxSize()) {
                    GlassFade({ key.currentAlpha() ?: 1f }) {
                        AxLiveControl(
                            control = value.control,
                            span = item.span,
                            mediaViewModel = mediaViewModel,
                            mediaViewModelFactory = mediaViewModelFactory,
                            brightnessSliderViewModel = brightnessSliderViewModel,
                            volumeSliderViewModel = volumeSliderViewModel,
                            verticalSliderStyle = axQsViewModel.verticalSliderStyle(value.control),
                            connectivityTiles = connectivityTiles,
                            onDevicesClick = { bluetoothTile?.mainClick(null) },
                            tilesCard = { ModularTilesCard(tileItems, content = tileContent) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }

    val look = LocalModularQsLook.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val sidePadding =
            ((maxWidth + inset * 2) * look.sidePaddingFraction - inset).coerceAtLeast(0.dp)
        val gridWidth = (maxWidth - sidePadding * 2).coerceAtLeast(0.dp)
        val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
        val circleCells =
            useAxQsCircleCells(
                gridWidth = gridWidth,
                tileColumns = tileColumns,
                spacing = spacing,
                allowCircles = controlColumns == tileColumns,
            )
        val rowHeight =
            if (circleCells) axQsGridCellWidth(gridWidth, controlColumns, spacing) / look.cellAspect
            else AxTileDefaults.TileHeight * LocalTileScale.current
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = sidePadding),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            if (!compact) {
                ModularQsToolbar(toolbarViewModel)
                // The media control in the grid takes over when it was added to it.
                if (
                    AxQsControl.MEDIA.id !in controlIds &&
                        listening() &&
                        mediaViewModel.hasVisibleSessions(AxMediaSurface.CONTROL)
                ) {
                    AxMediaPanel(
                        viewModel = mediaViewModel,
                        span = AxQsSpan(controlColumns, 2),
                        mediaViewModelFactory = mediaViewModelFactory,
                        modifier = Modifier.fillMaxWidth().layoutHeight(nonQsGridMediaHeight),
                    )
                }
            }
            if (controlItems.isNotEmpty()) {
                AxQsGrid(
                    items = controlItems,
                    columns = controlColumns,
                    rowHeight = rowHeight,
                    spacing = spacing,
                    modifier = Modifier.fillMaxWidth(),
                    content = itemContent,
                )
            }
            if (tileItems.isNotEmpty() && !hasTilesCard) {
                AxQsTileGrid(
                    items = tileItems,
                    columns = tileColumns,
                    rows = axQsViewModel.style.tileRows,
                    spacing = spacing,
                    showLabels = showTileLabels,
                    circleCells = circleCells,
                    modifier = Modifier.fillMaxWidth(),
                    content = itemContent,
                    label = { item ->
                        (item.value as? AxQsGridValue.Tile)?.let { AxTileGridLabel(it.viewModel) }
                    },
                )
            }
        }
    }

    val tilesListening = listening()
    DisposableEffect(visibleTiles, tilesListening) {
        val token = Any()
        if (tilesListening) {
            visibleTiles.forEach { it.startListening(token) }
        }
        onDispose {
            if (tilesListening) {
                visibleTiles.forEach { it.stopListening(token) }
            }
        }
    }
}

@Composable
private fun ContentScope.AxLiveTile(
    tile: TileViewModel,
    item: AxQsGridItem<AxQsGridValue>,
    listening: () -> Boolean,
    detailsViewModel: DetailsViewModel?,
    tileHapticsViewModelFactory: TileHapticsViewModel.Factory,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val shapeOverride =
            when {
                item.span.rows == 1 -> LocalModularQsLook.current.pillShape
                else -> LocalModularQsLook.current.cardShape
            }
        this@AxLiveTile.AxTile(
            tile = tile,
            iconOnly = item.span.columns == 1,
            span = item.span,
            fillHeight = true,
            compactIconSize = axQsTileIconSize(minOf(maxWidth, maxHeight)),
            tileShapeOverride = shapeOverride,
            squishiness = { 1f },
            coroutineScope = coroutineScope,
            bounceableInfo = null,
            tileHapticsViewModelFactory = tileHapticsViewModelFactory,
            interactionSource = null,
            modifier = Modifier.fillMaxSize(),
            isVisible = listening,
            detailsViewModel = detailsViewModel,
        )
    }
}

@Composable
private fun AxLiveControl(
    control: AxQsControl,
    span: AxQsSpan,
    mediaViewModel: AxMediaViewModel,
    mediaViewModelFactory: MediaViewModel.Factory,
    brightnessSliderViewModel: BrightnessSliderViewModel,
    volumeSliderViewModel: AudioStreamSliderViewModel,
    verticalSliderStyle: AxQsVerticalSliderStyle,
    connectivityTiles: List<TileViewModel>,
    onDevicesClick: () -> Unit,
    tilesCard: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        when (control) {
            AxQsControl.BRIGHTNESS,
            AxQsControl.BRIGHTNESS_HORIZONTAL ->
                AxQsBrightnessControl(
                    vertical = control.isVerticalSlider,
                    verticalStyle = verticalSliderStyle,
                    viewModel = brightnessSliderViewModel,
                    // The panel of the scenes has no entrance of its own.
                    entranceProgress = { 1f },
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.VOLUME,
            AxQsControl.VOLUME_HORIZONTAL ->
                AxQsVolumeControl(
                    vertical = control.isVerticalSlider,
                    verticalStyle = verticalSliderStyle,
                    viewModel = volumeSliderViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.AUTO_BRIGHTNESS ->
                AxQsBrightnessButton(
                    viewModel = brightnessSliderViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.VOLUME_MUTE ->
                AxQsVolumeMuteButton(
                    viewModel = volumeSliderViewModel,
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.DARK_MODE -> AxQsDarkModeButton(modifier = Modifier.fillMaxSize())
            AxQsControl.SOUND_MODE -> AxQsSoundModeButton(modifier = Modifier.fillMaxSize())
            AxQsControl.CONNECTIVITY ->
                ModularConnectivityCard(connectivityTiles, Modifier.fillMaxSize())
            AxQsControl.DEVICES -> ModularDevicesPill(onDevicesClick, Modifier.fillMaxSize())
            AxQsControl.TILES -> tilesCard()
            AxQsControl.RINGER ->
                RingerSliderTileContent(
                    shape = axQsControlShape(AxQsControl.RINGER, span),
                    modifier = Modifier.fillMaxSize(),
                )
            AxQsControl.MEDIA ->
                AxMediaPanel(
                    viewModel = mediaViewModel,
                    span = span,
                    mediaViewModelFactory = mediaViewModelFactory,
                    modifier =
                        Modifier.fillMaxSize().modularSurface(axQsControlShape(control, span)),
                    showPlaceholder = true,
                )
        }
    }
}

@Composable
private fun AxTileGridLabel(tile: TileViewModel) {
    val state by tile.state.collectAsStateWithLifecycle(initialValue = tile.currentState)
    Text(
        text = state.label?.toString().orEmpty(),
        color = ModularQsColors.onPanel(),
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

private const val COMPACT_ROWS = 2

private val CONTROL_ELEMENTS =
    AxQsControl.entries.associateWith { control ->
        if (control == AxQsControl.BRIGHTNESS) Elements.BrightnessSlider
        else ElementKey("ModularQs-${control.id}")
    }
