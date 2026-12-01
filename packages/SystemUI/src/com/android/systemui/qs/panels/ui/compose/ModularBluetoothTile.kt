/*
 * Copyright (C) 2014-2026 The BlissRoms Project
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

package com.android.systemui.qs.panels.ui.compose

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.settingslib.Utils
import com.android.systemui.bluetooth.connecteddevices.BluetoothDeviceCategory
import com.android.systemui.bluetooth.connecteddevices.ConnectedBluetoothDevice
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.qs.panels.ui.compose.infinitegrid.TileColors
import com.android.systemui.res.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal const val BLUETOOTH_TILE_SPEC = "bt"

/** The devices the big Bluetooth tile shows. */
val LocalConnectedBluetoothDevices =
    compositionLocalOf<StateFlow<List<ConnectedBluetoothDevice>>> { MutableStateFlow(emptyList()) }

private val PagerDotSize = 5.dp
private val PagerDotSpacing = 4.dp
private const val INACTIVE_DOT_ALPHA = 0.35f

/**
 * The Bluetooth tile at 2x2: a page for every connected device with its icon, name and battery, and
 * the label of the tile when there is none.
 */
@Composable
internal fun ModularBluetoothTileContent(
    label: String,
    secondaryLabel: String?,
    iconProvider: Context.() -> Icon,
    colors: TileColors,
    isActive: Boolean,
    onToggle: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val connected by LocalConnectedBluetoothDevices.current.collectAsStateWithLifecycle()
    val devices = if (isActive) connected else emptyList()
    val pagerState = rememberPagerState { devices.size.coerceAtLeast(1) }
    val scale = LocalTileScale.current

    Box(modifier.fillMaxSize()) {
        VerticalPager(
            state = pagerState,
            userScrollEnabled = devices.size > 1,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val device = devices.getOrNull(page)
            val deviceIcon = device?.category?.iconRes()
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier =
                    Modifier.fillMaxSize().padding(AxTileDefaults.LargeTilePadding * scale),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier.size(AxTileDefaults.LargeIconContainerSize * scale)
                            .clip(CircleShape)
                            .background(colors.iconBackground)
                            .then(
                                if (onToggle != null) Modifier.clickable(onClick = onToggle)
                                else Modifier
                            ),
                ) {
                    ModularTileIcon(
                        // The icon of the device stays while there is one.
                        spec = BLUETOOTH_TILE_SPEC.takeIf { deviceIcon == null },
                        active = isActive,
                        iconProvider =
                            if (deviceIcon != null) ({ Icon.Resource(deviceIcon, null) })
                            else iconProvider,
                        color = colors.icon,
                        size = { AxTileDefaults.LargeIconSize * scale },
                    )
                }
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = device?.name ?: label,
                        color = colors.label,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val status = if (device != null) device.statusText() else secondaryLabel
                    if (!status.isNullOrBlank()) {
                        Text(
                            text = status,
                            color = colors.secondaryLabel,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (devices.size > 1) {
            Column(
                verticalArrangement = Arrangement.spacedBy(PagerDotSpacing),
                modifier =
                    Modifier.align(Alignment.CenterEnd)
                        .padding(end = AxTileDefaults.LargeTilePadding * scale),
            ) {
                repeat(devices.size) { index ->
                    val alpha = if (index == pagerState.currentPage) 1f else INACTIVE_DOT_ALPHA
                    Box(
                        Modifier.size(PagerDotSize)
                            .background(colors.label.copy(alpha = alpha), CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectedBluetoothDevice.statusText(): String =
    batteryLevel?.let { Utils.formatPercentage(it) }
        ?: stringResource(R.string.quick_settings_connected)

@DrawableRes
private fun BluetoothDeviceCategory.iconRes(): Int? =
    when (this) {
        BluetoothDeviceCategory.WATCH -> R.drawable.ic_watch
        BluetoothDeviceCategory.EARBUDS ->
            com.android.settingslib.R.drawable.ic_bt_untethered_earbuds
        BluetoothDeviceCategory.HEADPHONES -> com.android.internal.R.drawable.ic_bt_headphones_a2dp
        BluetoothDeviceCategory.HEADSET -> com.android.internal.R.drawable.ic_bt_headset_hfp
        BluetoothDeviceCategory.HEARING_AID -> com.android.internal.R.drawable.ic_bt_hearing_aid
        BluetoothDeviceCategory.SPEAKER ->
            com.android.settingslib.R.drawable.ic_bt_le_audio_speakers
        BluetoothDeviceCategory.CAR -> com.android.settingslib.R.drawable.ic_media_car
        BluetoothDeviceCategory.STYLUS -> R.drawable.ic_bt_stylus
        BluetoothDeviceCategory.GAMEPAD -> com.android.settingslib.R.drawable.ic_media_game_console
        BluetoothDeviceCategory.KEYBOARD -> com.android.internal.R.drawable.ic_lockscreen_ime
        BluetoothDeviceCategory.MOUSE -> com.android.internal.R.drawable.ic_bt_pointing_hid
        BluetoothDeviceCategory.COMPUTER -> com.android.internal.R.drawable.ic_bt_laptop
        BluetoothDeviceCategory.PHONE -> com.android.internal.R.drawable.ic_phone
        BluetoothDeviceCategory.OTHER -> null
    }
