/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.quickactions.popups.ui.viewmodel

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.os.Vibrator
import android.provider.Settings
import com.android.systemui.ActivityIntentHelper
import com.android.systemui.islandevents.model.RecordingState
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.android.systemui.statusbar.quickactions.popups.shared.toActivityLaunchAction
import com.android.systemui.islandevents.model.IslandEvent
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.statusbar.quickactions.popups.shared.model.BluetoothBatteryComponent
import com.android.systemui.statusbar.quickactions.popups.shared.model.BluetoothBatteryModel
import com.android.systemui.statusbar.quickactions.popups.shared.model.PopupActionModel
import com.android.systemui.statusbar.quickactions.popups.shared.toSendAction
import com.android.systemui.statusbar.quickactions.popups.shared.model.SystemEventKind
import com.android.systemui.statusbar.quickactions.popups.shared.model.CallPopupModel
import com.android.systemui.statusbar.quickactions.popups.shared.model.ChipContent
import com.android.systemui.statusbar.quickactions.popups.shared.model.ChipIcon
import com.android.systemui.statusbar.quickactions.popups.shared.model.PopupContentModel
import com.android.systemui.statusbar.quickactions.popups.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.popups.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.ui.compose.ChipColors
import javax.inject.Inject

/** Turns the events of the shared island sources into dynamic island chips and popups. */
class SystemEventPopupMapper
@Inject
constructor(
    @Application private val context: Context,
    private val activityStarter: ActivityStarter,
    private val activityIntentHelper: ActivityIntentHelper,
    private val lockscreenUserManager: NotificationLockscreenUserManager,
    private val keyguardStateController: KeyguardStateController,
) {
    private val canVibrate by lazy {
        context.getSystemService(Vibrator::class.java)?.hasVibrator() == true
    }

    /**
     * The hotspot while it is on. The chip carries the hotspot glyph and the number of connected
     * devices; the popup adds a button that opens the tethering settings.
     */
    fun toChip(event: IslandEvent.Hotspot): QuickActionChipModel.PopupChip =
        settingsChip(
            event = event,
            kind = SystemEventKind.Hotspot,
            iconRes = R.drawable.dynamic_island_hotspot,
            title = context.getString(R.string.dynamic_island_event_hotspot),
            text =
                context.getString(
                    R.string.dynamic_island_event_connected_devices,
                    event.numDevices,
                ),
            chipContent = ChipContent.Text(event.numDevices.toString()),
            settingsAction = Settings.ACTION_TETHER_SETTINGS,
        )

    /**
     * A VPN connection. The chip carries the VPN glyph; the popup tells whether the connection is
     * up yet and adds a button that opens the VPN settings.
     */
    fun toChip(event: IslandEvent.Vpn): QuickActionChipModel.PopupChip =
        settingsChip(
            event = event,
            kind = SystemEventKind.Vpn,
            iconRes = R.drawable.dynamic_island_vpn,
            title = context.getString(R.string.dynamic_island_event_vpn),
            text =
                context.getString(
                    if (event.isValidated) R.string.dynamic_island_event_connected
                    else R.string.dynamic_island_event_connecting
                ),
            chipContent = null,
            settingsAction = Settings.ACTION_VPN_SETTINGS,
        )

    /**
     * A call. The chip carries the call glyph; the popup shows who is calling, whether the call is
     * ringing, dialling or connected (with a running timer) and the notification's own actions,
     * such as answer and decline.
     */
    fun toChip(event: IslandEvent.Call): QuickActionChipModel.PopupChip {
        val title =
            event.callerName?.toString()?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.dynamic_island_event_call)
        val text =
            when {
                event.connected -> event.number?.toString().orEmpty()
                event.callType == "Phone:incoming" ->
                    context.getString(R.string.dynamic_island_event_incoming_call)
                else -> context.getString(R.string.dynamic_island_event_calling)
            }
        val icon = Icon.Resource(R.drawable.ic_call, null)
        val controls = event.controls
        val call =
            CallPopupModel(
                    incoming = event.callType == "Phone:incoming",
                    connected = event.connected,
                    photo = event.callerPhoto?.let { Icon.Loaded(it, null) },
                    onAnswer = controls.answer.toSendAction(),
                    onDecline = controls.decline.toSendAction(),
                    onEnd = controls.hangUp.toSendAction(),
                    speakerOn = controls.speakerOn == true,
                    onSpeaker = controls.speaker.toSendAction(),
                    muted = controls.muted == true,
                    onMute = controls.mute.toSendAction(),
                    onOpen =
                        event.sbn.notification.contentIntent.toActivityLaunchAction(
                            activityStarter,
                            activityIntentHelper,
                            lockscreenUserManager,
                            keyguardStateController,
                        ),
                )
                .takeIf { it.onAnswer != null || it.onDecline != null || it.onEnd != null }
        return QuickActionChipModel.PopupChip(
            chipId = QuickActionChipId.SystemEvent(event.id),
            icons = listOf(ChipIcon(icon = icon)),
            colors = ChipColors.DynamicIsland,
            contentDescription = ContentDescription.Loaded("$title: $text"),
            popupContent =
                PopupContentModel.SystemEvent(
                    kind = SystemEventKind.Call,
                    title = title,
                    text = text,
                    actions =
                        event.actions.map { action ->
                            PopupActionModel(
                                label = action.label.toString(),
                                onClick = action.action.actionIntent.toSendAction() ?: {},
                            )
                        },
                    icon = icon,
                    image = event.callerPhoto?.let { Icon.Loaded(it, null) },
                    callStartTimeMs = event.callStartTimeMs.takeIf { event.connected },
                    isRinging = event.callType == "Phone:incoming",
                    ownerPackage = event.sbn.packageName,
                    call = call,
                ),
        )
    }

    private fun settingsChip(
        event: IslandEvent,
        kind: SystemEventKind,
        iconRes: Int,
        title: String,
        text: String,
        chipContent: ChipContent?,
        settingsAction: String,
    ): QuickActionChipModel.PopupChip {
        val icon = Icon.Resource(iconRes, null)
        return QuickActionChipModel.PopupChip(
            chipId = QuickActionChipId.SystemEvent(event.id),
            icons = listOf(ChipIcon(icon = icon)),
            chipContent = chipContent,
            colors = ChipColors.DynamicIsland,
            contentDescription = ContentDescription.Loaded("$title: $text"),
            popupContent =
                PopupContentModel.SystemEvent(
                    kind = kind,
                    title = title,
                    text = text,
                    actions =
                        listOf(
                            PopupActionModel(
                                label = context.getString(R.string.dynamic_island_event_settings),
                                onClick = {
                                    activityStarter.postStartActivityDismissingKeyguard(
                                        Intent(settingsAction)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        0,
                                    )
                                },
                            )
                        ),
                    icon = icon,
                ),
        )
    }


    /**
     * A connected Bluetooth device. The chip carries the Bluetooth glyph and, when the device
     * reports one, its Fast Pair artwork; the popup adds the battery levels and a Disconnect action.
     */
    fun toChip(
        event: IslandEvent.Bluetooth,
        disconnect: (String) -> Unit,
    ): QuickActionChipModel.PopupChip {
        val earbudBatteries =
            listOfNotNull(
                event.leftBatteryLevel
                    ?.takeIf { it in 0..100 }
                    ?.let {
                        BluetoothBatteryModel(
                            label = context.getString(R.string.dynamic_island_bluetooth_left_earbud),
                            level = it,
                            component = BluetoothBatteryComponent.LeftEarbud,
                            isCharging = event.leftCharging,
                        )
                    },
                event.rightBatteryLevel
                    ?.takeIf { it in 0..100 }
                    ?.let {
                        BluetoothBatteryModel(
                            label = context.getString(R.string.dynamic_island_bluetooth_right_earbud),
                            level = it,
                            component = BluetoothBatteryComponent.RightEarbud,
                            isCharging = event.rightCharging,
                        )
                    },
                event.caseBatteryLevel
                    ?.takeIf { it in 0..100 }
                    ?.let {
                        BluetoothBatteryModel(
                            label = context.getString(R.string.dynamic_island_bluetooth_case),
                            level = it,
                            component = BluetoothBatteryComponent.Case,
                            isCharging = event.caseCharging,
                        )
                    },
            )
        val batteryLevel = event.batteryLevel.takeIf { it in 0..100 }
        val text =
            event.deviceTypeLabel.ifBlank {
                context.getString(R.string.dynamic_island_event_connected)
            }
        val actions =
            if (event.address.isNotEmpty()) {
                listOf(
                    PopupActionModel(
                        label = context.getString(R.string.dynamic_island_event_disconnect),
                        onClick = { disconnect(event.address) },
                    )
                )
            } else {
                emptyList()
            }
        val perDeviceBattery = batteryLevel.takeIf { earbudBatteries.isEmpty() }
        val description =
            listOfNotNull(event.deviceName, text, batteryLevel?.let { "$it%" }).joinToString(": ")

        return QuickActionChipModel.PopupChip(
            chipId = QuickActionChipId.SystemEvent(event.id),
            icons =
                listOf(ChipIcon(icon = Icon.Resource(R.drawable.dynamic_island_bluetooth, null))),
            colors = ChipColors.DynamicIsland,
            contentDescription = ContentDescription.Loaded(description),
            popupContent =
                PopupContentModel.SystemEvent(
                    kind = SystemEventKind.Bluetooth,
                    title = event.deviceName,
                    text = text,
                    actions = actions,
                    progress = perDeviceBattery?.let { it / 100f },
                    icon = event.deviceIcon?.let { Icon.Loaded(it, null) },
                    prominentText = perDeviceBattery?.let { "$it%" },
                    image = event.deviceImage?.let { Icon.Loaded(it, null) },
                    bluetoothBatteries = earbudBatteries,
                ),
        )
    }

    /** A fingerprint or face unlock. The chip carries the unlock glyph; the popup names the source. */
    fun toChip(event: IslandEvent.BiometricUnlock): QuickActionChipModel.PopupChip =
        eventChip(
            event = event,
            kind = SystemEventKind.Unlock,
            icon = Icon.Resource(R.drawable.dynamic_island_unlock, null),
            title = context.getString(R.string.dynamic_island_event_unlocked),
            text = event.sourceName,
            autoPopupRequest = event.createdAt,
            autoPopupDurationMs = UNLOCK_POPUP_MS,
        )

    /**
     * The ringer mode. The popup offers the other modes, leaving out vibrate on a device that
     * cannot vibrate.
     */
    fun toChip(
        event: IslandEvent.RingerMode,
        setRinger: (Int) -> Unit,
    ): QuickActionChipModel.PopupChip {
        val icon =
            Icon.Resource(
                when (event.mode) {
                    AudioManager.RINGER_MODE_VIBRATE -> R.drawable.dynamic_island_vibrate
                    AudioManager.RINGER_MODE_SILENT -> R.drawable.dynamic_island_silent
                    else -> R.drawable.dynamic_island_ringer
                },
                null,
            )
        val title =
            context.getString(
                when (event.mode) {
                    AudioManager.RINGER_MODE_VIBRATE -> R.string.dynamic_island_event_vibrate
                    AudioManager.RINGER_MODE_SILENT -> R.string.dynamic_island_event_silent
                    else -> R.string.dynamic_island_event_ring
                }
            )
        val modes =
            listOf(
                    R.string.dynamic_island_event_ring to AudioManager.RINGER_MODE_NORMAL,
                    R.string.dynamic_island_event_vibrate to AudioManager.RINGER_MODE_VIBRATE,
                    R.string.dynamic_island_event_silent to AudioManager.RINGER_MODE_SILENT,
                )
                .filter { (_, mode) -> mode != AudioManager.RINGER_MODE_VIBRATE || canVibrate }
        return eventChip(
            event = event,
            kind = SystemEventKind.Ringer,
            icon = icon,
            title = title,
            text = "",
            actions =
                modes.map { (label, mode) ->
                    PopupActionModel(
                        label = context.getString(label),
                        onClick = { setRinger(mode) },
                        emphasized = mode == event.mode,
                    )
                },
        )
    }

    /** A copy to the clipboard. The popup shows what was copied. */
    fun toChip(event: IslandEvent.Clipboard): QuickActionChipModel.PopupChip =
        eventChip(
            event = event,
            kind = SystemEventKind.Clipboard,
            icon = Icon.Resource(R.drawable.dynamic_island_clipboard, null),
            title = context.getString(R.string.dynamic_island_event_clipboard),
            text = event.preview,
        )

    /**
     * A posted notification. While it has no progress the chip carries the bell and the number of
     * notifications; with progress it carries the app's icon and the percentage.
     */
    fun toChip(
        event: IslandEvent.Notification,
        notificationCount: Int,
    ): QuickActionChipModel.PopupChip {
        val progress =
            if (event.progress >= 0 && event.progressMax > 0) {
                (event.progress.toFloat() / event.progressMax).coerceIn(0f, 1f)
            } else {
                null
            }
        val indeterminate = event.isProgressIndeterminate
        val appIcon = appIcon(event.sbn) ?: event.appIcon
        val chipIcon =
            if (progress == null && !indeterminate) {
                Icon.Resource(R.drawable.dynamic_island_notification, null)
            } else {
                appIcon?.let { Icon.Loaded(it, null) }
                    ?: Icon.Resource(R.drawable.dynamic_island_notification, null)
            }
        return eventChip(
            event = event,
            kind = SystemEventKind.Notification,
            icon = (event.senderIcon ?: event.appIcon)?.let { Icon.Loaded(it, null) },
            chipIcon = chipIcon,
            title = event.title ?: event.appName,
            text = event.text.orEmpty(),
            chipText =
                when {
                    indeterminate -> null
                    progress != null -> "${(progress * 100).toInt()}%"
                    else -> notificationCount.toString()
                },
            actions = notificationActions(event.actions) + listOfNotNull(open(event.sbn.notification.contentIntent)),
            progress = progress,
            indeterminate = indeterminate,
            image = event.notificationImage?.let { Icon.Loaded(it, null) },
            appName = event.appName,
            autoPopupRequest = event.createdAt,
            autoPopupDurationMs = NOTIFICATION_POPUP_MS,
        )
    }

    /** A running or paused timer. The popup counts down and offers the clock app's actions. */
    fun toChip(event: IslandEvent.Timer): QuickActionChipModel.PopupChip {
        val title = context.getString(R.string.dynamic_island_event_timer)
        val icon = event.appIcon?.let { Icon.Loaded(it, null) }
        // The wall-clock end is turned into the clock the countdown runs on.
        val endElapsed =
            event.endElapsedRealtimeMs
                ?: event.endTimeMs.takeIf { it > 0L }?.let {
                    android.os.SystemClock.elapsedRealtime() +
                        (it - System.currentTimeMillis()).coerceAtLeast(0L)
                }
        return eventChip(
            event = event,
            kind = SystemEventKind.Timer,
            icon = icon,
            chipIcon = icon ?: Icon.Resource(android.R.drawable.ic_dialog_info, null),
            title = title,
            text = event.label,
            chipText = title,
            actions = notificationActions(event.actions),
            timerEndElapsedRealtimeMs = endElapsed.takeIf { !event.isPaused },
            timerRemainingMs = event.remainingMs,
            timerPaused = event.isPaused,
        )
    }

    /** A voice recording in progress, paused or just saved. */
    fun toChip(event: IslandEvent.AudioRecording): QuickActionChipModel.PopupChip {
        val title = context.getString(R.string.dynamic_island_event_recording)
        val icon = event.appIcon?.let { Icon.Loaded(it, null) }
        return eventChip(
            event = event,
            kind = SystemEventKind.Recording,
            icon = icon,
            chipIcon = icon ?: Icon.Resource(android.R.drawable.ic_dialog_info, null),
            title = title,
            text = event.appName,
            chipText = title,
            actions = notificationActions(event.actions),
            prominentText =
                context.getString(
                    when (event.state) {
                        RecordingState.RECORDING -> R.string.dynamic_island_event_recording
                        RecordingState.PAUSED -> R.string.dynamic_island_event_paused
                        RecordingState.SAVED -> R.string.dynamic_island_event_saved
                    }
                ),
        )
    }

    /** A recognised or playing song, with the notification's own actions. */
    fun toChip(event: IslandEvent.NowPlaying): QuickActionChipModel.PopupChip {
        val icon = event.appIcon?.let { Icon.Loaded(it, null) }
        return eventChip(
            event = event,
            kind = SystemEventKind.NowPlaying,
            icon = icon,
            chipIcon = icon ?: Icon.Resource(android.R.drawable.ic_dialog_info, null),
            title = event.songTitle,
            text = event.artist,
            chipText = event.songTitle,
            actions =
                notificationActions(event.actions) +
                    listOfNotNull(open(event.sbn?.notification?.contentIntent)),
        )
    }

    /**
     * The apps used last. The chip carries the glyph and how many there are; the popup switches to
     * one of the three most recent. Null while there is no app to go back to.
     */
    fun toChip(
        event: IslandEvent.AppSwitch,
        switchApp: (Int) -> Unit,
    ): QuickActionChipModel.PopupChip? {
        val previous = event.previousApp ?: event.recentApps.firstOrNull() ?: return null
        return eventChip(
            event = event,
            kind = SystemEventKind.RecentApps,
            icon = previous.appIcon?.let { Icon.Loaded(it, null) },
            chipIcon = Icon.Resource(R.drawable.dynamic_island_recent_apps, null),
            title = context.getString(R.string.dynamic_island_event_recent_apps),
            text = previous.appName,
            chipText = event.recentApps.size.toString(),
            actions =
                event.recentApps.take(3).map { app ->
                    PopupActionModel(label = app.appName, onClick = { switchApp(app.taskId) })
                },
        )
    }

    private fun appIcon(sbn: android.service.notification.StatusBarNotification): Drawable? =
        try {
            val appContext =
                if (sbn.user == android.os.UserHandle.ALL) context
                else context.createContextAsUser(sbn.user, 0)
            appContext.packageManager.getApplicationIcon(sbn.packageName)
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            null
        }

    private fun notificationActions(
        items: List<IslandEvent.NotificationAction>
    ): List<PopupActionModel> =
        items.mapNotNull { item ->
            item.action.actionIntent.toSendAction()?.let { PopupActionModel(item.label.toString(), it) }
        }

    private fun open(intent: PendingIntent?): PopupActionModel? =
        intent
            .toActivityLaunchAction(
                activityStarter,
                activityIntentHelper,
                lockscreenUserManager,
                keyguardStateController,
            )
            ?.let {
                PopupActionModel(context.getString(R.string.dynamic_island_event_open), it)
            }

    /**
     * A chip for an event that only differs from the others in what it shows. [chipIcon] is what
     * the chip itself carries and defaults to [icon]; an app's own icon keeps its colors.
     */
    private fun eventChip(
        event: IslandEvent,
        kind: SystemEventKind,
        icon: Icon?,
        title: String,
        text: String,
        chipIcon: Icon? = icon,
        chipText: String? = null,
        actions: List<PopupActionModel> = emptyList(),
        progress: Float? = null,
        indeterminate: Boolean = false,
        prominentText: String? = null,
        image: Icon? = null,
        appName: String? = null,
        timerEndElapsedRealtimeMs: Long? = null,
        timerRemainingMs: Long? = null,
        timerPaused: Boolean = false,
        autoPopupRequest: Long? = null,
        autoPopupDurationMs: Long = 0L,
    ): QuickActionChipModel.PopupChip {
        val shownIcon = chipIcon ?: Icon.Resource(android.R.drawable.ic_dialog_info, null)
        return QuickActionChipModel.PopupChip(
            chipId = QuickActionChipId.SystemEvent(event.id),
            icons = listOf(ChipIcon(icon = shownIcon, tint = shownIcon is Icon.Resource)),
            chipContent = chipText?.takeIf { it.isNotBlank() }?.let { ChipContent.Text(it) },
            colors = ChipColors.DynamicIsland,
            contentDescription =
                ContentDescription.Loaded(
                    listOfNotNull(title, text, prominentText)
                        .distinct()
                        .filter { it.isNotBlank() }
                        .joinToString(": ")
                ),
            autoPopupRequest = autoPopupRequest,
            autoPopupDurationMs = autoPopupDurationMs,
            popupContent =
                PopupContentModel.SystemEvent(
                    kind = kind,
                    title = title,
                    text = text,
                    actions = actions,
                    progress = progress,
                    indeterminate = indeterminate,
                    icon = icon ?: shownIcon,
                    prominentText = prominentText,
                    image = image,
                    appName = appName,
                    timerEndElapsedRealtimeMs = timerEndElapsedRealtimeMs,
                    timerRemainingMs = timerRemainingMs,
                    timerPaused = timerPaused,
                ),
        )
    }

    private companion object {
        const val UNLOCK_POPUP_MS = 2_000L
        const val NOTIFICATION_POPUP_MS = 4_500L
    }
}
