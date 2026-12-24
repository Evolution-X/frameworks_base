/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import android.content.Context
import android.content.res.Resources
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemProperties
import android.os.UserHandle
import android.provider.Settings
import android.view.ViewTreeObserver
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.android.internal.graphics.drawable.AxBlurCustomization
import com.android.internal.graphics.drawable.AxBlurRimPainter
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.cos.CosFeature
import com.android.systemui.cos.rememberCosFeature
import com.android.systemui.res.R
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object LiquidGlass {
    private const val SETTING = "liquid_glass"
    private const val STYLE_SETTING = "liquid_glass_style"
    private const val DUAL_TONE_SETTING = "liquid_glass_dual_tone"

    private var state: State<Boolean>? = null
    private var cosState: State<Boolean>? = null
    private var dualToneState: State<Boolean>? = null

    /** Evolver's dual-tone shade switch for Liquid Glass. */
    fun dualTone(context: Context): State<Boolean> =
        dualToneState
            ?: synchronized(this) {
                dualToneState
                    ?: run {
                        val resolver = context.applicationContext.contentResolver
                        val read = {
                            Settings.Secure.getIntForUser(
                                resolver,
                                DUAL_TONE_SETTING,
                                0,
                                UserHandle.USER_CURRENT,
                            ) == 1
                        }
                        val value = mutableStateOf(read())
                        resolver.registerContentObserver(
                            Settings.Secure.getUriFor(DUAL_TONE_SETTING),
                            false,
                            object : ContentObserver(Handler(Looper.getMainLooper())) {
                                override fun onChange(selfChange: Boolean) {
                                    value.value = read()
                                }
                            },
                            UserHandle.USER_ALL,
                        )
                        value.also { dualToneState = it }
                    }
            }

    fun cosStyle(context: Context): State<Boolean> =
        cosState
            ?: synchronized(this) {
                cosState
                    ?: run {
                        val resolver = context.applicationContext.contentResolver
                        val read = {
                            Settings.Secure.getIntForUser(
                                resolver,
                                STYLE_SETTING,
                                0,
                                UserHandle.USER_CURRENT,
                            ) == 1
                        }
                        val value = mutableStateOf(read())
                        resolver.registerContentObserver(
                            Settings.Secure.getUriFor(STYLE_SETTING),
                            false,
                            object : ContentObserver(Handler(Looper.getMainLooper())) {
                                override fun onChange(selfChange: Boolean) {
                                    value.value = read()
                                }
                            },
                            UserHandle.USER_ALL,
                        )
                        value.also { cosState = it }
                    }
            }

    fun enabled(context: Context): State<Boolean> =
        state
            ?: synchronized(this) {
                state
                    ?: run {
                        val resolver = context.applicationContext.contentResolver
                        // Glass without the shade blur under it reads as broken tiles and a
                        // dark header on a light panel, so it follows the shade blur toggle.
                        val read = {
                            Settings.Secure.getIntForUser(resolver, SETTING, 0, UserHandle.USER_CURRENT) !=
                                0 &&
                                com.android.systemui.shade.ShadeBlur.isOn(
                                    context.applicationContext
                                )
                        }
                        val value = mutableStateOf(read())
                        LiquidGlassTune.start(context.applicationContext)
                        val observer =
                            object : ContentObserver(Handler(Looper.getMainLooper())) {
                                override fun onChange(selfChange: Boolean) {
                                    value.value = read()
                                }
                            }
                        for (key in listOf(SETTING, com.android.systemui.shade.ShadeBlur.KEY)) {
                            resolver.registerContentObserver(
                                Settings.Secure.getUriFor(key),
                                false,
                                observer,
                                UserHandle.USER_ALL,
                            )
                        }
                        value.also { state = it }
                    }
            }

    @JvmStatic fun isEnabled(context: Context): Boolean = enabled(context).value

    /**
     * Whether the shade's header and empty-shade text are white in the light theme too:
     * iOS and ColorOS both draw them white over their glass.
     */
    @JvmStatic
    fun whiteShadeContent(context: Context): Boolean = LiquidGlassShade.ownsShade(context)

    /**
     * [context] itself, or a dark-theme copy of it when [whiteShadeContent] asks for white shade
     * content in the light theme: resolve on-surface colors from it.
     */
    @JvmStatic
    fun whiteShadeContext(context: Context): Context {
        val config = context.resources.configuration
        val night = config.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        if (night || !whiteShadeContent(context)) return context
        val dark = android.content.res.Configuration(config)
        dark.uiMode = (dark.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        return context.createConfigurationContext(dark)
    }

    @JvmStatic
    fun notificationGap(res: Resources, default: Int): Int =
        if (state?.value == true) (NOTIFICATION_GAP_DP * res.displayMetrics.density).roundToInt()
        else default

    private const val NOTIFICATION_GAP_DP = 8

    @JvmStatic fun viewSurface(): Int = LiquidGlassTune.color("view_surface", 0x59121216)

    @JvmStatic
    fun headsUpSurface(): Int = LiquidGlassTune.color("headsup_surface", 0x33FFFFFF)

    @JvmStatic
    fun lockscreenSurface(): Int = LiquidGlassTune.color("lockscreen_surface", 0x8C1C1C1E.toInt())

    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var glowDensity = 0f
    private var glowRadiusDp = -1f

    @JvmStatic
    fun drawGlow(
        canvas: Canvas,
        path: android.graphics.Path,
        bounds: RectF,
        density: Float,
        strength: Float,
    ) {
        val w = kotlin.math.ceil(bounds.width()).toInt()
        val h = kotlin.math.ceil(bounds.height()).toInt()
        if (w <= 0 || h <= 0) return
        drawGlow(canvas, shapeHash(path, bounds), { path }, bounds, density, strength)
    }

    @JvmStatic
    fun drawGlow(
        canvas: Canvas,
        shape: Int,
        path: () -> android.graphics.Path,
        bounds: RectF,
        density: Float,
        strength: Float,
    ) {
        val w = kotlin.math.ceil(bounds.width()).toInt()
        val h = kotlin.math.ceil(bounds.height()).toInt()
        if (w <= 0 || h <= 0) return
        val key = GlowKey(w, h, shape, strength, density, LiquidGlassTune.tag)
        val glow =
            glowCache.get(key)
                ?: renderGlow(path(), bounds, w, h, density, strength).also { glowCache.put(key, it) }
        canvas.drawBitmap(glow, bounds.left, bounds.top, null)
    }

    private data class GlowKey(
        val width: Int,
        val height: Int,
        val shape: Int,
        val strength: Float,
        val density: Float,
        val tune: String,
    )

    private val glowCache =
        object : android.util.LruCache<GlowKey, android.graphics.Bitmap>(24 * 1024 * 1024) {
            override fun sizeOf(key: GlowKey, value: android.graphics.Bitmap) = value.allocationByteCount
        }

    @JvmStatic
    fun shapeHashOf(path: android.graphics.Path, bounds: RectF): Int = shapeHash(path, bounds)

    private fun shapeHash(path: android.graphics.Path, bounds: RectF): Int {
        val points = path.approximate(0.5f)
        var hash = 1
        for (i in points.indices step 3) {
            hash = 31 * hash + (points[i + 1] - bounds.left).toBits()
            hash = 31 * hash + (points[i + 2] - bounds.top).toBits()
        }
        return hash
    }

    private fun renderGlow(
        path: android.graphics.Path,
        bounds: RectF,
        width: Int,
        height: Int,
        density: Float,
        strength: Float,
    ): android.graphics.Bitmap {
        val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        val glowRadius = LiquidGlassTune.f("glow_radius", 6.0f)
        if (glowRadius != glowRadiusDp || glowDensity != density) {
            glowRadiusDp = glowRadius
            glowDensity = density
            glowPaint.maskFilter =
                if (glowRadius > 0f) BlurMaskFilter(glowRadius * density, BlurMaskFilter.Blur.INNER)
                else null
        }
        fun white(alpha: Float) = android.graphics.Color.argb(alpha * strength, 1f, 1f, 1f)
        val (x0, x1) = lightX(0f, width.toFloat())
        glowPaint.shader =
            LinearGradient(
                x0,
                0f,
                x1,
                height.toFloat(),
                intArrayOf(
                    white(LiquidGlassTune.f("glow_tl", 0.1f)),
                    white(LiquidGlassTune.f("glow_tl_mid", 0.0f)),
                    white(LiquidGlassTune.f("glow_mid", 0.0f)),
                    white(LiquidGlassTune.f("glow_br_mid", 0.0f)),
                    white(LiquidGlassTune.f("glow_br", 0.06f)),
                ),
                floatArrayOf(0f, 0.3f, 0.5f, 0.7f, 1f),
                Shader.TileMode.CLAMP,
            )
        val canvas = Canvas(bitmap)
        canvas.translate(-bounds.left, -bounds.top)
        canvas.drawPath(path, glowPaint)
        return bitmap
    }

    private val roundGlowRadii = FloatArray(8)

    /** The glow of a rounded rect with one corner [radius], at any size. */
    @JvmStatic
    fun drawRoundGlow(canvas: Canvas, rect: RectF, radius: Float, density: Float, strength: Float) {
        roundGlowRadii.fill(radius)
        drawRoundRectGlow(canvas, rect, roundGlowRadii, density, strength)
    }

    private fun drawRoundRectGlow(
        canvas: Canvas,
        rect: RectF,
        radii: FloatArray,
        density: Float,
        strength: Float,
    ) {
        val glowRadius = LiquidGlassTune.f("glow_radius", 6.0f) * density
        val reach = kotlin.math.ceil(3f * (glowRadius * 0.57735f + 0.5f)).toInt() + 1
        val tl = radii[0].toInt()
        val tr = radii[2].toInt()
        val br = radii[4].toInt()
        val bl = radii[6].toInt()
        val key = RoundGlowKey(tl, tr, br, bl, glowRadius, LiquidGlassTune.tag)
        val mask = roundGlowCache.get(key) ?: renderRoundGlowMask(key, reach).also { roundGlowCache.put(key, it) }
        val left = maxOf(tl, bl) + reach
        val top = maxOf(tl, tr) + reach
        val right = maxOf(tr, br) + reach
        val bottom = maxOf(bl, br) + reach
        val w = rect.width()
        val h = rect.height()
        if (w <= 0f || h <= 0f) return
        val l = if (w < left + right) w * left / (left + right) else left.toFloat()
        val r = if (w < left + right) w - l else right.toFloat()
        val t = if (h < top + bottom) h * top / (top + bottom) else top.toFloat()
        val b = if (h < top + bottom) h - t else bottom.toFloat()
        fun white(alpha: Float) = android.graphics.Color.argb(alpha * strength, 1f, 1f, 1f)
        val (x0, x1) = lightX(rect.left, rect.right)
        roundGlowPaint.shader =
            LinearGradient(
                x0,
                rect.top,
                x1,
                rect.bottom,
                intArrayOf(
                    white(LiquidGlassTune.f("glow_tl", 0.1f)),
                    white(LiquidGlassTune.f("glow_tl_mid", 0.0f)),
                    white(LiquidGlassTune.f("glow_mid", 0.0f)),
                    white(LiquidGlassTune.f("glow_br_mid", 0.0f)),
                    white(LiquidGlassTune.f("glow_br", 0.06f)),
                ),
                floatArrayOf(0f, 0.3f, 0.5f, 0.7f, 1f),
                Shader.TileMode.CLAMP,
            )
        val mw = mask.width
        val mh = mask.height
        val xs = floatArrayOf(0f, l, w - r, w)
        val ys = floatArrayOf(0f, t, h - b, h)
        val sxs = intArrayOf(0, kotlin.math.ceil(l).toInt(), mw - kotlin.math.ceil(r).toInt(), mw)
        val sys = intArrayOf(0, kotlin.math.ceil(t).toInt(), mh - kotlin.math.ceil(b).toInt(), mh)
        sxs[1] = minOf(sxs[1], left)
        sxs[2] = maxOf(sxs[2], mw - right)
        sys[1] = minOf(sys[1], top)
        sys[2] = maxOf(sys[2], mh - bottom)
        for (row in 0..2) {
            if (ys[row + 1] <= ys[row]) continue
            for (col in 0..2) {
                if (xs[col + 1] <= xs[col]) continue
                glowSrc.set(sxs[col], sys[row], sxs[col + 1], sys[row + 1])
                if (glowSrc.isEmpty) continue
                glowDst.set(
                    rect.left + xs[col],
                    rect.top + ys[row],
                    rect.left + xs[col + 1],
                    rect.top + ys[row + 1],
                )
                canvas.drawBitmap(mask, glowSrc, glowDst, roundGlowPaint)
            }
        }
    }

    private data class RoundGlowKey(
        val tl: Int,
        val tr: Int,
        val br: Int,
        val bl: Int,
        val glowRadius: Float,
        val tune: String,
    )

    private fun renderRoundGlowMask(key: RoundGlowKey, reach: Int): android.graphics.Bitmap {
        val middle = 4
        val width = maxOf(key.tl, key.bl) + maxOf(key.tr, key.br) + 2 * reach + middle
        val height = maxOf(key.tl, key.tr) + maxOf(key.bl, key.br) + 2 * reach + middle
        val bitmap =
            android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ALPHA_8)
        val path = android.graphics.Path()
        path.addRoundRect(
            RectF(0f, 0f, width.toFloat(), height.toFloat()),
            floatArrayOf(
                key.tl.toFloat(), key.tl.toFloat(), key.tr.toFloat(), key.tr.toFloat(),
                key.br.toFloat(), key.br.toFloat(), key.bl.toFloat(), key.bl.toFloat(),
            ),
            android.graphics.Path.Direction.CW,
        )
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                if (key.glowRadius > 0f) {
                    maskFilter = BlurMaskFilter(key.glowRadius, BlurMaskFilter.Blur.INNER)
                }
            }
        Canvas(bitmap).drawPath(path, paint)
        return bitmap
    }

    private val roundGlowCache = android.util.LruCache<RoundGlowKey, android.graphics.Bitmap>(64)
    private val roundGlowPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val glowSrc = android.graphics.Rect()
    private val glowDst = RectF()

    private fun lightX(left: Float, right: Float): Pair<Float, Float> =
        if (LiquidGlassTune.f("light_dir", 1.0f) >= 0.5f) ((left + right) / 2).let { it to it }
        else left to right

    @JvmStatic
    fun rimShader(left: Float, top: Float, right: Float, bottom: Float, strength: Float): Shader {
        fun white(alpha: Float) = android.graphics.Color.argb(alpha * strength, 1f, 1f, 1f)
        val (x0, x1) = lightX(left, right)
        return LinearGradient(
            x0,
            top,
            x1,
            bottom,
            intArrayOf(
                white(LiquidGlassTune.f("rim_tl", 0.9f)),
                white(LiquidGlassTune.f("rim_tl_mid", 0.06f)),
                white(LiquidGlassTune.f("rim_mid", 0.02f)),
                white(LiquidGlassTune.f("rim_br_mid", 0.04f)),
                white(LiquidGlassTune.f("rim_br", 0.4f)),
            ),
            floatArrayOf(0f, 0.18f, 0.5f, 0.82f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    private val rimPath = android.graphics.Path()
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rimRect = RectF()
    private val rimRadii = FloatArray(8)

    // The edge highlight painter caches its rim per size, so each size keeps its own.
    private val axPainters =
        object : android.util.LruCache<Long, AxBlurRimPainter>(24) {
            override fun create(key: Long) = AxBlurRimPainter()
        }

    @JvmStatic
    fun drawRim(canvas: Canvas, rect: RectF, radii: FloatArray, density: Float) {
        if (rect.isEmpty) return
        val ax = LiquidGlassTune.axRim
        if (ax != null && ax.enabled) {
            val key =
                (rect.width().roundToInt().toLong() shl 40) or
                    (rect.height().roundToInt().toLong() shl 20) or
                    radii[0].roundToInt().toLong()
            axPainters.get(key)!!.draw(
                canvas, ax, density, rect.left, rect.top, rect.right, rect.bottom,
                radii[0], radii, 255,
            )
            return
        }
        rimPath.reset()
        rimPath.addRoundRect(rect, radii, android.graphics.Path.Direction.CW)
        drawRoundRectGlow(canvas, rect, radii, density, LiquidGlassTune.f("view_glow", 0.5f))
        val dark = LiquidGlassTune.f("edge_dark", 0.35f)
        val hair = if (dark > 0f) LiquidGlassTune.f("edge_dark_width", 0.8f) * density else 0f
        if (dark > 0f) {
            rimRect.set(rect)
            rimRect.inset(hair / 2f, hair / 2f)
            for (i in radii.indices) rimRadii[i] = (radii[i] - hair / 2f).coerceAtLeast(0f)
            rimPath.reset()
            rimPath.addRoundRect(rimRect, rimRadii, android.graphics.Path.Direction.CW)
            darkPaint.strokeWidth = hair
            darkPaint.color = android.graphics.Color.argb(dark, 0f, 0f, 0f)
            drawRoundRectStroke(canvas, rimRect, rimRadii, darkPaint)
        }
        val width = rimWidthDp * density
        rimRect.set(rect)
        rimRect.inset(width / 2f + hair, width / 2f + hair)
        for (i in radii.indices) rimRadii[i] = (radii[i] - width / 2f - hair).coerceAtLeast(0f)
        rimPath.reset()
        rimPath.addRoundRect(rimRect, rimRadii, android.graphics.Path.Direction.CW)
        rimPaint.strokeWidth = width
        rimPaint.shader =
            rimShader(rect.left, rect.top, rect.right, rect.bottom, LiquidGlassTune.f("view_rim", 0.3f))
        drawRoundRectStroke(canvas, rimRect, rimRadii, rimPaint)
    }

    // rimPath already holds this round rect. Equal circular corners stroke as a round rect,
    // which Skia draws analytically instead of tessellating the path.
    private fun drawRoundRectStroke(canvas: Canvas, rect: RectF, radii: FloatArray, paint: Paint) {
        val r = radii[0]
        if (radii.all { it == r }) canvas.drawRoundRect(rect, r, r, paint)
        else canvas.drawPath(rimPath, paint)
    }

    internal val rimWidthDp: Float
        get() = LiquidGlassTune.f("rim_width", 1.0f)
}

object LiquidGlassTune {
    val generation = mutableStateOf(0)
    private var lastGen = ""
    private val handler = Handler(Looper.getMainLooper())
    private val poll =
        object : Runnable {
            override fun run() {
                val gen = SystemProperties.get("debug.lg.gen")
                if (gen != lastGen) {
                    lastGen = gen
                    values.clear()
                    generation.value++
                }
                handler.postDelayed(this, 500)
            }
        }

    internal fun start(context: Context) {
        handler.removeCallbacks(poll)
        handler.post(poll)
        startAx(context)
        if (userResolver != null) return
        val resolver = context.contentResolver
        userResolver = resolver
        readUser(resolver)
        val observer =
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    readUser(resolver)
                    generation.value++
                }
            }
        for (key in QS_KEYS) {
            resolver.registerContentObserver(
                Settings.Secure.getUriFor(key),
                false,
                observer,
                UserHandle.USER_ALL,
            )
        }
    }

    // The look set on Evolver's Liquid Glass page, laid over the tuned defaults. SurfaceFlinger
    // takes the tint and the highlight for its own glass too, see WindowManagerService.
    const val QS_BLUR = "liquid_glass_qs_blur"
    const val QS_TINT = "liquid_glass_tint"
    const val QS_FROST = "liquid_glass_qs_frost"
    const val QS_HIGHLIGHT = "liquid_glass_highlight"
    const val QS_DIM = "liquid_glass_qs_dim"
    const val LOCK_BLUR = "liquid_glass_lock_blur"
    private val QS_KEYS = listOf(QS_BLUR, QS_TINT, QS_FROST, QS_HIGHLIGHT, QS_DIM, LOCK_BLUR)

    private val BLUR_NAMES = setOf("tile_blur", "tile_blur_cos", "cos_blur", "cos_panel_blur")
    private val HIGHLIGHT_NAMES =
        setOf(
            "rim_tl", "rim_tl_mid", "rim_mid", "rim_br_mid", "rim_br",
            "glow_tl", "glow_tl_mid", "glow_mid", "glow_br_mid", "glow_br",
            "sheen", "view_rim", "view_glow",
        )

    private var userResolver: android.content.ContentResolver? = null
    @Volatile private var user: Map<String, Int> = emptyMap()

    private fun readUser(resolver: android.content.ContentResolver) {
        user =
            QS_KEYS.associateWith {
                Settings.Secure.getIntForUser(
                    resolver,
                    it,
                    if (it == QS_TINT) 0 else 100,
                    UserHandle.USER_CURRENT,
                )
            }
    }

    /** The strength of the blur behind the glass on the lock screen, 1 by default. */
    fun lockBlur(): Float = userScale(LOCK_BLUR)

    private fun userScale(key: String): Float = (user[key] ?: 100).coerceIn(0, 200) / 100f

    private fun scaleAlpha(color: Int, scale: Float): Int {
        val a = ((color ushr 24) * scale).toInt().coerceIn(0, 255)
        return (a shl 24) or (color and 0xFFFFFF)
    }

    /** Mixes [color] towards white for a positive tint and black for a negative one. */
    private fun tint(color: Int, amount: Float): Int {
        if (amount == 0f) return color
        val target = if (amount > 0f) 255 else 0
        val t = kotlin.math.abs(amount)
        fun mix(c: Int) = (c + (target - c) * t).toInt().coerceIn(0, 255)
        val a = color ushr 24
        val alpha = (a + (255 - a) * t * 0.35f).toInt().coerceIn(0, 255)
        return (alpha shl 24) or (mix((color shr 16) and 0xFF) shl 16) or
            (mix((color shr 8) and 0xFF) shl 8) or mix(color and 0xFF)
    }

    val tag: String
        get() = lastGen

    private val values = java.util.concurrent.ConcurrentHashMap<String, Float>()

    @JvmStatic
    fun f(name: String, default: Float): Float =
        values.getOrPut(name) { SystemProperties.get("debug.lg.$name").toFloatOrNull() ?: Float.NaN }
            .let { if (it.isNaN()) default else it } *
            when (name) {
                in BLUR_NAMES -> userScale(QS_BLUR)
                in HIGHLIGHT_NAMES -> userScale(QS_HIGHLIGHT)
                else -> 1f
            }

    @JvmStatic
    fun color(name: String, default: Int): Int {
        val tuned =
            SystemProperties.get("debug.lg.$name").removePrefix("0x").removePrefix("#")
                .toLongOrNull(16)?.toInt() ?: default
        return when (name) {
            "surface", "control" ->
                axTinted(
                    tint(scaleAlpha(tuned, userScale(QS_FROST)), (user[QS_TINT] ?: 0).coerceIn(-100, 100) / 100f)
                )
            "view_surface", "headsup_surface", "lockscreen_surface" -> axTinted(tuned)
            "dim", "scrim", "panel" -> scaleAlpha(tuned, userScale(QS_DIM))
            else -> tuned
        }
    }

    /** The blur edge highlight (Settings.Global ax_blur_rim_*), drawn instead of our rim. */
    @Volatile
    var axRim: AxBlurCustomization.Rim? = null
        private set

    /** The blur tint (Settings.Global ax_blur_tint_override_*), 0 when off. */
    @Volatile
    var axTint: Int = 0
        private set

    private var axListening = false

    private fun startAx(context: Context) {
        if (axListening) return
        axListening = true
        val ax = AxBlurCustomization.getInstance(context)
        ax.addListener {
            val state = ax.state
            axRim = state.rim
            axTint = state.resolveTint(context, 0)
            values.clear()
            generation.value++
        }
    }

    /** [color] with the blur tint laid over it. */
    @JvmStatic
    fun axTinted(color: Int): Int {
        val t = axTint
        val ta = (t ushr 24) / 255f
        if (ta <= 0f) return color
        val ca = (color ushr 24) / 255f
        val a = ta + ca * (1f - ta)
        if (a <= 0f) return color
        fun ch(shift: Int): Int {
            val tc = (t shr shift) and 0xFF
            val cc = (color shr shift) and 0xFF
            return ((tc * ta + cc * ca * (1f - ta)) / a).roundToInt().coerceIn(0, 255)
        }
        return ((a * 255f).roundToInt().coerceIn(0, 255) shl 24) or
            (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

val liquidGlassOn: Boolean
    @Composable
    @ReadOnlyComposable
    get() = LiquidGlass.enabled(LocalContext.current).value.also { LiquidGlassTune.generation.value }

val liquidGlassCos: Boolean
    @Composable
    @ReadOnlyComposable
    get() = liquidGlassOn && LiquidGlass.cosStyle(LocalContext.current).value

val LiquidGlassSurface: Color
    get() = Color(LiquidGlassTune.color("surface", 0x3AFFFFFF))

val LiquidGlassControl: Color
    get() = Color(LiquidGlassTune.color("control", 0x3DFFFFFF))

val LiquidGlassBlue = Color(0xFF0A84FF)
val LiquidGlassGreen = Color(0xFF30D158)
val LiquidGlassOrange = Color(0xFFFF9F0A)
val LiquidGlassIndigo = Color(0xFF5E5CE6)

fun liquidGlassActive(spec: String): Color =
    when (spec) {
        "airplane" -> LiquidGlassOrange
        "cell", "hotspot" -> LiquidGlassGreen
        "dnd" -> LiquidGlassIndigo
        else -> LiquidGlassBlue
    }

val LiquidGlassVolume = Color(0xFF32ADE6)
val LiquidGlassBrightness = Color(0xFFFFCC00)

@Composable
fun liquidGlassEnabled(): Boolean {
    val context = LocalContext.current
    LiquidGlassTune.generation.value
    return remember(context) { LiquidGlass.enabled(context) }.value
}

fun Modifier.liquidGlassRim(shape: Shape, strength: Float = 1f): Modifier =
    this then GlassRimElement(shape, strength)

// An element that compares by value, so recomposing the shade every frame keeps the node and its
// cached rim instead of rebuilding paths, gradients and glow keys for every glass element.
private data class GlassRimElement(val shape: Shape, val strength: Float) :
    ModifierNodeElement<GlassRimNode>() {
    override fun create() = GlassRimNode(shape, strength)

    override fun update(node: GlassRimNode) = node.update(shape, strength)

    override fun InspectorInfo.inspectableProperties() {
        name = "liquidGlassRim"
    }
}

private class GlassRimNode(private var shape: Shape, private var strength: Float) :
    Modifier.Node(), DrawModifierNode {
    private var rim: GlassRim? = null
    private var axPainter: AxBlurRimPainter? = null

    fun update(shape: Shape, strength: Float) {
        this.shape = shape
        this.strength = strength
        rim = null
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val generation = LiquidGlassTune.generation.value
        // Shapes such as the QS tile shape animate their radius without changing identity.
        val corner = shape.simpleCornerRadius(size, Density(density, fontScale), layoutDirection)
        val cached = rim
        val r =
            if (
                cached != null &&
                    cached.size == size &&
                    cached.density == density &&
                    cached.layoutDirection == layoutDirection &&
                    cached.generation == generation &&
                    cached.corner == corner
            ) {
                cached
            } else {
                GlassRim(shape, strength, size, Density(density, fontScale), layoutDirection, generation)
                    .also { rim = it }
            }
        drawContent()
        val ax = LiquidGlassTune.axRim
        if (ax != null && ax.enabled) {
            val painter = axPainter ?: AxBlurRimPainter().also { axPainter = it }
            drawIntoCanvas {
                painter.draw(
                    it.nativeCanvas,
                    ax,
                    density,
                    0f,
                    0f,
                    size.width,
                    size.height,
                    corner ?: 0f,
                    null,
                    if (corner == null) r.edge else null,
                    (255 * strength).roundToInt().coerceIn(0, 255),
                    null,
                )
            }
            return
        }
        r.draw(this)
    }
}

private class GlassRim(
    private val shape: Shape,
    private val strength: Float,
    val size: Size,
    densityScope: Density,
    val layoutDirection: LayoutDirection,
    val generation: Int,
) {
    val density = densityScope.density
    private val bounds = RectF(0f, 0f, size.width, size.height)
    private val glowRound = shape.simpleCornerRadius(size, densityScope, layoutDirection)
    val corner = glowRound
    val edge by lazy { shape.toPath(size, densityScope, layoutDirection).asAndroidPath() }
    // Rounded shapes of one size differ only by their radius; anything else hashes its outline.
    private val glowShape =
        if (glowRound != null) glowRound.toBits() xor 0x5EED else LiquidGlass.shapeHashOf(edge, bounds)
    private val sheenOn = LiquidGlassTune.f("sheen", 0.0f) > 0f
    private val sheen =
        if (sheenOn) {
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = LiquidGlassTune.f("sheen", 0.0f) * strength),
                LiquidGlassTune.f("sheen_end", 0.45f) to Color.Transparent,
                endY = size.height,
            )
        } else null
    private val dark = LiquidGlassTune.f("edge_dark", 0.35f)
    private val hair = with(densityScope) { LiquidGlassTune.f("edge_dark_width", 0.8f).dp.toPx() }
    private val outerSize = Size(size.width - hair, size.height - hair)
    // Simple rounded rects and circles stroke as round rects, which Skia draws analytically.
    // Stroking them as paths tessellates every rim each frame and fills path atlases.
    private val outerRound =
        if (dark > 0f) shape.simpleCornerRadius(outerSize, densityScope, layoutDirection) else null
    private val outer =
        if (dark > 0f && outerRound == null) {
            shape.toPath(outerSize, densityScope, layoutDirection).apply {
                translate(Offset(hair / 2f, hair / 2f))
            }
        } else null
    private val width = with(densityScope) { LiquidGlass.rimWidthDp.dp.toPx() }
    private val inset = if (dark > 0f) hair else 0f
    private val rimSize = Size(size.width - width - inset * 2, size.height - width - inset * 2)
    private val rimOffset = width / 2f + inset
    private val rimRound = shape.simpleCornerRadius(rimSize, densityScope, layoutDirection)
    private val rimPath =
        if (rimRound == null) {
            shape.toPath(rimSize, densityScope, layoutDirection)
                .apply { translate(Offset(rimOffset, rimOffset)) }
                .asAndroidPath()
        } else null
    private val rimPaint =
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = width
            shader = LiquidGlass.rimShader(0f, 0f, size.width, size.height, strength)
        }

    fun draw(scope: ContentDrawScope) =
        with(scope) {
            drawIntoCanvas {
                if (glowRound != null) {
                    // Nine-sliced from a mask per radius: a glow per size missed the cache on
                    // every frame of a resize and blurred the whole shape on the CPU each time.
                    LiquidGlass.drawRoundGlow(it.nativeCanvas, bounds, glowRound, density, strength)
                } else {
                    LiquidGlass.drawGlow(it.nativeCanvas, glowShape, { edge }, bounds, density, strength)
                }
            }
            if (sheen != null) drawPath(edge.asComposePath(), sheen)
            if (dark > 0f) {
                val outerColor = Color.Black.copy(alpha = dark * strength)
                if (outerRound != null) {
                    drawRoundRect(
                        outerColor,
                        topLeft = Offset(hair / 2f, hair / 2f),
                        size = outerSize,
                        cornerRadius = CornerRadius(outerRound),
                        style = Stroke(hair),
                    )
                } else if (outer != null) {
                    drawPath(outer, outerColor, style = Stroke(hair))
                }
            }
            drawIntoCanvas {
                if (rimRound != null) {
                    it.nativeCanvas.drawRoundRect(
                        rimOffset,
                        rimOffset,
                        rimOffset + rimSize.width,
                        rimOffset + rimSize.height,
                        rimRound,
                        rimRound,
                        rimPaint,
                    )
                } else if (rimPath != null) {
                    it.nativeCanvas.drawPath(rimPath, rimPaint)
                }
            }
        }
}

// The corner radius when every corner of this shape at that size has the same circular radius
private fun Shape.simpleCornerRadius(
    size: Size,
    density: Density,
    layoutDirection: LayoutDirection,
): Float? =
    when (val outline = createOutline(size, layoutDirection, density)) {
        is Outline.Rectangle -> 0f
        is Outline.Rounded ->
            outline.roundRect.let { r ->
                val c = r.topLeftCornerRadius
                if (c.x == c.y && r.topRightCornerRadius == c && r.bottomRightCornerRadius == c &&
                    r.bottomLeftCornerRadius == c) c.x else null
            }
        is Outline.Generic -> null
    }

private fun Shape.toPath(size: Size, density: Density, layoutDirection: LayoutDirection): Path =
    when (val outline = createOutline(size, layoutDirection, density)) {
        is Outline.Generic -> outline.path
        is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
        is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
    }

fun Modifier.liquidGlassPress(enabled: Boolean = true): Modifier =
    if (!enabled) this
    else
        composed {
            val press = remember { GlassPress() }
            this.pointerInput(Unit) { trackGlassPress(press) { true } }.glassPressEffect(press)
        }

class GlassPress {
    internal val lift = Animatable(0f)
    internal val lean = Animatable(Offset.Zero, Offset.VectorConverter)
    internal var bounds = androidx.compose.ui.geometry.Rect.Zero
}

val LockscreenClockPress = GlassPress()

fun Modifier.glassPressTracker(press: GlassPress): Modifier = composed {
    var origin by remember { mutableStateOf(Offset.Zero) }
    this.onGloballyPositioned { origin = it.positionInWindow() }
        .pointerInput(press) { trackGlassPress(press) { press.bounds.contains(it + origin) } }
}

fun Modifier.glassPressTarget(press: GlassPress): Modifier =
    onGloballyPositioned { press.bounds = it.boundsInWindow() }.glassPressEffect(press)

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.trackGlassPress(
    press: GlassPress,
    accept: (Offset) -> Boolean,
) {
    val lift = press.lift
    val lean = press.lean
    coroutineScope {
        awaitPointerEventScope {
            while (true) {
                val down =
                    awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull {
                        it.pressed && !it.previousPressed
                    } ?: continue
                if (!accept(down.position)) continue
                // As the platform delays press feedback in scrolling content: a swipe that pulls
                // the shade or scrolls must not lift and then wobble the tile it started on.
                var lifted = false
                val liftJob = launch {
                    delay(android.view.ViewConfiguration.getTapTimeout().toLong())
                    lifted = true
                    lift.animateTo(1f, PressSpring)
                }
                var dragged = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val d = change.position - down.position
                    val reach = 10.dp.toPx()
                    val dist = hypot(d.x, d.y)
                    // A drag scrolls or pulls the shade; let go of the press there.
                    if (dist > viewConfiguration.touchSlop) {
                        dragged = true
                        break
                    }
                    val pull =
                        if (dist == 0f) 0f
                        else reach * (1f - 1f / (1f + dist / (reach * 3f))) / dist
                    launch { lean.snapTo(Offset(d.x * pull, d.y * pull)) }
                }
                liftJob.cancel()
                if (dragged) {
                    launch { lift.animateTo(0f, DragReleaseSpring) }
                    launch { lean.animateTo(Offset.Zero, spring(dampingRatio = 1f)) }
                } else {
                    launch {
                        // A quick tap still gets its press before the release.
                        if (!lifted) lift.animateTo(1f, PressSpring)
                        lift.animateTo(0f, releaseSpring())
                    }
                    launch { lean.animateTo(Offset.Zero, releaseSpring()) }
                }
                while (dragged) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                }
            }
        }
    }
}

private fun Modifier.glassPressEffect(press: GlassPress): Modifier = graphicsLayer {
    val l = press.lift.value
    val off = press.lean.value
    val stretchX = abs(off.x) / 10.dp.toPx() * 0.035f
    val stretchY = abs(off.y) / 10.dp.toPx() * 0.035f
    scaleX = 1f + 0.06f * l + stretchX - stretchY * 0.5f
    scaleY = 1f + 0.06f * l + stretchY - stretchX * 0.5f
    translationX = off.x
    translationY = off.y
}

private val PressSpring = spring<Float>(dampingRatio = 0.62f, stiffness = 520f)
private val DragReleaseSpring = spring<Float>(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)
private fun <T> releaseSpring() = spring<T>(dampingRatio = 0.38f, stiffness = Spring.StiffnessMediumLow)

@Composable
fun Modifier.glassPress(): Modifier = liquidGlassPress(liquidGlassEnabled())

@Composable
fun Modifier.glassRim(
    shape: Shape,
    strength: Float = 1f,
    clipSideways: Boolean = false,
): Modifier {
    // Read both every time, a composable call behind a condition moves the slots of the rest.
    val enabled = liquidGlassEnabled()
    val cosStyle = liquidGlassCosStyle()
    return when {
        !enabled -> this
        cosStyle -> glassBlurRegion(shape, clipSideways = clipSideways)
        else -> glassBlurRegion(shape, clipSideways = clipSideways).liquidGlassRim(shape, strength)
    }
}

@Composable
fun liquidGlassCosStyle(): Boolean {
    val context = LocalContext.current
    return remember(context) { LiquidGlass.cosStyle(context) }.value
}

val LocalGlassBlurAllowed = compositionLocalOf<() -> Boolean> { { true } }

val LocalGlassBlurAlpha = compositionLocalOf<() -> Float> { { 1f } }

val LocalGlassClipBottom = compositionLocalOf<() -> Float> { { Float.POSITIVE_INFINITY } }

/**
 * Whether the glass stops at the top of the layouts around it. Off for content a transition
 * places above its parent, such as QQS sliding in with the shade: it still draws there, and
 * the clipped bounds took the glass off its top row.
 */
val LocalGlassClipTop = compositionLocalOf { true }

/** The part of the window the glass may blur, or null for no limit. */
val LocalGlassClipWindow =
    compositionLocalOf<() -> androidx.compose.ui.geometry.Rect?> { { null } }

@Composable
fun Modifier.glassBlurRegion(shape: Shape, material: Int = 0, clipSideways: Boolean = false): Modifier {
    val view = LocalView.current
    val drawable = remember(view) { arrayOfNulls<BackgroundBlurDrawable>(1) }
    LiquidGlassTune.generation.value
    val cosShade = rememberCosFeature(CosFeature.Shade)
    // The glass follows the user's blur strength like the shade behind it, so a tile and the
    // panel around it show the same blurred backdrop instead of sharper shapes moving in the tile.
    val shadeRadius = com.android.systemui.statusbar.BlurUtils.shadeBlurRadius ?: 90.0f
    val panelBlur = LiquidGlassTune.f("cos_panel_blur", 62.0f)
    val glassRadius =
        if (material >= 5) panelBlur.toInt()
        else if (material != 0) LiquidGlassTune.f("cos_blur", 62.0f).toInt()
        // Over the COS shade glass, tiles at the panel's radius reuse its blur pass in
        // SurfaceFlinger instead of blurring the screen a second time.
        else if (cosShade) LiquidGlassTune.f("tile_blur_cos", panelBlur).toInt()
        else LiquidGlassTune.f("tile_blur", shadeRadius).toInt()
    // The blur slider at 0 keeps a region, so the tile shows what is behind the shade clearly
    // instead of the shade's own blur.
    val tileRadius = glassRadius.coerceAtLeast(1)
    val allowed = LocalGlassBlurAllowed.current
    // The shade blur toggle: off, the shade glass falls back to solid panels.
    val shadeBlur = com.android.systemui.shade.rememberShadeBlur()
    val radius = if (shadeBlur) tileRadius else 0
    SideEffect { if (radius <= 0) drawable[0]?.setVisible(false, false) }
    DisposableEffect(view) { onDispose { drawable[0]?.setVisible(false, false) } }
    if (radius <= 0) return this
    val visible = remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val fade = LocalGlassBlurAlpha.current
    val clipBottom = LocalGlassClipBottom.current
    val clipTop = LocalGlassClipTop.current
    val clipWindow = LocalGlassClipWindow.current
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // The COS lockscreen draws its art in this window, over anything the compositor blurs behind
    // it, so glass in front of that art is drawn here instead.
    val overArt = GlassBackdrop.drawing.value
    val rimRect = remember { RectF() }
    val rimRadii = remember { FloatArray(8) }
    val overArtPath = remember { Path() }
    LaunchedEffect(fade, allowed) {
        androidx.compose.runtime.snapshotFlow {
                if (allowed()) (fade() * ShadeLaunchFade.alpha).coerceIn(0f, 1f) else 0f
            }
            .collect { alpha ->
                val blur = drawable[0] ?: return@collect
                if (alpha < 0.01f) blur.setVisible(false, false)
                else blur.setAlpha((alpha * 255).toInt())
            }
    }
    fun visibleBounds(): androidx.compose.ui.geometry.Rect {
        val coordinates = placed[0]
        if (coordinates == null || !coordinates.isAttached) {
            return androidx.compose.ui.geometry.Rect.Zero
        }
        val clipped = coordinates.boundsInWindow()
        if (clipped.isEmpty) return androidx.compose.ui.geometry.Rect.Zero
        val size = coordinates.size.toSize()
        val origin = coordinates.positionInWindow()
        // The far corner goes through the same transform, so a pressed (scaled) tile keeps
        // its glass under its whole outline instead of only its unscaled size.
        val far =
            coordinates.localToWindow(
                Offset(size.width, size.height)
            )
        if (far.x <= origin.x || far.y <= origin.y) {
            return androidx.compose.ui.geometry.Rect.Zero
        }
        val windowHeight = view.rootView.height.toFloat()
        // Only the vertical clip matters (a tile scrolled out of the panel must not blur
        // outside it). Sideways, the bounds of the layouts around a tile do not clip what it
        // draws: rows bowing past them in the Lunaris panel switch keep their whole glass
        // instead of a cut-off pill. A carousel card clipped to a thumbnail asks for its
        // sideways clip too, or its blur covers the full card width past the carousel.
        val left = if (clipSideways) clipped.left else origin.x
        val top =
            if (!clipTop || clipped.top <= 0.5f) minOf(clipped.top, origin.y) else clipped.top
        val right = if (clipSideways) clipped.right else far.x
        val bottom =
            if (clipped.bottom >= windowHeight - 0.5f) {
                maxOf(clipped.bottom, far.y)
            } else {
                clipped.bottom
            }
        val topLeft = coordinates.windowToLocal(Offset(left, top))
        val bottomRight = coordinates.windowToLocal(Offset(right, minOf(bottom, clipBottom())))
        var shown =
            androidx.compose.ui.geometry.Rect(topLeft, bottomRight)
                .intersect(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
        clipWindow()?.let { window ->
            shown =
                shown.intersect(
                    androidx.compose.ui.geometry.Rect(
                        coordinates.windowToLocal(window.topLeft),
                        coordinates.windowToLocal(window.bottomRight),
                    )
                )
        }
        if (shown.isEmpty) return androidx.compose.ui.geometry.Rect.Zero
        // Snap in physical pixels, including when an ancestor scales the tile.
        val pixel = coordinates.windowToLocal(origin + Offset(1f, 1f))
        return shown.copy(
            left = if (shown.left <= pixel.x) 0f else shown.left,
            top = if (shown.top <= pixel.y) 0f else shown.top,
            right = if (size.width - shown.right <= pixel.x) size.width else shown.right,
            bottom = if (size.height - shown.bottom <= pixel.y) size.height else shown.bottom,
        )
    }
    val currentBounds by rememberUpdatedState(::visibleBounds)
    DisposableEffect(view) {
        val observer = view.viewTreeObserver
        val listener = ViewTreeObserver.OnPreDrawListener {
            val next = currentBounds()
            if (visible.value != next) {
                // Apply before recording this frame, even if Compose would replay a cached layer.
                Snapshot.withMutableSnapshot { visible.value = next }
            }
            true
        }
        observer.addOnPreDrawListener(listener)
        onDispose {
            if (observer.isAlive) observer.removeOnPreDrawListener(listener)
            else view.viewTreeObserver.removeOnPreDrawListener(listener)
        }
    }
    return onGloballyPositioned { coordinates ->
            placed[0] = coordinates
            visible.value = currentBounds()
        }
        .drawWithCache {
            // The outline depends on geometry, density and layout direction, not shade alpha.
            val corner =
                when (val outline = shape.createOutline(size, layoutDirection, this)) {
                    is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
                    else -> 0f
                }
            onDrawBehind {
                // Observe pre-draw invalidation and read animated clip limits in the draw phase.
                visible.value
                var shown = currentBounds()
                // Window blur ignores view alpha: it follows the launch fade by hand.
                val alpha = (fade() * ShadeLaunchFade.alpha).coerceIn(0f, 1f)
                if (!allowed() || alpha < 0.01f || shown.width < 1f || shown.height < 1f) {
                    drawable[0]?.setVisible(false, false)
                    return@onDrawBehind
                }
                shown = clippedCorners(corner, shown, size, rimRadii)
                if (overArt) {
                    drawable[0]?.setVisible(false, false)
                    overArtPath.reset()
                    overArtPath.addRoundRect(
                        androidx.compose.ui.geometry.RoundRect(
                            shown,
                            CornerRadius(rimRadii[0], rimRadii[1]),
                            CornerRadius(rimRadii[2], rimRadii[3]),
                            CornerRadius(rimRadii[4], rimRadii[5]),
                            CornerRadius(rimRadii[6], rimRadii[7]),
                        )
                    )
                    drawPath(overArtPath, Color.White.copy(alpha = OVER_ART_FILL * alpha))
                    rimRect.set(shown.left, shown.top, shown.right, shown.bottom)
                    drawIntoCanvas {
                        val canvas = it.nativeCanvas
                        val save = canvas.saveLayerAlpha(rimRect, (alpha * 255).toInt())
                        LiquidGlass.drawRim(canvas, rimRect, rimRadii, density)
                        canvas.restoreToCount(save)
                    }
                    return@onDrawBehind
                }
                val root = view.viewRootImpl ?: return@onDrawBehind
                val blur =
                    drawable[0]
                        ?: root.createBackgroundBlurDrawable().also {
                            it.setXfermode(null)
                            drawable[0] = it
                        }
                blur.setVisible(true, false)
                blur.setMaterial(material)
                blur.setColor(0)
                blur.setBlurRadius(radius)
                blur.setCornerRadius(
                    rimRadii[0],
                    rimRadii[1],
                    rimRadii[2],
                    rimRadii[3],
                    rimRadii[6],
                    rimRadii[7],
                    rimRadii[4],
                    rimRadii[5],
                )
                blur.setAlpha((alpha * 255).toInt())
                blur.setBounds(
                    shown.left.toInt(),
                    shown.top.toInt(),
                    shown.right.toInt(),
                    shown.bottom.toInt(),
                )
                drawIntoCanvas { blur.draw(it.nativeCanvas) }
            }
        }
}

private const val OVER_ART_FILL = 0.12f

/**
 * Fits the glass of a [size] rounded rect with [corner] radius to [shown] and writes its corner
 * radii into [out], clockwise from the top left.
 */
private fun clippedCorners(
    corner: Float,
    shown: androidx.compose.ui.geometry.Rect,
    size: Size,
    out: FloatArray,
): androidx.compose.ui.geometry.Rect {
    val r = minOf(corner, size.width / 2f, size.height / 2f)
    if (r <= 0f) {
        out.fill(0f)
        return shown
    }
    if (shown.left > 0.5f || shown.right < size.width - 0.5f) {
        // Cut sideways (a carousel card): keep what is left of each corner's curve.
        val left = (r - shown.left).coerceAtLeast(0f)
        val top = (r - shown.top).coerceAtLeast(0f)
        val right = (r - (size.width - shown.right)).coerceAtLeast(0f)
        val bottom = (r - (size.height - shown.bottom)).coerceAtLeast(0f)
        val sx = if (left + right > shown.width) shown.width / (left + right) else 1f
        val sy = if (top + bottom > shown.height) shown.height / (top + bottom) else 1f
        out[0] = left * sx
        out[1] = top * sy
        out[2] = right * sx
        out[3] = top * sy
        out[4] = right * sx
        out[5] = bottom * sy
        out[6] = left * sx
        out[7] = bottom * sy
        return shown
    }
    if (shown.top <= size.height - r && shown.bottom >= r) {
        // Cut above or below: keep each corner centred where the outline's corner is, only
        // shorter. That stays inside the outline; fitting the cut-off curve bulged past the rim
        // and read as square corners.
        val top = (r - shown.top).coerceIn(0f, r)
        val bottom = (r - (size.height - shown.bottom)).coerceIn(0f, r)
        val topX = if (top > 0f) r else 0f
        val bottomX = if (bottom > 0f) r else 0f
        out[0] = topX
        out[1] = top
        out[2] = topX
        out[3] = top
        out[4] = bottomX
        out[5] = bottom
        out[6] = bottomX
        out[7] = bottom
        return shown.copy(left = 0f, right = size.width)
    }
    // How far the outline is in from each side at height y.
    fun inset(y: Float): Float {
        val d =
            when {
                y < r -> r - y
                y > size.height - r -> y - (size.height - r)
                else -> 0f
            }.coerceIn(0f, r)
        return r - kotlin.math.sqrt(r * r - d * d)
    }
    val inTop = inset(shown.top)
    val inBottom = inset(shown.bottom)
    // The narrowest the outline gets inside [shown]: none if it reaches the straight sides.
    val base =
        if (shown.top <= size.height - r && shown.bottom >= r) 0f else minOf(inTop, inBottom)
    // Where the outline comes back out to the rect's sides, below the top and above the bottom.
    val reach = kotlin.math.sqrt((r * r - (r - base) * (r - base)).coerceAtLeast(0f))
    val yTop = if (inTop <= base) shown.top else (r - reach).coerceIn(shown.top, shown.bottom)
    val yBottom =
        if (inBottom <= base) shown.bottom
        else (size.height - r + reach).coerceIn(shown.top, shown.bottom)
    val rect = shown.copy(left = base, right = size.width - base)
    var topX = inTop - base
    var topY = yTop - shown.top
    var bottomX = inBottom - base
    var bottomY = shown.bottom - yBottom
    val sx = if (2f * maxOf(topX, bottomX) > rect.width) rect.width / (2f * maxOf(topX, bottomX)) else 1f
    val sy = if (topY + bottomY > rect.height) rect.height / (topY + bottomY) else 1f
    topX *= sx
    bottomX *= sx
    topY *= sy
    bottomY *= sy
    out[0] = topX
    out[1] = topY
    out[2] = topX
    out[3] = topY
    out[4] = bottomX
    out[5] = bottomY
    out[6] = bottomX
    out[7] = bottomY
    return rect
}

object LiquidGlassGlyphs {
    private val bySpec =
        mapOf(
            "wifi" to R.drawable.lg_glyph_wifi,
            "internet" to R.drawable.lg_glyph_wifi,
            "cell" to R.drawable.lg_glyph_antenna_radiowaves_left_right,
            "cast" to R.drawable.lg_glyph_rectangle_on_rectangle,
            "dnd" to R.drawable.lg_glyph_moon_fill,
            "wallet" to R.drawable.lg_glyph_creditcard_fill,
            "airplane" to R.drawable.lg_glyph_airplane,
            "rotation" to R.drawable.lg_glyph_lock_rotation,
            "battery" to R.drawable.lg_glyph_battery_25,
            "alarm" to R.drawable.lg_glyph_alarm_fill,
            "controls" to R.drawable.lg_glyph_house_fill,
            "screenrecord" to R.drawable.lg_glyph_smallcircle_fill_circle,
            "hotspot" to R.drawable.lg_glyph_personalhotspot,
            "location" to R.drawable.lg_glyph_location_fill,
            "mictoggle" to R.drawable.lg_glyph_mic_fill,
            "cameratoggle" to R.drawable.lg_glyph_camera_fill,
            "qr_code_scanner" to R.drawable.lg_glyph_qrcode_viewfinder,
            "dark" to R.drawable.lg_glyph_circle_lefthalf_fill,
        )

    @JvmStatic fun forSpec(spec: String): Int? = bySpec[spec]

    fun swap(spec: String, icon: Icon): Icon =
        forSpec(spec)?.let { Icon.Resource(it, icon.contentDescription) } ?: icon
}
