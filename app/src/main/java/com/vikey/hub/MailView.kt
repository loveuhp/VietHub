package com.vikey.hub

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.TextUtils
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileNotFoundException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Xem thư đầy đủ: tải về máy (HTML, ảnh nhúng, tệp đính kèm) rồi hiển thị trong WebView đã khoá
 * (không chạy JavaScript, không đọc file, mặc định chặn ảnh từ web để không bị theo dõi; bấm nút để tải ảnh).
 */
class MailViewActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var web: WebView
    private lateinit var status: TextView
    private lateinit var remoteBtn: TextView
    private lateinit var attBox: LinearLayout
    private var html = ""
    private var saveFile: File? = null
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun px(v: Int) = ui.px(v)
    private fun tv(text: String, sp: Float, color: Int, bold: Boolean) = TextView(this).apply {
        this.text = text; textSize = sp; setTextColor(color); if (bold) setTypeface(null, Typeface.BOLD)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ui = Ui(this)
        val id = intent.getLongExtra("id", -1L)
        val item = NotifStore.snapshot(this).firstOrNull { it.id == id }
        if (item == null || !item.key.startsWith("mail:")) { finish(); return }
        NotifStore.markRead(this, listOf(id))
        val uid = item.key.removePrefix("mail:")
        val meta = item.meta.split("\n")
        val subject = meta.getOrNull(1).orEmpty().ifBlank { item.text.substringBefore(" — ") }

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(ui.bg); fitsSystemWindows = true }
        root.addView(tv("‹  Quay lại", 16f, ui.blue, true).apply { setPadding(px(18), px(12), px(18), px(8)); setOnClickListener { finish() } })
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(18), px(2), px(18), px(8)) }
        head.addView(tv(subject.ifBlank { "(Không có tiêu đề)" }, 19f, ui.tx, true))
        head.addView(tv(item.title + (meta.getOrNull(0)?.takeIf { it.contains("@") }?.let { "  <$it>" } ?: ""), 13.5f, ui.gray, false).apply { setPadding(0, px(3), 0, 0) })
        head.addView(tv(SimpleDateFormat("EEEE, dd/MM/yyyy HH:mm", Locale("vi")).format(Date(item.time)), 12.5f, ui.gray, false))
        root.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))
        status = tv("Đang tải thư về máy…", 14f, ui.gray, false).apply { setPadding(px(18), px(8), px(18), px(8)) }
        root.addView(status)
        remoteBtn = tv("🖼  Tải ảnh từ web trong thư này", 14f, ui.blue, true).apply {
            setPadding(px(18), px(8), px(18), px(8)); visibility = View.GONE
            setOnClickListener { visibility = View.GONE; web.settings.blockNetworkLoads = false; web.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null) }
        }
        root.addView(remoteBtn)
        web = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            with(settings) {
                javaScriptEnabled = false; allowFileAccess = false; allowContentAccess = false
                blockNetworkLoads = true
                builtInZoomControls = true; displayZoomControls = false
                useWideViewPort = true; loadWithOverviewMode = true
                layoutAlgorithm = WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
            }
            webViewClient = object : WebViewClient() {
                // chỉ mở liên kết khi người dùng chạm (tránh trang tự chuyển hướng); mở bằng ứng dụng ngoài, không điều hướng trong thư
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    if (r.hasGesture()) try { startActivity(Intent(Intent.ACTION_VIEW, r.url)) } catch (e: Exception) { }
                    return true
                }
            }
        }
        root.addView(web, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(px(12), px(4), px(12), px(4)) })
        attBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(18), px(8), px(18), px(10)); visibility = View.GONE }
        root.addView(ScrollView(this).apply { addView(attBox) }, LinearLayout.LayoutParams(MATCH, WRAP))
        setContentView(root)

        Thread {
            val (m, err) = Mail.loadFull(this, uid)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (m == null) { status.setTextColor(ui.red); status.text = err ?: "Không tải được thư."; showText(item.full) }
                else show(m)
            }
        }.start()
    }

    /** Khi chưa tải được bản đầy đủ thì vẫn cho đọc bản chữ đã lưu. */
    private fun showText(t: String) {
        html = wrap("<pre>" + TextUtils.htmlEncode(t.ifBlank { "(Không có nội dung)" }) + "</pre>")
        web.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)
    }

    private fun wrap(body: String) = "<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>" +
        "body{font-family:sans-serif;word-wrap:break-word;margin:12px;color:#111;background:#fff}img{max-width:100%;height:auto}table{max-width:100%}pre{white-space:pre-wrap;font-family:sans-serif;font-size:15px}" +
        "</style></head><body>" + body + "</body></html>"

    private fun show(m: Mail.FullMail) {
        status.visibility = View.GONE
        var body = m.html
        if (body.isBlank()) body = "<pre>" + TextUtils.htmlEncode(m.text.ifBlank { "(Thư không có nội dung)" }) + "</pre>"
        for (f in m.files) if (f.cid.isNotEmpty() && f.type.startsWith("image/") && f.size <= 3_000_000L) {
            try { body = body.replace("cid:" + f.cid, "data:" + f.type + ";base64," + Base64.encodeToString(f.file.readBytes(), Base64.NO_WRAP), ignoreCase = true) } catch (e: Exception) { }
        }
        html = wrap(body)
        remoteBtn.visibility = if (Regex("(?i)<img[^>]+src\\s*=\\s*[\"']?https?://").containsMatchIn(body)) View.VISIBLE else View.GONE
        web.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)

        val atts = m.files.filter { !it.inline }
        if (atts.isEmpty()) return
        attBox.visibility = View.VISIBLE
        attBox.addView(tv("Tệp đính kèm (${atts.size})", 14f, ui.gray, true).apply { setPadding(0, 0, 0, px(4)) })
        for (f in atts) {
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(6), 0, px(6)) }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(f.name, 14.5f, ui.tx, false).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.MIDDLE })
            col.addView(tv(size(f.size), 12f, ui.gray, false))
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(tv("Mở", 15f, ui.blue, true).apply { setPadding(px(12), px(8), px(12), px(8)); setOnClickListener { open(f) } })
            row.addView(tv("Lưu", 15f, ui.blue, true).apply { setPadding(px(12), px(8), px(4), px(8)); setOnClickListener { save(f) } })
            attBox.addView(row)
        }
    }

    private fun size(n: Long) = if (n >= 1_000_000) "%.1f MB".format(n / 1_000_000.0) else "${maxOf(1L, n / 1000)} KB"

    private fun mime(f: Mail.MailFile): String {
        if (f.type.isNotBlank() && f.type != "application/octet-stream") return f.type
        val ext = f.name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    private fun open(f: Mail.MailFile) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(MailFiles.uri(this, f.file), mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) { Toast.makeText(this, "Không có ứng dụng nào mở được tệp này. Hãy bấm Lưu.", Toast.LENGTH_LONG).show() }
    }

    private fun save(f: Mail.MailFile) {
        saveFile = f.file
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime(f)).putExtra(Intent.EXTRA_TITLE, f.name), 41)
        } catch (e: Exception) { Toast.makeText(this, "Không mở được trình chọn nơi lưu", Toast.LENGTH_SHORT).show() }
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val src = saveFile
        val dst = data?.data
        if (req != 41 || res != RESULT_OK || src == null || dst == null) return
        try {
            contentResolver.openOutputStream(dst)?.use { o -> src.inputStream().use { it.copyTo(o) } }
            Toast.makeText(this, "Đã lưu tệp", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) { Toast.makeText(this, "Không lưu được tệp", Toast.LENGTH_SHORT).show() }
    }

    override fun onDestroy() { try { web.destroy() } catch (e: Exception) { }; super.onDestroy() }
}

/** Cho ứng dụng khác (xem ảnh, PDF...) đọc tệp đính kèm trong files/hub/mail qua content://, chỉ khi VietHub cấp quyền cho đúng tệp đó. */
class MailFiles : ContentProvider() {
    companion object {
        const val AUTH = "com.vikey.hub.mailfiles"
        fun uri(ctx: android.content.Context, f: File): Uri {
            val base = File(ctx.filesDir, "hub/mail").canonicalFile
            val rel = f.canonicalFile.relativeTo(base).path.split(File.separatorChar)
            val b = Uri.Builder().scheme("content").authority(AUTH)
            for (s in rel) b.appendPath(s)
            return b.build()
        }
    }

    private fun resolve(u: Uri): File? {
        val c = context ?: return null
        val base = File(c.filesDir, "hub/mail").canonicalFile
        val f = File(base, u.pathSegments.joinToString("/")).canonicalFile
        return if (f.path.startsWith(base.path + File.separator) && f.isFile) f else null
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = resolve(uri) ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? {
        val f = resolve(uri) ?: return null
        val c = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
        c.addRow(arrayOf(f.name.replace(Regex("^f\\d+_"), ""), f.length()))
        return c
    }

    override fun getType(uri: Uri): String? {
        val ext = uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
