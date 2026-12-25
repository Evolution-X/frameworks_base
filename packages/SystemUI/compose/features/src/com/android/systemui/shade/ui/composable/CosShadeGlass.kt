/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.shade.ui.composable

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.SceneTransitionLayoutState
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.qs.shared.style.LocalGlassBlurAlpha
import com.android.systemui.qs.shared.style.ShadeLaunchFade
import com.android.systemui.qs.shared.style.glassBlurRegion
import com.android.systemui.qs.shared.style.rememberColorOsShade
import com.android.systemui.qs.shared.style.rememberCosShadeGlass
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes

private val Shades =
    setOf<ContentKey>(
        Scenes.Shade,
        Scenes.QuickSettings,
        Overlays.NotificationsShade,
        Overlays.QuickSettingsShade,
    )

/**
 * The glass of the ColorOS shade: one blur region of the panel material behind the whole shade, the
 * notifications and Quick Settings alike, so both sides of Dual Shade share it. The backgrounds of
 * the shade are clear over it.
 */
@Composable
fun CosShadeGlass(state: SceneTransitionLayoutState) {
    if (!rememberCosShadeGlass()) return
    // Liquid Glass has dark glass in both themes, the ColorOS panel follows the theme.
    val isLight = rememberColorOsShade() && !isSystemInDarkTheme()
    val visibility = remember(state) { { shadeVisibility(state) } }
    CompositionLocalProvider(LocalGlassBlurAlpha provides visibility) {
        Spacer(
            Modifier.fillMaxSize()
                .glassBlurRegion(
                    RectangleShape,
                    material =
                        if (isLight) BackgroundBlurDrawable.MATERIAL_PANEL_LIGHT
                        else BackgroundBlurDrawable.MATERIAL_PANEL_DARK,
                )
                .drawBehind {
                    if (isLight) drawRect(LightVeil, alpha = visibility() * ShadeLaunchFade.alpha)
                }
        )
    }
}

private fun shadeVisibility(state: SceneTransitionLayoutState): Float {
    val transition = state.currentTransition
    val from = transition != null && transition.fromContent in Shades
    val to = transition != null && transition.toContent in Shades
    return when {
        from && to -> 1f
        to -> leadingBlur(transition!!.progress)
        from -> leadingBlur(1f - transition!!.progress)
        state.transitionState.currentScene in Shades ||
            state.transitionState.currentOverlays.any { it in Shades } -> 1f
        else -> 0f
    }
}

/**
 * The glass is mostly there early in the pull, so the panel unfolds over blur rather than over
 * the sharp screen; closing, it stays until the panel has nearly gone.
 */
private fun leadingBlur(shown: Float): Float =
    LinearOutSlowInEasing.transform((shown / BLUR_LEAD).coerceIn(0f, 1f))

private const val BLUR_LEAD = 0.35f

/** Lifts the light glass, so that dark text reads over a dark wallpaper too. */
private val LightVeil = Color(0x59F0F2F7)
