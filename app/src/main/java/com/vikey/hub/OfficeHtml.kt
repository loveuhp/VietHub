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
import java.util.TreeMap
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
        "docx", "docm", "doc", "dot", "dotx" -> "docx"; "xlsx", "xlsm", "xls", "xlt", "xltx" -> "xlsx"; "pptx", "pptm", "ppt", "pps", "ppsx" -> "pptx"; else -> null
    }

    fun supported(name: String, type: String, size: Long) =
        size <= 20_000_000L && (kind(name) != null || type.contains("officedocument") || type.contains("msword") || type.contains("ms-excel") || type.contains("ms-powerpoint"))

    private fun sniff(file: File): String {
        val b = ByteArray(8)
        val n = file.inputStream().use { it.read(b) }
        if (n >= 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()) {
            ZipFile(file).use { z ->
                return when {
                    z.getEntry("word/document.xml") != null -> "docx"
                    z.getEntry("xl/workbook.xml") != null -> "xlsx"
                    z.getEntry("ppt/presentation.xml") != null -> "pptx"
                    else -> throw IllegalArgumentException("không phải tệp Office")
                }
            }
        }
        if (n >= 8 && (b[0].toInt() and 0xFF) == 0xD0 && (b[1].toInt() and 0xFF) == 0xCF) return "ole"
        throw IllegalArgumentException("không nhận ra định dạng tệp")
    }

    fun toHtml(file: File, name: String): String {
                    val k = sniff(file)
            val body: String = if (k == "ole") {
                val ole = Ole(file.readBytes())
                when {
                    ole.has("WordDocument") -> OfficeLegacy.doc(ole)
                    ole.has("Workbook") || ole.has("Book") -> OfficeLegacy.xls(ole)
                    ole.has("PowerPoint Document") -> OfficeLegacy.ppt(ole)
                    else -> throw IllegalArgumentException("không phải Word / Excel / PowerPoint")
                }
            } else ZipFile(file).use { z -> when (k) { "docx" -> docx(z); "xlsx" -> xlsx(z); else -> pptx(z) } }
            return "<html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>" +
                "body{font-family:'Segoe UI',Calibri,Roboto,Arial,sans-serif;font-size:15px;margin:12px;color:#1b1b1b;background:#fff;word-wrap:break-word}" +
                "table{border-collapse:collapse;margin:8px 0}td,th{border:1px solid #c8c8cc;padding:3px 7px;vertical-align:top;font-size:13.5px}" +
                "th{background:#f0f0f3;color:#555;font-weight:600}td.n{text-align:right}p{margin:0 0 6px}img{max-width:100%;height:auto}" +
                "h1,h2,h3,h4,h5,h6{margin:12px 0 6px}.li{margin:0 0 4px 18px}.sh{font-weight:700;font-size:16px;color:#0A58CA;margin:16px 0 4px}" +
                ".slide{border:1px solid #c8c8cc;border-radius:10px;padding:12px 14px;margin:0 0 14px;background:#fafafa}.sn{font-size:12px;color:#888;margin-bottom:6px}.st{font-weight:700;font-size:18px;margin-bottom:8px}" +
                ".note{color:#888;font-size:12.5px;margin:6px 0}" +
                "</style></head><body>" + body + "</body></html>"
    }

    private fun parser(z: ZipFile, path: String): XmlPullParser? {
        val e = z.getEntry(path) ?: return null
        if (e.size > MAX_ENTRY) return null
        return Xml.newPullParser().also { it.setInput(z.getInputStream(e), "UTF-8") }
    }

    /** Tên thẻ / thuộc tính bỏ tiền tố (x:sheet -> sheet): một số phần mềm xuất Excel ghi thẻ có tiền tố riêng. */
    private fun ln(p: XmlPullParser) = (p.name ?: "").substringAfterLast(':')
    private fun at(p: XmlPullParser, local: String): String? {
        for (i in 0 until p.attributeCount) if (p.getAttributeName(i).substringAfterLast(':') == local) return p.getAttributeValue(i)
        return null
    }

    private fun rels(z: ZipFile, path: String): Map<String, String> {
        val m = HashMap<String, String>()
        val p = parser(z, path) ?: return m
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && ln(p) == "Relationship") {
                val id = at(p, "Id") ?: continue
                m[id] = at(p, "Target") ?: continue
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

    /** Vẽ một trang tính thành bảng có cột A, B, C… và số dòng thật. */
    fun renderGrid(out: StringBuilder, name: String, grid: TreeMap<Int, TreeMap<Int, Pair<String, Boolean>>>) {
        out.append("<div class=\"sh\">").append(esc(name)).append("</div>")
        if (grid.isEmpty()) { out.append("<p class=\"note\">(Trang trống)</p>"); return }
        val maxCol = grid.values.maxOf { it.lastKey() }
        out.append("<table><tr><th></th>")
        for (c in 0..maxCol) out.append("<th>").append(if (c < 26) ('A' + c).toString() else "A" + ('A' + c - 26)).append("</th>")
        out.append("</tr>")
        for ((r, cells) in grid) {
            out.append("<tr><th>").append(r + 1).append("</th>")
            for (c in 0..maxCol) {
                val cell = cells[c]
                if (cell == null) out.append("<td></td>") else out.append(if (cell.second) "<td class=\"n\">" else "<td>").append(esc(cell.first)).append("</td>")
            }
            out.append("</tr>")
            if (out.length > 3_000_000) break
        }
        out.append("</table>")
        if (grid.size >= 1500) out.append("<p class=\"note\">… chỉ hiện 1500 dòng đầu.</p>")
    }

    // ---------------- Excel ----------------
    private fun colIndex(ref: String): Int {
        var n = 0
        for (ch in ref) { if (ch in 'A'..'Z') n = n * 26 + (ch - 'A' + 1) else if (ch in 'a'..'z') n = n * 26 + (ch - 'a' + 1) else break }
        return n - 1
    }

    fun num(v: String): String = try { BigDecimal(v).round(MathContext(12)).stripTrailingZeros().toPlainString() } catch (e: Exception) { v }

    fun dateStr(v: String): String = try {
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
                    XmlPullParser.START_TAG -> when (ln(p)) { "si" -> { inSi = true; sb.setLength(0) }; "rPh" -> inPh++; "t" -> inT = true }
                    XmlPullParser.TEXT -> if (inSi && inT && inPh == 0) sb.append(p.text)
                    XmlPullParser.END_TAG -> when (ln(p)) { "t" -> inT = false; "rPh" -> inPh--; "si" -> { inSi = false; shared.add(sb.toString()) } }
                }
            }
        }
        // kiểu ô nào là ngày
        val dateXf = ArrayList<Boolean>()
        parser(z, "xl/styles.xml")?.let { p ->
            val custom = HashMap<Int, String>(); var inXfs = false
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                if (p.eventType == XmlPullParser.START_TAG) when (ln(p)) {
                    "numFmt" -> custom[at(p, "numFmtId")?.toIntOrNull() ?: -1] = at(p, "formatCode").orEmpty()
                    "cellXfs" -> inXfs = true
                    "xf" -> if (inXfs) {
                        val id = at(p, "numFmtId")?.toIntOrNull() ?: 0
                        val code = custom[id]?.lowercase()?.replace(Regex("\"[^\"]*\"|\\[[^\\]]*\\]"), "")
                        dateXf.add(id in 14..22 || id in 45..47 || (code != null && Regex("[dmyh]").containsMatchIn(code) && !code.contains("0") && !code.contains("#")))
                    }
                } else if (p.eventType == XmlPullParser.END_TAG && ln(p) == "cellXfs") inXfs = false
            }
        }
        // danh sách trang tính
        val wrel = rels(z, "xl/_rels/workbook.xml.rels")
        val sheets = ArrayList<Pair<String, String>>()
        parser(z, "xl/workbook.xml")?.let { p ->
            while (p.next() != XmlPullParser.END_DOCUMENT) if (p.eventType == XmlPullParser.START_TAG && ln(p) == "sheet") {
                val t = wrel[at(p, "id") ?: ""] ?: continue
                sheets.add((at(p, "name") ?: "Sheet") to resolve("xl", t))
            }
        }
        if (sheets.isEmpty()) {
            // không đọc được danh sách trang tính: lấy thẳng các tệp trang tính trong gói
            z.entries().asSequence().map { it.name }.filter { Regex("xl/worksheets/sheet\\d+\\.xml").matches(it) }
                .sortedBy { it.filter { c -> c.isDigit() }.toInt() }.forEachIndexed { i, n -> sheets.add("Trang " + (i + 1) to n) }
        }
        val out = StringBuilder()
        var shown = 0
        for ((idx, sh) in sheets.withIndex()) {
            val sname = sh.first
            val path = if (z.getEntry(sh.second) != null) sh.second else "xl/worksheets/sheet" + (idx + 1) + ".xml"
            if (shown >= 20) { out.append("<p class=\"note\">… còn thêm trang tính, chỉ hiện 20 trang đầu.</p>"); break }
            val p = parser(z, path) ?: continue
            shown++
            val grid = TreeMap<Int, TreeMap<Int, Pair<String, Boolean>>>()
            var rowIdx = 0; var rowAuto = 0
            var ref = ""; var t = ""; var s = -1; var v = ""; var inV = false; var inIs = false; var inIsT = false; val isTxt = StringBuilder()
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (ln(p)) {
                        "row" -> { rowIdx = (at(p, "r")?.toIntOrNull() ?: (rowAuto + 1)) - 1; rowAuto = rowIdx + 1 }
                        "c" -> { ref = at(p, "r").orEmpty(); t = at(p, "t").orEmpty(); s = at(p, "s")?.toIntOrNull() ?: -1; v = ""; isTxt.setLength(0) }
                        "v" -> inV = true
                        "is" -> inIs = true
                        "t" -> if (inIs) inIsT = true
                    }
                    XmlPullParser.TEXT -> if (inV) v += p.text else if (inIsT) isTxt.append(p.text)
                    XmlPullParser.END_TAG -> when (ln(p)) {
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
                            if (txt.isNotEmpty() && ci in 0..39 && rowIdx < 1500) grid.getOrPut(rowIdx) { TreeMap() }[ci] = txt to isNum
                        }
                    }
                }
            }
            renderGrid(out, sname, grid)
        }
        if (shown == 0) out.append("<p>(Không đọc được trang tính nào trong tệp)</p>")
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
