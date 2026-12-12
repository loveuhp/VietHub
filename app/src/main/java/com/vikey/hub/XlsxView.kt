package com.vikey.hub

import org.xmlpull.v1.XmlPullParser
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.zip.ZipFile

/**
 * Xem nhanh Excel (.xlsx) giữ định dạng chính của tệp: độ rộng cột, chiều cao dòng, ô gộp, chữ đậm / nghiêng / màu / cỡ chữ,
 * màu nền, viền, căn lề, xuống dòng trong ô, định dạng số (nghìn, thập phân, %) và ngày. Không có công thức, hình ảnh hay biểu đồ.
 */
object XlsxView {
    private class Font { var b = false; var i = false; var u = false; var color: String? = null; var sz = 11.0; var name: String? = null }
    private class Xf(val numFmt: Int, val font: Int, val fill: Int, val border: Int) { var h = "general"; var v = ""; var wrap = false; var indent = 0 }
    private class Cell(val text: String, val isNum: Boolean, val s: Int)

    private val INDEXED = mapOf(8 to "000000", 9 to "FFFFFF", 10 to "FF0000", 11 to "00FF00", 12 to "0000FF", 13 to "FFFF00", 14 to "FF00FF", 15 to "00FFFF",
        16 to "800000", 17 to "008000", 18 to "000080", 19 to "808000", 20 to "800080", 21 to "008080", 22 to "C0C0C0", 23 to "808080",
        43 to "FFFFCC", 44 to "CCFFFF", 45 to "660066", 46 to "FF8080", 47 to "0066CC", 48 to "CCCCFF", 51 to "99CCFF", 52 to "FF99CC", 53 to "CC99FF", 54 to "FFCC99", 55 to "3366FF", 56 to "33CCCC", 57 to "99CC00", 58 to "FFCC00", 59 to "FF9900", 60 to "FF6600", 61 to "666699", 62 to "969696", 63 to "003366", 64 to "000000")
    private val BUILTIN = mapOf(1 to "0", 2 to "0.00", 3 to "#,##0", 4 to "#,##0.00", 9 to "0%", 10 to "0.00%", 37 to "#,##0;-#,##0", 38 to "#,##0;-#,##0", 39 to "#,##0.00;-#,##0.00", 40 to "#,##0.00;-#,##0.00",
        41 to "#,##0", 42 to "#,##0", 43 to "#,##0.00", 44 to "#,##0.00")

    internal fun tintHex(hex: String, t: Double): String = tint(hex, t) ?: hex

    private fun tint(hex: String?, t: Double): String? {
        if (hex == null || t == 0.0) return hex
        val r = hex.substring(1, 3).toInt(16) / 255.0; val g = hex.substring(3, 5).toInt(16) / 255.0; val b = hex.substring(5, 7).toInt(16) / 255.0
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b); var l = (mx + mn) / 2; var h = 0.0; var s = 0.0
        if (mx != mn) {
            val d = mx - mn; s = if (l > 0.5) d / (2 - mx - mn) else d / (mx + mn)
            h = when (mx) { r -> (g - b) / d + (if (g < b) 6 else 0); g -> (b - r) / d + 2; else -> (r - g) / d + 4 } / 6
        }
        l = if (t < 0) l * (1 + t) else l * (1 - t) + t
        fun hue(p: Double, q: Double, tt0: Double): Double { var tt = tt0; if (tt < 0) tt += 1; if (tt > 1) tt -= 1
            return if (tt < 1.0 / 6) p + (q - p) * 6 * tt else if (tt < 0.5) q else if (tt < 2.0 / 3) p + (q - p) * (2.0 / 3 - tt) * 6 else p }
        val rr: Double; val gg: Double; val bb: Double
        if (s == 0.0) { rr = l; gg = l; bb = l } else {
            val q = if (l < 0.5) l * (1 + s) else l + s - l * s; val p = 2 * l - q
            rr = hue(p, q, h + 1.0 / 3); gg = hue(p, q, h); bb = hue(p, q, h - 1.0 / 3)
        }
        fun c(x: Double) = "%02X".format((x * 255).toInt().coerceIn(0, 255))
        return "#" + c(rr) + c(gg) + c(bb)
    }

    private fun borderCss(style: String?, color: String?): String? {
        if (style == null || style == "none") return null
        val w = when (style) { "medium", "mediumDashed", "mediumDashDot", "mediumDashDotDot", "slantDashDot" -> 2; "thick" -> 3; "double" -> 3; else -> 1 }
        val k = if (style.contains("ash", true)) "dashed" else if (style == "dotted" || style == "hair") "dotted" else if (style == "double") "double" else "solid"
        return w.toString() + "px " + k + " " + (color ?: "#000000")
    }

    // ----- định dạng số / ngày -----
    private fun isDateCode(id: Int, code: String?): Boolean {
        if (id in 14..22 || id in 45..47) return true
        val c = code?.lowercase()?.replace(Regex("\"[^\"]*\"|\\[[^\\]]*\\]|\\\\."), "") ?: return false
        return Regex("[dmyh]").containsMatchIn(c) && !c.contains("0") && !c.contains("#") && !c.contains("general")
    }

    private fun dateText(v: String, id: Int, code: String?): String {
        val c = (code ?: "").lowercase()
        val time = id in 18..21 || id in 45..47 || (c.contains("h") && !c.contains("d") && !c.contains("y"))
        val both = id == 22 || (c.contains("h") && (c.contains("d") || c.contains("y")))
        val my = code != null && !c.contains("d") && c.contains("y")
        val s = OfficeHtml.dateStr(v)   // dd/MM/yyyy, dd/MM/yyyy HH:mm hoặc HH:mm theo giá trị
        return when {
            time -> if (s.contains(' ')) s.substringAfter(' ') else if (s.contains(':')) s else s
            both -> s
            my -> if (s.length >= 10) s.substring(3, 10) else s
            else -> if (s.contains(' ')) s.substringBefore(' ') else s
        }
    }

    private fun formatNum(d: Double, code: String): String {
        val secs = code.split(';')
        val sec = if (d < 0 && secs.size > 1) secs[1] else if (d == 0.0 && secs.size > 2) secs[2] else secs[0]
        if (sec.isEmpty()) return ""
        val absOnly = secs.size > 1 && d < 0
        // gỡ [màu], _x, *x; giữ chữ trong "…" và ký tự sau \
        val sb = StringBuilder(); var i = 0
        while (i < sec.length) {
            val ch = sec[i]
            when {
                ch == '"' -> { val e = sec.indexOf('"', i + 1).let { if (it < 0) sec.length else it }; for (x in sec.substring(i + 1, e)) sb.append(if (x in "#0?.,%") '\u0001' else x); i = e }
                ch == '\\' && i + 1 < sec.length -> { sb.append(sec[i + 1]); i++ }
                ch == '[' -> { val e = sec.indexOf(']', i); i = if (e < 0) sec.length else e }
                ch == '_' || ch == '*' -> i++
                else -> sb.append(ch)
            }
            i++
        }
        val s = sb.toString()
        val first = s.indexOfFirst { it == '#' || it == '0' || it == '?' }
        if (first < 0) return s.replace("\u0001", "")
        val last = s.indexOfLast { it == '#' || it == '0' || it == '?' }
        val core = s.substring(first, last + 1)
        val prefix = s.substring(0, first).replace("\u0001", ""); val suffix = s.substring(last + 1).replace("\u0001", "")
        val pct = s.contains('%')
        val dot = core.indexOf('.')
        val intPart = if (dot >= 0) core.substring(0, dot) else core
        val fracPart = if (dot >= 0) core.substring(dot + 1) else ""
        val dec = fracPart.count { it == '0' || it == '#' || it == '?' }
        val reqZeros = fracPart.count { it == '0' }
        var x = if (pct) d * 100 else d
        if (absOnly || (secs.size == 1 && x < 0)) { /* dấu trừ xử lý bên dưới */ }
        val neg = x < 0 && !absOnly
        val bd = BigDecimal(Math.abs(x).toString()).setScale(dec, RoundingMode.HALF_UP)
        var ip = bd.toBigInteger().toString()
        val minInt = intPart.count { it == '0' }
        while (ip.length < minInt) ip = "0$ip"
        if (intPart.contains(',')) ip = ip.reversed().chunked(3).joinToString(",").reversed()
        var fp = if (dec > 0) bd.toPlainString().substringAfter('.', "") else ""
        while (fp.length > reqZeros && fp.endsWith("0")) fp = fp.dropLast(1)
        val body = if (fp.isEmpty()) ip else "$ip.$fp"
        return (if (neg) "-" else "") + prefix + body + suffix
    }

    fun render(z: ZipFile): String {
        // ---- giao diện màu của tệp (theme) ----
        var theme = listOf("FFFFFF", "000000", "E7E6E6", "44546A", "4472C4", "ED7D31", "A5A5A5", "FFC000", "5B9BD5", "70AD47")
        OfficeHtml.parser(z, "xl/theme/theme1.xml")?.let { p ->
            val m = HashMap<String, String>(); var cur = ""
            while (p.next() != XmlPullParser.END_DOCUMENT) if (p.eventType == XmlPullParser.START_TAG) {
                val n = OfficeHtml.ln(p)
                if (n in setOf("dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6")) cur = n
                else if (cur.isNotEmpty() && n == "sysClr") { OfficeHtml.at(p, "lastClr")?.let { m[cur] = it }; cur = "" }
                else if (cur.isNotEmpty() && n == "srgbClr") { OfficeHtml.at(p, "val")?.let { m[cur] = it }; cur = "" }
            }
            if (m.size >= 10) theme = listOf("lt1", "dk1", "lt2", "dk2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6").map { m[it] ?: "000000" }
        }
        fun colorOf(p: XmlPullParser): String? {
            if (OfficeHtml.at(p, "auto") == "1") return null
            OfficeHtml.at(p, "rgb")?.let { if (it.length >= 6) return "#" + it.takeLast(6) }
            OfficeHtml.at(p, "theme")?.toIntOrNull()?.let { return tint("#" + theme.getOrElse(it) { "000000" }, OfficeHtml.at(p, "tint")?.toDoubleOrNull() ?: 0.0) }
            OfficeHtml.at(p, "indexed")?.toIntOrNull()?.let { return INDEXED[it]?.let { c -> "#$c" } }
            return null
        }

        // ---- kiểu ô ----
        val fonts = ArrayList<Font>(); val fills = ArrayList<String?>(); val borders = ArrayList<Array<String?>>(); val xfs = ArrayList<Xf>()
        val custom = HashMap<Int, String>()
        OfficeHtml.parser(z, "xl/styles.xml")?.let { p ->
            var sec = ""; var curFont: Font? = null; var curFill: String? = null; var pType = ""
            var curBorder: Array<String?>? = null; var side = -1; var sStyle: String? = null; var sColor: String? = null
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                val n = OfficeHtml.ln(p)
                if (p.eventType == XmlPullParser.START_TAG) when (n) {
                    "numFmt" -> custom[OfficeHtml.at(p, "numFmtId")?.toIntOrNull() ?: -1] = OfficeHtml.at(p, "formatCode").orEmpty()
                    "fonts", "fills", "borders", "cellXfs", "cellStyleXfs", "dxfs" -> sec = n
                    "font" -> if (sec == "fonts") curFont = Font()
                    "b" -> if (sec == "fonts") curFont?.b = OfficeHtml.at(p, "val") !in setOf("0", "false")
                    "i" -> if (sec == "fonts") curFont?.i = OfficeHtml.at(p, "val") !in setOf("0", "false")
                    "u" -> if (sec == "fonts") curFont?.u = OfficeHtml.at(p, "val") != "none"
                    "sz" -> if (sec == "fonts") curFont?.sz = OfficeHtml.at(p, "val")?.toDoubleOrNull() ?: 11.0
                    "name" -> if (sec == "fonts") curFont?.name = OfficeHtml.at(p, "val")
                    "color" -> if (sec == "fonts") curFont?.color = colorOf(p) else if (sec == "borders" && side >= 0) sColor = colorOf(p)
                    "fill" -> if (sec == "fills") { curFill = null; pType = "" }
                    "patternFill" -> if (sec == "fills") pType = OfficeHtml.at(p, "patternType").orEmpty()
                    "fgColor" -> if (sec == "fills" && pType == "solid") curFill = colorOf(p)
                    "border" -> if (sec == "borders") curBorder = arrayOfNulls(4)
                    "left", "right", "top", "bottom" -> if (sec == "borders" && curBorder != null) { side = listOf("left", "right", "top", "bottom").indexOf(n); sStyle = OfficeHtml.at(p, "style"); sColor = null }
                    "xf" -> if (sec == "cellXfs") xfs.add(Xf(OfficeHtml.at(p, "numFmtId")?.toIntOrNull() ?: 0, OfficeHtml.at(p, "fontId")?.toIntOrNull() ?: 0, OfficeHtml.at(p, "fillId")?.toIntOrNull() ?: 0, OfficeHtml.at(p, "borderId")?.toIntOrNull() ?: 0))
                    "alignment" -> if (sec == "cellXfs") xfs.lastOrNull()?.let {
                        it.h = OfficeHtml.at(p, "horizontal") ?: "general"; it.v = OfficeHtml.at(p, "vertical").orEmpty()
                        it.wrap = OfficeHtml.at(p, "wrapText") in setOf("1", "true"); it.indent = OfficeHtml.at(p, "indent")?.toIntOrNull() ?: 0
                    }
                } else if (p.eventType == XmlPullParser.END_TAG) when (n) {
                    "font" -> if (sec == "fonts") { fonts.add(curFont ?: Font()); curFont = null }
                    "fill" -> if (sec == "fills") fills.add(curFill)
                    "left", "right", "top", "bottom" -> if (sec == "borders" && side >= 0) { curBorder?.set(side, borderCss(sStyle, sColor)); side = -1 }
                    "border" -> if (sec == "borders") { borders.add(curBorder ?: arrayOfNulls(4)); curBorder = null }
                    "fonts", "fills", "borders", "cellXfs", "cellStyleXfs", "dxfs" -> sec = ""
                }
            }
        }
        if (xfs.isEmpty()) xfs.add(Xf(0, 0, 0, 0))
        fun xfAt(i: Int) = xfs.getOrNull(i) ?: xfs[0]
        fun codeOf(id: Int) = custom[id] ?: BUILTIN[id]
        fun decorated(x: Xf) = (fills.getOrNull(x.fill) != null) || (borders.getOrNull(x.border)?.any { it != null } == true)
        fun cssOf(x: Xf): String {
            val sb = StringBuilder()
            val f = fonts.getOrNull(x.font)
            if (f != null) {
                if (f.b) sb.append("font-weight:700;"); if (f.i) sb.append("font-style:italic;"); if (f.u) sb.append("text-decoration:underline;")
                if (Math.abs(f.sz - 11.0) > 0.1) sb.append("font-size:").append("%.1f".format(java.util.Locale.US, f.sz * 96 / 72)).append("px;")
                f.color?.let { sb.append("color:").append(it).append(";") }
                f.name?.let { if (!it.equals("Calibri", true)) sb.append("font-family:'").append(it.replace("'", "")).append("',Calibri,Arial,sans-serif;") }
            }
            fills.getOrNull(x.fill)?.let { sb.append("background:").append(it).append(";") }
            borders.getOrNull(x.border)?.let { b ->
                listOf("left", "right", "top", "bottom").forEachIndexed { k, side -> b[k]?.let { sb.append("border-").append(side).append(":").append(it).append(";") } }
            }
            when (x.h) { "left" -> sb.append("text-align:left;"); "center", "centerContinuous" -> sb.append("text-align:center;"); "right" -> sb.append("text-align:right;"); "justify" -> sb.append("text-align:justify;") }
            when (x.v) { "top" -> sb.append("vertical-align:top;"); "center" -> sb.append("vertical-align:middle;") }
            if (x.wrap) sb.append("white-space:normal;word-wrap:break-word;")
            if (x.indent > 0) sb.append("padding-left:").append(3 + x.indent * 9).append("px;")
            return sb.toString()
        }
        fun cellText(v: String, x: Xf): Pair<String, Boolean> {
            val code = codeOf(x.numFmt)
            if (isDateCode(x.numFmt, code)) return dateText(v, x.numFmt, code) to false
            val d = v.toDoubleOrNull() ?: return v to false
            if (code == null || code.equals("General", true)) return OfficeHtml.num(v) to true
            return try { formatNum(d, code) to true } catch (e: Exception) { OfficeHtml.num(v) to true }
        }

        // ---- chuỗi dùng chung ----
        val shared = ArrayList<String>()
        OfficeHtml.parser(z, "xl/sharedStrings.xml")?.let { p ->
            val sb = StringBuilder(); var inSi = false; var inT = false; var inPh = 0
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (OfficeHtml.ln(p)) { "si" -> { inSi = true; sb.setLength(0) }; "rPh" -> inPh++; "t" -> inT = true }
                    XmlPullParser.TEXT -> if (inSi && inT && inPh == 0) sb.append(p.text)
                    XmlPullParser.END_TAG -> when (OfficeHtml.ln(p)) { "t" -> inT = false; "rPh" -> inPh--; "si" -> { inSi = false; shared.add(sb.toString()) } }
                }
            }
        }
        // ---- danh sách trang tính ----
        val wrel = OfficeHtml.rels(z, "xl/_rels/workbook.xml.rels")
        val sheets = ArrayList<Pair<String, String>>()
        OfficeHtml.parser(z, "xl/workbook.xml")?.let { p ->
            while (p.next() != XmlPullParser.END_DOCUMENT) if (p.eventType == XmlPullParser.START_TAG && OfficeHtml.ln(p) == "sheet") {
                val t = wrel[OfficeHtml.at(p, "id") ?: ""] ?: continue
                sheets.add((OfficeHtml.at(p, "name") ?: "Sheet") to OfficeHtml.resolve("xl", t))
            }
        }
        if (sheets.isEmpty()) {
            z.entries().asSequence().map { it.name }.filter { Regex("xl/worksheets/sheet\\d+\\.xml").matches(it) }
                .sortedBy { it.filter { c -> c.isDigit() }.toInt() }.forEachIndexed { i, n -> sheets.add("Trang " + (i + 1) to n) }
        }

        val out = StringBuilder(); val usedXf = LinkedHashSet<Int>()
        var shown = 0
        for ((idx, sh) in sheets.withIndex()) {
            if (shown >= 20) { out.append("<p class=\"note\">… chỉ hiện 20 trang tính đầu.</p>"); break }
            val path = if (z.getEntry(sh.second) != null) sh.second else "xl/worksheets/sheet" + (idx + 1) + ".xml"
            val p = OfficeHtml.parser(z, path) ?: continue
            shown++
            val cells = HashMap<Long, Cell>(); var maxR = -1; var maxC = -1
            val colW = HashMap<Int, Double>(); val colHide = HashSet<Int>(); var defW = 8.43
            val rowH = HashMap<Int, Double>(); val rowHide = HashSet<Int>()
            val span = HashMap<Long, IntArray>(); val covered = HashSet<Long>()
            var rowIdx = 0; var rowAuto = 0
            var ref = ""; var t = ""; var s = 0; var v = ""; var inV = false; var inIs = false; var inIsT = false; val isTxt = StringBuilder()
            fun key(r: Int, c: Int) = r.toLong() * 1000 + c
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                val n = OfficeHtml.ln(p)
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (n) {
                        "sheetFormatPr" -> OfficeHtml.at(p, "defaultColWidth")?.toDoubleOrNull()?.let { defW = it }
                        "col" -> {
                            val a = (OfficeHtml.at(p, "min")?.toIntOrNull() ?: 1) - 1; val b = minOf((OfficeHtml.at(p, "max")?.toIntOrNull() ?: 1) - 1, a + 200)
                            val w = OfficeHtml.at(p, "width")?.toDoubleOrNull(); val hid = OfficeHtml.at(p, "hidden") in setOf("1", "true")
                            for (c in a..b) { if (w != null) colW[c] = w; if (hid) colHide.add(c) }
                        }
                        "row" -> {
                            rowIdx = (OfficeHtml.at(p, "r")?.toIntOrNull() ?: (rowAuto + 1)) - 1; rowAuto = rowIdx + 1
                            OfficeHtml.at(p, "ht")?.toDoubleOrNull()?.let { rowH[rowIdx] = it }
                            if (OfficeHtml.at(p, "hidden") in setOf("1", "true")) rowHide.add(rowIdx)
                        }
                        "mergeCell" -> {
                            val r = OfficeHtml.at(p, "ref").orEmpty().split(':')
                            if (r.size == 2 && span.size < 3000) {
                                val c1 = OfficeHtml.colIndex(r[0]); val c2 = OfficeHtml.colIndex(r[1])
                                val r1 = (r[0].filter { it.isDigit() }.toIntOrNull() ?: 1) - 1; val r2 = (r[1].filter { it.isDigit() }.toIntOrNull() ?: 1) - 1
                                if (c2 >= c1 && r2 >= r1 && c1 < 60 && r1 < 2000) {
                                    span[key(r1, c1)] = intArrayOf(r2 - r1 + 1, c2 - c1 + 1)
                                    for (rr in r1..minOf(r2, r1 + 300)) for (cc in c1..minOf(c2, c1 + 60)) if (rr != r1 || cc != c1) covered.add(key(rr, cc))
                                }
                            }
                        }
                        "c" -> { ref = OfficeHtml.at(p, "r").orEmpty(); t = OfficeHtml.at(p, "t").orEmpty(); s = OfficeHtml.at(p, "s")?.toIntOrNull() ?: 0; v = ""; isTxt.setLength(0) }
                        "v" -> inV = true
                        "is" -> inIs = true
                        "t" -> if (inIs) inIsT = true
                    }
                    XmlPullParser.TEXT -> if (inV) v += p.text else if (inIsT) isTxt.append(p.text)
                    XmlPullParser.END_TAG -> when (n) {
                        "v" -> inV = false
                        "t" -> inIsT = false
                        "is" -> inIs = false
                        "c" -> {
                            val x = xfAt(s)
                            var isNum = false
                            val txt = when (t) {
                                "s" -> shared.getOrNull(v.trim().toIntOrNull() ?: -1).orEmpty()
                                "inlineStr" -> isTxt.toString()
                                "b" -> if (v.trim() == "1") "TRUE" else "FALSE"
                                "str", "e" -> v
                                else -> if (v.isBlank()) "" else cellText(v.trim(), x).also { isNum = it.second }.first
                            }
                            val ci = OfficeHtml.colIndex(ref)
                            if (ci in 0..59 && rowIdx < 2000 && (txt.isNotEmpty() || decorated(x))) {
                                cells[key(rowIdx, ci)] = Cell(txt, isNum, s)
                                if (rowIdx > maxR) maxR = rowIdx; if (ci > maxC) maxC = ci
                            }
                        }
                    }
                }
            }
            out.append("<div class=\"sh\">").append(OfficeHtml.esc(sh.first)).append("</div>")
            if (maxR < 0) { out.append("<p class=\"note\">(Trang trống)</p>"); continue }
            for (k in span.keys) { val r = (k / 1000).toInt(); val c = (k % 1000).toInt(); if (r > maxR) maxR = r; if (c > maxC) maxC = c }
            maxR = minOf(maxR, 1999); maxC = minOf(maxC, 59)
            fun wPx(c: Int) = ((colW[c] ?: defW) * 7 + 5).toInt().coerceAtLeast(8)
            val cols = (0..maxC).filter { it !in colHide }
            out.append("<table class=\"x\" style=\"table-layout:fixed;width:").append(30 + cols.sumOf { wPx(it) }).append("px\"><colgroup><col style=\"width:30px\">")
            for (c in cols) out.append("<col style=\"width:").append(wPx(c)).append("px\">")
            out.append("</colgroup><tr><th></th>")
            for (c in cols) out.append("<th>").append(if (c < 26) ('A' + c).toString() else "A" + ('A' + c - 26)).append("</th>")
            out.append("</tr>")
            var rowsOut = 0
            for (r in 0..maxR) {
                if (r in rowHide) continue
                if (rowsOut++ >= 1500) { out.append("</table><p class=\"note\">… chỉ hiện 1500 dòng đầu.</p>"); break }
                val ht = rowH[r]
                out.append("<tr").append(if (ht != null) " style=\"height:" + (ht * 96 / 72).toInt() + "px\"" else "").append("><th>").append(r + 1).append("</th>")
                var c = 0
                val lastIdx = cols.size
                var ci = 0
                while (ci < lastIdx) {
                    c = cols[ci]
                    val k = key(r, c)
                    if (k in covered) { ci++; continue }
                    val cell = cells[k]
                    val sp = span[k]
                    if (cell == null && sp == null) { out.append("<td></td>"); ci++; continue }
                    val x = xfAt(cell?.s ?: 0)
                    usedXf.add(cell?.s ?: 0)
                    var colspan = 1; val rowspan = sp?.get(0) ?: 1
                    if (sp != null) {
                        var cnt = 0; var j = ci
                        while (j < lastIdx && cols[j] < c + sp[1]) { cnt++; j++ }
                        colspan = maxOf(1, cnt)
                    } else if (cell != null && cell.text.isNotEmpty() && !cell.isNum && !x.wrap && (x.h == "general" || x.h == "left")) {
                        // chữ dài tràn sang các ô trống bên phải như Excel
                        var j = ci + 1
                        while (j < lastIdx && cells[key(r, cols[j])] == null && key(r, cols[j]) !in covered && span[key(r, cols[j])] == null) { colspan++; j++ }
                    }
                    out.append("<td class=\"s").append(cell?.s ?: 0).append(if (cell != null && cell.isNum && x.h == "general") " n" else "").append("\"")
                    if (colspan > 1) out.append(" colspan=\"").append(colspan).append("\"")
                    if (rowspan > 1) out.append(" rowspan=\"").append(rowspan).append("\"")
                    out.append(">").append(OfficeHtml.esc(cell?.text.orEmpty()).replace("\n", "<br>")).append("</td>")
                    ci += colspan
                }
                out.append("</tr>")
                if (out.length > 4_000_000) { out.append("</table><p class=\"note\">… tệp lớn, chỉ hiện phần đầu.</p>"); break }
            }
            if (!out.endsWith("</p>")) out.append("</table>")
        }
        if (shown == 0) out.append("<p>(Không đọc được trang tính nào trong tệp)</p>")
        val css = StringBuilder("<style>table.x td{padding:1px 3px;overflow:hidden;border:1px solid #e1e1e4;white-space:nowrap;vertical-align:bottom;font-size:14.7px;font-family:Calibri,'Segoe UI',Roboto,Arial,sans-serif;color:#000;background:#fff}table.x td.n{text-align:right}table.x th{padding:0 2px;font-size:11px;font-weight:600;color:#666;background:#f0f0f3;border:1px solid #d4d4d8;text-align:center;font-family:Arial,sans-serif}")
        for (i in usedXf) css.append("table.x td.s").append(i).append("{").append(cssOf(xfAt(i))).append("}")
        css.append("</style>")
        out.append("<p class=\"note\">Bản xem nhanh: giữ định dạng ô, độ rộng cột, ô gộp, màu và viền; không có công thức, hình hay biểu đồ.</p>")
        return css.toString() + out.toString()
    }
}
