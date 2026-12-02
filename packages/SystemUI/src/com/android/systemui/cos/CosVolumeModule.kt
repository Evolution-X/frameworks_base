/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.cos

import com.android.systemui.volume.StyledVolumePanelLooks
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module

/** Declares the optional hooks the volume dialog asks for and binds the looks drawn in-tree. */
@Module
interface CosVolumeModule {
    @BindsOptionalOf fun volumePanelLooks(): VolumePanelLooks

    @Binds fun styledVolumePanelLooks(looks: StyledVolumePanelLooks): VolumePanelLooks
}
