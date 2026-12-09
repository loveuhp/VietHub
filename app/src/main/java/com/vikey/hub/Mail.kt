package com.vikey.hub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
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
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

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
        try { File(ctx.filesDir, "hub/mail").deleteRecursively() } catch (e: Exception) { }
        applyPush(ctx)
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
            val fresh2 = ArrayList<String>()
            Pop3(c.host, c.port, c.sec).use { s ->
                s.login(c.user, c.pass)
                val uids = s.uidl()
                val sizes = try { s.list() } catch (e: IOException) { emptyMap() }
                val fresh = uids.entries.filter { it.value !in seen }.map { it.key }.sorted()
                // lần đầu chỉ lấy 15 thư mới nhất (và để ở trạng thái đã đọc); những thư cũ hơn coi như đã thấy
                for (n in fresh.takeLast(if (first) 15 else 50)) {
                    try {
                        val raw = if ((sizes[n] ?: 0) > 1_500_000) s.top(n, 80) else s.retr(n)
                        add(app, "mail:" + uids[n], MailParse.parse(raw), first)?.let { fresh2.add(it) }
                    } catch (e: IOException) { throw e } catch (e: Exception) { }
                }
                val all = JSONArray(); for (u in uids.values) all.put(u)
                p.edit().putString("seen", all.toString()).putBoolean("init", true).putLong("last", System.currentTimeMillis()).putString("err", "").apply()
            }
            if (!first && fresh2.isNotEmpty() && p.getBoolean("notifyNew", true)) notifyNew(app, fresh2)
            return null
        } catch (e: Exception) {
            val msg = explain(e)
            p.edit().putString("err", msg).apply()
            return msg
        } finally { running = false }
    }

    /** Thêm thư vào danh sách. Trả về "người gửi\ntiêu đề" nếu là thư mới, null nếu đã có. */
    private fun add(ctx: Context, key: String, m: MailParse.Msg, read: Boolean): String? {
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
        val meta = (m.replyTo.ifBlank { m.addr }) + "\n" + m.subject + "\n" + m.msgId
        val id = NotifStore.addMail(ctx, key, PKG, APP, title, text, t, full, read, meta)
        return if (id > 0) title + "\n" + subject else null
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

    // ---------- gửi thư (SMTP) ----------

    class SmtpCfg(val host: String, val port: Int, val sec: String, val user: String, val pass: String, val from: String)

    fun smtpHost(ctx: Context) = sp(ctx).getString("smtpHost", "").orEmpty()
    fun smtpPort(ctx: Context) = sp(ctx).getInt("smtpPort", 465)
    fun smtpSec(ctx: Context) = sp(ctx).getString("smtpSec", "ssl") ?: "ssl"
    fun smtpSame(ctx: Context) = sp(ctx).getBoolean("smtpSame", true)
    fun smtpUser(ctx: Context) = sp(ctx).getString("smtpUser", "").orEmpty()
    fun smtpFrom(ctx: Context) = sp(ctx).getString("from", "").orEmpty()

    fun saveOut(ctx: Context, host: String, port: Int, sec: String, same: Boolean, user: String, pass: String, from: String) {
        val e = sp(ctx).edit().putString("smtpHost", host).putInt("smtpPort", port).putString("smtpSec", sec)
            .putBoolean("smtpSame", same).putString("smtpUser", user).putString("from", from)
        if (pass.isNotEmpty()) e.putString("smtpPass", MailCrypt.enc(pass))
        e.apply()
    }

    fun smtpCfg(ctx: Context): SmtpCfg? {
        val p = sp(ctx)
        val host = p.getString("smtpHost", "").orEmpty()
        if (host.isBlank()) return null
        val same = p.getBoolean("smtpSame", true)
        val c = cfg(ctx)
        val user = (if (same) c?.user else p.getString("smtpUser", "")).orEmpty()
        val pass = (if (same) c?.pass else MailCrypt.dec(p.getString("smtpPass", "").orEmpty())).orEmpty()
        if (user.isBlank() || pass.isBlank()) return null
        val f = p.getString("from", "").orEmpty().trim()
        val from = if (f.contains("@")) f else if (user.contains("@")) user else return null
        return SmtpCfg(host, p.getInt("smtpPort", 465), p.getString("smtpSec", "ssl") ?: "ssl", user, pass, from)
    }

    fun smtpConfigured(ctx: Context) = smtpCfg(ctx) != null

    /** Trả lời một thư. meta = "địa chỉ\ntiêu đề\nMessage-ID" của thư gốc. Trả về null nếu gửi được, hoặc câu lỗi. */
    fun reply(ctx: Context, meta: String, text: String): String? {
        val c = smtpCfg(ctx) ?: return "Chưa cài đặt gửi thư (SMTP). Vào Cài đặt > Hộp thư."
        val p = meta.split("\n")
        val to = p.getOrNull(0).orEmpty().trim()
        if (!to.contains("@")) return "Thư này không có địa chỉ người gửi để trả lời."
        val sub = p.getOrNull(1).orEmpty().trim().ifBlank { "(Không có tiêu đề)" }
        val subject = if (sub.startsWith("Re:", true)) sub else "Re: $sub"
        return try {
            val data = MailSend.build(c.from, to, subject, text, p.getOrNull(2).orEmpty().trim())
            Smtp(c.host, c.port, c.sec).use { s -> s.login(c.user, c.pass); s.send(c.from, to, data) }
            null
        } catch (e: Exception) { explain(e) }
    }

    fun testSmtp(host: String, port: Int, sec: String, user: String, pass: String): String =
        try {
            Smtp(host, port, sec).use { it.login(user, pass) }
            "Kết nối gửi thư thành công: máy chủ chấp nhận đăng nhập."
        } catch (e: Exception) { explain(e) }

    // ---------- push mail ----------

    fun pushOn(ctx: Context) = sp(ctx).getBoolean("push", false)
    fun pushSec(ctx: Context) = sp(ctx).getInt("pushSec", 120)
    fun notifyNewOn(ctx: Context) = sp(ctx).getBoolean("notifyNew", true)

    fun savePush(ctx: Context, push: Boolean, sec: Int, notify: Boolean) {
        sp(ctx).edit().putBoolean("push", push).putInt("pushSec", sec).putBoolean("notifyNew", notify).apply()
        applyPush(ctx)
    }

    /** Bật / tắt dịch vụ nền “push mail” theo cài đặt. */
    fun applyPush(ctx: Context) {
        val app = ctx.applicationContext
        try {
            val i = Intent(app, MailPush::class.java)
            if (pushOn(app) && configured(app)) app.startForegroundService(i) else app.stopService(i)
        } catch (e: Exception) { }
    }

    private fun notifyNew(ctx: Context, list: List<String>) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(NotificationChannel("mailnew", "Thư mới", NotificationManager.IMPORTANCE_DEFAULT))
            val one = list.size == 1
            val f = list.first().split("\n")
            val title = if (one) f[0] else "${list.size} thư mới"
            val text = if (one) f.getOrElse(1) { "" } else list.take(3).joinToString("\n") { it.replace("\n", " · ") }
            val pi = PendingIntent.getActivity(ctx, 0,
                Intent(ctx, MainActivity::class.java).putExtra("openTab", "mail").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(7301, Notification.Builder(ctx, "mailnew").setSmallIcon(R.drawable.ic_stat).setContentTitle(title)
                .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(pi).setAutoCancel(true).build())
        } catch (e: Exception) { }
    }

    /** Làm mới ngay (kéo xuống để làm mới): chạy ở luồng nền, gọi cb(lỗi hoặc null) ở luồng nền. */
    fun syncNow(ctx: Context, cb: (String?) -> Unit) {
        val app = ctx.applicationContext
        Thread { cb(if (configured(app)) sync(app) else "Chưa thêm hộp thư") }.start()
    }

    // ---------- tải toàn bộ thư ----------

    class MailFile(val name: String, val type: String, val size: Long, val file: File, val inline: Boolean, val cid: String)
    class FullMail(val html: String, val text: String, val files: List<MailFile>)

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun safe(n: String): String {
        val s = n.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().take(80)
        return s.ifEmpty { "tep" }
    }

    /**
     * Tải toàn bộ một thư (HTML, ảnh nhúng, tệp đính kèm) về máy: lần đầu lấy từ máy chủ theo mã UIDL rồi lưu .eml,
     * các lần sau đọc lại từ máy. Trả về (thư, lỗi).
     */
    fun loadFull(ctx: Context, uid: String): Pair<FullMail?, String?> {
        val app = ctx.applicationContext
        val dir = File(File(app.filesDir, "hub/mail"), md5(uid))
        val eml = File(dir, "message.eml")
        try {
            if (!eml.exists()) {
                val c = cfg(app) ?: return null to "Chưa thêm hộp thư."
                val raw = Pop3(c.host, c.port, c.sec).use { s ->
                    s.login(c.user, c.pass)
                    val n = s.uidl().entries.firstOrNull { it.value == uid }?.key
                        ?: return null to "Thư không còn trên máy chủ (đã bị xoá hoặc chuyển đi)."
                    s.retr(n, 25_000_000)
                }
                dir.mkdirs()
                eml.writeText(raw, Charsets.ISO_8859_1)
            }
            val f = MailParse.full(eml.readText(Charsets.ISO_8859_1))
            val files = ArrayList<MailFile>()
            f.parts.forEachIndexed { i, p ->
                val out = File(dir, "f" + i + "_" + safe(p.name))
                if (!out.exists() || out.length() != p.bytes.size.toLong()) out.writeBytes(p.bytes)
                files.add(MailFile(p.name, p.type, p.bytes.size.toLong(), out, p.inline, p.cid))
            }
            return FullMail(f.html, f.text, files) to null
        } catch (e: Exception) { return null to explain(e) }
    }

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
