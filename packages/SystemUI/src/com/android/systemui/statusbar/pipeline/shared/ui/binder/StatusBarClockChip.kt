/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.ui.binder

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.view.View
import androidx.core.graphics.ColorUtils
import com.android.systemui.res.R
import com.android.systemui.statusbar.policy.Clock
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

/** The background chip of the status bar clock, for both the view and the compose status bar. */
object StatusBarClockChip {
    data class Config(
        val style: Int,
        val gradientStartColor: Int,
        val gradientEndColor: Int,
        val gradientAngle: Float,
        val gradientMaskText: Boolean,
    )

    /** The chip settings. Auto colors follow the accent, which changes with the wallpaper. */
    fun configs(context: Context): Flow<Config> =
        conflatedCallbackFlow {
                fun send() {
                    trySend(read(context))
                }
                val observer =
                    object : ContentObserver(Handler(Looper.getMainLooper())) {
                        override fun onChange(selfChange: Boolean) = send()
                    }
                val callbacks =
                    object : ComponentCallbacks {
                        override fun onConfigurationChanged(newConfig: Configuration) = send()

                        @Deprecated("Deprecated in Java") override fun onLowMemory() {}
                    }
                KEYS.forEach { key ->
                    context.contentResolver.registerContentObserver(
                        Settings.System.getUriFor(key),
                        false,
                        observer,
                        UserHandle.USER_ALL,
                    )
                }
                context.applicationContext.registerComponentCallbacks(callbacks)
                send()
                awaitClose {
                    context.applicationContext.unregisterComponentCallbacks(callbacks)
                    context.contentResolver.unregisterContentObserver(observer)
                }
            }
            .distinctUntilChanged()

    fun read(context: Context): Config {
        fun setting(key: String, default: Int) =
            Settings.System.getIntForUser(
                context.contentResolver,
                key,
                default,
                UserHandle.USER_CURRENT,
            )

        val (startColor, endColor) =
            ClockChipGradientDrawable.resolveColors(
                colorMode =
                    setting(
                        Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_COLOR_MODE,
                        ClockChipGradientDrawable.COLOR_MODE_AUTO,
                    ),
                customStart =
                    setting(
                        Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_START_COLOR,
                        DEFAULT_GRADIENT_START_COLOR,
                    ),
                customEnd =
                    setting(
                        Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_END_COLOR,
                        DEFAULT_GRADIENT_END_COLOR,
                    ),
                accent = ClockChipGradientDrawable.accentColors(context),
            )
        return Config(
            style = setting(Settings.System.STATUSBAR_CLOCK_CHIP, 0),
            gradientStartColor = startColor,
            gradientEndColor = endColor,
            gradientAngle =
                setting(Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_ANGLE, 0).toFloat(),
            gradientMaskText =
                setting(Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_MASK_TEXT, 0) ==
                    GRADIENT_TEXT_STYLE_MASK,
        )
    }

    /** Removes the chip. The padding of the clock is up to the caller. */
    fun clear(clock: Clock) {
        clock.background = null
        clock.setMaskTextMode(false)
        // Back to the dark/light tint, otherwise a clock that had a filled chip keeps its static
        // color once the chip is gone.
        clock.setStaticColor(false)
    }

    /** Draws the chip on a clock that has none. */
    fun apply(clock: Clock, config: Config) {
        val isGradient = config.style == STYLE_CUSTOM_GRADIENT
        if (!isGradient && config.style !in 1..BACKGROUNDS.size) return

        val resources = clock.resources
        val vertical = resources.getDimensionPixelSize(R.dimen.status_bar_clock_chip_tb_padding)
        val horizontal = resources.getDimensionPixelSize(R.dimen.status_bar_clock_chip_lr_padding)
        if (isGradient) {
            clock.background =
                ClockChipGradientDrawable(
                    startColor = config.gradientStartColor,
                    endColor = config.gradientEndColor,
                    angleDeg = config.gradientAngle,
                )
        } else {
            clock.setBackgroundResource(BACKGROUNDS[config.style - 1])
        }
        clock.setPadding(horizontal, vertical, horizontal, vertical)
        clock.textAlignment = View.TEXT_ALIGNMENT_CENTER

        when {
            isGradient -> {
                clock.setStaticColor(true)
                if (config.gradientMaskText) {
                    // The text is punched out of the chip, so it needs an opaque color.
                    clock.setTextColor(Color.WHITE)
                    clock.setMaskTextMode(true)
                } else {
                    clock.setTextColor(
                        textColorFor(config.gradientStartColor, config.gradientEndColor)
                    )
                }
            }
            // Outlines keep the dark/light tint.
            config.style in OUTLINE_STYLES -> {}
            else -> {
                clock.setStaticColor(true)
                clock.setTextColor(if (config.style in LIGHT_STYLES) TEXT_DARK else Color.WHITE)
            }
        }
    }

    /** White or black clock text, whichever contrasts more with the middle of the gradient. */
    private fun textColorFor(startColor: Int, endColor: Int): Int {
        val mid = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(startColor, endColor, 0.5f), 255)
        val whiteContrast = ColorUtils.calculateContrast(Color.WHITE, mid)
        val blackContrast = ColorUtils.calculateContrast(Color.BLACK, mid)
        return if (whiteContrast >= blackContrast) Color.WHITE else Color.BLACK
    }

    private const val STYLE_CUSTOM_GRADIENT = 13
    private const val GRADIENT_TEXT_STYLE_MASK = 1
    private const val DEFAULT_GRADIENT_START_COLOR = 0xFFFF6B6B.toInt()
    private const val DEFAULT_GRADIENT_END_COLOR = 0xFF4ECDC4.toInt()
    private const val TEXT_DARK = 0xFF1B1B1F.toInt()

    // Chip styles are 1-based and match statusbar_clock_chip. The light ones have a near-white
    // center that needs dark clock text. Keep in sync with Evolver's ClockBackgroundChipPreference.
    private val LIGHT_STYLES = setOf(5)
    private val OUTLINE_STYLES = setOf(2, 8)

    private val BACKGROUNDS =
        intArrayOf(
            R.drawable.sb_date_bg1,
            R.drawable.sb_date_bg2,
            R.drawable.sb_date_bg3,
            R.drawable.sb_date_bg4,
            R.drawable.sb_date_bg5,
            R.drawable.sb_date_bg6,
            R.drawable.sb_date_bg7,
            R.drawable.sb_date_bg8,
            R.drawable.sb_date_bg9,
            R.drawable.sb_date_bg10,
            R.drawable.sb_date_bg11,
            R.drawable.sb_date_bg12,
        )

    private val KEYS =
        listOf(
            Settings.System.STATUSBAR_CLOCK_CHIP,
            Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_START_COLOR,
            Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_END_COLOR,
            Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_ANGLE,
            Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_MASK_TEXT,
            Settings.System.STATUSBAR_CLOCK_CHIP_GRADIENT_COLOR_MODE,
        )
}
