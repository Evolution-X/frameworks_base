/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import android.content.Context
import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.compose.theme.PlatformTheme
import com.android.systemui.common.shared.colors.SystemUISliderColors
import com.android.systemui.gradient.GradientColors
import com.android.systemui.qs.panels.shared.model.LocalQsGlass
import com.android.systemui.qs.panels.shared.model.LocalQsGlassTune
import com.android.systemui.qs.panels.ui.compose.glassy
import com.android.systemui.qs.panels.ui.compose.qsSliderStyle
import com.android.systemui.qs.panels.ui.compose.qsStyleSliderColors
import com.android.systemui.res.R
import com.android.systemui.shade.ui.ShadeColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val LocalShadeGlass = compositionLocalOf { false }

/** Whether the content sits on the Liquid Glass shade, see [ShadeGlass]. */
val shadeGlassOn: Boolean
    @Composable @ReadOnlyComposable get() = LocalShadeGlass.current

object ShadeGlassState {
    /** Emits whether Liquid Glass is on, now and whenever it or its look changes. */
    @JvmStatic
    fun changes(context: Context): Flow<Boolean> {
        val enabled = LiquidGlass.enabled(context)
        // The look of the glass counts as a change too.
        return snapshotFlow { enabled.value to LiquidGlassTune.generation.value }.map { it.first }
    }
}

/**
 * Puts [content] on the Liquid Glass shade while it is on and the shade can blur. The glass is dark
 * in both themes, so the content takes the dark palette. The glass of the tiles is a blur region of
 * the window, which follows neither the alpha nor the clip of the content: [alpha] and [clipBottom]
 * hand it both.
 */
@Composable
fun ShadeGlass(
    blurSupported: Boolean,
    alpha: () -> Float = { 1f },
    clipBottom: () -> Float = { Float.POSITIVE_INFINITY },
    content: @Composable () -> Unit,
) {
    val isFlat = ShadeColors.isNothingFlatPanel(LocalContext.current)
    val liquidGlass = liquidGlassEnabled()
    val colorOsShade = rememberColorOsShade()
    // The ColorOS shade has its own glass, with the colors of the theme on it.
    if (!blurSupported || isFlat || !liquidGlass || colorOsShade) {
        content()
        return
    }
    val configuration = LocalConfiguration.current
    val dark =
        remember(configuration) {
            Configuration(configuration).apply {
                uiMode =
                    (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                        Configuration.UI_MODE_NIGHT_YES
            }
        }
    CompositionLocalProvider(
        LocalShadeGlass provides true,
        LocalConfiguration provides dark,
        LocalGlassClipBottom provides clipBottom,
    ) {
        PlatformTheme(isDarkTheme = true) { GlassFade(alpha, content) }
    }
}

/** Fades the glass in [content] by [alpha], which is read while drawing. */
@Composable
fun GlassFade(alpha: () -> Float, content: @Composable () -> Unit) {
    val outer = LocalGlassBlurAlpha.current
    val current by rememberUpdatedState(alpha)
    val fade = remember(outer) { { outer() * current() } }
    CompositionLocalProvider(LocalGlassBlurAlpha provides fade, content = content)
}

/** The tint behind the notifications on the glass: none, or a faint one with the dual tone shade. */
@Composable
fun shadeNotificationTint(): Color {
    val context = LocalContext.current
    if (!LiquidGlass.dualTone(context).value) return Color.Transparent
    val base =
        remember(context) {
            LiquidGlass.whiteShadeContext(context).getColor(R.color.notification_scrim_base)
        }
    return Color(base).copy(alpha = LiquidGlassTune.f("dual_tone", 0.12f).coerceIn(0f, 1f))
}

/**
 * The slider colors in the shade; [accent] colors the icon of the iOS look. A slider with a
 * [gradient] has no iOS look, as that one is white.
 */
@Composable
fun shadeSliderColors(accent: Color, gradient: GradientColors? = null): SliderColors {
    if (gradient == null) {
        // The Remix looks color the slider themselves.
        qsStyleSliderColors(qsSliderStyle())?.let {
            return it.glassy(LocalQsGlass.current, LocalQsGlassTune.current)
        }
    }
    val colors = SystemUISliderColors.Defaults
    return when {
        !shadeGlassOn -> colors
        liquidGlassIosSliders && gradient == null -> colors.iosGlass(accent)
        else -> colors.copy(inactiveTrackColor = LiquidGlassControl)
    }
}

/** The background of a button next to a shade slider. */
@Composable
fun shadeButtonColor(active: Boolean): Color =
    when {
        !active && shadeGlassOn -> LiquidGlassControl
        !active -> LocalAndroidColorScheme.current.surfaceEffect1
        shadeGlassOn && liquidGlassIosSliders -> Color.White
        else -> MaterialTheme.colorScheme.primary
    }

/** The icon of a button next to a shade slider. */
@Composable
fun shadeButtonIconColor(active: Boolean): Color =
    when {
        !active -> MaterialTheme.colorScheme.onSurface
        shadeGlassOn && liquidGlassIosSliders -> Color.Black
        else -> MaterialTheme.colorScheme.onPrimary
    }
