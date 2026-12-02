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
    MobileIcons("cos_mobile_icons"),
    Island("cos_island", defaultOn = true);

    companion object {
        const val ALL = "cos_experience"
    }
}

object CosFeatures {
    private val states = HashMap<CosFeature, MutableStateFlow<Boolean>>()

    @JvmStatic
    fun isOn(context: Context, feature: CosFeature): Boolean {
        if (feature == CosFeature.Shade) migrateShadeDefault(context)
        val resolver = context.contentResolver
        val all = Settings.Secure.getInt(resolver, CosFeature.ALL, if (feature.defaultOn) 1 else 0)
        return Settings.Secure.getInt(resolver, feature.key, all) == 1
    }

    @Volatile private var shadeDefaultMigrated = false

    /**
     * The Shade part used to turn itself on while neither it nor the master switch was set, when
     * the ColorOS Liquid Glass style or the ColorOS QS panel was picked, so picking a QS layout
     * changed the whole shade. It is off until it is set now, as each part is. Once, set it for
     * whom that old default had it on, so their shade stays as it is.
     */
    private fun migrateShadeDefault(context: Context) {
        if (shadeDefaultMigrated) return
        shadeDefaultMigrated = true
        val resolver = context.contentResolver
        if (Settings.Secure.getInt(resolver, SHADE_DEFAULT_MIGRATED, 0) == 1) return
        if (
            Settings.Secure.getString(resolver, CosFeature.ALL) == null &&
                Settings.Secure.getString(resolver, CosFeature.Shade.key) == null &&
                (Settings.Secure.getIntForUser(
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
                    ) == QS_PANEL_STYLE_COLOROS)
        ) {
            Settings.Secure.putInt(resolver, CosFeature.Shade.key, 1)
        }
        Settings.Secure.putInt(resolver, SHADE_DEFAULT_MIGRATED, 1)
    }

    private const val SHADE_DEFAULT_MIGRATED = "cos_shade_default_migrated"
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
                }
            }
        }
}

@Composable
fun rememberCosFeature(feature: CosFeature): Boolean {
    val on by CosFeatures.state(LocalContext.current, feature).collectAsState()
    return on
}
