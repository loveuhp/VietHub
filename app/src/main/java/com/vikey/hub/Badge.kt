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

    fun update(ctx: Context) {
        try {
            val app = ctx.applicationContext
            val prefs = app.getSharedPreferences("hub", Context.MODE_PRIVATE)
            val nm = app.getSystemService(NotificationManager::class.java) ?: return
            val n = NotifStore.snapshot(app).count { !it.read && !it.out && AppFilter.shows(app, it.pkg) }
            if (!prefs.getBoolean("badge", true) || n == 0) { nm.cancel(ID); legacy(app, 0); return }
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
            val b = Notification.Builder(app, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("VietHub")
                .setContentText("$n tin chưa đọc")
                .setNumber(n)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS)
                .setContentIntent(open)
                .setOngoing(true)
            nm.notify(ID, b.build())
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
