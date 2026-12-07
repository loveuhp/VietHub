package com.vikey.hub

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Chọn ứng dụng nào được gom thông báo: liệt kê MỌI ứng dụng đã cài (không chỉ ứng dụng đã từng gửi thông báo). */
class AppsActivity : Activity() {
    private class Entry(val pkg: String, val label: String) { val key = Fmt.fold(label) }

    private lateinit var ui: Ui
    private val all = ArrayList<Entry>()
    private val shown = ArrayList<Entry>()
    private var query = ""
    private lateinit var adapter: BaseAdapter
    private lateinit var summary: TextView
    private lateinit var modeHolder: FrameLayout
    private lateinit var modeNote: TextView
    private lateinit var empty: TextView
    private val setup by lazy { intent.getBooleanExtra("setup", false) }

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private fun px(v: Int) = ui.px(v)

    private fun tv(text: String, sp: Float, color: Int, bold: Boolean) = TextView(this).apply {
        this.text = text; textSize = sp; setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
    }

    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ui = Ui(this)
        // thiết lập lần đầu: mặc định "chỉ ứng dụng chọn", chưa chọn gì thì chưa gom gì
        if (setup) AppFilter.setMode(this, true)
        window.statusBarColor = ui.bg
        window.navigationBarColor = ui.bg
        window.decorView.systemUiVisibility = if (ui.dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setContentView(build())
        loadApps()
    }

    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(ui.bg) }
        root.addView(tv(if (setup) "Chọn ứng dụng nhận thông báo" else "Chọn ứng dụng", if (setup) 26f else 30f, ui.tx, true).apply { setPadding(px(20), px(16), px(20), px(2)) })
        if (setup) root.addView(tv("VietHub chỉ gom thông báo của những ứng dụng bạn bật dưới đây. Bạn có thể đổi lại bất cứ lúc nào trong Cài đặt > Chọn ứng dụng gom thông báo.",
            13.5f, ui.gray, false).apply { setPadding(px(20), px(2), px(20), px(6)) })
        summary = tv("", 13f, ui.gray, false).apply { setPadding(px(20), 0, px(20), px(6)) }
        root.addView(summary)

        modeHolder = FrameLayout(this)
        root.addView(modeHolder, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(px(16), px(4), px(16), 0) })
        modeNote = tv("", 12f, ui.gray, false).apply { setPadding(px(20), px(4), px(20), px(4)) }
        root.addView(modeNote)
        drawMode()

        val search = EditText(this).apply {
            hint = "Tìm ứng dụng"; textSize = 15f; setTextColor(ui.tx); setHintTextColor(ui.gray)
            background = ui.round(ui.segBg, 10); setPadding(px(12), px(8), px(12), px(8)); setSingleLine(true)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty().trim(); filter() }
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            })
        }
        root.addView(search, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(px(16), px(6), px(16), px(2)) })

        val bulk = LinearLayout(this).apply { setPadding(px(10), 0, px(10), 0) }
        fun btn(t: String, on: Boolean) = tv(t, 15f, ui.blue, false).apply {
            setPadding(px(10), px(8), px(10), px(8))
            setOnClickListener {
                AppFilter.setMany(this@AppsActivity, shown.map { it.pkg }, on)
                adapter.notifyDataSetChanged(); updateSummary()
            }
        }
        bulk.addView(btn("Bật tất cả", true))
        bulk.addView(btn("Tắt tất cả", false))
        root.addView(bulk)

        adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int): Any = shown[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, cv: View?, parent: ViewGroup?): View {
                val h = (cv?.tag as? RowH) ?: RowH()
                val e = shown[i]
                h.icon.setImageDrawable(Icons.get(this@AppsActivity, e.pkg))
                h.name.text = e.label
                h.sub.text = e.pkg
                h.sw.setOnCheckedChangeListener(null)
                h.sw.isChecked = AppFilter.allows(this@AppsActivity, e.pkg)
                h.sw.setOnCheckedChangeListener { _, v ->
                    AppFilter.setAllowed(this@AppsActivity, e.pkg, v); updateSummary()
                }
                h.root.setOnClickListener { h.sw.toggle() }
                return h.root
            }
        }
        val list = ListView(this).apply {
            adapter = this@AppsActivity.adapter
            divider = android.graphics.drawable.ColorDrawable(ui.sep); dividerHeight = 1
            setBackgroundColor(ui.cardBg)
        }
        val box = FrameLayout(this)
        box.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
        empty = tv("Đang tải danh sách ứng dụng…", 15f, ui.gray, false).apply { gravity = Gravity.CENTER }
        box.addView(empty, FrameLayout.LayoutParams(MATCH, MATCH))
        list.emptyView = empty
        root.addView(box, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(0, px(6), 0, 0) })
        if (setup) root.addView(tv("Xong", 17f, 0xFFFFFFFF.toInt(), true).apply {
            gravity = Gravity.CENTER; background = ui.round(ui.blue, 12); setPadding(0, px(13), 0, px(13))
            setOnClickListener {
                if (all.none { AppFilter.allows(this@AppsActivity, it.pkg) }) {
                    Toast.makeText(this@AppsActivity, "Hãy bật ít nhất một ứng dụng", Toast.LENGTH_SHORT).show()
                } else {
                    getSharedPreferences("hub", MODE_PRIVATE).edit().putBoolean("setupDone", true).apply()
                    finish()
                }
            }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(px(16), px(8), px(16), px(12)) })
        return root
    }

    private inner class RowH {
        val icon = ImageView(this@AppsActivity)
        val name = tv("", 16f, ui.tx, false).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val sub = tv("", 11.5f, ui.gray, false).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val sw = Switch(this@AppsActivity)
        val root = LinearLayout(this@AppsActivity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(16), px(8), px(16), px(8))
            setBackgroundColor(ui.cardBg)
            tag = this@RowH
            addView(icon, LinearLayout.LayoutParams(px(38), px(38)).apply { rightMargin = px(12) })
            val col = LinearLayout(this@AppsActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(name); col.addView(sub)
            addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(sw)
        }
    }

    /** Thanh chọn chế độ: tất cả (trừ ứng dụng tắt) / chỉ ứng dụng đã chọn. */
    private fun drawMode() {
        val only = AppFilter.onlySelected(this)
        val box = LinearLayout(this).apply { background = ui.round(ui.segBg, 9); setPadding(px(2), px(2), px(2), px(2)) }
        listOf("Tất cả ứng dụng", "Chỉ ứng dụng chọn").forEachIndexed { i, t ->
            val sel = (i == 1) == only
            box.addView(tv(t, 13.5f, ui.tx, sel).apply {
                gravity = Gravity.CENTER; setPadding(0, px(7), 0, px(7))
                if (sel) background = ui.round(ui.segSel, 8)
                setOnClickListener {
                    AppFilter.setMode(this@AppsActivity, i == 1)
                    drawMode(); adapter.notifyDataSetChanged(); updateSummary()
                }
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        modeHolder.removeAllViews()
        modeHolder.addView(box, FrameLayout.LayoutParams(MATCH, WRAP))
        modeNote.text = if (only)
            "Chỉ các ứng dụng được bật bên dưới mới được gom. Ứng dụng mới cài sẽ không được gom cho đến khi bạn bật."
        else
            "Gom thông báo của mọi ứng dụng, trừ những ứng dụng bạn tắt bên dưới."
    }

    private fun updateSummary() {
        val n = all.count { AppFilter.allows(this, it.pkg) }
        summary.text = "$n / ${all.size} ứng dụng được gom thông báo"
    }

    private fun filter() {
        val q = Fmt.fold(query)
        shown.clear()
        for (e in all) if (q.isEmpty() || e.key.contains(q) || e.pkg.lowercase().contains(q)) shown.add(e)
        adapter.notifyDataSetChanged()
        empty.text = if (all.isEmpty()) "Đang tải danh sách ứng dụng…" else "Không tìm thấy ứng dụng nào"
    }

    @Suppress("DEPRECATION")
    private fun loadApps() {
        Thread {
            val pm = packageManager
            val seen = HashSet<String>()
            val out = ArrayList<Entry>()
            val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            try {
                for (ri in pm.queryIntentActivities(q, 0)) {
                    val pkg = ri.activityInfo.packageName
                    if (pkg == packageName || !seen.add(pkg)) continue
                    out.add(Entry(pkg, ri.loadLabel(pm).toString()))
                }
            } catch (e: Exception) { }
            // ứng dụng không có biểu tượng khởi chạy nhưng đã từng gửi thông báo (dịch vụ hệ thống...)
            for (n in NotifStore.snapshot(this)) {
                if (n.pkg != packageName && seen.add(n.pkg)) out.add(Entry(n.pkg, n.app.ifBlank { n.pkg }))
            }
            out.sortBy { it.key }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                all.clear(); all.addAll(out)
                filter(); updateSummary()
            }
        }.start()
    }
}
