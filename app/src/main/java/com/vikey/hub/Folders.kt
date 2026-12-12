package com.vikey.hub

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.time.Instant

/** Các thư mục Exchange. Thư của thư mục đang xem được đổi thành NotifStore.Item (id âm) để hiện y như Hộp thư đến. */
object Folders {
    val names = arrayOf("Hộp thư đến", "Nháp", "Đang gửi", "Đã gửi", "Lưu trữ", "Thùng rác")
    val keys = arrayOf("inbox", "drafts", "outbox", "sentitems", "archive", "deleteditems")
    private val icons = intArrayOf(R.drawable.ic_folder_inbox, R.drawable.ic_folder_drafts, R.drawable.ic_folder_outbox,
        R.drawable.ic_folder_sent, R.drawable.ic_folder_archive, R.drawable.ic_folder_trash)

    /** Thư mục đang chọn (0 = Hộp thư đến) và thư của nó. */
    var current = 0
    var items: List<NotifStore.Item> = emptyList()
    var loading = false

    fun find(id: Long) = items.firstOrNull { it.id == id }

    /** Bảng chọn bo góc, nổi khối, thả ngay dưới thẻ Mail. */
    fun menu(a: Activity, ui: Ui, anchor: View, choices: List<Int>, pick: (Int) -> Unit) {
        val d = a.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = ui.round(ui.cardBg, 24); setPadding(px(8), px(8), px(8), px(8)); elevation = px(10).toFloat() }
        val pop = PopupWindow(box, px(280), LinearLayout.LayoutParams.WRAP_CONTENT, true)
        for (i in choices) box.addView(TextView(a).apply {
            text = names[i]; textSize = 17f; setTextColor(if (i == current) ui.blue else ui.tx)
            gravity = Gravity.CENTER_VERTICAL; setPadding(px(14), px(12), px(14), px(12))
            if (i == current) background = ui.round(ui.press, 16)
            setCompoundDrawablesRelativeWithIntrinsicBounds(icons[i], 0, 0, 0); compoundDrawablePadding = px(14)
            setOnClickListener { pop.dismiss(); pick(i) }
        })
        pop.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        pop.elevation = px(10).toFloat()
        pop.showAsDropDown(anchor, px(24), -px(8))
    }

    /** Chạy việc mạng ở luồng nền; lỗi thì báo. */
    private fun <T> bg(a: Activity, work: () -> T, fail: () -> Unit, done: (T) -> Unit) {
        Thread {
            try { val r = work(); a.runOnUiThread { if (!a.isDestroyed) done(r) } }
            catch (e: Exception) { a.runOnUiThread { fail(); Toast.makeText(a, e.message ?: "Không kết nối được máy chủ", Toast.LENGTH_LONG).show() } }
        }.start()
    }

    private fun client(a: Activity) = EwsClient(Mail.ewsCfg(a.applicationContext) ?: throw IllegalStateException("Chưa thêm hộp thư."))

    private fun item(n: Int, key: String, who: String, subject: String, time: Long) = NotifStore.Item(
        -1000L - n, key, Mail.PKG, Mail.APP, who.ifBlank { "(Chưa có người nhận)" }, subject.ifBlank { "(Không có tiêu đề)" }, time, true, false
    ).apply { meta = "\n" + subject }

    fun load(a: Activity, changed: () -> Unit) {
        val at = current
        items = emptyList(); loading = at > 0; changed()
        if (at == 0) return
        bg(a, {
            if (keys[at] == "outbox") Mail.outbox(a).listFiles().orEmpty().mapIndexed { n, f ->
                val m = MailParse.parse(f.readText(Charsets.ISO_8859_1))
                item(n, "outbox:" + f.absolutePath, "Chưa gửi được", m.subject, f.lastModified())
            } else client(a).use { c ->
                c.rows(keys[at], 100).mapIndexed { n, r ->
                    item(n, "mail:" + r.id, r.who.removePrefix("Tới: "), r.subject, try { Instant.parse(r.date).toEpochMilli() } catch (e: Exception) { 0L })
                }
            }
        }, { if (at == current) { loading = false; changed() } }) { if (at == current) { items = it; loading = false; changed() } }
    }

    /** Thư trong "Đang gửi": gửi lại hoặc xoá. */
    fun outboxDialog(a: Activity, it: NotifStore.Item, changed: () -> Unit) {
        val f = File(it.key.removePrefix("outbox:"))
        AlertDialog.Builder(a).setTitle(it.text)
            .setPositiveButton("Gửi lại") { _, _ -> bg(a, { Mail.sendQueued(a, Mail.ewsCfg(a)!!, f.readBytes(), f) }, {}) { load(a, changed) } }
            .setNegativeButton("Xoá") { _, _ -> f.delete(); load(a, changed) }
            .setNeutralButton("Đóng", null).show()
    }

    fun move(a: Activity, ui: Ui, anchor: View, it: NotifStore.Item, changed: () -> Unit) {
        menu(a, ui, anchor, listOf(0, 4, 5).filter { i -> i != current }) { i ->
            bg(a, { client(a).use { c -> c.move(it.key.removePrefix("mail:"), keys[i]) } }, {}) { load(a, changed) }
        }
    }
}
