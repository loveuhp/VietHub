package com.vikey.hub

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.sin

/**
 * Biểu tượng động của thanh Tab (khung vẽ 24x24, nét 1.8 như icon cũ). kind: 0 Tất cả, 1 Chưa đọc, 2 Mail, 3 Ứng dụng.
 * p = tiến độ chuyển động; p = 0 là hình tĩnh. Mail giữ phong thư mở khi đang được chọn, rời tab thì đóng lại.
 */
class TabIcon(private val kind: Int, private val sizePx: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = -1
    }
    private val path = Path()
    private var p = 0f
    private var anim: ValueAnimator? = null
    private var on: Boolean? = null

    /** Gọi mỗi lần tô lại thanh Tab; trả về true nếu trạng thái chọn vừa đổi. Lần đầu chỉ đặt hình, không chuyển động. */
    fun select(sel: Boolean): Boolean {
        if (on == sel) return false
        val first = on == null
        on = sel
        anim?.cancel()
        val rest = if (kind == 2 && sel) 1f else 0f
        if (first || (!sel && kind != 2)) { p = rest; invalidateSelf(); return true }
        anim = ValueAnimator.ofFloat(if (sel) 0f else p, if (sel) 1f else 0f).apply {
            duration = if (sel) 650L else 220L
            startDelay = if (sel) 90L else 0L          // phóng to trước rồi mới chuyển động
            interpolator = LinearInterpolator()
            addUpdateListener { p = it.animatedValue as Float; invalidateSelf() }
            start()
        }
        return true
    }

    private fun line(c: Canvas, vararg v: Float) {
        path.rewind(); path.moveTo(v[0], v[1])
        var i = 2
        while (i < v.size) { path.lineTo(v[i], v[i + 1]); i += 2 }
        c.drawPath(path, paint)
    }

    override fun draw(c: Canvas) {
        c.save()
        c.translate(bounds.left.toFloat(), bounds.top.toFloat())
        c.scale(bounds.width() / 24f, bounds.height() / 24f)
        when (kind) {
            0 -> for (i in 0..2) {      // các dòng lần lượt chạy ra
                val y = 6f + 6f * i
                val q = if (p == 0f) 1f else ((p - i * 0.2f) / 0.6f).coerceIn(0f, 1f)
                c.drawPoint(4.5f, y, paint)
                if (q > 0f) line(c, 9f, y, 9f + 11f * q, y)
            }
            1 -> {                      // chuông lắc, tắt dần
                val a = sin(p * 6 * PI).toFloat() * 22f * (1f - p)
                c.rotate(a, 12f, 4f)
                path.rewind(); path.moveTo(6f, 16.5f); path.lineTo(6f, 11f)
                path.arcTo(6f, 5f, 18f, 17f, 180f, 180f, false)
                path.lineTo(18f, 16.5f); path.lineTo(19.5f, 18.5f); path.lineTo(4.5f, 18.5f); path.close()
                c.drawPath(path, paint)
                c.drawLine(10f - a / 12f, 21.5f, 14f - a / 12f, 21.5f, paint)
            }
            2 -> {                      // mở phong thư: nắp lật lên, lá thư trồi ra
                c.translate(0f, 2.5f * p)
                c.drawRoundRect(3f, 6f, 21f, 18f, 1.5f, 1.5f, paint)
                line(c, 3.5f, 7.5f, 12f, 13.5f - 12.5f * p, 20.5f, 7.5f)
                if (p > 0f) {
                    line(c, 3.5f, 7.5f, 12f, 13.5f, 20.5f, 7.5f)
                    val top = 10f - 4f * p
                    line(c, 7.5f, 10.3f, 7.5f, top, 16.5f, top, 16.5f, 10.3f)
                }
            }
            else -> {                   // 4 ô bung ra, xoay rồi thu về
                val k = sin(p * PI).toFloat()
                for (i in 0..3) {
                    val x = if (i % 2 == 0) 7.5f else 16.5f
                    val y = if (i < 2) 7.5f else 16.5f
                    c.save()
                    c.translate((x - 12f) * 0.35f * k, (y - 12f) * 0.35f * k)
                    c.rotate(90f * p, x, y)
                    c.drawRect(x - 3f, y - 3f, x + 3f, y + 3f, paint)
                    c.restore()
                }
            }
        }
        c.restore()
    }

    override fun getIntrinsicWidth() = sizePx
    override fun getIntrinsicHeight() = sizePx
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(f: ColorFilter?) { paint.colorFilter = f; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
