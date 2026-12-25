/*
 * Copyright (C) 2026 crDroid Android Project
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

package com.android.systemui.brightness.ui.compose

import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.os.UserHandle
import android.os.Vibrator
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.sliderPercentage
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.gradient.GradientColors
import com.android.systemui.gradient.rememberGradient
import com.android.systemui.haptics.slider.SeekableSliderTrackerConfig
import com.android.systemui.haptics.slider.SliderHapticFeedbackConfig
import com.android.systemui.haptics.slider.compose.ui.SliderHapticsViewModel
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.qs.shared.style.LiquidGlassVolume
import com.android.systemui.qs.shared.style.shadeButtonColor
import com.android.systemui.qs.shared.style.shadeButtonIconColor
import com.android.systemui.qs.shared.style.shadeSliderColors
import com.android.systemui.res.R
import kotlin.math.roundToInt

/** Values of [Settings.System.QS_SHOW_VOLUME_SLIDER]. */
internal object VolumeSliderMode {
    /** Brightness slider only. */
    const val OFF = 0
    /** Volume slider next to the brightness slider. */
    const val BESIDE = 1
    /** Volume slider instead of the brightness slider. */
    const val VOLUME_ONLY = 2
    /** Volume slider below the brightness slider. */
    const val BELOW = 3

    const val DEFAULT = OFF
}

@Composable
internal fun rememberVolumeSliderMode(): State<Int> =
    rememberSystemSetting(Settings.System.QS_SHOW_VOLUME_SLIDER, VolumeSliderMode.DEFAULT)

@Composable
private fun rememberSystemSetting(name: String, default: Int): State<Int> {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val state = remember(resolver, name) { mutableIntStateOf(readSetting(resolver, name, default)) }
    DisposableEffect(resolver, name) {
        val observer =
            object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) {
                    context.mainExecutor.execute {
                        state.intValue = readSetting(resolver, name, default)
                    }
                }
            }
        resolver.registerContentObserver(
            Settings.System.getUriFor(name),
            false,
            observer,
            UserHandle.USER_ALL,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return state
}

private fun readSetting(resolver: ContentResolver, name: String, default: Int): Int =
    Settings.System.getIntForUser(resolver, name, default, UserHandle.USER_CURRENT)

/** Media volume slider drawn like the brightness slider, with an optional ringer mode button. */
@Composable
internal fun QsVolumeSlider(
    hapticsViewModelFactory: SliderHapticsViewModel.Factory,
    trackCornerSize: Dp,
    modifier: Modifier = Modifier,
    dimensions: BrightnessSliderDimensions = BrightnessSliderDimensions.Default,
) {
    val context = LocalContext.current
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }
    val streamType = AudioManager.STREAM_MUSIC
    val minVolume = remember(audioManager) { audioManager?.getStreamMinVolume(streamType) ?: 0 }
    // Guard against a degenerate range on odd device configurations.
    val maxVolume =
        remember(audioManager) {
            (audioManager?.getStreamMaxVolume(streamType) ?: 100).coerceAtLeast(minVolume + 1)
        }
    val valueRange = minVolume.toFloat()..maxVolume.toFloat()

    val hapticsEnabled by rememberSystemSetting(Settings.System.QS_BRIGHTNESS_SLIDER_HAPTIC, 1)
    val showRinger by rememberSystemSetting(Settings.System.QS_SHOW_RINGER_MODE, 1)

    var dragging by remember { mutableStateOf(false) }
    var systemVolume by
        remember(audioManager) {
            mutableIntStateOf(audioManager?.getStreamVolume(streamType) ?: minVolume)
        }
    var value by remember(audioManager) { mutableIntStateOf(systemVolume) }
    LaunchedEffect(systemVolume) { if (!dragging) value = systemVolume }
    val animatedValue by
        animateFloatAsState(targetValue = value.toFloat(), label = "VolumeSliderAnimatedValue")

    DisposableEffect(context, audioManager) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    if (
                        intent?.getIntExtra(AudioManager.EXTRA_VOLUME_STREAM_TYPE, -1) == streamType
                    ) {
                        systemVolume =
                            intent.getIntExtra(AudioManager.EXTRA_VOLUME_STREAM_VALUE, systemVolume)
                    }
                }
            }
        context.registerReceiver(
            receiver,
            IntentFilter(AudioManager.VOLUME_CHANGED_ACTION),
            Context.RECEIVER_NOT_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    val interactionSource = remember { MutableInteractionSource() }
    val hapticsViewModel: SliderHapticsViewModel? =
        if (hapticsEnabled != 0) {
            rememberViewModel(traceName = "VolumeSliderHapticsViewModel") {
                hapticsViewModelFactory.create(
                    interactionSource,
                    valueRange,
                    Orientation.Horizontal,
                    SliderHapticFeedbackConfig(
                        maxVelocityToScale = 1f /* slider progress(from 0 to 1) per sec */
                    ),
                    SeekableSliderTrackerConfig(),
                )
            }
        } else {
            null
        }

    val painter =
        painterResource(
            if (value <= minVolume) R.drawable.ic_volume_media_mute else R.drawable.ic_volume_media
        )
    val contentDescription = stringResource(R.string.stream_music)

    val gradient = rememberGradient(Settings.System.QS_BRIGHTNESS_SLIDER_GRADIENT)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        BrightnessSliderContent(
            value = animatedValue,
            onValueChange = {
                dragging = true
                hapticsViewModel?.onValueChange(it)
                val newValue = it.roundToInt().coerceIn(minVolume, maxVolume)
                if (newValue != value) {
                    value = newValue
                    setStreamVolume(audioManager, streamType, newValue)
                }
            },
            valueRange = valueRange,
            iconPainterProvider = { painter },
            onValueChangeFinished = {
                hapticsViewModel?.onValueChangeEnded()
                setStreamVolume(audioManager, streamType, value)
                dragging = false
            },
            modifier =
                Modifier.weight(1f)
                    .sysuiResTag("volume_slider")
                    .semantics(mergeDescendants = true) {
                        this.text = AnnotatedString(contentDescription)
                    }
                    .sliderPercentage {
                        (value - minVolume).toFloat() / (maxVolume - minVolume)
                    },
            interactionSource = interactionSource,
            dimensions = dimensions,
            colors = shadeSliderColors(LiquidGlassVolume, gradient),
            trackCornerSize = trackCornerSize,
            gradient = gradient,
        )

        if (showRinger != 0) {
            Spacer(modifier = Modifier.width(10.dp))
            RingerButton(
                hapticsEnabled = hapticsEnabled != 0,
                buttonSize = dimensions.thumbHeight,
                gradient = gradient,
            )
        }
    }
}

@Composable
private fun RingerButton(hapticsEnabled: Boolean, buttonSize: Dp, gradient: GradientColors?) {
    val context = LocalContext.current
    val view = LocalView.current
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }
    val hasVibrator =
        remember(context) {
            context.getSystemService(Vibrator::class.java)?.hasVibrator() == true
        }

    var ringerMode by remember(audioManager) { mutableIntStateOf(readRingerMode(audioManager)) }

    DisposableEffect(context, audioManager) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) {
                    ringerMode = readRingerMode(audioManager)
                }
            }
        val filter =
            IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION).apply {
                addAction(AudioManager.INTERNAL_RINGER_MODE_CHANGED_ACTION)
            }
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }

    val isOn = ringerMode != AudioManager.RINGER_MODE_SILENT
    val backgroundColor by animateColorAsState(shadeButtonColor(isOn))
    val iconTint by animateColorAsState(shadeButtonIconColor(isOn))
    val animatedCornerRadius by animateDpAsState(if (isOn) 12.dp else buttonSize / 2)
    val shape =
        when (rememberSliderShapeMode()) {
            1 -> CircleShape
            2 -> RoundedCornerShape(12.dp)
            3 -> RoundedCornerShape(0.dp)
            else -> RoundedCornerShape(animatedCornerRadius)
        }

    val iconRes =
        when (ringerMode) {
            AudioManager.RINGER_MODE_VIBRATE -> R.drawable.ic_volume_ringer_vibrate
            AudioManager.RINGER_MODE_SILENT -> R.drawable.ic_speaker_mute
            else -> R.drawable.ic_speaker_on
        }
    val contentDescription =
        when (ringerMode) {
            AudioManager.RINGER_MODE_VIBRATE -> stringResource(R.string.accessibility_ringer_vibrate)
            AudioManager.RINGER_MODE_SILENT -> stringResource(R.string.accessibility_ringer_silent)
            else -> stringResource(R.string.stream_ring)
        }

    IconButton(
        onClick = {
            if (hapticsEnabled) {
                view.performHapticFeedback(
                    if (isOn) HapticFeedbackConstants.TOGGLE_ON
                    else HapticFeedbackConstants.TOGGLE_OFF
                )
            }
            val next = nextRingerMode(ringerMode, hasVibrator)
            // Can throw when DND policy access is not granted; fall back to the real state.
            val applied = runCatching { audioManager?.setRingerModeInternal(next) }.isSuccess
            ringerMode = if (applied) next else readRingerMode(audioManager)
        },
        modifier =
            Modifier.size(buttonSize)
                .clip(shape)
                .background(backgroundColor)
                .buttonGradient(gradient.takeIf { isOn }),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = iconTint,
        )
    }
}

private fun readRingerMode(audioManager: AudioManager?): Int =
    audioManager?.getRingerModeInternal() ?: AudioManager.RINGER_MODE_NORMAL

private fun nextRingerMode(current: Int, hasVibrator: Boolean): Int =
    when {
        current == AudioManager.RINGER_MODE_NORMAL && hasVibrator ->
            AudioManager.RINGER_MODE_VIBRATE
        current == AudioManager.RINGER_MODE_NORMAL || current == AudioManager.RINGER_MODE_VIBRATE ->
            AudioManager.RINGER_MODE_SILENT
        else -> AudioManager.RINGER_MODE_NORMAL
    }

/** Setting the stream volume can throw when a DND policy is active. */
private fun setStreamVolume(audioManager: AudioManager?, streamType: Int, volume: Int) {
    runCatching { audioManager?.setStreamVolume(streamType, volume, 0) }
}
