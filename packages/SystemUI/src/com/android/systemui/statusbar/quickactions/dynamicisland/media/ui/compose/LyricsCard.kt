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

package com.android.systemui.statusbar.quickactions.dynamicisland.media.ui.compose

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.axdynamicbar.model.LyricLine
import com.android.systemui.statusbar.quickactions.media.shared.model.MediaControlChipModel
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.POPUP_COLOR_MODE_SOLID_BLACK
import com.android.systemui.statusbar.quickactions.popups.ui.compose.PopupSurface
import com.android.systemui.statusbar.quickactions.popups.ui.compose.rememberPopupColorMode
import kotlinx.coroutines.delay

private val PopupShape = RoundedCornerShape(34.dp)

/** Shown for a timed line without words, such as an instrumental break. */
private const val BREAK_TEXT = "\u266A"

/** How much of the colour words of the current line keep before they are sung. */
private const val UNSUNG_ALPHA = 0.45f

@Composable
fun LyricsCard(
    model: MediaControlChipModel,
    modifier: Modifier = Modifier,
    useRedesignedMedia: Boolean = false,
) {
    val lyricLines = model.syncedLines.orEmpty()
    val plainLyrics = model.lyrics

    PopupSurface(
        shape = PopupShape,
        colorMode = if (useRedesignedMedia) POPUP_COLOR_MODE_SOLID_BLACK else rememberPopupColorMode(),
        modifier = modifier.widthIn(min = 320.dp, max = 400.dp).height(200.dp),
    ) {
        if (lyricLines.isNotEmpty()) {
            // The position only comes in once a second, and was read some time before it gets
            // here, so it runs on from when it was read, at the speed the player plays at.
            var positionMs by remember { mutableLongStateOf(model.positionMs) }
            LaunchedEffect(
                model.positionMs,
                model.positionUpdatedAtMs,
                model.isPlaying,
                model.playbackSpeed,
            ) {
                val readPositionMs = model.positionMs
                if (!model.isPlaying) {
                    positionMs = readPositionMs
                    return@LaunchedEffect
                }
                val speed = model.playbackSpeed.takeIf { it > 0f } ?: 1f
                val readAtMs =
                    model.positionUpdatedAtMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
                while (true) {
                    positionMs =
                        readPositionMs + ((SystemClock.elapsedRealtime() - readAtMs) * speed).toLong()
                    delay(100L)
                }
            }
            val activeIndex by remember(lyricLines) {
                derivedStateOf { activeLineIndex(lyricLines, positionMs) }
            }

            val lazyListState = rememberLazyListState()

            LaunchedEffect(activeIndex) {
                if (activeIndex >= 0 && activeIndex < lyricLines.size) {
                    lazyListState.animateScrollToItem(activeIndex)
                }
            }

            val contentColor = LocalContentColor.current
            LazyColumn(
                state = lazyListState,
                contentPadding = PaddingValues(vertical = 80.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            ) {
                itemsIndexed(lyricLines) { index, line ->
                    val isActive = index == activeIndex
                    val alpha by animateFloatAsState(if (isActive) 1f else 0.4f, label = "lyric_alpha")
                    val scale = if (isActive) 1.1f else 0.9f
                    val fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal
                    val text =
                        if (isActive && line.words.isNotEmpty()) {
                            sungText(line, positionMs, contentColor)
                        } else {
                            AnnotatedString(line.text.ifEmpty { BREAK_TEXT })
                        }

                    Text(
                        text = text,
                        color = contentColor,
                        fontSize = (16.sp * scale),
                        fontWeight = fontWeight,
                        textAlign = TextAlign.Center,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                                .alpha(alpha),
                    )
                }
            }
        } else if (!plainLyrics.isNullOrBlank()) {
            LazyColumn(
                contentPadding = PaddingValues(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            ) {
                item {
                    Text(
                        text = plainLyrics,
                        color = LocalContentColor.current.copy(alpha = 0.8f),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** The last line that has started, or -1 before the first; the lines are sorted by time. */
private fun activeLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
    var low = 0
    var high = lines.size - 1
    var index = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (lines[mid].timeMs <= positionMs) {
            index = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return index
}

/** The current line with its sung words in full colour, for sources that time each word. */
private fun sungText(line: LyricLine, positionMs: Long, color: Color): AnnotatedString =
    buildAnnotatedString {
        val unsung = color.copy(alpha = color.alpha * UNSUNG_ALPHA)
        line.words.forEachIndexed { i, word ->
            val text =
                word.text
                    .let { if (i == 0) it.trimStart() else it }
                    .let { if (i == line.words.lastIndex) it.trimEnd() else it }
            withStyle(SpanStyle(color = if (positionMs >= word.beginMs) color else unsung)) {
                append(text)
            }
        }
    }
