/*
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import androidx.annotation.ColorRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.colorResource
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.systemui.qs.panels.shared.model.ModularQsStyle
import com.android.systemui.qs.panels.shared.model.NothingQsPalette
import com.android.systemui.res.R

/** Colors of the modular panel that the Material color scheme has no role for. */
@Immutable
data class ModularQsPalette(
    /** Tiles and controls that are off. */
    val surface: Color,
    /** Tiles that can't be used. */
    val unavailableSurface: Color,
    /** The circle behind the icon of a tile that is off. */
    val chip: Color,
    val active: Color,
    val content: Color,
    val contentOnActive: Color,
    val sliderTrack: Color,
    val sliderFill: Color,
    val sliderIconOnFill: Color,
)

private val LocalModularQsPalette = staticCompositionLocalOf<ModularQsPalette?> { null }
private val LocalOnPanelColor = staticCompositionLocalOf { Color.Unspecified }

object ModularQsColors {
    @Composable
    @ReadOnlyComposable
    fun surface(): Color =
        LocalModularQsPalette.current?.surface ?: LocalAndroidColorScheme.current.surfaceEffect1

    @Composable
    @ReadOnlyComposable
    fun unavailableSurface(): Color =
        LocalModularQsPalette.current?.unavailableSurface ?: surface().copy(alpha = .38f)

    @Composable
    @ReadOnlyComposable
    fun chip(): Color =
        LocalModularQsPalette.current?.chip
            ?: MaterialTheme.colorScheme.onSurface.copy(alpha = .12f)

    /** What is drawn straight on the panel, which a palette doesn't always color itself. */
    @Composable
    @ReadOnlyComposable
    fun onPanel(): Color =
        LocalOnPanelColor.current.takeOrElse { MaterialTheme.colorScheme.onSurface }

    @Composable
    @ReadOnlyComposable
    fun sliderTrack(): Color = LocalModularQsPalette.current?.sliderTrack ?: surface()

    @Composable
    @ReadOnlyComposable
    fun sliderFill(): Color =
        LocalModularQsPalette.current?.sliderFill ?: MaterialTheme.colorScheme.primary

    @Composable
    @ReadOnlyComposable
    fun sliderIconOnFill(): Color =
        LocalModularQsPalette.current?.sliderIconOnFill ?: MaterialTheme.colorScheme.onPrimary
}

/** Gives the content the colors and the scale of a style of the modular panel. */
@Composable
fun ModularQsTheme(
    style: ModularQsStyle,
    nothingPalette: NothingQsPalette,
    content: @Composable () -> Unit,
) {
    val palette =
        when (style) {
            ModularQsStyle.NOTHING_OS -> nothingQsPalette(nothingPalette)
        }
    val onPanel =
        if (nothingPalette == NothingQsPalette.CLASSIC) MaterialTheme.colorScheme.onSurface
        else palette.content
    MaterialTheme(
        colorScheme =
            MaterialTheme.colorScheme.copy(
                primary = palette.active,
                onPrimary = palette.contentOnActive,
                onSurface = palette.content,
                onSurfaceVariant = palette.content.copy(alpha = .65f),
            )
    ) {
        CompositionLocalProvider(
            LocalModularQsPalette provides palette,
            LocalOnPanelColor provides onPanel,
            LocalTileScale provides computeTileScale(),
            content = content,
        )
    }
}

@Composable
private fun nothingQsPalette(palette: NothingQsPalette): ModularQsPalette {
    val classic = palette == NothingQsPalette.CLASSIC
    @Composable
    @ReadOnlyComposable
    fun pick(@ColorRes os: Int, @ColorRes legacy: Int): Color =
        colorResource(if (classic) legacy else os)

    val surface = pick(R.color.nothing_os_surface, R.color.nothing_qs_surface)
    return ModularQsPalette(
        surface = surface,
        unavailableSurface = surface.copy(alpha = .6f),
        chip = pick(R.color.nothing_os_icon_circle, R.color.nothing_qs_icon_circle),
        active = pick(R.color.nothing_os_active, R.color.nothing_qs_active),
        content = if (classic) Color.White else colorResource(R.color.nothing_os_content),
        contentOnActive =
            if (classic) Color.Black else colorResource(R.color.nothing_os_content_on_active),
        sliderTrack = pick(R.color.nothing_os_slider_track, R.color.nothing_qs_surface),
        sliderFill = pick(R.color.nothing_os_slider_fill, R.color.nothing_qs_slider_fill),
        sliderIconOnFill =
            pick(R.color.nothing_os_slider_icon_on_fill, R.color.nothing_qs_slider_icon_on_fill),
    )
}
