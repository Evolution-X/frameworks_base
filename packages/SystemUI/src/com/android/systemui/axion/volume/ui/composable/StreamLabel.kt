/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.axion.volume.ui.composable

import android.media.AudioManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.android.systemui.res.R

@Composable
internal fun streamLabel(streamType: Int): String =
    stringResource(
        when (streamType) {
            AudioManager.STREAM_ALARM -> com.android.internal.R.string.volume_alarm
            AudioManager.STREAM_NOTIFICATION ->
                com.android.internal.R.string.volume_icon_description_notification
            AudioManager.STREAM_RING -> com.android.internal.R.string.volume_icon_description_ringer
            AudioManager.STREAM_VOICE_CALL ->
                com.android.internal.R.string.volume_icon_description_incall
            AudioManager.STREAM_BLUETOOTH_SCO ->
                com.android.internal.R.string.volume_icon_description_bluetooth
            AudioManager.STREAM_MUSIC -> com.android.internal.R.string.volume_icon_description_media
            else -> R.string.media_output_dialog_accessibility_seekbar
        }
    )
