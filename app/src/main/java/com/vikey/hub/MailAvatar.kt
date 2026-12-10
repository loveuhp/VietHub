package com.vikey.hub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Ảnh đại diện của người gửi thư, lấy từ máy chủ Exchange (hộp thư EWS) nếu người đó có ảnh.
 * Lưu ở files/hub/mailava (ảnh vuông 128px). Không có ảnh thì ghi dấu "không có" để 3 ngày sau mới hỏi lại;
 * có ảnh thì làm mới sau 7 ngày. Hộp thư POP3 không có ảnh trên máy chủ nên giữ avatar chữ cái.
 */
object MailAvatar {
    private const val SIZE = 128
    private const val OK_TTL = 7L * 24 * 3600 * 1000
    private const val NONE_TTL = 3L * 24 * 3600 * 1000
    private val mem = LruCache<String, Bitmap>(60)
    private val busy = HashSet<String>()
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private fun dir(ctx: Context) = File(ctx.applicationContext.filesDir, "hub/mailava").also { it.mkdirs() }

    private fun key(addr: String): String =
        MessageDigest.getInstance("MD5").digest(addr.trim().lowercase().toByteArray()).joinToString("") { "%02x".format(it) }

    /** Địa chỉ người gửi lưu ở dòng đầu của meta (nếu có dạng email). */
    fun addrOf(item: NotifStore.Item): String = item.meta.split("\n").getOrNull(0).orEmpty().trim().takeIf { it.contains("@") && !it.contains(" ") }.orEmpty()

    /** Ảnh đã tải về máy (nhanh, gọi ở luồng giao diện được). */
    fun cached(ctx: Context, addr: String): Bitmap? {
        if (addr.isBlank()) return null
        val k = key(addr)
        mem.get(k)?.let { return it }
        val f = File(dir(ctx), "$k.jpg")
        if (!f.exists()) return null
        val b = try { BitmapFactory.decodeFile(f.path) } catch (e: Exception) { null } ?: return null
        mem.put(k, b); return b
    }

    /** Hỏi máy chủ khi chưa có ảnh (hoặc ảnh đã cũ). Có ảnh mới thì gọi onNew ở luồng giao diện. */
    fun ensure(ctx: Context, addr: String, onNew: (Bitmap) -> Unit) {
        val app = ctx.applicationContext
        if (addr.isBlank() || !Mail.isEws(app)) return
        val k = key(addr)
        val jpg = File(dir(app), "$k.jpg")
        val none = File(dir(app), "$k.none")
        val now = System.currentTimeMillis()
        if (jpg.exists() && now - jpg.lastModified() < OK_TTL) return
        if (none.exists() && now - none.lastModified() < NONE_TTL) return
        synchronized(busy) { if (!busy.add(k)) return }
        io.execute {
            try {
                val cfg = Mail.ewsCfg(app) ?: return@execute
                val raw = try { EwsClient(cfg).use { it.userPhoto(addr.trim()) } }
                catch (e: EwsClient.EwsException) { none.writeText("1"); none.setLastModified(System.currentTimeMillis()); return@execute }
                if (raw == null) { none.writeText("1"); none.setLastModified(System.currentTimeMillis()); return@execute }
                val src = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: run { none.writeText("1"); return@execute }
                val s = minOf(src.width, src.height)
                val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
                Canvas(out).drawBitmap(src, Rect((src.width - s) / 2, (src.height - s) / 2, (src.width + s) / 2, (src.height + s) / 2), Rect(0, 0, SIZE, SIZE), null)
                jpg.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                none.delete()
                mem.put(k, out)
                ui.post { onNew(out) }
            } catch (e: Exception) {
                // lỗi mạng / đăng nhập: không ghi dấu, lần sau thử lại
            } finally { synchronized(busy) { busy.remove(k) } }
        }
    }
}
