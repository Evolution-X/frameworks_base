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
import androidx.compose.material3.SliderColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * The colors of the Quick Settings sliders with Liquid Glass: they keep the Monet colors of the
 * theme on a glass track, or take the iOS look, a white fill with an accent colored icon, as
 * Evolver's liquid_glass_slider_style picks.
 */
object LiquidGlassSliders {
    private const val SETTING = "liquid_glass_slider_style"
    private const val STYLE_IOS = 1

    private var iosState: State<Boolean>? = null

    fun ios(context: Context): State<Boolean> =
        iosState
            ?: synchronized(this) {
                iosState
                    ?: run {
                        val resolver = context.applicationContext.contentResolver
                        val read = {
                            Settings.Secure.getIntForUser(
                                resolver,
                                SETTING,
                                0,
                                UserHandle.USER_CURRENT,
                            ) == STYLE_IOS
                        }
                        val value = mutableStateOf(read())
                        resolver.registerContentObserver(
                            Settings.Secure.getUriFor(SETTING),
                            false,
                            object : ContentObserver(Handler(Looper.getMainLooper())) {
                                override fun onChange(selfChange: Boolean) {
                                    value.value = read()
                                }
                            },
                            UserHandle.USER_ALL,
                        )
                        value.also { iosState = it }
                    }
            }
}

/** Whether the glass sliders take the iOS look; the Monet colors of the theme otherwise. */
val liquidGlassIosSliders: Boolean
    @Composable get() = LiquidGlassSliders.ios(LocalContext.current).value

/** A white fill on the glass track, with the ticks and icons in [accent]. */
fun SliderColors.iosGlass(accent: Color): SliderColors =
    copy(
        thumbColor = Color.White,
        activeTrackColor = Color.White,
        inactiveTrackColor = LiquidGlassControl,
        activeTickColor = accent,
        inactiveTickColor = Color.White,
    )
