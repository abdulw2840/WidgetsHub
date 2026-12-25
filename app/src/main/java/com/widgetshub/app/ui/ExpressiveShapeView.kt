package com.widgetshub.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Decorative Material 3 Expressive "cookie" shapes that turn slowly behind the hero card. */
class ExpressiveShapeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private var rotationDeg = 0f
    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 60_000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            rotationDeg = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (windowVisibility == VISIBLE && ValueAnimator.areAnimatorsEnabled()) animator.start()
    }

    /** No frames are scheduled while the app is in the background or the screen is off. */
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            if (isAttachedToWindow && ValueAnimator.areAnimatorsEnabled() && !animator.isStarted) animator.start()
        } else {
            animator.cancel()
        }
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f * 0.92f
        val primary = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
        val tertiary = MaterialColors.getColor(this, com.google.android.material.R.attr.colorTertiary)

        paint.color = ColorUtils.setAlphaComponent(primary, 38)
        drawCookie(canvas, cx, cy, r, 9, 0.08f, rotationDeg)
        paint.color = ColorUtils.setAlphaComponent(tertiary, 52)
        drawCookie(canvas, cx - r * 0.18f, cy + r * 0.22f, r * 0.48f, 6, 0.11f, -rotationDeg * 1.6f)
    }

    private fun drawCookie(canvas: Canvas, cx: Float, cy: Float, r: Float, lobes: Int, amp: Float, rot: Float) {
        path.reset()
        val steps = 96
        val rotRad = Math.toRadians(rot.toDouble())
        for (i in 0..steps) {
            val t = i.toDouble() / steps * 2.0 * PI
            val rr = r * (1f + amp * cos(lobes * t).toFloat())
            val x = cx + rr * cos(t + rotRad).toFloat()
            val y = cy + rr * sin(t + rotRad).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
    }
}
