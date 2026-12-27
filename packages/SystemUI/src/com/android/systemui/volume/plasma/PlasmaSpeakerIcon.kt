/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.plasma

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.min
import kotlin.math.roundToInt

/** Procedural speaker glyph that smoothly morphs between muted cross, one wave, and two waves. */
internal class PlasmaSpeakerIcon {
    private val cone = Path().apply {
        moveTo(3f, 9.2f)
        lineTo(6.8f, 9.2f)
        lineTo(11.8f, 4.6f)
        lineTo(11.8f, 19.4f)
        lineTo(6.8f, 14.8f)
        lineTo(3f, 14.8f)
        close()
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2f
    }

    fun draw(canvas: Canvas, size: Float, level: Float, color: Int) {
        canvas.save()
        canvas.scale(size / BOX, size / BOX)
        paint.color = color
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = 1.2f
        canvas.drawPath(cone, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        val sounds = min(1f, level / 0.04f)
        val alpha = Color.alpha(color)
        paint.alpha = (alpha * sounds).roundToInt()
        canvas.drawArc(9.6f, 7.8f, 18f, 16.2f, -50f, 100f, false, paint)
        paint.alpha = (alpha * ((level - 0.5f) / 0.02f).coerceIn(0f, 1f)).roundToInt()
        canvas.drawArc(6.4f, 4f, 22.4f, 20f, -48f, 96f, false, paint)
        paint.alpha = (alpha * (1f - sounds)).roundToInt()
        canvas.drawLine(16f, 9.4f, 21.2f, 14.6f, paint)
        canvas.drawLine(21.2f, 9.4f, 16f, 14.6f, paint)
        canvas.restore()
    }

    private companion object {
        const val BOX = 24f
    }
}
