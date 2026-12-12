package com.vikey.hub

import android.app.Activity
import android.os.Bundle
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/** Xem .pptx ngay trong VietHub: giải nén rồi để assets/pptx.html dựng từng slide (không dùng thư viện ngoài, không ra mạng). */
class PptxViewActivity : Activity() {
    private var web: WebView? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val f = File(intent.getStringExtra("path").orEmpty())
        if (!f.isFile) { finish(); return }
        title = intent.getStringExtra("name") ?: f.name
        val w = WebView(this)
        web = w
        w.settings.javaScriptEnabled = true
        w.settings.blockNetworkLoads = true
        w.settings.builtInZoomControls = true
        w.settings.displayZoomControls = false
        w.settings.useWideViewPort = true
        w.addJavascriptInterface(object {
            @JavascriptInterface fun data(): String = try { read(f) } catch (e: Throwable) { "{}" }
        }, "Android")
        setContentView(w)
        w.loadUrl("file:///android_asset/pptx.html")
    }

    private fun read(f: File): String {
        val out = JSONObject()
        var total = 0L
        ZipFile(f).use { z ->
            for (e in z.entries()) {
                val ext = e.name.substringAfterLast('.').lowercase()
                val image = ext in listOf("png", "jpg", "jpeg", "gif", "svg", "webp", "bmp")
                if (ext != "xml" && ext != "rels" && !image) continue
                if (e.size > 8_000_000L || total + e.size > 40_000_000L) continue
                total += e.size
                val bytes = z.getInputStream(e).use { it.readBytes() }
                val mime = if (ext == "svg") "svg+xml" else ext.replace("jpg", "jpeg")
                out.put(e.name, if (image) "data:image/$mime;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP) else String(bytes, Charsets.UTF_8))
            }
        }
        return out.toString()
    }

    override fun onDestroy() { web?.destroy(); super.onDestroy() }
}
