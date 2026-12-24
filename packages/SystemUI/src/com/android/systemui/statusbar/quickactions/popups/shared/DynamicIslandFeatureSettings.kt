/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.systemui.statusbar.quickactions.popups.shared

import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine

object DynamicIslandFeatureSettings {
    const val MEDIA_CONTROLS = "status_bar_dynamic_island_media_controls"
    const val REDESIGNED_MEDIA = "status_bar_dynamic_island_redesigned_media"
    const val SCREEN_RECORDING = "status_bar_dynamic_island_screen_recording"
    const val ALARMS = "status_bar_dynamic_island_alarms"
    const val CHARGING = "status_bar_dynamic_island_charging"
    const val BLUETOOTH = "status_bar_dynamic_island_bluetooth"
    const val HOTSPOT = "status_bar_dynamic_island_hotspot"
    const val VPN = "status_bar_dynamic_island_vpn"
    const val CALLS = "status_bar_dynamic_island_calls"
    const val LOCKSCREEN = "status_bar_dynamic_island_lockscreen"
    const val UNLOCK = "status_bar_dynamic_island_unlock"
    const val NOTIFICATIONS = "status_bar_dynamic_island_notifications"
    const val ONGOING_ACTIVITIES = "status_bar_dynamic_island_ongoing_activities"
    const val RINGER = "status_bar_dynamic_island_ringer"
    const val CLIPBOARD = "status_bar_dynamic_island_clipboard"
    const val TIMER = "status_bar_dynamic_island_timer"
    const val AUDIO_RECORDING = "status_bar_dynamic_island_audio_recording"
    const val NOW_PLAYING = "status_bar_dynamic_island_now_playing"
    const val RECENT_APPS = "status_bar_dynamic_island_recent_apps"
    const val FLASHLIGHT = "status_bar_dynamic_island_flashlight"
    const val STOPWATCH = "status_bar_dynamic_island_stopwatch"
    const val LIVE_UPDATES = "status_bar_dynamic_island_live_updates"
    const val LIVE_SCORES = "status_bar_dynamic_island_live_scores"
    const val SHOW_LYRICS = "status_bar_dynamic_island_lyrics"
    const val WIDTH_SCALE = "status_bar_dynamic_island_width_scale"
    const val HEIGHT_SCALE = "status_bar_dynamic_island_height_scale"
    const val POPUP_COLOR_MODE = "status_bar_dynamic_island_popup_color_mode"
    const val OFFSET_X_DP10 = "status_bar_dynamic_island_offset_x_dp10"
    const val OFFSET_Y_DP10 = "status_bar_dynamic_island_offset_y_dp10"
    const val LANDSCAPE_TOP = "status_bar_dynamic_island_landscape_top"
    const val STATUS_GLOW = "status_bar_dynamic_island_status_glow"
    private const val OFFSET_DP10_LIMIT = 200

    const val SCALE_MIN = 0.7f
    const val SCALE_MAX = 1.4f
    private const val SCALE_DEFAULT = 1.0f
    private const val SCALE_PERCENT_DEFAULT = 100

    /** Cards morph out of the island capsule and back into it (1) instead of the reveal (0). */
    const val FLUID_MOTION = "status_bar_dynamic_island_fluid_motion"

    /** Open cards from the top of the capsule, over the camera cutout, instead of below it. */
    const val COVER_CUTOUT = "status_bar_dynamic_island_cover_cutout"
    /** Extra vertical offset of opened cards, in dp. */
    const val CARD_TOP_OFFSET = "status_bar_dynamic_island_card_top_offset"
    /** Space between opened cards and the left and right screen edges, in dp. */
    const val CARD_SIDE_MARGIN = "status_bar_dynamic_island_card_side_margin"
    /** Extra padding inside opened cards, in dp. */
    const val CARD_PADDING = "status_bar_dynamic_island_card_padding"

    const val CARD_TOP_OFFSET_MIN = -24
    const val CARD_TOP_OFFSET_MAX = 100
    const val CARD_SIDE_MARGIN_DEFAULT = 8
    const val CARD_SIDE_MARGIN_MAX = 48
    const val CARD_PADDING_MAX = 24

    const val POPUP_COLOR_MODE_DEFAULT = 0
    const val POPUP_COLOR_MODE_BLUR = 1
    const val POPUP_COLOR_MODE_SOLID_BLACK = 2

    fun ContentResolver.readDynamicIslandPopupColorMode(): Int {
        return Settings.System.getIntForUser(
            this,
            POPUP_COLOR_MODE,
            POPUP_COLOR_MODE_DEFAULT,
            UserHandle.USER_CURRENT,
        )
    }

    fun observeDynamicIslandPopupColorMode(context: Context): Flow<Int> =
        callbackFlow {
            val observer =
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        trySend(context.contentResolver.readDynamicIslandPopupColorMode())
                    }
                }
            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(POPUP_COLOR_MODE),
                false,
                observer,
                UserHandle.USER_ALL,
            )
            trySend(context.contentResolver.readDynamicIslandPopupColorMode())
            awaitClose { context.contentResolver.unregisterContentObserver(observer) }
        }

    fun ContentResolver.readDynamicIslandInt(key: String, defaultValue: Int): Int =
        Settings.System.getIntForUser(this, key, defaultValue, UserHandle.USER_CURRENT)

    fun observeDynamicIslandInt(context: Context, key: String, defaultValue: Int): Flow<Int> =
        callbackFlow {
            val observer =
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        trySend(context.contentResolver.readDynamicIslandInt(key, defaultValue))
                    }
                }
            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(key),
                false,
                observer,
                UserHandle.USER_ALL,
            )
            trySend(context.contentResolver.readDynamicIslandInt(key, defaultValue))
            awaitClose { context.contentResolver.unregisterContentObserver(observer) }
        }

    fun ContentResolver.readDynamicIslandFeatureEnabled(
        key: String,
        defaultValue: Boolean = true,
    ): Boolean {
        return Settings.System.getIntForUser(
            this,
            key,
            if (defaultValue) 1 else 0,
            UserHandle.USER_CURRENT,
        ) != 0
    }

    /** Island offset in px; stored as 0.1dp units (same convention as cutout progress offsets). */
    fun ContentResolver.readDynamicIslandOffsetPx(key: String, density: Float): Float {
        val dp10 =
            Settings.System.getIntForUser(this, key, 0, UserHandle.USER_CURRENT)
                .coerceIn(-OFFSET_DP10_LIMIT, OFFSET_DP10_LIMIT)
        return dp10 / 10f * density
    }

    fun ContentResolver.readDynamicIslandScale(key: String): Float {
        val percent =
            Settings.System.getIntForUser(
                this,
                key,
                SCALE_PERCENT_DEFAULT,
                UserHandle.USER_CURRENT,
            )
        return (percent / 100f).coerceIn(SCALE_MIN, SCALE_MAX)
    }

    fun observeDynamicIslandFeatureEnabled(
        context: Context,
        key: String,
        defaultValue: Boolean = true,
    ): Flow<Boolean> =
        callbackFlow {
            val observer =
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        trySend(
                            context.contentResolver.readDynamicIslandFeatureEnabled(
                                key,
                                defaultValue,
                            )
                        )
                    }
                }

            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(key),
                false,
                observer,
                UserHandle.USER_ALL,
            )
            trySend(context.contentResolver.readDynamicIslandFeatureEnabled(key, defaultValue))
            awaitClose { context.contentResolver.unregisterContentObserver(observer) }
        }

    /** Whether the island is on and shows what [key] stands for, so a stock chip need not. */
    fun observeShownByIsland(context: Context, key: String): Flow<Boolean> =
        combine(
            observeDynamicIslandFeatureEnabled(
                context,
                Settings.System.STATUS_BAR_SHOW_DYNAMIC_ISLAND,
                defaultValue = false,
            ),
            observeDynamicIslandFeatureEnabled(context, key),
        ) { island, feature ->
            island && feature
        }

    fun observeDynamicIslandScale(
        context: Context,
        key: String,
    ): Flow<Float> =
        callbackFlow {
            val observer =
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        trySend(context.contentResolver.readDynamicIslandScale(key))
                    }
                }

            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(key),
                false,
                observer,
                UserHandle.USER_ALL,
            )
            trySend(context.contentResolver.readDynamicIslandScale(key))
            awaitClose { context.contentResolver.unregisterContentObserver(observer) }
        }
}
