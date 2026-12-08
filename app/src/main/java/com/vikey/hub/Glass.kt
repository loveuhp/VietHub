package com.vikey.hub

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Nền "kính lỏng" (Liquid Glass): lớp kính mờ trong, vệt phản chiếu sáng ở nửa trên, bóng nhẹ ở đáy
 * và viền sáng chạy chéo (sáng ở góc trên trái / dưới phải, mờ ở giữa) như mép kính thật.
 * [tint] = 0 là kính trung tính; có màu thì phủ thêm một lớp kính màu với độ đậm [tintStrength] (0..1).
 */
class GlassDrawable(
    private val d: Float, radiusDp: Float,
    private val tint: Int, private val tintStrength: Float, private val dark: Boolean
) : Drawable() {
    private val r = radiusDp * d
    private val path = Path()
    private val box = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tintP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint()
    private val sheen = Paint()
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.8f * d }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.3f * d }
    private var a = 255

    private fun argb(alpha: Int, rgb: Int) = (alpha.coerceIn(0, 255) shl 24) or (rgb and 0xFFFFFF)

    override fun onBoundsChange(b: Rect) {
        val w = b.width().toFloat(); val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        path.reset(); path.addRoundRect(RectF(0f, 0f, w, h), r, r, Path.Direction.CW)

        val neutral = if (dark) 0x3A3A3C else 0xFFFFFF
        val top: Int; val bot: Int
        if (tint == 0) { top = if (dark) 0xB3 else 0xC7; bot = if (dark) 0x8C else 0x99 }
        else { top = if (dark) 0x4D else 0x59; bot = if (dark) 0x38 else 0x40 }
        fill.shader = LinearGradient(0f, 0f, 0f, h, argb(top, neutral), argb(bot, neutral), Shader.TileMode.CLAMP)
        if (tint != 0) tintP.shader = LinearGradient(
            0f, 0f, 0f, h,
            argb((tintStrength * 255).toInt(), tint), argb((tintStrength * 190).toInt(), tint), Shader.TileMode.CLAMP
        )
        shade.shader = LinearGradient(0f, h * 0.6f, 0f, h, 0x00000000, if (dark) 0x33000000 else 0x16000000, Shader.TileMode.CLAMP)
        sheen.shader = LinearGradient(0f, 0f, 0f, h * 0.55f, if (dark) 0x38FFFFFF else 0xA0FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
        edge.color = if (dark) 0x1FFFFFFF else 0x14000000
        rim.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(
                argb(if (dark) 0xA0 else 0xFF, 0xFFFFFF), argb(0x1C, 0xFFFFFF),
                argb(0x1C, 0xFFFFFF), argb(if (dark) 0x5A else 0xD0, 0xFFFFFF)
            ),
            floatArrayOf(0f, 0.35f, 0.65f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun draw(c: Canvas) {
        val b = bounds
        val w = b.width().toFloat(); val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        c.save(); c.translate(b.left.toFloat(), b.top.toFloat())
        fill.alpha = a; tintP.alpha = a; shade.alpha = a; sheen.alpha = a; edge.alpha = a; rim.alpha = a
        c.drawPath(path, fill)
        if (tint != 0) c.drawPath(path, tintP)
        c.save(); c.clipPath(path)
        c.drawRect(0f, 0f, w, h, shade)
        c.drawRect(0f, 0f, w, h * 0.55f, sheen)
        c.restore()
        box.set(0.4f * d, 0.4f * d, w - 0.4f * d, h - 0.4f * d)
        c.drawRoundRect(box, r, r, edge)
        box.set(1f * d, 1f * d, w - 1f * d, h - 1f * d)
        c.drawRoundRect(box, (r - d).coerceAtLeast(0f), (r - d).coerceAtLeast(0f), rim)
        c.restore()
    }

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, r)
        outline.setAlpha(0.5f)   // nền trong suốt nên bóng đổ nhẹ hơn
    }

    override fun setAlpha(alpha: Int) { a = alpha; invalidateSelf() }
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * "Giọt kính" mềm của ô đang chọn (như thanh tab iOS 26): khối bo tròn hết cỡ, màu [tint], rìa nhoè dần ra ngoài,
 * tâm đậm nhất ([strength] = độ đặc ở tâm, 0..1) và một vệt sáng mờ ở nửa trên. Vẽ bằng nhiều lớp mỏng chồng nhau nên không cần blur.
 */
class BlobDrawable(
    private val d: Float, private val tint: Int, private val strength: Float, private val dark: Boolean,
    private val coreDp: Float = 8f
) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private var a = 255
    private val layers = 7

    override fun draw(c: Canvas) {
        val b = bounds
        val w = b.width().toFloat(); val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        c.save(); c.translate(b.left.toFloat(), b.top.toFloat())
        val per = 1f - Math.pow((1f - strength.coerceIn(0f, 0.95f)).toDouble(), 1.0 / layers).toFloat()
        val core = coreDp * d
        val step = Math.min(1.25f * d, core / (layers - 1))
        p.color = tint
        for (k in 0 until layers) {             // k = 0: lớp ngoài cùng, mỏng nhất
            val inset = core - (layers - 1 - k) * step
            box.set(inset, inset, w - inset, h - inset)
            if (box.width() <= 0f || box.height() <= 0f) continue
            p.alpha = ((per * 255f) * a / 255f).toInt()
            val r = box.height() / 2f
            c.drawRoundRect(box, r, r, p)
        }
        // vệt sáng mờ ở nửa trên lõi
        box.set(core, core, w - core, h - core)
        val r = box.height() / 2f
        sheen.shader = LinearGradient(
            0f, box.top, 0f, box.bottom,
            (((if (dark) 0x26 else 0x7A) * a / 255) shl 24) or 0xFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
        )
        c.drawRoundRect(box, r, r, sheen)
        c.restore()
    }

    override fun setAlpha(alpha: Int) { a = alpha; invalidateSelf() }
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
