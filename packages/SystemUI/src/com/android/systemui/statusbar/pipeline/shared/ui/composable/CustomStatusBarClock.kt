/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.res.R
import com.android.systemui.statusbar.pipeline.shared.ui.binder.StatusBarClockChip
import com.android.systemui.statusbar.policy.Clock
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** The clock options that only [Clock] knows about. The compose clock has the other ones. */
data class StatusBarClockOptions(val hasTextOptions: Boolean, val chip: StatusBarClockChip.Config) {
    val isCustom: Boolean
        get() = hasTextOptions || chip.style != 0
}

@Composable
fun rememberStatusBarClockOptions(): StatusBarClockOptions {
    val context = LocalContext.current
    val options by
        remember(context) {
                combine(textOptions(context), StatusBarClockChip.configs(context)) { text, chip ->
                    StatusBarClockOptions(text, chip)
                }
            }
            .collectAsStateWithLifecycle(
                initialValue =
                    remember(context) {
                        StatusBarClockOptions(
                            readTextOptions(context),
                            StatusBarClockChip.read(context),
                        )
                    }
            )
    return options
}

/** The clock view with its date, bold text, separator and chip, tinted like the compose clock. */
@Composable
fun CustomStatusBarClock(chip: StatusBarClockChip.Config, tint: Color, modifier: Modifier = Modifier) {
    val applied = remember { AppliedChip() }
    AndroidView(
        factory = { context ->
            val clock =
                LayoutInflater.from(context)
                    .inflate(R.layout.status_bar_custom_clock, FrameLayout(context), false)
                    as Clock
            // The status bar pads it.
            clock.setShouldApplyPadding(false)
            applied.config = null
            clock
        },
        update = { clock ->
            if (applied.config != chip) {
                applied.config = chip
                clock.setPadding(0, 0, 0, 0)
                StatusBarClockChip.clear(clock)
                StatusBarClockChip.apply(clock, chip)
            }
            clock.setDynamicColor(tint.toArgb())
        },
        modifier = modifier,
    )
}

private class AppliedChip {
    var config: StatusBarClockChip.Config? = null
}

private fun textOptions(context: Context): Flow<Boolean> =
    conflatedCallbackFlow {
            val observer =
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        trySend(readTextOptions(context))
                    }
                }
            TEXT_KEYS.forEach { key ->
                context.contentResolver.registerContentObserver(
                    Settings.System.getUriFor(key),
                    false,
                    observer,
                    UserHandle.USER_ALL,
                )
            }
            trySend(readTextOptions(context))
            awaitClose { context.contentResolver.unregisterContentObserver(observer) }
        }
        .distinctUntilChanged()

private fun readTextOptions(context: Context): Boolean =
    TEXT_KEYS.any { key ->
        Settings.System.getIntForUser(context.contentResolver, key, 0, UserHandle.USER_CURRENT) != 0
    }

private val TEXT_KEYS =
    listOf(
        Settings.System.STATUS_BAR_CLOCK_DATE_DISPLAY,
        Settings.System.STATUS_BAR_CLOCK_BOLD,
        Settings.System.STATUS_BAR_CLOCK_PERIOD_SEPARATOR,
    )
