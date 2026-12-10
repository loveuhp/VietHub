package com.vikey.hub

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * Trả lời trực tiếp cho ứng dụng KHÔNG có nút trả lời trên thông báo (Facebook...).
 * Chỉ làm việc khi VietHub vừa gọi request(): sau khi ứng dụng đích đã mở đúng cuộc trò chuyện, dịch vụ tìm ô nhắn tin,
 * điền tin của bạn rồi bấm nút gửi. Hết 15 giây hoặc sau khi gửi xong thì ngừng, không đọc màn hình vào lúc nào khác.
 * Nếu không tìm thấy nút gửi thì để nguyên tin đã điền cho bạn tự bấm.
 */
class ReplyAssist : AccessibilityService() {
    private class Job(
        val pkg: String, val text: String, val key: String, val app: String, val title: String,
        val until: Long, var filled: Boolean = false
    )

    /** Việc "tìm và mở đúng cuộc trò chuyện" khi thông báo gốc đã mất liên kết: chỉ chạy vài giây sau khi mở ứng dụng. */
    private class OpenJob(val pkg: String, val title: String, val until: Long)

    companion object {
        @Volatile private var job: Job? = null
        @Volatile private var openJob: OpenJob? = null

        /** Sau khi mở ứng dụng gốc: tìm dòng có đúng tên cuộc trò chuyện rồi bấm vào (tối đa 12 giây). */
        fun requestOpen(pkg: String, title: String) {
            openJob = OpenJob(pkg, title.trim(), System.currentTimeMillis() + 12_000L)
        }

        fun cancelOpen() { openJob = null }

        /** Dịch vụ Trợ năng của VietHub đã được người dùng bật chưa. */
        fun enabled(ctx: Context): Boolean =
            Settings.Secure.getString(ctx.contentResolver, "enabled_accessibility_services")
                ?.contains(ctx.packageName + "/") == true

        fun request(pkg: String, text: String, key: String, app: String, title: String) {
            job = Job(pkg, text, key, app, title, System.currentTimeMillis() + 15_000L)
        }

        fun cancel() { job = null }

        private val send = setOf(
            "gui", "send", "dang", "post", "binh luan", "comment", "reply", "tra loi", "phan hoi",
            "gui tin nhan", "send message", "dang binh luan", "post comment", "gui binh luan"
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private val attempt = Runnable { step() }
    private val openAttempt = Runnable { stepOpen() }

    override fun onServiceConnected() { super.onServiceConnected(); AutoPhoto.service = this }

    private fun stepOpen() {
        val o = openJob ?: return
        if (System.currentTimeMillis() > o.until) { openJob = null; return }
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != o.pkg) return
        val want = Fmt.fold(o.title).trim()
        if (want.isEmpty()) { openJob = null; return }
        var hit: AccessibilityNodeInfo? = null
        fun walk(x: AccessibilityNodeInfo, depth: Int) {
            if (depth > 40 || hit != null) return
            val label = Fmt.fold((x.text?.toString() ?: x.contentDescription?.toString()).orEmpty()).trim()
            // khớp nguyên tên (không khớp một phần) để không bấm nhầm cuộc trò chuyện khác
            if (x.isVisibleToUser && !x.isEditable && label == want) {
                var t: AccessibilityNodeInfo? = x
                var up = 0
                while (t != null && !t.isClickable && up < 5) { t = t.parent; up++ }
                if (t != null && t.isClickable) { hit = t; return }
            }
            for (i in 0 until x.childCount) { val c = x.getChild(i) ?: continue; walk(c, depth + 1) }
        }
        walk(root, 0)
        val t = hit
        if (t != null && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            openJob = null
        } else {
            handler.removeCallbacks(openAttempt)
            handler.postDelayed(openAttempt, 700)   // danh sách còn đang tải: thử lại tới hết hạn
        }
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        AutoPhoto.service = this
        val o = openJob
        if (o != null && e != null && e.packageName?.toString() == o.pkg) {
            if (System.currentTimeMillis() > o.until) openJob = null
            else { handler.removeCallbacks(openAttempt); handler.postDelayed(openAttempt, 500) }
        }
        val j = job ?: return
        if (e == null || e.packageName?.toString() != j.pkg) return
        if (System.currentTimeMillis() > j.until) { finish(j, false); return }
        handler.removeCallbacks(attempt)
        handler.postDelayed(attempt, 350)
    }

    override fun onInterrupt() { job = null; openJob = null }

    private fun toast(s: String) = Toast.makeText(applicationContext, s, Toast.LENGTH_LONG).show()

    private fun finish(j: Job, sent: Boolean) {
        if (job !== j) return
        job = null
        if (sent) {
            NotifStore.addOutgoing(applicationContext, j.key, j.pkg, j.app, j.title, j.text, System.currentTimeMillis())
            toast("Đã gửi tin trả lời")
        } else if (j.filled) {
            toast("Đã điền tin trả lời, hãy bấm nút gửi của ${j.app}")
        } else {
            toast("Không tìm thấy ô nhắn tin. Tin đã được chép, hãy dán rồi gửi")
        }
    }

    private fun step() {
        val j = job ?: return
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != j.pkg) return
        if (System.currentTimeMillis() > j.until) { finish(j, false); return }
        if (!j.filled) {
            val edit = findEditable(root) ?: return
            val args = Bundle()
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, j.text)
            if (edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                j.filled = true
                handler.removeCallbacks(attempt)
                handler.postDelayed(attempt, 500)
            }
            return
        }
        val btn = findSend(root)
        if (btn != null && btn.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            finish(j, true)
        } else {
            // chưa thấy nút gửi (ứng dụng còn dựng giao diện): thử lại, hết hạn thì để bạn tự bấm
            handler.removeCallbacks(attempt)
            handler.postDelayed(attempt, 600)
        }
    }

    private fun findEditable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var firstEdit: AccessibilityNodeInfo? = null
        fun walk(x: AccessibilityNodeInfo, depth: Int) {
            if (depth > 40 || firstEdit?.isFocused == true) return
            if (x.isVisibleToUser && x.isEditable && x.className?.toString()?.contains("EditText") == true) {
                if (firstEdit == null || x.isFocused) firstEdit = x
            }
            for (i in 0 until x.childCount) { val c = x.getChild(i) ?: continue; walk(c, depth + 1) }
        }
        walk(n, 0)
        return firstEdit
    }

    private fun findSend(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null
        fun walk(x: AccessibilityNodeInfo, depth: Int) {
            if (depth > 40 || found != null) return
            val label = Fmt.fold((x.contentDescription?.toString() ?: x.text?.toString()).orEmpty()).trim()
            if (x.isVisibleToUser && label in send && !x.isEditable) {
                var t: AccessibilityNodeInfo? = x
                var up = 0
                while (t != null && !t.isClickable && up < 3) { t = t.parent; up++ }
                if (t != null && t.isClickable) { found = t; return }
            }
            for (i in 0 until x.childCount) { val c = x.getChild(i) ?: continue; walk(c, depth + 1) }
        }
        walk(n, 0)
        return found
    }
}
