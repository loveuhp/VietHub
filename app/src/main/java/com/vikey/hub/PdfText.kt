package com.vikey.hub

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Inflater

/**
 * Lấy chữ từ PDF để lập chỉ mục tìm kiếm (cố gắng hết sức, không hoàn hảo): đọc các luồng nội dung nén Flate, các chuỗi chữ trong khối BT..ET
 * và bảng ToUnicode của phông. PDF scan (chỉ có ảnh), PDF đặt mật khẩu hoặc dùng phông lạ thì không ra chữ.
 */
object PdfText {
    private const val MAX_FILE = 8_000_000L
    private const val MAX_OUT = 60_000
    private const val MAX_STREAM = 6_000_000
    private val hex = "<([0-9A-Fa-f]+)>"
    private val reChar = Regex("beginbfchar(.*?)endbfchar", RegexOption.DOT_MATCHES_ALL)
    private val reRange = Regex("beginbfrange(.*?)endbfrange", RegexOption.DOT_MATCHES_ALL)
    private val rePair = Regex("$hex\\s*$hex")
    private val reTriple = Regex("$hex\\s*$hex\\s*(?:$hex|\\[([^\\]]*)\\])")
    private val reHexItem = Regex(hex)

    fun extract(file: File): String {
        if (!file.isFile || file.length() > MAX_FILE) return ""
        val raw = String(file.readBytes(), Charsets.ISO_8859_1)
        if (raw.contains("/Encrypt")) return ""
        val cmaps = ArrayList<Map<Int, String>>()
        val contents = ArrayList<String>()
        var pos = 0
        while (true) {
            val s = raw.indexOf("stream", pos)
            if (s < 0) break
            if (s >= 3 && raw.startsWith("end", s - 3)) { pos = s + 6; continue }
            var st = s + 6
            if (raw.startsWith("\r\n", st)) st += 2 else if (raw.startsWith("\n", st) || raw.startsWith("\r", st)) st += 1 else { pos = s + 6; continue }
            val e = raw.indexOf("endstream", st)
            if (e < 0) break
            pos = e + 9
            val dict = raw.substring(maxOf(0, s - 600), s).let { it.substring(it.lastIndexOf("obj").coerceAtLeast(0)) }
            val body: String = when {
                dict.contains("/FlateDecode") -> inflate(raw.substring(st, e).toByteArray(Charsets.ISO_8859_1))?.let { String(it, Charsets.ISO_8859_1) } ?: continue
                !dict.contains("/Filter") && e - st < 2_000_000 -> raw.substring(st, e)
                else -> continue
            }
            when {
                body.contains("beginbfchar") || body.contains("beginbfrange") -> if (cmaps.size < 40) cmaps.add(parseCmap(body))
                body.contains("BT") && (body.contains("Tj") || body.contains("TJ")) -> contents.add(body)
            }
        }
        val sb = StringBuilder()
        for (c in contents) { if (sb.length >= MAX_OUT) break; content(c, cmaps, sb) }
        return sb.toString().take(MAX_OUT)
    }

    private fun inflate(b: ByteArray): ByteArray? {
        val inf = Inflater()
        return try {
            inf.setInput(b)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            while (!inf.finished() && out.size() < MAX_STREAM) {
                val n = inf.inflate(buf)
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } catch (e: Exception) { null } finally { inf.end() }
    }

    private fun utf16(h: String): String {
        if (h.length <= 2) return h.toInt(16).toChar().toString()
        val sb = StringBuilder()
        var i = 0
        while (i + 4 <= h.length) { sb.append(h.substring(i, i + 4).toInt(16).toChar()); i += 4 }
        return sb.toString()
    }

    private fun parseCmap(s: String): Map<Int, String> {
        val m = HashMap<Int, String>()
        try {
            for (blk in reChar.findAll(s)) for (x in rePair.findAll(blk.groupValues[1])) {
                if (x.groupValues[1].length <= 6) m[x.groupValues[1].toInt(16)] = utf16(x.groupValues[2])
            }
            for (blk in reRange.findAll(s)) for (x in reTriple.findAll(blk.groupValues[1])) {
                if (x.groupValues[1].length > 6 || x.groupValues[2].length > 6) continue
                val lo = x.groupValues[1].toInt(16); val hi = x.groupValues[2].toInt(16)
                if (hi < lo || hi - lo > 65535) continue
                if (x.groupValues[3].isNotEmpty()) {
                    val base = utf16(x.groupValues[3])
                    for (c in lo..hi) m[c] = base.dropLast(1) + (base.last() + (c - lo))
                } else {
                    var i = lo
                    for (hx in reHexItem.findAll(x.groupValues[4])) { m[i++] = utf16(hx.groupValues[1]) }
                }
            }
        } catch (e: Exception) { }
        return m
    }

    /** Chuỗi hex 2 byte/ký tự: chọn bảng ToUnicode phủ đủ mọi mã trong chuỗi (ưu tiên bảng đã dùng ở chuỗi trước). Không có thì coi là 1 byte/ký tự. */
    private var last = -1
    private fun decodeHex(h0: String, cmaps: List<Map<Int, String>>): String {
        val h = h0.filter { !it.isWhitespace() }
        if (h.length >= 4 && h.length % 4 == 0 && cmaps.isNotEmpty()) {
            val codes = ArrayList<Int>()
            var i = 0
            while (i + 4 <= h.length) { codes.add(h.substring(i, i + 4).toInt(16)); i += 4 }
            val order = if (last in cmaps.indices) listOf(last) + cmaps.indices.filter { it != last } else cmaps.indices.toList()
            for (k in order) {
                val m = cmaps[k]
                if (codes.all { m.containsKey(it) }) { last = k; return codes.joinToString("") { m[it]!! } }
            }
            return ""
        }
        val sb = StringBuilder()
        var i = 0
        while (i + 2 <= h.length) { val c = h.substring(i, i + 2).toInt(16); if (c >= 32) sb.append(c.toChar()); i += 2 }
        return sb.toString()
    }

    private fun content(s: String, cmaps: List<Map<Int, String>>, sb: StringBuilder) {
        var i = 0
        val n = s.length
        var inArr = false
        while (i < n && sb.length < MAX_OUT) {
            val c = s[i]
            when {
                c == '(' -> {
                    var depth = 1; i++
                    while (i < n && depth > 0) {
                        val d = s[i]
                        when {
                            d == '\\' && i + 1 < n -> {
                                val e = s[i + 1]
                                if (e in '0'..'7') {
                                    var j = i + 1; var v = 0; var k = 0
                                    while (j < n && k < 3 && s[j] in '0'..'7') { v = v * 8 + (s[j] - '0'); j++; k++ }
                                    if (v >= 32) sb.append((v and 0xFF).toChar()); i = j
                                } else {
                                    when (e) { 'n', 'r', 't' -> sb.append(' '); '(', ')', '\\' -> sb.append(e) }
                                    i += 2
                                }
                            }
                            d == '(' -> { depth++; sb.append(d); i++ }
                            d == ')' -> { depth--; if (depth > 0) sb.append(d); i++ }
                            else -> { sb.append(d); i++ }
                        }
                    }
                }
                c == '<' && i + 1 < n && s[i + 1] == '<' -> i += 2
                c == '<' -> {
                    val e = s.indexOf('>', i)
                    if (e < 0) return
                    try { sb.append(decodeHex(s.substring(i + 1, e), cmaps)) } catch (x: Exception) { }
                    i = e + 1
                }
                c == '[' -> { inArr = true; i++ }
                c == ']' -> { inArr = false; i++ }
                c == '/' -> { i++; while (i < n && !s[i].isWhitespace() && s[i] !in "/[]<>()") i++ }
                c == '-' && inArr -> {
                    var j = i + 1
                    while (j < n && (s[j].isDigit() || s[j] == '.')) j++
                    val v = s.substring(i, j).toDoubleOrNull() ?: 0.0
                    if (v < -250) sb.append(' ')
                    i = j
                }
                c.isLetter() || c == '*' || c == '\'' || c == '"' -> {
                    var j = i
                    while (j < n && (s[j].isLetter() || s[j] == '*' || s[j] == '\'' || s[j] == '"')) j++
                    when (s.substring(i, j)) { "Tj", "TJ", "ET", "T*", "Td", "TD", "Tm", "'", "\"" -> sb.append(' ') }
                    i = j
                }
                else -> i++
            }
        }
    }
}
