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

import android.content.Context
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.getValue
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.islandevents.data.source.AppTrackingIslandManager
import com.android.systemui.islandevents.data.source.BiometricIslandManager
import com.android.systemui.islandevents.data.source.ConnectivityIslandManager
import com.android.systemui.islandevents.data.source.NotificationIslandManager
import com.android.systemui.islandevents.data.source.SmartspaceIslandManager
import com.android.systemui.islandevents.data.source.SystemIslandManager
import com.android.systemui.islandevents.domain.NotificationAlertPolicy
import com.android.systemui.islandevents.model.IslandEvent
import com.android.systemui.islandevents.model.RecordingState
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.android.systemui.statusbar.policy.ZenModeController
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings
import com.android.systemui.statusbar.quickactions.popups.shared.SystemEventFeature
import com.android.systemui.statusbar.quickactions.popups.shared.SystemEventFeature.*
import com.android.systemui.statusbar.quickactions.popups.shared.model.QuickActionChipModel
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import javax.inject.Provider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Runs its own session of the island event sources while the dynamic island is enabled and exposes
 * their events as island chips, each behind its own [SystemEventFeature] switch. The sources are
 * not singletons, so this session never shares listeners or state with the Ax dynamic bar.
 *
 * Charging and live updates are not mapped here: they have their own chips and switches.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SystemEventPopupChipsViewModel
@AssistedInject
constructor(
    @Application private val context: Context,
    private val systemProvider: Provider<SystemIslandManager>,
    private val connectivityProvider: Provider<ConnectivityIslandManager>,
    private val biometricProvider: Provider<BiometricIslandManager>,
    private val notificationProvider: Provider<NotificationIslandManager>,
    private val appTrackingProvider: Provider<AppTrackingIslandManager>,
    private val smartspaceProvider: Provider<SmartspaceIslandManager>,
    private val zenModeController: ZenModeController,
    private val audioManager: android.media.AudioManager,
    private val lockscreenUserManager: NotificationLockscreenUserManager,
    private val mapper: SystemEventPopupMapper,
) : HydratedActivatable() {

    val chips: List<QuickActionChipModel.PopupChip> by
        DynamicIslandFeatureSettings.observeDynamicIslandFeatureEnabled(
                context,
                Settings.System.STATUS_BAR_SHOW_DYNAMIC_ISLAND,
                defaultValue = false,
            )
            .distinctUntilChanged()
            .flatMapLatest { enabled -> if (enabled) events() else flowOf(emptyList()) }
            .hydratedStateOf(traceName = "chips", initialValue = emptyList())

    /** The events whose own switch is on, which changes as the switches are flipped. */
    private fun enabledFeatures(): Flow<Set<SystemEventFeature>> {
        val features = SystemEventFeature.values().toList()
        return combine(
                features.map { feature ->
                    DynamicIslandFeatureSettings.observeDynamicIslandFeatureEnabled(
                        context,
                        feature.settingKey,
                        defaultValue = feature.defaultEnabled,
                    )
                }
            ) { enabled ->
                features.filterIndexed { index, _ -> enabled[index] }.toSet()
            }
            .distinctUntilChanged()
    }

    private fun events(): Flow<List<QuickActionChipModel.PopupChip>> = channelFlow {
        val system = systemProvider.get()
        val connectivity = connectivityProvider.get()
        val biometric = biometricProvider.get()
        val notifications = notificationProvider.get()
        val appTracking = appTrackingProvider.get()
        val smartspace = smartspaceProvider.get()
        val features = SystemEventFeature.values().toList()
        val enabledFeatures =
            enabledFeatures().stateIn(this, SharingStarted.Eagerly, emptySet())

        // The source keeps the event for as long as the device stays connected, so each
        // connection is shown for a short while rather than for as long as it lasts.
        val bluetooth =
            BriefEvent<IslandEvent.Bluetooth>(
                scope = this,
                durationMs = BLUETOOTH_CHIP_MS,
                keyOf = { it.address },
                clear = connectivity::clearBluetooth,
            )
        val hotspot =
            BriefEvent<IslandEvent.Hotspot>(
                scope = this,
                durationMs = HOTSPOT_CHIP_MS,
                keyOf = { it.id },
                clear = connectivity::clearHotspot,
            )
        val vpn =
            BriefEvent<IslandEvent.Vpn>(
                scope = this,
                durationMs = VPN_CHIP_MS,
                keyOf = { it.id },
                clear = connectivity::clearVpn,
            )

        // Heads-up notifications are put away while the island shows notifications itself.
        fun updateHeadsUp(suppress: Boolean) {
            val resolver = context.contentResolver
            val key = Settings.Global.HEADS_UP_NOTIFICATIONS_ENABLED
            val saved = Settings.Global.getString(resolver, SAVED_HEADS_UP)
            if (suppress) {
                if (saved == null) {
                    Settings.Global.putInt(
                        resolver,
                        SAVED_HEADS_UP,
                        Settings.Global.getInt(resolver, key, 1),
                    )
                }
                Settings.Global.putInt(resolver, key, 0)
            } else if (saved != null) {
                if (Settings.Global.getInt(resolver, key, 1) == 0) {
                    Settings.Global.putInt(resolver, key, saved.toIntOrNull() ?: 1)
                }
                Settings.Global.putString(resolver, SAVED_HEADS_UP, null)
            }
        }

        val expiryJobs = mutableMapOf<String, Job>()
        fun expire(event: IslandEvent, duration: Long, clear: () -> Unit) {
            launch {
                expiryJobs.remove(event.id)?.cancel()
                expiryJobs[event.id] = launch {
                    delay(duration)
                    clear()
                    expiryJobs.remove(event.id)
                }
            }
        }

        system.storageNamespace = "_dynamic_island_${context.userId}"
        system.onRingerChanged = { event -> expire(event, RINGER_CHIP_MS, system::clearRinger) }
        system.onClipboardCopied = { event ->
            expire(event, CLIPBOARD_CHIP_MS, system::clearClipboard)
        }
        biometric.onBiometricUnlock = { event -> expire(event, UNLOCK_CHIP_MS, biometric::clear) }
        notifications.updateVisibleNotifications = true
        notifications.acceptNotification = { sbn ->
            sbn.userId == UserHandle.USER_ALL || lockscreenUserManager.isCurrentProfile(sbn.userId)
        }
        notifications.onNotificationPosted = { event ->
            val previous = notifications.notificationEvents.value.firstOrNull { it.id == event.id }
            if (
                NOTIFICATIONS in enabledFeatures.value &&
                    (previous != null ||
                        !NotificationAlertPolicy.shouldSuppress(
                            event,
                            enabled = true,
                            zenMode = zenModeController.zen,
                            ringerMode = audioManager.ringerMode,
                        ))
            ) {
                // A progress update keeps the notification's place in the island.
                val update =
                    if (
                        previous != null && (event.progress >= 0 || event.isProgressIndeterminate)
                    ) {
                        event.copy(createdAt = previous.createdAt)
                    } else {
                        event
                    }
                notifications.coalesceNotification(update)
            }
            if (event.progress < 0 && !event.isProgressIndeterminate) {
                expire(event, NOTIFICATION_CHIP_MS) { notifications.dismissNotification(event) }
            } else {
                launch { expiryJobs.remove(event.id)?.cancel() }
            }
        }

        val connectivityEvents =
            combine(
                system.ringerEvent,
                system.clipboardEvent,
                connectivity.bluetoothEvent,
                connectivity.hotspotEvent,
                connectivity.vpnEvent,
            ) { ringer, clipboard, bluetoothEvent, hotspotEvent, vpnEvent ->
                listOfNotNull(ringer, clipboard, bluetoothEvent, hotspotEvent, vpnEvent)
            }
        val statusEvents =
            combine(
                biometric.biometricEvent,
                appTracking.appSwitchEvent,
                notifications.timerEvent,
                notifications.audioRecordingEvent,
            ) { unlock, apps, timer, recording ->
                listOfNotNull(unlock, apps, timer, recording)
            }
        val notificationEvents =
            combine(
                notifications.callEvents,
                notifications.notificationEvents,
                notifications.nowPlayingEvent,
                smartspace.nowPlayingEvent,
            ) { calls, alerts, nowPlaying, recognized ->
                // A call's own notification is the call card, not a second chip.
                calls +
                    alerts.filter { alert -> calls.none { it.sbn.key == alert.sbn.key } } +
                    listOfNotNull(recognized ?: nowPlaying)
            }
        try {
            launch(start = CoroutineStart.UNDISPATCHED) {
                notifications.audioRecordingEvent.collect { event ->
                    if (event?.state == RecordingState.SAVED) {
                        expire(event, RECORDING_SAVED_CHIP_MS, notifications::clearAudioRecording)
                    }
                }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                combine(connectivityEvents, statusEvents, notificationEvents, enabledFeatures) {
                        a,
                        b,
                        c,
                        enabled ->
                        (a + b + c).filter { SystemEventFeature.forEvent(it) in enabled }
                    }
                    .collect { events ->
                        bluetooth.onEvent(events.filterIsInstance<IslandEvent.Bluetooth>().firstOrNull())
                        hotspot.onEvent(events.filterIsInstance<IslandEvent.Hotspot>().firstOrNull())
                        vpn.onEvent(events.filterIsInstance<IslandEvent.Vpn>().firstOrNull())
                        // Only an app switch asks for nothing to be shown, so alone it is no chip.
                        if (events.none { it.behavior.autoShowsIsland }) {
                            send(emptyList())
                            return@collect
                        }
                        val notificationCount = events.count { it is IslandEvent.Notification }
                        send(
                            events.sorted().mapNotNull { event ->
                                chipFor(
                                        event = event,
                                        connectivity = connectivity,
                                        appTracking = appTracking,
                                        system = system,
                                        notificationCount = notificationCount,
                                    )
                                    ?.withLifecycle(
                                        event = event,
                                        biometric = biometric,
                                        expire = ::expire,
                                        keep = { id -> launch { expiryJobs.remove(id)?.cancel() } },
                                        notifications = notifications,
                                    )
                            }
                        )
                    }
            }
            launch {
                enabledFeatures.collect { enabled ->
                    updateHeadsUp(NOTIFICATIONS in enabled)
                    if (RINGER in enabled) system.startRinger() else system.stopRinger()
                    if (CLIPBOARD in enabled) system.startClipboard() else system.stopClipboard()
                    if (BLUETOOTH in enabled) connectivity.startBluetooth()
                    else connectivity.stopBluetooth()
                    if (HOTSPOT in enabled) connectivity.startHotspot()
                    else connectivity.stopHotspot()
                    if (VPN in enabled) connectivity.startVpn() else connectivity.stopVpn()
                    if (UNLOCK in enabled) biometric.startListening()
                    else biometric.stopListening()
                    if (RECENT_APPS in enabled) appTracking.startListening()
                    else appTracking.stopListening()
                    if (NOW_PLAYING in enabled) smartspace.startListening()
                    else smartspace.stopListening()

                    // Only the notification types whose switch is on are requested. Alarms,
                    // stopwatches and sports have chips of their own.
                    val notificationTypes = enabled.mapNotNull { it.notificationType }.toSet()
                    notifications.disabledTypes =
                        setOf("alarm", "stopwatch", "sports") +
                            (features.mapNotNull { it.notificationType }.toSet() -
                                notificationTypes)
                    if (notificationTypes.isNotEmpty()) notifications.startListening()
                    else notifications.stopListening()
                }
            }
            awaitCancellation()
        } finally {
            updateHeadsUp(false)
            expiryJobs.values.forEach { it.cancel() }
            system.onRingerChanged = null
            system.onClipboardCopied = null
            biometric.onBiometricUnlock = null
            notifications.onNotificationPosted = null
            bluetooth.cancel()
            hotspot.cancel()
            vpn.cancel()
            system.stopRinger()
            system.stopClipboard()
            connectivity.stopBluetooth()
            connectivity.stopHotspot()
            connectivity.stopVpn()
            biometric.stopListening()
            notifications.stopListening()
            appTracking.stopListening()
            smartspace.stopListening()
        }
    }

    private fun chipFor(
        event: IslandEvent,
        connectivity: ConnectivityIslandManager,
        appTracking: AppTrackingIslandManager,
        system: SystemIslandManager,
        notificationCount: Int,
    ): QuickActionChipModel.PopupChip? =
        when (event) {
            is IslandEvent.Bluetooth -> mapper.toChip(event, connectivity::disconnectBluetooth)
            is IslandEvent.Hotspot -> mapper.toChip(event)
            is IslandEvent.Vpn -> mapper.toChip(event)
            is IslandEvent.Call -> mapper.toChip(event)
            is IslandEvent.BiometricUnlock -> mapper.toChip(event)
            is IslandEvent.RingerMode -> mapper.toChip(event, system::setRingerMode)
            is IslandEvent.Clipboard -> mapper.toChip(event)
            is IslandEvent.Notification -> mapper.toChip(event, notificationCount)
            is IslandEvent.Timer -> mapper.toChip(event)
            is IslandEvent.AudioRecording -> mapper.toChip(event)
            is IslandEvent.NowPlaying -> mapper.toChip(event)
            is IslandEvent.AppSwitch -> mapper.toChip(event, appTracking::switchToApp)
            else -> null
        }

    /**
     * Ties how long an event stays to its chip: an unlock goes once its popup was up, and a
     * notification is dropped a while after its popup closes, but not while the popup is open.
     */
    private fun QuickActionChipModel.PopupChip.withLifecycle(
        event: IslandEvent,
        biometric: BiometricIslandManager,
        expire: (IslandEvent, Long, () -> Unit) -> Unit,
        keep: (String) -> Unit,
        notifications: NotificationIslandManager,
    ): QuickActionChipModel.PopupChip =
        copy(
            onAutoPopupShown = {
                if (event is IslandEvent.BiometricUnlock) {
                    expire(event, autoPopupDurationMs, biometric::clear)
                }
            },
            onPopupShown = {
                if (event is IslandEvent.Notification) keep(event.id)
            },
            onPopupHidden = {
                if (
                    event is IslandEvent.Notification &&
                        event.progress < 0 &&
                        !event.isProgressIndeterminate
                ) {
                    expire(event, NOTIFICATION_HIDDEN_CHIP_MS) {
                        // Only the notification that was shown, not a newer one under the same id.
                        if (
                            notifications.notificationEvents.value.any {
                                it.id == event.id && it.createdAt == event.createdAt
                            }
                        ) {
                            notifications.dismissNotification(event)
                        }
                    }
                }
            },
        )

    /**
     * Clears an event [durationMs] after it first shows up, and again for every later event whose
     * [keyOf] differs, so a source that holds its event can still be shown briefly.
     */
    private class BriefEvent<T : Any>(
        private val scope: CoroutineScope,
        private val durationMs: Long,
        private val keyOf: (T) -> Any,
        private val clear: () -> Unit,
    ) {
        private var shownKey: Any? = null
        private var expiry: Job? = null

        fun onEvent(event: T?) {
            if (event == null) {
                shownKey = null
                expiry?.cancel()
                return
            }
            val key = keyOf(event)
            if (key == shownKey) return
            shownKey = key
            expiry?.cancel()
            expiry =
                scope.launch {
                    delay(durationMs)
                    clear()
                }
        }

        fun cancel() {
            expiry?.cancel()
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(): SystemEventPopupChipsViewModel
    }

    private companion object {
        /** The pop-up setting from before the island took over, kept across restarts. */
        const val SAVED_HEADS_UP = "dynamic_island_saved_heads_up"
        const val BLUETOOTH_CHIP_MS = 8_000L
        const val HOTSPOT_CHIP_MS = 8_000L
        const val VPN_CHIP_MS = 8_000L
        const val RINGER_CHIP_MS = 2_500L
        const val CLIPBOARD_CHIP_MS = 10_000L
        const val UNLOCK_CHIP_MS = 10_000L
        const val NOTIFICATION_CHIP_MS = 8_000L
        const val NOTIFICATION_HIDDEN_CHIP_MS = 5_000L
        const val RECORDING_SAVED_CHIP_MS = 5_000L
    }
}
