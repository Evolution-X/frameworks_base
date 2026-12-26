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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.android.internal.graphics.ColorUtils
import com.android.internal.graphics.cam.Cam
import com.android.systemui.common.shared.colors.BlurPanelColors.panelColor
import com.android.systemui.common.shared.colors.SurfaceEffectColors
import com.android.systemui.qs.panels.shared.model.ModularQsStyle
import com.android.systemui.qs.panels.shared.model.NothingQsPalette
import com.android.systemui.qs.shared.style.LiquidGlass
import com.android.systemui.qs.shared.style.LiquidGlassTune
import com.android.systemui.res.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ShadeColors {

    private val LIQUID_GLASS_DIM get() = LiquidGlassTune.color("dim", 0x52000000)
    private val LIQUID_GLASS_SCRIM get() = LiquidGlassTune.color("scrim", 0x8C000000.toInt())
    private val LIQUID_GLASS_PANEL get() = LiquidGlassTune.color("panel", 0x14000000)

    enum class Style { AOSP, GLASS, TINTED }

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
     * Whether Liquid Glass owns the shade. It draws its own surfaces, so the shade color style
     * steps aside while the shade blurs. Without blur the opaque panel of the style stays.
     */
    private fun glassShade(context: Context, blurSupported: Boolean): Boolean =
        blurSupported && LiquidGlass.isEnabled(context)

    @JvmStatic
    fun shadePanel(context: Context, blurSupported: Boolean, withScrim: Boolean): Int {
        // The flat Nothing OS panel is opaque, with no blur or wallpaper showing.
        if (isNothingFlatPanel(context)) return context.getColor(R.color.nothing_os_panel)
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

    /**
     * Background behind the notifications in the combined shade. It follows the shade color style
     * like the panel does, so that both halves of the shade match.
     */
    @JvmStatic
    fun combinedNotificationBackground(context: Context, blurSupported: Boolean): Int =
        if (style(context) == Style.AOSP && !isNothingFlatPanel(context)) {
            SurfaceEffectColors.surfaceEffect0(context)
        } else {
            notificationScrim(context, blurSupported)
        }

    @JvmStatic
    fun shadePanelScrimBehind(context: Context): Int =
        if (glassShade(context, blurSupported = true)) LIQUID_GLASS_SCRIM
        else context.resources.getColor(com.android.internal.R.color.shade_panel_scrim, context.theme)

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
     * Whether Quick Settings has the Nothing style with the flat panel of Nothing OS 5. It is a
     * snapshot state, because the scenes are always composed and have to pick up a new style by
     * themselves.
     */
    private var nothingFlatPanel by mutableStateOf(false)

    /** Whether the panel is flat and opaque, with nothing on it that is made for glass. */
    @JvmStatic
    fun isNothingFlatPanel(context: Context): Boolean {
        ensureObservingStyle(context)
        return nothingFlatPanel
    }

    private fun updateQsPanelStyle(context: Context) {
        val resolver = context.contentResolver
        val style =
            Settings.System.getIntForUser(
                resolver, Settings.System.QS_PANEL_STYLE, 0, UserHandle.USER_CURRENT)
        val palette =
            Settings.System.getIntForUser(
                resolver,
                Settings.System.QS_NOTHING_COLOR_STYLE,
                NothingQsPalette.FLAT.ordinal,
                UserHandle.USER_CURRENT,
            )
        val isFlat =
            ModularQsStyle.fromSetting(style) == ModularQsStyle.NOTHING_OS &&
                NothingQsPalette.fromSetting(palette) == NothingQsPalette.FLAT
        // The first read can come from a snapshot that can't be written to.
        Snapshot.global { nothingFlatPanel = isFlat }
    }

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
        val qsStyleObserver =
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) = updateQsPanelStyle(app)
            }
        listOf(Settings.System.QS_PANEL_STYLE, Settings.System.QS_NOTHING_COLOR_STYLE).forEach {
            app.contentResolver.registerContentObserver(
                Settings.System.getUriFor(it), false, qsStyleObserver, UserHandle.USER_ALL)
        }
        updateQsPanelStyle(app)
        app.registerReceiverForAllUsers(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    invalidateStyle()
                    updateQsPanelStyle(app)
                }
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
                panelColor(context, true), shadePanelScrimBehind(context))
            else panelColor(context, true)
        } else {
            shadePanelFallback(context)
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
            panelColor(context, false)
        }
    }

    private fun notificationScrimStandard(context: Context): Int =
        ColorUtils.setAlphaComponent(
            context.getColor(R.color.notification_scrim_base), (0.5f * 255).toInt())

    private fun notificationScrimFallback(context: Context): Int =
        context.getColor(R.color.notification_scrim_fallback)
}
