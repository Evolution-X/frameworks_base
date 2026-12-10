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

package com.android.compose.interaction

import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember

/**
 * A [MutableInteractionSource] that keeps track of active [PressInteraction.Press]es so that they
 * can be cancelled on demand.
 *
 * Clickables whose long click callback opens a new window (for example a dialog or an activity) may
 * never receive the pointer up event that ends the press. When that happens, the pressed indication
 * (such as a ripple or a pressed state overlay) stays visible until the user interacts with the
 * element again. Calling [cancelActivePresses] when the long click is handled ends the press and
 * lets the indication return to its resting state.
 */
@Stable
class CancellablePressInteractionSource(
    private val delegate: MutableInteractionSource = MutableInteractionSource()
) : MutableInteractionSource by delegate {

    private val activePresses = mutableListOf<PressInteraction.Press>()

    override suspend fun emit(interaction: Interaction) {
        track(interaction)
        delegate.emit(interaction)
    }

    override fun tryEmit(interaction: Interaction): Boolean {
        track(interaction)
        return delegate.tryEmit(interaction)
    }

    /** Cancels all currently active presses, ending any indication that is being shown for them. */
    fun cancelActivePresses() {
        if (activePresses.isEmpty()) return
        activePresses.toList().forEach { tryEmit(PressInteraction.Cancel(it)) }
    }

    private fun track(interaction: Interaction) {
        when (interaction) {
            is PressInteraction.Press -> activePresses.add(interaction)
            is PressInteraction.Release -> activePresses.remove(interaction.press)
            is PressInteraction.Cancel -> activePresses.remove(interaction.press)
        }
    }
}

/** Creates and remembers a [CancellablePressInteractionSource]. */
@Composable
fun rememberCancellablePressInteractionSource(): CancellablePressInteractionSource {
    return remember { CancellablePressInteractionSource() }
}
