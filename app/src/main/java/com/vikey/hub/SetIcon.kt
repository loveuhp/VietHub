package com.vikey.hub

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Biểu tượng động của thanh 4 tab trong Cài đặt (cùng cách chạy với TabIcon ở màn chính; khung vẽ 24x24, nét 1.8).
 * kind: 0 Quyền (khiên lật, dấu tick vẽ dần), 1 Giao diện (hai núm thanh trượt chạy qua lại),
 *       2 Tin nhắn (bong bóng lắc, ba chấm hiện lần lượt), 3 Hệ thống (bánh răng xoay 90°).
 * p = tiến độ chuyển động; p = 0 là hình tĩnh.
 */
class SetIcon(private val kind: Int, private val sizePx: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = -1
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = -1 }
    private val path = Path()
    private val seg = Path()
    private val measure = PathMeasure()
    private var p = 0f
    private var anim: ValueAnimator? = null
    private var on: Boolean? = null
    val selected get() = on == true
    val inited get() = on != null

    /** Trả về true nếu trạng thái chọn vừa đổi. Lần đầu chỉ đặt hình, không chuyển động. */
    fun select(sel: Boolean): Boolean {
        if (on == sel) return false
        val first = on == null
        on = sel
        anim?.cancel()
        if (first || !sel) { p = 0f; invalidateSelf(); return true }
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = when (kind) { 0 -> 750L; 1 -> 700L; 2 -> 800L; else -> 750L }
            interpolator = LinearInterpolator()
            addUpdateListener { p = it.animatedValue as Float; invalidateSelf() }
            start()
        }
        return true
    }

    private fun seg(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
        if (abs(x2 - x1) < 0.3f && abs(y2 - y1) < 0.3f) return
        c.drawLine(x1, y1, x2, y2, paint)
    }

    override fun draw(c: Canvas) {
        c.save()
        c.translate(bounds.left.toFloat(), bounds.top.toFloat())
        c.scale(bounds.width() / 24f, bounds.height() / 24f)
        when (kind) {
            0 -> {                      // khiên lật một vòng, rồi dấu tick vẽ dần
                val a = if (p == 0f) 1f else (p / 0.55f).coerceIn(0f, 1f)
                val sx = if (p == 0f) 1f else cos(2.0 * PI * a).toFloat()
                c.save()
                c.scale(if (abs(sx) < 0.04f) 0.04f else sx, 1f, 12f, 12f)
                path.rewind(); path.moveTo(12f, 3f); path.lineTo(5f, 6f); path.lineTo(5f, 11.5f)
                path.cubicTo(5f, 15.8f, 8f, 19.1f, 12f, 21f)
                path.cubicTo(16f, 19.1f, 19f, 15.8f, 19f, 11.5f)
                path.lineTo(19f, 6f); path.close()
                c.drawPath(path, paint)
                val q = if (p == 0f) 1f else ((p - 0.5f) / 0.45f).coerceIn(0f, 1f)
                if (q > 0f) {
                    val chk = Path(); chk.moveTo(9f, 12f); chk.lineTo(11.2f, 14.2f); chk.lineTo(15.2f, 9.8f)
                    measure.setPath(chk, false)
                    seg.rewind()
                    measure.getSegment(0f, measure.length * q, seg, true)
                    c.drawPath(seg, paint)
                }
                c.restore()
            }
            1 -> {                      // hai núm trượt đi rồi về
                val e = sin(p * PI).toFloat()
                val k1 = 14f - 8f * e
                val k2 = 10f + 8f * e
                seg(c, 4f, 7f, k1 - 2f, 7f); seg(c, k1 + 2f, 7f, 20f, 7f)
                c.drawLine(k1, 4.5f, k1, 9.5f, paint)
                seg(c, 4f, 17f, k2 - 2f, 17f); seg(c, k2 + 2f, 17f, 20f, 17f)
                c.drawLine(k2, 14.5f, k2, 19.5f, paint)
            }
            2 -> {                      // bong bóng lắc, ba chấm gõ chữ hiện lần lượt rồi mờ đi
                val a = sin(p * 3 * PI).toFloat() * 9f * (1f - p)
                c.rotate(a, 12f, 18f)
                path.rewind(); path.moveTo(6f, 4.5f); path.lineTo(18f, 4.5f); path.quadTo(20f, 4.5f, 20f, 6.5f)
                path.lineTo(20f, 14.5f); path.quadTo(20f, 16.5f, 18f, 16.5f); path.lineTo(11f, 16.5f)
                path.lineTo(6.5f, 20f); path.lineTo(6.5f, 16.5f); path.lineTo(6f, 16.5f)
                path.quadTo(4f, 16.5f, 4f, 14.5f); path.lineTo(4f, 6.5f); path.quadTo(4f, 4.5f, 6f, 4.5f); path.close()
                c.drawPath(path, paint)
                if (p > 0f) {
                    val fade = 1f - ((p - 0.8f) / 0.2f).coerceIn(0f, 1f)
                    for (i in 0..2) {
                        val d = ((p - 0.2f - i * 0.15f) / 0.2f).coerceIn(0f, 1f) * fade
                        if (d > 0f) c.drawCircle(8.5f + 3.5f * i, 10.5f, 1.15f * d, fill)
                    }
                }
            }
            else -> {                   // bánh răng xoay 90° (8 răng nên điểm cuối trùng hình tĩnh)
                val e = 1f - (1f - p) * (1f - p) * (1f - p)
                c.rotate(90f * e, 12f, 12f)
                c.drawCircle(12f, 12f, 2.5f, paint)
                c.drawCircle(12f, 12f, 5.5f, paint)
                c.drawLine(12f, 3f, 12f, 6f, paint); c.drawLine(12f, 18f, 12f, 21f, paint)
                c.drawLine(3f, 12f, 6f, 12f, paint); c.drawLine(18f, 12f, 21f, 12f, paint)
                c.drawLine(5.6f, 5.6f, 7.7f, 7.7f, paint); c.drawLine(16.3f, 16.3f, 18.4f, 18.4f, paint)
                c.drawLine(5.6f, 18.4f, 7.7f, 16.3f, paint); c.drawLine(16.3f, 7.7f, 18.4f, 5.6f, paint)
            }
        }
        c.restore()
    }

    override fun getIntrinsicWidth() = sizePx
    override fun getIntrinsicHeight() = sizePx
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; fill.alpha = alpha }
    override fun setColorFilter(f: ColorFilter?) { paint.colorFilter = f; fill.colorFilter = f; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
