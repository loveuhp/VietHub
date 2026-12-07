package com.vikey.hub

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Hộp thư hợp nhất: danh sách thông báo, lọc theo ứng dụng, tìm kiếm, trả lời nhanh. */
class MainActivity : Activity() {
    private lateinit var ui: Ui
    private var builtDark = false
    private lateinit var sub: TextView
    private lateinit var banner: LinearLayout
    private lateinit var chipRow: LinearLayout
    private lateinit var list: ListView
    private lateinit var empty: TextView

    /** all | unread | pinned | pkg:<tên gói> */
    private var filter = "all"
    private var query = ""
    private var shown: List<NotifStore.Item> = emptyList()

    /** Một dòng của danh sách: tiêu đề nhóm ứng dụng, thông báo, hoặc nút "Xem thêm". */
    private sealed class Row {
        class Head(val pkg: String, val app: String, val total: Int, val unread: Int, val collapsed: Boolean, val pinned: Boolean) : Row()
        class Item(val n: NotifStore.Item, val grouped: Boolean) : Row()
        class More(val pkg: String, val hidden: Int, val expanded: Boolean) : Row()
    }
    private var rows: List<Row> = emptyList()
    private val expanded = HashSet<String>()   // nhóm đã bấm "Xem thêm"
    private val PREVIEW = 3                    // số thông báo mới nhất hiện sẵn trong mỗi nhóm
    private val prefs by lazy { getSharedPreferences("hub", MODE_PRIVATE) }
    private val hdrBg: Int get() = if (ui.dark) 0xFF232325.toInt() else 0xFFF4F4F8.toInt()
    private val adapter = Adapter()
    private val onChange: () -> Unit = { refresh() }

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
        ui = Ui(this); builtDark = ui.dark
        window.statusBarColor = ui.bg
        window.navigationBarColor = ui.bg
        window.decorView.systemUiVisibility = if (ui.dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setContentView(build())
        NotifStore.listen(onChange)
        NotifStore.purge(this)
        // OTA: tự kiểm tra bản mới trên GitHub (nền, tối đa 6 giờ một lần)
        Updater.autoCheck(this) { i ->
            runOnUiThread {
                if (!isFinishing) toast("Có bản mới VietHub ${i.version}. Vào Cài đặt > Cập nhật để cài.")
            }
        }
    }

    override fun onDestroy() { NotifStore.unlisten(onChange); super.onDestroy() }

    override fun onResume() {
        super.onResume()
        if (Ui(this).dark != builtDark) { recreate(); return }
        if (Perm.enabled(this)) try {
            NotificationListenerService.requestRebind(ComponentName(this, HubListener::class.java))
        } catch (e: Exception) { }
        refresh()
    }

    private fun action(text: String, f: () -> Unit) = tv(text, 16f, ui.blue, false).apply {
        setPadding(px(10), px(8), px(10), px(8)); setOnClickListener { f() }
    }

    private fun build(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(ui.bg) }

        val head = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(px(20), px(12), px(10), px(4))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(tv("VietHub", 30f, ui.tx, true))
        sub = tv("", 13f, ui.gray, false); titles.addView(sub)
        head.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(action("Đọc hết") { markAllRead() })
        head.addView(action("⚙") { startActivity(Intent(this, SettingsActivity::class.java)) }.apply { textSize = 22f })
        root.addView(head)

        banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = ui.round(ui.orange, 12)
            setPadding(px(16), px(12), px(16), px(12)); visibility = View.GONE
            addView(tv("Chưa bật quyền đọc thông báo", 15f, Color.WHITE, true))
            addView(tv("Chạm để bật “VietHub” trong danh sách. Nếu Android chặn (cài ngoài CH Play): " +
                "Cài đặt > Ứng dụng > VietHub > ⋮ > Cho phép cài đặt bị hạn chế.", 12f, Color.WHITE, false))
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        root.addView(banner, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(px(16), px(8), px(16), px(4)) })

        val search = EditText(this).apply {
            hint = "Tìm thông báo"; textSize = 15f; setTextColor(ui.tx); setHintTextColor(ui.gray)
            background = ui.round(ui.segBg, 10); setPadding(px(12), px(8), px(12), px(8)); setSingleLine(true)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty().trim(); refresh() }
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            })
        }
        root.addView(search, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(px(16), px(8), px(16), px(4)) })

        chipRow = LinearLayout(this).apply { setPadding(px(16), px(6), px(16), px(8)) }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chipRow) })

        list = ListView(this).apply {
            divider = null; dividerHeight = 0
            selector = ColorDrawable(if (ui.dark) 0x22FFFFFF else 0x14000000)
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, pos, _ -> rows.getOrNull(pos)?.let { onRowClick(it) } }
            setOnItemLongClickListener { _, _, pos, _ -> rows.getOrNull(pos)?.let { onRowLong(it) }; true }
        }
        empty = tv("", 15f, ui.gray, false).apply { gravity = Gravity.CENTER; setPadding(px(32), 0, px(32), 0) }
        val frame = FrameLayout(this).apply { background = ui.round(ui.cardBg, 14); clipToOutline = true }
        frame.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(empty, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
        root.addView(frame, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(px(16), px(0), px(16), px(16)) })
        return root
    }

    private fun chip(label: String, key: String, count: Int = 0): TextView {
        val sel = filter == key
        return tv(if (count > 0) "$label  $count" else label, 13.5f, if (sel) Color.WHITE else ui.tx, false).apply {
            background = ui.round(if (sel) ui.blue else ui.segBg, 16)
            setPadding(px(14), px(7), px(14), px(7))
            setOnClickListener { filter = key; refresh() }
            layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = px(8) }
        }
    }

    private fun refresh() {
        val all = NotifStore.snapshot(this)
        val unread = all.count { !it.read }
        sub.text = if (unread > 0) "$unread chưa đọc" else "Đã đọc hết"

        val byApp = all.groupBy { it.pkg }
        if (filter.startsWith("pkg:") && !byApp.containsKey(filter.substring(4))) filter = "all"
        if (filter == "pinned" && all.none { it.pinned }) filter = "all"

        val q = Fmt.fold(query)
        shown = all.filter { n ->
            val okFilter = when {
                filter == "unread" -> !n.read
                filter == "pinned" -> n.pinned
                filter.startsWith("pkg:") -> n.pkg == filter.substring(4)
                else -> true
            }
            okFilter && (q.isEmpty() || Fmt.fold(n.title + " " + n.text + " " + n.app).contains(q))
        }.sortedByDescending { it.pinned }
        buildRows()

        chipRow.removeAllViews()
        chipRow.addView(chip("Tất cả", "all"))
        chipRow.addView(chip("Chưa đọc", "unread", unread))
        if (all.any { it.pinned }) chipRow.addView(chip("Ghim", "pinned"))
        for (e in byApp.entries.sortedByDescending { it.value.size }.take(12))
            chipRow.addView(chip(e.value[0].app, "pkg:" + e.key, e.value.count { !it.read }))

        val enabled = Perm.enabled(this)
        banner.visibility = if (enabled) View.GONE else View.VISIBLE
        empty.text = when {
            !enabled -> "Bật quyền đọc thông báo để bắt đầu gom."
            query.isNotEmpty() || filter != "all" -> "Không có thông báo phù hợp."
            else -> "Chưa có thông báo nào.\nThông báo mới sẽ hiện ở đây."
        }
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    private fun markAllRead() =
        NotifStore.readAll(this, if (filter.startsWith("pkg:")) filter.substring(4) else null)

    /** Xếp danh sách: mỗi ứng dụng một nhóm (tên app nổi bật), thông báo bên dưới, mới nhất ở trên cùng. */
    private fun buildRows() {
        if (!prefs.getBoolean("groupByApp", true)) { rows = shown.map { Row.Item(it, false) }; return }
        val collapsed = prefs.getStringSet("collapsed", null) ?: emptySet()
        val searching = query.isNotEmpty()
        val oneApp = filter.startsWith("pkg:")
        val pinnedApps = prefs.getStringSet("pinnedApps", null) ?: emptySet()
        val groups = shown.groupBy { it.pkg }.values
            .map { g -> g.sortedWith(compareByDescending<NotifStore.Item> { it.pinned }.thenByDescending { it.time }) }
            .sortedWith(compareByDescending<List<NotifStore.Item>> { it[0].pkg in pinnedApps }.thenByDescending { g -> g.maxOf { it.time } })
        val out = ArrayList<Row>()
        for (g in groups) {
            val pkg = g[0].pkg
            val isCol = !searching && pkg in collapsed
            out.add(Row.Head(pkg, g[0].app, g.size, g.count { !it.read }, isCol, pkg in pinnedApps))
            if (isCol) continue
            val all = searching || oneApp || pkg in expanded
            for (n in if (all) g else g.take(PREVIEW)) out.add(Row.Item(n, true))
            if (!searching && !oneApp && g.size > PREVIEW) out.add(Row.More(pkg, g.size - PREVIEW, pkg in expanded))
        }
        rows = out
    }

    private fun onRowClick(r: Row) {
        when (r) {
            is Row.Item -> showDetail(r.n)
            is Row.More -> { if (!expanded.remove(r.pkg)) expanded.add(r.pkg); refresh() }
            is Row.Head -> {
                val set = HashSet(prefs.getStringSet("collapsed", emptySet()) ?: emptySet())
                if (!set.remove(r.pkg)) set.add(r.pkg)
                prefs.edit().putStringSet("collapsed", set).apply()
                refresh()
            }
        }
    }

    private fun onRowLong(r: Row) {
        when (r) {
            is Row.Item -> showMenu(r.n)
            is Row.Head -> showGroupMenu(r)
            is Row.More -> {}
        }
    }

    /** Ghim / bỏ ghim cả ứng dụng: nhóm của ứng dụng luôn nằm trên cùng. */
    private fun toggleAppPin(pkg: String) {
        val set = HashSet(prefs.getStringSet("pinnedApps", emptySet()) ?: emptySet())
        val nowPinned = set.add(pkg)
        if (!nowPinned) set.remove(pkg)
        prefs.edit().putStringSet("pinnedApps", set).apply()
        toast(if (nowPinned) "Đã ghim ứng dụng lên đầu" else "Đã bỏ ghim ứng dụng")
        refresh()
        if (!prefs.getBoolean("groupByApp", true)) toast("Bật “Gom theo ứng dụng” trong Cài đặt để thấy nhóm được ghim")
    }

    /** Giữ lâu tên ứng dụng: thao tác cho cả nhóm. */
    private fun showGroupMenu(h: Row.Head) {
        val labels = arrayOf(
            if (h.pinned) "Bỏ ghim ứng dụng" else "Ghim ứng dụng lên đầu",
            "Đánh dấu đã đọc hết", "Xoá thông báo của “${h.app}” (giữ mục đã ghim)", "Ngừng gom “${h.app}”")
        val theme = if (ui.dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT
        AlertDialog.Builder(this, theme).setTitle(h.app).setItems(labels) { _, which ->
            when (which) {
                0 -> toggleAppPin(h.pkg)
                1 -> NotifStore.readAll(this, h.pkg)
                2 -> NotifStore.deleteApp(this, h.pkg)
                3 -> {
                    AppFilter.setAllowed(this, h.pkg, false)
                    toast("Đã ngừng gom ${h.app}. Bật lại trong Cài đặt > Chọn ứng dụng.")
                }
            }
        }.show()
    }

    /** Chạm vào một thông báo: đánh dấu đã đọc, hiện chi tiết + ô trả lời nhanh. */
    private fun showDetail(n: NotifStore.Item) {
        NotifStore.setRead(this, n.id, true)
        val dlg = Dialog(this)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = ui.round(ui.cardBg, 20)
            setPadding(px(20), px(18), px(20), px(12))
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(ImageView(this).apply { setImageDrawable(Icons.get(this@MainActivity, n.pkg)) }, LinearLayout.LayoutParams(px(32), px(32)))
        top.addView(tv(n.app, 13f, ui.gray, true).apply { setPadding(px(10), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        top.addView(tv(Fmt.time(n.time), 13f, ui.gray, false))
        card.addView(top)
        if (n.title.isNotBlank()) card.addView(tv(n.title, 18f, ui.tx, true).apply { setPadding(0, px(12), 0, 0) })
        // nội dung ĐẦY ĐỦ (cả cuộc trò chuyện nếu có), cuộn được khi dài
        val body = tv(n.full.ifBlank { n.text }, 15.5f, ui.tx, false).apply { setPadding(0, px(8), 0, px(4)); setTextIsSelectable(true) }
        val maxH = (resources.displayMetrics.heightPixels * 0.45f).toInt()
        val scroll = object : ScrollView(this) {
            override fun onMeasure(w: Int, h: Int) =
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST))
        }
        scroll.addView(body)
        card.addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP))
        if (Help.looksRedacted(n.title, n.text)) {
            card.addView(tv("🔒 Android đã ẩn nội dung nhạy cảm của thông báo này (thường là mã OTP). Chạm để biết vì sao và cách xem ›",
                13f, ui.blue, false).apply {
                setPadding(0, px(8), 0, px(4)); setOnClickListener { Help.showSensitive(this@MainActivity, ui.dark) }
            })
        }

        if (ReplyHub.canReply(n.key)) {
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(10), 0, px(6)) }
            val et = EditText(this).apply {
                hint = "Trả lời nhanh…"; textSize = 15f; setTextColor(ui.tx); setHintTextColor(ui.gray)
                background = ui.round(ui.segBg, 18); setPadding(px(14), px(9), px(14), px(9)); maxLines = 4
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            }
            val send = tv("Gửi", 15f, ui.blue, true).apply { setPadding(px(14), px(8), px(4), px(8)) }
            send.setOnClickListener {
                val t = et.text.toString().trim()
                if (t.isEmpty()) return@setOnClickListener
                if (ReplyHub.reply(this, n.key, t)) { toast("Đã gửi"); dlg.dismiss() }
                else toast("Không trả lời được, hãy mở ứng dụng")
            }
            row.addView(et, LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(send)
            card.addView(row)
        } else {
            card.addView(tv("Không trả lời nhanh được: ứng dụng này không hỗ trợ, hoặc thông báo gốc đã bị xoá / máy đã khởi động lại. " +
                "Chạm “Mở ứng dụng” để trả lời.", 12f, ui.gray, false).apply { setPadding(0, px(8), 0, px(4)) })
        }

        fun btn(t: String, c: Int, f: () -> Unit) = tv(t, 15f, c, true).apply {
            gravity = Gravity.CENTER; setPadding(0, px(12), 0, px(6)); setOnClickListener { f() }
        }
        val bar = LinearLayout(this)
        bar.addView(btn("Mở ứng dụng", ui.blue) {
            dlg.dismiss(); if (!ReplyHub.open(this, n.key, n.pkg)) toast("Không mở được ứng dụng")
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(btn(if (n.pinned) "Bỏ ghim" else "Ghim", ui.blue) {
            dlg.dismiss(); NotifStore.togglePin(this, n.id)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(btn("Xoá", ui.red) { dlg.dismiss(); NotifStore.delete(this, n.id) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        card.addView(bar)

        dlg.setContentView(FrameLayout(this).apply {
            setPadding(px(12), px(12), px(12), px(12))
            addView(card, FrameLayout.LayoutParams(MATCH, WRAP))
        })
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dlg.show()
    }

    /** Giữ lâu một thông báo: menu nhanh. */
    private fun showMenu(n: NotifStore.Item) {
        val labels = arrayOf(
            if (n.read) "Đánh dấu chưa đọc" else "Đánh dấu đã đọc",
            if (n.pinned) "Bỏ ghim" else "Ghim",
            "Xoá",
            if ((prefs.getStringSet("pinnedApps", null) ?: emptySet()).contains(n.pkg)) "Bỏ ghim ứng dụng “${n.app}”" else "Ghim ứng dụng “${n.app}”",
            "Ngừng gom “${n.app}”"
        )
        val theme = if (ui.dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT
        AlertDialog.Builder(this, theme).setItems(labels) { _, which ->
            when (which) {
                0 -> NotifStore.setRead(this, n.id, !n.read)
                1 -> NotifStore.togglePin(this, n.id)
                2 -> NotifStore.delete(this, n.id)
                3 -> toggleAppPin(n.pkg)
                4 -> {
                    AppFilter.setAllowed(this, n.pkg, false)
                    toast("Đã ngừng gom ${n.app}. Bật lại trong Cài đặt > Chọn ứng dụng.")
                }
            }
        }.show()
    }

    /** Dòng thông báo. grouped = nằm dưới tên ứng dụng (không lặp biểu tượng / tên app). */
    private inner class Holder(val grouped: Boolean) {
        val root = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val dot = View(this@MainActivity)
        val icon = ImageView(this@MainActivity)
        val name = tv("", 12.5f, ui.gray, true)
        val time = tv("", 12f, ui.gray, false)
        val title = tv("", 15f, ui.tx, true)
        val body = tv("", 14f, ui.gray, false)

        init {
            val row = LinearLayout(this@MainActivity).apply { setPadding(px(if (grouped) 16 else 10), px(10), px(14), px(10)) }
            dot.background = ui.circle(ui.blue)
            if (grouped) {
                val gutter = FrameLayout(this@MainActivity)
                gutter.addView(dot, FrameLayout.LayoutParams(px(8), px(8), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = px(7) })
                row.addView(gutter, LinearLayout.LayoutParams(px(48), WRAP))
            } else {
                row.addView(dot, LinearLayout.LayoutParams(px(8), px(8)).apply { topMargin = px(16); rightMargin = px(6) })
                row.addView(icon, LinearLayout.LayoutParams(px(40), px(40)).apply { rightMargin = px(12) })
            }
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            val l1 = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL }
            name.maxLines = 1; name.ellipsize = TextUtils.TruncateAt.END
            title.maxLines = 1; title.ellipsize = TextUtils.TruncateAt.END
            body.maxLines = 2; body.ellipsize = TextUtils.TruncateAt.END
            if (grouped) {
                l1.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f)); l1.addView(time)
                col.addView(l1); col.addView(body)
            } else {
                l1.addView(name, LinearLayout.LayoutParams(0, WRAP, 1f)); l1.addView(time)
                col.addView(l1); col.addView(title); col.addView(body)
            }
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            root.addView(row)
            root.addView(View(this@MainActivity).apply { setBackgroundColor(ui.sep) },
                LinearLayout.LayoutParams(MATCH, 1).apply { leftMargin = px(if (grouped) 64 else 70) })
            root.tag = this
        }
    }

    /** Tiêu đề nhóm: biểu tượng + TÊN ỨNG DỤNG nổi bật, số thông báo, huy hiệu chưa đọc. */
    private inner class HeadHolder {
        val root = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val line = View(this@MainActivity)
        val icon = ImageView(this@MainActivity)
        val name = tv("", 18f, ui.tx, true)
        val sub = tv("", 12.5f, ui.gray, false)
        val badge = tv("", 12f, Color.WHITE, true)
        val arrow = tv("", 16f, ui.gray, false)

        init {
            root.setBackgroundColor(hdrBg)
            line.setBackgroundColor(ui.sep)
            root.addView(line, LinearLayout.LayoutParams(MATCH, 1))
            val row = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(16), px(12), px(16), px(12)) }
            row.addView(icon, LinearLayout.LayoutParams(px(36), px(36)).apply { rightMargin = px(12) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            name.maxLines = 1; name.ellipsize = TextUtils.TruncateAt.END
            col.addView(name); col.addView(sub)
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            badge.background = ui.round(ui.blue, 10); badge.setPadding(px(8), px(2), px(8), px(2))
            row.addView(badge, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = px(10) })
            row.addView(arrow)
            root.addView(row)
            root.tag = this
        }
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int): Any = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 4
        override fun getItemViewType(i: Int) = when (val r = rows[i]) {
            is Row.Head -> 0
            is Row.Item -> if (r.grouped) 1 else 3
            is Row.More -> 2
        }

        override fun getView(i: Int, cv: View?, parent: ViewGroup?): View {
            return when (val r = rows[i]) {
                is Row.Head -> {
                    val h = (cv?.tag as? HeadHolder) ?: HeadHolder()
                    h.line.visibility = if (i == 0) View.GONE else View.VISIBLE
                    h.icon.setImageDrawable(Icons.get(this@MainActivity, r.pkg))
                    h.name.text = if (r.pinned) "📌 ${r.app}" else r.app
                    h.sub.text = "${r.total} thông báo"
                    h.badge.text = r.unread.toString()
                    h.badge.visibility = if (r.unread > 0) View.VISIBLE else View.GONE
                    h.arrow.text = if (r.collapsed) "▸" else "▾"
                    h.root
                }
                is Row.More -> {
                    val t = (cv as? TextView) ?: tv("", 14f, ui.blue, true).apply { setPadding(px(64), px(10), px(16), px(12)) }
                    t.text = if (r.expanded) "Thu gọn" else "Xem thêm ${r.hidden} thông báo"
                    t as View
                }
                is Row.Item -> {
                    val n = r.n
                    val h = (cv?.tag as? Holder) ?: Holder(r.grouped)
                    h.dot.visibility = if (n.read) View.INVISIBLE else View.VISIBLE
                    h.icon.setImageDrawable(Icons.get(this@MainActivity, n.pkg))
                    h.name.text = if (n.pinned) "📌 ${n.app}" else n.app
                    h.time.text = (if (ReplyHub.canReply(n.key)) "↩  " else "") + Fmt.time(n.time)
                    h.title.text = if (r.grouped && n.pinned) "📌 ${n.title}" else n.title
                    h.title.visibility = if (n.title.isBlank()) View.GONE else View.VISIBLE
                    h.title.setTypeface(null, if (n.read) Typeface.NORMAL else Typeface.BOLD)
                    h.body.text = n.text
                    h.body.visibility = if (n.text.isBlank()) View.GONE else View.VISIBLE
                    h.root as View
                }
            }
        }
    }
}
