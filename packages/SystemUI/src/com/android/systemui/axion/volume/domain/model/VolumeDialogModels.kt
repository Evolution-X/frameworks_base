/*
 * Copyright (C) 2025 Axion OS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.axion.volume.domain.model

import android.media.AudioManager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.RingVolume
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeMute
import androidx.compose.ui.graphics.vector.ImageVector

enum class AxionRingerMode {
    NORMAL,
    VIBRATE,
    SILENT
}

data class AxionVolumeDialogState(
    val ringerMode: AxionRingerMode = AxionRingerMode.NORMAL,
    val volumeStreams: List<AxionVolumeStreamModel> = emptyList(),
    val captionsEnabled: Boolean = false,
    val captionsAvailable: Boolean = true,
    val activeStream: Int = AudioManager.STREAM_MUSIC,
    val supportedRingerModes: List<AxionRingerMode> = listOf(
        AxionRingerMode.NORMAL,
        AxionRingerMode.VIBRATE,
        AxionRingerMode.SILENT
    ),
    val appVolumes: List<AxionAppVolumeModel> = emptyList(),
    val activeAppPackageName: String? = null
)

data class AxionAppVolumeModel(
    val packageName: String,
    val label: String,
    val volume: Float,
    val isMuted: Boolean,
    val isActive: Boolean
)

sealed class VolumeSliderItem {
    data class Stream(val model: AxionVolumeStreamModel) : VolumeSliderItem()
    data class AppVolume(val model: AxionAppVolumeModel) : VolumeSliderItem()
}

data class AxionVolumeStreamModel(
    val streamType: Int,
    val level: Float,
    val isMuted: Boolean,
    val maxLevel: Int,
    val minLevel: Int,
    val isRoutedToBluetooth: Boolean = false,
) {
    val streamInfo: AxionStreamInfo
        get() = AxionStreamInfo.fromStreamType(streamType)
    
    val icon: ImageVector
        get() = when {
            streamType == AudioManager.STREAM_MUSIC && isRoutedToBluetooth -> Icons.Filled.BluetoothAudio
            isMuted -> streamInfo.mutedIcon
            else -> streamInfo.icon
        }
    
    val mutedIcon: ImageVector
        get() = when {
            streamType == AudioManager.STREAM_MUSIC && isRoutedToBluetooth -> Icons.Filled.BluetoothDisabled
            else -> streamInfo.mutedIcon
        }
}

enum class AxionStreamInfo(
    val streamType: Int,
    val icon: ImageVector,
    val mutedIcon: ImageVector,
) {
    MUSIC(
        streamType = AudioManager.STREAM_MUSIC,
        icon = Icons.Filled.MusicNote,
        mutedIcon = Icons.AutoMirrored.Filled.VolumeOff,
    ),
    RING(
        streamType = AudioManager.STREAM_RING,
        icon = Icons.Filled.RingVolume,
        mutedIcon = Icons.Filled.VolumeOff,
    ),
    ALARM(
        streamType = AudioManager.STREAM_ALARM,
        icon = Icons.Filled.Alarm,
        mutedIcon = Icons.Filled.Alarm,
    ),
    VOICE_CALL(
        streamType = AudioManager.STREAM_VOICE_CALL,
        icon = Icons.Filled.PhoneInTalk,
        mutedIcon = Icons.Filled.Call,
    ),
    NOTIFICATION(
        streamType = AudioManager.STREAM_NOTIFICATION,
        icon = Icons.Filled.Notifications,
        mutedIcon = Icons.Filled.NotificationsOff,
    ),
    BLUETOOTH_SCO(
        streamType = AudioManager.STREAM_BLUETOOTH_SCO,
        icon = Icons.Filled.Bluetooth,
        mutedIcon = Icons.Filled.Bluetooth,
    ),
    UNKNOWN(
        streamType = -1,
        icon = Icons.Filled.MusicNote,
        mutedIcon = Icons.AutoMirrored.Filled.VolumeOff,
    );

    companion object {
        fun fromStreamType(streamType: Int): AxionStreamInfo =
            entries.find { it.streamType == streamType } ?: UNKNOWN
    }
}