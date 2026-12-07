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

    companion object {
        @Volatile var instance: HubListener? = null

        /** Thông báo đang hiện trên máy khớp một cuộc trò chuyện: lấy liên kết mở / trả lời còn mới nhất. */
        fun liveRefs(pkg: String, conv: String, key: String): List<ReplyHub.Ref> {
            val svc = instance ?: return emptyList()
            val out = ArrayList<ReplyHub.Ref>()
            try {
                for (sbn in svc.activeNotifications ?: return emptyList()) {
                    if (sbn.packageName != pkg) continue
                    val n = sbn.notification ?: continue
                    val ex = n.extras
                    val title = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                        .ifBlank { ex?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty() }
                    if (sbn.key == key || NotifStore.convId(pkg, title, sbn.key) == conv)
                        out.add(ReplyHub.Ref(n.contentIntent, ReplyHub.findReply(n)))
                }
            } catch (e: Exception) { }
            return out
        }
    }

    override fun onListenerConnected() {
        instance = this
        // gom lại các thông báo đang hiện (trùng thì NotifStore tự bỏ qua)
        try { activeNotifications?.forEach { handle(it) } } catch (e: Exception) { }
        reconcile()
        Badge.update(this)
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        try { requestRebind(ComponentName(this, HubListener::class.java)) } catch (e: Exception) { }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    /**
     * Thông báo gốc biến mất. Lý do (reason) cho biết vì sao:
     *  - bạn bấm / gạt (1, 2, 3): đã đọc, theo công tắc "Gạt thông báo gốc = đã đọc";
     *  - ứng dụng tự xoá (8, 9) hoặc một thiết bị / ứng dụng khác xoá (10, 11): thường là bạn đã đọc ở laptop,
     *    ở ứng dụng chính chủ hay trên đồng hồ. Theo công tắc "Đồng bộ đã đọc theo thời gian thực".
     * Các lý do khác (hết hạn, tạm hoãn, gỡ ứng dụng...) không phải là đã đọc nên bỏ qua.
     */
    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: NotificationListenerService.RankingMap?, reason: Int) {
        try {
            if (sbn.packageName == packageName) return
            val byUser = reason == 1 || reason == 2 || reason == 3
            val remote = reason == 8 || reason == 9 || reason == 10 || reason == 11
            if (!byUser && !remote) return
            if (byUser && !prefs().getBoolean("swipeRead", true)) return
            if (remote && !prefs().getBoolean("syncRead", true)) return
            NotifStore.readKey(this, sbn.key)
            // cùng cuộc trò chuyện mà không còn thông báo nào đang hiện: đọc hết cuộc trò chuyện đó
            val conv = convOf(sbn)
            if (!stillShowing(sbn.packageName, conv, sbn.key)) NotifStore.readConv(this, conv)
        } catch (e: Exception) { }
    }

    private fun titleOf(sbn: StatusBarNotification): String {
        val ex = sbn.notification?.extras
        return ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            .ifBlank { ex?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty() }.trim()
    }

    private fun convOf(sbn: StatusBarNotification) = NotifStore.convId(sbn.packageName, titleOf(sbn), sbn.key)

    /** Còn thông báo nào (khác khoá đã xoá) của cuộc trò chuyện này đang hiện trên máy không. */
    private fun stillShowing(pkg: String, conv: String, exceptKey: String): Boolean {
        try {
            for (a in activeNotifications ?: return false) {
                if (a.key == exceptKey || a.packageName != pkg) continue
                val n = a.notification ?: continue
                if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
                if (convOf(a) == conv) return true
            }
        } catch (e: Exception) { }
        return false
    }

    /**
     * Đối chiếu kho VietHub với thanh thông báo thật: tin chưa đọc mà thông báo gốc không còn nữa thì thành đã đọc.
     * Bắt những lần VietHub bị hệ thống tắt nền nên lỡ sự kiện xoá. Gọi khi kết nối lại và khi mở app.
     */
    fun reconcile() {
        try {
            if (!prefs().getBoolean("syncRead", true)) return
            val keys = HashSet<String>()
            val convs = HashSet<String>()
            for (a in activeNotifications ?: return) {
                if (a.packageName == packageName) continue
                val n = a.notification ?: continue
                if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
                keys.add(a.key); convs.add(convOf(a))
            }
            NotifStore.reconcile(this, keys, convs)
        } catch (e: Exception) { }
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

    /**
     * Tin cuối của cuộc trò chuyện do chính bạn gửi: người gửi để trống trong khi các tin khác có tên.
     * Trả về (nội dung, thời gian) hoặc null nếu không chắc chắn.
     */
    @Suppress("DEPRECATION")
    private fun selfLast(ex: Bundle): Pair<String, Long>? {
        try {
            val arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return null
            val msgs = Notification.MessagingStyle.Message.getMessagesFromBundleArray(arr)
            if (msgs.isEmpty()) return null
            fun who(m: Notification.MessagingStyle.Message): String =
                (if (Build.VERSION.SDK_INT >= 28) m.senderPerson?.name else m.sender)?.toString().orEmpty()
            val last = msgs.last()
            if (who(last).isNotBlank() || msgs.none { who(it).isNotBlank() }) return null
            val t = last.text?.toString().orEmpty().trim()
            if (t.isEmpty()) return null
            return Pair(t, if (last.timestamp > 0) last.timestamp else System.currentTimeMillis())
        } catch (e: Exception) {
            return null
        }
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

            val ref = ReplyHub.Ref(n.contentIntent, ReplyHub.findReply(n))
            ReplyHub.put(sbn.key, ref)
            ReplyHub.putConv(NotifStore.convId(sbn.packageName, title, sbn.key), ref)
            val mine = selfLast(ex)
            if (mine != null) {
                // tin cuối là của chính bạn (đã trả lời ở ứng dụng gốc): ghi vào cuộc trò chuyện như tin bạn gửi
                NotifStore.addOutgoing(this, sbn.key, sbn.packageName, appName(sbn.packageName), title.trim(), mine.first, mine.second)
                return
            }
            NotifStore.add(this, sbn.key, sbn.packageName, appName(sbn.packageName), title.trim(), text.trim(), sbn.postTime, full)
            // ảnh (ảnh bài đăng, ảnh trong tin nhắn): giải mã ở luồng nền rồi gắn vào tin vừa thêm
            val appCtx = applicationContext
            val key = sbn.key
            Images.io.execute {
                try {
                    val img = Images.extract(appCtx, ex)
                    if (img.isNotEmpty()) NotifStore.setImage(appCtx, key, img)
                } catch (e: Exception) { }
            }
        } catch (e: Exception) { }
    }
}
