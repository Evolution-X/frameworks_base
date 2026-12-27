/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.plasma

import kotlin.math.max
import kotlin.math.min

/** Motion tuning shared by the plasma volume contour and liquid tubes. */
internal enum class PlasmaMotion(
    val pace: Float,
    private val bounce: Float,
) {
    NATURAL(1f, 1f);

    fun damping(usual: Float): Float =
        max(min(usual, LOOSEST), 1f - (1f - usual) * bounce)

    private companion object {
        const val LOOSEST = 0.4f
    }
}
