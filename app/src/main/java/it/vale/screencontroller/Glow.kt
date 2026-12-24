// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

package it.vale.screencontroller

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.SystemClock
import android.view.RoundedCorner
import android.view.View
import kotlin.math.max

/** Light that flows along the edges of the screen while Claude is in control, plus a ring where it touches. Never receives touches. */
class Glow(c: Context) : View(c) {
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shader = if (Build.VERSION.SDK_INT >= 33) runCatching { RuntimeShader(CODE) }.getOrNull() else null
    private val born = SystemClock.uptimeMillis()
    private var from = 0f; private var to = 0f; private var changed = born; private var span = 1L
    private class Ring(val x: Float, val y: Float, val at: Long)
    private val rings = ArrayDeque<Ring>()
    private var after: (() -> Unit)? = null
    /** Fixed clock for the tests. */
    var clock: () -> Long = SystemClock::uptimeMillis

    private fun level(now: Long): Float { val p = ((now - changed).toFloat() / span).coerceIn(0f, 1f); val e = 1 - (1 - p) * (1 - p) * (1 - p); return from + (to - from) * e }
    private fun go(target: Float, ms: Long) { val n = clock(); from = level(n); to = target; changed = n; span = ms; invalidate() }
    fun show() { after = null; if (to != 1f) go(1f, 450) }
    fun hide(then: () -> Unit) { go(0f, 600); after = then }
    fun touch(x: Float, y: Float) { rings.addLast(Ring(x, y, clock())); invalidate() }

    override fun onDraw(cv: Canvas) {
        val now = clock(); val k = level(now); val moving = ValueAnimator.areAnimatorsEnabled()
        val t = if (moving) (now - born) / 1000f else 0f
        val r = if (Build.VERSION.SDK_INT >= 31) max(rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f, 24 * dp) else 28 * dp
        if (k > 0f && shader != null && cv.isHardwareAccelerated && Build.VERSION.SDK_INT >= 33) {
            shader.setFloatUniform("size", width.toFloat(), height.toFloat()); shader.setFloatUniform("t", t); shader.setFloatUniform("k", k)
            shader.setFloatUniform("dp", dp); shader.setFloatUniform("r", r)
            paint.shader = shader; paint.style = Paint.Style.FILL; cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        } else if (k > 0f) {
            val g = SweepGradient(width / 2f, height / 2f, intArrayOf(DEEP, PEACH, AMBER, DEEP, ROSE, DEEP), null)
            g.setLocalMatrix(Matrix().apply { setRotate(t * 50 % 360, width / 2f, height / 2f) })
            paint.shader = g; paint.style = Paint.Style.STROKE
            for (i in 0 until 9) { paint.strokeWidth = (3 + i * i * .9f) * dp; paint.alpha = (k * (if (i == 0) 230 else 70 - i * 7)).toInt(); cv.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint) }
        }
        paint.shader = null
        while (rings.isNotEmpty() && now - rings.first().at > 520) rings.removeFirst()
        for (x in rings) {
            val p = (now - x.at) / 520f; val e = 1 - (1 - p) * (1 - p); paint.color = DEEP
            paint.style = Paint.Style.FILL; paint.alpha = ((1 - p) * 90).toInt(); cv.drawCircle(x.x, x.y, 22 * dp * (.5f + e * .5f), paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f * dp; paint.alpha = ((1 - p) * 255).toInt(); cv.drawCircle(x.x, x.y, 38 * dp * (.4f + e * .6f), paint)
        }
        if (to == 0f && now - changed >= span) after?.let { after = null; post(it) }
        else if (rings.isNotEmpty() || now - changed < span || (moving && k > 0f)) postInvalidateOnAnimation()
    }

    companion object {
        private const val DEEP = 0xFFD9562B.toInt(); private const val PEACH = 0xFFFFA273.toInt(); private const val AMBER = 0xFFFFBE6B.toInt(); private const val ROSE = 0xFFEB6A5C.toInt()
        private const val CODE = """
uniform float2 size; uniform float t; uniform float k; uniform float dp; uniform float r;
half4 main(float2 p) {
  float2 c = p - size * 0.5;
  float2 q = abs(c) - size * 0.5 + r;
  float d = -(length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r) / dp;
  if (d > 110.0) return half4(0.0);
  d = max(d, 0.0);
  float a = atan(c.y / size.y, c.x / size.x);
  float wave = 0.5 * sin(a * 2.0 - t * 1.7) + 0.3 * sin(a * 3.0 + t * 1.1 + 1.0) + 0.2 * sin(a * 5.0 - t * 2.3 + 2.0);
  float w = (17.0 + 9.0 * wave) * (0.6 + 0.4 * k);
  float soft = exp(-d / w) * (0.80 + 0.20 * wave);
  float core = exp(-d * d / 7.0);
  float m = 0.5 + 0.5 * sin(a * 2.0 + t * 1.3);
  float n = 0.5 + 0.5 * sin(a * 3.0 - t * 0.9 + 1.7);
  float3 col = mix(float3(0.82, 0.29, 0.13), float3(0.96, 0.49, 0.30), m);
  col = mix(col, float3(1.0, 0.66, 0.36), n * n * 0.32);
  col = mix(col, float3(0.92, 0.38, 0.34), (1.0 - n) * (1.0 - m) * 0.6);
  col = mix(col, float3(1.0, 0.80, 0.66), core * 0.32);
  float al = clamp(pow(soft, 1.15) * 1.0 + core * 0.75, 0.0, 1.0) * k * smoothstep(110.0, 60.0, d);
  return half4(half3(col * al), half(al));
}"""
    }
}
