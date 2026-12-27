/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.plasma

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min

/**
 * Thick liquid contour flowing out from a screen edge, rounding smoothly inward and flaring back
 * into the edge like a droplet against glass.
 */
internal class PlasmaContour {
    enum class Edge { LEFT, RIGHT }

    val path = Path()
    val body = RectF()

    var depth = 0f
    var from = 0f
    var to = 0f
    var corner = 0f
    var flare = 0f
    var slope = 0f
    var bulge = 0f
    var bulgeAt = 0f
    var beyond = 0f

    private val matrix = Matrix()

    private fun narrows(): Float {
        val across = min(corner, TIP * depth)
        return slope * (depth - across - min(flare, depth - across))
    }

    fun pour(edge: Edge, at: Float) {
        val across = min(corner, TIP * depth)
        val along = min(corner, (to - from) / 2f)
        val open = min(flare, depth - across)
        val fall = narrows()

        path.rewind()
        path.moveTo(-beyond, from - flare)
        path.lineTo(0f, from - flare)
        path.cubicTo(
            0f, from - flare + ROUND * flare,
            open - ROUND * open, from - slope * ROUND * open,
            open, from,
        )
        path.lineTo(depth - across, from + fall)
        path.cubicTo(
            depth - across + ROUND * across, from + fall + slope * ROUND * across,
            depth, from + along - ROUND * along,
            depth, from + along,
        )
        val start = from + along
        val end = to - along
        val middle = bulgeAt.coerceIn(lerp(start, end, 0.2f), lerp(start, end, 0.8f))
        path.cubicTo(
            depth, lerp(start, middle, 0.5f),
            depth + bulge, lerp(start, middle, 0.5f),
            depth + bulge, middle,
        )
        path.cubicTo(
            depth + bulge, lerp(middle, end, 0.5f),
            depth, lerp(middle, end, 0.5f),
            depth, end,
        )
        path.cubicTo(
            depth, to - along + ROUND * along,
            depth - across + ROUND * across, to - fall - slope * ROUND * across,
            depth - across, to - fall,
        )
        path.lineTo(open, to)
        path.cubicTo(
            open - ROUND * open, to + slope * ROUND * open,
            0f, to + flare - ROUND * flare,
            0f, to + flare,
        )
        path.lineTo(-beyond, to + flare)
        path.close()
        body.set(0f, from, depth + max(0f, bulge), to)

        val values = when (edge) {
            Edge.LEFT -> floatArrayOf(1f, 0f, at, 0f, 1f, 0f, 0f, 0f, 1f)
            Edge.RIGHT -> floatArrayOf(-1f, 0f, at, 0f, 1f, 0f, 0f, 0f, 1f)
        }
        matrix.setValues(values)
        path.transform(matrix)
        matrix.mapRect(body)
    }

    private companion object {
        const val ROUND = 0.6f
        const val TIP = 0.62f

        fun lerp(from: Float, to: Float, progress: Float): Float =
            from + (to - from) * progress
    }
}
