/*
 * Copyright (C) 2025 The Android Open Source Project
 * Copyright (C) 2026 crDroid Android Project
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

package com.android.systemui.shade.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import com.android.internal.graphics.ColorUtils
import com.android.internal.graphics.cam.Cam
import com.android.systemui.common.shared.colors.SurfaceEffectColors
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.CosFeatures
import com.android.systemui.qs.shared.style.LiquidGlass
import com.android.systemui.qs.shared.style.LiquidGlassShade
import com.android.systemui.qs.shared.style.LiquidGlassTune
import com.android.systemui.res.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ShadeColors {

    private val LIQUID_GLASS_DUAL_TONE get() = LiquidGlassTune.f("dual_tone", 0.12f)
    private val LIQUID_GLASS_DIM get() = LiquidGlassTune.color("dim", 0x52000000)
    private val LIQUID_GLASS_SCRIM get() = LiquidGlassTune.color("scrim", 0x8C000000.toInt())
    private val LIQUID_GLASS_PANEL get() = LiquidGlassTune.color("panel", 0x14000000)

    enum class Style { AOSP, GLASS, TINTED }

    /** Value of [Settings.System.QS_PANEL_STYLE] for the ColorOS panel. */
    private const val QS_PANEL_STYLE_COLOROS = 2

    /** Value of [Settings.System.QS_PANEL_STYLE] for the Nothing panel. */
    private const val QS_PANEL_STYLE_NOTHING = 3

    /** Value of [Settings.System.QS_NOTHING_COLOR_STYLE] for the flat Nothing OS 5.0 colors. */
    private const val NOTHING_COLOR_STYLE_FLAT = 1

    /**
     * All numbers are in CAM16/HCT space (tone = L*, 0..100), so the visual weight of each
     * style is the same for every wallpaper. sRGB blending (blendARGB) can't guarantee that.
     */
    private class Spec(
        // Blur path: translucent panel laid over blurred content
        val panelTone: Float,
        val panelChroma: Float,
        val panelAlpha: Float,
        val maxAlpha: Float,
        // No-blur path: opaque panel
        val fallbackTone: Float,
        val fallbackChroma: Float,
        // Notification card/scrim tone offset from the panel, keeps the two layers apart
        val cardToneDelta: Float,
        val cardAlpha: Float,
        val accentHue: Boolean,
        val compositeScrim: Boolean,
    )

    private fun spec(style: Style, night: Boolean): Spec? = when (style) {
        Style.AOSP -> null
        // Glass: near-neutral, low alpha, so the blurred wallpaper carries the color.
        Style.GLASS ->
            if (night) Spec(8f, 4f, 0.40f, 0.72f, 10f, 4f, 8f, 0.30f, false, false)
            else Spec(98f, 2f, 0.55f, 0.80f, 95f, 3f, -5f, 0.45f, false, false)
        // Tinted: deliberately chromatic accent surface with a stronger body.
        Style.TINTED ->
            if (night) Spec(16f, 26f, 0.58f, 0.85f, 13f, 16f, 7f, 0.40f, true, true)
            else Spec(93f, 22f, 0.62f, 0.88f, 92f, 14f, -6f, 0.50f, true, true)
    }

    /**
     * Whether a glass look owns the shade: Liquid Glass, or the ColorOS shade. The glass draws
     * its own surfaces, so the shade color style steps aside on the blur path, with no
     * notification layer of its own. Without blur the opaque panel of the shade color style stays.
     */
    private fun glassShade(context: Context, blurSupported: Boolean): Boolean =
        blurSupported && (LiquidGlass.isEnabled(context) || isColorOSPanel(context))

    /**
     * Whether the ColorOS shade owns the shade. Its glass is drawn behind the whole shade by the
     * scrim behind, so nothing is laid over it, not even the Liquid Glass dim.
     */
    private fun colorOsGlass(context: Context, blurSupported: Boolean): Boolean =
        blurSupported && isColorOSPanel(context)

    @JvmStatic
    fun shadePanel(context: Context, blurSupported: Boolean, withScrim: Boolean): Int {
        // The flat Nothing OS 5.0 style has an opaque panel, no blur or wallpaper showing
        if (isNothingFlatPanel(context)) return context.getColor(R.color.nothing_os_panel)
        if (colorOsGlass(context, blurSupported)) return Color.TRANSPARENT
        if (glassShade(context, blurSupported)) {
            return if (withScrim) LIQUID_GLASS_DIM else LIQUID_GLASS_PANEL
        }
        val s = spec(style(context), isNight(context))
            ?: return aospShadePanel(context, blurSupported, withScrim)

        if (!blurSupported) return fallbackPanel(context, s)

        val panel = legible(context, hct(context, s, s.panelChroma, s.panelTone, s.panelAlpha), s)
        return if (withScrim && s.compositeScrim) {
            ColorUtils.compositeColors(panel, shadePanelScrimBehind(context))
        } else {
            panel
        }
    }

    @JvmStatic
    fun notificationScrim(context: Context, blurSupported: Boolean): Int {
        if (isNothingFlatPanel(context)) return context.getColor(R.color.nothing_os_surface)
        // One clear layer over the glass, so the shade has no seam where a card color starts.
        if (glassShade(context, blurSupported)) return Color.TRANSPARENT
        val s = spec(style(context), isNight(context))
            ?: return if (blurSupported) notificationScrimStandard(context)
            else notificationScrimFallback(context)

        val tone = (if (blurSupported) s.panelTone else s.fallbackTone) + s.cardToneDelta
        val chroma = if (blurSupported) s.panelChroma else s.fallbackChroma
        return if (blurSupported) {
            hct(context, s, chroma, tone, s.cardAlpha)
        } else {
            // Opaque, and always a visible step away from the panel
            hct(context, s, chroma, tone, 1f)
        }
    }

    @JvmStatic
    fun shadePanelScrimBehind(context: Context): Int =
        if (colorOsGlass(context, blurSupported = true)) Color.TRANSPARENT
        else if (glassShade(context, blurSupported = true)) LIQUID_GLASS_SCRIM
        else context.resources.getColor(com.android.internal.R.color.shade_panel_scrim, context.theme)

    @JvmStatic
    fun classicShadeNotificationScrimBg(
        context: Context,
        blurSupported: Boolean,
        composited: Boolean,
    ): Int {
        if (composited && glassShade(context, blurSupported) && !isNothingFlatPanel(context)) {
            // The notifications sit straight on the glass dim, without a card color.
            val panel = shadePanel(context, blurSupported, true)
            if (colorOsGlass(context, blurSupported) || !glassDualTone(context)) return panel
            // Dual tone on glass: a faint tint behind notifications instead of a card color.
            val alpha = (LIQUID_GLASS_DUAL_TONE.coerceIn(0f, 1f) * 255).roundToInt()
            val tone =
                ColorUtils.setAlphaComponent(context.getColor(R.color.notification_scrim_base), alpha)
            return ColorUtils.compositeColors(tone, panel)
        }
        val s = spec(style(context), isNight(context))
        val card = if (s == null && !isNothingFlatPanel(context)) {
            context.resources.getColor(
                com.android.internal.R.color.customColorSurfaceEffect0, context.theme)
        } else {
            notificationScrim(context, blurSupported)
        }
        if (!composited) return card
        val panel = shadePanel(context, blurSupported, true)
        return ColorUtils.compositeColors(card, panel)
    }

    /** Dual tone for Liquid Glass, off under the ColorOS panel, which has its own card glass. */
    private fun glassDualTone(context: Context): Boolean =
        LiquidGlassShade.isDualToneShade(context)

    @JvmStatic
    fun glassEdge(context: Context): Int {
        // The glass draws its own rim.
        if (glassShade(context, blurSupported = true)) return 0
        val night = isNight(context)
        return when (style(context)) {
            Style.AOSP -> 0
            Style.GLASS -> ColorUtils.setAlphaComponent(0xFFFFFFFF.toInt(), if (night) 38 else 140)
            Style.TINTED -> hct(context, spec(Style.TINTED, night)!!, 32f,
                if (night) 60f else 99f, if (night) 0.22f else 0.6f)
        }
    }

    /**
     * Opaque surface for notification rows and their footer when the shade cannot blur: the QS
     * tile surface over the opaque panel, so the cards read as the same colour as the tiles.
     */
    @JvmStatic
    fun fallbackCardSurface(context: Context): Int {
        // The flat Nothing OS 5.0 panel sets its own opaque cards
        if (isNothingFlatPanel(context)) return context.getColor(R.color.nothing_os_surface)
        val s = spec(style(context), isNight(context))
        val panel = if (s != null) fallbackPanel(context, s) else shadePanelFallback(context)
        return ColorUtils.compositeColors(SurfaceEffectColors.surfaceEffect1(context), panel)
    }

    private fun fallbackPanel(context: Context, s: Spec): Int =
        hct(context, s, s.fallbackChroma, s.fallbackTone, 1f)

    private fun legible(context: Context, panel: Int, s: Spec): Int {
        val night = isNight(context)
        val text = context.getColor(
            if (night) android.R.color.system_neutral1_50 else android.R.color.system_neutral1_900)
        val backdrop = Cam.getInt(neutralHue(context), 6f, if (night) 82f else 22f)
        var alpha = (panel ushr 24) / 255f
        val opaque = ColorUtils.setAlphaComponent(panel, 255)
        while (alpha < s.maxAlpha) {
            val c = ColorUtils.setAlphaComponent(opaque, (alpha * 255).roundToInt())
            if (ColorUtils.calculateContrast(text, ColorUtils.compositeColors(c, backdrop)) >= 4.5) {
                break
            }
            alpha += 0.03f
        }
        return ColorUtils.setAlphaComponent(opaque, (min(alpha, s.maxAlpha) * 255).roundToInt())
    }

    private fun hct(context: Context, s: Spec, chroma: Float, tone: Float, alpha: Float): Int {
        val hue = if (s.accentHue) accentHue(context) else neutralHue(context)
        val argb = Cam.getInt(hue, chroma, tone.coerceIn(0f, 100f))
        return ColorUtils.setAlphaComponent(argb, (max(0f, min(1f, alpha)) * 255).roundToInt())
    }

    private fun accentHue(context: Context): Float =
        Cam.fromInt(context.getColor(android.R.color.system_accent1_500)).hue

    private fun neutralHue(context: Context): Float =
        Cam.fromInt(context.getColor(android.R.color.system_neutral1_500)).hue

    private fun isNight(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    @Volatile private var cachedStyle: Style? = null
    @Volatile private var styleGeneration = 0
    @Volatile private var observingStyle = false

    private fun style(context: Context): Style {
        // The ColorOS shade has the plain AOSP panel where it cannot blur, whatever the setting
        // is. This is read here and not cached, so the style follows the panel style at once and
        // the setting keeps the choice of the user.
        if (isColorOSPanel(context)) return Style.AOSP
        cachedStyle?.let { return it }
        ensureObservingStyle(context)
        val generation = styleGeneration
        val v = Settings.Secure.getIntForUser(
            context.contentResolver, Settings.Secure.SHADE_COLOR_STYLE, 0, UserHandle.USER_CURRENT)
        val style = Style.entries.getOrElse(v) { Style.AOSP }
        if (generation == styleGeneration) cachedStyle = style
        return style
    }

    /**
     * Whether the Nothing panel has the flat panel and cards of the Nothing OS 5.0 color style.
     * It sets them itself, so it goes before the shade color style. The translucent Nothing OS
     * 5.0 style and the dark grey one keep the shade of the shade color style. Read here and not
     * cached, like the panel style, so that it follows the settings at once.
     */
    private fun isNothingFlatPanel(context: Context): Boolean {
        val resolver = context.contentResolver
        return Settings.System.getIntForUser(
            resolver, Settings.System.QS_PANEL_STYLE, 0, UserHandle.USER_CURRENT
        ) == QS_PANEL_STYLE_NOTHING &&
            Settings.System.getIntForUser(
                resolver, Settings.System.QS_NOTHING_COLOR_STYLE, NOTHING_COLOR_STYLE_FLAT,
                UserHandle.USER_CURRENT
            ) == NOTHING_COLOR_STYLE_FLAT
    }

    /** The ColorOS panel with the Shade part of the COS experience, which draws its glass. */
    private fun isColorOSPanel(context: Context): Boolean =
        Settings.System.getIntForUser(
            context.contentResolver, Settings.System.QS_PANEL_STYLE, 0, UserHandle.USER_CURRENT
        ) == QS_PANEL_STYLE_COLOROS && CosFeatures.isOn(context, CosFeature.Shade)

    private fun invalidateStyle() {
        styleGeneration++
        cachedStyle = null
    }

    @Synchronized
    private fun ensureObservingStyle(context: Context) {
        if (observingStyle) return
        val app = context.applicationContext ?: context
        val handler = Handler(Looper.getMainLooper())
        app.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.SHADE_COLOR_STYLE),
            false,
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) = invalidateStyle()
            },
            UserHandle.USER_ALL,
        )
        app.registerReceiverForAllUsers(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = invalidateStyle()
            },
            IntentFilter(Intent.ACTION_USER_SWITCHED),
            null,
            handler,
            Context.RECEIVER_NOT_EXPORTED,
        )
        observingStyle = true
    }

    private fun aospShadePanel(context: Context, blurSupported: Boolean, withScrim: Boolean): Int =
        if (blurSupported) {
            if (withScrim) ColorUtils.compositeColors(
                shadePanelStandard(context), shadePanelScrimBehind(context))
            else shadePanelStandard(context)
        } else {
            context.getColor(R.color.shade_panel_fallback)
        }

    private fun shadePanelStandard(context: Context): Int {
        val above = context.resources.getColor(
            com.android.internal.R.color.shade_panel_fg, context.theme)
        val below = context.resources.getColor(
            com.android.internal.R.color.shade_panel_bg, context.theme)
        return ColorUtils.compositeColors(above, below)
    }

    @JvmStatic
     private fun shadePanelFallback(context: Context): Int {
        val isNightMode = (context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val useBlackTheme = Settings.Secure.getIntForUser(
            context.contentResolver, "berry_black_theme", 0, UserHandle.USER_CURRENT
        ) == 1
        return if (useBlackTheme && isNightMode) {
            Color.BLACK
        } else {
            context.getColor(R.color.shade_panel_fallback)
        }
    }

    private fun notificationScrimStandard(context: Context): Int =
        ColorUtils.setAlphaComponent(
            context.getColor(R.color.notification_scrim_base), (0.5f * 255).toInt())

    private fun notificationScrimFallback(context: Context): Int =
        context.getColor(R.color.notification_scrim_fallback)
}
