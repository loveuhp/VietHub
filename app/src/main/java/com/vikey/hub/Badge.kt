package com.vikey.hub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * Số tin chưa đọc trên biểu tượng ứng dụng ngoài màn hình.
 * Android lấy số/chấm trên biểu tượng từ thông báo của chính ứng dụng, nên VietHub đăng một thông báo yên lặng
 * có setNumber(số chưa đọc). Với Samsung còn gửi thêm broadcast huy hiệu kiểu cũ.
 * Lưu ý: launcher gốc của Android (Pixel) chỉ hiện chấm, không hiện số; Samsung, Xiaomi, Oppo... hiện số.
 */
object Badge {
    private const val CH = "unread_min"
    private const val GROUP = "vh_unread"
    private const val ID = 1001
    private const val BASE = 2000
    private const val MAXN = 30

    fun update(ctx: Context) {
        try {
            val app = ctx.applicationContext
            val prefs = app.getSharedPreferences("hub", Context.MODE_PRIVATE)
            val nm = app.getSystemService(NotificationManager::class.java) ?: return
            val allUnread = NotifStore.snapshot(app).filter { !it.read && !it.out && AppFilter.shows(app, it.pkg) }
            // Thư mới đã có thông báo riêng (Mail.notifyNew) nên không đăng thêm dòng “Mail” ở đây (tránh hiện 2 thông báo); số trên biểu tượng vẫn tính cả thư.
            val unread = allUnread.filter { it.pkg != Mail.PKG }
            val n = allUnread.size
            val old = prefs.getInt("badgePosted", 0)
            fun clear() { for (i in 0 until maxOf(old, MAXN)) nm.cancel(BASE + i); nm.cancel(ID) }
            if (!prefs.getBoolean("badge", true) || n == 0) { clear(); prefs.edit().putInt("badgePosted", 0).apply(); legacy(app, 0); return }
            legacy(app, n)
            if (unread.isEmpty()) { clear(); prefs.edit().putInt("badgePosted", 0).apply(); return }
            if (Build.VERSION.SDK_INT >= 33 &&
                app.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) return

            nm.deleteNotificationChannel("unread")
            val ch = NotificationChannel(CH, "Số tin chưa đọc", NotificationManager.IMPORTANCE_MIN)
            ch.description = "Hiện số tin chưa đọc trên biểu tượng VietHub"
            ch.setShowBadge(true)
            nm.createNotificationChannel(ch)

            val open = PendingIntent.getActivity(
                app, 0, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            // Nhiều launcher (Samsung, Honor...) bỏ qua setNumber và chỉ đếm số thông báo đang hiện của ứng dụng:
            // nên đăng đúng một thông báo yên lặng cho mỗi tin chưa đọc (tối đa MAXN).
            val k = minOf(unread.size, MAXN)
            // Thông báo tổng "VietHub": gom mọi dòng bên dưới thành một cụm gọn, mức thấp nhất (không biểu tượng trên thanh trạng thái, không kêu)
            val inbox = Notification.InboxStyle().setSummaryText("$n tin chưa đọc")
            unread.take(5).forEach { inbox.addLine("${it.app} · ${it.title.ifBlank { "tin mới" }}") }
            nm.notify(ID, Notification.Builder(app, CH)
                .setSmallIcon(R.drawable.ic_stat_hub).setColor(0xFF2F7BFF.toInt())
                .setLargeIcon(appIcon(app, app.packageName))
                .setContentTitle("VietHub")
                .setContentText("$n tin chưa đọc")
                .setStyle(inbox)
                .setNumber(n)
                .setGroup(GROUP).setGroupSummary(true)
                .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                .setOnlyAlertOnce(true).setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS)
                .setContentIntent(open).setOngoing(true).build())
            // Mỗi tin chưa đọc một dòng con (chỉ ghi ứng dụng và người gửi, không lặp nội dung) để launcher đếm đúng số trên biểu tượng
            for (i in 0 until k) {
                val it = unread[i]
                nm.notify(BASE + i, Notification.Builder(app, CH)
                    .setSmallIcon(R.drawable.ic_stat_hub).setColor(0xFF2F7BFF.toInt())
                    .setLargeIcon(appIcon(app, it.pkg))
                    .setContentTitle(it.app)
                    .setContentText(it.title.ifBlank { "Tin chưa đọc" })
                    .setNumber(n)
                    .setGroup(GROUP)
                    .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                    .setOnlyAlertOnce(true).setShowWhen(false)
                    .setCategory(Notification.CATEGORY_STATUS)
                    .setContentIntent(openOf(app, BASE + i, it.conv, it.pkg)).setOngoing(true).build())
            }
            for (i in k until maxOf(old, k)) nm.cancel(BASE + i)
            prefs.edit().putInt("badgePosted", k).apply()
        } catch (e: Exception) { }
    }

    /** Chạm một dòng: mở thẳng cuộc trò chuyện / ứng dụng gốc (qua OpenActivity trong suốt). Mỗi dòng một mã riêng để không bị gộp. */
    private fun openOf(app: Context, req: Int, conv: String, pkg: String): PendingIntent = PendingIntent.getActivity(
        app, req,
        Intent(app, OpenActivity::class.java).setData(android.net.Uri.parse("vikey-hub://open/$req"))
            .putExtra("conv", conv).putExtra("pkg", pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private val icons = java.util.concurrent.ConcurrentHashMap<String, android.graphics.Bitmap>()

    /** Icon app dạng bitmap để đặt vào thông báo; chừa viền trong suốt cho cân với dòng chữ. */
    private fun appIcon(app: Context, pkg: String): android.graphics.Bitmap? = icons[pkg] ?: try {
        val d = if (pkg == Mail.PKG) app.getDrawable(R.drawable.ic_app_mail)!! else app.packageManager.getApplicationIcon(pkg)
        val size = (48 * app.resources.displayMetrics.density).toInt()
        val pad = size / 10
        val b = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(b)
        if (pkg == app.packageName) {
            // Icon VietHub: vẽ y như trên màn hình chính (icon thích ứng phóng 1,5 lần, cắt bo tròn) để khớp với biểu tượng app
            val r = size * 0.28f
            val inner = android.graphics.RectF(pad.toFloat(), pad.toFloat(), (size - pad).toFloat(), (size - pad).toFloat())
            val path = android.graphics.Path().apply { addRoundRect(inner, r, r, android.graphics.Path.Direction.CW) }
            cv.clipPath(path)
            val w = inner.width() * 1.5f
            val cx = size / 2f
            d.setBounds((cx - w / 2).toInt(), (cx - w / 2).toInt(), (cx + w / 2).toInt(), (cx + w / 2).toInt())
            d.draw(cv)
        } else {
            d.setBounds(pad, pad, size - pad, size - pad); d.draw(cv)
        }
        icons[pkg] = b; b
    } catch (e: Exception) { null }

    /** Huy hiệu kiểu cũ (Samsung One UI...). Launcher không hỗ trợ sẽ bỏ qua. */
    private fun legacy(app: Context, n: Int) {
        try {
            val cls = app.packageManager.getLaunchIntentForPackage(app.packageName)?.component?.className ?: return
            val i = Intent("android.intent.action.BADGE_COUNT_UPDATE")
            i.putExtra("badge_count", n)
            i.putExtra("badge_count_package_name", app.packageName)
            i.putExtra("badge_count_class_name", cls)
            app.sendBroadcast(i)
        } catch (e: Exception) { }
    }
}
