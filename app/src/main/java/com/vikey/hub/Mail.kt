package com.vikey.hub

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Hộp thư POP3: VietHub tự tải thư mới về và đưa vào danh sách như một ứng dụng “Mail”.
 * Chỉ ĐỌC: không bao giờ gửi lệnh xoá (DELE) nên thư vẫn còn trên máy chủ cho Outlook hay nơi khác.
 * Mật khẩu mã hoá bằng Android Keystore (AES-GCM), kết nối bắt buộc TLS và kiểm tra tên máy chủ.
 */
object Mail {
    const val PKG = "viethub.mail"
    const val APP = "Mail"
    private const val JOB = 7201

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("mail", Context.MODE_PRIVATE)

    class Cfg(val host: String, val port: Int, val sec: String, val user: String, val pass: String, val minutes: Int)

    fun cfg(ctx: Context): Cfg? {
        val p = sp(ctx)
        val host = p.getString("host", "").orEmpty()
        val user = p.getString("user", "").orEmpty()
        val enc = p.getString("pass", "").orEmpty()
        if (host.isBlank() || user.isBlank() || enc.isBlank()) return null
        val pass = MailCrypt.dec(enc) ?: return null
        return Cfg(host, p.getInt("port", 995), p.getString("sec", "ssl") ?: "ssl", user, pass, p.getInt("minutes", 15))
    }

    fun configured(ctx: Context) = cfg(ctx) != null
    fun minutes(ctx: Context) = sp(ctx).getInt("minutes", 15)
    fun host(ctx: Context) = sp(ctx).getString("host", "").orEmpty()
    fun port(ctx: Context) = sp(ctx).getInt("port", 995)
    fun sec(ctx: Context) = sp(ctx).getString("sec", "ssl") ?: "ssl"
    fun user(ctx: Context) = sp(ctx).getString("user", "").orEmpty()
    fun lastError(ctx: Context) = sp(ctx).getString("err", "").orEmpty()
    fun lastSync(ctx: Context) = sp(ctx).getLong("last", 0L)

    /** Lưu cấu hình. pass rỗng = giữ mật khẩu cũ. Đổi máy chủ / tài khoản thì bắt đầu lại danh sách thư đã thấy. */
    fun save(ctx: Context, host: String, port: Int, sec: String, user: String, pass: String, minutes: Int) {
        val p = sp(ctx)
        val changed = p.getString("host", "") != host || p.getString("user", "") != user
        val e = p.edit().putString("host", host).putInt("port", port).putString("sec", sec).putString("user", user).putInt("minutes", minutes)
        if (pass.isNotEmpty()) e.putString("pass", MailCrypt.enc(pass))
        if (changed) e.putString("seen", "[]").putBoolean("init", false).putString("err", "")
        e.apply()
        schedule(ctx, true)
    }

    /** Gỡ hộp thư: xoá cấu hình, mật khẩu, và các thư đã tải về máy (thư trên máy chủ không bị đụng tới). */
    fun remove(ctx: Context) {
        sp(ctx).edit().clear().apply()
        schedule(ctx, true)
        NotifStore.deleteApp(ctx, PKG)
    }

    /** Hẹn giờ kiểm tra thư định kỳ (tối thiểu 15 phút theo giới hạn của Android). */
    fun schedule(ctx: Context, force: Boolean = false) {
        try {
            val js = ctx.getSystemService(JobScheduler::class.java) ?: return
            val mins = minutes(ctx)
            if (!configured(ctx) || mins <= 0) { js.cancel(JOB); return }
            val every = maxOf(mins, 15) * 60_000L
            val cur = js.getPendingJob(JOB)
            if (!force && cur != null && cur.intervalMillis == every) return
            js.schedule(JobInfo.Builder(JOB, ComponentName(ctx, MailJob::class.java))
                .setPeriodic(every)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build())
        } catch (e: Exception) { }
    }

    /** Kiểm tra thư ở luồng nền, bỏ qua nếu vừa kiểm tra cách đây chưa tới gapMs. */
    fun syncAsync(ctx: Context, gapMs: Long = 60_000L) {
        val app = ctx.applicationContext
        if (!configured(app)) return
        val p = sp(app)
        val now = System.currentTimeMillis()
        if (now - p.getLong("tried", 0L) < gapMs) return
        p.edit().putLong("tried", now).apply()
        Thread { sync(app) }.start()
    }

    @Volatile private var running = false

    /** Tải thư mới về. Trả về null nếu ổn, hoặc câu lỗi để hiện cho người dùng. */
    fun sync(ctx: Context): String? {
        val app = ctx.applicationContext
        val c = cfg(app) ?: return "Chưa thêm hộp thư"
        if (running) return null
        running = true
        val p = sp(app)
        try {
            val seen = HashSet<String>()
            try { val a = JSONArray(p.getString("seen", "[]")); for (i in 0 until a.length()) seen.add(a.getString(i)) } catch (e: Exception) { }
            val first = !p.getBoolean("init", false)
            Pop3(c.host, c.port, c.sec).use { s ->
                s.login(c.user, c.pass)
                val uids = s.uidl()
                val sizes = try { s.list() } catch (e: IOException) { emptyMap() }
                val fresh = uids.entries.filter { it.value !in seen }.map { it.key }.sorted()
                // lần đầu chỉ lấy 15 thư mới nhất (và để ở trạng thái đã đọc); những thư cũ hơn coi như đã thấy
                for (n in fresh.takeLast(if (first) 15 else 50)) {
                    try {
                        val raw = if ((sizes[n] ?: 0) > 1_500_000) s.top(n, 80) else s.retr(n)
                        add(app, "mail:" + uids[n], MailParse.parse(raw), first)
                    } catch (e: IOException) { throw e } catch (e: Exception) { }
                }
                val all = JSONArray(); for (u in uids.values) all.put(u)
                p.edit().putString("seen", all.toString()).putBoolean("init", true).putLong("last", System.currentTimeMillis()).putString("err", "").apply()
            }
            return null
        } catch (e: Exception) {
            val msg = explain(e)
            p.edit().putString("err", msg).apply()
            return msg
        } finally { running = false }
    }

    private fun add(ctx: Context, key: String, m: MailParse.Msg, read: Boolean) {
        val title = m.from.ifBlank { m.addr }.ifBlank { "(Không rõ người gửi)" }
        val subject = m.subject.ifBlank { "(Không có tiêu đề)" }
        val snippet = m.body.replace(Regex("\\s+"), " ").trim().take(140)
        val text = if (snippet.isBlank()) subject else "$subject — $snippet"
        val full = buildString {
            append(subject); append("\n\n")
            append(m.body.ifBlank { "(Thư không có nội dung chữ)" })
            if (m.attach.isNotEmpty()) { append("\n\n📎 "); append(m.attach.joinToString(", ")) }
        }
        val now = System.currentTimeMillis()
        val t = if (m.date in 1..now) m.date else now
        NotifStore.addMail(ctx, key, PKG, APP, title, text, t, full, read)
    }

    /** Thử đăng nhập (không tải thư). Trả về câu kết quả. */
    fun test(host: String, port: Int, sec: String, user: String, pass: String): String =
        try {
            Pop3(host, port, sec).use { s ->
                s.login(user, pass)
                val n = s.uidl().size
                "Kết nối thành công: có $n thư trên máy chủ."
            }
        } catch (e: Exception) { explain(e) }

    private fun explain(e: Exception): String = when {
        e is UnknownHostException -> "Không tìm thấy máy chủ. Kiểm tra lại địa chỉ."
        e is SocketTimeoutException -> "Hết thời gian chờ. Kiểm tra cổng, mạng hoặc VPN của công ty."
        e is SSLPeerUnverifiedException -> "Chứng chỉ của máy chủ không khớp với địa chỉ đã nhập."
        e is SSLException -> "Kết nối bảo mật thất bại. Thử đổi cổng (995 với SSL/TLS, 110 với STARTTLS) hoặc kiểu bảo mật."
        e is EOFException -> "Máy chủ đóng kết nối giữa chừng."
        e is IOException && (e.message ?: "").startsWith("-ERR") -> "Máy chủ từ chối: " + (e.message ?: "").removePrefix("-ERR").trim().ifBlank { "sai tên đăng nhập hoặc mật khẩu" }
        e is java.net.ConnectException -> "Không kết nối được máy chủ. Kiểm tra cổng, mạng hoặc VPN."
        else -> "Lỗi: " + (e.message ?: e.javaClass.simpleName)
    }
}

class MailJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        Thread {
            try { Mail.sync(app) } finally { jobFinished(params, false) }
        }.start()
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean = false
}

/** Mã hoá mật khẩu hộp thư bằng khoá AES nằm trong Android Keystore (khoá không rời khỏi máy). */
object MailCrypt {
    private const val ALIAS = "viethub_mail"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        return kg.generateKey()
    }

    fun enc(s: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val ct = c.doFinal(s.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv + ct, Base64.NO_WRAP)
    }

    /** null nếu không giải mã được (ví dụ khôi phục sao lưu sang máy khác: phải nhập lại mật khẩu). */
    fun dec(s: String): String? = try {
        val b = Base64.decode(s, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
        String(c.doFinal(b, 12, b.size - 12), Charsets.UTF_8)
    } catch (e: Exception) { null }
}

/** Máy khách POP3 tối thiểu: USER/PASS, UIDL, LIST, RETR, TOP, QUIT. Không có DELE. */
class Pop3(private val host: String, private val port: Int, private val sec: String) : Closeable {
    private var sock: Socket? = null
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

    private fun line(): String {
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

    private fun send(cmd: String) { val o = out ?: throw IOException("Chưa kết nối"); o.write((cmd + "\r\n").toByteArray(Charsets.ISO_8859_1)); o.flush() }

    private fun ok(cmd: String): String {
        send(cmd)
        val r = line()
        if (!r.startsWith("+OK")) throw IOException(r.ifBlank { "-ERR" })
        return r
    }

    private fun multi(): List<String> {
        val l = ArrayList<String>()
        var total = 0
        while (true) {
            var s = line()
            if (s == ".") break
            if (s.startsWith("..")) s = s.substring(1)   // bỏ dấu chấm chèn thêm của POP3
            total += s.length + 2
            if (total > 4_000_000) throw IOException("Thư quá lớn")
            l.add(s)
        }
        return l
    }

    fun login(user: String, pass: String) {
        val base = Socket()
        base.connect(InetSocketAddress(host, port), 15_000)
        base.soTimeout = 25_000
        if (sec == "ssl") attach(tls(base)) else attach(base)
        val g = line()
        if (!g.startsWith("+OK")) throw IOException(g)
        if (sec == "starttls") { ok("STLS"); attach(tls(sock!!)) }
        ok("USER $user")
        ok("PASS $pass")
    }

    /** Số thư -> mã định danh duy nhất của thư (UIDL). */
    fun uidl(): Map<Int, String> {
        ok("UIDL")
        val m = LinkedHashMap<Int, String>()
        for (l in multi()) { val p = l.trim().split(" ", limit = 2); val n = p[0].toIntOrNull(); if (n != null && p.size == 2) m[n] = p[1].trim() }
        return m
    }

    fun list(): Map<Int, Int> {
        ok("LIST")
        val m = HashMap<Int, Int>()
        for (l in multi()) { val p = l.trim().split(" "); val n = p[0].toIntOrNull(); val sz = p.getOrNull(1)?.toIntOrNull(); if (n != null && sz != null) m[n] = sz }
        return m
    }

    fun retr(n: Int): String { ok("RETR $n"); return multi().joinToString("\n") }
    fun top(n: Int, lines: Int): String { ok("TOP $n $lines"); return multi().joinToString("\n") }

    override fun close() {
        try { send("QUIT") } catch (e: Exception) { }
        try { sock?.close() } catch (e: Exception) { }
    }
}
