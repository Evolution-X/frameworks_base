/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.plasma

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import com.android.systemui.res.R
import com.android.systemui.volume.Events
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Edge-flowing plasma volume bar: the screen edge pours inward like thick black liquid holding a
 * glass tube that fills and sloshes with the volume level. Pulling or tapping expands all streams
 * and the ringer mode selector.
 */
@SuppressLint("ViewConstructor")
internal class PlasmaVolumeView(
    context: Context,
    private val listener: Listener,
) : FrameLayout(context) {
    enum class Side { RIGHT, LEFT }

    interface Listener {
        fun onLevel(what: PlasmaLoudness, level: Int)
        fun onRinger(mode: Int)
        fun onAppVolumeClicked() {}
        fun onTouch() {}
        fun onSpace(touchable: Region)
        fun onDismissRequested(reason: Int) {}
        fun onIdle() {}
        fun patience(millis: Int): Int = millis
    }

    private val finger = PlasmaFinger()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val words = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = LinearGradient(0f, 0f, 0f, 1f, LIGHT_COLORS, LIGHT_AT, Shader.TileMode.CLAMP)
    private val lightMatrix = Matrix()
    private val contour = PlasmaContour()
    private val tubes = ArrayList<PlasmaTubeView>()
    private val ringer: PlasmaSegmentsView
    private val appVolumeButton: ImageButton
    private var showAppVolume = false

    private var mix: PlasmaLoudness.Mix? = null
    private var right = true
    private var told = -1
    private var toldStream = -1
    var isOut = false
        private set
    var isOpen = false
        private set
    var isTouching = false
        private set
    private var pressed = false
    private var dragging = false
    private var pulling = false
    private var bellyAt = 0f
    private var title = ""
    private var lengthPx = 0
    private val motion = PlasmaMotion.NATURAL
    private val pace = motion.pace
    private var fast = false
    private var typeface: Typeface

    private val out = PlasmaGlide.fraction(::changed)
    private val tall = PlasmaGlide.fraction(::changed)
    private val open = PlasmaGlide(::changed, 1f / 1000f)
    private val belly = PlasmaGlide(::changed, 1f)
    private val sway = PlasmaGlide(::changed, 1f)
    private val stretch = PlasmaGlide(::changed, 1f)
    private val all = arrayOf(out, tall, open, belly, sway, stretch)

    private val leaveRunnable = Runnable(::leave)
    private val lengthenRunnable = Runnable {
        tall.bounceTo(1f, STRETCH_MS * pace, motion.damping(STRETCH_BOUNCE))
    }
    private val sinkRunnable = Runnable {
        out.springTo(0f, GO_MS * pace)
    }

    init {
        visibility = GONE
        clipChildren = false
        isMotionEventSplittingEnabled = false
        typeface = resolveTypeface()
        ringer = PlasmaSegmentsView(
            context,
            listOf(
                context.getString(R.string.volume_ringer_status_silent),
                context.getString(R.string.volume_ringer_status_vibrate),
                context.getString(R.string.volume_ringer_status_normal),
            ),
        ) { mode ->
            stay()
            listener.onRinger(mode)
        }.apply {
            visibility = INVISIBLE
            setLook(typeface, Color.WHITE, 1f)
        }
        addView(ringer)
        appVolumeButton = ImageButton(context).apply {
            setImageResource(R.drawable.ic_app_volume)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val pad = dp(6)
            setPadding(pad, pad, pad, pad)
            isSoundEffectsEnabled = false
            contentDescription = context.getString(R.string.accessibility_volume_settings)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(withAlpha(Color.WHITE, 0.16f))
            }
            visibility = INVISIBLE
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                hide()
                listener.onAppVolumeClicked()
            }
        }
        addView(appVolumeButton)
        applyMetrics()
    }

    private fun resolveTypeface(): Typeface {
        val id = resources.getIdentifier("config_bodyFontFamily", "string", "android")
        val family = if (id == 0) "" else resources.getString(id)
        val base = if (family.isEmpty()) "sans-serif" else family
        return Typeface.create(Typeface.create(base, Typeface.NORMAL), 600, false)
    }

    private fun applyMetrics() {
        lengthPx = dp(LENGTH_DP)
        typeface = resolveTypeface()
        words.typeface = typeface
        words.color = Color.WHITE
        ringer.setLook(typeface, Color.WHITE, 1f)
        tubes.forEach(::dress)
        requestLayout()
        invalidate()
    }

    fun setAppVolumeVisible(visible: Boolean) {
        if (showAppVolume == visible) return
        showAppVolume = visible
        place()
    }

    fun setSide(side: Side) {
        val nextRight = side == Side.RIGHT
        if (right == nextRight) return
        right = nextRight
        requestLayout()
    }

    private fun dress(tube: PlasmaTubeView) {
        tube.setLook(typeface, Color.WHITE, motion, pace)
    }

    fun update(next: PlasmaLoudness.Mix) {
        val order = ArrayList<PlasmaLoudness>(next.all.size + 1)
        order.add(next.main)
        for (one in next.all) {
            if (one.stream != next.main.stream) order.add(one)
        }
        if (isOpen && mix != null && order.size == tubes.size) {
            order.sortBy { placeOf(it.stream) }
        }
        var same = order.size == tubes.size
        var i = 0
        while (same && i < order.size) {
            same = order[i].stream == tubes[i].what?.stream
            i++
        }
        if (!same) rebuild(order)
        for (index in order.indices) {
            tubes[index].set(order[index], same && isOut)
        }
        if (title.isEmpty() || !isOpen) title = next.main.name
        mix = next
        ringer.select(next.ringer)
        if (isOut) invalidate()
    }

    private fun placeOf(stream: Int): Int {
        for (i in tubes.indices) {
            if (tubes[i].what?.stream == stream) return i
        }
        return tubes.size
    }

    private fun rebuild(order: List<PlasmaLoudness>) {
        tubes.forEach(::removeView)
        tubes.clear()
        for (i in order.indices) {
            val tube = PlasmaTubeView(context, ::changed) { what, level ->
                title = what.name
                stay()
                listener.onLevel(what, level)
            }
            dress(tube)
            tubes.add(tube)
            addView(tube, 0)
        }
        place()
    }

    fun show(next: PlasmaLoudness.Mix) {
        val main = next.main
        val other = toldStream != main.stream
        val stuck = !other && told == main.level && main.isAtEnd()
        val up = other || (main.level >= told && !(stuck && main.level <= main.least))
        told = main.level
        toldStream = main.stream
        val first = !isOut
        isOut = true
        visibility = VISIBLE
        update(next)
        if (first) {
            removeCallbacks(sinkRunnable)
            bellyAt = middle()
            out.bounceTo(1f, COME_MS * pace, motion.damping(COME_BOUNCE))
            belly.kick(BELLY * density(), WOBBLE_MS * pace, motion.damping(WOBBLE))
            postDelayed(lengthenRunnable, (LATER_MS * pace).toLong())
        } else if (stuck) {
            stretch.kick((if (up) 1 else -1) * BUMP * density(), WOBBLE_MS * pace, motion.damping(WOBBLE))
        } else {
            sway.kick((if (up) -1 else 1) * NUDGE * density(), WOBBLE_MS * pace, motion.damping(WOBBLE))
        }
        claim()
        stay()
    }

    fun hide() {
        if (!isOut) return
        isOut = false
        isOpen = false
        isTouching = false
        letGo()
        removeCallbacks(leaveRunnable)
        removeCallbacks(lengthenRunnable)
        open.easeTo(0f, CLOSE_MS * pace, CLOSING)
        tall.springTo(0f, GO_MS * pace)
        postDelayed(sinkRunnable, (LATER_MS * pace).toLong())
        claim()
        changed()
    }

    fun vanish() {
        hide()
        removeCallbacks(sinkRunnable)
        for (glide in all) glide.set(0f)
        changed()
    }

    private fun unfold(speed: Float) {
        val current = mix ?: return
        isOpen = true
        title = current.main.name
        open.throwTo(1f, speed, OPEN_MS * pace, motion.damping(OPEN_BOUNCE))
        if (belly.value == 0f) {
            bellyAt = middle()
            belly.kick(BELLY * density(), WOBBLE_MS * pace, motion.damping(WOBBLE))
        }
        claim()
        stay()
    }

    private fun stay() {
        removeCallbacks(leaveRunnable)
        postDelayed(
            leaveRunnable,
            listener.patience(if (isOpen) LONG_MS else SHORT_MS).toLong(),
        )
    }

    private fun leave() {
        if (isTouching) {
            postDelayed(leaveRunnable, BUSY_MS.toLong())
        } else {
            hide()
            listener.onDismissRequested(Events.DISMISS_REASON_TIMEOUT)
        }
    }

    private fun middle(): Float = dp(above()) + lengthPx / 2f

    private fun narrow(): Float = dp(2 * GAP_DP + PlasmaTubeView.WIDTH_DP).toFloat()

    private fun wide(): Float {
        val count = max(1, tubes.size)
        return dp(GAP_DP + count * (PlasmaTubeView.WIDTH_DP + BETWEEN_DP) - BETWEEN_DP + MARGIN_DP)
            .toFloat()
    }

    private fun edgeX(depth: Float): Float =
        if (right) dp(WIDTH_DP) - depth else depth

    private fun claim() {
        val region = Region()
        var kept: List<Rect> = emptyList()
        if (isOut) {
            val top = dp(above()).toFloat()
            val space = if (isOpen) {
                between(wide(), top - dp(HEAD_DP), top + lengthPx + dp(FOOT_DP))
            } else {
                between(
                    narrow() + dp(REACH_DP),
                    top - dp(PAD_DP + REACH_DP),
                    top + lengthPx + dp(PAD_DP + REACH_DP),
                )
            }
            region.set(space)
            val half = min(lengthPx + 2 * dp(PAD_DP), dp(KEPT_DP)) / 2
            val mid = middle().roundToInt()
            kept = listOf(Rect(space.left, mid - half, space.right, mid + half))
        }
        systemGestureExclusionRects = kept
        listener.onSpace(region)
    }

    private fun between(depth: Float, top: Float, bottom: Float): Rect =
        Rect(
            min(edgeX(0f), edgeX(depth)).roundToInt(),
            top.roundToInt(),
            max(edgeX(0f), edgeX(depth)).roundToInt(),
            bottom.roundToInt(),
        )

    fun isIdle(): Boolean = !isOut && out.value <= 0f && !out.isMoving && out.target == 0f

    private fun changed() {
        place()
        var moving = false
        for (glide in all) moving = moving || glide.isMoving
        for (tube in tubes) moving = moving || tube.isMoving()
        hurry(moving)
        invalidate()
        if (isIdle()) {
            visibility = GONE
            listener.onIdle()
        }
    }

    private fun hurry(active: Boolean) {
        if (fast == active || Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        fast = active
        requestedFrameRate = if (active) {
            REQUESTED_FRAME_RATE_CATEGORY_HIGH
        } else {
            REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
        }
    }

    private fun place() {
        val opened = open.value
        val inwards = if (right) -1 else 1
        val down = sway.value - stretch.value / 2f
        val inside = ((min(out.value, tall.value) - 0.45f) / 0.35f).coerceIn(0f, 1f)
        for (i in tubes.indices) {
            val tube = tubes[i]
            val behind = i * dp(PlasmaTubeView.WIDTH_DP + BETWEEN_DP) * (min(1.1f, opened) - 1f)
            tube.translationX = inwards * (narrow() * (out.value - 1f) + behind)
            tube.translationY = down
            tube.setGrown(min(1f, tall.value))
            tube.setLit(inside)
            tube.setSeen(if (i == 0) 1f else ((opened - 0.55f) / 0.35f).coerceIn(0f, 1f))
            tube.visibility = if (i == 0 || opened > 0.02f) VISIBLE else INVISIBLE
        }
        val shown = ((opened - 0.65f) / 0.3f).coerceIn(0f, 1f)
        ringer.alpha = shown
        ringer.pivotX = if (right) ringer.width.toFloat() else 0f
        ringer.scaleX = opened.coerceIn(0.5f, 1.05f)
        ringer.translationY = down - (1f - shown) * dp(10)
        ringer.visibility = if (shown > 0f) VISIBLE else INVISIBLE

        val appVolAlpha = if (showAppVolume) shown else 0f
        appVolumeButton.alpha = appVolAlpha
        appVolumeButton.translationY = down - (1f - shown) * dp(6)
        appVolumeButton.isEnabled = showAppVolume && shown > 0.5f
        appVolumeButton.visibility = if (appVolAlpha > 0f) VISIBLE else INVISIBLE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val narrowSpec = MeasureSpec.makeMeasureSpec(dp(PlasmaTubeView.WIDTH_DP), MeasureSpec.EXACTLY)
        val tallSpec = MeasureSpec.makeMeasureSpec(lengthPx, MeasureSpec.EXACTLY)
        for (tube in tubes) tube.measure(narrowSpec, tallSpec)
        ringer.measure(
            MeasureSpec.makeMeasureSpec(wide().roundToInt() - dp(GAP_DP + MARGIN_DP), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(dp(RINGER_DP), MeasureSpec.EXACTLY),
        )
        val btnSpec = MeasureSpec.makeMeasureSpec(dp(APP_VOLUME_DP), MeasureSpec.EXACTLY)
        appVolumeButton.measure(btnSpec, btnSpec)
        setMeasuredDimension(dp(WIDTH_DP), heightPx(context))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val from = dp(above())
        for (i in tubes.indices) {
            put(tubes[i], dp(GAP_DP + i * (PlasmaTubeView.WIDTH_DP + BETWEEN_DP)), from)
        }
        put(ringer, dp(GAP_DP), from + lengthPx + dp(FOOT_DP - MARGIN_DP - RINGER_DP))
        // Align with the right end of the ringer pill so it never overlaps the left-aligned title.
        val btnW = appVolumeButton.measuredWidth
        val btnLeft = ringer.right - btnW
        val btnTop = dp(above() - MARGIN_DP - 5) - appVolumeButton.measuredHeight / 2
        appVolumeButton.layout(btnLeft, btnTop, btnLeft + btnW, btnTop + appVolumeButton.measuredHeight)
        place()
        claim()
        invalidate()
    }

    private fun put(view: View, depth: Int, top: Int) {
        val w = view.measuredWidth
        val l = if (right) dp(WIDTH_DP) - depth - w else depth
        view.layout(l, top, l + w, top + view.measuredHeight)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        vanish()
        applyMetrics()
    }

    private fun outline() {
        val opened = open.value
        var depth = max(0f, narrow() * out.value + (wide() - narrow()) * opened)
        val half = lerp(dp(GAP_DP).toFloat(), lengthPx / 2f + dp(PAD_DP), max(0f, tall.value))
        val more = opened.coerceIn(0f, 1f) + max(0f, opened - 1f) * 0.3f
        val mid = middle() + sway.value
        val top = mid - half - more * dp(HEAD_DP - PAD_DP) - max(0f, stretch.value)
        val bottom = mid + half + more * dp(FOOT_DP - PAD_DP) + max(0f, -stretch.value)

        val side = ((bottom - top - narrow()) / dp(SIDE_DP)).coerceIn(0f, 1f)
        depth = max(0f, depth + (1f - side) * belly.value)
        val bulge = max(-0.4f * depth, side * belly.value)

        val corner = lerp(
            0.62f * narrow(),
            max(dp(LEAST_CORNER_DP), dp(CORNER_DP)).toFloat(),
            opened.coerceIn(0f, 1f),
        )
        contour.depth = depth
        contour.from = top
        contour.to = bottom
        contour.corner = corner
        contour.flare = dp(FLARE_DP).toFloat()
        contour.slope = SLOPE * (1f - (opened / 0.6f).coerceIn(0f, 1f)).pow(2)
        contour.bulge = bulge
        contour.bulgeAt = bellyAt
        contour.beyond = dp(BEYOND_DP).toFloat()
        contour.pour(if (right) PlasmaContour.Edge.RIGHT else PlasmaContour.Edge.LEFT, edgeX(0f))
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (mix == null || isIdle()) return
        outline()
        if (contour.body.width() < 1f) return
        val strength = out.value.coerceIn(0f, 1f)
        // Soft drop shadow around the opaque black plasma liquid.
        if (strength > 0f) {
            val shadePx = SHADE_DP * density()
            shade.setShadowLayer(shadePx, 0f, 0.3f * shadePx, withAlpha(Color.BLACK, SHADOW * strength))
            canvas.drawPath(contour.path, shade)
        }
        paint.color = Color.BLACK
        canvas.drawPath(contour.path, paint)
        val save = canvas.save()
        canvas.clipPath(contour.path)
        super.dispatchDraw(canvas)
        val shown = ((open.value - 0.65f) / 0.3f).coerceIn(0f, 1f)
        if (shown > 0f && tubes.isNotEmpty()) {
            words.alpha = (255f * shown).roundToInt()
            val maxSize = 1.3f * 15f * density()
            words.textSize = min(
                maxSize,
                TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics),
            )
            val leftEdge = tubes[if (right) tubes.size - 1 else 0].x
            canvas.drawText(title, leftEdge + dp(2), dp(above() - MARGIN_DP) + sway.value, words)
        }
        canvas.restoreToCount(save)
        // Subtle lit edge clipped to the inside of the contour.
        if (strength > 0f) {
            light.strokeWidth = 2f * density()
            lightMatrix.setScale(1f, max(1f, contour.body.height()))
            lightMatrix.postTranslate(0f, contour.body.top)
            glow.setLocalMatrix(lightMatrix)
            light.shader = glow
            light.alpha = (255f * strength).roundToInt()
            val edgeSave = canvas.save()
            canvas.clipPath(contour.path)
            canvas.drawPath(contour.path, light)
            canvas.restoreToCount(edgeSave)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> isTouching = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> isTouching = false
        }
        if (event.actionMasked != MotionEvent.ACTION_OUTSIDE && isOut) {
            listener.onTouch()
            stay()
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (!isOpen) return true
        finger.track(event)
        return event.actionMasked == MotionEvent.ACTION_MOVE && inwards() < -slop() && isAcross()
    }

    private fun inwards(): Float = if (right) -finger.right() else finger.right()

    private fun isAcross(): Boolean = abs(finger.right()) > abs(finger.down())

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_OUTSIDE) {
            if (isOpen) {
                hide()
                listener.onDismissRequested(Events.DISMISS_REASON_TOUCH_OUTSIDE)
            }
            return false
        }
        finger.track(event)
        if (!finger.isDown) return false
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                pressed = isOut && !isOpen
                if (pressed) reach(event.y)
            }
            MotionEvent.ACTION_MOVE -> move(event.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> end(action == MotionEvent.ACTION_UP)
        }
        return true
    }

    private fun reach(y: Float) {
        bellyAt = y
        belly.springTo(dp(TOUCHED_DP).toFloat(), CLOSE_MS * pace)
    }

    private fun move(y: Float) {
        if (dragging && tubes.isNotEmpty()) {
            bellyAt = y
            tubes[0].drag(finger.down())
            invalidate()
        } else if (pulling) {
            pull(y)
        } else if (hypot(finger.right().toDouble(), finger.down().toDouble()) <= slop()) {
            return
        } else if (isAcross() && inwards() < 0f) {
            hide()
            listener.onDismissRequested(Events.DISMISS_REASON_VOLUME_CONTROLLER)
        } else if (pressed) {
            pulling = isAcross()
            dragging = !pulling
            if (dragging && tubes.isNotEmpty()) tubes[0].take()
            finger.restart()
        }
    }

    private fun pull(y: Float) {
        val pulled = max(0f, inwards())
        bellyAt = y
        belly.set(min(dp(MOST_BELLY_DP).toFloat(), dp(TOUCHED_DP) + FOLLOWS * pulled))
        open.set(min(1f, pulled / (wide() - narrow())))
    }

    private fun end(up: Boolean) {
        val tapped = up && pressed && !dragging && !pulling
        val wasPulled = pulling
        val far = inwards()
        val speed = if (wasPulled) (if (right) -1f else 1f) * finger.speedRight() else 0f
        letGo()
        finger.lift()
        if (tapped) {
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            unfold(0f)
        } else if (wasPulled) {
            val each = (speed / max(1f, wide() - narrow())).coerceIn(-FASTEST, FASTEST)
            if (up && (far > dp(ENOUGH_DP) || speed > dp(THROW_DP)) && speed > -dp(THROW_DP)) {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                unfold(each)
            } else {
                open.throwTo(0f, each, CLOSE_MS * pace, 1f)
            }
        }
    }

    private fun letGo() {
        if (dragging && tubes.isNotEmpty()) tubes[0].release()
        pressed = false
        dragging = false
        pulling = false
        belly.bounceTo(0f, WOBBLE_MS * pace, motion.damping(WOBBLE))
    }

    private fun slop(): Int = ViewConfiguration.get(context).scaledTouchSlop

    private fun density(): Float = resources.displayMetrics.density

    private fun dp(value: Int): Int = (value * density()).roundToInt()

    companion object {
        const val WIDTH_DP = 340
        const val LENGTH_DP = 196
        const val HEIGHT_FRACTION = 0.44f

        private const val GAP_DP = 9
        private const val BETWEEN_DP = 13
        private const val PAD_DP = 19
        private const val HEAD_DP = 50
        private const val FOOT_DP = 74
        private const val MARGIN_DP = 18
        private const val RINGER_DP = 44
        private const val APP_VOLUME_DP = 32
        private const val FLARE_DP = 42
        private const val CORNER_DP = 36
        private const val LEAST_CORNER_DP = 14
        private const val SHADE_DP = 14
        private const val SLOPE = 0.5f
        private const val SIDE_DP = 60
        private const val BEYOND_DP = 6
        private const val REACH_DP = 10
        private const val KEPT_DP = 200

        private const val SHORT_MS = 1800
        private const val LONG_MS = 5000
        private const val BUSY_MS = 700
        private const val COME_MS = 520f
        private const val COME_BOUNCE = 0.6f
        private const val STRETCH_MS = 560f
        private const val STRETCH_BOUNCE = 0.7f
        private const val LATER_MS = 70f
        private const val GO_MS = 380f
        private const val OPEN_MS = 480f
        private const val OPEN_BOUNCE = 0.72f
        private const val CLOSE_MS = 260f
        private val CLOSING = PathInterpolator(0.28f, 0f, 0.2f, 1f)
        private const val BELLY = 95f
        private const val NUDGE = 55f
        private const val BUMP = 210f
        private const val WOBBLE_MS = 520f
        private const val WOBBLE = 0.38f
        private const val FOLLOWS = 0.35f
        private const val MOST_BELLY_DP = 22
        private const val TOUCHED_DP = 5
        private const val ENOUGH_DP = 36
        private const val THROW_DP = 400
        private const val FASTEST = 7f
        private const val SHADOW = 0.24f

        private val LIGHT_COLORS = intArrayOf(0x73FFFFFF, 0x1AFFFFFF, 0x33FFFFFF)
        private val LIGHT_AT = floatArrayOf(0f, 0.55f, 1f)

        private fun above(): Int = SHADE_DP + FLARE_DP + HEAD_DP

        fun heightPx(context: Context): Int =
            ((above() + LENGTH_DP + FOOT_DP + FLARE_DP + SHADE_DP) *
                context.resources.displayMetrics.density).roundToInt()

        fun topPx(context: Context, screenHeight: Int, part: Float): Int {
            val density = context.resources.displayMetrics.density
            val middle = (above() + LENGTH_DP / 2f) * density
            val most = max(0, screenHeight - heightPx(context))
            return (part * screenHeight - middle).roundToInt().coerceIn(0, most)
        }

        private fun lerp(from: Float, to: Float, progress: Float): Float =
            from + (to - from) * progress
    }
}
