package com.amane.clock

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.view.View
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.Drawable
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.core.view.doOnPreDraw
import androidx.core.graphics.ColorUtils
import androidx.compose.ui.graphics.toArgb
import kotlin.math.min

// 首帧只绘制品牌画面，主页在首帧提交后才进入组合。
internal class BrandSplash(context: Context, config: Config, private val onFinished: () -> Unit) : View(context) {
    private val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    private val dark = config.dark(systemDark)
    private val custom = if (config.dynamic || config.color.isNotEmpty())
        sakuraColors(context, config, systemDark) else null
    private val paper = custom?.background?.toArgb() ?: when {
        config.theme == "black" -> Color.BLACK
        dark -> SakuraPalette.NIGHT.toInt()
        else -> SakuraPalette.PAPER.toInt()
    }
    private val accent = custom?.primary?.toArgb() ?: (if (dark) SakuraPalette.BLUSH else SakuraPalette.PINK).toInt()
    private val logo = requireNotNull(context.getDrawable(R.mipmap.launcher))
    private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = custom?.onBackground?.toArgb() ?: (if (dark) SakuraPalette.PAPER else SakuraPalette.INK).toInt()
        textAlign = Paint.Align.CENTER
        textSize = 24f
        letterSpacing = 1f / textSize
    }
    private val backgroundPaint = Paint()
    // 硬件加速时由渲染线程转动指针，主页首次组合不会让指针追赶主线程时间。
    private val hand = (context.getDrawable(R.drawable.splash_motion) as AnimatedVectorDrawable).apply {
        setTint(face.color)
        callback = this@BrandSplash
    }
    private var waitingForHome = true
    private var earliestFade = 0L

    init {
        contentDescription = "Amane Clock"
        isClickable = true
    }

    override fun verifyDrawable(who: Drawable) = who === hand || super.verifyDrawable(who)

    fun start() {
        earliestFade = android.os.SystemClock.uptimeMillis() + 640
        hand.start()
    }

    fun homeReady(home: View) {
        if (!waitingForHome) return
        waitingForHome = false
        // 首次布局完成后再开始过渡，避免在首帧提交之前就计入淡出时间。
        home.doOnPreDraw {
            home.postOnAnimation {
                if (!isAttachedToWindow) return@postOnAnimation
                val wait = (earliestFade - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0)
                animate().alpha(0f).setStartDelay(if (ValueAnimator.areAnimatorsEnabled()) wait else 0L)
                    .setDuration(420).setInterpolator(AccelerateDecelerateInterpolator())
                    .withEndAction { dismiss(); onFinished() }.start()
            }
        }
    }

    fun dismiss() {
        animate().cancel()
        (parent as? android.view.ViewGroup)?.removeView(this)
    }

    override fun onDetachedFromWindow() {
        hand.stop()
        hand.callback = null
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0 || h == 0) return
        backgroundPaint.shader = RadialGradient(w / 2f, h / 2f, min(w, h) / 2f,
            ColorUtils.blendARGB(paper, accent, .22f), paper,
            Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPaint(backgroundPaint)
        val scale = minOf(resources.displayMetrics.density, width / 240f, height / 310f)
        canvas.translate(width / 2f, height / 2f)
        val half = (72 * scale).toInt()
        logo.setBounds(-half, -half, half, half)
        logo.draw(canvas)
        val radius = (106 * scale).toInt()
        hand.setBounds(-radius, -radius, radius, radius)
        hand.draw(canvas)
        canvas.scale(scale, scale)
        face.alpha = 71
        face.strokeWidth = 1f
        canvas.drawCircle(0f, 0f, 105f, face)
        face.strokeWidth = 2f
        canvas.save()
        repeat(12) { tick ->
            face.alpha = if (tick % 3 == 0) 255 else 180
            canvas.drawLine(0f, -103f, 0f, if (tick % 3 == 0) -93f else -98f, face)
            canvas.rotate(30f)
        }
        canvas.restore()
        canvas.drawText("Amane Clock", 0f, 134f - (label.ascent() + label.descent()) / 2, label)
    }
}
