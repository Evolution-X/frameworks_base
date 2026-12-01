/*
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.systemui.qs.panels.shared.model.ModularQsStyle
import com.android.systemui.qs.panels.shared.model.NothingQsPalette
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileColors
import com.android.systemui.qs.shared.style.LiquidGlassControl
import com.android.systemui.qs.shared.style.LiquidGlassSurface
import com.android.systemui.qs.shared.style.glassRim
import com.android.systemui.qs.shared.style.liquidGlassCosStyle
import com.android.systemui.qs.shared.style.shadeGlassOn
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
    val volumeIconOnFill: Color = sliderIconOnFill,
    /** The icon of the sound mode that is picked in the ringer control. */
    val ringerIcon: Color = contentOnActive,
    /** Whether the surfaces are Liquid Glass while it is on. */
    val glass: Boolean = false,
    /** A light edge around the surfaces while they aren't Liquid Glass. */
    val rim: Brush? = null,
    /** The colors of the tiles that don't have the ones of the others while they are on. */
    val tileAccents: Map<String, ModularQsAccent> = emptyMap(),
)

data class ModularQsAccent(val active: Color, val content: Color)

/** Where the actions of the panel are and what they look like. */
enum class ModularQsToolbarLook {
    /** An outlined editor button at the start, the other actions at the end. */
    OUTLINED_EDIT,
    /** The same with a round surface behind each of them. */
    ROUND,
    /** Everything at the end. */
    END,
    /** The name of the panel at the start and everything else at the end. */
    TITLE,
}

/** Sizes and shapes of a style, as they are on a phone that is 412dp wide. */
@Immutable
data class ModularQsLook(
    val spacing: Dp,
    /** The space at each side of the grid, as a part of the width of the panel. */
    val sidePaddingFraction: Float,
    val cardCorner: Dp,
    /** The corners of anything that is a capsule in most styles, null for a capsule. */
    val pillCorner: Dp? = null,
    /** The width of a cell for a height of 1. */
    val cellAspect: Float = 1f,
    val pillIconContainer: Dp,
    val pillStartPadding: Dp,
    /** Whether a small tile has its label under the icon, inside the tile. */
    val labelInTile: Boolean = false,
    /** The space between the rows of tiles with their labels under them. */
    val labelRowGap: Dp? = null,
    /** Whether the fill of a slider ends in the shape of its track instead of a flat edge. */
    val roundSliderFill: Boolean = false,
    /** Whether the ringer control shows every icon instead of dots. */
    val ringerIcons: Boolean = false,
    val toolbar: ModularQsToolbarLook,
    /** The circles of [com.android.systemui.qs.panels.shared.model.AxQsControl.TILES]. */
    val cardTileSize: Dp = 58.dp,
    val cardTileColumns: Int = 4,
    @DrawableRes val brightnessIcon: Int? = null,
    @DrawableRes val volumeIcon: Int? = null,
    @DrawableRes val volumeMutedIcon: Int? = null,
    /** Whether tiles and sliders press, stretch and light up under the finger as on ColorOS. */
    val cosTouch: Boolean = false,
    /** Whether the icons of the tiles play the clips of ColorOS when they are toggled. */
    val tileClips: Boolean = false,
    /** Whether the media card is a plain surface with the album art in its corner. */
    val mediaThumbnail: Boolean = false,
) {
    val pillShape: RoundedCornerShape =
        pillCorner?.let { RoundedCornerShape(it) } ?: RoundedCornerShape(percent = 50)
    val cardShape: RoundedCornerShape = RoundedCornerShape(cardCorner)
}

private val NothingLook =
    ModularQsLook(
        spacing = 22.dp,
        sidePaddingFraction = 0.0777f,
        cardCorner = 20.dp,
        pillIconContainer = 55.dp,
        pillStartPadding = 8.dp,
        toolbar = ModularQsToolbarLook.OUTLINED_EDIT,
    )

private val ColorOsLook =
    ModularQsLook(
        spacing = 17.dp,
        sidePaddingFraction = 0.06f,
        cardCorner = 32.dp,
        pillIconContainer = 53.dp,
        pillStartPadding = 12.dp,
        labelRowGap = 4.dp,
        ringerIcons = true,
        toolbar = ModularQsToolbarLook.ROUND,
        brightnessIcon = R.drawable.ic_coloros_brightness,
        volumeIcon = R.drawable.ic_coloros_volume,
        volumeMutedIcon = R.drawable.ic_coloros_volume_mute,
        cosTouch = true,
        tileClips = true,
    )

private val MyUiLook =
    ModularQsLook(
        spacing = 18.dp,
        sidePaddingFraction = 0.05f,
        cardCorner = 22.dp,
        pillCorner = 22.dp,
        cellAspect = 166f / 188f,
        pillIconContainer = 40.dp,
        pillStartPadding = 14.dp,
        labelInTile = true,
        toolbar = ModularQsToolbarLook.END,
    )

private val HarmonyLook =
    ModularQsLook(
        spacing = 12.dp,
        sidePaddingFraction = 0.045f,
        cardCorner = 24.dp,
        pillIconContainer = 56.dp,
        pillStartPadding = 12.dp,
        toolbar = ModularQsToolbarLook.TITLE,
        cardTileSize = 52.dp,
        cardTileColumns = 5,
    )

private val OneUiLook =
    ModularQsLook(
        spacing = 12.dp,
        sidePaddingFraction = 0.04f,
        cardCorner = 36.dp,
        pillIconContainer = 54.dp,
        pillStartPadding = 14.dp,
        roundSliderFill = true,
        toolbar = ModularQsToolbarLook.END,
    )

private val LocalModularQsPalette = staticCompositionLocalOf<ModularQsPalette?> { null }
private val LocalOnPanelColor = staticCompositionLocalOf { Color.Unspecified }
val LocalModularQsLook = staticCompositionLocalOf { NothingLook }

object ModularQsColors {
    /** The colors of the style. Only for what is drawn in [ModularQsTheme]. */
    val palette: ModularQsPalette
        @Composable @ReadOnlyComposable
        get() = checkNotNull(LocalModularQsPalette.current) { "Not in ModularQsTheme" }

    @Composable @ReadOnlyComposable fun surface(): Color = palette.surface

    @Composable @ReadOnlyComposable fun unavailableSurface(): Color = palette.unavailableSurface

    @Composable @ReadOnlyComposable fun chip(): Color = palette.chip

    /** What is drawn straight on the panel, which a palette doesn't always color itself. */
    @Composable
    @ReadOnlyComposable
    fun onPanel(): Color =
        LocalOnPanelColor.current.takeOrElse { MaterialTheme.colorScheme.onSurface }

    @Composable @ReadOnlyComposable fun sliderTrack(): Color = palette.sliderTrack

    @Composable @ReadOnlyComposable fun sliderFill(): Color = palette.sliderFill

    /** Gives a tile that is on the colors it has instead of the ones of the others. */
    @Composable
    @ReadOnlyComposable
    fun accented(spec: String, colors: TileColors, isSmall: Boolean): TileColors {
        val accent = palette.tileAccents[spec] ?: return colors
        return if (isSmall) {
            colors.copy(background = accent.active, label = accent.content, icon = accent.content)
        } else {
            colors.copy(iconBackground = accent.active, icon = accent.content)
        }
    }
}

/** The edge of a surface of the panel: the one of Liquid Glass with its blur, or the style's. */
@Composable
fun Modifier.modularSurface(shape: Shape): Modifier {
    val palette = ModularQsColors.palette
    return when {
        palette.glass && shadeGlassOn -> glassRim(shape)
        palette.rim != null -> border(1.dp, palette.rim, shape)
        else -> this
    }
}

/** Gives the content the colors, the sizes and the scale of a style of the modular panel. */
@Composable
fun ModularQsTheme(
    style: ModularQsStyle,
    nothingPalette: NothingQsPalette,
    colorOsArtFill: Boolean,
    content: @Composable () -> Unit,
) {
    val palette =
        when (style) {
            ModularQsStyle.NOTHING_OS -> nothingQsPalette(nothingPalette)
            ModularQsStyle.COLOR_OS -> colorOsPalette()
            ModularQsStyle.MY_UI -> myUiPalette()
            ModularQsStyle.HARMONY -> harmonyPalette()
            ModularQsStyle.ONE_UI -> oneUiPalette()
        }.onGlass()
    val look =
        when (style) {
            ModularQsStyle.NOTHING_OS -> NothingLook
            ModularQsStyle.COLOR_OS ->
                remember(colorOsArtFill) { ColorOsLook.copy(mediaThumbnail = !colorOsArtFill) }
            ModularQsStyle.MY_UI -> MyUiLook
            ModularQsStyle.HARMONY -> HarmonyLook
            ModularQsStyle.ONE_UI -> OneUiLook
        }
    val isClassic =
        style == ModularQsStyle.NOTHING_OS && nothingPalette == NothingQsPalette.CLASSIC
    val onPanel = if (isClassic) MaterialTheme.colorScheme.onSurface else palette.content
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
            LocalModularQsLook provides look,
            LocalOnPanelColor provides onPanel,
            LocalTileScale provides computeTileScale(),
            content = content,
        )
    }
}

/** The surfaces of Liquid Glass, for the styles that have no colors of their own for them. */
@Composable
private fun ModularQsPalette.onGlass(): ModularQsPalette =
    if (glass && shadeGlassOn) {
        val surface = if (liquidGlassCosStyle()) Color.Transparent else LiquidGlassSurface
        copy(
            surface = surface,
            unavailableSurface = surface,
            chip = LiquidGlassControl,
            sliderTrack = surface,
        )
    } else {
        this
    }

@Composable
private fun isDarkPanel(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/** Glass tiles. What is on has a white circle with a blue icon, or a blue one in the light theme. */
@Composable
private fun colorOsPalette(): ModularQsPalette {
    val dark = isDarkPanel()
    val content = MaterialTheme.colorScheme.onSurface
    val surface = Color.White.copy(alpha = if (dark) .14f else .55f)
    fun accent(color: Color) =
        if (dark) ModularQsAccent(ColorOsActive, color) else ModularQsAccent(color, Color.White)
    val default = accent(ColorOsBlue)
    // Dark ink on the white circle. There is no circle of that color in the light theme.
    val ink = accent(if (dark) ColorOsInk else ColorOsBlue)
    return ModularQsPalette(
        surface = surface,
        unavailableSurface = surface.copy(alpha = surface.alpha * .6f),
        chip = if (dark) Color.White.copy(alpha = .28f) else Color.Black.copy(alpha = .06f),
        active = default.active,
        content = content,
        contentOnActive = default.content,
        sliderTrack = surface,
        sliderFill = Color.White.copy(alpha = .97f),
        sliderIconOnFill = Color.Black.copy(alpha = .7f),
        volumeIconOnFill = ColorOsBlue,
        ringerIcon = if (dark) ColorOsRed else Color.White,
        glass = true,
        rim = if (dark) ColorOsRimDark else ColorOsRimLight,
        tileAccents =
            mapOf(
                "cell" to accent(ColorOsGreen),
                "rotation" to accent(ColorOsRed),
                "dnd" to ink,
                "dark" to ink,
                "night" to ink,
            ),
    )
}

/** The colors of the wallpaper on translucent cards. */
@Composable
private fun oneUiPalette(): ModularQsPalette {
    val surface = LocalAndroidColorScheme.current.surfaceEffect1
    val dark = isDarkPanel()
    return ModularQsPalette(
        surface = surface,
        unavailableSurface = surface.copy(alpha = surface.alpha * .6f),
        chip = Color.Black.copy(alpha = if (dark) .25f else .08f),
        active = MaterialTheme.colorScheme.primary,
        content = MaterialTheme.colorScheme.onSurface,
        contentOnActive = MaterialTheme.colorScheme.onPrimary,
        sliderTrack = surface,
        sliderFill = MaterialTheme.colorScheme.primary,
        sliderIconOnFill = MaterialTheme.colorScheme.onPrimary,
        glass = true,
    )
}

/** Plain cards that turn to the opposite of the theme. */
@Composable
private fun myUiPalette(): ModularQsPalette {
    val scheme = MaterialTheme.colorScheme
    val surface = LocalAndroidColorScheme.current.surfaceEffect1
    val onActive =
        colorResource(
            if (isDarkPanel()) android.R.color.system_primary_light
            else android.R.color.system_primary_dark
        )
    return ModularQsPalette(
        surface = surface,
        unavailableSurface = surface.copy(alpha = surface.alpha * .6f),
        chip = scheme.onSurface.copy(alpha = .16f),
        active = scheme.inverseSurface,
        content = scheme.onSurface,
        contentOnActive = onActive,
        sliderTrack = surface,
        sliderFill = scheme.inverseSurface,
        sliderIconOnFill = onActive,
        glass = true,
    )
}

/** The blue of HarmonyOS on light cards. */
@Composable
private fun harmonyPalette(): ModularQsPalette {
    val content = MaterialTheme.colorScheme.onSurface
    val surface = LocalAndroidColorScheme.current.surfaceEffect1
    val dark = isDarkPanel()
    return ModularQsPalette(
        surface = surface,
        unavailableSurface = surface.copy(alpha = surface.alpha * .6f),
        chip = content.copy(alpha = .1f),
        active = HarmonyBlue,
        content = content,
        contentOnActive = Color.White,
        sliderTrack = surface,
        sliderFill = if (dark) Color.White.copy(alpha = .9f) else Color.White,
        sliderIconOnFill = NearBlack,
        glass = true,
    )
}

private val NearBlack = Color(0xFF1C1B1F)
private val HarmonyBlue = Color(0xFF0A59F7)
private val ColorOsBlue = Color(0xFF0068FF)
private val ColorOsGreen = Color(0xFF16A34A)
private val ColorOsRed = Color(0xFFF2453D)
private val ColorOsInk = Color(0xFF1C1C1E)
private val ColorOsActive = Color(0xF2FFFFFF)

// Lit from the top left and the bottom right, with the sides fading out in between.
private val ColorOsRimDark = colorOsRim(.3f, .04f)
private val ColorOsRimLight = colorOsRim(.8f, .2f)

private fun colorOsRim(lit: Float, side: Float): Brush =
    Brush.linearGradient(
        0f to Color.White.copy(alpha = lit),
        .5f to Color.White.copy(alpha = side),
        1f to Color.White.copy(alpha = lit),
    )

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
