/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.tiles

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.UserManager.DISALLOW_ADJUST_VOLUME
import android.service.quicksettings.Tile
import android.widget.Switch
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.coroutineScope
import androidx.lifecycle.repeatOnLifecycle
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.app.tracing.coroutines.runBlockingTraced as runBlocking
import com.android.internal.logging.MetricsLogger
import com.android.systemui.Flags
import com.android.systemui.animation.Expandable
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.plugins.qs.QSTile.BooleanState
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.asQSTileIcon
import com.android.systemui.qs.logging.QSLogger
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.qs.tiles.impl.modes.domain.interactor.ModesTileDataInteractor
import com.android.systemui.qs.tiles.impl.modes.domain.interactor.ModesTileUserActionInteractor
import com.android.systemui.qs.tiles.impl.modes.domain.model.ModesTileModel
import com.android.systemui.res.R
import com.android.systemui.utils.lifecycle.sysuiLifecycleScope
import javax.inject.Inject

class RemixFocusTile
@Inject
constructor(
    host: QSHost,
    uiEventLogger: QsEventLogger,
    @Background backgroundLooper: Looper,
    @Main mainHandler: Handler,
    falsingManager: FalsingManager,
    metricsLogger: MetricsLogger,
    statusBarStateController: StatusBarStateController,
    activityStarter: ActivityStarter,
    qsLogger: QSLogger,
    private val dataInteractor: ModesTileDataInteractor,
    private val userActionInteractor: ModesTileUserActionInteractor,
) :
    QSTileImpl<BooleanState>(
        host,
        uiEventLogger,
        backgroundLooper,
        mainHandler,
        falsingManager,
        metricsLogger,
        statusBarStateController,
        activityStarter,
        qsLogger,
    ) {

    init {
        lifecycle.coroutineScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                dataInteractor.tileData().collect { refreshState(it) }
            }
        }
    }

    override fun newTileState(): BooleanState =
        BooleanState().apply {
            label = mContext.getString(R.string.quick_settings_dnd_label)
            icon = maybeLoadResourceIcon(ModesTile.ICON_RES_ID)
            state = Tile.STATE_INACTIVE
        }

    override fun handleClick(expandable: Expandable?) {
        if (Flags.doNotUseRunBlocking()) {
            sysuiLifecycleScope.launch {
                userActionInteractor.handleToggleClick(dataInteractor.getCurrentTileModel())
            }
        } else {
            runBlocking {
                userActionInteractor.handleToggleClick(dataInteractor.getCurrentTileModel())
            }
        }
    }

    override fun handleLongClick(expandable: Expandable?) {
        if (state.disabledByPolicy) {
            super.handleLongClick(expandable)
        } else if (Flags.doNotUseRunBlocking()) {
            sysuiLifecycleScope.launch { userActionInteractor.handleClick(expandable) }
        } else {
            runBlocking { userActionInteractor.handleClick(expandable) }
        }
    }

    override fun getLongClickIntent(): Intent = userActionInteractor.longClickIntent

    override fun getTileLabel(): CharSequence = mContext.getString(R.string.qs_focus_tile_label)

    override fun handleUpdateState(state: BooleanState?, arg: Any?) {
        val model =
            if (arg is ModesTileModel) arg else runBlocking { dataInteractor.getCurrentTileModel() }
        val active = model.activeModes
        state?.apply {
            checkIfRestrictionEnforcedByAdminOnly(this, DISALLOW_ADJUST_VOLUME)
            value = model.isActivated
            this.state = if (model.isActivated) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            icon = model.icon.asQSTileIcon()
            label =
                when (active.size) {
                    0 -> model.quickMode.name
                    1 -> active.first().name
                    else -> mContext.getString(R.string.zen_modes_multiple_on_title, active.size)
                }
            secondaryLabel =
                when (active.size) {
                    0 -> null
                    1 -> mContext.getString(R.string.zen_mode_on)
                    else -> mContext.getString(R.string.zen_modes_multiple_on_status)
                }
            contentDescription = label
            expandedAccessibilityClassName = Switch::class.java.name
        }
    }

    companion object {
        const val TILE_SPEC = "remixfocus"
    }
}
