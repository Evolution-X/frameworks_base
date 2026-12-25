/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.systemstatusicons.data.repository

import com.android.internal.statusbar.StatusBarIcon
import com.android.systemui.dagger.SysUISingleton
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The visible icons that SystemUI itself sets on the status bar icon controller, by slot name. The
 * compose status icons use these for the slots that have no view model of their own, such as NFC.
 */
@SysUISingleton
class PolicyStatusIconRepository @Inject constructor() {
    private val _icons = MutableStateFlow<Map<String, StatusBarIcon>>(emptyMap())
    val icons: StateFlow<Map<String, StatusBarIcon>> = _icons.asStateFlow()

    /** Shows the icon in its slot, or clears the slot if the icon is not visible. */
    fun setIcon(slotName: String, icon: StatusBarIcon) {
        // The controller changes its icons in place, so keep a copy.
        val copy = if (icon.visible) icon.clone() else null
        _icons.update { icons ->
            when {
                copy != null -> icons + (slotName to copy)
                slotName in icons -> icons - slotName
                else -> icons
            }
        }
    }

    fun removeIcon(slotName: String) {
        _icons.update { icons -> if (slotName in icons) icons - slotName else icons }
    }
}
