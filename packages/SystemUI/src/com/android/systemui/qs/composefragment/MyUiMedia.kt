/*
 * Copyright (C) 2026 The PenguinOS Project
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

package com.android.systemui.qs.composefragment

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.android.compose.animation.Expandable
import com.android.compose.animation.rememberExpandableController
import com.android.compose.modifiers.thenIf
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon as CommonIcon
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.media.remedia.shared.model.MediaCardActionButtonLayout
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.media.remedia.ui.compose.MediaUiBehavior
import com.android.systemui.media.remedia.ui.viewmodel.MediaCardViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaDeviceChipViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaNavigationViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaSecondaryActionViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.res.R
import kotlin.math.PI
import kotlin.math.sin

internal val PageGap = 12.dp

internal val LocalMediaCardInteractive = compositionLocalOf { true }

@Composable
private fun mediaWavePhase(animated: Boolean, durationMillis: Int, label: String): State<Float> {
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (!animated || !lifecycleState.isAtLeast(Lifecycle.State.STARTED)) {
        return rememberUpdatedState(0f)
    }
    // Keep the state read inside Canvas; reading the phase here would recompose the
    // media card every frame instead of only invalidating its drawing.
    return rememberInfiniteTransition(label = label)
            .animateFloat(
                initialValue = 0f,
                targetValue = (2 * PI).toFloat(),
                animationSpec = infiniteRepeatable(tween(durationMillis, easing = LinearEasing)),
                label = "$label.phase",
            )
}

@Composable
internal fun Artwork(artwork: CommonIcon?, modifier: Modifier) {
    when (artwork) {
        is CommonIcon.Loaded ->
            Image(
                painter = rememberDrawablePainter(artwork.drawable),
                contentDescription = null,
                modifier = modifier,
                contentScale = ContentScale.Crop,
            )
        is CommonIcon.Resource ->
            Image(
                painter = painterResource(artwork.resId),
                contentDescription = null,
                modifier = modifier,
                contentScale = ContentScale.Crop,
            )
        null -> Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
    }
}

@Composable
internal fun MediaCardContainer(
    card: MediaCardViewModel,
    shape: Shape,
    content: @Composable () -> Unit,
) {
    if (!LocalMediaCardInteractive.current) {
        content()
        return
    }
    val expandable = remember { Expandable() }
    Expandable(
        expandable = expandable,
        controller = rememberExpandableController(color = Color.Transparent, shape = shape),
        useModifierBasedImplementation = true,
        defaultMinSize = false,
        onClick = { card.onClick(it) },
    ) {
        content()
    }
}

@Composable
internal fun MediaControl(
    action: MediaSecondaryActionViewModel,
    size: Dp = MyUiControlSize,
    tint: Color? = null,
    iconRes: Int? = null,
) {
    val model = action as? MediaSecondaryActionViewModel.Action ?: return
    // The caller gives the tint on a card that is always dark; otherwise follow the theme.
    val controlTint = MaterialTheme.colorScheme.onSurface
    val interactive = LocalMediaCardInteractive.current
    Box(
        modifier =
            Modifier.size(size)
                .clip(CircleShape)
                .then(
                    model.onClick
                        ?.takeIf { interactive }
                        ?.let { Modifier.clickable(onClick = it) } ?: Modifier
                ),
        contentAlignment = Alignment.Center,
    ) {
        if (iconRes == null) {
            Icon(
                icon = model.icon,
                tint = tint ?: controlTint,
                modifier = Modifier.size(size * 0.6f),
            )
        } else {
            androidx.compose.material3.Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = tint ?: controlTint,
                modifier = Modifier.size(size * 0.6f),
            )
        }
    }
}

internal fun playPauseIcon(state: MediaSessionState) =
    if (state == MediaSessionState.Playing) {
        R.drawable.ic_coloros_media_pause
    } else {
        R.drawable.ic_coloros_media_play
    }

private val MyUiMediaCorner = 32.dp
internal val MyUiControlSize = 36.dp
internal val MyUiMinHeight = 100.dp

@Composable
fun MyUiMediaCard(
    viewModelFactory: MediaViewModel.Factory,
    behavior: MediaUiBehavior,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
) {
    CompositionLocalProvider(LocalMediaCardInteractive provides interactive) {
        MyUiMediaCardContent(viewModelFactory, behavior, modifier)
    }
}

@Composable
private fun MyUiMediaCardContent(
    viewModelFactory: MediaViewModel.Factory,
    behavior: MediaUiBehavior,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val viewModel =
        rememberViewModel("MyUiMediaCard") {
            viewModelFactory.create(
                context = context,
                carouselVisibility = behavior.carouselVisibility,
            )
        }
    val cards = viewModel.cards
    if (cards.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { cards.size })
    LaunchedEffect(pagerState, cards.size) {
        snapshotFlow { pagerState.settledPage }
            .collect { if (it < cards.size) viewModel.onCardSelected(it) }
    }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val height = maxOf(maxWidth / 4, MyUiMinHeight)
        HorizontalPager(state = pagerState, pageSpacing = PageGap) { page ->
            MyUiMediaPage(cards[page], height)
        }
    }
}

@Composable
private fun MyUiMediaPage(card: MediaCardViewModel, height: Dp) {
    MediaCardContainer(card, RoundedCornerShape(MyUiMediaCorner)) {
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(MyUiMediaCorner))
                .background(Color.Black)
    ) {
        Artwork(card.background, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)))
        Column(
            modifier =
                Modifier.fillMaxSize().padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            icon = card.icon,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = card.title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    Text(
                        text = card.subtitle,
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutputChip(card.outputSwitcherChip, Color.White, Color.Black)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MyUiSeekBar(card.navigation, Modifier.weight(1f))
                myUiControls(card).forEach { (action, iconRes) ->
                    MediaControl(action, MyUiControlSize, Color.White, iconRes)
                }
            }
        }
    }
}
}

private fun myUiControls(
    card: MediaCardViewModel
): List<Pair<MediaSecondaryActionViewModel.Action, Int?>> {
    val extras = card.additionalActions.filterIsInstance<MediaSecondaryActionViewModel.Action>()
    if (card.actionButtonLayout != MediaCardActionButtonLayout.WithPlayPause) {
        return extras.map { it to null }
    }
    val play =
        card.playPauseAction?.let { action ->
            action.icon?.let {
                MediaSecondaryActionViewModel.Action(it, action.onClick) to
                    playPauseIcon(action.state)
            }
        }
    return listOfNotNull(
        extras.getOrNull(0)?.let { it to null },
        (card.navigation.left as? MediaSecondaryActionViewModel.Action)?.let {
            it to R.drawable.ic_coloros_media_previous
        },
        play,
        (card.navigation.right as? MediaSecondaryActionViewModel.Action)?.let {
            it to R.drawable.ic_coloros_media_next
        },
        extras.getOrNull(1)?.let { it to null },
    )
}

@Composable
internal fun OutputChip(chip: MediaDeviceChipViewModel, background: Color, foreground: Color) {
    val expandable = remember { Expandable() }
    val interactive = LocalMediaCardInteractive.current
    Expandable(
        expandable = expandable,
        controller =
            rememberExpandableController(color = background, shape = RoundedCornerShape(50)),
        useModifierBasedImplementation = false,
        defaultMinSize = false,
        modifier = Modifier.padding(start = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.clip(RoundedCornerShape(50))
                    .background(background)
                    .thenIf(interactive) {
                        Modifier.clickable { chip.onClick(expandable) }
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Icon(icon = chip.icon, tint = foreground, modifier = Modifier.size(14.dp))
            chip.text?.let { text ->
                Text(
                    text = text.toString(),
                    color = foreground,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp).widthIn(max = 96.dp),
                )
            }
        }
    }
}

@Composable
private fun MyUiSeekBar(navigation: MediaNavigationViewModel, modifier: Modifier) {
    val showing = navigation as? MediaNavigationViewModel.Showing
    if (showing == null) {
        Spacer(modifier)
        return
    }
    val progress = showing.progress.coerceIn(0f, 1f)
    val amplitude by
        animateDpAsState(
            targetValue = if (showing.isSquiggly) 2.dp else 0.dp,
            label = "MyUiSeekBar.amplitude",
        )
    val phase by mediaWavePhase(showing.isSquiggly || amplitude.value > 0f, 1500,
                               "MyUiSeekBar.phase")
    val currentShowing by rememberUpdatedState(showing)
    val interactive = LocalMediaCardInteractive.current
    Canvas(
        modifier =
            modifier
                .height(MyUiControlSize)
                .padding(end = 8.dp)
                .semantics { contentDescription = showing.contentDescription }
                .thenIf(interactive && showing.onScrubChange != null) {
                    Modifier.pointerInput(Unit) {
                        var total = Offset.Zero
                        detectHorizontalDragGestures(
                            onDragStart = { total = Offset.Zero },
                            onDragEnd = {
                                currentShowing.onScrubFinished?.invoke(total, true)
                            },
                            onDragCancel = {
                                currentShowing.onScrubFinished?.invoke(Offset.Zero, false)
                            },
                        ) { change, dragAmount ->
                            total += Offset(dragAmount, 0f)
                            currentShowing.onScrubChange?.invoke(
                                (change.position.x / size.width).coerceIn(0f, 1f)
                            )
                        }
                    }
                }
    ) {
        val y = size.height / 2
        val stroke = 2.dp.toPx()
        val thumbX = size.width * progress
        val amp = amplitude.toPx()
        val wavelength = 12.dp.toPx()
        val wave = Path()
        wave.moveTo(0f, y)
        var x = 0f
        while (x < thumbX) {
            x = minOf(x + 1f, thumbX)
            wave.lineTo(x, y + amp * sin(x / wavelength * 2 * PI.toFloat() - phase))
        }
        drawPath(wave, Color.White, style = Stroke(width = stroke, cap = StrokeCap.Round))
        drawLine(
            Color.White.copy(alpha = 0.3f),
            start = Offset(thumbX, y),
            end = Offset(size.width, y),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawCircle(Color.White, radius = 3.dp.toPx(), center = Offset(thumbX, y))
    }
}
