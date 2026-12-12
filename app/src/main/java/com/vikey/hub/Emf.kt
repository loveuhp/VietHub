package com.vikey.hub

import android.graphics.*
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Vẽ hình EMF (tập bản ghi GDI hay gặp trong Office) ra PNG. Trả null nếu không vẽ được gì. */
object Emf {
    private class Obj(val kind: Int, val color: Int = 0, val style: Int = 0, val size: Float = 0f, val bold: Boolean = false, val italic: Boolean = false)
    private data class Dc(var pen: Obj, var brush: Obj, var font: Obj, var text: Int, var align: Int, var x: Float, var y: Float,
                          var wox: Float, var woy: Float, var wex: Float, var wey: Float, var vox: Float, var voy: Float, var vex: Float, var vey: Float, var mode: Int, val world: Matrix)

    fun png(data: ByteArray): ByteArray? = try { render(data) } catch (e: Throwable) { null }

    private fun render(data: ByteArray): ByteArray? {
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        if (data.size < 88 || b.getInt(0) != 1) return null
        val bx = b.getInt(8).toFloat(); val by = b.getInt(12).toFloat()
        val bw = b.getInt(16) - bx + 1; val bh = b.getInt(20) - by + 1
        if (bw <= 1 || bh <= 1) return null
        val scale = 2000f / maxOf(bw, bh)
        val bmp = Bitmap.createBitmap(maxOf(1, (bw * scale).toInt()), maxOf(1, (bh * scale).toInt()), Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        var dc = Dc(Obj(1, Color.BLACK), Obj(2, Color.WHITE), Obj(3, size = 12f), Color.BLACK, 0, 0f, 0f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 1f, 1, Matrix())
        val saved = ArrayList<Dc>(); val objs = HashMap<Int, Obj>()
        var path = Path(); var inPath = false; var drawn = 0

        fun int(o: Int) = b.getInt(o).toFloat()
        fun rgb(o: Int): Int { val c = b.getInt(o); return Color.rgb(c and 255, c shr 8 and 255, c shr 16 and 255) }
        fun matrix(o: Int) = Matrix().apply { setValues(floatArrayOf(b.getFloat(o), b.getFloat(o + 8), b.getFloat(o + 16), b.getFloat(o + 4), b.getFloat(o + 12), b.getFloat(o + 20), 0f, 0f, 1f)) }
        fun apply() {
            val m = Matrix(dc.world)
            m.postTranslate(-dc.wox, -dc.woy)
            if ((dc.mode == 7 || dc.mode == 8) && dc.wex != 0f && dc.wey != 0f) m.postScale(dc.vex / dc.wex, dc.vey / dc.wey)
            m.postTranslate(dc.vox - bx, dc.voy - by); m.postScale(scale, scale)
            cv.setMatrix(m)
        }
        fun paint(o: Obj, fill: Boolean) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = o.color; style = if (fill) Paint.Style.FILL else Paint.Style.STROKE; if (!fill) strokeWidth = o.size
        }
        fun show(p: Path, fill: Boolean, stroke: Boolean) {
            apply()
            if (fill && dc.brush.style != 1) { cv.drawPath(p, paint(dc.brush, true)); drawn++ }
            if (stroke && dc.pen.style != 5) { cv.drawPath(p, paint(dc.pen, false)); drawn++ }
        }
        fun shape(fill: Boolean, build: (Path) -> Unit) {
            if (inPath) build(path) else { val p = Path(); build(p); show(p, fill, true) }
        }
        /** 2/3/4/5/6 = bezier, polygon, polyline, bezierTo, polylineTo */
        fun poly(p: Path, type: Int, start: Int, n: Int, short: Boolean) {
            fun px(i: Int) = if (short) b.getShort(start + i * 4).toFloat() else int(start + i * 8)
            fun py(i: Int) = if (short) b.getShort(start + i * 4 + 2).toFloat() else int(start + i * 8 + 4)
            if (n <= 0) return
            var i = 0
            if (type == 5 || type == 6) { if (p.isEmpty) p.moveTo(dc.x, dc.y) } else { p.moveTo(px(0), py(0)); i = 1 }
            if (type == 2 || type == 5) while (i + 2 < n) { p.cubicTo(px(i), py(i), px(i + 1), py(i + 1), px(i + 2), py(i + 2)); i += 3 }
            else while (i < n) { p.lineTo(px(i), py(i)); i++ }
            if (type == 3) p.close()
            dc.x = px(n - 1); dc.y = py(n - 1)
        }
        fun image(o: Int, offBmi: Int, cbBmi: Int, offBits: Int, cbBits: Int, dst: RectF) {
            if (cbBmi <= 0 || cbBits <= 0) return
            val f = ByteBuffer.allocate(14 + cbBmi + cbBits).order(ByteOrder.LITTLE_ENDIAN)
            f.put('B'.code.toByte()).put('M'.code.toByte()).putInt(f.capacity()).putInt(0).putInt(14 + cbBmi)
            f.put(data, o + offBmi, cbBmi).put(data, o + offBits, cbBits)
            val img = BitmapFactory.decodeByteArray(f.array(), 0, f.capacity()) ?: return
            apply(); cv.drawBitmap(img, null, dst, Paint(Paint.FILTER_BITMAP_FLAG)); drawn++
        }

        var o = 0
        while (o + 8 <= data.size) {
            val type = b.getInt(o); val len = b.getInt(o + 4)
            if (len < 8 || o + len > data.size || type == 14) break
            when (type) {
                9 -> { dc.wex = int(o + 8); dc.wey = int(o + 12) }
                10 -> { dc.wox = int(o + 8); dc.woy = int(o + 12) }
                11 -> { dc.vex = int(o + 8); dc.vey = int(o + 12) }
                12 -> { dc.vox = int(o + 8); dc.voy = int(o + 12) }
                17 -> dc.mode = b.getInt(o + 8)
                22 -> dc.align = b.getInt(o + 8)
                24 -> dc.text = rgb(o + 8)
                27 -> { dc.x = int(o + 8); dc.y = int(o + 12); if (inPath) path.moveTo(dc.x, dc.y) }
                54 -> { val x = int(o + 8); val y = int(o + 12); shape(false) { if (it.isEmpty) it.moveTo(dc.x, dc.y); it.lineTo(x, y) }; dc.x = x; dc.y = y }
                33 -> saved.add(dc.copy(world = Matrix(dc.world)))
                34 -> { var k = -b.getInt(o + 8); while (k-- > 0 && saved.isNotEmpty()) dc = saved.removeAt(saved.size - 1) }
                35 -> dc.world.set(matrix(o + 8))
                36 -> when (b.getInt(o + 32)) { 1 -> dc.world.reset(); 2 -> dc.world.preConcat(matrix(o + 8)); 3 -> dc.world.postConcat(matrix(o + 8)); 4 -> dc.world.set(matrix(o + 8)) }
                37 -> {
                    val h = b.getInt(o + 8)
                    val obj = if (h >= 0) objs[h] else when (h and 0x7fffffff) {
                        0 -> Obj(2, Color.WHITE); 1 -> Obj(2, Color.LTGRAY); 2 -> Obj(2, Color.GRAY); 3 -> Obj(2, Color.DKGRAY); 4 -> Obj(2, Color.BLACK)
                        5 -> Obj(2, style = 1); 6 -> Obj(1, Color.WHITE); 7 -> Obj(1, Color.BLACK); 8 -> Obj(1, style = 5); else -> null
                    }
                    if (obj != null) when (obj.kind) { 1 -> dc.pen = obj; 2 -> dc.brush = obj; 3 -> dc.font = obj }
                }
                38 -> objs[b.getInt(o + 8)] = Obj(1, rgb(o + 24), b.getInt(o + 12) and 15, int(o + 16))
                95 -> objs[b.getInt(o + 8)] = Obj(1, rgb(o + 40), b.getInt(o + 28) and 15, int(o + 32))
                39 -> objs[b.getInt(o + 8)] = Obj(2, rgb(o + 16), b.getInt(o + 12))
                82 -> { val h = b.getInt(o + 12); objs[b.getInt(o + 8)] = Obj(3, size = Math.abs(h) * (if (h > 0) 0.85f else 1f), bold = b.getInt(o + 28) >= 600, italic = data[o + 32] != 0.toByte()) }
                40 -> objs.remove(b.getInt(o + 8))
                42 -> shape(true) { it.addOval(RectF(int(o + 8), int(o + 12), int(o + 16), int(o + 20)), Path.Direction.CW) }
                43 -> shape(true) { it.addRect(int(o + 8), int(o + 12), int(o + 16), int(o + 20), Path.Direction.CW) }
                44 -> shape(true) { it.addRoundRect(RectF(int(o + 8), int(o + 12), int(o + 16), int(o + 20)), int(o + 24) / 2, int(o + 28) / 2, Path.Direction.CW) }
                2, 3, 4, 5, 6 -> shape(type == 3) { poly(it, type, o + 28, b.getInt(o + 24), false) }
                85, 86, 87, 88, 89 -> shape(type == 86) { poly(it, type - 83, o + 28, b.getInt(o + 24), true) }
                7, 8, 90, 91 -> {
                    val n = b.getInt(o + 24); val short = type >= 90; val polygon = type == 8 || type == 91
                    var at = o + 32 + n * 4
                    shape(polygon) { p -> for (i in 0 until n) { val c = b.getInt(o + 32 + i * 4); poly(p, if (polygon) 3 else 4, at, c, short); at += c * (if (short) 4 else 8) } }
                }
                59 -> { path = Path(); inPath = true }
                60 -> inPath = false
                61 -> path.close()
                62, 63, 64 -> { show(path, type != 64, type != 62); path = Path() }
                76, 77 -> {
                    val dst = RectF(int(o + 24), int(o + 28), int(o + 24) + int(o + 32), int(o + 28) + int(o + 36))
                    if (b.getInt(o + 84) > 0) image(o, b.getInt(o + 84), b.getInt(o + 88), b.getInt(o + 92), b.getInt(o + 96), dst)
                    else if (b.getInt(o + 40) == 0x00F00021 && dc.brush.style != 1) { apply(); cv.drawRect(dst, paint(dc.brush, true)) }
                }
                81 -> image(o, b.getInt(o + 48), b.getInt(o + 52), b.getInt(o + 56), b.getInt(o + 60), RectF(int(o + 24), int(o + 28), int(o + 24) + int(o + 72), int(o + 28) + int(o + 76)))
                84 -> {
                    val n = b.getInt(o + 44); val options = b.getInt(o + 52); val off = o + b.getInt(o + 48)
                    // options 0x10: chuỗi là chỉ số glyph, không đổi lại thành chữ được
                    if (n > 0 && options and 0x10 == 0 && off + n * 2 <= data.size) {
                        val s = String(data, off, n * 2, Charsets.UTF_16LE)
                        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = dc.text; textSize = dc.font.size
                            typeface = Typeface.create(Typeface.SANS_SERIF, (if (dc.font.bold) 1 else 0) + (if (dc.font.italic) 2 else 0))
                        }
                        val dxAt = o + b.getInt(o + 72); val step = if (options and 0x2000 != 0) 8 else 4
                        if (b.getInt(o + 72) > 0 && dxAt + n * step <= data.size) {
                            var want = 0f; for (i in 0 until n) want += int(dxAt + i * step)
                            val have = p.measureText(s); if (have > 0 && want > 0) p.textScaleX = want / have
                        }
                        val w = p.measureText(s); val cp = dc.align and 1 != 0
                        var x = if (cp) dc.x else int(o + 36); var y = if (cp) dc.y else int(o + 40)
                        if (dc.align and 6 == 6) x -= w / 2 else if (dc.align and 2 != 0) x -= w
                        if (dc.align and 24 != 24) y += if (dc.align and 8 != 0) -p.descent() else -p.ascent()
                        apply(); cv.drawText(s, x, y, p); drawn++
                        if (cp) dc.x += w
                    }
                }
            }
            o += len
        }
        if (drawn == 0) return null
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it); bmp.recycle() }.toByteArray()
    }
}
