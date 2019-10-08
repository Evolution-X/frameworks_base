/*
 * Copyright (C) 2026 RisingOS Revived Android Project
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

package com.android.systemui.evolution.scene.shade

import android.content.res.Configuration
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable
import android.widget.ImageView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.draw.drawWithContent
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * The Evolution X QS header image, drawn at the top of the Quick Settings scene behind the header.
 * The image fades out at its bottom edge (a little more than half of its height, as in the legacy
 * shade) and the shadow setting dims it. Like before, it is not shown in landscape.
 */
@Composable
fun QsHeaderImageLayer(interactor: QsHeaderImageInteractor, modifier: Modifier = Modifier) {
    val config by interactor.config.collectAsStateWithLifecycle()
    if (!config.isEnabled) return
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) return
    val image by interactor.image.collectAsStateWithLifecycle(initialValue = QsHeaderImage(null, true))
    if (image.drawable == null) return

    val fadeFraction = 0.555f
    AndroidView(
        factory = { context ->
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
            }
        },
        update = { view -> view.showHeaderImage(image) },
        onRelease = { view -> view.stopHeaderAnimation() },
        modifier =
            modifier
                .fillMaxWidth()
                .height(config.heightDp.dp)
                .graphicsLayer {
                    alpha = (255 - config.shadow) / 255f
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    val fadeStart = size.height * (1f - fadeFraction)
                    drawRect(
                        brush =
                            Brush.verticalGradient(
                                0f to Color.Black,
                                (fadeStart / size.height) to Color.Black,
                                1f to Color.Transparent,
                            ),
                        blendMode = BlendMode.DstIn,
                    )
                },
    )
}

private fun ImageView.showHeaderImage(image: QsHeaderImage) {
    val next: Drawable = image.drawable ?: return
    var current = drawable
    if (current is TransitionDrawable && current.numberOfLayers > 0) {
        current = current.getDrawable(current.numberOfLayers - 1)
    }
    if (current === next) {
        startHeaderAnimation()
        return
    }
    stopHeaderAnimation()
    if (next !is Animatable && current != null && !image.force && current !is Animatable) {
        val transition = TransitionDrawable(arrayOf(current, next))
        transition.isCrossFadeEnabled = true
        setImageDrawable(transition)
        transition.startTransition(1000)
    } else {
        setImageDrawable(next)
    }
    startHeaderAnimation()
}

private fun ImageView.startHeaderAnimation() {
    val current = drawable ?: return
    current.setVisible(true, true)
    if (current is Animatable && !current.isRunning) current.start()
}

private fun ImageView.stopHeaderAnimation() {
    val current = drawable ?: return
    if (current is Animatable && current.isRunning) current.stop()
    current.setVisible(false, false)
}
