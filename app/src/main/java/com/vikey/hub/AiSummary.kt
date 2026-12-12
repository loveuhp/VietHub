package com.vikey.hub

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Tóm tắt thư / chuỗi chat bằng AI. TUỲ CHỌN, MẶC ĐỊNH TẮT.
 * Khác với phần còn lại của VietHub (lưu trên máy, không gửi đi đâu): khi bạn bấm "Tóm tắt", nội dung thư hoặc đoạn chat đó
 * được gửi tới api.anthropic.com bằng khoá API của chính bạn. Không bật thì VietHub không gửi gì.
 * Khoá API mã hoá bằng Android Keystore (như mật khẩu hộp thư), không nằm trong bản sao lưu.
 */
object AiSummary {
    private const val MODEL = "claude-haiku-5-5"
    private const val MAX_IN = 24_000     // số ký tự gửi đi tối đa mỗi lần (phần cuối của nội dung dài được giữ lại)
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("ai", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = sp(ctx).getBoolean("on", false) && key(ctx).isNotEmpty()
    fun setEnabled(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("on", on).apply() }
    fun isOn(ctx: Context) = sp(ctx).getBoolean("on", false)
    fun hasKey(ctx: Context) = key(ctx).isNotEmpty()

    private fun key(ctx: Context): String {
        val enc = sp(ctx).getString("key", "").orEmpty()
        return if (enc.isEmpty()) "" else (MailCrypt.dec(enc) ?: "")
    }

    /** Lưu khoá API (rỗng = xoá khoá và tắt tính năng). */
    fun saveKey(ctx: Context, k: String) {
        val t = k.trim()
        val e = sp(ctx).edit()
        if (t.isEmpty()) e.remove("key").putBoolean("on", false).putBoolean("agreed", false) else e.putString("key", MailCrypt.enc(t))
        e.apply()
    }

    /** Đã đồng ý lần đầu rằng nội dung sẽ được gửi ra ngoài chưa. */
    fun agreed(ctx: Context) = sp(ctx).getBoolean("agreed", false)
    fun setAgreed(ctx: Context) { sp(ctx).edit().putBoolean("agreed", true).apply() }

    /** Gửi `text` đi tóm tắt. Chạy ở luồng nền. Trả về (bản tóm tắt, lỗi). */
    fun summarize(ctx: Context, what: String, text: String): Pair<String?, String?> {
        val k = key(ctx)
        if (k.isEmpty()) return null to "Chưa nhập khoá API. Vào Cài đặt > Tin nhắn > Tóm tắt bằng AI."
        val body = text.trim().let { if (it.length > MAX_IN) "…" + it.takeLast(MAX_IN) else it }
        if (body.isBlank()) return null to "Không có nội dung để tóm tắt."
        val prompt = "Tóm tắt $what dưới đây bằng tiếng Việt, ngắn gọn (tối đa 6 gạch đầu dòng). " +
            "Nêu rõ: ai nói gì, việc cần làm, hạn chót, số liệu / mã quan trọng. Không bịa thêm thông tin ngoài nội dung.\n\n<noi_dung>\n$body\n</noi_dung>"
        return try {
            val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true
            c.connectTimeout = 15_000; c.readTimeout = 60_000
            c.setRequestProperty("content-type", "application/json")
            c.setRequestProperty("x-api-key", k)
            c.setRequestProperty("anthropic-version", "2023-06-01")
            val req = JSONObject().put("model", MODEL).put("max_tokens", 700)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            c.outputStream.use { it.write(req.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val resp = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = try { JSONObject(resp).getJSONObject("error").optString("message") } catch (e: Exception) { "" }
                return null to when (code) {
                    401 -> "Khoá API không đúng hoặc đã bị thu hồi."
                    429 -> "Dịch vụ AI đang giới hạn truy cập, thử lại sau ít phút."
                    else -> "Dịch vụ AI báo lỗi ($code)" + (if (msg.isNotBlank()) ": $msg" else "")
                }
            }
            val arr = JSONObject(resp).getJSONArray("content")
            val sb = StringBuilder()
            for (i in 0 until arr.length()) { val b = arr.getJSONObject(i); if (b.optString("type") == "text") sb.append(b.optString("text")) }
            sb.toString().trim().ifBlank { null } to (if (sb.isBlank()) "AI không trả về nội dung." else null)
        } catch (e: IOException) { null to "Không kết nối được dịch vụ AI (kiểm tra mạng)." }
        catch (e: Exception) { null to "Lỗi: " + (e.message ?: e.javaClass.simpleName) }
    }

    /** Hộp thoại Tóm tắt: lần đầu hỏi đồng ý gửi nội dung ra ngoài, sau đó hiện "Đang tóm tắt…" rồi kết quả (có nút Chép). Gọi ở luồng giao diện. */
    fun run(act: Activity, ui: Ui, what: String, text: String) {
        val theme = if (ui.dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT
        fun go() {
            val dlg = AlertDialog.Builder(act, theme).setTitle("Tóm tắt").setMessage("Đang tóm tắt…")
                .setPositiveButton("Đóng", null).setNeutralButton("Chép", null).show()
            var result = ""
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if (result.isNotEmpty()) {
                    (act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("VietHub", result))
                    android.widget.Toast.makeText(act, "Đã chép bản tóm tắt", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            Thread {
                val (r, e) = summarize(act, what, text)
                act.runOnUiThread {
                    if (!dlg.isShowing) return@runOnUiThread
                    if (r != null) { result = r; dlg.setMessage(r + "\n\n(Nội dung đã gửi tới dịch vụ AI để tóm tắt.)") } else dlg.setMessage(e ?: "Không tóm tắt được.")
                }
            }.start()
        }
        if (agreed(act)) { go(); return }
        AlertDialog.Builder(act, theme).setTitle("Gửi nội dung tới dịch vụ AI?")
            .setMessage("Để tóm tắt, VietHub gửi nội dung của " + what + " này (tối đa khoảng " + (MAX_IN / 1000) + " nghìn ký tự) tới api.anthropic.com bằng khoá API của bạn. Đây là ngoại lệ so với cam kết lưu trên máy: chỉ gửi khi bạn bấm Tóm tắt. Tắt hoặc xoá khoá trong Cài đặt bất cứ lúc nào.")
            .setPositiveButton("Đồng ý, tóm tắt") { _, _ -> setAgreed(act); go() }.setNegativeButton("Không", null).show()
    }
}
