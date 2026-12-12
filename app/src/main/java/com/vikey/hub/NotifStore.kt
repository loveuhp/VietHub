package com.vikey.hub

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** Kho thông báo đã gom: lưu file JSON trên máy, mới nhất ở đầu. Ghi file ở luồng nền. */
object NotifStore {
    class Item(
        val id: Long, val key: String, val pkg: String, val app: String,
        var title: String, var text: String, val time: Long,
        var read: Boolean, var pinned: Boolean,
        /** Nội dung đầy đủ (toàn bộ cuộc trò chuyện / các dòng của thông báo), rỗng nếu giống text. */
        var full: String = "",
        /** Tin do chính bạn gửi (trả lời), không phải tin đến. */
        var out: Boolean = false,
        /** Tên file ảnh đính kèm (trong files/hub/img), rỗng nếu không có ảnh. */
        var img: String = "",
        /** Là thông báo cuộc gọi (nhỡ / đến). */
        var call: Boolean = false,
        /** Người gửi đã thu hồi tin này sau khi VietHub nhận được: vẫn giữ nội dung gốc để bạn đọc. */
        var recalled: Boolean = false,
        /** Dữ liệu riêng của nguồn tin (thư POP3: địa chỉ người gửi, tiêu đề, Message-ID để trả lời). */
        var meta: String = ""
    ) {
        /** Cuộc trò chuyện: cùng ứng dụng + cùng tên người gửi / nhóm. */
        val conv: String get() = convId(pkg, title, key)
    }

    private const val MAX = 3000

    /** Mã cuộc trò chuyện: cùng ứng dụng + cùng tên người gửi / nhóm (không có tên thì theo khoá thông báo). */
    fun convId(pkg: String, title: String, key: String) =
        // thư: mỗi thư một dòng riêng (thư trả lời "mail:out:<giờ>|<uid>" thuộc cùng dòng với thư gốc)
        if (pkg == Mail.PKG && !key.startsWith("mail:out:") || pkg == Mail.PKG && key.contains('|')) pkg + "|" + (if (key.startsWith("mail:out:")) key.substringAfter('|') else key.removePrefix("mail:"))
        else pkg + "|" + title.trim().lowercase().ifBlank { key }
    private val items = ArrayList<Item>()
    private var loaded = false
    private var nextId = 1L
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    @Volatile private var saveQueued = false

    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }

    private fun file(ctx: Context) = File(File(ctx.filesDir, "hub").also { it.mkdirs() }, "items.json")

    private fun parse(a: JSONArray): List<Item> {
        val out = ArrayList<Item>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            out.add(Item(
                o.getLong("id"), o.getString("key"), o.getString("pkg"), o.optString("app"),
                o.optString("title"), o.optString("text"), o.getLong("time"),
                o.optBoolean("read"), o.optBoolean("pinned"), o.optString("full"), o.optBoolean("out"),
                o.optString("img"), o.optBoolean("call"), o.optBoolean("recalled"), o.optString("meta")
            ))
        }
        return out
    }

    private fun toJson(): JSONArray {
        val a = JSONArray()
        for (n in items) a.put(JSONObject()
            .put("id", n.id).put("key", n.key).put("pkg", n.pkg).put("app", n.app)
            .put("title", n.title).put("text", n.text).put("time", n.time)
            .put("read", n.read).put("pinned", n.pinned).put("full", n.full).put("out", n.out).put("img", n.img).put("call", n.call).put("recalled", n.recalled).put("meta", n.meta))
        return a
    }

    @Synchronized private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        try { items.addAll(parse(JSONArray(file(ctx).readText()))) } catch (e: Exception) { }
        nextId = (items.maxOfOrNull { it.id } ?: 0L) + 1
    }

    private val writeLock = Any()

    /** Chụp JSON dưới khoá (nhanh), còn ghi file ra đĩa thì ngoài khoá để không chặn luồng nhận thông báo / giao diện. */
    private fun save(ctx: Context) {
        try {
            val json: String
            val keep: Set<String>
            synchronized(this) {
                json = toJson().toString()
                keep = items.filter { it.img.isNotEmpty() }.map { it.img }.toSet()
            }
            synchronized(writeLock) {
                val f = file(ctx)
                val t = File(f.path + ".tmp")
                t.writeText(json)
                if (!t.renameTo(f)) { f.delete(); t.renameTo(f) }
            }
            Images.cleanup(ctx, keep)   // file ảnh mới lưu được giữ thêm 10 phút nên không xoá nhầm
        } catch (e: Exception) { }
    }

    /** Chỉ báo giao diện vẽ lại (không ghi file), dùng khi avatar mới được lưu. */
    fun refreshUi() { main.post { for (l in listeners) l() } }

    /** Lưu (gộp nhiều thay đổi liên tiếp thành một lần ghi) và báo cho giao diện vẽ lại. */
    private fun changed(ctx: Context) {
        val app = ctx.applicationContext
        if (!saveQueued) {
            saveQueued = true
            io.execute {
                try { Thread.sleep(400) } catch (e: InterruptedException) { }
                saveQueued = false
                save(app)
                Mail.syncNotif(app)
            }
        }
        main.post { for (l in listeners) l(); Badge.update(app) }
    }

    private fun trim(ctx: Context) {
        val days = ctx.getSharedPreferences("hub", Context.MODE_PRIVATE).getInt("keepDays", 30)
        if (days > 0) {
            val cut = System.currentTimeMillis() - days * 86_400_000L
            items.removeAll { !it.pinned && it.pkg != Mail.PKG && it.time < cut }
        }
        var i = items.size - 1
        while (items.size > MAX && i >= 0) { if (!items[i].pinned) items.removeAt(i); i-- }
    }

    private val recallDone = HashSet<String>()

    /**
     * Có người thu hồi một tin: đánh dấu đúng tin đó là "đã thu hồi" (giữ nguyên nội dung gốc), hoặc xoá nếu bạn tắt giữ lại.
     * Tin cần tìm: cùng giờ gửi (thông báo thay chữ của chính tin đó), không thì tin đến mới nhất ngay trước đó.
     * Gọi lại với cùng thông báo (ứng dụng đăng lại) không đánh dấu thêm tin nào khác.
     */
    private fun applyRecall(ctx: Context, key: String, pkg: String, app: String, title: String, notice: String, time: Long): Boolean {
        val cid = convId(pkg, title, key)
        val tag = cid + "|" + time + "|" + notice
        if (!recallDone.add(tag)) return false
        if (recallDone.size > 500) { recallDone.clear(); recallDone.add(tag) }
        val keep = ctx.getSharedPreferences("hub", Context.MODE_PRIVATE).getBoolean("recallKeep", true)
        val cand = items.filter { it.conv == cid && !it.out && !it.call }
        if (cand.any { it.recalled && Math.abs(it.time - time) < 2_000L }) return false   // đã xử lý từ trước
        var target = cand.firstOrNull { !it.recalled && Math.abs(it.time - time) < 2_000L }
        // không thấy tin cùng giờ: chỉ đoán "tin ngay trước" khi thông báo thu hồi vừa mới đến (không xử lý lại thông báo cũ)
        if (target == null && System.currentTimeMillis() - time < 120_000L)
            target = cand.filter { !it.recalled && it.time <= time + 2_000L }.maxByOrNull { it.time }
        if (target != null) {
            if (keep) target.recalled = true else items.remove(target)
            return true
        }
        if (keep) {
            items.add(0, Item(nextId++, key, pkg, app, title.trim(), notice.trim(), time, true, false, "", false, "", false, true))
            return true
        }
        return false
    }

    private const val CALL_WINDOW = 10 * 60_000L

    private fun isMissedItem(i: Item) = i.call && !i.out && (Calls.missed(i.text) || Calls.missed(i.title))

    /**
     * Cuộc gọi nhỡ thì chỉ hiện "nhỡ": xoá thông báo "cuộc gọi đến / đang đổ chuông" cùng người gọi trước đó.
     * Trả về true nếu thông báo mới là cuộc gọi thường nhưng đã có "nhỡ" của cùng người (bỏ qua, không thêm).
     */
    private fun dedupeCall(title: String, text: String, time: Long): Boolean {
        val id = Calls.identity(title, text)
        val missedNew = Calls.missed(title) || Calls.missed(text)
        fun same(i: Item): Boolean {
            if (!i.call || i.out || Math.abs(i.time - time) > CALL_WINDOW) return false
            val o = Calls.identity(i.title, i.text)
            return id.isEmpty() || o.isEmpty() || id.any { it in o }
        }
        if (missedNew) { items.removeAll { !isMissedItem(it) && same(it) }; return false }
        return items.any { isMissedItem(it) && same(it) }
    }

    /** Thêm thông báo mới; trả về id tin vừa thêm (hoặc tin trùng đã có), 0 nếu bỏ qua. Bỏ qua nếu y hệt thông báo gần nhất của cùng cuộc trò chuyện (app cập nhật lại). */
    @Synchronized fun add(ctx: Context, key: String, pkg: String, app: String, title: String, text: String, time: Long, full: String = "", img: String = "", call: Boolean = false): Long {
        load(ctx)
        when (Recall.kind(text)) {
            2 -> return 0L
            1 -> { if (applyRecall(ctx, key, pkg, app, title, text, time)) { trim(ctx); changed(ctx) }; return 0L }
        }
        if (call && dedupeCall(title, text, time)) return 0L
        val last = items.firstOrNull { it.key == key && !it.out }
        if (last != null && last.title == title && last.text == text) {
            // cùng nội dung nhưng app cập nhật phần đầy đủ (thêm tin trong cuộc trò chuyện): giữ bản mới nhất
            var ch = false
            if (full.isNotEmpty() && last.full != full) { last.full = full; ch = true }
            if (img.isNotEmpty() && last.img != img) { last.img = img; ch = true }
            if (ch) changed(ctx)
            return last.id
        }
        val item = Item(nextId++, key, pkg, app, title, text, time, false, false, full, false, img, call)
        items.add(0, item)
        trim(ctx)
        changed(ctx)
        return item.id
    }

    /** Thêm một thư POP3 (khoá "mail:<uid>" là duy nhất; thư đã có thì bỏ qua). */
    /** Đã có tin với khoá này chưa (dùng để khỏi tải lại thư đã có khi quét lại hộp thư). */
    @Synchronized fun hasKey(ctx: Context, key: String): Boolean { load(ctx); return items.any { it.key == key } }

    @Synchronized fun addMail(ctx: Context, key: String, pkg: String, app: String, title: String, text: String, time: Long, full: String, read: Boolean, meta: String = ""): Long {
        load(ctx)
        if (items.any { it.key == key }) return 0L
        val item = Item(nextId++, key, pkg, app, title, text, time, read, false, full)
        item.meta = meta
        items.add(0, item)
        trim(ctx)
        changed(ctx)
        return item.id
    }

    /** Thêm tin do chính bạn gửi vào cuộc trò chuyện (trả lời từ VietHub hoặc từ ứng dụng gốc). */
    @Synchronized fun addOutgoing(ctx: Context, key: String, pkg: String, app: String, title: String, text: String, time: Long) {
        load(ctx)
        val t = text.trim()
        if (t.isEmpty()) return
        val convId = convId(pkg, title, key)
        if (items.any { it.out && it.conv == convId && it.text == t && Math.abs(time - it.time) < 180_000L }) return
        items.add(0, Item(nextId++, key, pkg, app, title.trim(), t, time, true, false, "", true))
        trim(ctx)
        changed(ctx)
    }

    /**
     * Chạy một lần sau khi nâng cấp: bỏ những ảnh bên phải đã lưu nhầm là avatar (giống avatar của cuộc trò chuyện, giống biểu tượng ứng dụng,
     * hoặc ảnh nhỏ kiểu avatar ở thông báo nhật ký Zalo). Bỏ rồi thì dòng không còn ảnh nhầm; ảnh bài viết thật sẽ được lấy lại ở thông báo sau.
     * Trả về số tin đã sửa.
     */
    @Synchronized fun dropAvatarImages(ctx: Context): Int {
        load(ctx)
        var n = 0
        for (it in items) {
            if (it.img.isEmpty() || it.pkg == Mail.PKG) continue
            try {
                val b = Images.load(ctx, it.img, 160) ?: continue
                val avatars = ArrayList<android.graphics.Bitmap>()
                Avatars.forConv(ctx, it.pkg, it.title, it.conv)?.let { a -> avatars.add(a) }
                try {
                    val d = ctx.packageManager.getApplicationIcon(it.pkg)
                    val w = maxOf(1, d.intrinsicWidth); val h = maxOf(1, d.intrinsicHeight)
                    val ib = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                    d.setBounds(0, 0, w, h); d.draw(android.graphics.Canvas(ib)); avatars.add(ib)
                } catch (e: Exception) { }
                var bad = Images.isAvatar(b, avatars)
                if (!bad && it.pkg.startsWith("com.zing.zalo") && (ZaloDiary.isDiaryTitle(it.title) || Fmt.fold(it.title.trim()) == "zalo")) {
                    // thông báo nhật ký Zalo không kèm ảnh bài: ảnh nhỏ kiểu avatar chắc chắn không phải ảnh bài (ảnh chụp bài lớn hơn nhiều)
                    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(Images.file(ctx, it.img).path, o)
                    if (maxOf(o.outWidth, o.outHeight) in 1..360) bad = true
                }
                if (bad) { it.img = ""; n++ }
            } catch (e: Exception) { }
        }
        if (n > 0) changed(ctx)
        return n
    }

    /** Chạy một lần sau khi nâng cấp (1.104): cuộc gọi Zalo đã gom chung dưới tiêu đề chung thì chuyển về đúng cuộc hội thoại của người gọi. Trả về số tin đã chuyển. */
    @Synchronized fun regroupZaloCalls(ctx: Context): Int {
        load(ctx)
        var n = 0
        for (it in items) {
            if (!it.call || it.out || !it.pkg.startsWith("com.zing.zalo")) continue
            // 1.104 từng đổi nhầm tiêu đề thành "[Cuộc": dọn lại (tên gốc không còn thì về "Zalo")
            if (it.title.trim().startsWith("[") || it.title.trim().startsWith("(")) {
                val fix = ZaloCall.normalize(it.pkg, null, "Zalo", it.full.ifBlank { it.text })
                it.title = fix?.first ?: "Zalo"; if (fix != null) it.text = fix.second; n++; continue
            }
            val r = ZaloCall.normalize(it.pkg, null, it.title, it.text) ?: continue
            if (r.first != it.title || r.second != it.text) { it.title = r.first; it.text = r.second; n++ }
        }
        if (n > 0) changed(ctx)
        return n
    }

    /** Gắn ảnh (lấy ở luồng nền) vào tin đến mới nhất của thông báo có khoá này. */
    @Synchronized fun setImageById(ctx: Context, id: Long, img: String) {
        load(ctx)
        val n = items.firstOrNull { it.id == id } ?: return
        if (img.isNotEmpty() && n.img != img) { n.img = img; changed(ctx) }
    }

    @Synchronized fun setImage(ctx: Context, key: String, img: String) {
        load(ctx)
        val n = items.firstOrNull { it.key == key && !it.out } ?: return
        if (n.img != img) { n.img = img; changed(ctx) }
    }

    /**
     * Tách các thông báo nhật ký Zalo đã lưu (tiêu đề "Zalo") theo tên người, như tin mới. Sao lưu items.json thành items.json.bak trước.
     * Ghim / đã đọc nằm theo từng tin nên giữ nguyên. Trả về số tin đã đổi.
     */
    @Synchronized fun splitZaloDiary(ctx: Context): Int {
        load(ctx)
        save(ctx)
        try { val f = file(ctx); if (f.exists()) f.copyTo(File(f.path + ".bak"), true) } catch (e: Exception) { }
        var cnt = 0
        for (n in items) {
            if (n.out || n.call || !n.pkg.startsWith("com.zing.zalo")) continue
            val t = ZaloDiary.retitle(n.pkg, n.title, n.text)
            if (t != n.title) { n.title = t; cnt++ }
        }
        if (cnt > 0) changed(ctx)
        return cnt
    }

    /** Đánh dấu đã đọc mọi tin đến của một cuộc trò chuyện (đã đọc ở máy khác / ứng dụng gốc). */
    @Synchronized fun readConv(ctx: Context, conv: String) {
        load(ctx)
        var ch = false
        for (n in items) if (!n.read && !n.out && n.conv == conv) { n.read = true; ch = true }
        if (ch) changed(ctx)
    }

    /** Đối chiếu với thông báo đang hiện trên máy: tin chưa đọc mà thông báo gốc đã biến mất thì coi là đã đọc. */
    @Synchronized fun reconcile(ctx: Context, activeKeys: Set<String>, activeConvs: Set<String>) {
        load(ctx)
        var ch = false
        val keep = ctx.getSharedPreferences("hub", Context.MODE_PRIVATE).getStringSet("keepUnread", emptySet()).orEmpty()
        for (n in items) {
            if (n.key in keep) continue
            if (n.read || n.out || n.pkg == Mail.PKG) continue   // thư chỉ đã đọc khi bạn mở
            if (n.key in activeKeys || n.conv in activeConvs) continue
            n.read = true; ch = true
        }
        if (ch) changed(ctx)
    }

    /** Một tin trong danh sách MessagingStyle của thông báo (Zalo, Messenger, Telegram...). */
    class Msg(val out: Boolean, val text: String, val time: Long, val uri: android.net.Uri?)

    /**
     * Ghép từng tin của thông báo vào đúng cuộc trò chuyện (mỗi tin một mục, theo giờ gửi thật), giống thứ tự trong ứng dụng.
     * Tin đã có thì bỏ qua. Lần đầu thấy cuộc trò chuyện: lịch sử cũ coi là đã đọc, chỉ tin đến mới nhất là chưa đọc.
     */
    @Synchronized fun addMessages(ctx: Context, key: String, pkg: String, app: String, title: String, msgs: List<Msg>) {
        load(ctx)
        val cid = convId(pkg, title, key)
        val known = items.any { it.conv == cid }
        val lastIn = msgs.indexOfLast { !it.out }
        var ch = false
        msgs.forEachIndexed { i, m ->
            val t = m.text.trim()
            val rk = Recall.kind(t)
            if (rk == 2 || (rk == 1 && m.out)) return@forEachIndexed
            if (rk == 1) { if (applyRecall(ctx, key, pkg, app, title, t, m.time)) ch = true; return@forEachIndexed }
            val tol = if (m.out) 180_000L else 2_000L
            if (items.any { it.conv == cid && it.out == m.out && it.text == t && Math.abs(it.time - m.time) < tol }) return@forEachIndexed
            val isCall = !m.out && Calls.isCallText(t)
            if (isCall && dedupeCall(title, t, m.time)) return@forEachIndexed
            val read = m.out || (!known && i != lastIn)
            items.add(0, Item(nextId++, key, pkg, app, title.trim(), t, m.time, read, false, "", m.out, "", isCall))
            ch = true
        }
        if (ch) {
            items.sortByDescending { it.time }
            trim(ctx)
            changed(ctx)
        }
    }

    /** Gắn ảnh (lấy ở luồng nền) vào một tin cụ thể của cuộc trò chuyện. */
    @Synchronized fun setMsgImage(ctx: Context, cid: String, text: String, time: Long, img: String) {
        load(ctx)
        val n = items.firstOrNull { it.conv == cid && it.text == text.trim() && Math.abs(it.time - time) < 2_000L } ?: return
        if (n.img != img) { n.img = img; changed(ctx) }
    }

    @Synchronized fun markRead(ctx: Context, ids: Collection<Long>) {
        load(ctx)
        val set = ids.toSet()
        val done = items.filter { it.id in set && !it.read }
        done.forEach { it.read = true }
        if (done.isNotEmpty()) { changed(ctx); clearOriginals(ctx, done) }
    }

    /**
     * Vừa đọc trong VietHub: gỡ luôn thông báo gốc trên thanh thông báo. Cuộc trò chuyện / thông báo còn tin chưa đọc thì giữ lại.
     */
    private fun clearOriginals(ctx: Context, done: List<Item>) {
        if (!ctx.getSharedPreferences("hub", Context.MODE_PRIVATE).getBoolean("clearOrig", true)) return
        val unread = items.filter { !it.read && !it.out }
        HubListener.dismiss(done.map { it.key }.toSet(), done.map { it.conv }.toSet(),
            unread.map { it.key }.toSet(), unread.map { it.conv }.toSet())
    }

    @Synchronized fun setPinned(ctx: Context, ids: Collection<Long>, pinned: Boolean) {
        load(ctx)
        val set = ids.toSet()
        var ch = false
        for (n in items) if (n.id in set && n.pinned != pinned) { n.pinned = pinned; ch = true }
        if (ch) changed(ctx)
    }

    @Synchronized fun deleteIds(ctx: Context, ids: Collection<Long>) {
        load(ctx)
        val set = ids.toSet()
        if (items.removeAll { it.id in set }) changed(ctx)
    }

    /** Dọn thông báo quá hạn lưu giữ (gọi khi mở app). */
    @Synchronized fun purge(ctx: Context) { load(ctx); trim(ctx); changed(ctx) }

    @Synchronized fun snapshot(ctx: Context): List<Item> { load(ctx); return ArrayList(items) }

    @Synchronized fun setRead(ctx: Context, id: Long, read: Boolean) {
        load(ctx)
        val n = items.firstOrNull { it.id == id } ?: return
        if (n.read != read) { n.read = read; changed(ctx); if (read) clearOriginals(ctx, listOf(n)) }
    }

    /** Thông báo gốc bị gạt khỏi thanh trạng thái: coi như đã đọc. */
    @Synchronized fun readKey(ctx: Context, key: String) {
        load(ctx)
        var ch = false
        for (n in items) if (n.key == key && !n.read) { n.read = true; ch = true }
        if (ch) changed(ctx)
    }

    @Synchronized fun readAll(ctx: Context, pkg: String?) {
        load(ctx)
        val done = items.filter { !it.read && (pkg == null || it.pkg == pkg) }
        done.forEach { it.read = true }
        if (done.isNotEmpty()) { changed(ctx); clearOriginals(ctx, done) }
    }

    @Synchronized fun togglePin(ctx: Context, id: Long) {
        load(ctx)
        items.firstOrNull { it.id == id }?.let { it.pinned = !it.pinned; changed(ctx) }
    }

    @Synchronized fun delete(ctx: Context, id: Long) {
        load(ctx)
        if (items.removeAll { it.id == id }) changed(ctx)
    }

    /** Xoá mọi thông báo của một ứng dụng (giữ lại mục đã ghim). */
    @Synchronized fun deleteApp(ctx: Context, pkg: String) {
        load(ctx)
        if (items.removeAll { it.pkg == pkg && !it.pinned }) changed(ctx)
    }

    @Synchronized fun clear(ctx: Context) { load(ctx); items.clear(); changed(ctx) }

    @Synchronized fun exportBytes(ctx: Context): ByteArray { load(ctx); return toJson().toString().toByteArray() }

    /** Thay toàn bộ kho bằng dữ liệu từ file sao lưu (đã kiểm tra hợp lệ trước khi ghi đè). */
    @Synchronized fun importBytes(ctx: Context, b: ByteArray) {
        val list = parse(JSONArray(String(b)))
        load(ctx)
        items.clear(); items.addAll(list)
        nextId = (items.maxOfOrNull { it.id } ?: 0L) + 1
        changed(ctx)
    }
}
