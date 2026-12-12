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
    private val WS_RUN = Regex("\\s+")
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

    // ---- đồng bộ thư cũ / dung lượng / tự tải ----
    /** false = chỉ thư trong 30 ngày gần đây, true = đồng bộ tất cả thư trên máy chủ (mặc định). */
    fun histAll(ctx: Context) = sp(ctx).getBoolean("histAll", true)
    /** Dung lượng tối đa của một thư để đồng bộ (MB): 2, 5, 10 hoặc 25 (= tối đa). Thư lớn hơn chỉ tải phần đầu. */
    fun maxMb(ctx: Context) = sp(ctx).getInt("maxMb", 10)
    fun autoFull(ctx: Context) = sp(ctx).getBoolean("autoFull", false)
    /** true = xem / tải thư dạng Plain (chữ thuần, nhẹ); false = HTML đầy đủ (ảnh nhúng, định dạng). */
    fun viewPlain(ctx: Context) = sp(ctx).getBoolean("viewPlain", false)
    /** true = bố cục như Outlook trên máy tính (thu nhỏ vừa màn hình, phóng to bằng hai ngón); false = chữ vừa màn hình điện thoại. */
    fun viewPc(ctx: Context) = sp(ctx).getBoolean("viewPc", true)
    fun saveLayout(ctx: Context, pc: Boolean) { sp(ctx).edit().putBoolean("viewPc", pc).apply() }
    /** Số thư trên máy chủ ở lần kiểm tra gần nhất (-1 nếu chưa biết) và số thư đã về máy. */
    fun total(ctx: Context) = sp(ctx).getInt("total", -1)
    fun stored(ctx: Context) = NotifStore.snapshot(ctx).count { it.pkg == PKG && !it.out }

    fun saveSync(ctx: Context, histAll: Boolean, maxMb: Int, autoFull: Boolean, plain: Boolean) {
        val p = sp(ctx)
        // chuyển từ "30 ngày" sang "tất cả": quét lại danh sách để lấy thêm thư cũ (thư đã có trên máy không bị tải lại)
        val widen = histAll && !p.getBoolean("histAll", true)
        val e = p.edit().putBoolean("histAll", histAll).putInt("maxMb", maxMb).putBoolean("autoFull", autoFull).putBoolean("viewPlain", plain)
        if (widen) e.putString("seen", "[]").putBoolean("init", false).putInt("gen", p.getInt("gen", 0) + 1)
        e.apply()
    }

    /** Quét lại toàn bộ hộp thư: thư đã có trên máy giữ nguyên, thư chưa có được tải về. */
    fun resync(ctx: Context) {
        val p = sp(ctx)
        p.edit().putString("seen", "[]").putBoolean("init", false).putInt("gen", p.getInt("gen", 0) + 1).apply()
        syncAsync(ctx, 0L)
    }

    /** Lưu cấu hình. pass rỗng = giữ mật khẩu cũ. Đổi máy chủ / tài khoản thì bắt đầu lại danh sách thư đã thấy. */
    fun save(ctx: Context, host: String, port: Int, sec: String, user: String, pass: String, minutes: Int) {
        val p = sp(ctx)
        val fromEws = p.getString("kind", "pop") == "ews"
        if (fromEws) clearLocal(ctx)      // đổi từ Exchange sang POP: bỏ thư đã tải của hộp thư cũ để khỏi trùng
        val changed = fromEws || p.getString("host", "") != host || p.getString("user", "") != user
        val e = p.edit().putString("kind", "pop").putString("host", host).putInt("port", port).putString("sec", sec).putString("user", user).putInt("minutes", minutes)
            .putBoolean("authFail", false)
        if (pass.isNotEmpty()) e.putString("pass", MailCrypt.enc(pass))
        if (changed) e.putString("seen", "[]").putBoolean("init", false).putString("err", "").putInt("gen", p.getInt("gen", 0) + 1)
        e.apply()
        schedule(ctx, true)
    }

    /** Gỡ hộp thư: xoá cấu hình, mật khẩu, và các thư đã tải về máy (thư trên máy chủ không bị đụng tới). */
    fun remove(ctx: Context) {
        val app = ctx.applicationContext
        Thread { try { ExchangeSync.removeAll(app) } catch (e: Exception) { } }.start()   // gỡ danh bạ và lịch Exchange đã ghi vào máy
        sp(ctx).edit().clear().apply()
        schedule(ctx, true)
        clearLocal(ctx)
        applyPush(ctx)
    }

    /** Xoá các thư đã tải về máy (danh sách và tệp), không đụng tới máy chủ. */
    private fun clearLocal(ctx: Context) {
        NotifStore.deleteApp(ctx, PKG)
        try { File(ctx.filesDir, "hub/mail").deleteRecursively() } catch (e: Exception) { }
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
        if (isEws(app)) return syncEws(app)
        if (running) return null
        running = true
        val p = sp(app)
        var rerun = false
        try {
            // bản cũ (trước 1.66) có thể đã đánh dấu "đã thấy" cả những thư chưa tải về: quét lại một lần, lấy tất cả thư
            if (p.getInt("syncVer", 0) < 2)
                p.edit().putInt("syncVer", 2).putBoolean("histAll", true).putString("seen", "[]").putBoolean("init", false).putInt("gen", p.getInt("gen", 0) + 1).apply()
            val gen = p.getInt("gen", 0)
            val seen = HashSet<String>()
            try { val a = JSONArray(p.getString("seen", "[]")); for (i in 0 until a.length()) seen.add(a.getString(i)) } catch (e: Exception) { }
            val first = !p.getBoolean("init", false)          // lần đầu / đang quét lại: thư để ở trạng thái đã đọc, không báo
            val histAll = p.getBoolean("histAll", false)
            val limit = p.getInt("maxMb", 10) * 1_000_000L
            val auto = p.getBoolean("autoFull", false)
            val plain = p.getBoolean("viewPlain", false)
            val fresh2 = ArrayList<String>()
            Pop3(c.host, c.port, c.sec).use { s ->
                s.login(c.user, c.pass)
                val uids = s.uidl()
                val sizes = try { s.list() } catch (e: IOException) { emptyMap() }
                // thư mới nhất trước; mỗi lượt tối đa 200 (lần đầu) / 50 thư, phần còn lại để lượt sau
                val fresh = uids.entries.filter { it.value !in seen }.map { it.key }.sortedDescending()
                val batch = if (first) 200 else 50
                val cut = System.currentTimeMillis() - 30L * 86_400_000L
                val done = HashSet<String>()
                var handled = 0
                var oldRun = 0
                var stopOld = false
                for (n in fresh) {
                    val uid = uids[n] ?: continue
                    if (stopOld) { done.add(uid); continue }
                    if (handled >= batch) break
                    try {
                        if (NotifStore.hasKey(app, "mail:$uid")) { done.add(uid); continue }
                        // chỉ lấy 30 ngày: đọc tiêu đề (rẻ) để biết ngày; gặp liên tiếp 25 thư cũ thì dừng, coi phần còn lại là cũ hơn
                        if (first && !histAll) {
                            val d = MailParse.parse(s.top(n, 0)).date
                            if (d in 1 until cut) { done.add(uid); if (++oldRun >= 25) stopOld = true; continue }
                            oldRun = 0
                        }
                        handled++
                        val size = (sizes[n] ?: 0).toLong()
                        val big = size > limit
                        val raw = if (big) s.top(n, 80) else s.retr(n, (limit + limit / 8).toInt())
                        add(app, "mail:$uid", MailParse.parse(raw), first, if (big) size else 0L)?.let { fresh2.add(it) }
                        if (auto && !big) try { saveLocal(app, uid, raw, plain) } catch (e: IOException) { }
                        done.add(uid)
                    } catch (e: IOException) { throw e } catch (e: Exception) { done.add(uid) }
                }
                val remaining = fresh.any { (uids[it] ?: "") !in done }
                val keep = JSONArray()
                for (u in uids.values) if (u in seen || u in done) keep.put(u)
                val ed = p.edit().putInt("total", uids.size).putLong("last", System.currentTimeMillis()).putString("err", "")
                // cài đặt đổi giữa chừng (quét lại): không ghi đè danh sách "đã thấy", chạy lại ngay sau đó
                if (p.getInt("gen", 0) == gen) ed.putString("seen", keep.toString()).putBoolean("init", !(first && remaining)) else rerun = true
                ed.apply()
                if (auto) try { prefetch(app, s, uids, sizes, limit, plain) } catch (e: Exception) { }
            }
            if (!first && fresh2.isNotEmpty() && p.getBoolean("notifyNew", true)) notifyNew(app, fresh2)
            return null
        } catch (e: Exception) {
            val msg = explain(e)
            p.edit().putString("err", msg).apply()
            return msg
        } finally {
            running = false
            if (rerun) Thread { sync(app) }.start()
        }
    }

    private fun dirOf(app: Context, uid: String) = File(File(app.filesDir, "hub/mail"), md5(uid))

    /** Lưu thư đầy đủ (.eml) và các tệp đính kèm / ảnh nhúng xuống máy: lần sau mở thư không cần mạng. */
    private fun saveLocal(app: Context, uid: String, raw: String, plain: Boolean = false) {
        val dir = dirOf(app, uid)
        dir.mkdirs()
        val f = MailParse.full(raw)
        f.parts.forEachIndexed { i, pt ->
            if (plain && pt.inline) return@forEachIndexed      // dạng Plain: bỏ ảnh nhúng cho nhẹ, vẫn giữ tệp đính kèm
            val out = File(dir, "f" + i + "_" + safe(pt.name))
            if (!out.exists() || out.length() != pt.bytes.size.toLong()) out.writeBytes(pt.bytes)
        }
        File(dir, "message.eml").writeText(raw, Charsets.ISO_8859_1)   // ghi sau cùng: có .eml nghĩa là đã tải xong
    }

    /** Tự tải nốt các thư đã có trong danh sách nhưng chưa tải đầy đủ (mới bật tự tải, hoặc trước đó vượt giới hạn dung lượng). */
    private fun prefetch(app: Context, s: Pop3, uids: Map<Int, String>, sizes: Map<Int, Int>, limit: Long, plain: Boolean) {
        val num = HashMap<String, Int>()
        for ((n, u) in uids) num[u] = n
        val todo = NotifStore.snapshot(app).filter { it.pkg == PKG && !it.out && it.key.startsWith("mail:") }
            .sortedByDescending { it.time }
            .map { it.key.removePrefix("mail:") }
            .filter { u -> val n = num[u]; n != null && (sizes[n] ?: 0) <= limit && !File(dirOf(app, u), "message.eml").exists() }
            .take(20)
        for (u in todo) {
            try { saveLocal(app, u, s.retr(num[u]!!, (limit + limit / 8).toInt()), plain) }
            catch (e: IOException) { return }      // kết nối có thể đã lệch: để lượt sau
            catch (e: Exception) { }
        }
    }

    /** Thêm thư vào danh sách. Trả về "người gửi\ntiêu đề" nếu là thư mới, null nếu đã có. big > 0: thư vượt giới hạn dung lượng nên mới tải phần đầu. */
    private fun add(ctx: Context, key: String, m: MailParse.Msg, read: Boolean, big: Long = 0L): String? {
        val title = m.from.ifBlank { m.addr }.ifBlank { "(Không rõ người gửi)" }
        val subject = m.subject.ifBlank { "(Không có tiêu đề)" }
        val snippet = m.body.take(4000).replace(WS_RUN, " ").trim().take(140)
        val text = if (snippet.isBlank()) subject else "$subject — $snippet"
        val full = buildString {
            append(subject); append("\n\n")
            append(m.body.ifBlank { "(Thư không có nội dung chữ)" })
            if (m.attach.isNotEmpty()) { append("\n"); for (a in m.attach) { append("\n"); append(FileIcons.emoji(a)); append(" "); append(a) } }
            if (big > 0) { append("\n\n⚠ Thư lớn ("); append("%.1f".format(big / 1_000_000.0)); append(" MB) vượt giới hạn đồng bộ nên mới tải phần đầu. Mở thư đầy đủ để tải về.") }
        }
        val now = System.currentTimeMillis()
        val t = if (m.date in 1..now) m.date else now
        val meta = (m.replyTo.ifBlank { m.addr }) + "\n" + m.subject.replace('\n', ' ') + "\n" + m.msgId.replace('\n', ' ') + "\n" + user(ctx) +
            "\n" + (if (m.hasFile || (big > 0 && m.mixed)) "1" else "0")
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

    /** Đổi chu kỳ kiểm tra thư mới (chế độ thường), dùng chung cho POP3 và Exchange. */
    fun saveMinutes(ctx: Context, minutes: Int) {
        sp(ctx).edit().putInt("minutes", minutes).apply()
        schedule(ctx, true)
    }

    /** Đang có một lượt đồng bộ chạy. */
    fun busy() = running

    /** Exchange đã báo sai mật khẩu: không tự thử lại cho tới khi người dùng nhập lại. */
    fun authFailed(ctx: Context) = sp(ctx).getBoolean("authFail", false)

    // ---------- Exchange (EWS) ----------
    // Một hộp thư duy nhất, loại "pop" (mặc định) hoặc "ews". Với Exchange: host = máy chủ, user = email, euser = tên đăng nhập
    // riêng (nếu khác email), edomain = domain Windows, pin = vân tay chứng chỉ đã tin cậy thủ công. VietHub chỉ đọc và gửi thư.

    fun isEws(ctx: Context) = sp(ctx).getString("kind", "pop") == "ews"
    fun ewsUser(ctx: Context) = sp(ctx).getString("euser", "").orEmpty()
    fun ewsDomain(ctx: Context) = sp(ctx).getString("edomain", "").orEmpty()
    fun ewsPin(ctx: Context) = sp(ctx).getString("pin", "").orEmpty()

    /** Địa chỉ máy chủ như người dùng đã nhập: host, thêm :cổng nếu khác 443, thêm đường dẫn nếu khác mặc định. */
    fun ewsServerText(ctx: Context): String {
        val p = sp(ctx)
        val port = p.getInt("port", 443)
        val path = p.getString("ewsPath", "/EWS/Exchange.asmx").orEmpty()
        return p.getString("host", "").orEmpty() + (if (port != 443) ":$port" else "") + (if (path != "/EWS/Exchange.asmx" && path.isNotEmpty()) path else "")
    }

    fun ewsCfg(ctx: Context): EwsClient.Cfg? {
        val p = sp(ctx)
        if (p.getString("kind", "pop") != "ews") return null
        val host = p.getString("host", "").orEmpty()
        val email = p.getString("user", "").orEmpty()
        val enc = p.getString("pass", "").orEmpty()
        if (host.isBlank() || email.isBlank() || enc.isBlank()) return null
        val pass = MailCrypt.dec(enc) ?: return null
        val c = EwsClient.Cfg()
        c.host = host
        c.port = p.getInt("port", 443)
        c.path = p.getString("ewsPath", "/EWS/Exchange.asmx") ?: "/EWS/Exchange.asmx"
        c.email = email
        c.user = p.getString("euser", "").orEmpty()
        c.domain = p.getString("edomain", "").orEmpty()
        c.pass = pass
        c.pin = p.getString("pin", "").orEmpty()
        return c
    }

    /** Lưu hộp thư Exchange. pass rỗng = giữ mật khẩu cũ. Đổi từ POP sang Exchange thì bỏ thư POP đã tải để khỏi trùng. */
    fun saveEws(ctx: Context, email: String, pass: String, server: String, domain: String, username: String, pin: String, minutes: Int) {
        val p = sp(ctx)
        val sc = EwsClient.Cfg()
        EwsClient.parseServer(sc, server)
        val fromPop = p.getString("kind", "pop") != "ews"
        if (fromPop) clearLocal(ctx)
        val changed = fromPop || p.getString("host", "") != sc.host || p.getString("user", "") != email ||
            p.getString("euser", "") != username || p.getString("edomain", "") != domain
        val e = p.edit().putString("kind", "ews").putString("host", sc.host).putInt("port", sc.port).putString("ewsPath", sc.path)
            .putString("user", email).putString("euser", username).putString("edomain", domain).putString("pin", pin).putInt("minutes", minutes)
        if (pass.isNotEmpty()) e.putString("pass", MailCrypt.enc(pass))
        if (fromPop) e.putBoolean("histAll", false)      // lần đầu chỉ lấy 30 ngày gần đây cho nhanh
        if (changed || pass.isNotEmpty()) e.putBoolean("authFail", false)
        if (changed) e.putString("seen", "[]").putBoolean("init", false).putString("err", "").putInt("gen", p.getInt("gen", 0) + 1)
        e.apply()
        schedule(ctx, true)
    }

    /** Thử đăng nhập Exchange (không tải thư). Trả về câu kết quả, bắt đầu bằng "Kết nối thành công" nếu ổn. */
    fun testEws(email: String, pass: String, server: String, domain: String, username: String, pin: String): String =
        try {
            val c = EwsClient.Cfg()
            EwsClient.parseServer(c, server)
            c.email = email; c.user = username; c.domain = domain; c.pass = pass; c.pin = pin
            if (c.host.isBlank()) "Nhập địa chỉ máy chủ."
            else {
                val n = EwsClient(c).use { it.ping() }
                if (n >= 0) "Kết nối thành công: Hộp thư đến có $n thư." else "Kết nối thành công."
            }
        } catch (e: Exception) { explain(e) }

    /** Lấy vân tay SHA-256 chứng chỉ của máy chủ (chưa kiểm tra tin cậy). Trả về (vân tay, lỗi). */
    fun fingerprint(server: String): Pair<String?, String?> =
        try {
            val c = EwsClient.Cfg()
            EwsClient.parseServer(c, server)
            if (c.host.isBlank()) null to "Nhập địa chỉ máy chủ trước."
            else EwsClient.fetchFingerprint(c.host, c.port) to null
        } catch (e: Exception) { null to explain(e) }

    private fun h16(id: String) = md5(id).take(16)

    /** Đồng bộ Hộp thư đến qua EWS: cùng cách làm với POP3 (danh sách "đã thấy", thư mới nhất trước, mỗi lượt có hạn mức). */
    private fun syncEws(app: Context): String? {
        val c = ewsCfg(app) ?: return "Chưa thêm hộp thư"
        val p = sp(app)
        // sai mật khẩu thì dừng tự thử lại: thử liên tục có thể làm khoá tài khoản miền của công ty
        if (p.getBoolean("authFail", false)) return p.getString("err", "").orEmpty().ifBlank { "Sai tên đăng nhập hoặc mật khẩu. Vào Cài đặt > Hộp thư để nhập lại." }
        if (running) return null
        running = true
        var rerun = false
        try {
            val gen = p.getInt("gen", 0)
            val seen = HashSet<String>()
            try { val a = JSONArray(p.getString("seen", "[]")); for (i in 0 until a.length()) seen.add(a.getString(i)) } catch (e: Exception) { }
            val first = !p.getBoolean("init", false)          // lần đầu / đang quét lại: thư để ở trạng thái đã đọc, không báo
            val histAll = p.getBoolean("histAll", false)
            val limit = p.getInt("maxMb", 10) * 1_000_000L
            val auto = p.getBoolean("autoFull", false)
            val plain = p.getBoolean("viewPlain", false)
            val fresh2 = ArrayList<String>()
            EwsClient(c).use { s ->
                val lst = s.list(if (first && histAll) 3000 else if (first) 400 else 100)
                val items = lst.items
                val fresh = items.filter { h16(it.id) !in seen }
                val batch = if (first) 200 else 50
                val cut = System.currentTimeMillis() - 30L * 86_400_000L
                val done = HashSet<String>()
                var handled = 0
                var stopOld = false
                for (m in fresh) {
                    val h = h16(m.id)
                    if (stopOld) { done.add(h); continue }
                    if (handled >= batch) break
                    try {
                        val key = "mail:" + m.id
                        if (NotifStore.hasKey(app, key)) { done.add(h); continue }
                        // danh sách đã xếp mới nhất trước: gặp thư quá 30 ngày thì phần còn lại cũng cũ hơn
                        if (first && !histAll && m.date in 1 until cut) { stopOld = true; done.add(h); continue }
                        handled++
                        val big = m.size > limit
                        val raw = if (big) s.headers(m.id) else String(s.mime(m.id), Charsets.ISO_8859_1)
                        val note = add(app, key, MailParse.parse(raw), first, if (big) m.size else 0L)
                        if (note != null) fresh2.add(note)
                        if (auto && !big) try { saveLocal(app, m.id, raw, plain) } catch (e: IOException) { }
                        done.add(h)
                    } catch (e: EwsClient.AuthException) { throw e
                    } catch (e: EwsClient.EwsException) { if (e.code == "ErrorItemNotFound") done.add(h) else throw e
                    } catch (e: IOException) { throw e
                    } catch (e: Exception) { done.add(h) }
                }
                val remaining = fresh.any { h16(it.id) !in done }
                val keep = JSONArray()
                for (m in items) { val h = h16(m.id); if (h in seen || h in done) keep.put(h) }
                val ed = p.edit().putInt("total", if (lst.total >= 0) lst.total else items.size).putLong("last", System.currentTimeMillis()).putString("err", "")
                // cài đặt đổi giữa chừng (quét lại): không ghi đè danh sách "đã thấy", chạy lại ngay sau đó
                if (p.getInt("gen", 0) == gen) ed.putString("seen", keep.toString()).putBoolean("init", !(first && remaining)) else rerun = true
                ed.apply()
            }
            if (!first && fresh2.isNotEmpty() && p.getBoolean("notifyNew", true)) notifyNew(app, fresh2)
            try { ExchangeSync.maybeAsync(app) } catch (e: Exception) { }   // danh bạ và lịch Exchange (nếu người dùng bật), có giới hạn tần suất
            return null
        } catch (e: EwsClient.AuthException) {
            val msg = explain(e)
            p.edit().putString("err", msg).putBoolean("authFail", true).apply()
            return msg
        } catch (e: Exception) {
            val msg = explain(e)
            p.edit().putString("err", msg).apply()
            return msg
        } finally {
            running = false
            if (rerun) Thread { sync(app) }.start()
        }
    }

    // ---------- gửi thư (SMTP) ----------

    class SmtpCfg(val host: String, val port: Int, val sec: String, val user: String, val pass: String, val from: String)

    fun smtpHost(ctx: Context) = sp(ctx).getString("smtpHost", "").orEmpty()
    fun smtpPort(ctx: Context) = sp(ctx).getInt("smtpPort", 465)
    fun smtpSec(ctx: Context) = sp(ctx).getString("smtpSec", "ssl") ?: "ssl"
    fun smtpSame(ctx: Context) = sp(ctx).getBoolean("smtpSame", true)
    fun smtpUser(ctx: Context) = sp(ctx).getString("smtpUser", "").orEmpty()
    fun smtpFrom(ctx: Context) = if (isEws(ctx)) sp(ctx).getString("user", "").orEmpty() else sp(ctx).getString("from", "").orEmpty()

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

    fun smtpConfigured(ctx: Context) = isEws(ctx) || smtpCfg(ctx) != null

    /** Trả lời một thư. meta = "địa chỉ\ntiêu đề\nMessage-ID" của thư gốc. Trả về null nếu gửi được, hoặc câu lỗi. */
    fun reply(ctx: Context, meta: String, text: String): String? {
        val ews = ewsCfg(ctx)
        val c = smtpCfg(ctx)
        if (ews == null && c == null) return "Chưa cài đặt gửi thư (SMTP). Vào Cài đặt > Hộp thư."
        val p = meta.split("\n")
        val to = p.getOrNull(0).orEmpty().trim()
        if (!to.contains("@")) return "Thư này không có địa chỉ người gửi để trả lời."
        val sub = p.getOrNull(1).orEmpty().trim().ifBlank { "(Không có tiêu đề)" }
        val subject = if (sub.startsWith("Re:", true)) sub else "Re: $sub"
        return try {
            if (ews != null) {
                val data = MailSend.build(ews.email, to, subject, text, p.getOrNull(2).orEmpty().trim())
                sendQueued(ctx, ews, data.toByteArray(Charsets.ISO_8859_1))
            } else if (c != null) {
                val data = MailSend.build(c.from, to, subject, text, p.getOrNull(2).orEmpty().trim())
                Smtp(c.host, c.port, c.sec).use { s -> s.login(c.user, c.pass); s.send(c.from, to, data) }
            }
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
            if (pushOn(app) && configured(app)) { if (!MailPush.alive) app.startForegroundService(i) } else app.stopService(i)
        } catch (e: Exception) { }
    }

    private fun unreadMails(ctx: Context) = NotifStore.snapshot(ctx).filter { it.pkg == PKG && !it.out && !it.read }
        .sortedByDescending { it.time }.map { it.title + "\n" + it.meta.split("\n").getOrNull(1).orEmpty() }

    /** Cập nhật thông báo thư đang hiện: còn thư chưa mở thì giữ, đọc hết mới gỡ. Đã gạt đi thì không đăng lại. */
    fun syncNotif(ctx: Context) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (nm.activeNotifications.none { it.id == 7301 }) return
            val list = unreadMails(ctx)
            if (list.isEmpty()) nm.cancel(7301) else notifyNew(ctx, list, true)
        } catch (e: Exception) { }
    }

    private fun notifyNew(ctx: Context, fresh: List<String>, quiet: Boolean = false) {
        try {
            val list = unreadMails(ctx).ifEmpty { fresh }
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(NotificationChannel("mailnew", "Thư mới", NotificationManager.IMPORTANCE_DEFAULT))
            val one = list.size == 1
            val f = list.first().split("\n")
            val title = if (one) f[0] else "${list.size} thư chưa đọc"
            val text = if (one) f.getOrElse(1) { "" } else list.take(3).joinToString("\n") { it.replace("\n", " · ") }
            val pi = PendingIntent.getActivity(ctx, 0,
                Intent(ctx, MainActivity::class.java).putExtra("openTab", "mail").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val big = try {
                val d = ctx.getDrawable(R.drawable.ic_app_mail)!!
                val b = android.graphics.Bitmap.createBitmap(128, 128, android.graphics.Bitmap.Config.ARGB_8888)
                d.setBounds(0, 0, 128, 128); d.draw(android.graphics.Canvas(b)); b
            } catch (e: Exception) { null }
            nm.notify(7301, Notification.Builder(ctx, "mailnew").setSmallIcon(R.drawable.ic_stat_mail).setLargeIcon(big).setContentTitle(title)
                .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(pi).setAutoCancel(false).setOnlyAlertOnce(quiet).build())
        } catch (e: Exception) { }
    }

    /** Làm mới ngay (kéo xuống để làm mới): chạy ở luồng nền, gọi cb(lỗi hoặc null) ở luồng nền. */
    fun syncNow(ctx: Context, cb: (String?) -> Unit) {
        val app = ctx.applicationContext
        Thread { cb(if (configured(app)) sync(app) else "Chưa thêm hộp thư") }.start()
    }

    // ---------- tải toàn bộ thư ----------

    /** Gửi thư trả lời HTML có ảnh nhúng và tệp đính kèm (từ màn hình soạn thư). Trả về null nếu thành công, ngược lại là lời báo lỗi. */
    fun outbox(ctx: Context) = File(ctx.filesDir, "hub/outbox").apply { mkdirs() }

    /** Lưu vào "Đang gửi" trước, gửi xong mới xoá: gửi lỗi thì thư còn đó để gửi lại. */
    fun sendQueued(ctx: Context, cfg: EwsClient.Cfg, mime: ByteArray, file: File = File(outbox(ctx), "${System.currentTimeMillis()}.eml"),
                   progress: ((Int, String) -> Unit)? = null) {
        progress?.invoke(30, "Đang lưu vào Đang gửi…")
        file.writeBytes(mime)
        progress?.invoke(50, "Đang gửi lên Exchange…")
        EwsClient(cfg).use { it.sendMail(mime) }
        progress?.invoke(95, "Đang hoàn tất…")
        file.delete()
    }

    fun sendRich(ctx: Context, to: List<String>, cc: List<String>, subject: String, text: String, html: String,
                 inlines: List<MailSend.Part>, atts: List<MailSend.Part>, inReplyTo: String,
                 progress: ((Int, String) -> Unit)? = null): String? {
        val ews = ewsCfg(ctx)
        val c = smtpCfg(ctx)
        if (ews == null && c == null) return "Chưa cài đặt gửi thư (SMTP). Vào Cài đặt > Hộp thư."
        return try {
            if (ews != null) {
                val data = MailSend.buildMime(ews.email, to, cc, subject, text, html, inlines, atts, inReplyTo)
                progress?.invoke(20, "Đang đóng gói thư…")
                sendQueued(ctx, ews, data.toByteArray(Charsets.ISO_8859_1), progress = progress)
            } else if (c != null) {
                progress?.invoke(15, "Đang đóng gói thư…")
                val data = MailSend.buildMime(c.from, to, cc, subject, text, html, inlines, atts, inReplyTo)
                progress?.invoke(22, "Đang kết nối máy chủ…")
                Smtp(c.host, c.port, c.sec).use { s ->
                    s.login(c.user, c.pass)
                    progress?.invoke(35, "Đang gửi…")
                    s.send(c.from, to + cc, data) { pc -> progress?.invoke(35 + pc * 60 / 100, "Đang gửi…") }   // 35% → 95% theo số byte đã gửi
                }
            }
            null
        } catch (e: Exception) { explain(e) }
    }

    class MailFile(val name: String, val type: String, val size: Long, val file: File, val inline: Boolean, val cid: String)
    class FullMail(val html: String, val text: String, val files: List<MailFile>, val to: String = "", val cc: String = "")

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
                val raw: String
                if (isEws(app)) {
                    val ec = ewsCfg(app) ?: return null to "Chưa thêm hộp thư."
                    raw = try {
                        String(EwsClient(ec).use { it.mime(uid) }, Charsets.ISO_8859_1)
                    } catch (e: EwsClient.EwsException) {
                        if (e.code == "ErrorItemNotFound") return null to "Thư không còn trên máy chủ (đã bị xoá hoặc chuyển đi)."
                        throw e
                    }
                } else {
                    val c = cfg(app) ?: return null to "Chưa thêm hộp thư."
                    raw = Pop3(c.host, c.port, c.sec).use { s ->
                        s.login(c.user, c.pass)
                        val n = s.uidl().entries.firstOrNull { it.value == uid }?.key
                            ?: return null to "Thư không còn trên máy chủ (đã bị xoá hoặc chuyển đi)."
                        s.retr(n, 25_000_000)
                    }
                }
                dir.mkdirs()
                eml.writeText(raw, Charsets.ISO_8859_1)
            }
            val rawText = eml.readText(Charsets.ISO_8859_1)
            val f = MailParse.full(rawText)
            val hd = MailParse.heads(rawText.take(100_000))
            val files = ArrayList<MailFile>()
            f.parts.forEachIndexed { i, p ->
                val out = File(dir, "f" + i + "_" + safe(p.name))
                if (!out.exists() || out.length() != p.bytes.size.toLong()) out.writeBytes(p.bytes)
                files.add(MailFile(p.name, p.type, p.bytes.size.toLong(), out, p.inline, p.cid))
            }
            if (files.any { !it.inline } && !File(dir, "attach1.idx").exists()) Thread { AttachIndex.build(app, uid, files) }.start()   // lập chỉ mục chữ trong tệp đính kèm để tìm theo nội dung
            return FullMail(f.html, f.text, files, hd.to, hd.cc) to null
        } catch (e: Exception) { return null to explain(e) }
    }

    /** true nếu lỗi do chứng chỉ máy chủ chưa được Android tin cậy (thường là CA nội bộ của công ty). */
    fun certError(e: Throwable?): Boolean {
        var t = e
        var n = 0
        while (t != null && n < 8) {
            if (t is java.security.cert.CertificateException || t is java.security.cert.CertPathValidatorException) return true
            t = t.cause; n++
        }
        return false
    }

    private fun ewsMsg(e: EwsClient.EwsException): String = when (e.code) {
        "http404" -> "Không thấy dịch vụ EWS ở địa chỉ này (404). Kiểm tra lại ô Máy chủ, hoặc nhập đủ dạng https://mail.congty.vn/EWS/Exchange.asmx."
        "http403" -> "Máy chủ cấm truy cập EWS (403). Có thể IT công ty đã tắt EWS cho tài khoản này."
        "ErrorAccessDenied" -> "Tài khoản không có quyền truy cập hộp thư này."
        "ErrorInvalidServerVersion" -> "Máy chủ Exchange không hỗ trợ phiên bản EWS mà VietHub yêu cầu (cần Exchange 2010 SP2 trở lên)."
        "ErrorServerBusy", "ErrorMailboxStoreUnavailable", "ErrorMailboxMoveInProgress" -> "Máy chủ Exchange đang bận hoặc hộp thư chưa sẵn sàng. Thử lại sau."
        "ErrorItemNotFound" -> "Thư không còn trên máy chủ."
        "ErrorSendAsDenied" -> "Máy chủ không cho gửi với địa chỉ này. Kiểm tra Email có đúng địa chỉ hộp thư chính."
        "authscheme" -> "Máy chủ chỉ cho đăng nhập kiểu Kerberos/Negotiate, VietHub chưa hỗ trợ. Nhờ IT bật Basic hoặc NTLM cho EWS."
        "nomime" -> "Máy chủ không trả nội dung thư."
        else -> "Máy chủ Exchange báo lỗi: " + (e.message ?: e.code)
    }

    fun explain(e: Exception): String = when {
        e is EwsClient.AuthException -> "Sai tên đăng nhập hoặc mật khẩu Exchange (hoặc tài khoản bị khoá). VietHub dừng tự thử lại để tránh khoá tài khoản: vào Cài đặt > Hộp thư để nhập lại."
        e is EwsClient.EwsException -> ewsMsg(e)
        e is javax.net.ssl.SSLException && certError(e) -> "Chứng chỉ của máy chủ chưa được tin cậy (thường là chứng chỉ nội bộ công ty). Trong Cài đặt > Hộp thư > Exchange, bấm “Tin cậy chứng chỉ máy chủ”."
        e is IOException && e.message == "ntlm-handshake" -> "Máy chủ không hoàn tất bước đăng nhập NTLM. Thử lại, hoặc nhờ IT bật Basic cho EWS."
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
