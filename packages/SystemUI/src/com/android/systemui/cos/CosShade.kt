/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.cos

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * The Shade part of the COS experience, with a default that follows what the user picked before
 * the part existed: the ColorOS Liquid Glass style or the ColorOS QS panel. Once the part or the
 * master switch has been set, that value decides and the style no longer matters.
 */
object CosShade {
    private const val UNSET = -1

    /** The value of the Shade part if it or the master switch was ever set, else null. */
    @JvmStatic
    fun explicit(context: Context): Boolean? {
        val resolver = context.contentResolver
        val own = Settings.Secure.getInt(resolver, CosFeature.Shade.key, UNSET)
        if (own != UNSET) return own == 1
        val all = Settings.Secure.getInt(resolver, CosFeature.ALL, UNSET)
        return if (all != UNSET) all == 1 else null
    }

    /** The Shade part, or [fallback] while neither it nor the master switch has been set. */
    @JvmStatic fun isOn(context: Context, fallback: Boolean): Boolean = explicit(context) ?: fallback
}

@Composable
fun rememberCosShade(fallback: Boolean): Boolean {
    val context = LocalContext.current
    var generation by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    generation++
                }
            }
        resolver.registerContentObserver(Settings.Secure.getUriFor(CosFeature.ALL), false, observer)
        resolver.registerContentObserver(
            Settings.Secure.getUriFor(CosFeature.Shade.key),
            false,
            observer,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return remember(context, generation, fallback) { CosShade.isOn(context, fallback) }
}
