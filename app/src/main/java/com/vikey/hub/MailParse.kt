package com.vikey.hub

import android.text.Html
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Locale

/** Đọc thư MIME (RFC 5322 / 2045-2047): tiêu đề mã hoá, base64 / quoted-printable, thư nhiều phần, đính kèm. */
object MailParse {
    class Msg(val from: String, val addr: String, val subject: String, val date: Long, val body: String, val attach: List<String>,
              val msgId: String = "", val replyTo: String = "", val hasFile: Boolean = false, val mixed: Boolean = false)

    /** Người nhận (To) và đồng gửi (Cc) đã giải mã, để hiện ở đầu thư như Outlook. */
    class Head(val to: String, val cc: String)

    fun heads(raw: String): Head {
        val (hdr, _) = split(raw.replace("\r\n", "\n").replace('\r', '\n'))
        return Head(decodeWords(hdr["to"].orEmpty()).trim(), decodeWords(hdr["cc"].orEmpty()).trim())
    }

    /** Một phần của thư: tệp đính kèm hoặc ảnh nhúng (cid). */
    class Part(val name: String, val type: String, val cid: String, val inline: Boolean, val bytes: ByteArray)

    /** Thư đầy đủ: bản HTML (nếu có), bản chữ, và các phần đính kèm / ảnh nhúng. */
    class Full(val html: String, val text: String, val parts: List<Part>)

    private val latin1 = Charsets.ISO_8859_1

    fun parse(raw: String): Msg {
        val s = raw.replace("\r\n", "\n").replace('\r', '\n')
        val (hdr, body) = split(s)
        val fromRaw = decodeWords(hdr["from"].orEmpty())
        var name = ""
        var addr = fromRaw.trim()
        val m = Regex("^\\s*\"?([^\"<]*?)\"?\\s*<([^>]+)>").find(fromRaw)
        if (m != null) { name = m.groupValues[1].trim(); addr = m.groupValues[2].trim() }
        val texts = ArrayList<Pair<String, Boolean>>()
        val atts = ArrayList<String>()
        val files = ArrayList<String>()
        walk(hdr, body, texts, atts, files, 0)
        val plains = texts.filter { !it.second }.map { it.first.trim() }.filter { it.isNotEmpty() }
        val chosen = if (plains.isNotEmpty()) plains else texts.map { it.first.trim() }.filter { it.isNotEmpty() }
        var text = chosen.joinToString("\n\n").replace(Regex("\n{3,}"), "\n\n").trim()
        if (text.length > 6000) text = text.take(6000) + "…"
        val rt = Regex("<([^>]+)>").find(hdr["reply-to"].orEmpty())?.groupValues?.get(1) ?: hdr["reply-to"].orEmpty().trim()
        return Msg(name.ifBlank { addr }, addr, decodeWords(hdr["subject"].orEmpty()).trim(), date(hdr["date"]), text, atts,
            hdr["message-id"].orEmpty().trim(), rt.ifBlank { addr },
            files.isNotEmpty(), ct(hdr["content-type"]).type == "multipart/mixed")
    }

    /** Tách tiêu đề và thân; tiêu đề được gấp dòng lại, khoá viết thường. */
    private fun split(s: String): Pair<Map<String, String>, String> {
        val i = s.indexOf("\n\n")
        val head = if (i >= 0) s.substring(0, i) else s
        val body = if (i >= 0) s.substring(i + 2) else ""
        val map = LinkedHashMap<String, String>()
        var key: String? = null
        val cur = StringBuilder()
        fun flush() { key?.let { if (!map.containsKey(it)) map[it] = cur.toString().trim() }; cur.clear() }
        for (l in head.split("\n")) {
            if (l.startsWith(" ") || l.startsWith("\t")) { cur.append(' ').append(l.trim()); continue }
            flush()
            val c = l.indexOf(':')
            if (c > 0) { key = l.substring(0, c).trim().lowercase(); cur.append(l.substring(c + 1).trim()) } else key = null
        }
        flush()
        return map to body
    }

    private class CT(val type: String, val params: Map<String, String>)

    private fun ct(v: String?): CT {
        val s = v ?: "text/plain"
        val type = s.substringBefore(';').trim().lowercase().ifEmpty { "text/plain" }
        val ps = HashMap<String, String>()
        for (m in Regex(";\\s*([\\w*-]+)\\s*=\\s*(\"([^\"]*)\"|[^;\\s]+)").findAll(s)) {
            ps[m.groupValues[1].lowercase()] = if (m.groupValues[3].isNotEmpty() || m.groupValues[2].startsWith("\"")) m.groupValues[3] else m.groupValues[2]
        }
        return CT(type, ps)
    }

    private fun cs2231(name: String): java.nio.charset.Charset =
        try { if (name.isBlank()) Charsets.UTF_8 else charset(name.substringBefore('*')) } catch (e: Exception) { Charsets.UTF_8 }

    private fun pctBytes(s: String, out: java.io.ByteArrayOutputStream) {
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            val v = if (ch == '%' && i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (v != null) { out.write(v); i += 3 }
            else { out.write(ch.toString().toByteArray(Charsets.UTF_8)); i++ }
        }
    }

    /**
     * Giá trị tham số của tiêu đề, kể cả dạng RFC 2231 (filename*=UTF-8''B%C3%A1o.pdf hoặc filename*0*=..., filename*1*=...)
     * mà Gmail, Apple Mail, Thunderbird... dùng để mã hoá tên tệp có dấu. Dạng RFC 2231 được ưu tiên vì tham số thường chỉ là bản thay chữ có dấu bằng "_".
     */
    private fun param(ps: Map<String, String>, key: String): String? {
        ps["$key*"]?.let { v ->
            val m = Regex("^([^']*)'[^']*'(.*)$").find(v)
            val out = java.io.ByteArrayOutputStream()
            pctBytes(if (m != null) m.groupValues[2] else v, out)
            return String(out.toByteArray(), cs2231(if (m != null) m.groupValues[1] else ""))
        }
        val re = Regex("^" + Regex.escape(key) + "\\*(\\d+)(\\*?)$")
        val segs = ps.entries.mapNotNull { e -> re.find(e.key)?.let { Triple(it.groupValues[1].toInt(), it.groupValues[2] == "*", e.value) } }.sortedBy { it.first }
        if (segs.isNotEmpty()) {
            val out = java.io.ByteArrayOutputStream()
            var cs: java.nio.charset.Charset = Charsets.UTF_8
            for ((idx, enc, v) in segs) {
                if (enc) {
                    var t = v
                    if (idx == 0) {
                        val m = Regex("^([^']*)'[^']*'(.*)$").find(v)
                        if (m != null) { cs = cs2231(m.groupValues[1]); t = m.groupValues[2] }
                    }
                    pctBytes(t, out)
                } else out.write(v.toByteArray(Charsets.UTF_8))
            }
            return String(out.toByteArray(), cs)
        }
        return ps[key]
    }

    private fun walk(h: Map<String, String>, body: String, texts: MutableList<Pair<String, Boolean>>, atts: MutableList<String>, files: MutableList<String>, depth: Int) {
        val c = ct(h["content-type"])
        val dispRaw = h["content-disposition"].orEmpty()
        val disp = ct(dispRaw)
        val fname = (param(disp.params, "filename") ?: param(c.params, "name"))?.let { decodeWords(it) }
        if (c.type.startsWith("multipart/") && depth < 6) {
            val b = c.params["boundary"]
            if (b != null) {
                for (part in parts(body, b)) {
                    val (ph, pb) = split(part)
                    walk(ph, pb, texts, atts, files, depth + 1)
                }
                return
            }
        }
        val isAtt = disp.type == "attachment" || (fname != null && !c.type.startsWith("text/"))
        if (isAtt || (fname != null)) {
            atts.add(fname ?: "tệp đính kèm")
            val inline = c.type.startsWith("image/") && disp.type != "attachment" && (disp.type == "inline" || h["content-id"] != null)
            if (!inline) files.add(fname ?: "tệp đính kèm")
            return
        }
        when (c.type) {
            "text/plain" -> texts.add(decodeBody(body, h["content-transfer-encoding"], c.params["charset"]) to false)
            "text/html" -> texts.add(htmlToText(decodeBody(body, h["content-transfer-encoding"], c.params["charset"])) to true)
        }
    }

    private fun parts(body: String, boundary: String): List<String> {
        val re = Regex("(?m)^--" + Regex.escape(boundary) + "(--)?[ \\t]*$")
        val out = ArrayList<String>()
        var start = -1
        for (m in re.findAll(body)) {
            if (start >= 0 && start <= m.range.first) out.add(body.substring(start, m.range.first))
            if (m.groupValues[1] == "--") break
            start = minOf(m.range.last + 2, body.length)   // bỏ dấu xuống dòng sau dòng phân cách
        }
        return out.map { it.trimStart('\n') }
    }

    private fun charset(name: String?): Charset = try { if (name.isNullOrBlank()) Charsets.UTF_8 else Charset.forName(name.trim()) } catch (e: Exception) { Charsets.UTF_8 }

    private fun decodeBytes(body: String, cte: String?): ByteArray = when (cte?.trim()?.lowercase()) {
        "base64" -> try { Base64.decode(body, Base64.DEFAULT) } catch (e: Exception) { body.toByteArray(latin1) }
        "quoted-printable" -> qp(body)
        else -> body.toByteArray(latin1)
    }

    private fun decodeBody(body: String, cte: String?, cs: String?): String = String(decodeBytes(body, cte), charset(cs))

    /** Đọc toàn bộ thư: HTML, chữ, tệp đính kèm và ảnh nhúng (kể cả thư lồng nhau). */
    fun full(raw: String): Full {
        val s = raw.replace("\r\n", "\n").replace('\r', '\n')
        val (hdr, body) = split(s)
        val htmls = ArrayList<String>()
        val plains = ArrayList<String>()
        val parts = ArrayList<Part>()
        walkFull(hdr, body, htmls, plains, parts, 0)
        return Full(htmls.joinToString("<hr>"), plains.joinToString("\n\n").trim(), parts)
    }

    private fun extFor(t: String) = when (t) {
        "image/jpeg" -> ".jpg"; "image/png" -> ".png"; "image/gif" -> ".gif"; "image/webp" -> ".webp"
        "application/pdf" -> ".pdf"; "message/rfc822" -> ".eml"; else -> ""
    }

    private fun walkFull(h: Map<String, String>, body: String, htmls: MutableList<String>, plains: MutableList<String>, parts: MutableList<Part>, depth: Int) {
        val c = ct(h["content-type"])
        val disp = ct(h["content-disposition"])
        val fname = (param(disp.params, "filename") ?: param(c.params, "name"))?.let { decodeWords(it) }
        if (c.type.startsWith("multipart/") && depth < 8) {
            val b = c.params["boundary"]
            if (b != null) {
                for (part in parts(body, b)) { val (ph, pb) = split(part); walkFull(ph, pb, htmls, plains, parts, depth + 1) }
                return
            }
        }
        val cte = h["content-transfer-encoding"]
        if ((c.type == "text/plain" || c.type == "text/html") && fname == null && disp.type != "attachment") {
            val t = decodeBody(body, cte, c.params["charset"])
            if (c.type == "text/html") htmls.add(t) else plains.add(t)
            return
        }
        val cid = h["content-id"].orEmpty().trim().trim('<', '>')
        val name = fname ?: ((if (cid.isNotEmpty()) cid.substringBefore('@') else "tep-dinh-kem") + extFor(c.type))
        val inline = disp.type != "attachment" && (disp.type == "inline" || cid.isNotEmpty()) && c.type.startsWith("image/")
        parts.add(Part(name, c.type, cid, inline, decodeBytes(body, cte)))
    }

    private fun qp(s: String): ByteArray {
        val o = ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '=') {
                if (i + 1 < s.length && s[i + 1] == '\n') { i += 2; continue }
                if (i + 2 < s.length) {
                    val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                    if (v != null) { o.write(v); i += 3; continue }
                }
            }
            o.write(ch.code and 0xFF)
            i++
        }
        return o.toByteArray()
    }

    private fun htmlToText(h: String): String {
        val cleaned = h.replace(Regex("(?is)<(style|script|head)[^>]*>.*?</\\1>"), " ")
        return Html.fromHtml(cleaned, Html.FROM_HTML_MODE_LEGACY).toString().replace("\uFFFC", "").replace(Regex("[ \\t]+\n"), "\n")
    }

    /** Giải mã =?UTF-8?B?...?= và =?...?Q?...?=; tiêu đề thô chứa byte UTF-8 trực tiếp cũng được đọc đúng. */
    fun decodeWords(s0: String): String {
        val s = fixUtf8(s0).replace(Regex("(\\?=)\\s+(=\\?)"), "$1$2")
        return Regex("=\\?([^?]+)\\?([bBqQ])\\?([^?]*)\\?=").replace(s) { m ->
            try {
                val cs = charset(m.groupValues[1].substringBefore('*'))
                val bytes = if (m.groupValues[2].equals("b", true)) Base64.decode(m.groupValues[3], Base64.DEFAULT)
                else qp(m.groupValues[3].replace('_', ' '))
                String(bytes, cs)
            } catch (e: Exception) { m.value }
        }
    }

    private fun fixUtf8(s: String): String {
        if (s.none { it.code in 0x80..0xFF } || s.any { it.code > 0xFF }) return s
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(s.toByteArray(latin1))).toString()
        } catch (e: Exception) { s }
    }

    private val dateFmts = listOf("EEE, d MMM yyyy HH:mm:ss Z", "d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm Z", "EEE, d MMM yyyy HH:mm:ss z")

    private fun date(v: String?): Long {
        if (v.isNullOrBlank()) return 0L
        val s = v.replace(Regex("\\(.*?\\)"), "").replace(Regex("\\s+"), " ").trim()
        for (f in dateFmts) try { return SimpleDateFormat(f, Locale.ENGLISH).parse(s)?.time ?: continue } catch (e: Exception) { }
        return 0L
    }
}
