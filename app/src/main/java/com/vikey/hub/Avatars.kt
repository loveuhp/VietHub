package com.vikey.hub

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Ảnh đại diện (avatar) của cuộc trò chuyện, lấy từ chính thông báo: biểu tượng lớn (largeIcon) hoặc ảnh người gửi
 * trong tin nhắn (Android 9+). Mỗi cuộc trò chuyện một ảnh vuông 128px, lưu ở files/hub/ava (tách khỏi ảnh đính kèm
 * nên không bị dọn nhầm). Hiện cho Zalo, Messenger và Facebook.
 */
object Avatars {
    private const val SIZE = 128
    private const val REFRESH_MS = 6 * 3600_000L
    private val cache = LruCache<String, Bitmap>(80)

    private fun dir(ctx: Context) = File(ctx.filesDir, "hub/ava").also { it.mkdirs() }

    private fun fileOf(ctx: Context, convId: String): File {
        val md = MessageDigest.getInstance("MD5").digest(convId.toByteArray(Charsets.UTF_8))
        return File(dir(ctx), md.joinToString("") { "%02x".format(it) } + ".jpg")
    }

    /** Ứng dụng được hỗ trợ avatar. */
    fun supports(pkg: String) = pkg.startsWith("com.zing.zalo") || pkg.startsWith("com.facebook.")

    /**
     * Có nên lấy avatar cho cuộc trò chuyện này không. Bỏ qua các nhóm gộp nhiều người của nhật ký Zalo
     * (“Zalo - Bày tỏ cảm xúc”...) và tiêu đề chung (“Zalo”, “Facebook”, “Messenger”) vì ảnh sẽ không thuộc về một người.
     */
    fun wanted(pkg: String, title: String): Boolean {
        if (!supports(pkg)) return false
        val t = title.trim()
        if (t.isEmpty() || ZaloDiary.isSharedTitle(t)) return false
        val f = Fmt.fold(t)
        return f != "zalo" && f != "facebook" && f != "messenger" && f != "nhat ky"
    }

    /** Lấy avatar từ thông báo rồi lưu. Gọi ở luồng nền. Tải lại sau mỗi 6 giờ để ảnh đổi thì cập nhật. */
    fun capture(ctx: Context, convId: String, n: Notification, ex: Bundle) {
        try {
            val f = fileOf(ctx, convId)
            if (f.exists() && System.currentTimeMillis() - f.lastModified() < REFRESH_MS) return
            val b = find(ctx, n, ex) ?: return
            val bytes = square(b) ?: return
            FileOutputStream(f).use { it.write(bytes) }
            cache.remove(convId)
            NotifStore.refreshUi()
        } catch (e: Exception) { }
    }

    /** Avatar đã lưu của cuộc trò chuyện, hoặc null. Có bộ nhớ đệm. */
    fun load(ctx: Context, convId: String): Bitmap? {
        cache.get(convId)?.let { return it }
        return try {
            val f = fileOf(ctx, convId)
            if (!f.exists()) return null
            val b = BitmapFactory.decodeFile(f.path)
            if (b != null) cache.put(convId, b)
            b
        } catch (e: Exception) { null }
    }

    @Suppress("DEPRECATION")
    private fun find(ctx: Context, n: Notification, ex: Bundle): Bitmap? {
        // 1. biểu tượng lớn của thông báo (Zalo, Messenger, Facebook đều đặt avatar ở đây)
        try {
            val d = n.getLargeIcon()?.loadDrawable(ctx)
            val b = if (d != null) toBitmap(d) else null
            if (b != null) return b
        } catch (e: Exception) { }
        try {
            val b = ex.getParcelable<Bitmap>(Notification.EXTRA_LARGE_ICON)
            if (b != null) return b
        } catch (e: Exception) { }
        // 2. ảnh của người gửi tin mới nhất trong cuộc trò chuyện
        if (Build.VERSION.SDK_INT >= 28) try {
            val arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (arr != null) {
                val msgs = Notification.MessagingStyle.Message.getMessagesFromBundleArray(arr)
                for (m in msgs.reversed()) {
                    val d = m.senderPerson?.icon?.loadDrawable(ctx) ?: continue
                    val b = toBitmap(d)
                    if (b != null) return b
                }
            }
        } catch (e: Exception) { }
        return null
    }

    private fun toBitmap(d: Drawable): Bitmap? {
        val w = d.intrinsicWidth
        val h = d.intrinsicHeight
        if (w <= 0 || h <= 0) return null
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        d.setBounds(0, 0, w, h)
        d.draw(c)
        return b
    }

    /** Cắt vuông ở giữa, thu về SIZE x SIZE, nền trắng (JPEG không có trong suốt). */
    private fun square(src0: Bitmap): ByteArray? {
        var src: Bitmap = src0
        if (src0.config == Bitmap.Config.HARDWARE) src = src0.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        val side = minOf(src.width, src.height)
        if (side <= 0) return null
        val from = Rect((src.width - side) / 2, (src.height - side) / 2, (src.width + side) / 2, (src.height + side) / 2)
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.drawBitmap(src, from, Rect(0, 0, SIZE, SIZE), null)
        val bos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, 88, bos)
        return bos.toByteArray()
    }
}

/**
 * Hình người chung dùng khi thông báo không kèm avatar: nền tròn xám nhạt + bóng người trắng (tối: nền xám đậm, bóng xám sáng).
 * Vẽ bằng nét vector theo khung của view nên cùng một thiết kế ở mọi kích thước; đặt trong ô 40dp giống avatar thật.
 */
class PersonDrawable(private val dark: Boolean) : Drawable() {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()

    override fun draw(c: Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()).toFloat()
        if (s <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        bg.color = if (dark) Color.rgb(0x3A, 0x3F, 0x47) else Color.rgb(0xD9, 0xDE, 0xE5)
        fg.color = if (dark) Color.rgb(0x8B, 0x92, 0x9C) else Color.WHITE
        c.drawCircle(cx, cy, s / 2f, bg)
        c.drawCircle(cx, cy - s * 0.10f, s * 0.17f, fg)
        clip.reset()
        clip.addCircle(cx, cy, s / 2f, Path.Direction.CW)
        c.save()
        c.clipPath(clip)
        c.drawOval(RectF(cx - s * 0.32f, cy + s * 0.12f, cx + s * 0.32f, cy + s * 0.62f), fg)
        c.restore()
    }

    override fun setAlpha(alpha: Int) { bg.alpha = alpha; fg.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { bg.colorFilter = cf; fg.colorFilter = cf }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
