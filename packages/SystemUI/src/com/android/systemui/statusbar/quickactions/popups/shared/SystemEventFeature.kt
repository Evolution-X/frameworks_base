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

import com.android.systemui.islandevents.model.IslandEvent

/**
 * The system events the dynamic island can show. Each one has its own switch in the system
 * settings, read through [DynamicIslandFeatureSettings]. The switches that existed before the
 * island gained more events are on unless they were turned off; the added events are opt-in.
 *
 * [notificationType] names the type that [com.android.systemui.islandevents.data.source.NotificationIslandManager]
 * reports for the event, so a type is only requested while its switch is on.
 */
enum class SystemEventFeature(
    val settingKey: String,
    val notificationType: String? = null,
    val defaultEnabled: Boolean = false,
) {
    BATTERY(DynamicIslandFeatureSettings.CHARGING, defaultEnabled = true),
    UNLOCK(DynamicIslandFeatureSettings.UNLOCK),
    BLUETOOTH(DynamicIslandFeatureSettings.BLUETOOTH, defaultEnabled = true),
    HOTSPOT(DynamicIslandFeatureSettings.HOTSPOT, defaultEnabled = true),
    VPN(DynamicIslandFeatureSettings.VPN, defaultEnabled = true),
    CALLS(DynamicIslandFeatureSettings.CALLS, "call", defaultEnabled = true),
    NOTIFICATIONS(DynamicIslandFeatureSettings.NOTIFICATIONS, "notification"),
    ONGOING_ACTIVITIES(DynamicIslandFeatureSettings.ONGOING_ACTIVITIES, "promoted_ongoing"),
    RINGER(DynamicIslandFeatureSettings.RINGER),
    CLIPBOARD(DynamicIslandFeatureSettings.CLIPBOARD),
    TIMER(DynamicIslandFeatureSettings.TIMER, "timer"),
    AUDIO_RECORDING(DynamicIslandFeatureSettings.AUDIO_RECORDING, "audio_recording"),
    NOW_PLAYING(DynamicIslandFeatureSettings.NOW_PLAYING, "now_playing"),
    RECENT_APPS(DynamicIslandFeatureSettings.RECENT_APPS);

    companion object {
        fun forEvent(event: IslandEvent): SystemEventFeature? =
            when (event) {
                is IslandEvent.Charging -> BATTERY
                is IslandEvent.BiometricUnlock -> UNLOCK
                is IslandEvent.Bluetooth -> BLUETOOTH
                is IslandEvent.Call -> CALLS
                is IslandEvent.Notification -> NOTIFICATIONS
                is IslandEvent.PromotedOngoing -> ONGOING_ACTIVITIES
                is IslandEvent.Hotspot -> HOTSPOT
                is IslandEvent.Vpn -> VPN
                is IslandEvent.RingerMode -> RINGER
                is IslandEvent.Clipboard -> CLIPBOARD
                is IslandEvent.Timer -> TIMER
                is IslandEvent.AudioRecording -> AUDIO_RECORDING
                is IslandEvent.NowPlaying -> NOW_PLAYING
                is IslandEvent.AppSwitch -> RECENT_APPS
                else -> null
            }
    }
}
