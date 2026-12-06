package com.vikey.hub

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Đọc mọi thông báo của máy (khi người dùng đã bật quyền) và đưa vào NotifStore. */
class HubListener : NotificationListenerService() {
    private val names = HashMap<String, String>()
    private val skipCategories = setOf(
        Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE
    )

    override fun onListenerConnected() {
        // gom lại các thông báo đang hiện (trùng thì NotifStore tự bỏ qua)
        try { activeNotifications?.forEach { handle(it) } } catch (e: Exception) { }
    }

    override fun onListenerDisconnected() {
        try { requestRebind(ComponentName(this, HubListener::class.java)) } catch (e: Exception) { }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (prefs().getBoolean("swipeRead", true)) NotifStore.readKey(this, sbn.key)
    }

    private fun prefs() = getSharedPreferences("hub", Context.MODE_PRIVATE)

    private fun appName(pkg: String): String = names.getOrPut(pkg) {
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) { pkg.substringAfterLast('.') }
    }

    private fun handle(sbn: StatusBarNotification) {
        try {
            if (sbn.packageName == packageName) return
            val n = sbn.notification ?: return
            // bỏ thông báo đang chạy (nhạc, cuộc gọi, tiến trình) và thông báo tóm tắt nhóm
            if (sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
            if (n.category in skipCategories) return
            if (sbn.packageName in (prefs().getStringSet("blocked", emptySet()) ?: emptySet())) return

            val ex: Bundle = n.extras ?: return
            var title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
            if (title.isBlank()) title = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty()
            if (title.isBlank() && text.isBlank()) return

            ReplyHub.put(sbn.key, ReplyHub.Ref(n.contentIntent, ReplyHub.findReply(n)))
            NotifStore.add(this, sbn.key, sbn.packageName, appName(sbn.packageName), title.trim(), text.trim(), sbn.postTime)
        } catch (e: Exception) { }
    }
}
