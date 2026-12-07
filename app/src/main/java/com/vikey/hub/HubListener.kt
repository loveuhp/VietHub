package com.vikey.hub

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Build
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

    /**
     * Nội dung đầy đủ của thông báo: cuộc trò chuyện (MessagingStyle: Zalo, Messenger, Telegram...),
     * danh sách dòng (InboxStyle: email) hoặc văn bản dài. Trả về rỗng nếu không có gì hơn phần xem trước.
     */
    @Suppress("DEPRECATION")
    private fun fullText(ex: Bundle, preview: String): String {
        val lines = ArrayList<String>()
        try {
            val arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (arr != null) {
                for (m in Notification.MessagingStyle.Message.getMessagesFromBundleArray(arr).takeLast(30)) {
                    val who = (if (Build.VERSION.SDK_INT >= 28) m.senderPerson?.name else m.sender)?.toString().orEmpty()
                    val t = m.text?.toString().orEmpty()
                    if (t.isBlank()) continue
                    lines.add(if (who.isBlank()) t else "$who: $t")
                }
            }
        } catch (e: Exception) { }
        if (lines.isEmpty()) try {
            ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { l ->
                if (!l.isNullOrBlank()) lines.add(l.toString())
            }
        } catch (e: Exception) { }
        val joined = lines.joinToString("\n").trim()
        if (joined.isNotEmpty() && joined != preview.trim()) return joined
        val big = ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty().trim()
        return if (big.isNotEmpty() && big != preview.trim()) big else ""
    }

    private fun handle(sbn: StatusBarNotification) {
        try {
            if (sbn.packageName == packageName) return
            val n = sbn.notification ?: return
            // bỏ thông báo đang chạy (nhạc, cuộc gọi, tiến trình) và thông báo tóm tắt nhóm
            if (sbn.isOngoing || n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
            if (n.category in skipCategories) return
            if (!AppFilter.allows(this, sbn.packageName)) return

            val ex: Bundle = n.extras ?: return
            var title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
            if (title.isBlank()) title = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty()
            val full = fullText(ex, text)
            if (title.isBlank() && text.isBlank() && full.isBlank()) return

            ReplyHub.put(sbn.key, ReplyHub.Ref(n.contentIntent, ReplyHub.findReply(n)))
            NotifStore.add(this, sbn.key, sbn.packageName, appName(sbn.packageName), title.trim(), text.trim(), sbn.postTime, full)
        } catch (e: Exception) { }
    }
}
