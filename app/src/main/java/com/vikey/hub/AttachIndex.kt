package com.vikey.hub

import android.content.Context
import android.util.LruCache
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Chỉ mục chữ trong tệp đính kèm của thư (xlsx, pptx, docx, xls, ppt, doc, txt, csv...) để tìm "tên khách" hay "mã xe" ra đúng thư.
 * Mỗi thư một tệp attach1.idx nằm cạnh message.eml (chữ đã bỏ dấu, thường hoá, tối đa 150 KB). Chỉ đọc tệp VietHub đã tải về máy, không gửi đi đâu.
 * Chỉ lập chỉ mục thư đã có đầy đủ trên máy (đã mở xem hoặc bật tự tải thư đầy đủ).
 */
object AttachIndex {
    private const val IDX = "attach1.idx"
    private const val MAX_CHARS = 150_000
    private const val MAX_FILE = 20_000_000L
    private val cache = object : LruCache<String, String>(3_000_000) { override fun sizeOf(k: String, v: String) = v.length + 32 }
    @Volatile private var backfilling = false

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun dirOf(ctx: Context, uid: String) = File(File(ctx.applicationContext.filesDir, "hub/mail"), md5(uid))

    /** Thư có chữ tệp đính kèm khớp với từ khoá (đã bỏ dấu, thường hoá) không. Chỉ đọc đĩa, gọi được ở luồng giao diện. */
    fun matches(ctx: Context, item: NotifStore.Item, foldedQuery: String): Boolean {
        if (foldedQuery.isEmpty() || item.pkg != Mail.PKG || !item.key.startsWith("mail:")) return false
        val uid = item.key.removePrefix("mail:")
        var t = cache.get(uid)
        if (t == null) {
            val f = File(dirOf(ctx, uid), IDX)
            if (!f.isFile || f.length() == 0L) return false
            t = try { f.readText(Charsets.UTF_8) } catch (e: Exception) { return false }
            cache.put(uid, t)
        }
        return t.contains(foldedQuery)
    }

    /** Lập chỉ mục cho một thư từ các tệp đã giải nén (gọi ở luồng nền). Ghi tệp rỗng nếu không có chữ để lần sau khỏi làm lại. */
    fun build(ctx: Context, uid: String, files: List<Mail.MailFile>) {
        try {
            val out = File(dirOf(ctx, uid), IDX)
            if (out.exists()) return
            val sb = StringBuilder()
            for (f in files) {
                if (f.inline || sb.length >= MAX_CHARS) continue
                val t = try { textOf(f.file, f.name) } catch (e: Throwable) { "" }
                if (t.isNotBlank()) sb.append(f.name).append(' ').append(t).append(' ')
            }
            val folded = Fmt.fold(sb.toString()).replace(Regex("\\s+"), " ").take(MAX_CHARS)
            out.writeText(folded, Charsets.UTF_8)
            cache.remove(uid)
        } catch (e: Exception) { }
    }

    /** Quét các thư đã có trên máy mà chưa có chỉ mục (chạy nền, một luồng, nhẹ). Gọi khi mở app. */
    fun backfill(ctx: Context, done: () -> Unit = {}) {
        if (backfilling) return
        backfilling = true
        val app = ctx.applicationContext
        Thread {
            try {
                Thread.currentThread().priority = Thread.MIN_PRIORITY
                val base = File(app.filesDir, "hub/mail")
                var added = 0
                for (d in base.listFiles().orEmpty()) {
                    if (!d.isDirectory || File(d, IDX).exists() || !File(d, "message.eml").exists()) continue
                    val atts = d.listFiles().orEmpty().filter { it.isFile && Regex("^f\\d+_.+").matches(it.name) }
                    val sb = StringBuilder()
                    for (f in atts) {
                        if (sb.length >= MAX_CHARS) break
                        val name = f.name.replace(Regex("^f\\d+_"), "")
                        val t = try { textOf(f, name) } catch (e: Throwable) { "" }
                        if (t.isNotBlank()) sb.append(name).append(' ').append(t).append(' ')
                    }
                    // thư tự tải về (chưa mở xem) chỉ có message.eml: tách tệp đính kèm ra tệp tạm để đọc
                    val eml = File(d, "message.eml")
                    if (atts.isEmpty() && eml.length() in 1..8_000_000L) {
                        try {
                            val parts = MailParse.full(eml.readText(Charsets.ISO_8859_1)).parts
                            for (p in parts) {
                                if (p.inline || sb.length >= MAX_CHARS || OfficeHtml.kind(p.name) == null && p.name.substringAfterLast('.', "").lowercase() !in setOf("txt", "csv", "log", "json", "xml", "md", "ini", "tsv")) continue
                                val tmp = File(app.cacheDir, "attidx_" + System.nanoTime() + "_" + p.name.substringAfterLast('.', "bin").take(5).replace(Regex("[^A-Za-z0-9]"), ""))
                                try {
                                    tmp.writeBytes(p.bytes)
                                    val t = try { textOf(tmp, p.name) } catch (e: Throwable) { "" }
                                    if (t.isNotBlank()) sb.append(p.name).append(' ').append(t).append(' ')
                                } finally { tmp.delete() }
                            }
                        } catch (e: Throwable) { }
                    }
                    try { File(d, IDX).writeText(Fmt.fold(sb.toString()).replace(Regex("\\s+"), " ").take(MAX_CHARS), Charsets.UTF_8); added++ } catch (e: Exception) { }
                }
                if (added > 0) cache.evictAll()
                if (added > 0) done()
            } finally { backfilling = false }
        }.start()
    }

    /** Xoá chỉ mục (dùng khi cần lập lại). */
    fun clear(ctx: Context) {
        cache.evictAll()
        try { File(ctx.applicationContext.filesDir, "hub/mail").listFiles().orEmpty().forEach { File(it, IDX).delete() } } catch (e: Exception) { }
    }

    private fun textOf(file: File, name: String): String {
        if (!file.isFile || file.length() > MAX_FILE) return ""
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in setOf("txt", "csv", "log", "json", "xml", "md", "ini", "tsv")) {
            if (file.length() > 3_000_000L) return ""
            return file.readText(Charsets.UTF_8).take(MAX_CHARS)
        }
        if (OfficeHtml.kind(name) == null) return ""
        val head = ByteArray(4)
        val n = file.inputStream().use { it.read(head) }
        if (n >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) return ooxml(file)
        // Office cũ (xls, doc, ppt): dựng HTML bằng trình xem trước rồi bỏ thẻ
        val html = OfficeHtml.toHtml(file, name)
        return android.text.Html.fromHtml(html.substringAfter("<body>", html), android.text.Html.FROM_HTML_MODE_LEGACY).toString().take(MAX_CHARS)
    }

    /** Đọc chữ trong tệp OOXML: Excel (chuỗi dùng chung + ô chữ / số), PowerPoint (chữ từng slide + ghi chú), Word (chữ nội dung). */
    private fun ooxml(file: File): String {
        val sb = StringBuilder()
        ZipFile(file).use { z ->
            val names = z.entries().toList().map { it.name }.sorted().filter {
                it == "xl/sharedStrings.xml" || (it.startsWith("xl/worksheets/") && it.endsWith(".xml")) ||
                (it.startsWith("ppt/slides/") && it.endsWith(".xml")) || (it.startsWith("ppt/notesSlides/") && it.endsWith(".xml")) ||
                it == "word/document.xml" || it.startsWith("word/header") || it.startsWith("word/footer")
            }
            for (nm in names) {
                if (sb.length >= MAX_CHARS) break
                val isSheet = nm.startsWith("xl/worksheets/")
                val p = OfficeHtml.parser(z, nm) ?: continue
                var inText = false
                var cellShared = false
                var inV = false
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT && sb.length < MAX_CHARS) {
                    when (ev) {
                        XmlPullParser.START_TAG -> when (OfficeHtml.ln(p)) {
                            "t" -> inText = true
                            "c" -> cellShared = OfficeHtml.at(p, "t") == "s"
                            "v" -> inV = isSheet && !cellShared
                        }
                        XmlPullParser.END_TAG -> when (OfficeHtml.ln(p)) {
                            "t" -> { inText = false; sb.append(' ') }
                            "v" -> { inV = false; sb.append(' ') }
                        }
                        XmlPullParser.TEXT -> if (inText || inV) sb.append(p.text)
                    }
                    ev = p.next()
                }
            }
        }
        return sb.toString()
    }
}
