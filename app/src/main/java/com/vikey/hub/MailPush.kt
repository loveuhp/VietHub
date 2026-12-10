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
 * “Push mail”. POP3 không có cơ chế máy chủ báo thư mới, nên VietHub giữ một dịch vụ nền (có thông báo thường trực)
 * và hỏi máy chủ thường xuyên (1, 2 hoặc 5 phút một lần) thay vì 15 phút của chế độ thường. Thư mới đến thì báo ngay.
 * Với Exchange: giữ kết nối EWS streaming, máy chủ báo thư mới thì tải ngay (vài giây); nếu kết nối hỏng thì hỏi theo chu kỳ rồi nối lại.
 */
class MailPush : Service() {
    @Volatile private var running = false
    @Volatile private var client: EwsClient? = null
    private var worker: Thread? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (!Mail.pushOn(this) || !Mail.configured(this)) { stopSelf(); return START_NOT_STICKY }
        alive = true
        val n = notif()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(NOTIF, n)
        if (!running) {
            running = true
            worker = Thread { loop() }.also { it.start() }
        }
        return START_STICKY
    }

    private fun syncLocked(pm: PowerManager) {
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "viethub:mail")
        try { wl.acquire(90_000L); Mail.sync(applicationContext) } catch (e: Exception) { } finally { if (wl.isHeld) wl.release() }
    }

    private fun sleepSec(sec: Int) { try { Thread.sleep(sec * 1000L) } catch (e: InterruptedException) { } }

    private fun loop() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        while (running) {
            val ec = if (Mail.isEws(this)) Mail.ewsCfg(this) else null
            if (ec == null) {
                syncLocked(pm)
                sleepSec(maxOf(30, Mail.pushSec(this)))
                continue
            }
            // Exchange: đồng bộ bù một lượt rồi giữ kết nối streaming
            syncLocked(pm)
            if (!running) break
            if (Mail.authFailed(this)) { sleepSec(600); continue }
            val longRun = streamOnce(ec, pm)
            sleepSec(if (longRun) 3 else maxOf(30, Mail.pushSec(this)))
        }
    }

    /** Chạy một phiên streaming cho tới khi máy chủ đóng kết nối hoặc lỗi. true nếu phiên kéo dài trên 1 phút (kết nối ổn). */
    private fun streamOnce(ec: EwsClient.Cfg, pm: PowerManager): Boolean {
        val cl = EwsClient(ec)
        client = cl
        val started = System.currentTimeMillis()
        var lastSync = started
        try {
            cl.stream(30, object : EwsClient.StreamListener {
                override fun onNewMail() {
                    var tries = 0
                    while (Mail.busy() && tries < 5 && running) { sleepSec(2); tries++ }
                    syncLocked(pm)
                    lastSync = System.currentTimeMillis()
                }
                override fun tick() {
                    // phòng khi lỡ một thông báo: cứ 5 phút kiểm tra bù một lần
                    if (System.currentTimeMillis() - lastSync > 300_000L) { syncLocked(pm); lastSync = System.currentTimeMillis() }
                }
                override fun stopped(): Boolean = !running
            })
        } catch (e: Exception) {
            return System.currentTimeMillis() - started > 60_000L
        } finally {
            client = null
            try { cl.close() } catch (e: Exception) { }
        }
        return System.currentTimeMillis() - started > 60_000L
    }

    private fun notif(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        // Kênh cũ (mức LOW) hay bật banner; đổi sang kênh mới mức MIN: im lặng, không banner, không biểu tượng trên thanh trạng thái.
        try { nm.deleteNotificationChannel("mailpush") } catch (e: Exception) { }
        nm.createNotificationChannel(NotificationChannel(CH, "Push mail (chạy nền)", NotificationManager.IMPORTANCE_MIN).also {
            it.setShowBadge(false); it.lockscreenVisibility = Notification.VISIBILITY_SECRET; it.setSound(null, null); it.enableVibration(false)
        })
        val pi = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java).putExtra("openTab", "mail"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CH).setSmallIcon(R.drawable.ic_stat_hub).setColor(0xFF2F7BFF.toInt()).setContentTitle("VietHub đang nhận thư")
            .setContentText(if (Mail.isEws(this)) "Exchange: nhận thư tức thì" else "Kiểm tra hộp thư mỗi " + (Mail.pushSec(this) / 60).coerceAtLeast(1) + " phút")
            .setContentIntent(pi).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_SECRET).setCategory(Notification.CATEGORY_SERVICE).build()
    }

    override fun onDestroy() { alive = false; running = false; try { client?.abort() } catch (e: Exception) { }; worker?.interrupt(); super.onDestroy() }

    companion object {
        private const val CH = "mailpush2"; private const val NOTIF = 7302
        /** true khi dịch vụ đang chạy: mở app không cần khởi động lại (tránh đăng lại thông báo mỗi lần vào app). */
        @Volatile var alive = false
    }
}

/** Sau khi khởi động lại máy hoặc cập nhật VietHub: hẹn lại việc kiểm tra thư và bật lại push mail. */
class MailBoot : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent?) {
        Mail.schedule(ctx)
        Mail.applyPush(ctx)
    }
}
