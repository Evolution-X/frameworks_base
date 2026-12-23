// SPDX-FileCopyrightText: Evolution X
// SPDX-License-Identifier: Apache-2.0

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.android.settingslib.R
import org.json.JSONObject

private const val TAG = "ThemedStatusIcon"
private const val SETTING = Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES
private const val SIGNAL = "android.theme.customization.signal_icon"
private const val WIFI = "android.theme.customization.wifi_icon"

// Drawn at this height, then scaled down to the size of the status bar
private const val RENDER_HEIGHT = 72

/** The signal icon of the style picked in the theme store, or null to draw the stock one. */
@Composable
fun themedSignalIcon(level: Int, numberOfLevels: Int): ImageBitmap? {
    val bars = if (numberOfLevels == 6) 5 else 4
    return rememberThemedIcons(SIGNAL, bars + 1) { "ic_signal_cellular_${it}_${bars}_bar" }
        ?.getOrNull(level)
}

/** Same for Wi-Fi. The icons for a network without internet stay stock. */
@Composable
fun themedWifiIcon(resId: Int?): ImageBitmap? {
    // The stock icons have one bar less, ic_wifi_2 is used for both levels 2 and 3
    val level =
        when (resId) {
            R.drawable.ic_wifi_0 -> 0
            R.drawable.ic_wifi_1 -> 1
            R.drawable.ic_wifi_2 -> 3
            R.drawable.ic_wifi_3 -> 4
            else -> -1
        }
    return rememberThemedIcons(WIFI, 5) { "ic_wifi_signal_$it" }?.getOrNull(level)
}

@Composable
private fun rememberThemedIcons(
    category: String,
    count: Int,
    name: (Int) -> String,
): List<ImageBitmap>? {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    var overlay by
        remember(category, configuration) { mutableStateOf(overlayOf(context, category)) }
    DisposableEffect(context, category, configuration) {
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    overlay = overlayOf(context, category)
                }
            }
        val resolver = context.contentResolver
        resolver.registerContentObserver(
            Settings.Secure.getUriFor(SETTING),
            false,
            observer,
            UserHandle.USER_ALL,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return remember(overlay, count) { overlay?.let { load(context, it, List(count, name)) } }
}

private fun overlayOf(context: Context, category: String): String? =
    runCatching {
            Settings.Secure.getStringForUser(
                    context.contentResolver,
                    SETTING,
                    UserHandle.USER_CURRENT,
                )
                ?.let { JSONObject(it).optString(category) }
                ?.takeIf { it.isNotEmpty() }
        }
        .getOrNull()

/** Loads all levels and crops them by the same amount, so that they keep their proportions. */
private fun load(context: Context, overlay: String, names: List<String>): List<ImageBitmap>? =
    runCatching {
            val source = context.createPackageContext(overlay, 0)
            val bitmaps =
                names.map { name ->
                    val id = source.resources.getIdentifier(name, "drawable", overlay)
                    val icon = checkNotNull(source.getDrawable(id))
                    val ratio = icon.intrinsicWidth.toFloat() / icon.intrinsicHeight
                    val width = (RENDER_HEIGHT * ratio).toInt().coerceIn(1, RENDER_HEIGHT * 4)
                    Bitmap.createBitmap(width, RENDER_HEIGHT, Bitmap.Config.ARGB_8888).also {
                        icon.setBounds(0, 0, width, RENDER_HEIGHT)
                        icon.draw(Canvas(it))
                    }
                }
            val bounds = Rect()
            bitmaps.forEach { bounds.union(it.opaqueBounds()) }
            check(!bounds.isEmpty)
            bitmaps.map {
                bounds.intersect(0, 0, it.width, it.height)
                Bitmap.createBitmap(it, bounds.left, bounds.top, bounds.width(), bounds.height())
                    .asImageBitmap()
            }
        }
        .onFailure { Log.w(TAG, "Can't load the icons of $overlay", it) }
        .getOrNull()

private fun Bitmap.opaqueBounds(): Rect {
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    val bounds = Rect()
    pixels.forEachIndexed { i, pixel ->
        if (pixel ushr 24 != 0) {
            val x = i % width
            val y = i / width
            bounds.union(x, y, x + 1, y + 1)
        }
    }
    return bounds
}
