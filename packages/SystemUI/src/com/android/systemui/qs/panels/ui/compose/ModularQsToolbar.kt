/*
 * Copyright (C) 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.compose.animation.Expandable
import com.android.systemui.animation.Expandable as SystemUiExpandable
import com.android.systemui.common.ui.compose.Icon as SystemUiIcon
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.qs.footer.ui.viewmodel.FooterActionsButtonViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.ToolbarViewModel
import com.android.systemui.res.R

private val EditButtonWidth = 62.dp
private val EditButtonHeight = 34.dp
private val ActionButtonSize = 48.dp
private val RoundButtonSize = 40.dp
private val ActionIconSize = 24.dp

/** The row above the open panel with the editor, the settings and the power menu. */
@Composable
internal fun ModularQsToolbar(viewModel: ToolbarViewModel, modifier: Modifier = Modifier) {
    val look = LocalModularQsLook.current.toolbar
    val editViewModel =
        rememberViewModel("ModularQsToolbar") { viewModel.editModeButtonViewModelFactory.create() }
    val onEdit: (() -> Unit)? =
        { editViewModel.onButtonClick() }.takeIf { editViewModel.isEditButtonVisible }
    val isRound = look == ModularQsToolbarLook.ROUND
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        when (look) {
            ModularQsToolbarLook.OUTLINED_EDIT -> onEdit?.let { OutlinedEditButton(it) }
            ModularQsToolbarLook.ROUND -> onEdit?.let { EditAction(it, isRound = true) }
            ModularQsToolbarLook.TITLE ->
                Text(
                    text = stringResource(R.string.harmony_control_centre),
                    color = ModularQsColors.onPanel(),
                    style = MaterialTheme.typography.headlineSmall,
                )
            ModularQsToolbarLook.END -> Unit
        }
        Spacer(Modifier.weight(1f))
        // The icons line up with the edge of the grid, not their touch targets.
        val edge = if (isRound) 0.dp else (ActionButtonSize - ActionIconSize) / 2
        Row(Modifier.offset(x = edge), Arrangement.spacedBy(if (isRound) 10.dp else 0.dp)) {
            if (look == ModularQsToolbarLook.END || look == ModularQsToolbarLook.TITLE) {
                onEdit?.let { EditAction(it, isRound = false) }
            }
            viewModel.settingsButtonViewModel?.let {
                ToolbarAction(it, isRound, Modifier.sysuiResTag("settings_button_container"))
            }
            ToolbarAction(viewModel.powerButtonViewModel, isRound, Modifier.sysuiResTag("pm_lite"))
        }
    }
}

@Composable
private fun OutlinedEditButton(onClick: () -> Unit) {
    Expandable(
        color = Color.Transparent,
        shape = CircleShape,
        onClick = { onClick() },
        modifier = Modifier.sysuiResTag("qs_edit_mode_button"),
        useModifierBasedImplementation = true,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.width(EditButtonWidth)
                    .height(EditButtonHeight)
                    .border(1.dp, ModularQsColors.onPanel().copy(alpha = .3f), CircleShape),
        ) {
            EditIcon(18.dp)
        }
    }
}

@Composable
private fun EditIcon(size: Dp) {
    Icon(
        imageVector = Icons.Outlined.Edit,
        contentDescription = stringResource(R.string.accessibility_quick_settings_edit),
        tint = ModularQsColors.onPanel(),
        modifier = Modifier.size(size),
    )
}

@Composable
private fun EditAction(onClick: () -> Unit, isRound: Boolean) {
    ActionButton({ onClick() }, null, isRound, Modifier.sysuiResTag("qs_edit_mode_button")) {
        EditIcon(22.dp)
    }
}

@Composable
private fun ToolbarAction(
    model: FooterActionsButtonViewModel,
    isRound: Boolean,
    modifier: Modifier = Modifier,
) {
    ActionButton(model.onClick, model.onLongClick, isRound, modifier) {
        SystemUiIcon(
            icon = model.icon,
            tint = ModularQsColors.onPanel(),
            modifier = Modifier.size(ActionIconSize),
        )
    }
}

@Composable
private fun ActionButton(
    onClick: (SystemUiExpandable) -> Unit,
    onLongClick: ((SystemUiExpandable) -> Unit)?,
    isRound: Boolean,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    Expandable(
        color = if (isRound) ModularQsColors.surface() else Color.Transparent,
        shape = CircleShape,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = if (isRound) modifier.modularSurface(CircleShape) else modifier,
        useModifierBasedImplementation = true,
        defaultMinSize = !isRound,
    ) {
        Box(
            Modifier.size(if (isRound) RoundButtonSize else ActionButtonSize),
            contentAlignment = Alignment.Center,
        ) {
            icon()
        }
    }
}
