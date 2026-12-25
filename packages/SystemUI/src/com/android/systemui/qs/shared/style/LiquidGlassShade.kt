/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.CosFeatures
import com.android.systemui.cos.rememberCosFeature
import com.android.systemui.shade.rememberShadeBlur

/**
 * What Evolution X adds to [LiquidGlass]: the shade colors stay with ShadeColors and its
 * shade_color_style, and the ColorOS QS panel only picks the card material, so neither is a
 * Liquid Glass switch of its own.
 */
object LiquidGlassShade {
    private const val QS_PANEL_STYLE = "qs_panel_style"
    private const val QS_PANEL_STYLE_COLOROS = 2

    private var colorOsPanelState: State<Boolean>? = null

    /**
     * Whether the ColorOS QS panel is picked. It only picks the ColorOS card material, and keeps
     * the dual tone shade off.
     */
    @JvmStatic
    fun colorOsPanel(context: Context): State<Boolean> =
        colorOsPanelState
            ?: synchronized(this) {
                colorOsPanelState
                    ?: run {
                        val resolver = context.applicationContext.contentResolver
                        val read = {
                            Settings.System.getIntForUser(
                                resolver,
                                QS_PANEL_STYLE,
                                0,
                                UserHandle.USER_CURRENT,
                            ) == QS_PANEL_STYLE_COLOROS
                        }
                        val value = mutableStateOf(read())
                        resolver.registerContentObserver(
                            Settings.System.getUriFor(QS_PANEL_STYLE),
                            false,
                            object : ContentObserver(Handler(Looper.getMainLooper())) {
                                override fun onChange(selfChange: Boolean) {
                                    value.value = read()
                                }
                            },
                            UserHandle.USER_ALL,
                        )
                        value.also { colorOsPanelState = it }
                    }
            }

    /**
     * Whether the ColorOS shade is up: the ColorOS panel with the Shade part of the COS
     * experience. It owns the whole shade, its glass behind it and the ColorOS material of its
     * cards, whether or not Liquid Glass is on.
     */
    @JvmStatic
    fun isColorOsShade(context: Context): Boolean =
        colorOsPanel(context).value && CosFeatures.isOn(context, CosFeature.Shade)

    /** Whether Liquid Glass styles the shade: it is on, and the ColorOS shade is not up. */
    @JvmStatic
    fun ownsShade(context: Context): Boolean =
        LiquidGlass.isEnabled(context) && !isColorOsShade(context)

    /**
     * Whether the shade cards take the ColorOS glass: the ColorOS shade, or Liquid Glass with the
     * Shade part of the COS experience.
     */
    @JvmStatic
    fun isCosStyle(context: Context): Boolean =
        isColorOsShade(context) ||
            (LiquidGlass.isEnabled(context) && CosFeatures.isOn(context, CosFeature.Shade))

    /** Dual tone shade: Liquid Glass, the switch on, off under the ColorOS panel. */
    @JvmStatic
    fun isDualToneShade(context: Context): Boolean =
        LiquidGlass.isEnabled(context) &&
            LiquidGlass.dualTone(context).value &&
            !colorOsPanel(context).value
}

/** [LiquidGlassShade.isColorOsShade] for composables. */
@Composable
fun rememberColorOsShade(): Boolean {
    val context = LocalContext.current
    return rememberCosFeature(CosFeature.Shade) && LiquidGlassShade.colorOsPanel(context).value
}

/**
 * Whether the ColorOS glass is behind the whole shade, see [LiquidGlassShade.isCosStyle]. With the
 * shade blur off the shade has its solid panels instead.
 */
@Composable
fun rememberCosShadeGlass(): Boolean {
    // Read them all on every composition: skipping one behind && or || moves the slots of the rest.
    val cosShade = rememberCosFeature(CosFeature.Shade)
    val shadeBlur = rememberShadeBlur()
    val colorOsShade = rememberColorOsShade()
    val liquidGlass = liquidGlassEnabled()
    return cosShade && shadeBlur && (colorOsShade || liquidGlass)
}
