package com.vikey.hub

import android.app.Notification
import android.content.Context
import android.os.Bundle
import android.service.notification.StatusBarNotification
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Chẩn đoán: ghi lại CẤU TRÚC thô của thông báo Facebook / Zalo (có những trường nào, kiểu gì, có ảnh không...)
 * để biết ứng dụng đó thực sự đưa gì vào thông báo. File nằm trong bộ nhớ riêng của VietHub, chỉ ghi khi bật trong Cài đặt.
 * Nội dung tin nhắn có trong file: hãy xoá phần riêng tư trước khi gửi cho ai.
 */
object Diag {
    private const val MAX = 60_000

    private fun file(ctx: Context) = File(File(ctx.filesDir, "hub").also { it.mkdirs() }, "diag.txt")

    fun wanted(pkg: String) = pkg.startsWith("com.facebook") || pkg.contains("zalo") ||
        pkg.contains("dialer") || pkg.contains("telecom") || pkg.contains("incallui") || pkg.contains("phone")

    @Synchronized private fun append(ctx: Context, s: String) {
        try {
            val f = file(ctx)
            var all = (if (f.exists()) f.readText() else "") + s
            if (all.length > MAX) all = all.substring(all.length - MAX)
            f.writeText(all)
        } catch (e: Exception) { }
    }

    fun note(ctx: Context, s: String) =
        append(ctx, SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) + " " + s + "\n")

    fun read(ctx: Context): String = try { file(ctx).readText() } catch (e: Exception) { "" }

    fun clear(ctx: Context) { try { file(ctx).delete() } catch (e: Exception) { } }

    private fun cut(s: String, n: Int = 160) = if (s.length > n) s.substring(0, n) + "…" else s

    @Suppress("DEPRECATION")
    private fun describe(v: Any?, depth: Int = 0, lim: Int = 160): String = when (v) {
        null -> "null"
        is CharSequence -> "\"" + cut(v.toString().replace("\n", "⏎"), lim) + "\""
        is Bundle -> if (depth > 2) "Bundle" else v.keySet().joinToString(", ", "{", "}") { k -> k + "=" + describe(v.get(k), depth + 1, lim) }
        is android.graphics.Bitmap -> "Bitmap ${v.width}x${v.height}"
        is Array<*> -> if (depth > 2) "Array[${v.size}]" else v.take(8).joinToString("; ", "[${v.size}: ", "]") { describe(it, depth + 1, lim) }
        is android.os.Parcelable -> v.javaClass.simpleName + ":" + cut(v.toString(), 120)
        else -> v.javaClass.simpleName + ":" + cut(v.toString(), 80)
    }

    fun record(ctx: Context, sbn: StatusBarNotification, allowed: Boolean) {
        try {
            val n = sbn.notification ?: return
            val sb = StringBuilder()
            sb.append("===== ").append(SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date())).append("  ").append(sbn.packageName).append('\n')
            sb.append("id=").append(sbn.id).append(" tag=").append(sbn.tag).append(" ongoing=").append(sbn.isOngoing)
                .append(" groupSummary=").append(n.flags and Notification.FLAG_GROUP_SUMMARY != 0)
                .append(" category=").append(n.category).append(" group=").append(n.group)
                .append(" allowedByFilter=").append(allowed).append('\n')
            sb.append("ticker=").append(describe(n.tickerText)).append(" largeIcon=").append(n.getLargeIcon() != null).append('\n')
            val ex = n.extras
            if (ex != null) for (k in ex.keySet().sorted()) sb.append("  ").append(k).append(" = ").append(describe(ex.get(k), 0, if (k.startsWith("extra", ignoreCase = true) || k.startsWith("EXTRA")) 2000 else 160)).append('\n')
            n.actions?.forEach { a ->
                sb.append("  action \"").append(a.title).append("\" remoteInputs=").append(a.remoteInputs?.size ?: 0)
                    .append(" freeForm=").append(a.remoteInputs?.any { it.allowFreeFormInput } == true).append('\n')
            }
            append(ctx, sb.append('\n').toString())
        } catch (e: Exception) { }
    }
}
