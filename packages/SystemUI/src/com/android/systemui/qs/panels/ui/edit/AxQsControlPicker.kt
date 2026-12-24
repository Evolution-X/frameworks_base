/*
 * Copyright (C) 2025-2026 AxionOS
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

package com.android.systemui.qs.panels.ui.edit

import android.content.Context
import android.service.quicksettings.Tile.STATE_INACTIVE
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.android.systemui.common.ui.compose.load
import com.android.systemui.qs.panels.shared.model.AxQsControl
import com.android.systemui.qs.panels.shared.model.AxQsSpan
import com.android.systemui.qs.panels.shared.model.AxQsVerticalSliderStyle
import com.android.systemui.qs.panels.ui.compose.AxLargeTileContent
import com.android.systemui.qs.panels.ui.compose.LocalModularQsLook
import com.android.systemui.common.ui.compose.PagerDots
import com.android.systemui.qs.panels.ui.compose.AxTileDefaults
import com.android.systemui.qs.panels.ui.compose.AxTileColorsDefaults
import com.android.systemui.qs.panels.ui.compose.LocalTileScale
import com.android.systemui.qs.panels.ui.compose.axQsControlShape
import com.android.systemui.qs.panels.ui.compose.axQsGridCellWidth
import com.android.systemui.qs.panels.ui.compose.infinitegrid.CommonTileDefaults
import com.android.systemui.qs.panels.ui.compose.infinitegrid.SmallTileContent
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileColors
import com.android.systemui.qs.panels.ui.compose.useAxQsCircleCells
import com.android.systemui.qs.panels.ui.viewmodel.EditTileViewModel
import com.android.systemui.qs.shared.model.CategoryAndName
import com.android.systemui.qs.shared.model.TileCategory
import com.android.systemui.qs.shared.model.groupAndSort
import com.android.systemui.res.R
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
private fun axString(resName: String, fallback: String): String {
    val context = LocalContext.current
    val id = remember(resName) { context.resources.getIdentifier(resName, "string", context.packageName) }
    return if (id != 0) stringResource(id) else fallback
}

internal sealed interface AxAddItem : CategoryAndName {
    val id: String
    val label: String
    val isAdded: Boolean

    data class Tile(val viewModel: EditTileViewModel, override val isAdded: Boolean) : AxAddItem {
        override val id = viewModel.tileSpec.spec
        override val label = viewModel.label.text
        override val category = viewModel.category
    }

    data class Control(
        val control: AxQsControl,
        override val label: String,
        override val isAdded: Boolean,
    ) : AxAddItem {
        override val id = control.id
        override val category = TileCategory.UTILITIES
    }

    override val name: String
        get() = label
}

@Composable
internal fun AxAvailableControls(
    allTiles: List<EditTileViewModel>,
    currentIds: Set<String>,
    controlColumns: Int,
    tileColumns: Int,
    verticalSliderStyle: (AxQsControl) -> AxQsVerticalSliderStyle,
    onVerticalSliderStyleChanged: (AxQsControl, AxQsVerticalSliderStyle) -> Unit,
    controlPreview: @Composable (AxQsControl, AxQsSpan, AxQsVerticalSliderStyle) -> Unit,
    canAdd: (AxAddItem) -> Boolean,
    onAdd: (AxAddItem) -> Unit,
    settings: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val controls: List<AxAddItem> =
        listOf(
                AxQsControl.BRIGHTNESS_HORIZONTAL to
                    axString("ax_qs_brightness_horizontal", "Brightness (Horizontal)"),
                AxQsControl.VOLUME_HORIZONTAL to
                    axString("ax_qs_volume_horizontal", "Volume (Horizontal)"),
                AxQsControl.AUTO_BRIGHTNESS to
                    axString("ax_qs_auto_brightness", "Auto brightness"),
                AxQsControl.VOLUME_MUTE to
                    axString("ax_qs_volume_mute", "Mute volume"),
                AxQsControl.RINGER to
                    stringResource(R.string.volume_ringer_mode),
                AxQsControl.BRIGHTNESS to
                    axString("ax_qs_brightness_vertical", "Brightness"),
                AxQsControl.VOLUME to
                    axString("ax_qs_volume_vertical", "Volume"),
                AxQsControl.MEDIA to
                    axString("ax_qs_media", "Media player"),
                AxQsControl.DARK_MODE to
                    stringResource(R.string.quick_settings_ui_mode_night_label),
                AxQsControl.SOUND_MODE to stringResource(R.string.volume_ringer_mode),
                AxQsControl.CONNECTIVITY to stringResource(R.string.modular_qs_connectivity),
                AxQsControl.DEVICES to stringResource(R.string.modular_qs_devices),
                AxQsControl.TILES to stringResource(R.string.modular_qs_tiles),
            )
            .map { (control, label) -> AxAddItem.Control(control, label, control.id in currentIds) }
    val tiles: List<AxAddItem> = allTiles.map { AxAddItem.Tile(it, it.tileSpec.spec in currentIds) }
    val tileGroups = remember(tiles) { groupAndSort(tiles).entries.toList() }
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    PreferenceGroup(modifier = modifier.fillMaxWidth(), spacing = 2.dp) {
        settings?.let { settingsContent ->
            item { AxPickerSettingsCard(settingsContent) }
        }
        item {
            AxAvailableItemGroup(
                title = axString("ax_qs_controls", "Controls"),
                iconId = TileCategory.UTILITIES.iconId,
                items = controls,
                columns = controlColumns,
                verticalSliderStyle = verticalSliderStyle,
                onVerticalSliderStyleChanged = onVerticalSliderStyleChanged,
                spacing = spacing,
                controlPreview = controlPreview,
                canAdd = canAdd,
                onAdd = onAdd,
            )
        }
        tileGroups.forEach { (category, items) ->
            item {
                AxAvailableItemGroup(
                    title = category.label.load().orEmpty(),
                    iconId = category.iconId,
                    items = items,
                    columns = tileColumns,
                    verticalSliderStyle = verticalSliderStyle,
                    onVerticalSliderStyleChanged = onVerticalSliderStyleChanged,
                    spacing = spacing,
                    controlPreview = controlPreview,
                    canAdd = canAdd,
                    onAdd = onAdd,
                )
            }
        }
    }
}

@Composable
private fun AxPickerSettingsCard(settings: @Composable () -> Unit) {
    AxEditContainerCard(
        contentPadding = 16.dp,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AvailableItemHeader(
            title = axString("qs_edit_settings", "Settings"),
            iconId = R.drawable.ic_settings,
        )
        settings()
    }
}

@Composable
private fun AxAvailableItemGroup(
    title: String,
    iconId: Int,
    items: List<AxAddItem>,
    columns: Int,
    verticalSliderStyle: (AxQsControl) -> AxQsVerticalSliderStyle,
    onVerticalSliderStyleChanged: (AxQsControl, AxQsVerticalSliderStyle) -> Unit,
    spacing: Dp,
    controlPreview: @Composable (AxQsControl, AxQsSpan, AxQsVerticalSliderStyle) -> Unit,
    canAdd: (AxAddItem) -> Boolean,
    onAdd: (AxAddItem) -> Unit,
) {
    AxEditContainerCard(
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AvailableItemHeader(
            title = title,
            iconId = iconId,
            modifier =
                Modifier.padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = 16.dp,
                ),
        )
        val rows = packAvailableItems(items, columns)
        val centerRows = items.firstOrNull() is AxAddItem.Control
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
        ) {
            val cellWidth = axQsGridCellWidth(maxWidth, columns, spacing)
            val aospTileHeight = AxTileDefaults.TileHeight * LocalTileScale.current
            val circleCells =
                useAxQsCircleCells(
                    gridWidth = maxWidth,
                    tileColumns = columns,
                    spacing = spacing,
                    allowCircles = items.firstOrNull() is AxAddItem.Tile,
                )
            val itemRowHeight = if (circleCells) cellWidth else aospTileHeight
            Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.spacedBy(
                                spacing,
                                if (centerRows) {
                                    Alignment.CenterHorizontally
                                } else {
                                    Alignment.Start
                                },
                            ),
                    ) {
                        row.forEach { item ->
                            val span = item.pickerSpan(columns)
                            AxAddItemCell(
                                item = item,
                                span = span,
                                rowHeight = itemRowHeight,
                                circleCells = circleCells,
                                verticalSliderStyle = verticalSliderStyle,
                                onVerticalSliderStyleChanged = onVerticalSliderStyleChanged,
                                controlPreview = controlPreview,
                                canAdd = canAdd(item),
                                onAdd = onAdd,
                                modifier =
                                    Modifier.width(
                                        cellWidth * span.columns + spacing * (span.columns - 1)
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AxEditContainerCard(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 0.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(
                    MaterialTheme.colorScheme.surface.copy(alpha = .32f),
                    preferenceShape(LocalPreferencePosition.current),
                )
                .padding(contentPadding),
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

@Composable
private fun AvailableItemHeader(title: String, iconId: Int, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconId),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun VerticalSliderStylePager(
    control: AxQsControl,
    span: AxQsSpan,
    selectedStyle: AxQsVerticalSliderStyle,
    onStyleSelected: (AxQsVerticalSliderStyle) -> Unit,
    controlPreview: @Composable (AxQsControl, AxQsSpan, AxQsVerticalSliderStyle) -> Unit,
    canAdd: Boolean,
    canChangeStyle: Boolean,
    clickLabel: String,
    onAdd: () -> Unit,
    previewHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val styles = AxQsVerticalSliderStyle.entries
    val pagerState = rememberPagerState(initialPage = selectedStyle.ordinal) { styles.size }
    val currentStyle = rememberUpdatedState(selectedStyle)
    val currentCanChangeStyle = rememberUpdatedState(canChangeStyle)
    LaunchedEffect(selectedStyle) {
        if (!pagerState.isScrollInProgress && pagerState.settledPage != selectedStyle.ordinal) {
            pagerState.scrollToPage(selectedStyle.ordinal)
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .map(styles::get)
            .distinctUntilChanged()
            .collect { style ->
                if (currentCanChangeStyle.value && style != currentStyle.value) {
                    onStyleSelected(style)
                }
            }
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(CommonTileDefaults.StartPadding),
    ) {
        Box(Modifier.fillMaxWidth().height(previewHeight)) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                key = styles::get,
                overscrollEffect = null,
                userScrollEnabled = canChangeStyle,
            ) { page ->
                val style = styles[page]
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                        controlPreview(control, span, style)
                    }
                    Box(
                        Modifier.fillMaxSize()
                            .clip(axQsControlShape(control, span, style))
                            .clickable(
                                enabled = canAdd,
                                onClickLabel = clickLabel,
                                role = Role.Button,
                                onClick = onAdd,
                            )
                    )
                }
            }
            AxAddItemBadge(Modifier.align(Alignment.TopEnd))
        }
        PagerDots(
            pagerState = pagerState,
            activeColor = MaterialTheme.colorScheme.primary,
            nonActiveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
            showArrows = false,
        )
    }
}

@Composable
private fun BoxScope.AxAddItemBadge(modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier.size(24.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun AxAddItemCell(
    item: AxAddItem,
    span: AxQsSpan,
    rowHeight: Dp,
    verticalSliderStyle: (AxQsControl) -> AxQsVerticalSliderStyle,
    onVerticalSliderStyleChanged: (AxQsControl, AxQsVerticalSliderStyle) -> Unit,
    controlPreview: @Composable (AxQsControl, AxQsSpan, AxQsVerticalSliderStyle) -> Unit,
    canAdd: Boolean,
    onAdd: (AxAddItem) -> Unit,
    circleCells: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val clickLabel =
        stringResource(R.string.accessibility_qs_edit_named_tile_add_action, item.label)
    val addedDescription =
        if (item.isAdded) {
            stringResource(R.string.accessibility_qs_edit_tile_already_added)
        } else {
            null
        }
    val fullDescription =
        if (!item.isAdded && !canAdd) {
            if (item is AxAddItem.Control) {
                axString("ax_qs_control_grid_full", "Controls grid full")
            } else {
                axString("ax_qs_tile_grid_full", "Tiles grid full")
            }
        } else {
            null
        }
    val spacing = AxTileDefaults.TileSpacing * LocalTileScale.current
    val previewHeight = rowHeight * span.rows + spacing * (span.rows - 1)
    val verticalSlider = item is AxAddItem.Control && item.control.isVerticalSlider
    val sliderStyle =
        (item as? AxAddItem.Control)?.control?.let(verticalSliderStyle)
            ?: AxQsVerticalSliderStyle.M3_EXPRESSIVE
    val previewShape =
        when (item) {
            is AxAddItem.Tile -> RoundedCornerShape(CommonTileDefaults.InactiveTileCornerRadius)
            is AxAddItem.Control ->
                axQsControlShape(item.control, span, sliderStyle)
        }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement =
            Arrangement.spacedBy(CommonTileDefaults.StartPadding, Alignment.Top),
        modifier =
            modifier
                .graphicsLayer { alpha = if (item.isAdded || !canAdd) .38f else 1f }
                .semantics(mergeDescendants = true) {
                    if (addedDescription != null) stateDescription = addedDescription
                    if (fullDescription != null) stateDescription = fullDescription
                },
    ) {
        if (item is AxAddItem.Control && verticalSlider) {
            VerticalSliderStylePager(
                control = item.control,
                span = span,
                selectedStyle = sliderStyle,
                onStyleSelected = { style ->
                    onVerticalSliderStyleChanged(item.control, style)
                },
                controlPreview = controlPreview,
                canAdd = !item.isAdded && canAdd,
                canChangeStyle = !item.isAdded,
                clickLabel = clickLabel,
                onAdd = { onAdd(item) },
                previewHeight = previewHeight,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Box(modifier = Modifier.fillMaxWidth().height(previewHeight)) {
                Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                    when (item) {
                        is AxAddItem.Tile ->
                            AxQsEditTile(
                                tile = item.viewModel,
                                span = AxQsSpan.TileDefault,
                                circleCells = circleCells,
                                modifier = Modifier.fillMaxSize(),
                            )
                        is AxAddItem.Control ->
                            controlPreview(item.control, span, sliderStyle)
                    }
                }
                Box(
                    modifier =
                        Modifier.fillMaxSize()
                            .zIndex(1f)
                            .clip(previewShape)
                            .clickable(
                                enabled = !item.isAdded && canAdd,
                                onClickLabel = clickLabel,
                                role = Role.Button,
                            ) {
                                onAdd(item)
                            }
                )
                AxAddItemBadge(Modifier.align(Alignment.TopEnd))
            }
        }
        Text(
            text = item.label,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun AxAddItem.pickerSpan(columns: Int): AxQsSpan {
    return when (this) {
        is AxAddItem.Tile -> AxQsSpan.TileDefault
        is AxAddItem.Control -> {
            val span =
                if (control == AxQsControl.RINGER) {
                    AxQsSpan.TileWideDefault
                } else {
                    control.spans(columns).default
                }
            span.copy(columns = span.columns.coerceAtMost(columns))
        }
    }
}

private fun packAvailableItems(items: List<AxAddItem>, columns: Int): List<List<AxAddItem>> =
    buildList {
        var row = mutableListOf<AxAddItem>()
        var usedColumns = 0
        var rowSpan = 0
        items.forEach { item ->
            val span = item.pickerSpan(columns)
            if (
                row.isNotEmpty() &&
                    (usedColumns + span.columns > columns || rowSpan != span.rows)
            ) {
                add(row)
                row = mutableListOf()
                usedColumns = 0
            }
            row.add(item)
            usedColumns += span.columns
            rowSpan = span.rows
        }
        if (row.isNotEmpty()) add(row)
    }

@Composable
fun AxQsEditTile(
    tile: EditTileViewModel,
    span: AxQsSpan,
    circleCells: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = AxTileColorsDefaults.inactiveTileColors()
    val shape =
        when {
            circleCells && span == AxQsSpan.TileDefault -> CircleShape
            span.columns > 1 && span.rows == 1 -> CircleShape
            span.rows > 1 -> LocalModularQsLook.current.cardShape
            else -> RoundedCornerShape(CommonTileDefaults.InactiveTileCornerRadius)
        }
    BoxWithConstraints(
        modifier = modifier.clip(shape).background(colors.background),
        contentAlignment = Alignment.Center,
    ) {
        val compactIconSize = AxTileDefaults.IconSize * LocalTileScale.current
        AnimatedContent(
            targetState = span.columns == 1,
            label = "AxQsEditTileLayout",
            contentAlignment = Alignment.Center,
        ) { compact ->
            if (compact) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier =
                            Modifier.size(AxTileDefaults.LargeIconContainerSize * LocalTileScale.current)
                                .background(colors.iconBackground, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        SmallTileContent(
                            iconProvider = { tile.icon },
                            color = colors.icon,
                            size = { compactIconSize },
                        )
                    }
                    if (span.rows > 1) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = tile.label,
                            color = colors.label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                AxLargeTileContent(
                    label = tile.label.text,
                    secondaryLabel = tile.appName?.text,
                    iconProvider = { tile.icon },
                    sideDrawable = null,
                    colors = colors,
                    squishiness = { 1f },
                    tileState = STATE_INACTIVE,
                    span = span,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
