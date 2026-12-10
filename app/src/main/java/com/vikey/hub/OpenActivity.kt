package com.vikey.hub

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Cửa trong suốt cho thông báo gom (Badge): chạm một dòng trên thanh thông báo thì mở thẳng cuộc trò chuyện
 * (hoặc ứng dụng) gốc, không hiện giao diện VietHub. Không tìm được thì mới mở VietHub.
 */
class OpenActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        try { handle(intent) } catch (e: Exception) { fallback() }
        finish()
    }

    override fun onNewIntent(i: Intent?) {
        super.onNewIntent(i)
        setIntent(i)
        try { if (i != null) handle(i) } catch (e: Exception) { fallback() }
        finish()
    }

    private fun handle(i: Intent) {
        val conv = i.getStringExtra("conv").orEmpty()
        val pkg = i.getStringExtra("pkg").orEmpty()
        val items = NotifStore.snapshot(this).filter { it.conv == conv }.sortedByDescending { it.time }
        if (items.isEmpty()) {
            // thông báo đã bị xoá khỏi VietHub: vẫn mở ứng dụng gốc nếu có
            val l = if (pkg.isNotEmpty()) packageManager.getLaunchIntentForPackage(pkg) else null
            if (l != null) startActivity(l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) else fallback()
            Badge.update(this)
            return
        }
        val latest = items[0]
        val ids = items.filter { !it.read && !it.out }.map { it.id }
        if (latest.pkg == Mail.PKG) {
            val m = items.filter { !it.out && it.key.startsWith("mail:") }.maxWithOrNull(compareBy<NotifStore.Item>({ !it.read }, { it.time }))
            if (m != null) startActivity(Intent(this, MailViewActivity::class.java).putExtra("id", m.id)) else fallback()
            return
        }
        val key = (items.firstOrNull { !it.out } ?: latest).key
        val r = ReplyHub.open(this, key, conv, latest.pkg, latest.title)
        if (r == 0) { fallback(); return }
        // đã chuyển sang ứng dụng gốc: coi như đã đọc (đồng bộ với tab Tất cả / số trên biểu tượng)
        NotifStore.markRead(this, ids)
        Badge.update(this)
    }

    private fun fallback() {
        try { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } catch (e: Exception) { }
    }
}
