/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import android.graphics.drawable.Drawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.drawable.toBitmap
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieConstants
import com.android.systemui.res.R
import com.android.systemui.statusbar.quickactions.dynamicisland.media.ui.compose.CosMediaCard

/**
 * The pieces of the ColorOS island capsule that show media: the album art as a disc that shakes
 * when the track changes, and the voiceprint that plays beside it.
 */

/** Turns the album art with a spring whenever [track] changes. The first value plays nothing. */
@Composable
internal fun Modifier.cosAlbumShake(track: Any?): Modifier {
    val angle = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(track) }
    LaunchedEffect(track) {
        if (shown == track) return@LaunchedEffect
        shown = track
        angle.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 93.4f), initialVelocity = -3140f)
    }
    return graphicsLayer { rotationZ = angle.value }
}

/** The album art as a disc in the capsule. */
@Composable
internal fun CosCapsuleArtwork(artwork: Drawable, track: Any?, size: Dp) {
    val bitmap = remember(artwork) { artwork.toBitmap(96, 96).asImageBitmap() }
    Image(
        bitmap = bitmap,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(size).clip(CircleShape).cosAlbumShake(track),
    )
}

/**
 * The voiceprint of ColorOS while [playing]; six dots at rest. It is the Lottie file the media
 * card already uses, parsed once and shared.
 */
@Composable
internal fun CosVoicePrint(playing: Boolean, size: Dp) {
    val context = LocalContext.current
    var composition by remember { mutableStateOf<LottieComposition?>(null) }
    LaunchedEffect(Unit) {
        composition = CosMediaCard.lottie(context, R.raw.cos_media_voiceprint_dark)
    }
    val loaded = composition
    if (playing && loaded != null) {
        LottieAnimation(
            composition = loaded,
            iterations = LottieConstants.IterateForever,
            modifier = Modifier.size(size),
        )
    } else {
        Canvas(Modifier.size(size)) {
            val unit = this.size.width / 26f
            for (i in 0 until 6) {
                drawRoundRect(
                    Color.White.copy(alpha = 0.8f),
                    topLeft = Offset((0.5f + 4.5f * i) * unit, 11.75f * unit),
                    size = Size(2.5f * unit, 2.5f * unit),
                    cornerRadius = CornerRadius(1.25f * unit),
                )
            }
        }
    }
}
