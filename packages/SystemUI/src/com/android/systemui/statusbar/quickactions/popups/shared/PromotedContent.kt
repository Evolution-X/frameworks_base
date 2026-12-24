/*
 * SPDX-FileCopyrightText: 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.quickactions.popups.shared

import android.app.Notification
import com.android.systemui.notifications.content.shared.model.PromotedNotificationContentModel

/** The short text an app gives for the status bar, such as a score, without times and metrics. */
fun PromotedNotificationContentModel.shortCriticalText(): String? {
    if (!metrics.isNullOrEmpty()) return null
    val text = (compactContent as? Notification.ResolvedBasicCompactContent)?.text
    return (text as? Notification.Metric.FixedText)?.value?.toString()
}
