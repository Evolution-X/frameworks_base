/*
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import android.service.quicksettings.Tile.STATE_ACTIVE
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.systemui.common.ui.compose.PagerDots
import com.android.systemui.qs.panels.shared.model.AxQsGridItem
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toIconProvider
import com.android.systemui.qs.panels.ui.viewmodel.toUiState
import com.android.systemui.res.R

/** The background of a card with something in it that has a background of its own. */
@Composable
private fun Modifier.modularCard(shape: Shape): Modifier =
    modularSurface(shape).clip(shape).background(ModularQsColors.surface())

/** Stands in for a control in the editor where the real one would be too small to make out. */
@Composable
internal fun ModularControlLabel(
    icon: ImageVector,
    label: String,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().modularCard(shape).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(AxTileDefaults.LargeIconSize),
        )
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Opens the Bluetooth devices. It does nothing without [onClick]. */
@Composable
internal fun ModularDevicesPill(onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val look = LocalModularQsLook.current
    val scale = LocalTileScale.current
    Row(
        modifier =
            modifier
                .fillMaxSize()
                .modularCard(look.pillShape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(start = look.pillStartPadding * scale, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(AxTileDefaults.PillLabelSpacing * scale),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier.size(look.pillIconContainer * scale)
                    .background(ModularQsColors.chip(), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_coloros_my_devices),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(look.pillIconContainer * scale * 0.6f),
            )
        }
        Text(
            text = stringResource(R.string.modular_qs_devices),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A card with one row for every one of [tiles]. */
@Composable
internal fun ModularConnectivityCard(tiles: List<TileViewModel>, modifier: Modifier = Modifier) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .modularCard(LocalModularQsLook.current.cardShape)
                .padding(vertical = 6.dp)
    ) {
        tiles.forEach { ConnectivityRow(it, Modifier.weight(1f)) }
    }
}

@Composable
private fun ConnectivityRow(tile: TileViewModel, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val uiState by
        produceState(tile.currentState.toUiState(resources), tile, resources) {
            tile.state.collect { value = it.toUiState(resources) }
        }
    val icon by
        produceState(tile.currentState.toIconProvider(), tile) {
            tile.state.collect { value = it.toIconProvider() }
        }
    val isActive = uiState.visualState == STATE_ACTIVE
    val base =
        if (isActive) AxTileColorsDefaults.activeTileColors()
        else AxTileColorsDefaults.inactiveTileColors()
    val colors =
        if (isActive) ModularQsColors.accented(tile.spec.spec, base, isSmall = false) else base
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val iconSize =
            minOf(LocalModularQsLook.current.pillIconContainer, maxHeight - 8.dp)
                .coerceAtLeast(0.dp)
        Row(
            modifier =
                Modifier.fillMaxSize()
                    .combinedClickable(
                        onClick = {
                            if (uiState.handlesToggleClick) tile.toggleClick()
                            else tile.mainClick(null)
                        },
                        onLongClick = {
                            if (uiState.handlesToggleClick) tile.mainClick(null)
                            else tile.settingsClick(null)
                        },
                    )
                    .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier.size(iconSize).background(colors.iconBackground, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                ModularTileIcon(
                    spec = tile.spec.spec,
                    active = isActive,
                    iconProvider = { getAxTileIcon(icon) },
                    color = colors.icon,
                    size = { iconSize * 0.55f },
                )
            }
            Column {
                Text(
                    text = uiState.label,
                    color = colors.label,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (uiState.secondaryLabel.isNotBlank()) {
                    Text(
                        text = uiState.secondaryLabel,
                        color = colors.secondaryLabel.copy(alpha = .65f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** The tile grid as a card with pages of small circles, as many rows as fit its height. */
@Composable
internal fun <T> ModularTilesCard(
    items: List<AxQsGridItem<T>>,
    modifier: Modifier = Modifier,
    content: @Composable (AxQsGridItem<T>) -> Unit,
) {
    val look = LocalModularQsLook.current
    BoxWithConstraints(modifier.fillMaxSize().modularCard(look.cardShape)) {
        val size = minOf(look.cardTileSize, maxHeight - CardPadding * 2).coerceAtLeast(0.dp)
        val columns = look.cardTileColumns
        val rows =
            ((maxHeight - CardPadding * 2 - DotsHeight + CardGap) / (size + CardGap))
                .toInt()
                .coerceAtLeast(1)
        val pages =
            remember(items, columns, rows) {
                items.chunked(columns * rows).ifEmpty { listOf(emptyList()) }
            }
        val pagerState = rememberPagerState { pages.size }
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            Column(
                modifier =
                    Modifier.fillMaxHeight()
                        .padding(horizontal = CardPadding)
                        // The dots only take room from more than one row. A single row is
                        // centered in the card and leaves enough of it free under it.
                        .padding(bottom = if (rows > 1 && pages.size > 1) DotsHeight else 0.dp),
                verticalArrangement = Arrangement.spacedBy(CardGap, Alignment.CenterVertically),
            ) {
                val filled = pages.getOrNull(page).orEmpty().chunked(columns)
                // Every page has the same rows, so that they line up while swiping.
                repeat(if (pages.size > 1) rows else filled.size) { index ->
                    val row = filled.getOrNull(index).orEmpty()
                    Row(Modifier.fillMaxWidth()) {
                        repeat(columns) { column ->
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Box(Modifier.size(size)) { row.getOrNull(column)?.let { content(it) } }
                            }
                        }
                    }
                }
            }
        }
        if (pages.size > 1) {
            PagerDots(
                pagerState = pagerState,
                activeColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f),
                nonActiveColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .25f),
                dotSize = 4.dp,
                showArrows = false,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp),
            )
        }
    }
}

private val CardPadding = 14.dp
private val CardGap = 12.dp
private val DotsHeight = 8.dp
