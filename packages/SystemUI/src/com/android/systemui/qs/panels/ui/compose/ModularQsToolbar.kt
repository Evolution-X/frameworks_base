/*
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.compose.animation.Expandable
import com.android.systemui.common.ui.compose.Icon as SystemUiIcon
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.qs.footer.ui.viewmodel.FooterActionsButtonViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.res.R

private val EditButtonWidth = 62.dp
private val EditButtonHeight = 34.dp
private val ActionButtonSize = 48.dp
private val ActionIconSize = 24.dp

/** The row above the open panel: the editor at its start, settings and power at its end. */
@Composable
internal fun ModularQsToolbar(viewModel: ToolbarViewModel, modifier: Modifier = Modifier) {
    val editViewModel =
        rememberViewModel("ModularQsToolbar") { viewModel.editModeButtonViewModelFactory.create() }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (editViewModel.isEditButtonVisible) {
            Expandable(
                color = Color.Transparent,
                shape = CircleShape,
                onClick = { editViewModel.onButtonClick() },
                modifier = Modifier.sysuiResTag("qs_edit_mode_button"),
                useModifierBasedImplementation = true,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier.width(EditButtonWidth)
                            .height(EditButtonHeight)
                            .border(
                                1.dp,
                                ModularQsColors.onPanel().copy(alpha = .3f),
                                CircleShape,
                            ),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription =
                            stringResource(R.string.accessibility_quick_settings_edit),
                        tint = ModularQsColors.onPanel(),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        // The icons line up with the edge of the grid, not their touch targets.
        Row(Modifier.offset(x = (ActionButtonSize - ActionIconSize) / 2)) {
            viewModel.settingsButtonViewModel?.let {
                ToolbarAction(it, Modifier.sysuiResTag("settings_button_container"))
            }
            ToolbarAction(viewModel.powerButtonViewModel, Modifier.sysuiResTag("pm_lite"))
        }
    }
}

@Composable
private fun ToolbarAction(model: FooterActionsButtonViewModel, modifier: Modifier = Modifier) {
    Expandable(
        color = Color.Transparent,
        shape = CircleShape,
        onClick = model.onClick,
        onLongClick = model.onLongClick,
        modifier = modifier,
        useModifierBasedImplementation = true,
    ) {
        Box(Modifier.size(ActionButtonSize), contentAlignment = Alignment.Center) {
            SystemUiIcon(
                icon = model.icon,
                tint = ModularQsColors.onPanel(),
                modifier = Modifier.size(ActionIconSize),
            )
        }
    }
}
