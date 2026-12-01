/*
 * SPDX-FileCopyrightText: 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.media.controls.ui.compose

import android.graphics.drawable.Drawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.android.systemui.media.controls.shared.MediaSeekBarStyle
import com.android.systemui.media.remedia.ui.viewmodel.MediaNavigationViewModel

/** Resolution used for the seek bar when only a progress fraction is known. */
private const val PROGRESS_STEPS = 10_000L

/** The media seek bar style chosen in Settings, updated when it changes. */
@Composable
fun rememberMediaSeekBarStyle(): State<MediaSeekBarStyle> {
    val context = LocalContext.current
    val flow = remember(context) { MediaSeekBarStyle.observe(context) }
    return flow.collectAsState(initial = remember(context) { MediaSeekBarStyle.read(context) })
}

/**
 * Seek bar for a media navigation view-model drawn in the chosen [style]. Callers keep their own
 * seek bar for [MediaSeekBarStyle.DEFAULT].
 */
@Composable
fun StyledNavigationSeekBar(
    navigation: MediaNavigationViewModel.Showing,
    style: MediaSeekBarStyle,
    artwork: Drawable?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    backgroundColor: Color = Color.White.copy(alpha = 0.3f),
) {
    val current by rememberUpdatedState(navigation)
    AndroidMediaSeekBar(
        progress = navigation.progress,
        durationMs = PROGRESS_STEPS,
        onScrubChange = { current.onScrubChange?.invoke(it) },
        onScrubFinished = { delta ->
            // A cancelled drag is reported with a vertical delta, which the view-model rejects.
            val horizontal = if (delta == Offset.Zero) Offset(1f, 0f) else delta
            current.onScrubFinished?.invoke(horizontal, true)
        },
        style = style,
        artwork = artwork,
        isPlaying = isPlaying,
        enabled = navigation.onScrubChange != null,
        contentDescription = navigation.contentDescription,
        color = color,
        backgroundColor = backgroundColor,
        modifier = modifier,
        isScrubbing = navigation.isScrubbing,
    )
}
