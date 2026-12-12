package com.vikey.hub

import android.util.Base64
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Kết nối văn bản theo dòng dùng chung cho POP3 và SMTP: TLS ngay từ đầu (SSL) hoặc nâng cấp bằng STARTTLS, có kiểm tra tên máy chủ. */
open class MailConn(protected val host: String, protected val port: Int, protected val sec: String) : Closeable {
    protected var sock: Socket? = null
    private var inp: InputStream? = null
    private var out: OutputStream? = null

    private fun tls(base: Socket): SSLSocket {
        val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(base, host, port, true) as SSLSocket
        s.useClientMode = true
        s.soTimeout = 25_000
        s.startHandshake()
        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.session)) {
            s.close()
            throw SSLPeerUnverifiedException("Chứng chỉ không khớp $host")
        }
        return s
    }

    private fun attach(s: Socket) { sock = s; inp = BufferedInputStream(s.getInputStream()); out = s.getOutputStream() }

    /** Mở kết nối (với kiểu "ssl" thì bắt tay TLS ngay). */
    protected fun connect() {
        val base = Socket()
        base.connect(InetSocketAddress(host, port), 15_000)
        base.soTimeout = 25_000
        if (sec == "ssl") attach(tls(base)) else attach(base)
    }

    /** Nâng kết nối thường lên TLS sau lệnh STLS / STARTTLS. */
    protected fun upgrade() { attach(tls(sock ?: throw IOException("Chưa kết nối"))) }

    protected fun line(): String {
        val b = ByteArrayOutputStream()
        val i = inp ?: throw IOException("Chưa kết nối")
        while (true) {
            val c = i.read()
            if (c < 0) throw EOFException()
            if (c == '\n'.code) break
            if (c != '\r'.code) b.write(c)
            if (b.size() > 200_000) throw IOException("Dòng trả về quá dài")
        }
        return b.toString("ISO-8859-1")
    }

    protected fun sendLine(cmd: String) = sendRaw((cmd + "\r\n").toByteArray(Charsets.ISO_8859_1))

    protected fun sendRaw(b: ByteArray) { val o = out ?: throw IOException("Chưa kết nối"); o.write(b); o.flush() }

    protected open fun quit() { }

    override fun close() {
        try { quit() } catch (e: Exception) { }
        try { sock?.close() } catch (e: Exception) { }
    }
}

/** Máy khách POP3 tối thiểu: USER/PASS, UIDL, LIST, RETR, TOP, QUIT. Không có DELE nên không bao giờ xoá thư trên máy chủ. */
class Pop3(host: String, port: Int, sec: String) : MailConn(host, port, sec) {
    private fun ok(cmd: String): String {
        sendLine(cmd)
        val r = line()
        if (!r.startsWith("+OK")) throw IOException(r.ifBlank { "-ERR" })
        return r
    }

    private fun multi(maxBytes: Int): List<String> {
        val l = ArrayList<String>()
        var total = 0
        while (true) {
            var s = line()
            if (s == ".") break
            if (s.startsWith("..")) s = s.substring(1)   // bỏ dấu chấm chèn thêm của POP3
            total += s.length + 2
            if (total > maxBytes) throw IOException("-ERR Thư quá lớn (trên ${maxBytes / 1_000_000} MB)")
            l.add(s)
        }
        return l
    }

    fun login(user: String, pass: String) {
        connect()
        val g = line()
        if (!g.startsWith("+OK")) throw IOException(g)
        if (sec == "starttls") { ok("STLS"); upgrade() }
        ok("USER $user")
        ok("PASS $pass")
    }

    /** Số thư -> mã định danh duy nhất của thư (UIDL). */
    fun uidl(): Map<Int, String> {
        ok("UIDL")
        val m = LinkedHashMap<Int, String>()
        for (l in multi(4_000_000)) { val p = l.trim().split(" ", limit = 2); val n = p[0].toIntOrNull(); if (n != null && p.size == 2) m[n] = p[1].trim() }
        return m
    }

    fun list(): Map<Int, Int> {
        ok("LIST")
        val m = HashMap<Int, Int>()
        for (l in multi(4_000_000)) { val p = l.trim().split(" "); val n = p[0].toIntOrNull(); val sz = p.getOrNull(1)?.toIntOrNull(); if (n != null && sz != null) m[n] = sz }
        return m
    }

    fun retr(n: Int, maxBytes: Int = 4_000_000): String { ok("RETR $n"); return multi(maxBytes).joinToString("\n") }
    fun top(n: Int, lines: Int): String { ok("TOP $n $lines"); return multi(4_000_000).joinToString("\n") }

    override fun quit() { sendLine("QUIT") }
}

/** Máy khách SMTP tối thiểu để trả lời thư: EHLO, STARTTLS, AUTH PLAIN / LOGIN, MAIL FROM, RCPT TO, DATA. */
class Smtp(host: String, port: Int, sec: String) : MailConn(host, port, sec) {
    private fun reply(): Pair<Int, List<String>> {
        val ls = ArrayList<String>()
        while (true) {
            val l = line()
            ls.add(l)
            if (l.length < 4 || l[3] != '-') return (l.take(3).toIntOrNull() ?: 0) to ls
        }
    }

    private fun cmd(c: String, vararg ok: Int): List<String> {
        sendLine(c)
        val (code, ls) = reply()
        if (code !in ok) throw IOException("-ERR " + ls.last())
        return ls
    }

    private fun b64(s: String) = Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    fun login(user: String, pass: String) {
        connect()
        val (c0, g) = reply()
        if (c0 != 220) throw IOException("-ERR " + g.last())
        var caps = cmd("EHLO viethub", 250)
        if (sec == "starttls") { cmd("STARTTLS", 220); upgrade(); caps = cmd("EHLO viethub", 250) }
        val auth = caps.firstOrNull { it.uppercase().contains("AUTH") }?.uppercase().orEmpty()
        when {
            auth.contains("PLAIN") -> cmd("AUTH PLAIN " + b64("\u0000$user\u0000$pass"), 235)
            auth.contains("LOGIN") -> { cmd("AUTH LOGIN", 334); cmd(b64(user), 334); cmd(b64(pass), 235) }
            auth.isEmpty() -> { }   // máy chủ chuyển tiếp nội bộ không đòi đăng nhập
            else -> throw IOException("-ERR Máy chủ không hỗ trợ đăng nhập kiểu PLAIN hoặc LOGIN")
        }
    }

    /** Gửi một thư đã dựng sẵn (chỉ ký tự ASCII: tiêu đề mã hoá, thân base64). */
    fun send(from: String, to: String, data: String) = send(from, listOf(to), data)

    /** Gửi cho nhiều người nhận (Tới + Cc + Bcc đều là RCPT TO; Bcc không xuất hiện trong tiêu đề thư). */
    fun send(from: String, rcpts: List<String>, data: String, onProgress: ((Int) -> Unit)? = null) {
        cmd("MAIL FROM:<$from>", 250)
        for (r in rcpts) cmd("RCPT TO:<$r>", 250, 251)
        cmd("DATA", 354)
        val sb = StringBuilder()
        for (l in data.replace("\r\n", "\n").split("\n")) { if (l.startsWith(".")) sb.append('.'); sb.append(l).append("\r\n") }
        sb.append(".\r\n")
        // gửi từng khúc 16 KB để báo được phần trăm đã gửi (thư có tệp đính kèm lớn thì thanh tiến độ chạy dần)
        val bytes = sb.toString().toByteArray(Charsets.ISO_8859_1)
        var off = 0
        while (off < bytes.size) {
            val n = minOf(16384, bytes.size - off)
            sendRaw(bytes.copyOfRange(off, off + n)); off += n
            onProgress?.invoke(off * 100 / bytes.size)
        }
        val (code, ls) = reply()
        if (code != 250) throw IOException("-ERR " + ls.last())
    }

    override fun quit() { sendLine("QUIT") }
}

/** Dựng thư trả lời dạng text/plain UTF-8, tiêu đề mã hoá RFC 2047, thân base64. */
object MailSend {
    private fun b64(s: String) = Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private fun encodeHeader(s: String): String {
        if (s.all { it.code in 32..126 }) return s
        val cps = s.codePoints().toArray()
        val parts = ArrayList<String>()
        var i = 0
        while (i < cps.size) {
            val end = minOf(i + 18, cps.size)
            parts.add("=?UTF-8?B?" + b64(String(cps, i, end - i)) + "?=")
            i = end
        }
        return parts.joinToString("\r\n ")
    }

    fun build(from: String, to: String, subject: String, body: String, inReplyTo: String): String {
        val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH)
        val dom = from.substringAfter('@', "viethub.local")
        val sb = StringBuilder()
        sb.append("From: ").append(from).append("\r\n")
        sb.append("To: ").append(to).append("\r\n")
        sb.append("Subject: ").append(encodeHeader(subject)).append("\r\n")
        sb.append("Date: ").append(fmt.format(Date())).append("\r\n")
        sb.append("Message-ID: <").append(UUID.randomUUID()).append('@').append(dom).append(">\r\n")
        if (inReplyTo.isNotBlank()) { sb.append("In-Reply-To: ").append(inReplyTo).append("\r\n"); sb.append("References: ").append(inReplyTo).append("\r\n") }
        sb.append("MIME-Version: 1.0\r\n")
        sb.append("Content-Type: text/plain; charset=UTF-8\r\n")
        sb.append("Content-Transfer-Encoding: base64\r\n\r\n")
        sb.append(Base64.encodeToString(body.toByteArray(Charsets.UTF_8), Base64.CRLF))
        return sb.toString()
    }

    class Part(val name: String, val type: String, val bytes: ByteArray, val cid: String = "")

    private fun pct(s: String): String {
        val sb = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            if ((c in 48..57) || (c in 65..90) || (c in 97..122) || c == '.'.code || c == '-'.code || c == '_'.code) sb.append(c.toChar())
            else sb.append('%').append("%02X".format(c))
        }
        return sb.toString()
    }

    private fun word(t: String) = "=?UTF-8?B?" + b64(t) + "?="

    /** Mã hoá RFC 2047 thành các từ ≤ 75 ký tự (tối đa 45 byte UTF-8 mỗi từ), nối bằng xuống dòng + khoảng trắng. */
    private fun encodeWords(s: String): String {
        val words = ArrayList<String>()
        val cur = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val ch = String(Character.toChars(cp))
            val n = ch.toByteArray(Charsets.UTF_8).size
            if (bytes + n > 45) { words.add(word(cur.toString())); cur.setLength(0); bytes = 0 }
            cur.append(ch); bytes += n
            i += Character.charCount(cp)
        }
        if (cur.isNotEmpty()) words.add(word(cur.toString()))
        return words.joinToString("\r\n ")
    }

    /**
     * Tham số tên tệp (key = "filename" hoặc "name") giữ nguyên tên gốc. Tên ASCII để nguyên; tên có dấu mã hoá RFC 2047
     * (Outlook, Exchange đọc được) kèm RFC 2231 (Gmail, Apple Mail, Thunderbird đọc được), không thay chữ có dấu bằng "_".
     */
    private fun nameParam(key: String, name: String): String {
        val n = name.replace("\r", "").replace("\n", " ").ifBlank { "tep" }
        if (n.all { it.code in 32..126 && it != '"' && it != '\\' }) return key + "=\"" + n + "\""
        return key + "=\"" + encodeWords(n) + "\"; " + key + "*=UTF-8''" + pct(n)
    }

    private fun b64Lines(b: ByteArray) = Base64.encodeToString(b, Base64.CRLF)

    /**
     * Thư trả lời dạng HTML đầy đủ: multipart/mixed( multipart/related( multipart/alternative(text/plain, text/html), ảnh nhúng cid ), tệp đính kèm ).
     * Chỉ ASCII; mọi thân đều base64.
     */
    fun buildMime(from: String, to: List<String>, cc: List<String>, subject: String, text: String, html: String,
                  inlines: List<Part>, atts: List<Part>, inReplyTo: String): String {
        val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH)
        val dom = from.substringAfter('@', "viethub.local")
        val tag = UUID.randomUUID().toString().replace("-", "")
        val bMixed = "=_vh_m_$tag"; val bRel = "=_vh_r_$tag"; val bAlt = "=_vh_a_$tag"
        val sb = StringBuilder()
        sb.append("From: ").append(from).append("\r\n")
        sb.append("To: ").append(to.joinToString(", ")).append("\r\n")
        if (cc.isNotEmpty()) sb.append("Cc: ").append(cc.joinToString(", ")).append("\r\n")
        sb.append("Subject: ").append(encodeHeader(subject)).append("\r\n")
        sb.append("Date: ").append(fmt.format(Date())).append("\r\n")
        sb.append("Message-ID: <").append(UUID.randomUUID()).append('@').append(dom).append(">\r\n")
        if (inReplyTo.isNotBlank()) { sb.append("In-Reply-To: ").append(inReplyTo).append("\r\n"); sb.append("References: ").append(inReplyTo).append("\r\n") }
        sb.append("MIME-Version: 1.0\r\n")
        val wrapMixed = atts.isNotEmpty()
        val wrapRel = inlines.isNotEmpty()
        sb.append("Content-Type: multipart/").append(if (wrapMixed) "mixed" else if (wrapRel) "related" else "alternative")
            .append("; boundary=\"").append(if (wrapMixed) bMixed else if (wrapRel) bRel else bAlt).append("\"\r\n\r\n")
        sb.append("This is a multi-part message in MIME format.\r\n")
        if (wrapMixed) {
            sb.append("--").append(bMixed).append("\r\n")
            if (wrapRel) sb.append("Content-Type: multipart/related; boundary=\"").append(bRel).append("\"\r\n\r\n")
            else sb.append("Content-Type: multipart/alternative; boundary=\"").append(bAlt).append("\"\r\n\r\n")
        }
        if (wrapRel) {
            sb.append("--").append(bRel).append("\r\n")
            sb.append("Content-Type: multipart/alternative; boundary=\"").append(bAlt).append("\"\r\n\r\n")
        }
        sb.append("--").append(bAlt).append("\r\n")
        sb.append("Content-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n")
        sb.append(b64Lines(text.toByteArray(Charsets.UTF_8)))
        sb.append("--").append(bAlt).append("\r\n")
        sb.append("Content-Type: text/html; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n")
        sb.append(b64Lines(html.toByteArray(Charsets.UTF_8)))
        sb.append("--").append(bAlt).append("--\r\n")
        if (wrapRel) {
            for (p in inlines) {
                sb.append("--").append(bRel).append("\r\n")
                sb.append("Content-Type: ").append(p.type).append("; ").append(nameParam("name", p.name)).append("\r\n")
                sb.append("Content-Transfer-Encoding: base64\r\nContent-ID: <").append(p.cid).append(">\r\n")
                sb.append("Content-Disposition: inline; ").append(nameParam("filename", p.name)).append("\r\n\r\n")
                sb.append(b64Lines(p.bytes))
            }
            sb.append("--").append(bRel).append("--\r\n")
        }
        if (wrapMixed) {
            for (p in atts) {
                sb.append("--").append(bMixed).append("\r\n")
                sb.append("Content-Type: ").append(p.type.ifBlank { "application/octet-stream" }).append("; ").append(nameParam("name", p.name)).append("\r\n")
                sb.append("Content-Transfer-Encoding: base64\r\n")
                sb.append("Content-Disposition: attachment; ").append(nameParam("filename", p.name)).append("\r\n\r\n")
                sb.append(b64Lines(p.bytes))
            }
            sb.append("--").append(bMixed).append("--\r\n")
        }
        return sb.toString()
    }
}
