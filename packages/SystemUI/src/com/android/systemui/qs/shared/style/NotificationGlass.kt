/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.util.TypedValue
import android.widget.TextView
import com.android.internal.graphics.drawable.AxBlurCustomization
import com.android.systemui.cos.CosFeature
import com.android.systemui.res.R
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.abs
import kotlin.math.roundToInt

/** The look of notifications on Liquid Glass: their cards, heads-ups and text. */
object NotificationGlass {
    /** Blur behind a heads-up, percent of the default. */
    private const val BLUR = "liquid_glass_notif_blur"
    /** Moves the cards towards black (-100) or white (100). */
    private const val TINT = "liquid_glass_notif_tint"
    private const val HEADER_SIZE = "liquid_glass_notif_header_size"
    private const val HEADER_WEIGHT = "liquid_glass_notif_header_weight"
    private const val TITLE_WEIGHT = "liquid_glass_notif_title_weight"

    private const val DEFAULT_WEIGHT = 650

    private const val COS_HEADS_UP_BLUR_DP = 14f
    private const val APPLY_DELAY_MS = 200L
    /** The blur tint reaches the glass through its own listener first. */
    private const val AX_TINT_DELAY_MS = 400L

    fun interface Listener {
        /** Called on the main thread once the look has changed and rests. */
        fun onLookChanged(textChanged: Boolean)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()
    private var observing = false
    private var textChanged = false
    private val notify = Runnable {
        val text = textChanged
        textChanged = false
        listeners.forEach { it.onLookChanged(text) }
    }

    /** Whether the shade can blur now, without which its panels are opaque. */
    private var blurSupported = false

    @JvmStatic
    fun addListener(context: Context, listener: Listener) {
        listeners.add(listener)
        if (observing) return
        observing = true
        val axTint =
            listOf(
                    AxBlurCustomization.TINT_ENABLED,
                    AxBlurCustomization.TINT_MODE,
                    AxBlurCustomization.TINT_COLOR,
                    AxBlurCustomization.TINT_ALPHA,
                )
                .map { Settings.Global.getUriFor(it) }
        // These only change the background of a card, the rest needs its views again.
        val cards =
            listOf(BLUR, TINT, LiquidGlassTune.LOCK_BLUR).map { Settings.Secure.getUriFor(it) } +
                axTint +
                // The ColorOS shade comes and goes with its panel.
                Settings.System.getUriFor(Settings.System.QS_PANEL_STYLE)
        val text =
            listOf(
                    "liquid_glass",
                    CosFeature.Shade.key,
                    CosFeature.ALL,
                    HEADER_SIZE,
                    HEADER_WEIGHT,
                    TITLE_WEIGHT,
                )
                .map { Settings.Secure.getUriFor(it) }
        val observer =
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    changed(
                        text = uri !in cards,
                        delay = if (uri in axTint) AX_TINT_DELAY_MS else APPLY_DELAY_MS,
                    )
                }
            }
        for (uri in cards + text) {
            context.contentResolver.registerContentObserver(
                uri,
                false,
                observer,
                UserHandle.USER_ALL,
            )
        }
    }

    @JvmStatic
    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    @JvmStatic
    fun setBlurSupported(supported: Boolean) {
        if (blurSupported == supported) return
        blurSupported = supported
        changed(text = false, delay = 0L)
    }

    private fun changed(text: Boolean, delay: Long) {
        textChanged = textChanged || text
        // A slider writes on every step.
        handler.removeCallbacks(notify)
        handler.postDelayed(notify, delay)
    }

    /** Whether the notifications of the shade sit on glass. */
    @JvmStatic
    fun isShadeOnGlass(context: Context): Boolean =
        blurSupported && LiquidGlassShade.ownsShade(context)

    /** The context for text right on the glass, which is white in both themes. */
    @JvmStatic
    fun textContext(context: Context): Context =
        if (isShadeOnGlass(context)) LiquidGlass.whiteShadeContext(context) else context

    /**
     * The fill of a see-through card, over the blur of the shade or, with [ownBlur], right over an
     * app or the wallpaper.
     */
    @JvmStatic
    fun surface(context: Context, ownBlur: Boolean): Int {
        val fill =
            if (ownBlur || !isNight(context)) LockscreenGlass.surface(context)
            else LiquidGlass.viewSurface()
        return tint(fill, get(context, TINT, 0).coerceIn(-100, 100) / 100f)
    }

    /** The material of the window blur behind a heads-up: the one of ColorOS, or plain glass. */
    @JvmStatic
    fun headsUpMaterial(context: Context, dark: Int, light: Int): Int =
        if (!LiquidGlassShade.isCosStyle(context)) 0 else if (isNight(context)) dark else light

    /** The radius of the window blur behind a heads-up, never 0 as that drops its glass. */
    @JvmStatic
    fun headsUpBlurRadius(context: Context, default: Int): Int {
        val radius =
            if (LiquidGlassShade.isCosStyle(context)) {
                COS_HEADS_UP_BLUR_DP * context.resources.displayMetrics.density
            } else {
                default.toFloat()
            }
        return (radius * get(context, BLUR, 100).coerceIn(0, 200) / 100f)
            .roundToInt()
            .coerceAtLeast(1)
    }

    /** Draws the app name of a header at the size and weight set for glass. */
    @JvmStatic
    fun styleAppName(text: TextView?) {
        if (text == null || !LiquidGlass.isEnabled(text.context)) return
        setWeight(text, get(text.context, HEADER_WEIGHT, DEFAULT_WEIGHT))
        // The view is updated in place, so scale the size it came with.
        val tag = R.id.notification_glass_text_size
        val size = text.getTag(tag) as? Float ?: text.textSize.also { text.setTag(tag, it) }
        val scale = get(text.context, HEADER_SIZE, 100).coerceIn(80, 130) / 100f
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * scale)
    }

    /** Draws the title of a notification at the weight set for glass. */
    @JvmStatic
    fun styleTitle(text: TextView?) {
        if (text == null || !LiquidGlass.isEnabled(text.context)) return
        setWeight(text, get(text.context, TITLE_WEIGHT, DEFAULT_WEIGHT))
    }

    private fun setWeight(text: TextView, value: Int) {
        val weight = value.coerceIn(100, 1000)
        val typeface = text.typeface
        text.typeface = Typeface.create(typeface, weight, typeface?.isItalic == true)
        // A variable font, such as Urbanist, sets the weight on its axis.
        text.fontVariationSettings = "'wght' $weight"
    }

    private fun isNight(context: Context): Boolean =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES

    private fun get(context: Context, key: String, default: Int): Int =
        Settings.Secure.getIntForUser(
            context.contentResolver,
            key,
            default,
            UserHandle.USER_CURRENT,
        )

    private fun tint(color: Int, amount: Float): Int {
        if (amount == 0f) return color
        val target = if (amount > 0f) 255 else 0
        val t = abs(amount)
        fun mix(c: Int) = (c + (target - c) * t).roundToInt()
        val alpha = Color.alpha(color)
        return Color.argb(
            (alpha + (255 - alpha) * t * 0.35f).roundToInt(),
            mix(Color.red(color)),
            mix(Color.green(color)),
            mix(Color.blue(color)),
        )
    }
}
