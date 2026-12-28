package com.screenprotector.overlay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.util.AttributeSet
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import androidx.core.content.ContextCompat
import com.screenprotector.domain.model.SaverStyle
import com.screenprotector.domain.model.ScreenSaverConfig
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * 全屏屏保视图：纯黑背景 + Windows 经典屏保动画。
 *
 * 三种样式：
 *  - [SaverStyle.CURVES]（变幻线 / Curves and Colors）：N 个不可见节点弹跳，
 *    每个帧周期把节点位置写入一个「曲线循环」，循环各自保留上一次的形状与颜色，
 *    屏幕上就是一堆嵌套、缓慢变形的闭合曲线（参考 forkburn/CurvesAndPolygons）。
 *  - [SaverStyle.MYSTIFY]（折线拖尾）：每条折线 4 个顶点独立弹跳并重随机速度，
 *    保留多帧快照做渐隐拖尾（参考 swharden/Mystify）。
 *  - [SaverStyle.STARFIELD]（星空）：星星从屏幕中心向外飞出。
 *
 * 坐标一律用安全区的 0..1 归一化值保存，旋转 / 尺寸变化时无需重算。
 *
 * - 动画：Choreographer 帧回调，按真实帧间隔推进；
 * - 触摸：ACTION_DOWN 立即回调 [onDismiss] 并消费事件；
 * - 可见性：不可见 / 熄屏 / 未挂载时停止帧回调，恢复后继续；
 * - 挖孔屏：用 WindowInsets 的 displayCutout 安全区，图形只画在安全区内。
 */
class ScreenSaverView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs), Choreographer.FrameCallback {

    /** 触摸任意位置（或按返回键）时回调，由悬浮窗管理类接到隐藏逻辑上。 */
    var onDismiss: (() -> Unit)? = null

    private val density: Float = resources.displayMetrics.density
    private val choreographer: Choreographer = Choreographer.getInstance()

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val safeRect = RectF()

    // 绘制用的临时数组（避免每帧分配）
    private val screenX = FloatArray(MAX_POINTS)
    private val screenY = FloatArray(MAX_POINTS)
    private val midX = FloatArray(MAX_POINTS)
    private val midY = FloatArray(MAX_POINTS)

    // ---- 配置 ----
    private var style: SaverStyle = ScreenSaverConfig.DEFAULT_STYLE
    private var lineCount: Int = ScreenSaverConfig.DEFAULT_LINE_COUNT
    private var speedScale: Float = ScreenSaverConfig.DEFAULT_SPEED
    private var baseHue: Float = ScreenSaverConfig.DEFAULT_HUE
    private var lineWidthDp: Float = ScreenSaverConfig.DEFAULT_LINE_WIDTH

    private var random: Random = Random(0)

    // ---- 变幻线 ----
    private val nodes = mutableListOf<CurveNode>()
    private val loops = mutableListOf<CurveLoop>()
    private var currentLoopIndex = 0
    private var hueCurrent = 0f
    private var hueTarget = 0f
    private var hueTargetTimer = 0f

    // ---- 折线拖尾 ----
    private val wires = mutableListOf<Wire>()
    private val trails = ArrayDeque<FloatArray>()
    private var hueCycle = 0f

    // ---- 星空 ----
    private val stars = mutableListOf<Star>()

    // ---- 帧循环状态 ----
    private var animating = false
    private var lastFrameNanos = 0L
    private var attached = false
    private var viewVisible = true
    private var windowVisible = true
    private var screenOn = true
    private var receiverRegistered = false

    // ---- 挖孔安全区 ----
    private var cutoutLeft = 0
    private var cutoutTop = 0
    private var cutoutRight = 0
    private var cutoutBottom = 0

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    syncFrames()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    syncFrames()
                }
            }
        }
    }

    init {
        setBackgroundColor(Color.BLACK)
        isClickable = true
        isFocusable = true
        isFocusableInTouchMode = true
        keepScreenOn = true
    }

    // ---------------------------------------------------------------- 配置

    fun applyConfig(config: ScreenSaverConfig) {
        val sanitized = ScreenSaverConfig.sanitize(config)
        style = sanitized.style
        lineCount = sanitized.lineCount
        speedScale = sanitized.speed
        baseHue = sanitized.hue
        lineWidthDp = sanitized.lineWidth
        rebuild()
        invalidate()
    }

    private fun rebuild() {
        nodes.clear()
        loops.clear()
        wires.clear()
        trails.clear()
        stars.clear()
        currentLoopIndex = 0
        hueCycle = 0f

        // 同一组参数得到同一组图形，方便复现；改参数才会换形状
        random = Random(
            lineCount * 977 + baseHue.toInt() * 31 + (speedScale * 100).toInt() + style.ordinal
        )

        when (style) {
            SaverStyle.CURVES -> rebuildCurves()
            SaverStyle.MYSTIFY -> rebuildMystify()
            SaverStyle.STARFIELD -> rebuildStarfield()
        }
    }

    /** 变幻线：节点 + 循环。算法与 forkburn/CurvesAndPolygons 一致。 */
    private fun rebuildCurves() {
        hueCurrent = baseHue
        hueTarget = baseHue
        hueTargetTimer = 0f

        for (index in 0 until CURVES_NODE_COUNT) {
            val angle = random.nextFloat() * TWO_PI
            val speed = CURVES_MIN_SPEED + random.nextFloat() * (CURVES_MAX_SPEED - CURVES_MIN_SPEED)
            nodes += CurveNode(
                x = random.nextFloat(),
                y = random.nextFloat(),
                dx = cos(angle) * speed,
                dy = sin(angle) * speed
            )
        }

        val loopCount = lineCount.coerceAtLeast(1)
        for (index in 0 until loopCount) {
            val points = FloatArray(CURVES_NODE_COUNT * 2)
            for (nodeIndex in 0 until CURVES_NODE_COUNT) {
                points[nodeIndex * 2] = nodes[nodeIndex].x
                points[nodeIndex * 2 + 1] = nodes[nodeIndex].y
            }
            loops += CurveLoop(points = points, hue = baseHue)
        }
    }

    /** 折线拖尾：每条线 4 个顶点，速度在碰壁时重新随机（swharden/Mystify 的做法）。 */
    private fun rebuildMystify() {
        val count = lineCount.coerceAtLeast(1)
        for (index in 0 until count) {
            val x = FloatArray(MYSTIFY_VERTICES)
            val y = FloatArray(MYSTIFY_VERTICES)
            val dx = FloatArray(MYSTIFY_VERTICES)
            val dy = FloatArray(MYSTIFY_VERTICES)
            for (v in 0 until MYSTIFY_VERTICES) {
                x[v] = random.nextFloat()
                y[v] = random.nextFloat()
                val angle = random.nextFloat() * TWO_PI
                val speed = randomMystifySpeed()
                dx[v] = cos(angle) * speed
                dy[v] = sin(angle) * speed
            }
            wires += Wire(x, y, dx, dy, hueOffset = index * (360f / count))
        }
    }

    private fun rebuildStarfield() {
        val count = (lineCount * STARS_PER_LINE).coerceAtLeast(MIN_STARS)
        for (index in 0 until count) {
            stars += Star(
                angle = random.nextFloat() * TWO_PI,
                radius = random.nextFloat(),
                previousRadius = 0f,
                speed = 0.25f + random.nextFloat() * 0.75f,
                hueOffset = random.nextFloat() * 60f - 30f
            )
        }
    }

    private fun randomMystifySpeed(): Float =
        MYSTIFY_MIN_SPEED + random.nextFloat() * (MYSTIFY_MAX_SPEED - MYSTIFY_MIN_SPEED)

    // ---------------------------------------------------------------- 动画

    private fun syncFrames() {
        if (attached && viewVisible && windowVisible && screenOn) startFrames() else stopFrames()
    }

    private fun startFrames() {
        if (animating) return
        animating = true
        lastFrameNanos = 0L
        choreographer.postFrameCallback(this)
    }

    private fun stopFrames() {
        if (!animating) return
        animating = false
        choreographer.removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!animating) return
        val previous = lastFrameNanos
        lastFrameNanos = frameTimeNanos
        val deltaSeconds = if (previous == 0L) {
            0f
        } else {
            ((frameTimeNanos - previous) / NANOS_PER_SECOND).coerceIn(0f, MAX_FRAME_DELTA)
        }
        if (deltaSeconds > 0f) {
            when (style) {
                SaverStyle.CURVES -> advanceCurves(deltaSeconds)
                SaverStyle.MYSTIFY -> advanceMystify(deltaSeconds)
                SaverStyle.STARFIELD -> advanceStarfield(deltaSeconds)
            }
        }
        invalidate()
        choreographer.postFrameCallback(this)
    }

    // ---------------------------------------------------------------- 变幻线

    private fun advanceCurves(deltaSeconds: Float) {
        // 1) 移动节点（碰壁时重新随机速度，与 Windows 原版一致）
        for (node in nodes) {
            var nx = node.x + node.dx * speedScale * deltaSeconds
            var ny = node.y + node.dy * speedScale * deltaSeconds
            if (nx < 0f) {
                nx = 0f
                node.dx = randomCurveSpeed()
            } else if (nx > 1f) {
                nx = 1f
                node.dx = -randomCurveSpeed()
            }
            if (ny < 0f) {
                ny = 0f
                node.dy = randomCurveSpeed()
            } else if (ny > 1f) {
                ny = 1f
                node.dy = -randomCurveSpeed()
            }
            node.x = nx
            node.y = ny
        }

        // 2) 色相缓慢逼近目标色（原版里颜色是逐渐过渡的）
        hueTargetTimer += deltaSeconds
        if (hueTargetTimer >= CURVES_HUE_RETARGET_SECONDS) {
            hueTargetTimer = 0f
            hueTarget = baseHue + (random.nextFloat() * 2f - 1f) * CURVES_HUE_SPREAD
        }
        hueCurrent += (hueTarget - hueCurrent) * min(1f, deltaSeconds * CURVES_HUE_EASE)

        // 3) 把节点位置写入下一个循环，并把当前色相给它
        if (loops.isEmpty()) return
        currentLoopIndex = (currentLoopIndex + 1) % loops.size
        val loop = loops[currentLoopIndex]
        for (i in nodes.indices) {
            loop.points[i * 2] = nodes[i].x
            loop.points[i * 2 + 1] = nodes[i].y
        }
        loop.hue = hueCurrent
    }

    private fun randomCurveSpeed(): Float =
        CURVES_MIN_SPEED + random.nextFloat() * (CURVES_MAX_SPEED - CURVES_MIN_SPEED)

    private fun drawCurves(
        canvas: Canvas,
        left: Float,
        top: Float,
        safeWidth: Float,
        safeHeight: Float
    ) {
        val count = loops.size
        if (count == 0) return
        // 最旧的先画（在底层），当前循环最后画（在顶层）
        for (offset in 1..count) {
            val loop = loops[(currentLoopIndex + offset) % count]
            drawCurveLoop(canvas, loop, left, top, safeWidth, safeHeight)
        }
    }

    private fun drawCurveLoop(
        canvas: Canvas,
        loop: CurveLoop,
        left: Float,
        top: Float,
        safeWidth: Float,
        safeHeight: Float
    ) {
        val pointCount = loop.points.size / 2
        if (pointCount < 3) return

        for (i in 0 until pointCount) {
            screenX[i] = left + loop.points[i * 2] * safeWidth
            screenY[i] = top + loop.points[i * 2 + 1] * safeHeight
        }
        // 相邻顶点中点作为曲线连接点
        for (i in 0 until pointCount - 1) {
            midX[i] = (screenX[i] + screenX[i + 1]) / 2f
            midY[i] = (screenY[i] + screenY[i + 1]) / 2f
        }
        midX[pointCount - 1] = (screenX[pointCount - 1] + screenX[0]) / 2f
        midY[pointCount - 1] = (screenY[pointCount - 1] + screenY[0]) / 2f

        path.reset()
        path.moveTo(midX[0], midY[0])
        for (i in 1 until pointCount) {
            path.quadTo(screenX[i], screenY[i], midX[i], midY[i])
        }
        path.quadTo(screenX[0], screenY[0], midX[0], midY[0])
        path.close()

        linePaint.color = Color.HSVToColor(
            floatArrayOf(normalizeHue(loop.hue), CURVES_SATURATION, CURVES_BRIGHTNESS)
        )
        linePaint.alpha = 255
        linePaint.strokeWidth = lineWidthDp * density
        canvas.drawPath(path, linePaint)
    }

    // ---------------------------------------------------------------- 折线拖尾

    private fun advanceMystify(deltaSeconds: Float) {
        hueCycle = (hueCycle + HUE_CYCLE_SPEED * deltaSeconds) % 360f

        for (wire in wires) {
            for (v in wire.x.indices) {
                var nx = wire.x[v] + wire.dx[v] * speedScale * deltaSeconds
                var ny = wire.y[v] + wire.dy[v] * speedScale * deltaSeconds
                if (nx < 0f) {
                    nx = 0f
                    wire.dx[v] = randomMystifySpeed()
                } else if (nx > 1f) {
                    nx = 1f
                    wire.dx[v] = -randomMystifySpeed()
                }
                if (ny < 0f) {
                    ny = 0f
                    wire.dy[v] = randomMystifySpeed()
                } else if (ny > 1f) {
                    ny = 1f
                    wire.dy[v] = -randomMystifySpeed()
                }
                wire.x[v] = nx
                wire.y[v] = ny
            }
        }

        val snapshot = FloatArray(wires.size * MYSTIFY_VERTICES * 2)
        var index = 0
        for (wire in wires) {
            for (v in wire.x.indices) {
                snapshot[index++] = wire.x[v]
                snapshot[index++] = wire.y[v]
            }
        }
        trails.addLast(snapshot)
        while (trails.size > TRAIL_LENGTH) {
            trails.removeFirst()
        }
    }

    private fun drawMystify(
        canvas: Canvas,
        left: Float,
        top: Float,
        safeWidth: Float,
        safeHeight: Float
    ) {
        val wireCount = wires.size
        if (wireCount == 0) return

        val trailSize = trails.size
        var trailIndex = 0
        for (snapshot in trails) {
            val isCurrent = trailIndex == trailSize - 1
            val alpha = ((trailIndex + 1).toFloat() / trailSize * TRAIL_MAX_ALPHA)
                .toInt()
                .coerceIn(0, 255)
            drawMystifySnapshot(
                canvas = canvas,
                snapshot = snapshot,
                wireCount = wireCount,
                left = left,
                top = top,
                safeWidth = safeWidth,
                safeHeight = safeHeight,
                alpha = alpha,
                isCurrent = isCurrent
            )
            trailIndex++
        }
    }

    private fun drawMystifySnapshot(
        canvas: Canvas,
        snapshot: FloatArray,
        wireCount: Int,
        left: Float,
        top: Float,
        safeWidth: Float,
        safeHeight: Float,
        alpha: Int,
        isCurrent: Boolean
    ) {
        val stride = MYSTIFY_VERTICES * 2
        for (wireIndex in 0 until wireCount) {
            val base = wireIndex * stride
            if (base + stride > snapshot.size) break
            path.reset()
            for (v in 0 until MYSTIFY_VERTICES) {
                val x = left + snapshot[base + v * 2] * safeWidth
                val y = top + snapshot[base + v * 2 + 1] * safeHeight
                if (v == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()

            val lineHue = normalizeHue(
                baseHue + wireIndex * (360f / wireCount) + hueCycle
            )
            linePaint.color = Color.HSVToColor(floatArrayOf(lineHue, 0.8f, 1f))
            linePaint.alpha = alpha
            linePaint.strokeWidth = lineWidthDp * density * if (isCurrent) 1f else 0.85f
            canvas.drawPath(path, linePaint)
        }
    }

    // ---------------------------------------------------------------- 星空

    private fun advanceStarfield(deltaSeconds: Float) {
        for (star in stars) {
            star.previousRadius = star.radius
            star.radius += star.speed * speedScale * deltaSeconds * STAR_SPEED_FACTOR
            if (star.radius > 1f) {
                star.radius = STAR_RESET_RADIUS
                star.previousRadius = STAR_RESET_RADIUS
            }
        }
    }

    private fun drawStarfield(
        canvas: Canvas,
        left: Float,
        top: Float,
        safeWidth: Float,
        safeHeight: Float
    ) {
        if (stars.isEmpty()) return
        val centerX = left + safeWidth / 2f
        val centerY = top + safeHeight / 2f
        val maxRadius = maxOf(safeWidth, safeHeight) / 2f * STAR_MAX_RADIUS_FACTOR

        for (star in stars) {
            val cosA = cos(star.angle)
            val sinA = sin(star.angle)
            val r0 = star.previousRadius * maxRadius
            val r1 = star.radius * maxRadius
            val x0 = centerX + cosA * r0
            val y0 = centerY + sinA * r0
            val x1 = centerX + cosA * r1
            val y1 = centerY + sinA * r1

            val depth = star.radius.coerceIn(0f, 1f)
            linePaint.color = Color.HSVToColor(
                floatArrayOf(normalizeHue(baseHue + star.hueOffset), 0.35f, 1f)
            )
            linePaint.alpha = (40 + 215 * depth).toInt().coerceIn(0, 255)
            linePaint.strokeWidth = lineWidthDp * density * (0.25f + 0.75f * depth)
            canvas.drawLine(x0, y0, x1, y1, linePaint)
        }
    }

    private fun normalizeHue(value: Float): Float = ((value % 360f) + 360f) % 360f

    // ---------------------------------------------------------------- 绘制入口

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)

        val widthF = width.toFloat()
        val heightF = height.toFloat()
        if (widthF <= 0f || heightF <= 0f) return
        if (safeRect.isEmpty) computeSafeRect()

        val left = safeRect.left
        val top = safeRect.top
        val safeWidth = safeRect.width()
        val safeHeight = safeRect.height()
        if (safeWidth <= 0f || safeHeight <= 0f) return

        when (style) {
            SaverStyle.CURVES -> drawCurves(canvas, left, top, safeWidth, safeHeight)
            SaverStyle.MYSTIFY -> drawMystify(canvas, left, top, safeWidth, safeHeight)
            SaverStyle.STARFIELD -> drawStarfield(canvas, left, top, safeWidth, safeHeight)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeSafeRect()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val cutout = insets.displayCutout
            if (cutout != null) {
                cutoutLeft = cutout.safeInsetLeft
                cutoutTop = cutout.safeInsetTop
                cutoutRight = cutout.safeInsetRight
                cutoutBottom = cutout.safeInsetBottom
            } else {
                cutoutLeft = 0
                cutoutTop = 0
                cutoutRight = 0
                cutoutBottom = 0
            }
            computeSafeRect()
            invalidate()
        }
        return super.onApplyWindowInsets(insets)
    }

    private fun computeSafeRect() {
        val widthF = width.toFloat()
        val heightF = height.toFloat()
        if (widthF <= 0f || heightF <= 0f) return
        val left = cutoutLeft.toFloat()
        val top = cutoutTop.toFloat()
        val right = (widthF - cutoutRight).coerceAtLeast(left + 1f)
        val bottom = (heightF - cutoutBottom).coerceAtLeast(top + 1f)
        safeRect.set(left, top, right, bottom)
    }

    // ---------------------------------------------------------------- 生命周期

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        registerScreenReceiver()
        requestApplyInsets()
        syncFrames()
    }

    override fun onDetachedFromWindow() {
        attached = false
        stopFrames()
        unregisterScreenReceiver()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        viewVisible = visibility == VISIBLE
        syncFrames()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        windowVisible = visibility == VISIBLE
        syncFrames()
    }

    private fun registerScreenReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(
            context,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    private fun unregisterScreenReceiver() {
        if (!receiverRegistered) return
        context.unregisterReceiver(screenReceiver)
        receiverRegistered = false
    }

    // ---------------------------------------------------------------- 交互

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onDismiss?.invoke()
        }
        // 消费所有触摸事件：覆盖期间下层应用不能收到任何输入
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            onDismiss?.invoke()
        }
        // 返回键退出，其余按键一律吞掉，避免漏给下层应用
        return true
    }

    // ---------------------------------------------------------------- 内部类型

    private class CurveNode(
        var x: Float,
        var y: Float,
        var dx: Float,
        var dy: Float
    )

    private class CurveLoop(
        val points: FloatArray,
        var hue: Float
    )

    private class Wire(
        val x: FloatArray,
        val y: FloatArray,
        val dx: FloatArray,
        val dy: FloatArray,
        val hueOffset: Float
    )

    private class Star(
        val angle: Float,
        var radius: Float,
        var previousRadius: Float,
        val speed: Float,
        val hueOffset: Float
    )

    private companion object {
        const val MAX_POINTS = 16

        // 变幻线
        const val CURVES_NODE_COUNT = 5
        const val CURVES_MIN_SPEED = 0.12f
        const val CURVES_MAX_SPEED = 0.38f
        const val CURVES_HUE_RETARGET_SECONDS = 2.5f
        const val CURVES_HUE_SPREAD = 55f
        const val CURVES_HUE_EASE = 0.9f
        const val CURVES_SATURATION = 0.85f
        const val CURVES_BRIGHTNESS = 1f

        // 折线拖尾
        const val MYSTIFY_VERTICES = 4
        const val MYSTIFY_MIN_SPEED = 0.18f
        const val MYSTIFY_MAX_SPEED = 0.75f
        const val TRAIL_LENGTH = 8
        const val TRAIL_MAX_ALPHA = 235
        const val HUE_CYCLE_SPEED = 24f

        // 星空
        const val STARS_PER_LINE = 30
        const val MIN_STARS = 20
        const val STAR_SPEED_FACTOR = 0.9f
        const val STAR_RESET_RADIUS = 0.02f
        const val STAR_MAX_RADIUS_FACTOR = 1.1f

        const val MAX_FRAME_DELTA = 0.05f
        const val NANOS_PER_SECOND = 1_000_000_000f
        val TWO_PI = (2.0 * PI).toFloat()
    }
}
