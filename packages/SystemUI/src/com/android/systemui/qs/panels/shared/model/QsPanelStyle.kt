/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.shared.model

import android.provider.Settings

/** The values of [Settings.System.QS_PANEL_STYLE]. */
enum class QsPanelStyle(val value: Int) {
    /** The default card style. */
    DEFAULT(0),
    CLASSIC(1),
    COLOROS(2),
    NOTHING(3),

    /** The tile looks ported from ResurrectedRemix, picked with [QsStyle]. */
    REMIX(4),

    /** The MyUI layout ported from PenguinOS. */
    MYUI(5),

    /** The Harmony Control Centre layout ported from PenguinOS. */
    HARMONY(6),

    /** The One UI Quick Panel layout ported from PenguinOS. */
    ONEUI(7);

    companion object {
        fun of(value: Int): QsPanelStyle = entries.firstOrNull { it.value == value } ?: DEFAULT
    }
}
