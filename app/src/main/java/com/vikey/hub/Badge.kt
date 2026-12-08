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
    private const val CH = "unread"
    private const val ID = 1001
    private const val BASE = 2000
    private const val MAXN = 30

    fun update(ctx: Context) {
        try {
            val app = ctx.applicationContext
            val prefs = app.getSharedPreferences("hub", Context.MODE_PRIVATE)
            val nm = app.getSystemService(NotificationManager::class.java) ?: return
            val unread = NotifStore.snapshot(app).filter { !it.read && !it.out && AppFilter.shows(app, it.pkg) }
            val n = unread.size
            val old = prefs.getInt("badgePosted", 0)
            fun clear() { for (i in 0 until maxOf(old, MAXN)) nm.cancel(BASE + i); nm.cancel(ID) }
            if (!prefs.getBoolean("badge", true) || n == 0) { clear(); prefs.edit().putInt("badgePosted", 0).apply(); legacy(app, 0); return }
            legacy(app, n)
            if (Build.VERSION.SDK_INT >= 33 &&
                app.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) return

            val ch = NotificationChannel(CH, "Số tin chưa đọc", NotificationManager.IMPORTANCE_LOW)
            ch.description = "Hiện số tin chưa đọc trên biểu tượng VietHub"
            ch.setShowBadge(true)
            nm.createNotificationChannel(ch)

            val open = PendingIntent.getActivity(
                app, 0, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            // Nhiều launcher (Samsung, Honor...) bỏ qua setNumber và chỉ đếm số thông báo đang hiện của ứng dụng:
            // nên đăng đúng một thông báo yên lặng cho mỗi tin chưa đọc (tối đa MAXN).
            nm.cancel(ID)
            val k = minOf(n, MAXN)
            for (i in 0 until k) {
                val it = unread[i]
                val b = Notification.Builder(app, CH)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(it.title.ifBlank { it.app })
                    .setContentText(it.text.ifBlank { "$n tin chưa đọc" })
                    .setSubText("$n tin chưa đọc")
                    .setNumber(n)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setCategory(Notification.CATEGORY_STATUS)
                    .setContentIntent(open)
                    .setOngoing(true)
                nm.notify(BASE + i, b.build())
            }
            for (i in k until maxOf(old, k)) nm.cancel(BASE + i)
            prefs.edit().putInt("badgePosted", k).apply()
        } catch (e: Exception) { }
    }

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
