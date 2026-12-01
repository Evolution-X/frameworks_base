/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
internal fun rememberCallDurationText(start: Long): String {
    val base = remember(start) {
        android.os.SystemClock.elapsedRealtime() -
            (System.currentTimeMillis() - start).coerceAtLeast(0L)
    }
    return rememberElapsedDurationText(base)
}
