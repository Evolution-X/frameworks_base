/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.shade

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The blur toggle for Quick Settings and the notification shade alone. Off, the shade draws
 * AOSP's solid dual-tone panels while the rest of the system keeps its window blurs.
 */
object ShadeBlur {
    const val KEY = "qs_blur_enabled"

    private var state: MutableStateFlow<Boolean>? = null

    @JvmStatic
    fun isOn(context: Context): Boolean =
        Settings.Secure.getInt(context.contentResolver, KEY, 1) != 0

    @JvmStatic
    fun state(context: Context): StateFlow<Boolean> =
        synchronized(this) {
            state
                ?: run {
                    val app = context.applicationContext
                    MutableStateFlow(isOn(app)).also { flow ->
                        app.contentResolver.registerContentObserver(
                            Settings.Secure.getUriFor(KEY),
                            false,
                            object : ContentObserver(Handler(Looper.getMainLooper())) {
                                override fun onChange(selfChange: Boolean) {
                                    flow.value = isOn(app)
                                }
                            },
                        )
                        state = flow
                    }
                }
        }
}

@Composable
fun rememberShadeBlur(): Boolean {
    val on by ShadeBlur.state(LocalContext.current).collectAsState()
    return on
}
