package com.vikey.hub

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Ảnh đính kèm thông báo (ảnh trong tin nhắn Messenger / Zalo / Telegram, ảnh bài đăng Facebook...).
 * Android chỉ đưa ảnh vào thông báo ở 3 chỗ: EXTRA_PICTURE (BigPictureStyle), EXTRA_PICTURE_ICON (Android 12+)
 * và dataUri của từng tin trong MessagingStyle. Ảnh được thu nhỏ rồi lưu thành file JPEG trong bộ nhớ của VietHub.
 */
object Images {
    val io = Executors.newSingleThreadExecutor()
    private const val MAX_SIDE = 1080
    private val cache = LruCache<String, Bitmap>(24)

    /** Lỗi gần nhất khi lấy ảnh (để màn chẩn đoán cho biết vì sao không có ảnh). */
    @Volatile var lastErr = ""

    /** Đọc ảnh từ content URI của một tin nhắn rồi lưu; trả về tên file hoặc rỗng. Gọi ở luồng nền. */
    fun saveFromUri(ctx: Context, uri: Uri): String = try {
        val b = fromUri(ctx, uri)
        if (b == null) { lastErr = "không đọc được ảnh từ $uri"; "" } else save(ctx, b)
    } catch (e: Exception) { lastErr = "$uri: ${e.javaClass.simpleName} ${e.message}"; "" }

    private fun dir(ctx: Context) = File(ctx.filesDir, "hub/img").also { it.mkdirs() }

    fun file(ctx: Context, name: String) = File(dir(ctx), name)

    /** Thu nhỏ về tối đa MAX_SIDE rồi lưu JPEG; trả về tên file (theo nội dung nên cùng ảnh thì dùng lại). */
    private fun save(ctx: Context, src: Bitmap): String {
        var bmp = src
        val big = maxOf(bmp.width, bmp.height)
        if (big > MAX_SIDE) {
            val s = MAX_SIDE.toFloat() / big
            bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true)
        }
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 82, bos)
        val bytes = bos.toByteArray()
        val md = MessageDigest.getInstance("MD5").digest(bytes)
        val name = md.joinToString("") { "%02x".format(it) } + ".jpg"
        val f = file(ctx, name)
        if (!f.exists()) FileOutputStream(f).use { it.write(bytes) } else f.setLastModified(System.currentTimeMillis())
        return name
    }

    fun saveBitmap(ctx: Context, b: Bitmap): String = save(ctx, b)

    /** Ảnh thu nhỏ bên phải thông báo: chỉ lấy khi không vuông (ảnh vuông thường là avatar). */
    fun fromLargeIcon(ctx: Context, n: Notification): String = try {
        val b = n.getLargeIcon()?.loadDrawable(ctx)?.let { toBitmap(it) }
        if (b != null && b.width >= 96 && Math.abs(b.width - b.height) > b.height / 8) save(ctx, b) else ""
    } catch (e: Exception) { "" }

    private fun toBitmap(d: android.graphics.drawable.Drawable): Bitmap? {
        if (d is BitmapDrawable && d.bitmap != null) return d.bitmap
        val w = d.intrinsicWidth
        val h = d.intrinsicHeight
        if (w <= 0 || h <= 0) return null
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        d.setBounds(0, 0, w, h)
        d.draw(c)
        return b
    }

    /** Đọc ảnh từ một content URI (có thu nhỏ khi giải mã để khỏi tốn bộ nhớ). */
    private fun fromUri(ctx: Context, uri: Uri): Bitmap? {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { ins ->
            val bos = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                total += n
                if (total > 12 * 1024 * 1024) return null
                bos.write(buf, 0, n)
            }
            bos.toByteArray()
        } ?: return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o2)
    }

    /** Lấy ảnh của thông báo (nếu có) và lưu lại. Gọi ở luồng nền. Trả về tên file hoặc rỗng. */
    @Suppress("DEPRECATION")
    fun extract(ctx: Context, ex: Bundle): String {
        // 1. Ảnh lớn của thông báo (BigPictureStyle: bài đăng, ảnh gửi kèm)
        try {
            val p = ex.getParcelable<Bitmap>(Notification.EXTRA_PICTURE)
            if (p != null) return save(ctx, p)
        } catch (e: Exception) { }
        if (Build.VERSION.SDK_INT >= 31) try {
            val ic = ex.getParcelable<Icon>(Notification.EXTRA_PICTURE_ICON)
            val d = ic?.loadDrawable(ctx)
            val b = if (d != null) toBitmap(d) else null
            if (b != null) return save(ctx, b)
        } catch (e: Exception) { lastErr = "EXTRA_PICTURE_ICON: ${e.javaClass.simpleName} ${e.message}" }
        // 2. Ảnh gắn vào từng tin trong cuộc trò chuyện: lấy tin ảnh mới nhất
        try {
            val arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (arr != null) {
                val msgs = Notification.MessagingStyle.Message.getMessagesFromBundleArray(arr)
                for (m in msgs.reversed()) {
                    val uri = m.dataUri ?: continue
                    val mime = m.dataMimeType.orEmpty()
                    if (!mime.startsWith("image/")) continue
                    val b = fromUri(ctx, uri) ?: continue
                    return save(ctx, b)
                }
            }
        } catch (e: Exception) { }
        return ""
    }

    class RemoteScan(val picture: Bitmap?, val avatar: Bitmap?)

    private fun squarish(b: Bitmap) = Math.abs(b.width - b.height) <= maxOf(b.width, b.height) / 8

    /**
     * Ảnh nằm trong giao diện tuỳ biến của thông báo (RemoteViews, kiểu TikTok): không có trong extras nên dựng thử
     * khung thông báo thường và mở rộng rồi quét mọi ImageView đang hiện. Ảnh lớn không vuông (hoặc rất lớn) là ảnh bài đăng,
     * ảnh vuông lớn nhất còn lại là avatar. Chạy dựng giao diện ở luồng chính, chờ tối đa 4 giây. Gọi ở luồng nền.
     */
    @Suppress("DEPRECATION")
    fun scanRemote(ctx: Context, n: Notification): RemoteScan? {
        val rvs = listOfNotNull(n.bigContentView, n.contentView)
        if (rvs.isEmpty()) return null
        val latch = java.util.concurrent.CountDownLatch(1)
        val found = ArrayList<Bitmap>()
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try {
                for (rv in rvs) {
                    val v = try { rv.apply(ctx, android.widget.FrameLayout(ctx)) } catch (e: Exception) { lastErr = "RemoteViews: ${e.javaClass.simpleName} ${e.message}"; null } ?: continue
                    fun walk(x: android.view.View, shown: Boolean) {
                        val vis = shown && x.visibility != android.view.View.GONE
                        if (x is android.widget.ImageView && vis) {
                            val b = x.drawable?.let { toBitmap(it) }
                            if (b != null && minOf(b.width, b.height) >= 48) found.add(b)
                        }
                        if (x is android.view.ViewGroup) for (k in 0 until x.childCount) walk(x.getChildAt(k), vis)
                    }
                    walk(v, true)
                }
            } catch (e: Exception) { lastErr = "RemoteViews: ${e.javaClass.simpleName} ${e.message}" }
            finally { latch.countDown() }
        }
        try { latch.await(4, java.util.concurrent.TimeUnit.SECONDS) } catch (e: InterruptedException) { }
        if (found.isEmpty()) return null
        val sorted = found.sortedByDescending { it.width.toLong() * it.height }
        val pic = sorted.firstOrNull { minOf(it.width, it.height) >= 200 && maxOf(it.width, it.height) >= 300 && (!squarish(it) || minOf(it.width, it.height) >= 360) }
        val ava = sorted.firstOrNull { it !== pic && squarish(it) && minOf(it.width, it.height) in 48..512 }
        return RemoteScan(pic, ava)
    }

    /**
     * Ảnh tốt nhất của một thông báo: BigPicture / ảnh trong tin nhắn (cả tin cũ) / nền đồng hồ / ảnh thu nhỏ không vuông
     * của biểu tượng lớn / ảnh trong giao diện tuỳ biến. Rỗng nếu thông báo không chứa ảnh. Gọi ở luồng nền.
     */
    @Suppress("DEPRECATION")
    fun bestImage(ctx: Context, n: Notification, ex: Bundle): String {
        extract(ctx, ex).let { if (it.isNotEmpty()) return it }
        if (Build.VERSION.SDK_INT >= 28) try {
            val arr = ex.getParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES)
            if (arr != null) for (m in Notification.MessagingStyle.Message.getMessagesFromBundleArray(arr).reversed()) {
                val uri = m.dataUri ?: continue
                if (!m.dataMimeType.orEmpty().startsWith("image/")) continue
                val b = fromUri(ctx, uri) ?: continue
                return save(ctx, b)
            }
        } catch (e: Exception) { }
        try {
            val w = Notification.WearableExtender(n)
            w.background?.let { return save(ctx, it) }
            for (pg in w.pages) pg.extras?.getParcelable<Bitmap>(Notification.EXTRA_PICTURE)?.let { return save(ctx, it) }
        } catch (e: Exception) { }
        fromLargeIcon(ctx, n).let { if (it.isNotEmpty()) return it }
        try { scanRemote(ctx, n)?.picture?.let { return save(ctx, it) } } catch (e: Exception) { }
        return ""
    }

    /** Giải mã ảnh đã lưu, thu nhỏ theo cạnh dài tối đa maxSide. Có bộ nhớ đệm. */
    fun load(ctx: Context, name: String, maxSide: Int): Bitmap? {
        if (name.isBlank()) return null
        val key = "$name@$maxSide"
        cache.get(key)?.let { return it }
        return try {
            val f = file(ctx, name)
            if (!f.exists()) return null
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
            val b = BitmapFactory.decodeFile(f.path, o2)
            if (b != null) cache.put(key, b)
            b
        } catch (e: Exception) { null }
    }

    /** Xoá file ảnh không còn thông báo nào dùng. */
    fun cleanup(ctx: Context, keep: Set<String>) {
        try {
            // file mới lưu (chưa kịp gắn vào thông báo) được giữ thêm 10 phút
            val old = System.currentTimeMillis() - 600_000L
            dir(ctx).listFiles()?.forEach { if (it.name !in keep && it.lastModified() < old) it.delete() }
        } catch (e: Exception) { }
    }
}
