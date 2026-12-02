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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.systemui.common.shared.model.Icon as CommonIcon
import com.android.systemui.cos.cosMediaLight
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.media.remedia.ui.compose.MediaUiBehavior
import com.android.systemui.media.remedia.ui.viewmodel.MediaCardViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaSecondaryActionViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.qs.shared.style.glassRim
import com.android.systemui.res.R

private val HarmonyArtworkCorner = 28.dp
private val HarmonyArtSize = 52.dp
private val HarmonyControlSize = 40.dp
private val HarmonyPageDotSize = 5.dp

/** The square media card of the Harmony panel, a pager when there is more than one session. */
@Composable
fun HarmonyMediaCard(
    viewModelFactory: MediaViewModel.Factory,
    behavior: MediaUiBehavior,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    height: Dp? = null,
    empty: @Composable () -> Unit = {},
) {
    CompositionLocalProvider(LocalMediaCardInteractive provides interactive) {
        val context = LocalContext.current
        val viewModel =
            rememberViewModel("HarmonyMediaCard") {
                viewModelFactory.create(
                    context = context,
                    carouselVisibility = behavior.carouselVisibility,
                )
            }
        val cards = viewModel.cards
        // The media host can count a session the cards leave out, so the panel may ask for the
        // card while it has none to show: draw [empty] in its place then.
        if (cards.isEmpty()) {
            empty()
            return@CompositionLocalProvider
        }
        val pagerState = rememberPagerState(pageCount = { cards.size })
        LaunchedEffect(pagerState, cards.size) {
            snapshotFlow { pagerState.settledPage }
                .collect { if (it < cards.size) viewModel.onCardSelected(it) }
        }
        HorizontalPager(state = pagerState, pageSpacing = PageGap, modifier = modifier) { page ->
            HarmonySquareMediaCard(
                card = cards[page],
                dots = { HarmonyPageDots(cards.size, pagerState.currentPage) },
                height = height,
            )
        }
    }
}

@Composable
private fun HarmonySquareMediaCard(
    card: MediaCardViewModel,
    dots: @Composable () -> Unit,
    height: Dp? = null,
) {
    val moduleHeight = height ?: qsModuleHeight(2)
    val navigation = card.navigation
    val shape = RoundedCornerShape(HarmonyArtworkCorner)

    MediaCardContainer(card, shape) {
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .height(moduleHeight)
                    .clip(shape)
                    .background(glassSurface())
                    .cosMediaLight(
                        (card.background as? CommonIcon.Loaded)?.drawable,
                        HarmonyArtworkCorner,
                        with(LocalDensity.current) {
                            Offset(
                                (14.dp + HarmonyArtSize / 2).toPx(),
                                (14.dp + HarmonyArtSize / 2).toPx(),
                            )
                        },
                    )
                    .glassRim(shape)
                    .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Artwork(
                    card.background,
                    Modifier.size(HarmonyArtSize).clip(RoundedCornerShape(10.dp)),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    dots()
                    HarmonyOutputButton(card)
                }
            }
            Column {
                Text(
                    text = card.title,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = card.subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MediaControl(
                    navigation.left,
                    HarmonyControlSize,
                    iconRes = R.drawable.ic_coloros_media_previous,
                )
                card.playPauseAction?.let { play ->
                    play.icon?.let { icon ->
                        MediaControl(
                            MediaSecondaryActionViewModel.Action(icon, play.onClick),
                            HarmonyControlSize + 6.dp,
                            iconRes = playPauseIcon(play.state),
                        )
                    }
                }
                MediaControl(
                    navigation.right,
                    HarmonyControlSize,
                    iconRes = R.drawable.ic_coloros_media_next,
                )
            }
        }
    }
}

@Composable
private fun HarmonyOutputButton(card: MediaCardViewModel) {
    val action = card.outputSwitcherChipButton as? MediaSecondaryActionViewModel.Action ?: return
    Box(
        Modifier.size(HarmonyControlSize + 4.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        MediaControl(action, HarmonyControlSize)
    }
}

@Composable
private fun HarmonyPageDots(count: Int, current: Int) {
    if (count < 2) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            Box(
                Modifier.size(HarmonyPageDotSize)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.onSurface.copy(
                            alpha = if (index == current) 0.9f else 0.3f
                        )
                    )
            )
        }
    }
}
