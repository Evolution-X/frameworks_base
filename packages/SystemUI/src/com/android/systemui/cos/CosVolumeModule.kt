/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.cos

import dagger.BindsOptionalOf
import dagger.Module

/** Declares the optional hooks the volume dialog asks for. */
@Module
interface CosVolumeModule {
    @BindsOptionalOf fun volumePanelLooks(): VolumePanelLooks
}
