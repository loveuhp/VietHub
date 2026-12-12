package com.vikey.hub

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import java.io.File
import android.webkit.WebView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Xem trước tệp đính kèm ngay trong ứng dụng: ảnh, PDF, văn bản (txt, csv, log, json...). Word / Excel / PowerPoint (docx, xlsx, pptx) dựng lại thành bản xem nhanh. */
object AttachPreview {
    private fun ext(f: Mail.MailFile) = f.name.substringAfterLast('.', "").lowercase()
    private fun isImage(f: Mail.MailFile) = f.type.startsWith("image/") || ext(f) in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")
    private fun isPdf(f: Mail.MailFile) = f.type == "application/pdf" || ext(f) == "pdf"
    private fun isText(f: Mail.MailFile) = f.type.startsWith("text/") || ext(f) in setOf("txt", "csv", "log", "json", "xml", "md", "ini")

    fun supported(f: Mail.MailFile) = (isImage(f) && f.size <= 25_000_000L) || isPdf(f) || OfficeHtml.supported(f.name, f.type, f.size) || (isText(f) && f.size <= 3_000_000L)

    fun show(act: Activity, f: Mail.MailFile, onOpen: () -> Unit = {}, onSave: (() -> Unit)? = null, onShare: ((android.view.View) -> Unit)? = null) {
        val ui = Ui(act)
        val dlg = Dialog(act, android.R.style.Theme_DeviceDefault_NoActionBar)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(if (ui.dark) Color.BLACK else 0xFFF2F2F7.toInt()) }
        val bar = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(ui.px(16), ui.px(10), ui.px(8), ui.px(10)) }
        bar.addView(TextView(act).apply {
            text = f.name; textSize = 15f; setTextColor(ui.tx); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            setTypeface(null, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        for ((label, fn) in listOfNotNull<Pair<String, (android.view.View) -> Unit>>("Mở" to { _: android.view.View -> onOpen() }, onSave?.let { save -> "Lưu" to { _: android.view.View -> save() } }, onShare?.let { "Gửi" to it })) bar.addView(TextView(act).apply {
            text = label; textSize = 15f; setTextColor(ui.tabBlue); setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(ui.px(10), ui.px(6), ui.px(10), ui.px(6)); setOnClickListener { fn(it) }
        })
        bar.addView(TextView(act).apply {
            text = "Đóng"; textSize = 15f; setTextColor(ui.tabBlue); setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(ui.px(14), ui.px(6), ui.px(14), ui.px(6)); setOnClickListener { dlg.dismiss() }
        })
        root.addView(bar)
        val body = android.widget.FrameLayout(act)
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val msg = TextView(act).apply { textSize = 14f; setTextColor(ui.gray); gravity = Gravity.CENTER; text = "Đang mở…" }
        body.addView(msg, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        dlg.setContentView(root)
        dlg.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        dlg.show()

        fun web(html: String) {
            val w = WebView(act).apply {
                setBackgroundColor(Color.WHITE)
                with(settings) {
                    javaScriptEnabled = false; allowFileAccess = false; allowContentAccess = false; blockNetworkLoads = true
                    setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false
                    useWideViewPort = true; loadWithOverviewMode = true
                }
                loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)
            }
            msg.visibility = View.GONE
            body.addView(w, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        fun fail(e: String) { msg.text = e }

        Thread {
            try {
                when {
                    isImage(f) -> {
                        val b64 = Base64.encodeToString(f.file.readBytes(), Base64.NO_WRAP)
                        val mime = if (f.type.startsWith("image/")) f.type else "image/" + ext(f).replace("jpg", "jpeg")
                        act.runOnUiThread { web("<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"></head><body style=\"margin:0;background:#000\"><img style=\"width:100%;height:auto\" src=\"data:$mime;base64,$b64\"></body></html>") }
                    }
                    OfficeHtml.supported(f.name, f.type, f.size) -> {
                        val h = OfficeHtml.toHtml(f.file, f.name)
                        act.runOnUiThread { web(h) }
                    }
                    isText(f) -> {
                        val t = f.file.readText(Charsets.UTF_8)
                        act.runOnUiThread { web("<html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"></head><body style=\"margin:12px\"><pre style=\"white-space:pre-wrap;word-wrap:break-word;font-size:14px\">" + android.text.TextUtils.htmlEncode(t) + "</pre></body></html>") }
                    }
                    isPdf(f) -> {
                        // dựng từng trang thành ảnh JPEG trong thư mục tạm rồi cho WebView hiển thị: chụm hai ngón để phóng to, kéo để di chuyển
                        val dir = File(act.cacheDir, "pdfprev").apply { deleteRecursively(); mkdirs() }
                        dlg.setOnDismissListener { dir.deleteRecursively() }
                        val pfd = ParcelFileDescriptor.open(f.file, ParcelFileDescriptor.MODE_READ_ONLY)
                        val r = PdfRenderer(pfd)
                        val pageCount = r.pageCount
                        val total = minOf(pageCount, 80)
                        val wPx = if (total <= 15) 3000 else if (total <= 40) 2400 else 1800   // ít trang thì dựng nét hơn để phóng to vẫn đọc được
                        val html = StringBuilder("<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1, minimum-scale=0.5, maximum-scale=6, user-scalable=yes\"></head><body style=\"margin:0;background:#888\">")
                        try {
                            for (i in 0 until total) {
                                if (!dlg.isShowing) return@Thread
                                act.runOnUiThread { msg.text = "Đang dựng trang " + (i + 1) + "/" + total + "…" }
                                val p = r.openPage(i)
                                val h = (wPx.toFloat() * p.height / p.width).toInt().coerceAtLeast(1)
                                val bmp = Bitmap.createBitmap(wPx, h, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(Color.WHITE)
                                p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                p.close()
                                File(dir, "p$i.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 93, it) }
                                bmp.recycle()
                                html.append("<img src=\"p$i.jpg\" style=\"display:block;width:100%;height:auto;margin:0 0 6px\">")
                            }
                        } finally { try { r.close(); pfd.close() } catch (e: Exception) { } }
                        if (pageCount > total) html.append("<p style=\"color:#fff;text-align:center\">… chỉ hiện 80 trang đầu</p>")
                        html.append("</body></html>")
                        File(dir, "index.html").writeText(html.toString())
                        act.runOnUiThread {
                            if (!dlg.isShowing) return@runOnUiThread
                            val w = WebView(act).apply {
                                setBackgroundColor(0xFF888888.toInt())
                                with(settings) {
                                    javaScriptEnabled = false; allowFileAccess = true; allowContentAccess = false; blockNetworkLoads = true
                                    setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false
                                    useWideViewPort = true; loadWithOverviewMode = true
                                }
                                loadUrl("file://" + File(dir, "index.html").absolutePath)
                            }
                            msg.visibility = View.GONE
                            body.addView(w, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        }
                    }
                    else -> act.runOnUiThread { fail("Không xem trước được định dạng này.") }
                }
            } catch (e: Throwable) { act.runOnUiThread { fail("Không xem trước được tệp này (" + e.javaClass.simpleName + ": " + (e.message ?: "").take(80) + "). Hãy bấm Mở hoặc Lưu.") } }
        }.start()
    }
}
