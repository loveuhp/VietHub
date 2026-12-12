package com.vikey.hub

import android.content.Context
import android.util.LruCache
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Chỉ mục chữ trong tệp đính kèm của thư, THEO TỪNG TỆP (xlsx, pptx, docx, xls, ppt, doc, pdf, txt, csv...) để tìm "tên khách" hay "mã xe" ra đúng tệp.
 * Mỗi thư một tệp attach2.idx nằm cạnh message.eml: mỗi tệp đính kèm hai dòng, "#tên tệp" rồi chữ trong tệp (đã bỏ dấu, thường hoá).
 * Chỉ đọc tệp VietHub đã tải về máy, không gửi đi đâu. Chỉ lập chỉ mục thư đã có đầy đủ trên máy (đã mở xem hoặc bật tự tải thư đầy đủ).
 */
object AttachIndex {
    private const val IDX = "attach2.idx"
    private const val OLD_IDX = "attach1.idx"
    private const val MAX_PER_FILE = 60_000
    private const val MAX_PER_MAIL = 150_000
    private const val MAX_FILE = 20_000_000L
    private const val MAX_HITS = 60
    private val ws = Regex("\\s+")
    private val TEXT_EXT = setOf("txt", "csv", "log", "json", "xml", "md", "ini", "tsv")
    private val IMG_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "ico")

    class Entry(val name: String, val foldName: String, val text: String)
    /** Một tệp khớp: thư chứa nó, tên tệp, đoạn chữ quanh chỗ khớp (không dấu, rỗng nếu chỉ khớp tên tệp). */
    class Hit(val item: NotifStore.Item, val uid: String, val name: String, val snippet: String)

    private val cache = object : LruCache<String, List<Entry>>(3_000_000) {
        override fun sizeOf(k: String, v: List<Entry>) = v.sumOf { it.text.length + it.name.length * 2 + 64 }
    }
    @Volatile private var backfilling = false

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun dirOf(ctx: Context, uid: String) = File(File(ctx.applicationContext.filesDir, "hub/mail"), md5(uid))

    private fun entries(ctx: Context, uid: String): List<Entry> {
        cache.get(uid)?.let { return it }
        val f = File(dirOf(ctx, uid), IDX)
        if (!f.isFile || f.length() == 0L) return emptyList()
        val out = ArrayList<Entry>()
        try {
            val lines = f.readText(Charsets.UTF_8).split("\n")
            var i = 0
            while (i + 1 < lines.size) {
                if (lines[i].startsWith("#")) { val nm = lines[i].substring(1); out.add(Entry(nm, Fmt.fold(nm), lines[i + 1])); i += 2 } else i++
            }
        } catch (e: Exception) { return emptyList() }
        cache.put(uid, out)
        return out
    }

    /** Tìm tệp đính kèm khớp từ khoá (đã bỏ dấu, thường hoá) trong các thư đã cho; mới nhất trước. Đọc đĩa nên gọi ở luồng nền. */
    fun search(ctx: Context, items: List<NotifStore.Item>, q: String): List<Hit> {
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<Hit>()
        val seen = HashSet<String>()
        for (n in items.sortedByDescending { it.time }) {
            if (out.size >= MAX_HITS) break
            if (n.pkg != Mail.PKG || n.out || !n.key.startsWith("mail:")) continue
            val uid = n.key.removePrefix("mail:")
            if (!seen.add(uid)) continue
            for (e in entries(ctx, uid)) {
                val at = e.text.indexOf(q)
                if (at < 0 && !e.foldName.contains(q)) continue
                out.add(Hit(n, uid, e.name, if (at >= 0) snippet(e.text, at, q.length) else ""))
                if (out.size >= MAX_HITS) break
            }
        }
        return out
    }

    private fun snippet(t: String, at: Int, len: Int): String {
        val a = maxOf(0, at - 40)
        val b = minOf(t.length, at + len + 80)
        return (if (a > 0) "…" else "") + t.substring(a, b).trim() + (if (b < t.length) "…" else "")
    }

    private fun record(sb: StringBuilder, name: String, text: String) {
        if (sb.length >= MAX_PER_MAIL) return
        val nm = name.replace('\n', ' ').replace('\r', ' ')
        sb.append('#').append(nm).append('\n').append(Fmt.fold(text).replace(ws, " ").trim().take(MAX_PER_FILE)).append('\n')
    }

    private fun supportsText(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return OfficeHtml.kind(name) != null || ext == "pdf" || ext in TEXT_EXT
    }

    /** Lập chỉ mục cho một thư từ các tệp đã giải nén (gọi ở luồng nền). */
    fun build(ctx: Context, uid: String, files: List<Mail.MailFile>) {
        try {
            val dir = dirOf(ctx, uid)
            val out = File(dir, IDX)
            if (out.exists()) return
            val sb = StringBuilder()
            for (f in files) {
                if (f.inline) continue
                val t = if (supportsText(f.name)) try { textOf(f.file, f.name) } catch (e: Throwable) { "" } else ""
                record(sb, f.name, t)
            }
            out.writeText(sb.toString(), Charsets.UTF_8)
            File(dir, OLD_IDX).delete()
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
                var added = 0
                for (d in File(app.filesDir, "hub/mail").listFiles().orEmpty()) {
                    val eml = File(d, "message.eml")
                    if (!d.isDirectory || File(d, IDX).exists() || !eml.exists()) continue
                    val sb = StringBuilder()
                    var ok = false
                    // thư tự tải về (chưa mở xem) chỉ có message.eml: tách tệp đính kèm ra tệp tạm để đọc (biết đúng tệp nào là ảnh nhúng)
                    if (eml.length() in 1..8_000_000L) try {
                        for (p in MailParse.full(eml.readText(Charsets.ISO_8859_1)).parts) {
                            if (p.inline) continue
                            var t = ""
                            if (supportsText(p.name)) {
                                val tmp = File(app.cacheDir, "attidx_" + System.nanoTime() + "." + p.name.substringAfterLast('.', "bin").take(5).replace(Regex("[^A-Za-z0-9]"), ""))
                                try { tmp.writeBytes(p.bytes); t = try { textOf(tmp, p.name) } catch (e: Throwable) { "" } } finally { tmp.delete() }
                            }
                            record(sb, p.name, t)
                        }
                        ok = true
                    } catch (e: Throwable) { }
                    if (!ok) {
                        // thư quá lớn hoặc không đọc được: dùng các tệp đã giải nén (bỏ ảnh vì không biết ảnh nhúng hay đính kèm)
                        for (f in d.listFiles().orEmpty()) {
                            if (!f.isFile || !Regex("^f\\d+_.+").matches(f.name)) continue
                            val name = f.name.replace(Regex("^f\\d+_"), "")
                            if (name.substringAfterLast('.', "").lowercase() in IMG_EXT) continue
                            record(sb, name, if (supportsText(name)) try { textOf(f, name) } catch (e: Throwable) { "" } else "")
                        }
                    }
                    try { File(d, IDX).writeText(sb.toString(), Charsets.UTF_8); File(d, OLD_IDX).delete(); added++ } catch (e: Exception) { }
                }
                if (added > 0) { cache.evictAll(); done() }
            } finally { backfilling = false }
        }.start()
    }

    /** Xoá chỉ mục (dùng khi cần lập lại). */
    fun clear(ctx: Context) {
        cache.evictAll()
        try { File(ctx.applicationContext.filesDir, "hub/mail").listFiles().orEmpty().forEach { File(it, IDX).delete(); File(it, OLD_IDX).delete() } } catch (e: Exception) { }
    }

    private fun textOf(file: File, name: String): String {
        if (!file.isFile || file.length() > MAX_FILE) return ""
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in TEXT_EXT) {
            if (file.length() > 3_000_000L) return ""
            return file.readText(Charsets.UTF_8).take(MAX_PER_FILE * 2)
        }
        if (ext == "pdf") return PdfText.extract(file)
        if (OfficeHtml.kind(name) == null) return ""
        val head = ByteArray(4)
        val n = file.inputStream().use { it.read(head) }
        if (n >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) return ooxml(file)
        // Office cũ (xls, doc, ppt): dựng HTML bằng trình xem trước rồi bỏ thẻ
        val html = OfficeHtml.toHtml(file, name)
        return android.text.Html.fromHtml(html.substringAfter("<body>", html), android.text.Html.FROM_HTML_MODE_LEGACY).toString().take(MAX_PER_FILE * 2)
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
                if (sb.length >= MAX_PER_FILE * 2) break
                val isSheet = nm.startsWith("xl/worksheets/")
                val p = OfficeHtml.parser(z, nm) ?: continue
                var inText = false
                var cellShared = false
                var inV = false
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT && sb.length < MAX_PER_FILE * 2) {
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
