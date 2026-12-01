/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.cos

import android.content.Context
import androidx.annotation.RawRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty
import com.android.systemui.res.R
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The clips that the tiles of ColorOS play when they are switched on or off. */
internal object CosTileLottie {
    /** Both start with the colors of the state the tile leaves. */
    data class Clips(@RawRes val on: Int, @RawRes val off: Int?)

    private val compositions = ConcurrentHashMap<Int, Result<LottieComposition>>()

    fun clips(spec: String?): Clips? =
        when (spec) {
            "wifi", "internet" -> Clips(R.raw.cos_tile_wifi_on, R.raw.cos_tile_wifi_on)
            "bt" -> Clips(R.raw.cos_tile_bluetooth_on, R.raw.cos_tile_bluetooth_on)
            "cell" -> Clips(R.raw.cos_tile_cellular_on, R.raw.cos_tile_cellular_on)
            "airplane" -> Clips(R.raw.cos_tile_airplane_on, null)
            "dnd" -> Clips(R.raw.cos_tile_dnd_on, R.raw.cos_tile_dnd_on)
            "location" -> Clips(R.raw.cos_tile_location_on, null)
            "rotation" -> Clips(R.raw.cos_tile_rotation_on, R.raw.cos_tile_rotation_off)
            "flashlight" -> Clips(R.raw.cos_tile_flashlight_on, null)
            "hotspot" -> Clips(R.raw.cos_tile_hotspot_on, R.raw.cos_tile_hotspot_on)
            "nfc" -> Clips(R.raw.cos_tile_nfc_on, R.raw.cos_tile_nfc_off)
            "night" -> Clips(R.raw.cos_tile_night_light_on, R.raw.cos_tile_night_light_off)
            else -> null
        }

    /** Whether the icon shows more than on and off, so that the clip only plays in between. */
    fun keepsOwnIcon(spec: String?) = spec == "wifi" || spec == "internet" || spec == "cell"

    fun cached(@RawRes res: Int): LottieComposition? = compositions[res]?.getOrNull()

    /** Parses the clip [res] once and keeps it. */
    suspend fun composition(context: Context, @RawRes res: Int): LottieComposition? =
        compositions
            .getOrPut(res) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val json =
                            context.resources.openRawResource(res).bufferedReader().use {
                                it.readText()
                            }
                        LottieCompositionFactory.fromJsonStringSync(json, "cos_tile_$res").value!!
                    }
                }
            }
            .getOrNull()
}

/**
 * Draws the clip of the tile [spec], which plays when [active] changes. [color] is the one of the
 * icon in the current state, [offColor] the one of the inactive tile until it has been seen.
 *
 * Returns false without drawing when the tile should show its own icon.
 */
@Composable
internal fun cosTileLottie(
    spec: String?,
    active: Boolean,
    color: Color,
    offColor: Color,
    size: Dp,
    modifier: Modifier = Modifier,
): Boolean {
    val clips = CosTileLottie.clips(spec) ?: return false
    val context = LocalContext.current
    var shown by remember(spec) { mutableStateOf(CosTileLottie.cached(clips.on)) }
    var from by remember(spec) { mutableStateOf(active) }
    var playing by remember(spec) { mutableStateOf(false) }
    val progress = remember(spec) { Animatable(if (active) 1f else 0f) }

    // A clip goes from one color to the other, but the tile only has the current one.
    var on by remember(spec) { mutableStateOf(color) }
    var off by remember(spec) { mutableStateOf(offColor) }
    if (active) on = color else off = color

    LaunchedEffect(spec, active) {
        val forward = CosTileLottie.composition(context, clips.on)
        val turn =
            if (active) forward else clips.off?.let { CosTileLottie.composition(context, it) }
        val changed = from != active
        from = active
        playing = changed && turn != null
        if (changed && turn != null) {
            progress.snapTo(0f)
            shown = turn
            progress.animateTo(1f, tween(turn.duration.toInt(), easing = LinearEasing))
            playing = false
        }
        progress.snapTo(if (active) 1f else 0f)
        shown = forward
    }

    val composition = shown ?: return false
    if (!playing && CosTileLottie.keepsOwnIcon(spec)) return false
    val turningOff = playing && !active
    val start = (if (turningOff) on else off).toArgb()
    val end = (if (turningOff) off else on).toArgb()
    val properties =
        rememberLottieDynamicProperties(
            rememberLottieDynamicProperty(LottieProperty.COLOR, start, "**", "startFill", "**"),
            rememberLottieDynamicProperty(LottieProperty.COLOR, end, "**", "endFill", "**"),
            rememberLottieDynamicProperty(
                LottieProperty.STROKE_COLOR,
                start,
                "**",
                "startStroke",
                "**",
            ),
            rememberLottieDynamicProperty(
                LottieProperty.STROKE_COLOR,
                end,
                "**",
                "endStroke",
                "**",
            ),
        )
    LottieAnimation(
        composition = composition,
        progress = { progress.value },
        dynamicProperties = properties,
        modifier = modifier.size(size),
    )
    return true
}
