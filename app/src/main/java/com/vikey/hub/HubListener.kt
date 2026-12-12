package com.vikey.hub

import android.app.Notification
import android.app.PendingIntent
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

        /** Tiêu đề dùng để gom cuộc trò chuyện (có tách tên người ở thông báo nhật ký Zalo). Phải dùng chung ở mọi nơi tính mã cuộc trò chuyện. */
        fun convTitle(pkg: String, n: Notification?): String {
            val ex = n?.extras
            val title = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                .ifBlank { ex?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty() }
            if (n == null || ex == null || !pkg.startsWith("com.zing.zalo") || ex.containsKey(Notification.EXTRA_MESSAGES)) return title
            val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
                .ifBlank {
                    listOf(
                        ex.getCharSequence(Notification.EXTRA_SUB_TEXT), ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT),
                        ex.getCharSequence(Notification.EXTRA_INFO_TEXT), n.tickerText
                    ).firstOrNull { !it.isNullOrBlank() }?.toString().orEmpty()
                }
            return ZaloDiary.retitle(pkg, title, text)
        }

        /**
         * Gỡ khỏi thanh thông báo các thông báo gốc của những tin vừa đọc trong VietHub.
         * Bỏ qua thông báo còn ứng với tin chưa đọc; thông báo tóm tắt nhóm chỉ gỡ khi cả nhóm đã được gỡ.
         */
        fun dismiss(keys: Set<String>, convs: Set<String>, unreadKeys: Set<String>, unreadConvs: Set<String>) {
            val svc = instance ?: return
            Thread {
                try {
                    val all = svc.activeNotifications?.filter { it.packageName != svc.packageName } ?: return@Thread
                    val (summaries, children) = all.partition { (it.notification?.flags ?: 0) and Notification.FLAG_GROUP_SUMMARY != 0 }
                    val gone = children.filter { sbn ->
                        val conv = NotifStore.convId(sbn.packageName, convTitle(sbn.packageName, sbn.notification).trim(), sbn.key)
                        sbn.isClearable && (sbn.key in keys || conv in convs) && sbn.key !in unreadKeys && conv !in unreadConvs
                    }
                    val goneKeys = gone.map { it.key }.toSet()
                    goneKeys.forEach { svc.cancelNotification(it) }
                    for (s in summaries) {
                        val kids = children.filter { it.groupKey == s.groupKey }
                        // nhóm chỉ còn mỗi dòng tóm tắt: gỡ nốt
                        val emptied = if (kids.isEmpty()) s.key in keys && s.key !in unreadKeys else kids.all { it.key in goneKeys }
                        if (emptied && s.isClearable) svc.cancelNotification(s.key)
                    }
                } catch (e: Exception) { }
            }.start()
        }

        /** Nội dung chính của một thông báo (cùng cách lấy với handle) để đối chiếu. */
        fun noteText(n: Notification): String {
            val ex = n.extras ?: return ""
            val t = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
            return t.ifBlank {
                listOf(
                    ex.getCharSequence(Notification.EXTRA_SUB_TEXT), ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT),
                    ex.getCharSequence(Notification.EXTRA_INFO_TEXT), n.tickerText
                ).firstOrNull { !it.isNullOrBlank() }?.toString().orEmpty()
            }.trim()
        }

        /** Thông báo gốc còn hiện trên máy có cùng khoá VÀ cùng nội dung với tin này: lấy liên kết mở bài của nó. */
        fun liveOpenFor(pkg: String, key: String, text: String): PendingIntent? {
            val svc = instance ?: return null
            try {
                for (sbn in svc.activeNotifications ?: return null) {
                    if (sbn.packageName != pkg || sbn.key != key) continue
                    val n = sbn.notification ?: continue
                    if (noteText(n) == text.trim()) return n.contentIntent
                }
            } catch (e: Exception) { }
            return null
        }

        /** Thông báo đang hiện trên máy khớp một cuộc trò chuyện: lấy liên kết mở / trả lời còn mới nhất. */
        fun liveRefs(pkg: String, conv: String, key: String): List<ReplyHub.Ref> {
            val svc = instance ?: return emptyList()
            val out = ArrayList<ReplyHub.Ref>()
            try {
                for (sbn in svc.activeNotifications ?: return emptyList()) {
                    if (sbn.packageName != pkg) continue
                    val n = sbn.notification ?: continue
                    val title = convTitle(pkg, n)
                    if (sbn.key == key || NotifStore.convId(pkg, title, sbn.key) == conv)
                        out.add(ReplyHub.Ref(n.contentIntent, ReplyHub.findReply(n), ReplyHub.findCall(n)))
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
            if (AutoPhoto.busy(sbn.packageName)) return
            if (byUser && !prefs().getBoolean("swipeRead", true)) return
            if (remote && !prefs().getBoolean("syncRead", true)) return
            NotifStore.readKey(this, sbn.key)
            // cùng cuộc trò chuyện mà không còn thông báo nào đang hiện: đọc hết cuộc trò chuyện đó
            val conv = convOf(sbn)
            if (!stillShowing(sbn.packageName, conv, sbn.key)) NotifStore.readConv(this, conv)
        } catch (e: Exception) { }
    }

    private fun titleOf(sbn: StatusBarNotification): String = convTitle(sbn.packageName, sbn.notification).trim()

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

    /** Danh sách từng tin của thông báo kiểu cuộc trò chuyện (MessagingStyle), cũ -> mới. */
    @Suppress("DEPRECATION")
    private fun msgList(ex: Bundle, title: String, fallbackTime: Long): List<NotifStore.Msg> {
        val out = ArrayList<NotifStore.Msg>()
        try {
            val arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return out
            val ms = Notification.MessagingStyle.Message.getMessagesFromBundleArray(arr)
            fun who(m: Notification.MessagingStyle.Message): String =
                (if (Build.VERSION.SDK_INT >= 28) m.senderPerson?.name else m.sender)?.toString().orEmpty().trim()
            val anyNamed = ms.any { who(it).isNotBlank() }
            for (m in ms.takeLast(30)) {
                var t = m.text?.toString().orEmpty().trim()
                // Zalo chỉ gửi chữ "[Hình ảnh]" trong thông báo, không kèm ảnh: ghi rõ để biết cần mở Zalo xem
                if (t.equals("[Hình ảnh]", ignoreCase = true)) t = "🖼 Hình ảnh (mở Zalo để xem ảnh)"
                val uri = m.dataUri
                val hasImg = uri != null && m.dataMimeType.orEmpty().startsWith("image/")
                if (t.isEmpty() && !hasImg) continue
                val w = who(m)
                val me = anyNamed && w.isBlank()
                val shown = if (!me && w.isNotBlank() && !w.equals(title.trim(), ignoreCase = true) && t.isNotEmpty()) "$w: $t" else t
                out.add(NotifStore.Msg(me, shown, if (m.timestamp > 0) m.timestamp else fallbackTime, if (hasImg) uri else null))
            }
        } catch (e: Exception) { }
        return out
    }

    private fun handle(sbn: StatusBarNotification) {
        try {
            if (sbn.packageName == packageName) return
            if (Diag.wanted(sbn.packageName) && prefs().getBoolean("diag", false))
                Diag.record(this, sbn, AppFilter.allows(this, sbn.packageName, sbn.notification?.category))
            val n = sbn.notification ?: return
            // bỏ thông báo đang chạy (nhạc, cuộc gọi, tiến trình) và thông báo tóm tắt nhóm
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
            if (n.category in skipCategories) return
            if (!AppFilter.gathers(this, sbn.packageName, n.category)) return

            val ex: Bundle = n.extras ?: return
            var title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            var text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
            if (title.isBlank()) title = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty()
            // thông báo không có nội dung chính (hay gặp ở Facebook): lấy dòng phụ, dòng tóm tắt hoặc ticker
            if (text.isBlank()) text = listOf(
                ex.getCharSequence(Notification.EXTRA_SUB_TEXT), ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT),
                ex.getCharSequence(Notification.EXTRA_INFO_TEXT), n.tickerText
            ).firstOrNull { !it.isNullOrBlank() }?.toString().orEmpty()
            // Zalo: thông báo nhật ký có tiêu đề chung "Zalo", tách tên người ra để mỗi người một cuộc trò chuyện
            if (!ex.containsKey(Notification.EXTRA_MESSAGES)) title = ZaloDiary.retitle(sbn.packageName, title, text)
            // Zalo: cuộc gọi thoại / video (nhỡ hoặc đến) về đúng cuộc hội thoại của người gọi, không gom chung dưới tiêu đề chung
            if (!ex.containsKey(Notification.EXTRA_MESSAGES)) ZaloCall.normalize(sbn.packageName, n.category, title, text)?.let { title = it.first; text = it.second }
            // ứng dụng email: chỉ nhận thư mới, bỏ "đã gửi / đang gửi..."
            if (AppFilter.isMailNoise(sbn.packageName, n.category, title, text)) return
            // thông báo đang chạy (nhạc, tiến trình) bị bỏ, trừ cuộc gọi đang đổ chuông
            val callN = Calls.isCall(n.category, title, text)
            if (sbn.isOngoing && !(callN && Calls.ringing(title, text))) return
            val full = fullText(ex, text)
            if (title.isBlank() && text.isBlank() && full.isBlank()) return

            val ref = ReplyHub.Ref(n.contentIntent, ReplyHub.findReply(n), ReplyHub.findCall(n))
            ReplyHub.put(sbn.key, ref)
            ReplyHub.putConv(NotifStore.convId(sbn.packageName, title, sbn.key), ref)
            val appCtx = applicationContext
            val pkgName = sbn.packageName
            val appLabel = appName(sbn.packageName)
            // avatar (Zalo, Messenger, Facebook): lấy từ biểu tượng lớn / ảnh người gửi của thông báo, lưu theo cuộc trò chuyện
            if (Avatars.wanted(sbn.packageName, title)) {
                val avaConv = NotifStore.convId(sbn.packageName, title, sbn.key)
                Images.io.execute { Avatars.capture(appCtx, avaConv, n, ex, sbn.packageName) }
            }
            val msgs = msgList(ex, title, sbn.postTime)
            if (msgs.isNotEmpty()) {
                // cuộc trò chuyện (Zalo, Messenger, Telegram...): mỗi tin một mục theo giờ gửi, kể cả tin bạn đã trả lời
                NotifStore.addMessages(this, sbn.key, sbn.packageName, appLabel, title.trim(), msgs)
                val cid = NotifStore.convId(sbn.packageName, title, sbn.key)
                val withImg = msgs.filter { it.uri != null }
                if (withImg.isEmpty()) {
                    // không có ảnh gắn theo từng tin: thử ảnh lớn của cả thông báo (BigPicture)
                    val key0 = sbn.key
                    Images.io.execute {
                        try {
                            val img = Images.bestImage(appCtx, n, ex, pkgName)
                            if (img.isNotEmpty()) NotifStore.setImage(appCtx, key0, img)
                        } catch (e: Exception) { }
                    }
                }
                if (withImg.isNotEmpty()) Images.io.execute {
                    for (m in withImg) {
                        val name = Images.saveFromUri(appCtx, m.uri!!)
                        if (name.isNotEmpty()) NotifStore.setMsgImage(appCtx, cid, m.text, m.time, name)
                    }
                    if (Diag.wanted(sbn.packageName) && prefs().getBoolean("diag", false))
                        Diag.note(appCtx, "${sbn.packageName} ảnh trong tin: ${withImg.size} tin, lỗi gần nhất: ${Images.lastErr.ifEmpty { "không" }}")
                }
                return
            }
            val itemId = NotifStore.add(this, sbn.key, sbn.packageName, appLabel, title.trim(), text.trim(), sbn.postTime, full, "", callN)
            // liên kết gốc riêng của từng tin (bấm từng tin lẻ để mở đúng bài)
            ReplyHub.putItem(itemId, n.contentIntent)
            // ảnh (ảnh bài đăng, ảnh trong tin nhắn): giải mã ở luồng nền rồi gắn vào tin vừa thêm
            val key = sbn.key
            Images.io.execute {
                try {
                    // mọi ứng dụng: BigPicture, ảnh trong tin nhắn, ảnh thu nhỏ, ảnh trong giao diện tuỳ biến (TikTok...)
                    val img = Images.bestImage(appCtx, n, ex, pkgName)
                    if (img.isNotEmpty()) NotifStore.setImageById(appCtx, itemId, img)
                    else AutoPhoto.offer(appCtx, itemId, sbn.packageName, key, title.trim(), text, n.contentIntent)
                    if (Diag.wanted(sbn.packageName) && prefs().getBoolean("diag", false))
                        Diag.note(appCtx, "${sbn.packageName} ảnh bài đăng: ${img.ifEmpty { "không có" }}, lỗi gần nhất: ${Images.lastErr.ifEmpty { "không" }}")
                } catch (e: Exception) { }
            }
        } catch (e: Exception) { }
    }
}
