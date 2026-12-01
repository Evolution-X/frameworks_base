/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.cos

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class CosFeature(val key: String, val defaultOn: Boolean = false) {
    AppMotion("cos_app_motion", defaultOn = true),
    Recents("cos_recents"),
    Shade("cos_shade"),
    QuickSettings("cos_qs"),
    MediaLights("cos_media"),
    LockscreenMedia("cos_lockscreen_media"),
    LockscreenGlass("cos_lockscreen_glass"),
    Clock("cos_clock"),
    Volume("cos_volume"),
    Island("cos_island");

    companion object {
        const val ALL = "cos_experience"
    }
}

object CosFeatures {
    private val states = HashMap<CosFeature, MutableStateFlow<Boolean>>()

    @JvmStatic
    fun isOn(context: Context, feature: CosFeature): Boolean {
        if (feature == CosFeature.Island) return true
        val resolver = context.contentResolver
        val default = if (feature == CosFeature.Shade) shadeDefault(context) else feature.defaultOn
        val all = Settings.Secure.getInt(resolver, CosFeature.ALL, if (default) 1 else 0)
        return Settings.Secure.getInt(resolver, feature.key, all) == 1
    }

    /**
     * What the Shade part is until it or the master switch has been set: on when the ColorOS
     * Liquid Glass style or the ColorOS QS panel is picked, which is what the user had before the
     * part existed.
     */
    private fun shadeDefault(context: Context): Boolean {
        val resolver = context.contentResolver
        return Settings.Secure.getIntForUser(
            resolver,
            LIQUID_GLASS_STYLE,
            0,
            UserHandle.USER_CURRENT,
        ) == LIQUID_GLASS_STYLE_COLOROS ||
            Settings.System.getIntForUser(
                resolver,
                Settings.System.QS_PANEL_STYLE,
                0,
                UserHandle.USER_CURRENT,
            ) == QS_PANEL_STYLE_COLOROS
    }

    private const val LIQUID_GLASS_STYLE = "liquid_glass_style"
    private const val LIQUID_GLASS_STYLE_COLOROS = 1
    private const val QS_PANEL_STYLE_COLOROS = 2

    @JvmStatic
    fun state(context: Context, feature: CosFeature): StateFlow<Boolean> =
        synchronized(states) {
            states.getOrPut(feature) {
                val app = context.applicationContext
                MutableStateFlow(isOn(app, feature)).also { flow ->
                    val observer =
                        object : ContentObserver(Handler(Looper.getMainLooper())) {
                            override fun onChange(selfChange: Boolean) {
                                flow.value = isOn(app, feature)
                            }
                        }
                    val resolver = app.contentResolver
                    resolver.registerContentObserver(
                        Settings.Secure.getUriFor(CosFeature.ALL),
                        false,
                        observer,
                    )
                    resolver.registerContentObserver(
                        Settings.Secure.getUriFor(feature.key),
                        false,
                        observer,
                    )
                    if (feature == CosFeature.Shade) {
                        resolver.registerContentObserver(
                            Settings.Secure.getUriFor(LIQUID_GLASS_STYLE),
                            false,
                            observer,
                        )
                        resolver.registerContentObserver(
                            Settings.System.getUriFor(Settings.System.QS_PANEL_STYLE),
                            false,
                            observer,
                        )
                    }
                }
            }
        }
}

@Composable
fun rememberCosFeature(feature: CosFeature): Boolean {
    val on by CosFeatures.state(LocalContext.current, feature).collectAsState()
    return on
}
