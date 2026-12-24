/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.quickactions.popups.domain

import android.app.Notification
import android.content.Context
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.interruption.VisualInterruptionDecisionProvider
import com.android.systemui.statusbar.notification.interruption.VisualInterruptionFilter
import com.android.systemui.statusbar.notification.interruption.VisualInterruptionType
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.readDynamicIslandFeatureEnabled
import java.util.concurrent.CopyOnWriteArraySet
import javax.inject.Inject

/** The islands on the default display that can open a call card, asked by calling package. */
@SysUISingleton
class IslandCallState @Inject constructor() {
    private val islands = CopyOnWriteArraySet<(String) -> Boolean>()

    fun add(canShowCallFrom: (String) -> Boolean) {
        islands.add(canShowCallFrom)
    }

    fun remove(canShowCallFrom: (String) -> Boolean) {
        islands.remove(canShowCallFrom)
    }

    fun canShowCallFrom(packageName: String): Boolean = islands.any { it(packageName) }
}

/** Shows a call once: the island call card replaces the heads-up card while it can show calls. */
@SysUISingleton
class IslandCallHeadsUpStartable
@Inject
constructor(
    @Application private val context: Context,
    private val interruptionDecisionProvider: VisualInterruptionDecisionProvider,
    private val lockscreenUserManager: NotificationLockscreenUserManager,
    private val callState: IslandCallState,
) : CoreStartable {
    override fun start() {
        interruptionDecisionProvider.addFilter(
            object :
                VisualInterruptionFilter(
                    types = setOf(VisualInterruptionType.PEEK),
                    reason = "call shown in the dynamic island",
                ) {
                override fun shouldSuppress(entry: NotificationEntry) = isShownByIsland(entry.sbn)
            }
        )
    }

    private fun isShownByIsland(sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification
        val extras = notification.extras
        // The same calls the island takes, see NotificationIslandManager.
        val isCall =
            notification.category == Notification.CATEGORY_CALL &&
                (extras.containsKey(Notification.EXTRA_ANSWER_INTENT) ||
                    extras.containsKey(Notification.EXTRA_DECLINE_INTENT) ||
                    extras.containsKey(Notification.EXTRA_HANG_UP_INTENT))
        return isCall &&
            callState.canShowCallFrom(sbn.packageName) &&
            context.contentResolver.readDynamicIslandFeatureEnabled(
                DynamicIslandFeatureSettings.CALLS
            ) &&
            (sbn.userId == UserHandle.USER_ALL || lockscreenUserManager.isCurrentProfile(sbn.userId))
    }
}
