package com.vikey.hub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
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

    class Choice(val label: String, val icon: Int, val on: Boolean = false, val run: () -> Unit)

    /** Bảng chọn bo góc, nổi khối, có biểu tượng; dùng cho menu thư mục và menu nhấn giữ. */
    fun popup(a: Activity, ui: Ui, anchor: View, choices: List<Choice>, at: android.graphics.PointF? = null) {
        val d = a.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = ui.round(ui.cardBg, 24); setPadding(px(8), px(8), px(8), px(8)); elevation = px(10).toFloat() }
        val pop = PopupWindow(box, px(280), LinearLayout.LayoutParams.WRAP_CONTENT, true)
        for (c in choices) box.addView(TextView(a).apply {
            text = c.label; textSize = 17f; setTextColor(if (c.on) ui.blue else ui.tx)
            gravity = Gravity.CENTER_VERTICAL; setPadding(px(14), px(12), px(14), px(12))
            if (c.on) background = ui.round(ui.press, 12)
            val icon = a.getDrawable(c.icon)!!.mutate()
            icon.setTint(ui.blue); icon.setBounds(0, 0, px(24), px(24))
            setCompoundDrawablesRelative(icon, null, null, null); compoundDrawablePadding = px(14)
            setOnClickListener { pop.dismiss(); c.run() }
        })
        pop.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        pop.elevation = px(10).toFloat()
        pop.animationStyle = R.style.PopFade        // hiện / tắt mờ dần
        // Bung xuống nếu đủ chỗ, thiếu thì bung LÊN (thư nằm sát thanh Tab dưới cùng không bị che / cắt mất mục).
        val root = anchor.rootView
        val fr = android.graphics.Rect(); root.getWindowVisibleDisplayFrame(fr)
        val loc = IntArray(2); anchor.getLocationOnScreen(loc)
        box.measure(View.MeasureSpec.makeMeasureSpec(px(280), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = box.measuredHeight
        val gap = px(8)
        val bottomLimit = fr.bottom - px(84)                    // chừa thanh Tab nổi ở đáy
        val roomBelow = bottomLimit - (loc[1] + anchor.height)
        val roomAbove = loc[1] - fr.top
        val tall = anchor.height > (fr.bottom - fr.top) / 2     // anchor là cả danh sách (không phải một dòng)
        var y = when {
            tall -> loc[1] + gap
            h + gap <= roomBelow || roomBelow >= roomAbove -> loc[1] + anchor.height - gap          // xuống
            else -> loc[1] - h + gap                                                                  // lên
        }
        y = y.coerceIn(fr.top + gap, maxOf(fr.top + gap, fr.bottom - h - gap))
        val x = (loc[0] + px(24)).coerceIn(gap, maxOf(gap, fr.right - px(280) - gap))
        if (at != null) {   // mở ngay tại chỗ vừa chạm (địa chỉ email trong thư), thiếu chỗ thì bung lên
            val ax = (at.x.toInt() - px(140)).coerceIn(gap, maxOf(gap, fr.right - px(280) - gap))
            val ay = if (at.y + gap + h <= fr.bottom - gap) at.y.toInt() + gap else maxOf(fr.top + gap, at.y.toInt() - h - gap)
            pop.showAtLocation(root, Gravity.TOP or Gravity.START, ax, ay)
            return
        }
        pop.showAtLocation(root, Gravity.TOP or Gravity.START, x, y)
    }

    fun menu(a: Activity, ui: Ui, anchor: View, list: List<Int>, pick: (Int) -> Unit) =
        popup(a, ui, anchor, list.map { i -> Choice(names[i], icons[i], i == current) { pick(i) } })

    /** Hai dòng Trả lời / Chuyển tiếp cho một thư. */
    fun replyChoices(a: Activity, id: Long): List<Choice> {
        fun go(mode: String) = a.startActivity(Intent(a, MailComposeActivity::class.java).putExtra("id", id).putExtra("mode", mode))
        return listOf(Choice("Trả lời", R.drawable.ic_btn_reply) { go("reply") }, Choice("Chuyển tiếp", R.drawable.ic_btn_forward) { go("fwd") })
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
        val moves = listOf(0, 4, 5).filter { i -> i != current }.map { i ->
            Choice("Chuyển đến " + names[i], icons[i]) { bg(a, { client(a).use { c -> c.move(it.key.removePrefix("mail:"), keys[i]) } }, {}) { load(a, changed) } }
        }
        popup(a, ui, anchor, replyChoices(a, it.id) + moves)
    }
}
