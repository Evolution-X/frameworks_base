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

package com.android.systemui.statusbar.quickactions.popups.shared.model

/** Presentation categories of the system events shown by the dynamic island. */
enum class SystemEventKind {
    Charging,
    Unlock,
    Bluetooth,
    Hotspot,
    Vpn,
    Ringer,
    Clipboard,
    Call,
    Notification,
    Ongoing,
    Timer,
    Recording,
    NowPlaying,
    RecentApps,
    LiveUpdate,
}

enum class BluetoothBatteryComponent {
    LeftEarbud,
    RightEarbud,
    Case,
}

data class BluetoothBatteryModel(
    val label: String,
    val level: Int,
    val component: BluetoothBatteryComponent,
    val isCharging: Boolean = false,
)
