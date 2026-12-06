package com.vikey.hub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Cài đặt dạng iOS: nhóm bo góc, hàng phân cách, công tắc, thanh chọn. */
class SettingsActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var content: LinearLayout
    private val prefs by lazy { getSharedPreferences("hub", MODE_PRIVATE) }
    private val reqSave = 11
    private val reqOpen = 12

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun px(v: Int) = ui.px(v)
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun tv(text: String, sp: Float, color: Int, bold: Boolean) = TextView(this).apply {
        this.text = text; textSize = sp; setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
    }

    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ui = Ui(this)
        window.statusBarColor = ui.bg
        window.navigationBarColor = ui.bg
        window.decorView.systemUiVisibility = if (ui.dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, px(32)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(ui.bg); addView(content) })
    }

    override fun onResume() { super.onResume(); render() }

    // ---- khối dựng giao diện ----

    private fun header(t: String) = tv(t.uppercase(), 12.5f, ui.gray, false).apply { setPadding(px(32), px(22), px(16), px(6)) }

    private fun addCard(vararg rows: View) {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = ui.round(ui.cardBg, 12) }
        rows.forEachIndexed { i, r ->
            if (i > 0) c.addView(View(this).apply { setBackgroundColor(ui.sep) },
                LinearLayout.LayoutParams(MATCH, 1).apply { leftMargin = px(16) })
            c.addView(r)
        }
        content.addView(c, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(px(16), 0, px(16), 0) })
    }

    private fun row(title: String, sub: String? = null, right: View? = null, titleColor: Int = ui.tx, click: (() -> Unit)? = null): View {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(16), px(12), px(16), px(12)) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv(title, 16f, titleColor, false))
        if (sub != null) col.addView(tv(sub, 12.5f, ui.gray, false))
        r.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (right != null) r.addView(right)
        if (click != null) r.setOnClickListener { click() }
        return r
    }

    private fun sw(title: String, sub: String?, key: String, def: Boolean): View {
        val s = Switch(this).apply {
            isChecked = prefs.getBoolean(key, def)
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(key, v).apply() }
        }
        return row(title, sub, s) { s.toggle() }
    }

    private fun seg(opts: List<String>, cur: Int, pick: (Int) -> Unit): View {
        val box = LinearLayout(this).apply { background = ui.round(ui.segBg, 9); setPadding(px(2), px(2), px(2), px(2)) }
        opts.forEachIndexed { i, t ->
            box.addView(tv(t, 13.5f, ui.tx, i == cur).apply {
                gravity = Gravity.CENTER; setPadding(0, px(7), 0, px(7))
                if (i == cur) background = ui.round(ui.segSel, 8)
                setOnClickListener { pick(i) }
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        val w = LinearLayout(this).apply { setPadding(px(16), px(10), px(16), px(10)) }
        w.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
        return w
    }

    // ---- nội dung ----

    private fun render() {
        content.removeAllViews()
        content.addView(tv("Cài đặt", 30f, ui.tx, true).apply { setPadding(px(20), px(16), px(20), px(4)) })

        val on = Perm.enabled(this)
        content.addView(header("Quyền truy cập"))
        addCard(row("Đọc thông báo", if (on) "VietHub đang gom thông báo của máy" else "Chạm để bật “VietHub” trong danh sách",
            tv(if (on) "Đã bật" else "Chưa bật", 15f, if (on) ui.green else ui.orange, true)) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })

        content.addView(header("Ứng dụng được gom"))
        val blocked = HashSet(prefs.getStringSet("blocked", emptySet()) ?: emptySet())
        val apps = NotifStore.snapshot(this).groupBy { it.pkg }.entries.sortedBy { it.value[0].app.lowercase() }
        if (apps.isEmpty() && blocked.isEmpty()) {
            addCard(row("Chưa có ứng dụng nào", "Ứng dụng sẽ hiện ở đây sau khi gửi thông báo đầu tiên"))
        } else {
            val rows = ArrayList<View>()
            for (e in apps) {
                val pkg = e.key
                val s = Switch(this).apply {
                    isChecked = pkg !in blocked
                    setOnCheckedChangeListener { _, v ->
                        if (v) blocked.remove(pkg) else blocked.add(pkg)
                        prefs.edit().putStringSet("blocked", HashSet(blocked)).apply()
                    }
                }
                rows.add(row(e.value[0].app, "${e.value.size} thông báo", s) { s.toggle() })
            }
            addCard(*rows.toTypedArray())
        }

        content.addView(header("Giao diện"))
        addCard(seg(listOf("Tự động", "Sáng", "Tối"), prefs.getInt("appTheme", 0)) { i ->
            prefs.edit().putInt("appTheme", i).apply(); recreate()
        })

        content.addView(header("Thời gian lưu giữ"))
        val days = listOf(7, 30, 90, 0)
        addCard(
            seg(listOf("7 ngày", "30 ngày", "90 ngày", "Mãi mãi"), days.indexOf(prefs.getInt("keepDays", 30)).coerceAtLeast(0)) { i ->
                prefs.edit().putInt("keepDays", days[i]).apply(); NotifStore.purge(this); render()
            },
            row("Thông báo đã ghim không bao giờ bị xoá tự động")
        )

        content.addView(header("Tuỳ chọn"))
        addCard(sw("Gạt thông báo gốc = đã đọc", "Khi bạn gạt thông báo khỏi thanh trạng thái, bản trong VietHub cũng thành đã đọc.", "swipeRead", true))

        content.addView(header("Dữ liệu"))
        addCard(
            row("Sao lưu ra file zip") {
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/zip")
                    .putExtra(Intent.EXTRA_TITLE, "viethub-" + SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) + ".zip"), reqSave)
            },
            row("Khôi phục từ file zip", "Thay thế toàn bộ thông báo và cài đặt hiện tại") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), reqOpen)
            },
            row("Xoá toàn bộ thông báo", titleColor = ui.red) {
                val theme = if (ui.dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT
                AlertDialog.Builder(this, theme).setMessage("Xoá tất cả thông báo đã gom, kể cả mục đã ghim?")
                    .setPositiveButton("Xoá") { _, _ -> NotifStore.clear(this); toast("Đã xoá") }
                    .setNegativeButton("Huỷ", null).show()
            }
        )

        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }
        content.addView(tv("VietHub by HuyArs $ver", 12f, ui.gray, false).apply { gravity = Gravity.CENTER; setPadding(0, px(24), 0, 0) },
            LinearLayout.LayoutParams(MATCH, WRAP))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data ?: return
        if (res != RESULT_OK || (req != reqSave && req != reqOpen)) return
        Thread {
            val msg = try {
                if (req == reqSave) { Backup.write(this, uri); "Đã sao lưu" } else { Backup.read(this, uri); "Đã khôi phục" }
            } catch (e: Exception) { "Lỗi: " + (e.message ?: e.javaClass.simpleName) }
            runOnUiThread { toast(msg); if (req == reqOpen) recreate() }
        }.start()
    }
}
