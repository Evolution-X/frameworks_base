/*
 * Copyright (C) 2026 RisingOS Revived Android Project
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

package com.android.systemui.evolution.scene

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.android.systemui.res.R
import com.android.systemui.util.WallpaperDepthUtils

/**
 * Places the Evolution X full screen layers in the scene window.
 *
 * With the scene container the legacy shade root ([R.id.legacy_window_root]) stays in the window
 * but is hidden, so views added there never show. They go to the scene window root
 * ([R.id.scene_window_root]) instead.
 */
object EvolutionSceneWindowLayers {

    /** The scene window root holding [legacyRoot], or null in legacy mode. */
    @JvmStatic
    fun sceneWindowRoot(legacyRoot: View): ViewGroup? {
        val parent = legacyRoot.parent as? ViewGroup ?: return null
        return if (parent.id == R.id.scene_window_root) parent else null
    }

    /**
     * The container for the full screen overlays, created right behind the scenes on first use.
     * The lockscreen scene is transparent so the overlays show on the lockscreen and AOD, while
     * the shade, quick settings and bouncer draw over them like the legacy scrims did.
     */
    @JvmStatic
    fun overlayContainer(sceneRoot: ViewGroup): ViewGroup {
        sceneRoot.findViewById<ViewGroup>(R.id.custom_overlay_container)?.let {
            return it
        }
        return FrameLayout(sceneRoot.context).apply {
            id = R.id.custom_overlay_container
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            sceneRoot.addView(this, scenesIndex(sceneRoot).coerceAtLeast(0), matchParent())
        }
    }

    /**
     * Adds the depth wallpaper subject right after the scenes and before the notification stack,
     * the same "clock < subject < notifications" order the legacy keyguard root used. Does nothing
     * until both the scenes and the subject exist, or once the subject is in place.
     */
    @JvmStatic
    fun addDepthWallpaperLayer(sceneRoot: ViewGroup) {
        val depth = WallpaperDepthUtils.get() ?: return
        val scenes = scenesIndex(sceneRoot)
        val layer = depth.depthWallpaperView
        if (scenes < 0 || layer.parent === sceneRoot) return
        (layer.parent as? ViewGroup)?.removeView(layer)
        sceneRoot.clipChildren = false
        sceneRoot.addView(layer, scenes + 1, matchParent())
        depth.updateDepthWallpaperVisibility()
    }

    private fun scenesIndex(sceneRoot: ViewGroup): Int =
        sceneRoot.indexOfChild(sceneRoot.findViewById(R.id.scene_container_root_composable))

    private fun matchParent() =
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
}
