/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose.infinitegrid

import android.service.quicksettings.Tile.STATE_ACTIVE
import android.service.quicksettings.Tile.STATE_INACTIVE
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.Expandable
import com.android.compose.animation.rememberExpandableController
import com.android.compose.modifiers.thenIf
import com.android.systemui.animation.Expandable
import com.android.systemui.haptics.msdl.qs.TileHapticsViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.qs.panels.shared.model.LocalQsTweaks
import com.android.systemui.qs.panels.shared.model.QsNetworkCard
import com.android.systemui.qs.panels.shared.model.QsStyle
import com.android.systemui.qs.panels.shared.model.QsTileLabel
import com.android.systemui.qs.panels.shared.model.QsTweaks
import com.android.systemui.qs.panels.ui.compose.TileListener
import com.android.systemui.qs.panels.ui.viewmodel.QsChipTilesViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toIconProvider
import com.android.systemui.qs.panels.ui.viewmodel.toUiState
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.res.R

val LocalQsChipTiles = staticCompositionLocalOf<QsChipTilesViewModel?> { null }

private val CHIP = 46.dp
private val CHIP_ROOM = 16.dp
private val EDGE = 12.dp
private val TEXT_START = 8.dp
private val TEXT_END = 4.dp
private val DIVIDER = 1.3.dp
private val DIVIDER_EDGE = 16.dp
private const val DIVIDER_ALPHA = .15f

private enum class ChipTarget {
    FACE,
    CELL,
    ROW,
}

@Stable
internal class NetworkCardState(
    val chips: QsChipTilesViewModel,
    val specs: List<TileSpec>,
    val columns: Int,
    val listening: () -> Boolean,
) : QsModuleBody {
    @Composable
    override fun BoxScope.Content(
        colors: TileColors,
        look: TileLook,
        paint: QsStyle,
        iconOnly: Boolean,
        rows: Int,
        onLongClick: (() -> Unit)?,
    ) {
        NetworkCardContent(this@NetworkCardState, colors, look, iconOnly, rows)
    }
}

@Composable
internal fun rememberNetworkCard(tweaks: QsTweaks, listening: () -> Boolean): NetworkCardState? {
    val chips = LocalQsChipTiles.current ?: return null
    val tile = tweaks.tiles[QsNetworkCard.TILE_SPEC]
    val columns = tile?.columns ?: 2
    val picked = tile?.chips ?: QsNetworkCard.DEFAULT_CHIPS
    val specs = remember(picked) { picked.distinct().map(TileSpec::create) }
    return remember(chips, specs, columns, listening) {
        NetworkCardState(chips, specs, columns, listening)
    }
}

@Composable
private fun NetworkCardContent(
    state: NetworkCardState,
    colors: TileColors,
    look: TileLook,
    iconOnly: Boolean,
    rows: Int,
) {
    val tweaks = LocalQsTweaks.current
    val label = stringResource(R.string.qs_network_tile_label)
    val chip = minOf(CHIP, look.height - CHIP_ROOM).coerceAtLeast(0.dp)
    val card = state.columns == 2 && rows == 2
    val single = iconOnly && rows == 1
    val texts =
        tweaks.label != QsTileLabel.NONE &&
            tweaks.tiles[QsNetworkCard.TILE_SPEC]?.hideLabel != true
    BoxWithConstraints(
        Modifier.fillMaxSize().thenIf(texts && !iconOnly) {
            Modifier.semantics { contentDescription = label }
        }
    ) {
        val across =
            if (card) 2 else ((maxWidth - EDGE) / (chip + EDGE)).toInt().coerceAtLeast(1)
        val size =
            minOf(chip, if (card) (maxWidth - EDGE * 3) / 2 else maxWidth).coerceAtLeast(0.dp)
        val count =
            when {
                card -> 3
                single -> 1
                else -> across * rows
            }
        val shown = rememberChips(state.chips, state.specs, count)
        TileListener(shown, state.listening)
        when {
            card -> CardChips(state.chips, shown, colors, look, size, texts)
            single ->
                shown.firstOrNull()?.let { tile ->
                    key(tile.spec) {
                        NetworkChip(
                            chips = state.chips,
                            tile = tile,
                            card = colors,
                            look = look,
                            size = size,
                            target = ChipTarget.CELL,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            else -> GridChips(state.chips, shown, colors, look, size, across, rows)
        }
    }
}

@Composable
private fun rememberChips(
    chips: QsChipTilesViewModel,
    specs: List<TileSpec>,
    count: Int,
): List<TileViewModel> {
    val current by chips.currentTiles.collectAsStateWithLifecycle()
    val user by chips.userId.collectAsStateWithLifecycle()
    val shown = mutableListOf<TileViewModel>()
    specs.forEach { spec ->
        if (shown.size < count) {
            key(spec) {
                val listed = current.firstOrNull { it.spec == spec }
                val tile =
                    if (listed != null) TileViewModel(listed.tile, listed.spec, listed.expandable)
                    else rememberHeldChip(chips, spec, user)
                if (tile != null) shown.add(tile)
            }
        }
    }
    return shown
}

@Composable
private fun rememberHeldChip(
    chips: QsChipTilesViewModel,
    spec: TileSpec,
    user: Int,
): TileViewModel? = remember(chips, spec, user) { HeldChip(chips, spec, user) }.tile

private class HeldChip(
    private val chips: QsChipTilesViewModel,
    private val spec: TileSpec,
    private val user: Int,
) : RememberObserver {
    val tile = chips.hold(spec, user)

    override fun onRemembered() {}

    override fun onForgotten() {
        chips.drop(spec, user)
    }

    override fun onAbandoned() {
        chips.drop(spec, user)
    }
}

@Composable
private fun CardChips(
    chips: QsChipTilesViewModel,
    shown: List<TileViewModel>,
    card: TileColors,
    look: TileLook,
    size: Dp,
    texts: Boolean,
) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            shown.firstOrNull()?.let { tile ->
                key(tile.spec) {
                    NetworkChip(
                        chips = chips,
                        tile = tile,
                        card = card,
                        look = look,
                        size = size,
                        target = ChipTarget.ROW,
                        modifier = Modifier.fillMaxSize(),
                        texts = texts,
                    )
                }
            }
        }
        Box(
            Modifier.padding(horizontal = DIVIDER_EDGE)
                .fillMaxWidth()
                .height(DIVIDER)
                .background(card.label.copy(alpha = DIVIDER_ALPHA))
        )
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = EDGE),
        ) {
            shown.drop(1).forEach { tile ->
                key(tile.spec) { NetworkChip(chips, tile, card, look, size, ChipTarget.FACE) }
            }
        }
    }
}

@Composable
private fun GridChips(
    chips: QsChipTilesViewModel,
    shown: List<TileViewModel>,
    card: TileColors,
    look: TileLook,
    size: Dp,
    across: Int,
    rows: Int,
) {
    val perLine = ((shown.size + rows - 1) / rows).coerceIn(1, across)
    Column(verticalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxSize()) {
        shown.chunked(perLine).forEach { line ->
            Row(Modifier.fillMaxWidth()) {
                line.forEach { tile ->
                    key(tile.spec) {
                        NetworkChip(
                            chips = chips,
                            tile = tile,
                            card = card,
                            look = look,
                            size = size,
                            target = ChipTarget.FACE,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                repeat(perLine - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun NetworkChip(
    chips: QsChipTilesViewModel,
    tile: TileViewModel,
    card: TileColors,
    look: TileLook,
    size: Dp,
    target: ChipTarget,
    modifier: Modifier = Modifier,
    texts: Boolean = false,
) {
    val resources = resources()
    val uiState by
        produceState(tile.currentState.toUiState(resources), tile, resources) {
            tile.state.collect { value = it.toUiState(resources) }
        }
    val icon by
        produceState(tile.currentState.toIconProvider(), tile) {
            tile.state.collect { value = it.toIconProvider() }
        }
    val haptics: TileHapticsViewModel =
        rememberViewModel(traceName = "QsNetworkChip", key = tile) {
            chips.tileHapticsViewModelFactory.create(tile)
        }
    val expandable = remember { Expandable.empty() }
    val launcher = remember(haptics, expandable) { haptics.createStateAwareExpandable(expandable) }
    val tweaks = LocalQsTweaks.current
    val ownColor = tweaks.tiles[QsNetworkCard.TILE_SPEC]?.color?.let { Color(it) }
    val styled = chipColors(uiState, ownColor ?: tweaks.accent?.let { Color(it) }, ownColor != null)
    val fill by
        animateColorAsState(
            when {
                uiState.visualState != STATE_ACTIVE -> card.iconBackground
                styled.background.alpha > 0f -> styled.background
                else -> styled.iconBackground
            },
            label = "QSNetworkChipColor",
        )
    val ink = if (uiState.visualState == STATE_INACTIVE) card.icon else styled.icon
    val shape =
        remember(tweaks.iconBacking, uiState.label) {
            tweaks.iconBacking.chipShape(uiState.label) ?: CircleShape
        }
    val isDualTarget = uiState.handlesToggleClick
    val isClickable = uiState.handlesMainClick
    val toSettings = !(isDualTarget && isClickable)
    val longClick: (() -> Unit)? =
        {
                haptics.setTileInteractionState(
                    TileHapticsViewModel.TileInteractionState.LONG_CLICKED
                )
                if (toSettings) tile.settingsClick(launcher) else tile.mainClick(launcher)
            }
            .takeIf { !toSettings || uiState.handlesSettingsClick }
    val clicks =
        Modifier.tileCombinedClickable(
            onClick = {
                if (isClickable) {
                    if (isDualTarget) tile.toggleClick() else tile.mainClick(launcher)
                    haptics.setTileInteractionState(
                        TileHapticsViewModel.TileInteractionState.CLICKED
                    )
                }
            },
            onLongClick = longClick,
            accessibilityUiState = uiState.accessibilityUiState,
            interactionSource = null,
            iconOnly = true,
            isDualTarget = isDualTarget,
        )
    val face: @Composable () -> Unit = {
        Expandable(
            expandable = expandable,
            controller = rememberExpandableController(color = { fill }, shape = shape),
            modifier = Modifier.size(size).clip(shape),
            useModifierBasedImplementation = true,
            defaultMinSize = false,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize().thenIf(target == ChipTarget.FACE) { clicks },
            ) {
                SmallTileContent(
                    iconProvider = { getTileIcon(icon) },
                    color = ink,
                    size = { size / 2 },
                )
            }
        }
    }
    when (target) {
        ChipTarget.FACE -> Box(contentAlignment = Alignment.Center, modifier = modifier) { face() }
        ChipTarget.CELL ->
            Box(contentAlignment = Alignment.Center, modifier = modifier.then(clicks)) { face() }
        ChipTarget.ROW ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = modifier.then(clicks).padding(horizontal = EDGE),
            ) {
                face()
                if (texts) {
                    Column(
                        Modifier.weight(1f)
                            .padding(start = TEXT_START, end = TEXT_END)
                            .clearAndSetSemantics {}
                    ) {
                        Text(
                            text = if (look.caps) uiState.label.uppercase() else uiState.label,
                            style =
                                (look.labelStyle ?: MaterialTheme.typography.titleSmall).let {
                                    if (tileShapeStyle() == QsStyle.ORIGIN) {
                                        it.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    } else {
                                        it
                                    }
                                },
                            color = card.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val second =
                            if (look.caps) uiState.secondaryLabel.uppercase()
                            else uiState.secondaryLabel
                        if (tweaks.secondLine && second.isNotEmpty()) {
                            Text(
                                text = second,
                                style =
                                    look.secondaryLabelStyle
                                        ?: MaterialTheme.typography.labelMedium,
                                color = card.secondaryLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
    }
}
