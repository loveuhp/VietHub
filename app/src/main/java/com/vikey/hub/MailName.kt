package com.vikey.hub

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Tên hiển thị của một địa chỉ email, lấy từ máy chủ Exchange (danh bạ chung của công ty) giống cách lấy ảnh đại diện.
 * Lưu ở files/hub/mailname. Không có tên thì ghi dấu "không có" 3 ngày sau mới hỏi lại; có tên thì làm mới sau 7 ngày.
 * Hộp thư POP3 không có danh bạ trên máy chủ nên giữ nguyên tên / địa chỉ hiện có.
 */
object MailName {
    private const val OK_TTL = 7L * 24 * 3600 * 1000
    private const val NONE_TTL = 3L * 24 * 3600 * 1000
    private val mem = LruCache<String, String>(200)
    private val busy = HashSet<String>()
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private fun dir(ctx: Context) = File(ctx.applicationContext.filesDir, "hub/mailname").also { it.mkdirs() }

    private fun key(addr: String): String =
        MessageDigest.getInstance("MD5").digest(addr.trim().lowercase().toByteArray()).joinToString("") { "%02x".format(it) }

    /** Tên đã tải về máy (nhanh, gọi ở luồng giao diện được); null nếu chưa có. */
    fun cached(ctx: Context, addr: String): String? {
        if (addr.isBlank()) return null
        val k = key(addr)
        mem.get(k)?.let { return it }
        val f = File(dir(ctx), "$k.txt")
        if (!f.exists()) return null
        val n = try { f.readText().trim() } catch (e: Exception) { "" }
        if (n.isEmpty()) return null
        mem.put(k, n); return n
    }

    /** Hỏi máy chủ khi chưa có tên (hoặc tên đã cũ). Có tên mới thì gọi onNew ở luồng giao diện. */
    fun ensure(ctx: Context, addr: String, onNew: (String) -> Unit) {
        val app = ctx.applicationContext
        if (addr.isBlank() || !Mail.isEws(app)) return
        val k = key(addr)
        val txt = File(dir(app), "$k.txt")
        val none = File(dir(app), "$k.none")
        val now = System.currentTimeMillis()
        if (txt.exists() && now - txt.lastModified() < OK_TTL) return
        if (none.exists() && now - none.lastModified() < NONE_TTL) return
        synchronized(busy) { if (!busy.add(k)) return }
        io.execute {
            try {
                val cfg = Mail.ewsCfg(app) ?: return@execute
                val list = try { EwsClient(cfg).use { it.resolveNames(addr.trim()) } }
                catch (e: EwsClient.EwsException) { none.writeText("1"); none.setLastModified(System.currentTimeMillis()); return@execute }
                val a = addr.trim()
                val hit = list.firstOrNull { it.email.equals(a, true) } ?: list.singleOrNull()
                val name = hit?.name.orEmpty().trim()
                if (name.isEmpty() || name.equals(a, true) || name.contains("@")) {
                    none.writeText("1"); none.setLastModified(System.currentTimeMillis()); return@execute
                }
                txt.writeText(name)
                none.delete()
                mem.put(k, name)
                ui.post { onNew(name) }
            } catch (e: Exception) {
                // lỗi mạng / đăng nhập: không ghi dấu, lần sau thử lại
            } finally { synchronized(busy) { busy.remove(k) } }
        }
    }
}
