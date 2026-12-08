package com.vikey.hub

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle

/**
 * Giữ trong RAM các PendingIntent của thông báo gốc (mở đúng cuộc trò chuyện, trả lời nhanh).
 * Lưu theo khoá thông báo VÀ theo cuộc trò chuyện (ứng dụng + tên người gửi) để thông báo mới của cùng
 * một người vẫn dùng được; ngoài ra còn hỏi thẳng thông báo đang hiện trên máy để lấy liên kết còn mới.
 * PendingIntent không lưu ra file được, nên sau khi khởi động lại máy thì chỉ còn \"Mở ứng dụng\".
 */
object ReplyHub {
    class Ref(val open: PendingIntent?, val reply: Notification.Action?, val call: Notification.Action? = null)

    private fun lru(): MutableMap<String, Ref> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Ref>() {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Ref>?): Boolean = size > 300
        }
    )

    private val refs = lru()
    private val convRefs = lru()

    fun put(key: String, ref: Ref) { refs.remove(key); refs[key] = ref }

    /** Ghi liên kết mới nhất của một cuộc trò chuyện; không ghi đè bằng thông báo thiếu nút trả lời / mở. */
    fun putConv(conv: String, ref: Ref) {
        val old = convRefs[conv]
        val merged = Ref(ref.open ?: old?.open, ref.reply ?: old?.reply, ref.call ?: old?.call)
        convRefs.remove(conv); convRefs[conv] = merged
    }

    fun canReply(key: String, conv: String) = refs[key]?.reply != null || convRefs[conv]?.reply != null

    /** Như canReply nhưng hỏi cả thông báo đang hiện trên máy (chậm hơn, chỉ dùng khi mở một cuộc trò chuyện). */
    fun canReplyNow(key: String, conv: String, pkg: String) =
        canReply(key, conv) || HubListener.liveRefs(pkg, conv, key).any { it.reply != null }

    /** Tìm nút \"Trả lời\" có ô nhập tự do: trên thông báo, rồi tới các nút dành cho đồng hồ (WearableExtender). */
    fun findReply(n: Notification): Notification.Action? {
        fun free(a: Notification.Action) = a.remoteInputs?.any { it.allowFreeFormInput } == true
        val lists = ArrayList<List<Notification.Action>>()
        n.actions?.let { lists.add(it.toList()) }
        try { lists.add(Notification.WearableExtender(n).actions) } catch (e: Exception) { }
        if (Build.VERSION.SDK_INT >= 28) {
            for (l in lists) l.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY && free(it) }?.let { return it }
        }
        for (l in lists) l.firstOrNull { free(it) }?.let { return it }
        // Facebook / Messenger đôi khi khai báo ô trả lời không đánh dấu "nhập tự do": vẫn nhận nếu đúng là nút trả lời
        for (l in lists) l.firstOrNull { a ->
            a.remoteInputs?.isNotEmpty() == true && replyWords.any { w -> a.title?.toString().orEmpty().lowercase().contains(w) }
        }?.let { return it }
        return null
    }

    /** Nút "Gọi lại" trên thông báo cuộc gọi nhỡ (điện thoại, Zalo...). */
    fun findCall(n: Notification): Notification.Action? {
        val lists = ArrayList<List<Notification.Action>>()
        n.actions?.let { lists.add(it.toList()) }
        try { lists.add(Notification.WearableExtender(n).actions) } catch (e: Exception) { }
        for (l in lists) l.firstOrNull { a ->
            a.remoteInputs.isNullOrEmpty() && a.actionIntent != null &&
                a.title?.toString().orEmpty().let { t -> Fmt.fold(t).let { f -> f.contains("goi lai") || f.contains("call back") || f.contains("callback") } }
        }?.let { return it }
        return null
    }

    /** Gọi lại: 3 = đã bấm nút "Gọi lại" của ứng dụng, 4 = đã mở trình quay số với số trong thông báo, còn lại như open(). */
    fun callBack(ctx: Context, key: String, conv: String, pkg: String, text: String): Int {
        val cands = ArrayList<Notification.Action>()
        HubListener.liveRefs(pkg, conv, key).forEach { r -> r.call?.let { cands.add(it) } }
        refs[key]?.call?.let { cands.add(it) }
        convRefs[conv]?.call?.let { cands.add(it) }
        for (a in cands) {
            val pi = a.actionIntent ?: continue
            if (send(ctx, pi)) return 3
        }
        val num = Calls.number(text)
        if (num != null) {
            try {
                ctx.startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + android.net.Uri.encode(num))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return 4
            } catch (e: Exception) { }
        }
        return open(ctx, key, conv, pkg)
    }

    private val replyWords = listOf("trả lời", "tra loi", "reply", "respond", "phản hồi")

    fun reply(ctx: Context, key: String, conv: String, pkg: String, text: String): Boolean {
        val cands = ArrayList<Notification.Action>()
        HubListener.liveRefs(pkg, conv, key).forEach { r -> r.reply?.let { cands.add(it) } }
        refs[key]?.reply?.let { cands.add(it) }
        convRefs[conv]?.reply?.let { cands.add(it) }
        for (act in cands) {
            val inputs = act.remoteInputs ?: continue
            val intent = Intent()
            val bundle = Bundle()
            for (ri in inputs) bundle.putCharSequence(ri.resultKey, text)
            RemoteInput.addResultsToIntent(inputs, intent, bundle)
            try { act.actionIntent.send(ctx, 0, intent); return true } catch (e: PendingIntent.CanceledException) { }
        }
        return false
    }

    private fun send(ctx: Context, pi: PendingIntent): Boolean = try {
        if (Build.VERSION.SDK_INT >= 34) {
            val o = ActivityOptions.makeBasic()
            o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            pi.send(ctx, 0, null, null, null, null, o.toBundle())
        } else pi.send()
        true
    } catch (e: PendingIntent.CanceledException) { false }

    /**
     * 2 = mở đúng cuộc trò chuyện, 5 = mở ứng dụng và đang tự tìm đúng cuộc trò chuyện theo tên (qua Trợ năng),
     * 1 = chỉ mở được ứng dụng, 0 = không mở được.
     * Thông báo đã đọc ở ứng dụng chính thì liên kết gốc có thể đã mất: khi đó mở lại ứng dụng đó và bấm vào đúng tên cuộc trò chuyện.
     */
    fun open(ctx: Context, key: String, conv: String, pkg: String, title: String = ""): Int {
        val cands = ArrayList<PendingIntent>()
        HubListener.liveRefs(pkg, conv, key).forEach { r -> r.open?.let { cands.add(it) } }
        refs[key]?.open?.let { cands.add(it) }
        convRefs[conv]?.open?.let { cands.add(it) }
        for (pi in cands) if (send(ctx, pi)) return 2
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return 0
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val find = title.isNotBlank() && !ZaloDiary.isDiaryTitle(title) && ReplyAssist.enabled(ctx)
        if (find) ReplyAssist.requestOpen(pkg, title)
        return try { ctx.startActivity(i); if (find) 5 else 1 } catch (e: Exception) { ReplyAssist.cancelOpen(); 0 }
    }
}
