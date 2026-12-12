package com.vikey.hub

import android.text.TextUtils
import java.util.TreeMap

/** Xem nhanh Word / Excel / PowerPoint đời cũ (.doc, .xls, .ppt): lấy chữ và giá trị ô, không giữ định dạng. */
object OfficeLegacy {
    private fun esc(s: String) = TextUtils.htmlEncode(s)
    private fun ByteArray.u8(o: Int) = this[o].toInt() and 0xFF
    private fun ByteArray.u16(o: Int) = u8(o) or (u8(o + 1) shl 8)
    private fun ByteArray.i32(o: Int) = u16(o) or (u16(o + 2) shl 16)
    private val cp1252 = charset("windows-1252")

    // ---------------- Word 97-2003 ----------------
    fun doc(ole: Ole): String {
        val wd = ole.stream("WordDocument") ?: throw IllegalStateException("thiếu WordDocument")
        val tbl = ole.stream(if ((wd.u16(0x0A) and 0x0200) != 0) "1Table" else "0Table") ?: throw IllegalStateException("thiếu bảng")
        val ccpText = wd.i32(0x4C); val fcClx = wd.i32(0x1A2); val lcbClx = wd.i32(0x1A6)
        var p = fcClx; val end = minOf(tbl.size, fcClx + lcbClx)
        while (p < end && tbl.u8(p) == 1) p += 3 + tbl.u16(p + 1)
        if (p >= end || tbl.u8(p) != 2) throw IllegalStateException("không đọc được cấu trúc văn bản")
        val lcb = tbl.i32(p + 1); val plc = p + 5; val n = (lcb - 4) / 12
        val raw = StringBuilder()
        for (i in 0 until n) {
            if (raw.length >= ccpText) break
            val cpA = tbl.i32(plc + 4 * i); val cpB = tbl.i32(plc + 4 * (i + 1))
            val fc = tbl.i32(plc + 4 * (n + 1) + 8 * i + 2)
            val len = (cpB - cpA).coerceAtLeast(0)
            if ((fc and 0x40000000) != 0) {
                val off = (fc and 0x3FFFFFFF) / 2
                if (off + len <= wd.size) raw.append(String(wd, off, len, cp1252))
            } else if (fc + len * 2 <= wd.size) raw.append(String(wd, fc, len * 2, Charsets.UTF_16LE))
        }
        if (raw.length > ccpText && ccpText > 0) raw.setLength(ccpText)
        // bỏ mã trường (field), giữ kết quả hiển thị
        val sb = StringBuilder(); val stack = ArrayList<Boolean>()   // true = đang ở phần lệnh (ẩn)
        for (ch in raw) {
            val hidden = stack.any { it }
            when (ch.code) {
                0x13 -> stack.add(true)
                0x14 -> if (stack.isNotEmpty()) stack[stack.size - 1] = false
                0x15 -> if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
                else -> if (!hidden) when {
                    ch == '\r' || ch == '\u0007' || ch == '\t' -> sb.append(ch)
                    ch == '\u000B' || ch == '\u000C' -> sb.append('\n')
                    ch.code >= 0x20 -> sb.append(ch)
                }
            }
        }
        val out = StringBuilder()
        var inTable = false; var row = ArrayList<String>(); var prevCols = 0
        fun flushRow() { out.append("<tr>"); row.forEach { out.append("<td>").append(it).append("</td>") }; out.append("</tr>"); prevCols = row.size; row = ArrayList() }
        fun closeTable() { if (inTable) { if (row.isNotEmpty()) flushRow(); out.append("</table>"); inTable = false; prevCols = 0 } }
        for (chunk in sb.toString().split('\r')) {
            if (out.length > 3_000_000) { out.append("<p class=\"note\">… Tệp dài, chỉ hiện phần đầu.</p>"); break }
            if (chunk.contains('\u0007')) {
                if (!inTable) { out.append("<table>"); inTable = true }
                val toks = chunk.split('\u0007')
                for (k in 0 until toks.size - 1) {
                    val t = toks[k]
                    // ô trống liền sau một ô là dấu hết hàng (nếu đã đủ số cột của hàng trước), không thì là ô trống thật
                    if (t.isEmpty() && row.isNotEmpty() && (prevCols == 0 || row.size >= prevCols)) flushRow()
                    else row.add(esc(t).replace("\n", "<br>"))
                }
            } else {
                closeTable()
                out.append(if (chunk.isBlank()) "<p>&nbsp;</p>" else "<p>" + esc(chunk).replace("\n", "<br>") + "</p>")
            }
        }
        closeTable()
        out.append("<p class=\"note\">Bản xem nhanh tệp Word đời cũ (.doc): chỉ hiện chữ và bảng, không có ảnh hay định dạng.</p>")
        return out.toString()
    }

    // ---------------- Excel 97-2003 ----------------
    private class Chunks(val c: List<ByteArray>) {
        var ci = 0; var pos = 0
        fun u8(): Int {
            while (ci < c.size && pos >= c[ci].size) { ci++; pos = 0 }
            if (ci >= c.size) throw java.io.EOFException()
            return c[ci][pos++].toInt() and 0xFF
        }
        fun u16() = u8() or (u8() shl 8)
        fun i32() = u16() or (u16() shl 16)
    }

    private fun parseSst(chunks: List<ByteArray>, out: MutableList<String>) {
        val r = Chunks(chunks)
        try {
            r.i32(); val unique = r.i32()
            for (n in 0 until minOf(unique, 200_000)) {
                val cch = r.u16(); val fl = r.u8()
                var wide = (fl and 1) != 0
                val runs = if ((fl and 8) != 0) r.u16() else 0
                val ext = if ((fl and 4) != 0) r.i32() else 0
                val sb = StringBuilder()
                for (k in 0 until cch) {
                    if (r.ci < r.c.size && r.pos >= r.c[r.ci].size && r.ci + 1 < r.c.size) { r.ci++; r.pos = 0; wide = (r.u8() and 1) != 0 }
                    sb.append(if (wide) r.u16().toChar() else r.u8().toChar())
                }
                for (k in 0 until runs * 4 + ext) r.u8()
                out.add(sb.toString())
            }
        } catch (e: Exception) { }
    }

    private fun biffStr(b: ByteArray, off: Int, cch: Int, wide: Boolean): String =
        if (off + (if (wide) cch * 2 else cch) > b.size) "" else if (wide) String(b, off, cch * 2, Charsets.UTF_16LE) else String(b, off, cch, cp1252)

    private fun rk(v: Int): Double {
        val d = if ((v and 2) != 0) (v shr 2).toDouble() else java.lang.Double.longBitsToDouble((v.toLong() and 0xFFFFFFFCL) shl 32)
        return if ((v and 1) != 0) d / 100.0 else d
    }

    fun xls(ole: Ole): String {
        val wb = ole.stream("Workbook") ?: ole.stream("Book") ?: throw IllegalStateException("thiếu Workbook")
        val sst = ArrayList<String>(); val sheets = ArrayList<Triple<String, Int, Int>>()
        val xfFmt = ArrayList<Int>(); val fmts = HashMap<Int, String>()
        var p = 0
        glob@ while (p + 4 <= wb.size) {
            val t = wb.u16(p); val l = wb.u16(p + 2); val d = p + 4
            if (d + l > wb.size) break
            when (t) {
                0x00FC -> {
                    val chunks = ArrayList<ByteArray>(); chunks.add(wb.copyOfRange(d, d + l)); var q = d + l
                    while (q + 4 <= wb.size && wb.u16(q) == 0x3C) { val cl = wb.u16(q + 2); if (q + 4 + cl > wb.size) break; chunks.add(wb.copyOfRange(q + 4, q + 4 + cl)); q += 4 + cl }
                    parseSst(chunks, sst); p = q; continue@glob
                }
                0x0085 -> if (l >= 8) {
                    val cch = wb.u8(d + 6); val wide = (wb.u8(d + 7) and 1) != 0
                    sheets.add(Triple(biffStr(wb, d + 8, cch, wide), wb.i32(d), wb.u8(d + 5)))
                }
                0x041E -> if (l >= 5) fmts[wb.u16(d)] = biffStr(wb, d + 5, wb.u16(d + 2), (wb.u8(d + 4) and 1) != 0)
                0x00E0 -> if (l >= 4) xfFmt.add(wb.u16(d + 2))
                0x000A -> break@glob
            }
            p = d + l
        }
        val isDateFmt = BooleanArray(xfFmt.size) { i ->
            val id = xfFmt[i]
            val code = fmts[id]?.lowercase()?.replace(Regex("\"[^\"]*\"|\\[[^\\]]*\\]"), "")
            id in 14..22 || id in 45..47 || (code != null && Regex("[dmyh]").containsMatchIn(code) && !code.contains("0") && !code.contains("#"))
        }
        val out = StringBuilder()
        var shown = 0
        for ((name, off, type) in sheets) {
            if (type != 0 || off < 0 || off >= wb.size) continue
            if (shown >= 20) { out.append("<p class=\"note\">… chỉ hiện 20 trang tính đầu.</p>"); break }
            shown++
            val grid = TreeMap<Int, TreeMap<Int, Pair<String, Boolean>>>()
            var depth = 0; var q = off; var fRow = -1; var fCol = -1
            fun put(r: Int, c: Int, txt: String, isNum: Boolean) { if (txt.isNotEmpty() && r < 1500 && c < 40) grid.getOrPut(r) { TreeMap() }[c] = txt to isNum }
            fun numCell(r: Int, c: Int, xf: Int, v: Double) {
                if (xf in isDateFmt.indices && isDateFmt[xf]) put(r, c, OfficeHtml.dateStr(v.toString()), false) else put(r, c, OfficeHtml.num(v.toString()), true)
            }
            rec@ while (q + 4 <= wb.size) {
                val t = wb.u16(q); val l = wb.u16(q + 2); val d = q + 4
                if (d + l > wb.size) break
                when (t) {
                    0x0809 -> depth++
                    0x000A -> { depth--; if (depth <= 0) break@rec }
                    0x00FD -> if (l >= 10) { val i = wb.i32(d + 6); put(wb.u16(d), wb.u16(d + 2), sst.getOrNull(i).orEmpty(), false) }
                    0x0203 -> if (l >= 14) numCell(wb.u16(d), wb.u16(d + 2), wb.u16(d + 4), java.lang.Double.longBitsToDouble((wb.i32(d + 10).toLong() shl 32) or (wb.i32(d + 6).toLong() and 0xFFFFFFFFL)))
                    0x027E -> if (l >= 10) numCell(wb.u16(d), wb.u16(d + 2), wb.u16(d + 4), rk(wb.i32(d + 6)))
                    0x00BD -> if (l >= 6) {
                        val r = wb.u16(d); val c0 = wb.u16(d + 2); val cn = (l - 6) / 6
                        for (k in 0 until cn) numCell(r, c0 + k, wb.u16(d + 4 + k * 6), rk(wb.i32(d + 6 + k * 6)))
                    }
                    0x0204 -> if (l >= 8) { val cch = wb.u16(d + 6); put(wb.u16(d), wb.u16(d + 2), biffStr(wb, d + 9, cch, (wb.u8(d + 8) and 1) != 0), false) }
                    0x0205 -> if (l >= 8) { val r = wb.u16(d); val c = wb.u16(d + 2); if (wb.u8(d + 7) == 0) put(r, c, if (wb.u8(d + 6) != 0) "TRUE" else "FALSE", false) else put(r, c, "#ERR", false) }
                    0x0006 -> if (l >= 20) {
                        val r = wb.u16(d); val c = wb.u16(d + 2)
                        if (wb.u16(d + 12) == 0xFFFF) {
                            when (wb.u8(d + 6)) { 0 -> { fRow = r; fCol = c }; 1 -> put(r, c, if (wb.u8(d + 8) != 0) "TRUE" else "FALSE", false); else -> put(r, c, "#ERR", false) }
                        } else numCell(r, c, wb.u16(d + 4), java.lang.Double.longBitsToDouble((wb.i32(d + 10).toLong() shl 32) or (wb.i32(d + 6).toLong() and 0xFFFFFFFFL)))
                    }
                    0x0207 -> if (fRow >= 0 && l >= 3) { val cch = wb.u16(d); put(fRow, fCol, biffStr(wb, d + 3, cch, (wb.u8(d + 2) and 1) != 0), false); fRow = -1 }
                }
                q = d + l
            }
            OfficeHtml.renderGrid(out, name, grid)
        }
        out.append("<p class=\"note\">Bản xem nhanh tệp Excel đời cũ (.xls): chỉ hiện giá trị ô, không có công thức, màu hay biểu đồ.</p>")
        return out.toString()
    }

    // ---------------- PowerPoint 97-2003 ----------------
    fun ppt(ole: Ole): String {
        val s = ole.stream("PowerPoint Document") ?: throw IllegalStateException("thiếu PowerPoint Document")
        val slides = ArrayList<StringBuilder>()
        var cur: StringBuilder? = null
        var titleNext = false
        fun text(t: String, title: Boolean) {
            val b = cur ?: return
            for (line in t.split('\r', '\u000B', '\n')) if (line.isNotBlank()) b.append(if (title) "<div class=\"st\">" else "<p>").append(esc(line)).append(if (title) "</div>" else "</p>")
        }
        fun walk(start: Int, end: Int, inSlide: Boolean) {
            var o = start
            while (o + 8 <= end) {
                val ver = s.u16(o) and 0xF; val type = s.u16(o + 2); val len = s.i32(o + 4)
                val body = o + 8
                if (len < 0 || body + len > end) return
                when {
                    type == 0x03EE && ver == 0xF -> { val b = StringBuilder(); slides.add(b); cur = b; titleNext = false; walk(body, body + len, true); cur = null }
                    type == 0x03F0 || type == 0x03F8 -> {}   // trang ghi chú và trang mẫu: bỏ qua
                    type == 0x0F9F && len >= 4 -> titleNext = s.i32(body).let { it == 0 || it == 6 }
                    type == 0x0FA0 && inSlide -> { text(String(s, body, len and 1.inv(), Charsets.UTF_16LE), titleNext); titleNext = false }
                    type == 0x0FA8 && inSlide -> { text(String(s, body, len, cp1252), titleNext); titleNext = false }
                    ver == 0xF -> walk(body, body + len, inSlide)
                }
                o = body + len
            }
        }
        walk(0, s.size, false)
        val out = StringBuilder()
        if (slides.isEmpty()) out.append("<p>(Không đọc được chữ trong tệp)</p>")
        for ((i, b) in slides.withIndex()) {
            if (i >= 100) { out.append("<p class=\"note\">… chỉ hiện 100 slide đầu.</p>"); break }
            out.append("<div class=\"slide\"><div class=\"sn\">Slide ").append(i + 1).append("</div>").append(b).append("</div>")
        }
        out.append("<p class=\"note\">Bản xem nhanh tệp PowerPoint đời cũ (.ppt): chỉ hiện chữ, không có hình, bảng hay hiệu ứng.</p>")
        return out.toString()
    }
}
