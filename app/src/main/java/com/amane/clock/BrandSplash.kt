package com.amane.clock

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.view.View
import android.view.animation.PathInterpolator
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import kotlin.math.min

// 首帧只绘制品牌画面，主页在首帧提交后才进入组合。
internal class BrandSplash(context: Context, config: Config, private val onFinished: () -> Unit) : View(context) {
    private val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    private val colors = sakuraColors(context, config, dark)
    private val logo = requireNotNull(context.getDrawable(R.mipmap.launcher))
    private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colors.primary.toArgb()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colors.onBackground.toArgb()
        textAlign = Paint.Align.CENTER
        textSize = 24f
        letterSpacing = 1f / textSize
    }
    private val backgroundPaint = Paint()
    private var reveal = 0f
    private var ready = false
    private var finished = false
    private val motion = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 780
        interpolator = PathInterpolator(.4f, 0f, .2f, 1f)
        addUpdateListener {
            reveal = it.animatedValue as Float
            invalidate()
            if (it.animatedFraction >= 1f) {
                finished = true
                fadeWhenReady()
            }
        }
    }

    init {
        contentDescription = "Amane Clock"
        isClickable = true
    }

    fun start() = motion.start()

    fun homeReady() {
        if (ready) return
        ready = true
        fadeWhenReady()
    }

    private fun fadeWhenReady() {
        if (ready && finished) animate().alpha(0f).setDuration(220).withEndAction { dismiss(); onFinished() }.start()
    }

    fun dismiss() {
        motion.cancel()
        animate().cancel()
        (parent as? android.view.ViewGroup)?.removeView(this)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0 || h == 0) return
        backgroundPaint.shader = RadialGradient(w / 2f, h / 2f, min(w, h) / 2f,
            lerp(colors.background, colors.primary, .22f).toArgb(), colors.background.toArgb(),
            Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPaint(backgroundPaint)
        val scale = minOf(resources.displayMetrics.density, width / 240f, height / 310f)
        canvas.translate(width / 2f, height / 2f)
        val half = (72 * scale).toInt()
        logo.setBounds(-half, -half, half, half)
        logo.draw(canvas)
        canvas.scale(scale, scale)
        face.alpha = 71
        face.strokeWidth = 1f
        canvas.drawCircle(0f, 0f, 105f, face)
        face.strokeWidth = 2f
        canvas.save()
        repeat(12) { tick ->
            face.alpha = 153 + (102 * (reveal * 12 - tick).coerceIn(0f, 1f)).toInt()
            canvas.drawLine(0f, -103f, 0f, if (tick % 3 == 0) -93f else -98f, face)
            canvas.rotate(30f)
        }
        face.alpha = 255
        face.strokeWidth = 3f
        canvas.rotate(-32f + 74f * reveal)
        canvas.drawLine(0f, -90f, 0f, -75f, face)
        canvas.restore()
        label.alpha = 204 + (51 * (reveal * 3).coerceAtMost(1f)).toInt()
        canvas.drawText("Amane Clock", 0f, 134f - (label.ascent() + label.descent()) / 2, label)
    }
}
