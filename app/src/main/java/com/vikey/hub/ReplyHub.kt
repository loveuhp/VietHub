package com.vikey.hub

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle

/**
 * Giữ trong RAM các PendingIntent của thông báo gốc (mở app, trả lời nhanh).
 * PendingIntent không lưu ra file được, nên sau khi khởi động lại máy thì chỉ còn "Mở ứng dụng".
 */
object ReplyHub {
    class Ref(val open: PendingIntent?, val reply: Notification.Action?)

    private val refs: MutableMap<String, Ref> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Ref>() {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Ref>?): Boolean = size > 300
        }
    )

    fun put(key: String, ref: Ref) { refs.remove(key); refs[key] = ref }

    fun canReply(key: String) = refs[key]?.reply != null

    /** Tìm nút "Trả lời" có ô nhập tự do trên thông báo. */
    fun findReply(n: Notification): Notification.Action? {
        val acts = n.actions ?: return null
        fun free(a: Notification.Action) = a.remoteInputs?.any { it.allowFreeFormInput } == true
        if (Build.VERSION.SDK_INT >= 28) {
            acts.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY && free(it) }?.let { return it }
        }
        return acts.firstOrNull { free(it) }
    }

    fun reply(ctx: Context, key: String, text: String): Boolean {
        val act = refs[key]?.reply ?: return false
        val inputs = act.remoteInputs ?: return false
        val intent = Intent()
        val bundle = Bundle()
        for (ri in inputs) bundle.putCharSequence(ri.resultKey, text)
        RemoteInput.addResultsToIntent(inputs, intent, bundle)
        return try { act.actionIntent.send(ctx, 0, intent); true } catch (e: PendingIntent.CanceledException) { false }
    }

    /** Mở đúng cuộc trò chuyện (nếu còn PendingIntent), không thì mở ứng dụng. */
    fun open(ctx: Context, key: String, pkg: String): Boolean {
        val pi = refs[key]?.open
        if (pi != null) {
            try { pi.send(); return true } catch (e: PendingIntent.CanceledException) { }
        }
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { ctx.startActivity(i); true } catch (e: Exception) { false }
    }
}
