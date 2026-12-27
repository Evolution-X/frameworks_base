/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.plasma

import android.graphics.Color
import android.graphics.drawable.Drawable
import kotlin.math.roundToInt

/** A single audio stream displayed as a vertical liquid tube. */
internal data class PlasmaLoudness(
    val stream: Int,
    val name: String,
    val icon: Drawable?,
    val level: Int,
    val least: Int,
    val most: Int,
) {
    /** Snapshot of all visible streams and ringer mode. */
    data class Mix(
        val main: PlasmaLoudness,
        val all: List<PlasmaLoudness>,
        val ringer: Int,
    )

    fun part(): Float =
        if (most <= 0) 0f else (level.toFloat() / most).coerceIn(0f, 1f)

    fun at(part: Float): Int =
        (part * most).roundToInt().coerceIn(least, most)

    fun isAtEnd(): Boolean = level <= least || level >= most
}

internal fun withAlpha(color: Int, alpha: Float): Int =
    (color and 0xFFFFFF) or ((alpha.coerceIn(0f, 1f) * 255f).roundToInt() shl 24)

internal fun mixColor(from: Int, to: Int, amount: Float): Int {
    val t = amount.coerceIn(0f, 1f)
    return Color.rgb(
        (Color.red(from) + (Color.red(to) - Color.red(from)) * t).roundToInt(),
        (Color.green(from) + (Color.green(to) - Color.green(from)) * t).roundToInt(),
        (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).roundToInt(),
    )
}
