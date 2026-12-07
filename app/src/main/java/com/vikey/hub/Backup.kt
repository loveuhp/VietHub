package com.vikey.hub

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Sao lưu / khôi phục cài đặt + toàn bộ thông báo ra một file zip (không mã hoá). */
object Backup {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("hub", Context.MODE_PRIVATE)

    fun write(ctx: Context, uri: Uri) {
        val out = ctx.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Không mở được file")
        ZipOutputStream(out.buffered()).use { zip ->
            fun put(name: String, b: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(b); zip.closeEntry() }
            put("manifest.json", JSONObject().put("app", "viethub").put("format", 1).toString().toByteArray())
            val arr = JSONArray()
            for ((k, v) in prefs(ctx).all) {
                if (v == null) continue
                val t = when (v) {
                    is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; is String -> "s"
                    is Set<*> -> "ss"; else -> continue
                }
                val value: Any = if (v is Set<*>) JSONArray(v.map { it.toString() }) else v
                arr.put(JSONObject().put("k", k).put("t", t).put("v", value))
            }
            put("prefs.json", arr.toString().toByteArray())
            put("items.json", NotifStore.exportBytes(ctx))
            // ảnh đính kèm thông báo
            val used = NotifStore.snapshot(ctx).map { it.img }.filter { it.isNotEmpty() }.toSet()
            for (name in used) {
                val f = Images.file(ctx, name)
                if (f.exists()) put("img/$name", f.readBytes())
            }
        }
    }

    /** Đọc hết và kiểm tra trước, chỉ ghi đè khi file hợp lệ. */
    fun read(ctx: Context, uri: Uri) {
        val files = HashMap<String, ByteArray>()
        val imgs = HashMap<String, ByteArray>()
        var total = 0L
        val ins = ctx.contentResolver.openInputStream(uri) ?: throw IOException("Không mở được file")
        ZipInputStream(ins.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val isImg = e.name.startsWith("img/") && Regex("img/[0-9a-f]{32}\\.jpg").matches(e.name)
                if (!isImg && e.name != "manifest.json" && e.name != "prefs.json" && e.name != "items.json") continue
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val len = zip.read(chunk)
                    if (len < 0) break
                    buf.write(chunk, 0, len); total += len
                    if (total > 100L * 1024 * 1024) throw IOException("File quá lớn")
                }
                if (isImg) imgs[e.name.removePrefix("img/")] = buf.toByteArray() else files[e.name] = buf.toByteArray()
            }
        }
        val manifest = files["manifest.json"]?.let { JSONObject(String(it)) }
        if (manifest?.optString("app") != "viethub") throw IOException("Đây không phải file sao lưu VietHub")
        val arr = JSONArray(String(files["prefs.json"] ?: throw IOException("File thiếu cài đặt")))
        val items = files["items.json"] ?: throw IOException("File thiếu thông báo")
        NotifStore.importBytes(ctx, items) // ném lỗi nếu hỏng, trước khi đụng tới cài đặt
        for ((name, b) in imgs) try { Images.file(ctx, name).writeBytes(b) } catch (e: Exception) { }

        val ed = prefs(ctx).edit()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val k = o.getString("k")
            when (o.getString("t")) {
                "b" -> ed.putBoolean(k, o.getBoolean("v"))
                "i" -> ed.putInt(k, o.getInt("v"))
                "l" -> ed.putLong(k, o.getLong("v"))
                "f" -> ed.putFloat(k, o.getDouble("v").toFloat())
                "s" -> ed.putString(k, o.getString("v"))
                "ss" -> {
                    val a = o.getJSONArray("v")
                    ed.putStringSet(k, HashSet<String>().apply { for (j in 0 until a.length()) add(a.getString(j)) })
                }
            }
        }
        ed.apply()
    }
}
