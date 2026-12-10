package com.vikey.hub

import android.accessibilityservice.AccessibilityService
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo

/** Tự mở bài đăng 1 ảnh / nhiều ảnh (khi máy rảnh), chụp màn hình, cắt lấy ảnh lớn nhất rồi gắn vào tin. */
object AutoPhoto {
    @Volatile var service: AccessibilityService? = null
    private class Job(val id: Long, val pkg: String, val key: String, val pi: PendingIntent, val at: Long)
    private val h = Handler(Looper.getMainLooper())
    private val queue = ArrayList<Job>()
    private var running = false
    @Volatile private var busyPkg = ""

    fun busy(pkg: String) = pkg == busyPkg

    private fun wanted(pkg: String, title: String, text: String): Boolean {
        val t = text.lowercase()
        if (t.contains("video")) return false
        if (pkg.startsWith("com.zing.zalo")) return ZaloDiary.personOf(title) != null
        return pkg == "com.facebook.katana" && Regex("(đăng|thêm|chia sẻ|posted|added|shared)").containsMatchIn(t) &&
            Regex("(ảnh|bài|photo|post)").containsMatchIn(t)
    }

    fun offer(ctx: Context, id: Long, pkg: String, key: String, title: String, text: String, pi: PendingIntent?) {
        if (Build.VERSION.SDK_INT < 30 || id <= 0 || pi == null || !wanted(pkg, title, text)) return
        if (!ctx.getSharedPreferences("hub", Context.MODE_PRIVATE).getBoolean("autoPhoto", true)) return
        h.post {
            if (queue.none { it.id == id }) queue.add(Job(id, pkg, key, pi, System.currentTimeMillis()))
            h.removeCallbacks(tick); h.postDelayed(tick, 8000)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            val s = service
            val now = System.currentTimeMillis()
            queue.removeAll { now - it.at > 30 * 60_000L }
            if (queue.isEmpty()) return
            if (Build.VERSION.SDK_INT >= 30 && s != null && !running && idle(s)) start(s, queue.removeAt(0))
            h.postDelayed(this, 20_000)
        }
    }

    private fun front(s: AccessibilityService) = s.rootInActiveWindow?.packageName?.toString().orEmpty()

    /** Máy đang sáng, đã mở khoá và đang ở màn hình chính hoặc VietHub. */
    private fun idle(s: AccessibilityService): Boolean {
        if (!s.getSystemService(PowerManager::class.java).isInteractive) return false
        if (s.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return false
        val home = s.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
        val f = front(s)
        return f == s.packageName || f == home
    }

    private fun start(s: AccessibilityService, j: Job) {
        val item = NotifStore.snapshot(s).firstOrNull { it.id == j.id } ?: return
        if (item.img.isNotEmpty()) return
        val fromHub = front(s) == s.packageName
        // mở app gốc có thể làm nó xoá thông báo: giữ các tin này ở trạng thái chưa đọc
        val p = s.getSharedPreferences("hub", Context.MODE_PRIVATE)
        val keep = NotifStore.snapshot(s).filter { it.pkg == j.pkg && !it.read }.map { it.key }
        p.edit().putStringSet("keepUnread", (keep + j.key).toSet()).apply()
        running = true; busyPkg = j.pkg
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val o = ActivityOptions.makeBasic()
                o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                j.pi.send(s, 0, null, null, null, null, o.toBundle())
            } else j.pi.send()
        } catch (e: Exception) { running = false; busyPkg = ""; return }
        h.postDelayed({ shoot(s, j, fromHub, 2) }, 6000)
    }

    private fun shoot(s: AccessibilityService, j: Job, fromHub: Boolean, tries: Int) {
        if (Build.VERSION.SDK_INT < 30) return
        val root = s.rootInActiveWindow
        if (root == null || root.packageName?.toString() != j.pkg) { finish(s, fromHub, false); return }
        val box = biggest(s, root)
        if (box == null) {
            if (tries > 1) h.postDelayed({ shoot(s, j, fromHub, tries - 1) }, 4000) else finish(s, fromHub, true)
            return
        }
        s.takeScreenshot(Display.DEFAULT_DISPLAY, s.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                try {
                    val full = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    r.hardwareBuffer.close()
                    if (full != null && box.intersect(0, 0, full.width, full.height)) {
                        val name = Images.saveBitmap(s, Bitmap.createBitmap(full, box.left, box.top, box.width(), box.height()))
                        NotifStore.setImageById(s, j.id, name)
                    }
                } catch (e: Exception) { }
                finish(s, fromHub, true)
            }
            override fun onFailure(code: Int) { finish(s, fromHub, true) }
        })
    }

    private fun biggest(s: AccessibilityService, root: AccessibilityNodeInfo): Rect? {
        val sw = s.resources.displayMetrics.widthPixels
        val sh = s.resources.displayMetrics.heightPixels
        var best: Rect? = null
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > 40) return
            val r = Rect(); n.getBoundsInScreen(r)
            val d = n.contentDescription?.toString().orEmpty().lowercase()
            val img = n.className?.contains("Image") == true || d.contains("ảnh") || d.contains("photo")
            if (img && n.isVisibleToUser && r.width() >= sw * 0.55 && r.height() >= sh * 0.2 && r.height() <= sh * 0.85) {
                val b = best
                if (b == null || r.width() * r.height() > b.width() * b.height()) best = r
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(root, 0)
        return best
    }

    private fun finish(s: AccessibilityService, fromHub: Boolean, leave: Boolean) {
        // leave = false: người dùng đã chuyển sang chỗ khác, không giành lại màn hình
        if (leave) {
            if (fromHub) s.startActivity(Intent(s, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            else s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        }
        h.postDelayed({ running = false; busyPkg = "" }, 3000)
    }
}
