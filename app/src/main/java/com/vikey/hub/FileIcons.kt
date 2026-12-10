package com.vikey.hub

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable

/**
 * Biểu tượng tệp đính kèm theo đúng định dạng: Excel xanh lá chữ X, Word xanh dương chữ W, PowerPoint cam chữ P,
 * PDF đỏ, nén (zip/rar/7z) nâu, ảnh tím, văn bản xám... Vẽ bằng nét vector nên không cần thêm file ảnh và nét ở mọi kích thước.
 */
object FileIcons {
    enum class Kind(val color: Int, val label: String, val emoji: String) {
        EXCEL(0xFF1D6F42.toInt(), "X", "📗"),
        WORD(0xFF2B579A.toInt(), "W", "📘"),
        POWERPOINT(0xFFD24726.toInt(), "P", "📙"),
        PDF(0xFFE5322D.toInt(), "PDF", "📕"),
        CSV(0xFF2E8B57.toInt(), "CSV", "📗"),
        ZIP(0xFF8A6D3B.toInt(), "ZIP", "🗜"),
        IMAGE(0xFF8E44AD.toInt(), "IMG", "🖼"),
        TEXT(0xFF6B7280.toInt(), "TXT", "📄"),
        AUDIO(0xFF0EA5E9.toInt(), "♪", "🎵"),
        VIDEO(0xFFEF4444.toInt(), "▶", "🎬"),
        HTML(0xFFEA7A1F.toInt(), "HTML", "🌐"),
        MAIL(0xFF3B82F6.toInt(), "EML", "✉"),
        OTHER(0xFF6B7280.toInt(), "", "📎")
    }

    private val byExt: Map<String, Kind> = HashMap<String, Kind>().apply {
        for (e in listOf("xls", "xlsx", "xlsm", "xlsb", "xlt", "xltx", "ods")) put(e, Kind.EXCEL)
        for (e in listOf("doc", "docx", "docm", "dot", "dotx", "odt", "rtf")) put(e, Kind.WORD)
        for (e in listOf("ppt", "pptx", "pptm", "pps", "ppsx", "pot", "potx", "odp")) put(e, Kind.POWERPOINT)
        put("pdf", Kind.PDF)
        put("csv", Kind.CSV); put("tsv", Kind.CSV)
        for (e in listOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz")) put(e, Kind.ZIP)
        for (e in listOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "svg", "tif", "tiff")) put(e, Kind.IMAGE)
        for (e in listOf("txt", "log", "md", "json", "xml")) put(e, Kind.TEXT)
        for (e in listOf("mp3", "wav", "m4a", "aac", "ogg", "flac", "amr", "wma")) put(e, Kind.AUDIO)
        for (e in listOf("mp4", "mov", "avi", "mkv", "3gp", "webm", "wmv", "flv", "mpg", "mpeg")) put(e, Kind.VIDEO)
        put("html", Kind.HTML); put("htm", Kind.HTML)
        put("eml", Kind.MAIL); put("msg", Kind.MAIL)
    }

    /** Loại tệp theo đuôi tên; không có đuôi hoặc đuôi lạ thì xét loại MIME (nếu có). */
    fun kind(name: String, mime: String = ""): Kind {
        val ext = name.substringAfterLast('.', "").trim().lowercase()
        byExt[ext]?.let { return it }
        val m = mime.lowercase()
        return when {
            m.isEmpty() || m == "application/octet-stream" -> Kind.OTHER
            m.contains("spreadsheet") || m.contains("excel") -> Kind.EXCEL
            m.contains("wordprocessing") || m.contains("msword") -> Kind.WORD
            m.contains("presentation") || m.contains("powerpoint") -> Kind.POWERPOINT
            m == "application/pdf" -> Kind.PDF
            m == "text/csv" -> Kind.CSV
            m.contains("zip") || m.contains("rar") || m.contains("7z") || m.contains("compressed") -> Kind.ZIP
            m.startsWith("image/") -> Kind.IMAGE
            m.startsWith("audio/") -> Kind.AUDIO
            m.startsWith("video/") -> Kind.VIDEO
            m == "text/html" -> Kind.HTML
            m.startsWith("text/") -> Kind.TEXT
            else -> Kind.OTHER
        }
    }

    /** Biểu tượng cảm xúc cùng màu định dạng, dùng ở chỗ chỉ có chữ (không gắn được hình): 📗 Excel, 📘 Word, 📙 PowerPoint, 📕 PDF... */
    fun emoji(name: String, mime: String = ""): String = kind(name, mime).emoji

    /** Biểu tượng vẽ sẵn cho chip tệp đính kèm; sizePx là chiều cao. */
    fun drawable(name: String, mime: String, sizePx: Int): Drawable {
        val k = kind(name, mime)
        val label = if (k == Kind.OTHER) {
            name.substringAfterLast('.', "").uppercase().take(4).ifEmpty { "FILE" }
        } else k.label
        return FileIconDrawable(k.color, label, sizePx)
    }
}

/** Trang giấy bo góc, gập góc trên phải, màu theo định dạng, nhãn trắng đậm ở giữa. */
class FileIconDrawable(private val color: Int, private val label: String, private val size: Int) : Drawable() {
    private val page = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fold = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val path = Path()

    override fun getIntrinsicWidth() = (size * 0.84f).toInt()
    override fun getIntrinsicHeight() = size

    override fun draw(c: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val r = minOf(w, h) * 0.16f
        val cut = w * 0.30f
        val l = b.left.toFloat(); val t = b.top.toFloat(); val rt = b.right.toFloat(); val bt = b.bottom.toFloat()
        page.color = color
        // thân trang: bo góc, khuyết góc trên phải
        path.reset()
        path.moveTo(l + r, t)
        path.lineTo(rt - cut, t)
        path.lineTo(rt, t + cut)
        path.lineTo(rt, bt - r)
        path.quadTo(rt, bt, rt - r, bt)
        path.lineTo(l + r, bt)
        path.quadTo(l, bt, l, bt - r)
        path.lineTo(l, t + r)
        path.quadTo(l, t, l + r, t)
        path.close()
        c.drawPath(path, page)
        // phần gập
        fold.color = Color.argb(110, 255, 255, 255)
        path.reset()
        path.moveTo(rt - cut, t)
        path.lineTo(rt - cut, t + cut)
        path.lineTo(rt, t + cut)
        path.close()
        c.drawPath(path, fold)
        // nhãn
        if (label.isNotEmpty()) {
            val area = RectF(l, t + cut * 0.55f, rt, bt)
            val single = label.length == 1
            text.textSize = if (single) h * 0.58f else minOf(h * 0.30f, w * 0.92f / (label.length * 0.62f))
            val fm = text.fontMetrics
            c.drawText(label, area.centerX(), area.centerY() - (fm.ascent + fm.descent) / 2f, text)
        }
    }

    override fun setAlpha(alpha: Int) { page.alpha = alpha; fold.alpha = alpha; text.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { page.colorFilter = cf; fold.colorFilter = cf; text.colorFilter = cf }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
