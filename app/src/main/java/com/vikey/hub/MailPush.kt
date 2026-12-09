package com.vikey.hub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * “Push mail” cho POP3. POP3 không có cơ chế máy chủ báo thư mới, nên VietHub giữ một dịch vụ nền (có thông báo thường trực)
 * và hỏi máy chủ thường xuyên (1, 2 hoặc 5 phút một lần) thay vì 15 phút của chế độ thường. Thư mới đến thì báo ngay.
 */
class MailPush : Service() {
    @Volatile private var running = false
    private var worker: Thread? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (!Mail.pushOn(this) || !Mail.configured(this)) { stopSelf(); return START_NOT_STICKY }
        val n = notif()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(NOTIF, n)
        if (!running) {
            running = true
            worker = Thread { loop() }.also { it.start() }
        }
        return START_STICKY
    }

    private fun loop() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        while (running) {
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "viethub:mail")
            try { wl.acquire(90_000L); Mail.sync(applicationContext) } catch (e: Exception) { } finally { if (wl.isHeld) wl.release() }
            try { Thread.sleep(maxOf(30, Mail.pushSec(this)) * 1000L) } catch (e: InterruptedException) { }
        }
    }

    private fun notif(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Push mail", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java).putExtra("openTab", "mail"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CH).setSmallIcon(R.drawable.ic_stat).setContentTitle("VietHub đang nhận thư")
            .setContentText("Kiểm tra hộp thư mỗi " + (Mail.pushSec(this) / 60).coerceAtLeast(1) + " phút").setContentIntent(pi).setOngoing(true).build()
    }

    override fun onDestroy() { running = false; worker?.interrupt(); super.onDestroy() }

    companion object { private const val CH = "mailpush"; private const val NOTIF = 7302 }
}

/** Sau khi khởi động lại máy hoặc cập nhật VietHub: hẹn lại việc kiểm tra thư và bật lại push mail. */
class MailBoot : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent?) {
        Mail.schedule(ctx)
        Mail.applyPush(ctx)
    }
}
