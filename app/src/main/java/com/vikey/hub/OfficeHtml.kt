package com.vikey.hub

import android.text.TextUtils
import android.util.Base64
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.math.BigDecimal
import java.math.MathContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipFile

/**
 * Đọc tệp Word (.docx), Excel (.xlsx) và PowerPoint (.pptx) thành HTML để xem trước trong ứng dụng.
 * Chỉ lấy nội dung chính (chữ, đậm / nghiêng, bảng, ảnh trong Word; ô tính trong Excel; chữ từng slide trong PowerPoint),
 * không dựng lại đúng bố cục gốc. Không chạy macro, không tải gì từ mạng.
 */
object OfficeHtml {
    private const val MAX_ENTRY = 40_000_000L
    private fun esc(s: String) = TextUtils.htmlEncode(s)

    fun kind(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
        "docx", "docm" -> "docx"; "xlsx", "xlsm" -> "xlsx"; "pptx", "pptm" -> "pptx"; else -> null
    }

    fun supported(name: String, size: Long) = kind(name) != null && size <= 20_000_000L

    fun toHtml(file: File, name: String): String {
        ZipFile(file).use { z ->
            val body = when (kind(name)) {
                "docx" -> docx(z)
                "xlsx" -> xlsx(z)
                "pptx" -> pptx(z)
                else -> throw IllegalArgumentException("định dạng không hỗ trợ")
            }
            return "<html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>" +
                "body{font-family:'Segoe UI',Calibri,Roboto,Arial,sans-serif;font-size:15px;margin:12px;color:#1b1b1b;background:#fff;word-wrap:break-word}" +
                "table{border-collapse:collapse;margin:8px 0}td,th{border:1px solid #c8c8cc;padding:3px 7px;vertical-align:top;font-size:13.5px}" +
                "th{background:#f0f0f3;color:#555;font-weight:600}td.n{text-align:right}p{margin:0 0 6px}img{max-width:100%;height:auto}" +
                "h1,h2,h3,h4,h5,h6{margin:12px 0 6px}.li{margin:0 0 4px 18px}.sh{font-weight:700;font-size:16px;color:#0A58CA;margin:16px 0 4px}" +
                ".slide{border:1px solid #c8c8cc;border-radius:10px;padding:12px 14px;margin:0 0 14px;background:#fafafa}.sn{font-size:12px;color:#888;margin-bottom:6px}.st{font-weight:700;font-size:18px;margin-bottom:8px}" +
                ".note{color:#888;font-size:12.5px;margin:6px 0}" +
                "</style></head><body>" + body + "</body></html>"
        }
    }

    private fun parser(z: ZipFile, path: String): XmlPullParser? {
        val e = z.getEntry(path) ?: return null
        if (e.size > MAX_ENTRY) return null
        return Xml.newPullParser().also { it.setInput(z.getInputStream(e), "UTF-8") }
    }

    private fun rels(z: ZipFile, path: String): Map<String, String> {
        val m = HashMap<String, String>()
        val p = parser(z, path) ?: return m
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && p.name == "Relationship") {
                val id = p.getAttributeValue(null, "Id") ?: continue
                m[id] = p.getAttributeValue(null, "Target") ?: continue
            }
        }
        return m
    }

    private fun resolve(base: String, target: String): String {
        if (target.startsWith("/")) return target.removePrefix("/")
        val parts = ArrayList(base.split("/"))
        for (t in target.split("/")) when (t) { ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1); "." -> {}; else -> parts.add(t) }
        return parts.joinToString("/")
    }

    // ---------------- Word ----------------
    private fun docx(z: ZipFile): String {
        val p = parser(z, "word/document.xml") ?: throw IllegalStateException("thiếu nội dung")
        val rel = rels(z, "word/_rels/document.xml.rels")
        val out = StringBuilder()
        val para = StringBuilder()
        var heading = 0; var list = false; var inR = false
        var bold = false; var ital = false; var und = false; var inT = false
        var images = 0; var truncated = false
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (out.length > 3_000_000) { truncated = true; break }
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "w:tbl" -> out.append("<table>")
                    "w:tr" -> out.append("<tr>")
                    "w:tc" -> out.append("<td>")
                    "w:p" -> { para.setLength(0); heading = 0; list = false }
                    "w:pStyle" -> {
                        val v = p.getAttributeValue(null, "w:val").orEmpty()
                        if (v.equals("Title", true)) heading = 1
                        else if (v.startsWith("Heading", true) || v.startsWith("Tiêu đề", true)) heading = v.filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 6) ?: 2
                    }
                    "w:numPr" -> list = true
                    "w:r" -> { inR = true; bold = false; ital = false; und = false }
                    "w:b" -> if (inR) bold = p.getAttributeValue(null, "w:val") !in setOf("0", "false")
                    "w:i" -> if (inR) ital = p.getAttributeValue(null, "w:val") !in setOf("0", "false")
                    "w:u" -> if (inR) und = p.getAttributeValue(null, "w:val") != "none"
                    "w:t" -> inT = true
                    "w:tab" -> if (inR) para.append("&emsp;")
                    "w:br", "w:cr" -> para.append("<br>")
                    "a:blip" -> {
                        val t = rel[p.getAttributeValue(null, "r:embed") ?: ""]
                        val e = t?.let { z.getEntry(resolve("word", it)) }
                        if (e != null && e.size <= 3_000_000L && images < 30) {
                            val ext = e.name.substringAfterLast('.').lowercase()
                            if (ext in setOf("png", "jpg", "jpeg", "gif", "bmp", "webp")) {
                                images++
                                val b64 = Base64.encodeToString(z.getInputStream(e).readBytes(), Base64.NO_WRAP)
                                para.append("<img src=\"data:image/").append(if (ext == "jpg") "jpeg" else ext).append(";base64,").append(b64).append("\">")
                            }
                        }
                    }
                }
                XmlPullParser.TEXT -> if (inT && inR) {
                    var t = esc(p.text)
                    if (bold) t = "<b>$t</b>"; if (ital) t = "<i>$t</i>"; if (und) t = "<u>$t</u>"
                    para.append(t)
                }
                XmlPullParser.END_TAG -> when (p.name) {
                    "w:t" -> inT = false
                    "w:r" -> inR = false
                    "w:p" -> {
                        val s = para.toString()
                        when {
                            heading > 0 -> out.append("<h$heading>").append(s).append("</h$heading>")
                            list -> out.append("<div class=\"li\">• ").append(s).append("</div>")
                            s.isEmpty() -> out.append("<p>&nbsp;</p>")
                            else -> out.append("<p>").append(s).append("</p>")
                        }
                    }
                    "w:tc" -> out.append("</td>")
                    "w:tr" -> out.append("</tr>")
                    "w:tbl" -> out.append("</table>")
                }
            }
        }
        if (truncated) out.append("<p class=\"note\">… Tệp dài, chỉ hiện phần đầu. Bấm Mở bằng ứng dụng khác để xem đủ.</p>")
        out.append("<p class=\"note\">Bản xem nhanh: không giữ đúng bố cục gốc, đầu trang / chân trang và hộp văn bản không hiện.</p>")
        return out.toString()
    }

    // ---------------- Excel ----------------
    private fun colIndex(ref: String): Int {
        var n = 0
        for (ch in ref) { if (ch in 'A'..'Z') n = n * 26 + (ch - 'A' + 1) else if (ch in 'a'..'z') n = n * 26 + (ch - 'a' + 1) else break }
        return n - 1
    }

    private fun num(v: String): String = try { BigDecimal(v).round(MathContext(12)).stripTrailingZeros().toPlainString() } catch (e: Exception) { v }

    private fun dateStr(v: String): String = try {
        val d = v.toDouble()
        val f = SimpleDateFormat(if (d % 1.0 != 0.0 && d >= 1) "dd/MM/yyyy HH:mm" else if (d < 1) "HH:mm" else "dd/MM/yyyy", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        f.format(Date(Math.round(d * 86400000.0) - 2209161600000L))
    } catch (e: Exception) { v }

    private fun xlsx(z: ZipFile): String {
        // chuỗi dùng chung
        val shared = ArrayList<String>()
        parser(z, "xl/sharedStrings.xml")?.let { p ->
            val sb = StringBuilder(); var inSi = false; var inT = false; var inPh = 0
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.name) { "si" -> { inSi = true; sb.setLength(0) }; "rPh" -> inPh++; "t" -> inT = true }
                    XmlPullParser.TEXT -> if (inSi && inT && inPh == 0) sb.append(p.text)
                    XmlPullParser.END_TAG -> when (p.name) { "t" -> inT = false; "rPh" -> inPh--; "si" -> { inSi = false; shared.add(sb.toString()) } }
                }
            }
        }
        // kiểu ô nào là ngày
        val dateXf = ArrayList<Boolean>()
        parser(z, "xl/styles.xml")?.let { p ->
            val custom = HashMap<Int, String>(); var inXfs = false
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG) when (p.name) {
                    "numFmt" -> custom[p.getAttributeValue(null, "numFmtId")?.toIntOrNull() ?: -1] = p.getAttributeValue(null, "formatCode").orEmpty()
                    "cellXfs" -> inXfs = true
                    "xf" -> if (inXfs) {
                        val id = p.getAttributeValue(null, "numFmtId")?.toIntOrNull() ?: 0
                        val code = custom[id]?.lowercase()?.replace(Regex("\"[^\"]*\"|\\[[^\\]]*\\]"), "")
                        dateXf.add(id in 14..22 || id in 45..47 || (code != null && Regex("[dmyh]").containsMatchIn(code) && !code.contains("0") && !code.contains("#")))
                    }
                } else if (p.eventType == XmlPullParser.END_TAG && p.name == "cellXfs") inXfs = false
            }
        }
        // danh sách trang tính
        val wrel = rels(z, "xl/_rels/workbook.xml.rels")
        val sheets = ArrayList<Pair<String, String>>()
        parser(z, "xl/workbook.xml")?.let { p ->
            while (p.next() != XmlPullParser.END_DOCUMENT) if (p.eventType == XmlPullParser.START_TAG && p.name == "sheet") {
                val t = wrel[p.getAttributeValue(null, "r:id") ?: ""] ?: continue
                sheets.add((p.getAttributeValue(null, "name") ?: "Sheet") to resolve("xl", t))
            }
        }
        val out = StringBuilder()
        var shown = 0
        for ((sname, path) in sheets) {
            if (shown >= 20) { out.append("<p class=\"note\">… còn thêm trang tính, chỉ hiện 20 trang đầu.</p>"); break }
            val p = parser(z, path) ?: continue
            shown++
            out.append("<div class=\"sh\">").append(esc(sname)).append("</div><table>")
            var rows = 0; var maxCol = 0
            var ref = ""; var t = ""; var s = -1; var v = ""; var inV = false; var inIs = false; var inIsT = false; var isTxt = StringBuilder()
            val grid = ArrayList<List<Pair<Int, Pair<String, Boolean>>>>()
            var cur = ArrayList<Pair<Int, Pair<String, Boolean>>>()
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.name) {
                        "row" -> cur = ArrayList()
                        "c" -> { ref = p.getAttributeValue(null, "r").orEmpty(); t = p.getAttributeValue(null, "t").orEmpty(); s = p.getAttributeValue(null, "s")?.toIntOrNull() ?: -1; v = ""; isTxt.setLength(0) }
                        "v" -> inV = true
                        "is" -> inIs = true
                        "t" -> if (inIs) inIsT = true
                    }
                    XmlPullParser.TEXT -> if (inV) v += p.text else if (inIsT) isTxt.append(p.text)
                    XmlPullParser.END_TAG -> when (p.name) {
                        "v" -> inV = false
                        "t" -> inIsT = false
                        "is" -> inIs = false
                        "c" -> {
                            val isNum: Boolean
                            val txt = when (t) {
                                "s" -> { isNum = false; shared.getOrNull(v.trim().toIntOrNull() ?: -1).orEmpty() }
                                "inlineStr" -> { isNum = false; isTxt.toString() }
                                "b" -> { isNum = false; if (v.trim() == "1") "TRUE" else "FALSE" }
                                "str", "e" -> { isNum = false; v }
                                else -> if (v.isBlank()) { isNum = false; "" } else if (dateXf.getOrNull(s) == true) { isNum = false; dateStr(v.trim()) } else { isNum = true; num(v.trim()) }
                            }
                            val ci = colIndex(ref)
                            if (txt.isNotEmpty() && ci in 0..39) { cur.add(ci to (txt to isNum)); if (ci > maxCol) maxCol = ci }
                        }
                        "row" -> { if (rows < 1500) { grid.add(cur); rows++ } }
                    }
                }
            }
            while (grid.isNotEmpty() && grid.last().isEmpty()) grid.removeAt(grid.size - 1)
            // hàng tiêu đề cột A, B, C…
            out.append("<tr><th></th>")
            for (c in 0..maxCol) out.append("<th>").append(if (c < 26) ('A' + c).toString() else "A" + ('A' + c - 26)).append("</th>")
            out.append("</tr>")
            for ((i, r) in grid.withIndex()) {
                out.append("<tr><th>").append(i + 1).append("</th>")
                val byCol = r.toMap()
                for (c in 0..maxCol) {
                    val cell = byCol[c]
                    if (cell == null) out.append("<td></td>") else out.append(if (cell.second) "<td class=\"n\">" else "<td>").append(esc(cell.first)).append("</td>")
                }
                out.append("</tr>")
                if (out.length > 3_000_000) break
            }
            out.append("</table>")
            if (rows >= 1500) out.append("<p class=\"note\">… chỉ hiện 1500 dòng đầu.</p>")
        }
        out.append("<p class=\"note\">Bản xem nhanh: hiện giá trị ô, không có công thức, định dạng màu hay biểu đồ.</p>")
        return out.toString()
    }

    // ---------------- PowerPoint ----------------
    private fun pptx(z: ZipFile): String {
        val names = z.entries().asSequence().map { it.name }.filter { Regex("ppt/slides/slide\\d+\\.xml").matches(it) }
            .sortedBy { it.filter { c -> c.isDigit() }.toInt() }.toList()
        val out = StringBuilder()
        for ((i, path) in names.withIndex()) {
            if (i >= 100) { out.append("<p class=\"note\">… chỉ hiện 100 slide đầu.</p>"); break }
            val p = parser(z, path) ?: continue
            out.append("<div class=\"slide\"><div class=\"sn\">Slide ").append(i + 1).append("</div>")
            val para = StringBuilder(); var title = false; var inT = false
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.name) {
                        "p:sp" -> title = false
                        "p:ph" -> { val ty = p.getAttributeValue(null, "type").orEmpty(); if (ty.contains("title", true)) title = true }
                        "a:p" -> para.setLength(0)
                        "a:t" -> inT = true
                        "a:br" -> para.append("<br>")
                        "a:tbl" -> out.append("<table>")
                        "a:tr" -> out.append("<tr>")
                        "a:tc" -> out.append("<td>")
                    }
                    XmlPullParser.TEXT -> if (inT) para.append(esc(p.text))
                    XmlPullParser.END_TAG -> when (p.name) {
                        "a:t" -> inT = false
                        "a:p" -> if (para.isNotEmpty()) out.append(if (title) "<div class=\"st\">" else "<p>").append(para).append(if (title) "</div>" else "</p>")
                        "a:tc" -> out.append("</td>")
                        "a:tr" -> out.append("</tr>")
                        "a:tbl" -> out.append("</table>")
                    }
                }
            }
            out.append("</div>")
        }
        if (names.isEmpty()) out.append("<p>(Không có slide)</p>")
        out.append("<p class=\"note\">Bản xem nhanh: chỉ hiện chữ và bảng của từng slide, không có hình, biểu đồ hay hiệu ứng.</p>")
        return out.toString()
    }
}
