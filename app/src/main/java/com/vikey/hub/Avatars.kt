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

    // ava2: bản 1.59 cắt bỏ viền trong suốt / trắng quanh avatar nên bỏ thư mục cũ "ava" (ảnh cũ có viền, nhìn nhỏ và vuông)
    private fun dir(ctx: Context) = File(ctx.filesDir, "hub/ava2").also {
        it.mkdirs()
        File(ctx.filesDir, "hub/ava").takeIf { o -> o.exists() }?.deleteRecursively()
    }

    private fun fileOf(ctx: Context, convId: String): File {
        val md = MessageDigest.getInstance("MD5").digest(convId.toByteArray(Charsets.UTF_8))
        return File(dir(ctx), md.joinToString("") { "%02x".format(it) } + ".jpg")
    }

    /** Mọi ứng dụng đều có avatar (ảnh thật nếu thông báo kèm, không thì hình dự phòng). */
    @Suppress("UNUSED_PARAMETER")
    fun supports(pkg: String) = true

    /** Ứng dụng nhắn tin / mạng xã hội: hình dự phòng là hình người chung. Ứng dụng khác dự phòng bằng biểu tượng ứng dụng. */
    fun isPeople(pkg: String) = pkg.startsWith("com.zing.zalo") || pkg.startsWith("com.facebook.") ||
        pkg == "org.telegram.messenger" || pkg == "com.whatsapp" || pkg == "com.viber.voip" ||
        pkg == "com.google.android.apps.messaging" || pkg == "com.samsung.android.messaging" || pkg == "com.skype.raider"

    /**
     * Có nên lấy avatar cho cuộc trò chuyện này không. Bỏ qua các nhóm gộp nhiều người của nhật ký Zalo
     * (“Zalo - Bày tỏ cảm xúc”...) và tiêu đề chung (“Zalo”, “Facebook”, “Messenger”) vì ảnh sẽ không thuộc về một người.
     */
    fun wanted(pkg: String, title: String): Boolean {
        val t = title.trim()
        // thông báo nhật ký Zalo chỉ kèm biểu tượng Zalo (không phải avatar người đăng): không lưu, dùng avatar chat của người đó
        if (ZaloDiary.personOf(t) != null) return false
        if (t.isEmpty() || ZaloDiary.isSharedTitle(t)) return false
        val f = Fmt.fold(t)
        return f != "zalo" && f != "facebook" && f != "messenger" && f != "nhat ky"
    }

    /** Lấy avatar từ thông báo rồi lưu. Gọi ở luồng nền. Tải lại sau mỗi 6 giờ để ảnh đổi thì cập nhật. */
    fun capture(ctx: Context, convId: String, n: Notification, ex: Bundle, pkg: String = "") {
        try {
            val f = fileOf(ctx, convId)
            if (f.exists() && System.currentTimeMillis() - f.lastModified() < REFRESH_MS) return
            val b = find(ctx, n, ex, pkg) ?: return
            val bytes = square(b) ?: return
            FileOutputStream(f).use { it.write(bytes) }
            cache.remove(convId)
            NotifStore.refreshUi()
        } catch (e: Exception) { }
    }

    /**
     * Avatar để hiện cho một cuộc trò chuyện. Dòng “Tên - Đã đăng nhật ký” của Zalo mượn avatar của cuộc chat cùng tên
     * (nếu đã có), vì thông báo nhật ký chỉ kèm biểu tượng Zalo.
     */
    fun forConv(ctx: Context, pkg: String, title: String, convId: String): Bitmap? {
        val person = if (pkg.startsWith("com.zing.zalo")) ZaloDiary.personOf(title) else null
        return if (person != null) load(ctx, NotifStore.convId(pkg, person, "")) else load(ctx, convId)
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
    private fun find(ctx: Context, n: Notification, ex: Bundle, pkg: String): Bitmap? {
        // 1. biểu tượng lớn của thông báo (Zalo, Messenger, Facebook, ảnh liên hệ... đều đặt avatar ở đây); bỏ nếu chỉ là biểu tượng của ứng dụng
        try {
            val d = n.getLargeIcon()?.loadDrawable(ctx)
            val b = if (d != null) toBitmap(d) else null
            // ứng dụng không phải nhắn tin mà biểu tượng lớn là ảnh chữ nhật: đó là ảnh bài đăng (hiện bên phải), không phải avatar
            if (b != null && !isAppIcon(ctx, pkg, b) && (isPeople(pkg) || !Images.looksLikePicture(b))) return b
        } catch (e: Exception) { }
        try {
            val b = ex.getParcelable<Bitmap>(Notification.EXTRA_LARGE_ICON)
            if (b != null && !isAppIcon(ctx, pkg, b) && (isPeople(pkg) || !Images.looksLikePicture(b))) return b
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
        // 3. tin cũ trong cuộc trò chuyện
        if (Build.VERSION.SDK_INT >= 28) try {
            val arr = ex.getParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES)
            if (arr != null) {
                for (m in Notification.MessagingStyle.Message.getMessagesFromBundleArray(arr).reversed()) {
                    val d = m.senderPerson?.icon?.loadDrawable(ctx) ?: continue
                    val b = toBitmap(d)
                    if (b != null) return b
                }
            }
        } catch (e: Exception) { }
        // 4. giao diện tuỳ biến của thông báo (TikTok...): ảnh vuông nhỏ là avatar
        try { Images.scanRemote(ctx, n)?.avatar?.let { if (!isAppIcon(ctx, pkg, it)) return it } } catch (e: Exception) { }
        return null
    }

    /** Ảnh này chỉ là biểu tượng của chính ứng dụng (so sánh bản thu nhỏ 16x16)? Khi đó không phải avatar thật. */
    private fun isAppIcon(ctx: Context, pkg: String, b: Bitmap): Boolean {
        if (pkg.isEmpty()) return false
        return try {
            val icon = toBitmap(ctx.packageManager.getApplicationIcon(pkg)) ?: return false
            val x = tiny(icon)
            val y = tiny(b)
            var diff = 0L
            for (i in x.indices) diff += Math.abs(Color.red(x[i]) - Color.red(y[i])) + Math.abs(Color.green(x[i]) - Color.green(y[i])) + Math.abs(Color.blue(x[i]) - Color.blue(y[i]))
            diff / (x.size * 3L) < 22
        } catch (e: Exception) { false }
    }

    private fun tiny(src: Bitmap): IntArray {
        val o = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val c = Canvas(o)
        c.drawColor(Color.WHITE)
        c.drawBitmap(src, Rect(0, 0, src.width, src.height), Rect(0, 0, 16, 16), Paint(Paint.FILTER_BITMAP_FLAG))
        val px = IntArray(256)
        o.getPixels(px, 0, 16, 0, 0, 16, 16)
        return px
    }

    private fun toBitmap(d: Drawable): Bitmap? {
        val w = d.intrinsicWidth
        val h = d.intrinsicHeight
        if (w <= 0 || h <= 0) return null
        val k = minOf(1f, 512f / maxOf(w, h))
        val bw = (w * k).toInt().coerceAtLeast(1)
        val bh = (h * k).toInt().coerceAtLeast(1)
        val b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        d.setBounds(0, 0, bw, bh)
        d.draw(c)
        return b
    }

    private fun empty(p: Int): Boolean {
        if (Color.alpha(p) < 24) return true
        return Color.red(p) >= 245 && Color.green(p) >= 245 && Color.blue(p) >= 245
    }

    /**
     * Zalo / Facebook hay đặt avatar vào một ảnh có viền trong suốt (hoặc trắng) rất rộng nên khi cắt tròn trông nhỏ và vuông.
     * Tìm khung chứa phần có nội dung rồi cắt theo khung đó. Nếu khung quá nhỏ (dưới 30% cạnh ảnh, ví dụ avatar gần như toàn trắng) thì giữ nguyên ảnh.
     */
    private fun contentRect(bmp: Bitmap): Rect {
        val w = bmp.width
        val h = bmp.height
        val full = Rect(0, 0, w, h)
        if (w * h > 600_000) return full
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        var l = w; var t = h; var r = -1; var btm = -1
        for (y in 0 until h) {
            val o = y * w
            for (x in 0 until w) {
                if (!empty(px[o + x])) {
                    if (x < l) l = x
                    if (x > r) r = x
                    if (y < t) t = y
                    if (y > btm) btm = y
                }
            }
        }
        if (r < l || btm < t) return full
        val rect = Rect(l, t, r + 1, btm + 1)
        return if (minOf(rect.width(), rect.height()) < minOf(w, h) * 0.3f) full else rect
    }

    /** Cắt vuông ở giữa, thu về SIZE x SIZE, nền trắng (JPEG không có trong suốt). */
    private fun square(src0: Bitmap): ByteArray? {
        var src: Bitmap = src0
        if (src0.config != Bitmap.Config.ARGB_8888) src = src0.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        val box = contentRect(src)
        val side = minOf(box.width(), box.height())
        if (side <= 0) return null
        val cxb = (box.left + box.right) / 2
        val cyb = (box.top + box.bottom) / 2
        val from = Rect(cxb - side / 2, cyb - side / 2, cxb - side / 2 + side, cyb - side / 2 + side)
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

/** Avatar chữ cái đầu (thư): vòng tròn màu nhạt theo tên người gửi, chữ đậm cùng tông. */
class InitialDrawable(private val letters: String, private val seed: String, private val dark: Boolean) : Drawable() {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }

    override fun draw(c: Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()).toFloat()
        if (s <= 0f) return
        val col = palette[Math.floorMod(seed.lowercase().hashCode(), palette.size)]
        fg.color = col
        bg.color = if (dark) (col and 0xFFFFFF) or (0x44 shl 24) else (col and 0xFFFFFF) or (0x24 shl 24)
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        c.drawCircle(cx, cy, s / 2f, bg)
        fg.textSize = s * (if (letters.length > 1) 0.36f else 0.44f)
        val fm = fg.fontMetrics
        c.drawText(letters, cx, cy - (fm.ascent + fm.descent) / 2f, fg)
    }

    override fun setAlpha(alpha: Int) { bg.alpha = alpha; fg.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { bg.colorFilter = cf; fg.colorFilter = cf }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private val palette = intArrayOf(
            0xFF0A63D1.toInt(), 0xFF1E8E3E.toInt(), 0xFFC26A00.toInt(), 0xFFC2185B.toInt(), 0xFF6A47D1.toInt(), 0xFF00838F.toInt())

        /** Một hoặc hai chữ cái đầu của tên (“Phòng Kế hoạch” -> “PK”). */
        fun initials(name: String): String {
            val w = name.trim().split(Regex("\\s+")).map { it.trim { ch -> !ch.isLetterOrDigit() } }.filter { it.isNotEmpty() }
            if (w.isEmpty()) return "?"
            val s = if (w.size >= 2) "" + w.first()[0] + w.last()[0] else "" + w.first()[0]
            return s.uppercase()
        }
    }
}
