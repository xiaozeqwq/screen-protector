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
import com.screenprotector.domain.model.ScreenSaverConfig
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * 全屏屏保视图：纯黑背景 + 若干条正弦曲线。
 *
 * - 动画：Choreographer 帧回调，每帧按真实帧间隔推进每条曲线的相位；
 * - 触摸：ACTION_DOWN 立即回调 [onDismiss] 并消费事件；
 * - 可见性：不可见 / 熄屏 / 未挂载时停止帧回调，恢复后继续；
 * - 挖孔屏：用 WindowInsets 的 displayCutout 安全区，曲线只画在安全区内。
 */
class CurveSaverView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs), Choreographer.FrameCallback {

    /** 触摸任意位置（或按返回键）时回调，由悬浮窗管理类接到隐藏逻辑上。 */
    var onDismiss: (() -> Unit)? = null

    private val density: Float = resources.displayMetrics.density
    private val choreographer: Choreographer = Choreographer.getInstance()

    private val backgroundPaint = Paint().apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val safeRect = RectF()

    private val curves = mutableListOf<Curve>()

    private var lineCount = ScreenSaverConfig.DEFAULT_LINE_COUNT
    private var speedScale = ScreenSaverConfig.DEFAULT_SPEED
    private var hue = ScreenSaverConfig.DEFAULT_HUE
    private var lineWidthDp = ScreenSaverConfig.DEFAULT_LINE_WIDTH

    private var animating = false
    private var lastFrameNanos = 0L

    private var attached = false
    private var viewVisible = true
    private var windowVisible = true
    private var screenOn = true
    private var receiverRegistered = false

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
        lineCount = sanitized.lineCount
        speedScale = sanitized.speed
        hue = sanitized.hue
        lineWidthDp = sanitized.lineWidth
        rebuildCurves()
        invalidate()
    }

    private fun rebuildCurves() {
        curves.clear()
        val count = lineCount.coerceAtLeast(1)
        // 同一组参数得到同一组曲线，方便复现；改参数才会换形状
        val random = Random(count * 977 + hue.toInt() * 31 + (speedScale * 100).toInt())
        for (index in 0 until count) {
            val spread = if (count == 1) 0.5f else index / (count - 1f)
            val curveHue = (hue + index * (360f / count)) % 360f
            curves += Curve(
                phase = random.nextFloat() * TWO_PI,
                amplitudeFraction = 0.06f + random.nextFloat() * 0.16f,
                angularSpeed = (0.6f + random.nextFloat() * 1.6f) * speedScale,
                color = Color.HSVToColor(floatArrayOf(curveHue, 0.72f, 1f)),
                strokeWidthPx = lineWidthDp * density * (0.6f + random.nextFloat() * 0.8f),
                frequency = 0.5f + random.nextFloat() * 1.5f,
                baseYFraction = 0.12f + 0.76f * spread
            )
        }
    }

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
            for (curve in curves) {
                curve.phase += curve.angularSpeed * deltaSeconds
                if (curve.phase > TWO_PI) curve.phase -= TWO_PI
            }
        }
        invalidate()
        choreographer.postFrameCallback(this)
    }

    // ---------------------------------------------------------------- 绘制

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)

        val widthF = width.toFloat()
        val heightF = height.toFloat()
        if (widthF <= 0f || heightF <= 0f) return
        if (safeRect.isEmpty) computeSafeRect()

        val left = safeRect.left
        val top = safeRect.top
        val right = safeRect.right
        val bottom = safeRect.bottom
        val safeWidth = right - left
        val safeHeight = bottom - top
        if (safeWidth <= 0f || safeHeight <= 0f) return

        for (curve in curves) {
            path.reset()
            val amplitude = safeHeight * curve.amplitudeFraction
            val baseY = top + safeHeight * curve.baseYFraction
            for (step in 0..SAMPLE_STEPS) {
                val fx = step / SAMPLE_STEPS.toFloat()
                val x = left + fx * safeWidth
                val y = (baseY + amplitude * sin(fx * curve.frequency * TWO_PI + curve.phase))
                    .coerceIn(top, bottom)
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }

            // 先画一层低透明度的粗线做辉光，再画主线
            glowPaint.color = curve.color
            glowPaint.alpha = GLOW_ALPHA
            glowPaint.strokeWidth = curve.strokeWidthPx * GLOW_WIDTH_FACTOR
            canvas.drawPath(path, glowPaint)

            linePaint.color = curve.color
            linePaint.strokeWidth = curve.strokeWidthPx
            canvas.drawPath(path, linePaint)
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

    private class Curve(
        var phase: Float,
        val amplitudeFraction: Float,
        val angularSpeed: Float,
        val color: Int,
        val strokeWidthPx: Float,
        val frequency: Float,
        val baseYFraction: Float
    )

    private companion object {
        const val SAMPLE_STEPS = 64
        const val GLOW_ALPHA = 44
        const val GLOW_WIDTH_FACTOR = 3.2f
        const val MAX_FRAME_DELTA = 0.05f
        const val NANOS_PER_SECOND = 1_000_000_000f
        val TWO_PI = (2.0 * PI).toFloat()
    }
}
