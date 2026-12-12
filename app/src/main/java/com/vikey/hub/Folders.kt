package com.vikey.hub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.*
import java.io.File

object Folders {
    val names = arrayOf("Hộp thư đến", "Nháp", "Đang gửi", "Đã gửi", "Lưu trữ", "Thùng rác")
    val keys = arrayOf("inbox", "drafts", "outbox", "sentitems", "archive", "deleteditems")
}

/** Một thư mục Exchange ngoài màn hình chính. Chạm thư để đọc, nhấn giữ để chuyển thư mục. */
class FolderActivity : Activity() {
    private class Entry(val id: String, val top: String, val sub: String)
    private var index = 3
    private lateinit var head: TextView
    private lateinit var list: ListView
    private var entries = listOf<Entry>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        index = intent.getIntExtra("i", 3)
        head = TextView(this).apply {
            textSize = 22f; setPadding(40, 40, 40, 30)
            setOnClickListener {
                AlertDialog.Builder(this@FolderActivity).setTitle("Thư mục").setItems(Folders.names) { _, i -> if (i == 0) finish() else { index = i; load() } }.show()
            }
        }
        list = ListView(this)
        list.setOnItemClickListener { _, _, p, _ -> open(entries[p]) }
        list.setOnItemLongClickListener { _, _, p, _ -> menu(entries[p]); true }
        setContentView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; addView(head); addView(list) })
        load()
    }

    /** Chạy việc mạng ở luồng nền rồi trả kết quả về giao diện; lỗi thì báo. */
    private fun <T> bg(work: () -> T, done: (T) -> Unit) {
        Thread {
            try { val r = work(); runOnUiThread { if (!isDestroyed) done(r) } }
            catch (e: Exception) { runOnUiThread { Toast.makeText(this, e.message ?: "Không kết nối được máy chủ", Toast.LENGTH_LONG).show() } }
        }.start()
    }

    private fun client() = EwsClient(Mail.ewsCfg(applicationContext) ?: throw IllegalStateException("Chưa thêm hộp thư."))

    private fun load() {
        val at = index
        head.text = "Mail - " + Folders.names[at] + "  ▾"
        fill(emptyList())
        bg({
            if (Folders.keys[at] == "outbox") Mail.outbox(this).listFiles().orEmpty().map { f ->
                val m = MailParse.parse(f.readText(Charsets.ISO_8859_1))
                Entry(f.absolutePath, m.subject.ifBlank { "(Không có tiêu đề)" }, "Chưa gửi được. Chạm để gửi lại hoặc xoá.")
            } else client().use { c -> c.rows(Folders.keys[at], 100).map { Entry(it.id, it.subject.ifBlank { "(Không có tiêu đề)" }, it.who + "  ·  " + it.date.take(10)) } }
        }) { if (at == index) { fill(it); head.text = "Mail - " + Folders.names[at] + " (" + it.size + ")  ▾" } }
    }

    private fun fill(l: List<Entry>) {
        entries = l
        list.adapter = object : ArrayAdapter<Entry>(this, android.R.layout.simple_list_item_2, android.R.id.text1, l) {
            override fun getView(p: Int, cv: View?, parent: ViewGroup): View {
                val v = super.getView(p, cv, parent)
                v.findViewById<TextView>(android.R.id.text1).text = l[p].top
                v.findViewById<TextView>(android.R.id.text2).text = l[p].sub
                return v
            }
        }
    }

    private fun open(e: Entry) {
        if (Folders.keys[index] == "outbox") {
            AlertDialog.Builder(this).setTitle(e.top)
                .setPositiveButton("Gửi lại") { _, _ -> bg({ val f = File(e.id); Mail.sendQueued(this, Mail.ewsCfg(this)!!, f.readBytes(), f) }) { load() } }
                .setNegativeButton("Xoá") { _, _ -> File(e.id).delete(); load() }
                .setNeutralButton("Đóng", null).show()
            return
        }
        bg({ Mail.loadFull(this, e.id) }) { (mail, err) ->
            if (mail == null) { Toast.makeText(this, err ?: "Không tải được thư", Toast.LENGTH_LONG).show(); return@bg }
            val web = WebView(this)
            web.settings.blockNetworkLoads = true
            web.loadDataWithBaseURL(null, mail.html.ifBlank { "<pre style=\"white-space:pre-wrap\">" + android.text.TextUtils.htmlEncode(mail.text) + "</pre>" }, "text/html", "utf-8", null)
            val files = mail.files.filter { !it.inline }
            val d = AlertDialog.Builder(this).setTitle(e.top).setView(web).setPositiveButton("Đóng", null)
            if (files.isNotEmpty()) d.setNeutralButton("Tệp đính kèm (" + files.size + ")") { _, _ ->
                AlertDialog.Builder(this).setItems(files.map { it.name }.toTypedArray()) { _, i ->
                    try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(MailFiles.uri(this, files[i].file), files[i].type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                    catch (x: Exception) { Toast.makeText(this, "Không có ứng dụng mở được tệp này", Toast.LENGTH_SHORT).show() }
                }.show()
            }
            d.show()
        }
    }

    private fun menu(e: Entry) {
        if (Folders.keys[index] == "outbox") return
        val targets = listOf(0, 4, 5).filter { it != index }
        AlertDialog.Builder(this).setTitle("Chuyển đến").setItems(targets.map { Folders.names[it] }.toTypedArray()) { _, i ->
            bg({ client().use { it.move(e.id, Folders.keys[targets[i]]) } }) { load() }
        }.show()
    }
}
