package com.vikey.hub

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.graphics.Rect
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cài đặt dạng iOS: phần giới thiệu (logo, tên, phiên bản, tác giả) thu nhỏ và cố định ở trên cùng,
 * dưới là thanh 4 tab (Quyền / Giao diện / Tin nhắn / Hệ thống), nội dung từng tab trượt ngang theo ngón tay.
 */
class SettingsActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var content: LinearLayout          // nội dung của tab đang dựng
    private val prefs by lazy { getSharedPreferences("hub", MODE_PRIVATE) }
    private val reqSave = 11
    private val reqOpen = 12
    private val reqAbout = 13

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private val tabNames = listOf("Quyền", "Giao diện", "Tin nhắn", "Hệ thống")
    private val pageContent = ArrayList<LinearLayout>()
    private val pageViews = ArrayList<View>()
    private val tabLabels = ArrayList<TextView>()
    private val tabIcons = ArrayList<ImageView>()
    private lateinit var tabBox: FrameLayout
    private lateinit var pagesBox: FrameLayout
    private lateinit var tabBar: LinearLayout
    private lateinit var indicator: View
    private var pos = 0f                                 // vị trí trang (số thực: 1.4 = đang trượt giữa tab 1 và 2)
    private var anim: ValueAnimator? = null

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

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(ui.bg) }
        root.addView(buildAbout(), LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(ui.edge, px(12), ui.edge, 0) })

        pagesBox = FrameLayout(this)
        for (i in tabNames.indices) {
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, px(110)) }
            val sv = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(c) }
            pagesBox.addView(sv, FrameLayout.LayoutParams(MATCH, MATCH))
            pageContent.add(c); pageViews.add(sv)
        }
        root.addView(pagesBox, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val outer = FrameLayout(this).apply { setBackgroundColor(ui.bg) }
        outer.addView(root, FrameLayout.LayoutParams(MATCH, MATCH))
        outer.addView(buildTabs(), FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(ui.barSide, 0, ui.barSide, px(12)) })
        setContentView(ui.centered(outer, 640))

        pos = (b?.getInt("tab", 0) ?: 0).coerceIn(0, tabNames.size - 1).toFloat()
        pagesBox.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyPos(pos) }
        tabBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyPos(pos) }
        applyPos(pos)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", Math.round(pos))
    }

    override fun onResume() { super.onResume(); render() }

    // ---- khung cố định: giới thiệu + thanh tab ----

    /** Thẻ giới thiệu thu nhỏ, cố định: logo, tên, phiên bản, tác giả. */
    private fun buildAbout(): View {
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }
        val card = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(px(12), px(10), px(16), px(10))
            background = ui.round(ui.cardBg, Ui.CARD_R); elevation = px(4).toFloat()
        }
        card.addView(ImageView(this).apply {
            setImageDrawable(packageManager.getApplicationIcon(packageName))
            background = ui.round(ui.segBg, 12); clipToOutline = true
        }, LinearLayout.LayoutParams(px(44), px(44)).apply { rightMargin = px(12) })
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv("VietHub", 19f, ui.tx, true))
        col.addView(tv("Phiên bản ${ver.orEmpty()}  ·  Tác giả HuyArs", 12f, ui.gray, false).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        card.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        card.addView(tv("Cài đặt", 13f, ui.gray, true))
        return card
    }

    /** Thanh 4 tab nổi ở đáy (cùng phong cách màn chính): biểu tượng + chữ, ô xanh trượt nảy theo trang. */
    private fun buildTabs(): View {
        val box = FrameLayout(this).apply {
            setPadding(px(6), px(6), px(6), px(6)); background = ui.tabBarBg(); elevation = px(10).toFloat()
        }
        tabBox = box
        indicator = View(this).apply { background = ui.round((((if (ui.dark) 0x33 else 0x1F) shl 24) or (ui.blue and 0xFFFFFF)), 24) }
        tabBar = LinearLayout(this)
        box.addView(indicator, FrameLayout.LayoutParams(px(10), px(10)))
        box.addView(tabBar, FrameLayout.LayoutParams(MATCH, WRAP))
        tabLabels.clear(); tabIcons.clear()
        tabNames.forEachIndexed { i, n ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(px(4), px(9), px(4), px(7))
                setOnClickListener { animateTo(i.toFloat()) }
            }
            val ic = ImageView(this).apply { setImageDrawable(SetIcon(i, px(26))) }
            cell.clipChildren = false; cell.clipToPadding = false; tabBar.clipChildren = false
            val t = tv(n, 11.5f, ui.tabGray, false).apply { gravity = Gravity.CENTER; maxLines = 1 }
            cell.addView(ic, LinearLayout.LayoutParams(px(26), px(28)))
            cell.addView(t, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = px(2) })
            tabLabels.add(t); tabIcons.add(ic)
            tabBar.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        return box
    }

    /** Một nguồn duy nhất cho vị trí các trang, viên xanh và màu chữ: luôn khớp nhau khi vuốt hay chạm. */
    private fun applyPos(p: Float, ip: Float = p, stretch: Float = 0f) {
        pos = p
        val w = pagesBox.width.toFloat()
        for (i in pageViews.indices) {
            val v = pageViews[i]
            val vis = if (Math.abs(i - p) < 1f) View.VISIBLE else View.INVISIBLE
            if (v.visibility != vis) v.visibility = vis
            v.translationX = (i - p) * w
        }
        val cw = tabBar.width / tabNames.size.toFloat()
        if (cw > 0f) {
            val lp = indicator.layoutParams as FrameLayout.LayoutParams
            if (lp.width != cw.toInt() || lp.height != tabBar.height) {
                lp.width = cw.toInt(); lp.height = tabBar.height   // FrameLayout đã tự trừ phần đệm nên không cần lề
                indicator.layoutParams = lp
            }
            indicator.translationX = ip.coerceIn(-0.4f, tabNames.size - 0.6f) * cw
            indicator.scaleX = 1f + 0.22f * stretch; indicator.scaleY = 1f - 0.08f * stretch
        }
        val ev = ArgbEvaluator()
        for (i in tabLabels.indices) {
            val t = (1f - Math.abs(i - p)).coerceIn(0f, 1f)
            val col = ev.evaluate(t, ui.tabGray, ui.tabBlue) as Int
            tabLabels[i].setTextColor(col); tabIcons[i].setColorFilter(col)
            // hoạt cảnh icon chạy khi nền xanh vừa tới (giống thanh Tab ngoài); rời đi thì về hình tĩnh
            val dist = Math.abs(i - ip)
            if (dist < 0.15f) updateIcon(i, true) else if (dist >= 0.5f) updateIcon(i, false)
            if (!(tabIcons[i].drawable as SetIcon).selected) { tabIcons[i].scaleX = 1f + 0.12f * t; tabIcons[i].scaleY = 1f + 0.12f * t }
            tabLabels[i].setTypeface(null, if (t > 0.5f) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    /** Chỉ chuyển động khi trạng thái chọn vừa đổi: icon nảy to rồi co về, kèm hoạt cảnh riêng của từng icon. */
    private fun updateIcon(i: Int, sel: Boolean) {
        val ic = tabIcons[i]
        val d = ic.drawable as SetIcon
        val first = !d.inited
        if (!d.select(sel)) return
        val end = if (sel) 1.12f else 1f
        ic.animate().cancel()
        if (sel && !first) ic.animate().scaleX(1.38f).scaleY(1.38f).setStartDelay(0).setDuration(130).withEndAction {
            ic.animate().scaleX(end).scaleY(end).setStartDelay(420).setDuration(200).withEndAction(null).start()
        }.start()
        else { ic.scaleX = end; ic.scaleY = end }
    }

    private val pageEase = DecelerateInterpolator(1.4f)
    private fun springEase() = OvershootInterpolator(2.2f)

    private fun animateTo(target: Float) {
        anim?.cancel()
        val from = pos
        if (from == target) return
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (260 + 300 * Math.abs(target - from)).toLong().coerceAtMost(720)
            addUpdateListener {
                val v = it.animatedValue as Float
                // trang trượt êm; ô xanh vọt quá đích một chút rồi nảy về, giữa đường giãn dài ra
                applyPos(from + (target - from) * pageEase.getInterpolation(v),
                    from + (target - from) * springEase().getInterpolation(v),
                    Math.sin(Math.PI * v).toFloat())
            }
            start()
        }
    }

    // ---- vuốt ngang: nội dung đi theo ngón tay, thả ra thì trượt hết sang tab kế hoặc bật về ----

    private var x0 = 0f; private var y0 = 0f
    private var armed = false; private var drag = false
    private var startPos = 0f
    private var vt: VelocityTracker? = null
    private val slop by lazy { ViewConfiguration.get(this).scaledTouchSlop }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!::pagesBox.isInitialized) return super.dispatchTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = ev.rawX; y0 = ev.rawY; drag = false
                val r = Rect()
                armed = pagesBox.getGlobalVisibleRect(r) && r.contains(ev.rawX.toInt(), ev.rawY.toInt())
                vt?.recycle(); vt = if (armed) VelocityTracker.obtain() else null
                vt?.addMovement(ev)
            }
            MotionEvent.ACTION_MOVE -> if (armed) {
                vt?.addMovement(ev)
                val dx = ev.rawX - x0; val dy = ev.rawY - y0
                if (!drag && Math.abs(dx) > slop * 2 && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                    drag = true; anim?.cancel(); startPos = pos
                    val c = MotionEvent.obtain(ev); c.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(c); c.recycle()
                }
                if (drag) {
                    val raw = startPos - dx / pagesBox.width.coerceAtLeast(1)
                    val max = (tabNames.size - 1).toFloat()
                    // ở rìa thì kéo giãn nhẹ (0.25) rồi bật về
                    applyPos(if (raw < 0f) raw * 0.25f else if (raw > max) max + (raw - max) * 0.25f else raw)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (drag) {
                    vt?.addMovement(ev); vt?.computeCurrentVelocity(1000)
                    val vx = vt?.xVelocity ?: 0f
                    val base = Math.round(startPos)
                    val t = if (ev.actionMasked != MotionEvent.ACTION_CANCEL && Math.abs(vx) > px(700)) base + (if (vx < 0) 1 else -1)
                            else Math.round(pos)
                    animateTo(t.coerceIn(0, tabNames.size - 1).toFloat())
                    drag = false; armed = false; vt?.recycle(); vt = null
                    return true
                }
                armed = false; vt?.recycle(); vt = null
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    // ---- khối dựng giao diện ----

    private fun header(t: String) = tv(t.uppercase(), 12.5f, ui.gray, false).apply { setPadding(px(32), px(18), px(16), px(6)) }

    private fun addCard(vararg rows: View) {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = ui.round(ui.cardBg, Ui.CARD_R) }
        rows.forEachIndexed { i, r ->
            if (i > 0) c.addView(View(this).apply { setBackgroundColor(ui.sep) },
                LinearLayout.LayoutParams(MATCH, 1).apply { leftMargin = px(18); rightMargin = px(18) })
            c.addView(r)
        }
        content.addView(c, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(ui.edge, 0, ui.edge, 0) })
    }

    private fun row(title: String, sub: String? = null, right: View? = null, titleColor: Int = ui.tx, click: (() -> Unit)? = null): View {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(18), px(13), px(18), px(13)) }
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
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(key, v).apply(); if (key == "badge") Badge.update(this@SettingsActivity) }
        }
        return row(title, sub, s) { s.toggle() }
    }

    /** Hàng chỉ để KIỂM TRA trạng thái kích hoạt: nhãn "Đã bật" (xanh) / "Chưa bật" (cam) / khác (xám); chạm để mở nơi chỉnh. */
    private fun statusRow(title: String, sub: String, state: Boolean?, click: () -> Unit): View {
        val (label, color) = when (state) {
            true -> "Đã bật" to ui.green
            false -> "Chưa bật" to ui.orange
            null -> "Không rõ" to ui.gray
        }
        return row(title, sub, tv(label, 15f, color, true), click = click)
    }

    private fun seg(opts: List<String>, cur: Int, pick: (Int) -> Unit): View {
        val box = LinearLayout(this).apply { background = ui.round(ui.segBg, 12); setPadding(px(3), px(3), px(3), px(3)) }
        opts.forEachIndexed { i, t ->
            box.addView(tv(t, 13.5f, ui.tx, i == cur).apply {
                gravity = Gravity.CENTER; setPadding(0, px(8), 0, px(8))
                if (i == cur) background = ui.round(ui.segSel, 12)
                setOnClickListener { pick(i) }
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        val w = LinearLayout(this).apply { setPadding(px(16), px(12), px(16), px(12)) }
        w.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
        return w
    }

    // ---- nội dung 4 tab ----

    private fun render() {
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }
        for (i in tabNames.indices) {
            content = pageContent[i]; content.removeAllViews()
            when (i) {
                0 -> tabPerm()
                1 -> tabLook()
                2 -> tabMsg()
                else -> tabSystem(ver.orEmpty())
            }
        }
    }

    /** Một điều kiện trong phần Sức khỏe ứng dụng: tên, mô tả, đạt hay chưa, và việc làm khi chạm. */
    private class Check(val title: String, val okSub: String, val badSub: String, val ok: Boolean, val fix: () -> Unit)

    private fun go(intent: Intent, fail: String) {
        try { startActivity(intent) } catch (e: Exception) { toast(fail) }
    }

    private fun healthChecks(): List<Check> {
        val perm = Perm.enabled(this)
        val connected = HubListener.instance != null
        val nm = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
        return listOf(
            Check("Quyền đọc thông báo", "VietHub được phép đọc thông báo của máy.",
                "Chưa bật: chạm, rồi bật “VietHub” trong danh sách.", perm) {
                go(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "Không mở được cài đặt")
            },
            Check("Dịch vụ lắng nghe đang chạy", "Đang kết nối: thông báo mới sẽ vào VietHub ngay.",
                if (perm) "Đã có quyền nhưng dịch vụ chưa kết nối. Chạm để nối lại; nếu vẫn không được, tắt rồi bật lại quyền đọc thông báo."
                else "Cần bật quyền đọc thông báo trước.", connected && perm) {
                if (perm) {
                    try {
                        android.service.notification.NotificationListenerService.requestRebind(ComponentName(this, HubListener::class.java))
                        toast("Đang nối lại…")
                    } catch (e: Exception) { toast("Không nối lại được") }
                    pagesBox.postDelayed({ if (!isDestroyed) render() }, 1200)
                } else go(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "Không mở được cài đặt")
            },
            Check("Cho phép đăng thông báo", "Số tin chưa đọc trên biểu tượng và thông báo của VietHub hoạt động.",
                "Đang bị chặn: chạm để bật thông báo cho VietHub.", nm.areNotificationsEnabled()) {
                go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName), "Không mở được cài đặt")
            },
            Check("Giữ VietHub chạy nền", "Không bị tối ưu pin nên hệ thống không tắt ngầm.",
                "Chưa bật: chạm, chọn “Tất cả ứng dụng” > VietHub > “Không tối ưu hoá”.", Help.batteryUnrestricted(this)) {
                go(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), "Máy không có màn cài đặt này")
            },
            Check("Cài bản cập nhật", "Được phép cài đè khi có bản mới.",
                "Chưa cho phép: chạm, bật “Cho phép từ nguồn này” để cập nhật tự động.", packageManager.canRequestPackageInstalls()) {
                go(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:$packageName")), "Không mở được cài đặt")
            }
        )
    }

    private fun tabPerm() {
        val checks = healthChecks()
        val bad = checks.count { !it.ok }
        content.addView(header("Sức khỏe ứng dụng"))
        val summary = row(
            if (bad == 0) "Mọi thứ đều ổn" else "Cần xử lý $bad mục",
            if (bad == 0) "VietHub đủ điều kiện để nhận thông báo ổn định. Chạm để kiểm tra lại."
            else "Chạm vào từng mục bên dưới để sửa. Chạm vào đây để kiểm tra lại.",
            tv("${checks.size - bad}/${checks.size}", 17f, if (bad == 0) ui.green else ui.orange, true),
            titleColor = if (bad == 0) ui.green else ui.orange
        ) { render(); toast("Đã kiểm tra lại") }
        val rows = ArrayList<View>()
        rows.add(summary)
        checks.forEach { c ->
            rows.add(row(c.title, if (c.ok) c.okSub else c.badSub,
                tv(if (c.ok) "✓ Ổn" else "Cần sửa", 15f, if (c.ok) ui.green else ui.orange, true)) { c.fix() })
        }
        addCard(*rows.toTypedArray())

        content.addView(header("Trợ năng (tuỳ chọn)"))
        addCard(row("Trả lời tự động (Trợ năng)",
            if (ReplyAssist.enabled(this)) "Facebook và các ứng dụng không có nút trả lời: VietHub mở cuộc trò chuyện, điền và gửi giúp bạn"
            else "Chạm để bật “VietHub – Trả lời tự động”. Chỉ cần nếu muốn trả lời Facebook ngay trong VietHub; chỉ chạy khi bạn bấm Gửi.",
            tv(if (ReplyAssist.enabled(this)) "Đã bật" else "Chưa bật", 15f, if (ReplyAssist.enabled(this)) ui.green else ui.gray, true)) {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Exception) { toast("Không mở được cài đặt Trợ năng") }
        })

        content.addView(header("Ứng dụng được gom"))
        addCard(*AppFilter.GROUPS.map { (g, apps) -> row(g, apps, null) }.toTypedArray(),
            sensitiveRow())

        val muted = AppFilter.muted(this).toList()
        if (muted.isNotEmpty()) {
            content.addView(header("Ứng dụng đã loại trừ"))
            addCard(*muted.map { pkg ->
                val label = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }
                row(label, "Không gom thông báo. Chạm để nhận lại.", tv("Nhận lại", 15f, ui.blue, true)) {
                    AppFilter.setMuted(this, pkg, false); Badge.update(this); render()
                }
            }.toTypedArray())
        }
    }

    private fun tabLook() {
        content.addView(header("Giao diện"))
        addCard(seg(listOf("Tự động", "Sáng", "Tối"), prefs.getInt("appTheme", 0)) { i ->
            prefs.edit().putInt("appTheme", i).apply(); recreate()
        })

        content.addView(header("Hiển thị"))
        addCard(
            sw("Hiện số tin chưa đọc trên biểu tượng", "Đăng một thông báo yên lặng để biểu tượng VietHub có số. Một số launcher chỉ hiện chấm.", "badge", true),
            sw("Hiện ảnh đại diện", "Hiện avatar của người gửi / nhóm cạnh mỗi cuộc trò chuyện (Zalo, Messenger, Facebook), lấy từ thông báo gốc. Thông báo không kèm avatar thì hiện hình người chung.", "avatar", true),
            sw("Gom theo ứng dụng", "Mỗi ứng dụng một nhóm: tên ứng dụng nổi bật, thông báo mới nhất ở trên cùng.", "groupByApp", true),
            sw("Nút nhanh dưới tin nhắn", "Tự nhận số điện thoại, link, email, mã OTP và địa chỉ trong tin đến, hiện thành nút để gọi, mở, chép hoặc mở bản đồ.", "extract", true)
        )

        content.addView(header("Thời gian lưu giữ"))
        val days = listOf(7, 30, 90, 0)
        addCard(
            seg(listOf("7 ngày", "30 ngày", "90 ngày", "Mãi mãi"), days.indexOf(prefs.getInt("keepDays", 30)).coerceAtLeast(0)) { i ->
                prefs.edit().putInt("keepDays", days[i]).apply(); NotifStore.purge(this); render()
            },
            row("Thông báo đã ghim không bao giờ bị xoá tự động")
        )
    }

    private fun tabMsg() {
        content.addView(header("Hộp thư"))
        val mailOn = Mail.configured(this)
        val ews = Mail.isEws(this)
        val every = if (Mail.minutes(this) <= 0) "khi mở app" else "mỗi ${Mail.minutes(this)} phút"
        val popOn = mailOn && !ews
        val exOn = mailOn && ews
        val popRow = row(if (popOn) Mail.user(this) else "Thêm hộp thư POP3",
            if (popOn) "Máy chủ ${Mail.host(this)} · kiểm tra $every. Chạm để sửa hoặc gỡ."
            else "Nhận thư qua POP3, gửi qua SMTP. VietHub chỉ đọc, không xoá thư trên máy chủ." + (if (exOn) " Sẽ thay hộp thư Exchange hiện tại." else ""),
            tv(if (popOn) "Đã thêm" else "Chưa có", 15f, if (popOn) ui.green else ui.gray, true)) { showMailSetup() }
        val exRow = row(if (exOn) Mail.user(this) else "Thêm hộp thư Exchange",
            if (exOn) "Exchange ${Mail.host(this)} · kiểm tra $every. Chạm để sửa hoặc gỡ."
            else "Exchange riêng của công ty (kiểu Edison Mail): đọc và gửi thư qua EWS." + (if (popOn) " Sẽ thay hộp thư POP3 hiện tại." else ""),
            tv(if (exOn) "Đã thêm" else "Chưa có", 15f, if (exOn) ui.green else ui.gray, true)) { showExchangeSetup() }
        val optRow = row("Cài đặt thư và đồng bộ",
            "Kiểm tra thư mới, đồng bộ, dạng thư, bố cục, push mail. Dùng chung cho POP3 và Exchange." + (if (mailOn) "" else " Thêm hộp thư trước."),
            tv("›", 22f, ui.gray, false)) { if (mailOn) showMailOptions() else toast("Thêm hộp thư POP3 hoặc Exchange trước.") }
        val syncRow = row("Danh bạ và lịch Exchange",
            "Gợi ý địa chỉ email khi gõ Tới / Cc từ danh bạ Exchange và danh bạ chung của công ty. Tuỳ chọn thêm: ghi vào danh bạ điện thoại, đồng bộ lịch." + (if (exOn) "" else " Cần thêm hộp thư Exchange trước."),
            tv(if (exOn && (ExchangeSync.contactsOn(this) || ExchangeSync.calendarOn(this))) "Đang bật" else "›", if (exOn && (ExchangeSync.contactsOn(this) || ExchangeSync.calendarOn(this))) 15f else 22f,
                if (exOn && (ExchangeSync.contactsOn(this) || ExchangeSync.calendarOn(this))) ui.green else ui.gray, exOn && (ExchangeSync.contactsOn(this) || ExchangeSync.calendarOn(this)))) {
            if (exOn) showExchangeSync() else toast("Thêm hộp thư Exchange trước.")
        }
        val sigRow = row("Chữ ký", "Chữ ký HTML hoặc Plain, chèn được ảnh. Dùng cho thư mới, trả lời và chuyển tiếp.", tv("›", 22f, ui.gray, false)) {
            startActivity(android.content.Intent(this, MailComposeActivity::class.java).putExtra("mode", "sign"))
        }
        val idxRow = row("Tìm theo nội dung tệp đính kèm",
            "Gõ tên khách hay mã xe ở ô tìm Mail: kết quả chia hai mục, Thư và Tệp đính kèm (Excel, PowerPoint, Word, PDF, văn bản). Chỉ tìm trong thư đã tải đầy đủ về máy. Chạm để lập lại chỉ mục.",
            tv("Đã bật", 15f, ui.green, true)) {
            AttachIndex.clear(this)
            AttachIndex.backfill(this)
            toast("Đang lập lại chỉ mục ở nền. Thư mới mở xem sẽ tự được thêm vào.")
        }
        addCard(popRow, exRow, optRow, syncRow, sigRow, idxRow)
        content.addView(header("Tóm tắt bằng AI (tuỳ chọn)"))
        addCard(row("Tóm tắt thư và chuỗi chat",
            "Mặc định TẮT. Khi bật và bấm Tóm tắt, nội dung thư hoặc đoạn chat đó được gửi tới dịch vụ AI (Anthropic) bằng khoá API của bạn; khác với phần còn lại của VietHub là lưu trên máy.",
            tv(if (AiSummary.enabled(this)) "Đang bật" else "Tắt", 15f, if (AiSummary.enabled(this)) ui.orange else ui.gray, true)) { showAiSetup() })
        content.addView(header("Tin nhắn"))
        addCard(
            sw("Đọc trong VietHub = gỡ thông báo gốc", "Mở đọc hoặc đánh dấu đã đọc trong VietHub thì thông báo của ứng dụng đó trên thanh trạng thái cũng mất.", "clearOrig", true),
            sw("Gạt thông báo gốc = đã đọc", "Khi bạn gạt thông báo khỏi thanh trạng thái, bản trong VietHub cũng thành đã đọc.", "swipeRead", true),
            sw("Đồng bộ đã đọc theo thời gian thực", "Tin đã đọc ở laptop, ứng dụng chính chủ hay đồng hồ (thông báo gốc tự biến mất) cũng thành đã đọc trong VietHub, với mọi ứng dụng.", "syncRead", true),
            sw("Giữ tin bị thu hồi", "Khi người gửi thu hồi một tin (Zalo, Messenger...), VietHub vẫn giữ nội dung đã nhận và ghi chú “đã thu hồi”. Tắt thì tin đó bị xoá khỏi VietHub.", "recallKeep", true),
            sw("Tự lấy ảnh bài đăng Zalo / Facebook", "Bài không kèm ảnh: khi máy đang mở khoá, ở màn hình chính hoặc VietHub, app tự mở bài, chụp ảnh rồi quay lại. Cần bật Trợ năng, Android 11 trở lên.", "autoPhoto", true),
            sw("Gửi tự động qua Trợ năng", "Khi ứng dụng không có nút trả lời (Facebook...), bấm Gửi trong VietHub sẽ điền và gửi giúp. Cần bật Trợ năng ở tab Quyền.", "autoSend", true)
        )
    }

    private fun tabSystem(ver: String) {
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
            row("Tách nhật ký Zalo cũ theo tên", "Chia lại tin nhật ký Zalo đã lưu theo 4 nhóm mới (cảm xúc, bình luận, nhắc đến / gắn thẻ, đăng bài theo tên). Tự sao lưu trước; đã đọc giữ nguyên") {
                val theme = if (ui.dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT
                AlertDialog.Builder(this, theme).setMessage("Chia lại các thông báo nhật ký Zalo đã lưu thành 4 nhóm: “Zalo - Bày tỏ cảm xúc”, “Zalo - Bình Luận bài viết”, “Zalo - Nhắc đến/Gắn thẻ” và “Tên - Đã đăng nhật ký” (bài đăng mới)? Tin không phân loại được giữ nguyên. Tự sao lưu items.json.bak trước. Ghim của các cuộc “Tên - Đã đăng nhật ký” cũ có thể mất ở phần tin chuyển sang nhóm chung.")
                    .setPositiveButton("Tách") { _, _ ->
                        val n = NotifStore.splitZaloDiary(this)
                        toast(if (n > 0) "Đã tách $n tin" else "Không có tin nào cần tách")
                    }
                    .setNegativeButton("Huỷ", null).show()
            },
            row("Xoá toàn bộ thông báo", titleColor = ui.red) {
                val theme = if (ui.dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT
                AlertDialog.Builder(this, theme).setMessage("Xoá tất cả thông báo đã gom, kể cả mục đã ghim?")
                    .setPositiveButton("Xoá") { _, _ -> NotifStore.clear(this); toast("Đã xoá") }
                    .setNegativeButton("Huỷ", null).show()
            }
        )

        content.addView(header("Chẩn đoán Facebook / Zalo"))
        addCard(
            sw("Ghi chẩn đoán thông báo", "Ghi lại cấu trúc thông báo Facebook / Zalo (có nội dung gì, có ảnh không) để biết vì sao thiếu. Chỉ ghi khi bật.", "diag", false),
            row("Chép chẩn đoán vào bộ nhớ tạm", "Có cả nội dung tin nhắn: hãy xoá phần riêng tư trước khi gửi cho ai") {
                val d = Diag.read(this)
                if (d.isBlank()) toast("Chưa có dữ liệu. Bật công tắc trên, chờ vài thông báo Facebook / Zalo rồi thử lại")
                else {
                    val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("VietHub", d.takeLast(30_000)))
                    toast("Đã chép ${d.takeLast(30_000).length} ký tự")
                }
            },
            row("Xoá dữ liệu chẩn đoán", titleColor = ui.red) { Diag.clear(this); toast("Đã xoá") }
        )

        content.addView(header("Thông tin"))
        addCard(
            row("Về ứng dụng & Thiết bị", "Phiên bản, thiết bị, dung lượng dữ liệu, bản quyền", tv("›", 20f, ui.gray, false)) {
                startActivityForResult(Intent(this, AboutActivity::class.java), reqAbout)
            }
        )

        content.addView(header("Cập nhật"))
        addCard(
            row("Phiên bản đang cài", null, tv(ver, 14f, ui.gray, false)),
            row("Kiểm tra cập nhật", "Kiểm tra và cài ngay trên nút Cập nhật ở màn hình chính") { prefs.edit().putBoolean("doUpdateCheck", true).apply(); finish() },
            sw("Tự kiểm tra khi mở ứng dụng", "Tối đa 6 giờ một lần.", "autoUpdate", true),
            row("Có gì mới", "Lịch sử thay đổi của bản đang cài") { showChangelog() }
        )
    }

    /** Đã bật = VietHub thấy được nội dung nhạy cảm; Chưa bật = Android 15+ đang ẩn (xem giải thích khi chạm). */
    private fun sensitiveRow(): View {
        val v = Help.sensitiveVisible(this)
        val sub = when (v) {
            true -> if (android.os.Build.VERSION.SDK_INT < 35) "Đã bật: máy chạy Android dưới 15 nên không có cơ chế ẩn nội dung nhạy cảm."
                else "Đã bật: VietHub đang được xem nội dung nhạy cảm (OTP). Chạm để xem giải thích."
            false -> "Chưa bật: Android 15+ đang ẩn mã OTP khỏi VietHub. Chạm để xem vì sao và cách bật."
            null -> "Không xác định được trạng thái trên máy này. Chạm để xem giải thích."
        }
        return statusRow("Vì sao có thông báo “nội dung nhạy cảm bị ẩn”?", sub, v) { Help.showSensitive(this, ui.dark) }
    }

    // ---- cập nhật OTA ----

    private var updStatus: String? = null
    private var updBusy = false

    /** Hộp thoại hộp thư: nhận thư (POP3), gửi thư (SMTP), push mail; có nút thử nhận và thử gửi. */
    private fun showMailSetup() {
        val had = Mail.configured(this) && !Mail.isEws(this)
        val hadOut = Mail.smtpHost(this).isNotEmpty()
        val pad = px(20)
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, px(8), pad, px(8)) }
        class F(val box: LinearLayout, val edit: android.widget.EditText)
        fun section(t: String) = form.addView(tv(t.uppercase(), 12.5f, ui.blue, true).apply { setPadding(0, px(18), 0, px(2)) })
        fun field(label: String, value: String, hint: String = "", type: Int = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI): F {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            box.addView(tv(label, 12.5f, ui.gray, false).apply { setPadding(0, px(10), 0, px(3)) })
            val e = android.widget.EditText(this).apply {
                setText(value); this.hint = hint; textSize = 15f; setTextColor(ui.tx); setHintTextColor(ui.gray)
                background = ui.round(ui.segBg, 12); setPadding(px(12), px(9), px(12), px(9)); inputType = type; setSingleLine()
            }
            box.addView(e, LinearLayout.LayoutParams(MATCH, WRAP))
            form.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
            return F(box, e)
        }
        fun segment(opts: List<String>, start: Int, pick: (Int) -> Unit): LinearLayout {
            val box = LinearLayout(this).apply { background = ui.round(ui.segBg, 12); setPadding(px(3), px(3), px(3), px(3)) }
            val cells = ArrayList<TextView>()
            fun paint(cur: Int) { cells.forEachIndexed { i, t -> t.background = if (i == cur) ui.round(ui.segSel, 12) else null; t.setTypeface(null, if (i == cur) Typeface.BOLD else Typeface.NORMAL) } }
            opts.forEachIndexed { i, t ->
                val c = tv(t, 13f, ui.tx, false).apply { gravity = Gravity.CENTER; setPadding(0, px(8), 0, px(8)); setOnClickListener { pick(i); paint(i) } }
                cells.add(c); box.addView(c, LinearLayout.LayoutParams(0, WRAP, 1f))
            }
            paint(start)
            return box
        }
        fun label(t: String) = form.addView(tv(t, 12.5f, ui.gray, false).apply { setPadding(0, px(10), 0, px(3)) })
        fun note(t: String) = form.addView(tv(t, 12f, ui.gray, false).apply { setPadding(0, px(8), 0, px(2)) })
        fun toggle(t: String, on: Boolean) = android.widget.Switch(this).apply { text = t; isChecked = on; setTextColor(ui.tx); textSize = 15f; setPadding(0, px(10), 0, px(6)) }.also { form.addView(it) }
        fun button(t: String, c: () -> Unit) = tv(t, 15f, ui.blue, true).apply {
            setPadding(px(14), px(11), px(14), px(11)); background = ui.round(ui.segBg, 12); gravity = Gravity.CENTER; setOnClickListener { c() }
        }

        // ---- nhận thư ----
        section("Nhận thư (POP3)")
        val host = field("Máy chủ POP3", if (had) Mail.host(this) else "", "mail.congty.vn")
        val port = field("Cổng", if (had) Mail.port(this).toString() else "995", "995", android.text.InputType.TYPE_CLASS_NUMBER)
        var secIdx = if (Mail.sec(this) == "starttls") 1 else 0
        label("Bảo mật")
        form.addView(segment(listOf("SSL/TLS (995)", "STARTTLS (110)"), secIdx) { secIdx = it
            if (it == 0 && port.edit.text.toString() == "110") port.edit.setText("995")
            if (it == 1 && port.edit.text.toString() == "995") port.edit.setText("110") })
        val user = field("Email / tên đăng nhập", if (had) Mail.user(this) else "", "ten@congty.vn", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val pass = field("Mật khẩu", "", if (had) "Để trống = giữ mật khẩu cũ" else "", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD)
        note("VietHub chỉ đọc thư, không bao giờ xoá thư trên máy chủ. Mật khẩu được mã hoá trên máy.")

        // ---- gửi thư ----
        section("Gửi thư (SMTP)")
        note("Dùng khi bạn trả lời thư trong VietHub. Bỏ trống máy chủ nếu chỉ cần đọc.")
        val sHost = field("Máy chủ SMTP", Mail.smtpHost(this), "smtp.congty.vn")
        val sPort = field("Cổng", if (hadOut) Mail.smtpPort(this).toString() else "465", "465", android.text.InputType.TYPE_CLASS_NUMBER)
        var sSecIdx = if (Mail.smtpSec(this) == "starttls") 1 else 0
        label("Bảo mật")
        form.addView(segment(listOf("SSL/TLS (465)", "STARTTLS (587)"), sSecIdx) { sSecIdx = it
            if (it == 0 && sPort.edit.text.toString() == "587") sPort.edit.setText("465")
            if (it == 1 && sPort.edit.text.toString() == "465") sPort.edit.setText("587") })
        val same = toggle("Dùng chung tên đăng nhập và mật khẩu với phần nhận thư", Mail.smtpSame(this))
        val sUser = field("Tên đăng nhập gửi thư", Mail.smtpUser(this), "ten@congty.vn", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val sPass = field("Mật khẩu gửi thư", "", if (hadOut && !Mail.smtpSame(this)) "Để trống = giữ mật khẩu cũ" else "", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val from = field("Địa chỉ người gửi (From)", Mail.smtpFrom(this), "Để trống = dùng email đăng nhập", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        fun syncSame() { val v = if (same.isChecked) View.GONE else View.VISIBLE; sUser.box.visibility = v; sPass.box.visibility = v }
        same.setOnCheckedChangeListener { _, _ -> syncSame() }
        syncSame()

        // ---- thử ----
        val status = tv("", 13.5f, ui.gray, false).apply { setPadding(0, px(12), 0, px(2)) }
        val tests = LinearLayout(this).apply { setPadding(0, px(14), 0, 0) }
        form.addView(tests, LinearLayout.LayoutParams(MATCH, WRAP))
        form.addView(status)

        val dlg = AlertDialog.Builder(this, theme()).setTitle("Hộp thư").setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Lưu", null).setNegativeButton("Huỷ", null).create()
        if (had) form.addView(tv("Gỡ hộp thư này", 15f, ui.red, true).apply {
            setPadding(0, px(14), 0, px(10))
            setOnClickListener {
                AlertDialog.Builder(this@SettingsActivity, theme()).setMessage("Gỡ hộp thư và xoá các thư đã tải về VietHub (kể cả tệp đính kèm)? Thư trên máy chủ không bị ảnh hưởng.")
                    .setPositiveButton("Gỡ") { _, _ -> Mail.remove(this@SettingsActivity); dlg.dismiss(); render(); toast("Đã gỡ hộp thư") }
                    .setNegativeButton("Huỷ", null).show()
            }
        })

        fun fail(m: String) { status.setTextColor(ui.red); status.text = m }
        fun inValues(): List<String>? {
            val h = host.edit.text.toString().trim(); val u = user.edit.text.toString().trim()
            val p = port.edit.text.toString().trim().toIntOrNull()
            if (h.isEmpty() || u.isEmpty() || p == null || p !in 1..65535) { fail("Phần nhận thư: nhập đủ máy chủ, cổng và email."); return null }
            val pw = pass.edit.text.toString()
            if (pw.isEmpty() && !(had && h == Mail.host(this) && u == Mail.user(this))) { fail("Phần nhận thư: nhập mật khẩu."); return null }
            return listOf(h, p.toString(), u, pw)
        }
        /** host, port, user, pass cho SMTP (đã tính cả trường hợp dùng chung tài khoản và giữ mật khẩu cũ). */
        fun outValues(): List<String>? {
            val h = sHost.edit.text.toString().trim()
            val p = sPort.edit.text.toString().trim().toIntOrNull()
            if (h.isEmpty() || p == null || p !in 1..65535) { fail("Phần gửi thư: nhập máy chủ SMTP và cổng."); return null }
            val u: String; val pw: String
            if (same.isChecked) {
                val iv = inValues() ?: return null
                u = iv[2]; pw = if (iv[3].isEmpty()) (Mail.cfg(this)?.pass ?: "") else iv[3]
            } else {
                u = sUser.edit.text.toString().trim(); pw = sPass.edit.text.toString().ifEmpty { if (hadOut && !Mail.smtpSame(this)) (Mail.smtpCfg(this)?.pass ?: "") else "" }
            }
            if (u.isEmpty() || pw.isEmpty()) { fail("Phần gửi thư: nhập tên đăng nhập và mật khẩu."); return null }
            return listOf(h, p.toString(), u, pw)
        }
        tests.addView(button("Thử nhận thư") {
            val v = inValues() ?: return@button
            val pw = if (v[3].isEmpty()) (Mail.cfg(this)?.pass ?: "") else v[3]
            status.setTextColor(ui.gray); status.text = "Đang thử nhận thư…"
            val sc = if (secIdx == 1) "starttls" else "ssl"
            Thread { val r = Mail.test(v[0], v[1].toInt(), sc, v[2], pw); runOnUiThread { status.setTextColor(if (r.startsWith("Kết nối thành công")) ui.green else ui.red); status.text = r } }.start()
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = px(6) })
        tests.addView(button("Thử gửi thư") {
            val v = outValues() ?: return@button
            status.setTextColor(ui.gray); status.text = "Đang thử gửi thư…"
            val sc = if (sSecIdx == 1) "starttls" else "ssl"
            Thread { val r = Mail.testSmtp(v[0], v[1].toInt(), sc, v[2], v[3]); runOnUiThread { status.setTextColor(if (r.startsWith("Kết nối gửi thư thành công")) ui.green else ui.red); status.text = r } }.start()
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = px(6) })

        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val v = inValues() ?: return@setOnClickListener
            Mail.save(this, v[0], v[1].toInt(), if (secIdx == 1) "starttls" else "ssl", v[2], v[3], Mail.minutes(this))
            if (sHost.edit.text.toString().trim().isEmpty()) {
                Mail.saveOut(this, "", 465, "ssl", true, "", "", "")
            } else {
                val o = outValues() ?: return@setOnClickListener
                Mail.saveOut(this, o[0], o[1].toInt(), if (sSecIdx == 1) "starttls" else "ssl", same.isChecked,
                    if (same.isChecked) "" else o[2], if (same.isChecked) "" else sPass.edit.text.toString(), from.edit.text.toString().trim())
            }
            Mail.syncAsync(this, 0L)
            dlg.dismiss(); render()
            toast("Đã lưu. VietHub đang tải thư, xem ở tab Mail.")
        }
    }

    /** Danh bạ và lịch Exchange: bật/tắt từng mục, khoảng thời gian lịch, đồng bộ ngay, gỡ dữ liệu đã ghi. */
    private fun showExchangeSync() {
        val pad = px(20)
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, px(8), pad, px(8)) }
        fun section(t: String) = form.addView(tv(t.uppercase(), 12.5f, ui.blue, true).apply { setPadding(0, px(18), 0, px(2)) })
        fun label(t: String) = form.addView(tv(t, 12.5f, ui.gray, false).apply { setPadding(0, px(10), 0, px(3)) })
        fun note(t: String) = form.addView(tv(t, 12f, ui.gray, false).apply { setPadding(0, px(8), 0, px(2)) })
        fun toggle(t: String, on: Boolean) = Switch(this).apply { text = t; isChecked = on; setTextColor(ui.tx); textSize = 15f; setPadding(0, px(10), 0, px(6)) }.also { form.addView(it) }
        fun button(t: String, c: () -> Unit) = tv(t, 15f, ui.blue, true).apply {
            setPadding(px(14), px(11), px(14), px(11)); background = ui.round(ui.segBg, 12); gravity = Gravity.CENTER; setOnClickListener { c() }
        }
        fun segment(opts: List<String>, start: Int, pick: (Int) -> Unit): LinearLayout {
            val box = LinearLayout(this).apply { background = ui.round(ui.segBg, 12); setPadding(px(3), px(3), px(3), px(3)) }
            val cells = ArrayList<TextView>()
            fun paint(cur: Int) { cells.forEachIndexed { i, t -> t.background = if (i == cur) ui.round(ui.segSel, 12) else null; t.setTypeface(null, if (i == cur) Typeface.BOLD else Typeface.NORMAL) } }
            opts.forEachIndexed { i, t ->
                val c = tv(t, 13f, ui.tx, false).apply { gravity = Gravity.CENTER; setPadding(0, px(8), 0, px(8)); setOnClickListener { pick(i); paint(i) } }
                cells.add(c); box.addView(c, LinearLayout.LayoutParams(0, WRAP, 1f))
            }
            paint(start)
            return box
        }

        section("Danh bạ")
        val contacts = toggle("Gợi ý email từ danh bạ Exchange", ExchangeSync.contactsOn(this))
        val phone = toggle("Ghi cả vào danh bạ điện thoại", ExchangeSync.phoneOn(this))
        note("Gợi ý email: gõ vài chữ của tên vào ô Tới / Cc, VietHub gợi ý từ danh bạ Exchange đã tải về và tìm thêm trong danh bạ chung của công ty (như Edison Mail), không cần cấp quyền gì. Bật mục thứ hai nếu muốn các liên hệ này hiện cả trong ứng dụng Danh bạ của điện thoại (không gắn với tài khoản Google; tắt đi thì VietHub gỡ đúng các liên hệ nó đã thêm, danh bạ của bạn không bị đụng tới).")

        section("Lịch")
        val calendar = toggle("Đồng bộ lịch Exchange vào điện thoại", ExchangeSync.calendarOn(this))
        val aheads = listOf(30, 90, 180)
        var aIdx = aheads.indexOf(ExchangeSync.ahead(this)).let { if (it < 0) 1 else it }
        label("Lấy lịch sắp tới trong")
        form.addView(segment(listOf("1 tháng", "3 tháng", "6 tháng"), aIdx) { aIdx = it })
        note("Tạo một lịch riêng “Exchange (VietHub)” trong ứng dụng Lịch, chỉ đọc (sửa lịch vẫn làm trên Outlook). Lấy thêm 30 ngày đã qua. Sự kiện lặp được tách thành từng lần. Lịch tự cập nhật khoảng 1 giờ một lần khi VietHub kiểm tra thư, danh bạ khoảng 6 giờ một lần.")

        val info = tv(ExchangeSync.status(this), 13f, ui.gray, false).apply { setPadding(0, px(14), 0, px(2)) }
        form.addView(info)
        fun applyNow(runNow: Boolean) {
            ExchangeSync.save(this, contacts.isChecked, phone.isChecked && contacts.isChecked, calendar.isChecked, aheads[aIdx])
            val miss = ExchangeSync.missingPerms(this)
            if (miss.isNotEmpty()) {
                try { requestPermissions(miss, 71) } catch (e: Exception) { }
                return
            }
            if (runNow) runExchangeSync(info)
        }
        form.addView(button("Đồng bộ ngay") { applyNow(true) }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(8) })
        form.addView(button("Gỡ danh bạ và lịch đã ghi vào điện thoại") {
            contacts.isChecked = false; phone.isChecked = false; calendar.isChecked = false
            val app = applicationContext
            ExchangeSync.save(this, false, false, false, aheads[aIdx])
            Thread { ExchangeSync.removeAll(app); runOnUiThread { info.text = ""; toast("Đã gỡ.") } }.start()
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(8) })

        val dlg = AlertDialog.Builder(this, theme()).setTitle("Danh bạ và lịch Exchange").setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Lưu", null).setNegativeButton("Đóng", null).create()
        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            applyNow(true)
            dlg.dismiss(); render()
        }
    }

    /** Chạy đồng bộ danh bạ và lịch ở luồng nền rồi báo kết quả. */
    private fun runExchangeSync(info: TextView? = null) {
        toast("Đang đồng bộ danh bạ và lịch…")
        val app = applicationContext
        Thread {
            val err = ExchangeSync.run(app, true)
            runOnUiThread {
                info?.text = ExchangeSync.status(this)
                toast(if (err == null) "Đã đồng bộ xong." else "Đồng bộ chưa xong: " + err.lineSequence().first())
            }
        }.start()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == 71) {
            if (ExchangeSync.missingPerms(this).isEmpty()) runExchangeSync()
            else toast("Chưa cấp đủ quyền Danh bạ / Lịch nên chưa ghi được vào điện thoại.")
        }
    }

    /** Cài đặt chung cho hộp thư (POP3 hoặc Exchange): kiểm tra thư mới, đồng bộ, dạng thư và push mail. */
    private fun showMailOptions() {
        val had = Mail.configured(this)
        val pad = px(20)
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, px(8), pad, px(8)) }
        class F(val box: LinearLayout, val edit: android.widget.EditText)
        fun section(t: String) = form.addView(tv(t.uppercase(), 12.5f, ui.blue, true).apply { setPadding(0, px(18), 0, px(2)) })
        fun field(label: String, value: String, hint: String = "", type: Int = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI): F {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            box.addView(tv(label, 12.5f, ui.gray, false).apply { setPadding(0, px(10), 0, px(3)) })
            val e = android.widget.EditText(this).apply {
                setText(value); this.hint = hint; textSize = 15f; setTextColor(ui.tx); setHintTextColor(ui.gray)
                background = ui.round(ui.segBg, 12); setPadding(px(12), px(9), px(12), px(9)); inputType = type; setSingleLine()
            }
            box.addView(e, LinearLayout.LayoutParams(MATCH, WRAP))
            form.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
            return F(box, e)
        }
        fun segment(opts: List<String>, start: Int, pick: (Int) -> Unit): LinearLayout {
            val box = LinearLayout(this).apply { background = ui.round(ui.segBg, 12); setPadding(px(3), px(3), px(3), px(3)) }
            val cells = ArrayList<TextView>()
            fun paint(cur: Int) { cells.forEachIndexed { i, t -> t.background = if (i == cur) ui.round(ui.segSel, 12) else null; t.setTypeface(null, if (i == cur) Typeface.BOLD else Typeface.NORMAL) } }
            opts.forEachIndexed { i, t ->
                val c = tv(t, 13f, ui.tx, false).apply { gravity = Gravity.CENTER; setPadding(0, px(8), 0, px(8)); setOnClickListener { pick(i); paint(i) } }
                cells.add(c); box.addView(c, LinearLayout.LayoutParams(0, WRAP, 1f))
            }
            paint(start)
            return box
        }
        fun label(t: String) = form.addView(tv(t, 12.5f, ui.gray, false).apply { setPadding(0, px(10), 0, px(3)) })
        fun note(t: String) = form.addView(tv(t, 12f, ui.gray, false).apply { setPadding(0, px(8), 0, px(2)) })
        fun toggle(t: String, on: Boolean) = android.widget.Switch(this).apply { text = t; isChecked = on; setTextColor(ui.tx); textSize = 15f; setPadding(0, px(10), 0, px(6)) }.also { form.addView(it) }
        fun button(t: String, c: () -> Unit) = tv(t, 15f, ui.blue, true).apply {
            setPadding(px(14), px(11), px(14), px(11)); background = ui.round(ui.segBg, 12); gravity = Gravity.CENTER; setOnClickListener { c() }
        }


        val ewsOn = had && Mail.isEws(this)
        val popOn = had && !Mail.isEws(this)
        fun inUse(on: Boolean) = if (on) "  ·  đang dùng" else if (had) "  ·  không áp dụng cho hộp thư hiện tại" else ""

        section("Chung (POP3 và Exchange) · Kiểm tra thư mới")
        val mins = listOf(0, 15, 30, 60)
        var minIdx = mins.indexOf(Mail.minutes(this)).let { if (it < 0) 1 else it }
        label("Chế độ thường (khi không bật Push mail)")
        form.addView(segment(listOf("Khi mở app", "15 phút", "30 phút", "1 giờ"), minIdx) { minIdx = it })
        note("Chế độ thường: Android chỉ cho kiểm tra nền tối thiểu 15 phút một lần.")

        section("Chung (POP3 và Exchange) · Đồng bộ và xem thư")
        var histIdx = if (Mail.histAll(this)) 1 else 0
        label("Thư cũ khi đồng bộ")
        form.addView(segment(listOf("30 ngày gần đây", "Tất cả"), histIdx) { histIdx = it })
        val mbs = listOf(2, 5, 10, 25)
        var mbIdx = mbs.indexOf(Mail.maxMb(this)).let { if (it < 0) 1 else it }
        label("Dung lượng mỗi thư tối đa")
        form.addView(segment(listOf("2 MB", "5 MB", "10 MB", "Tối đa"), mbIdx) { mbIdx = it })
        val autoFull = toggle("Tự động tải toàn bộ thư và tệp đính kèm", Mail.autoFull(this))
        var fmtIdx = if (Mail.viewPlain(this)) 1 else 0
        label("Dạng thư (xem và tự tải)")
        form.addView(segment(listOf("HTML (đầy đủ)", "Plain (chữ thuần)"), fmtIdx) { fmtIdx = it })
        var layIdx = if (Mail.viewPc(this)) 0 else 1
        label("Bố cục khi xem thư")
        form.addView(segment(listOf("Như Outlook PC", "Vừa màn hình"), layIdx) { layIdx = it })
        note("30 ngày: chỉ lấy thư gửi trong 30 ngày gần đây khi đồng bộ lần đầu; chọn Tất cả để lấy cả thư cũ hơn. Thư lớn hơn mức đã chọn chỉ tải phần đầu, chạm vào thư để tải đầy đủ. “Tối đa” là 25 MB mỗi thư. Tự động tải lưu thư và tệp đính kèm xuống máy ngay khi đồng bộ nên mở thư không cần mạng. HTML giữ định dạng và ảnh nhúng; Plain chỉ chữ, bỏ ảnh nhúng cho nhẹ. Khi xem thư vẫn chuyển qua lại được giữa hai dạng. Tốn dung lượng máy và dữ liệu.")
        val info = tv("", 13f, ui.gray, false).apply { setPadding(0, px(8), 0, px(2)) }
        fun stats() { val t = Mail.total(this); info.text = "Trên máy chủ: " + (if (t < 0) "?" else t.toString()) + " thư  ·  Đã đồng bộ về máy: " + Mail.stored(this) + " thư" }
        stats()
        form.addView(info)
        form.addView(button("Đồng bộ lại toàn bộ thư") {
            Mail.saveSync(this, histIdx == 1, mbs[mbIdx], autoFull.isChecked, fmtIdx == 1)
            Mail.resync(this)
            info.text = "Đang đồng bộ…"
            info.postDelayed({ stats() }, 6000); info.postDelayed({ stats() }, 15000)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(8) })

        section("Chung (POP3 và Exchange) · Thông báo và Push mail")
        val push = toggle("Push mail: giữ dịch vụ nền để nhận thư nhanh", Mail.pushOn(this))
        val notif = toggle("Báo khi có thư mới", Mail.notifyNewOn(this))
        note("Push mail chạy một dịch vụ nền có thông báo thường trực nên tốn pin hơn chế độ thường. Nên tắt tối ưu pin cho VietHub. Cách nhận thư nhanh khác nhau theo loại hộp thư, xem hai mục riêng bên dưới.")

        section("Riêng POP3" + inUse(popOn))
        val pushSecs = listOf(60, 120, 300)
        var pushIdx = pushSecs.indexOf(Mail.pushSec(this)).let { if (it < 0) 1 else it }
        label("POP3: khi bật Push mail, hỏi máy chủ mỗi")
        form.addView(segment(listOf("1 phút", "2 phút", "5 phút"), pushIdx) { pushIdx = it })
        note("POP3 không có cách để máy chủ báo thư mới, nên VietHub phải hỏi máy chủ theo chu kỳ này. Hỏi càng dày thì thư đến càng nhanh nhưng càng tốn pin.")

        section("Riêng Exchange" + inUse(ewsOn))
        note("Exchange: khi bật Push mail, VietHub giữ một kết nối với máy chủ và được báo ngay khi có thư mới (thường trong vài giây), không cần chọn chu kỳ. Nếu kết nối hỏng, VietHub tự nối lại và cứ 5 phút kiểm tra bù một lần. Chu kỳ ở mục POP3 chỉ dùng làm dự phòng khi mạng chập chờn.")

        val dlg = AlertDialog.Builder(this, theme()).setTitle("Cài đặt thư và đồng bộ").setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Lưu", null).setNegativeButton("Huỷ", null).create()
        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            Mail.saveMinutes(this, mins[minIdx])
            Mail.savePush(this, push.isChecked, pushSecs[pushIdx], notif.isChecked)
            Mail.saveSync(this, histIdx == 1, mbs[mbIdx], autoFull.isChecked, fmtIdx == 1)
            Mail.saveLayout(this, layIdx == 0)
            Mail.syncAsync(this, 0L)
            dlg.dismiss(); render()
            toast("Đã lưu cài đặt thư.")
        }
    }

    /** Hộp thoại hộp thư Exchange (EWS) giống Edison Mail: Email, Mật khẩu, Máy chủ, Domain, Tên đăng nhập. */
    private fun showExchangeSetup() {
        val had = Mail.configured(this) && Mail.isEws(this)
        val pad = px(20)
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, px(8), pad, px(8)) }
        class F(val box: LinearLayout, val edit: android.widget.EditText)
        fun section(t: String) = form.addView(tv(t.uppercase(), 12.5f, ui.blue, true).apply { setPadding(0, px(18), 0, px(2)) })
        fun field(label: String, value: String, hint: String = "", type: Int = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI): F {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            box.addView(tv(label, 12.5f, ui.gray, false).apply { setPadding(0, px(10), 0, px(3)) })
            val e = android.widget.EditText(this).apply {
                setText(value); this.hint = hint; textSize = 15f; setTextColor(ui.tx); setHintTextColor(ui.gray)
                background = ui.round(ui.segBg, 12); setPadding(px(12), px(9), px(12), px(9)); inputType = type; setSingleLine()
            }
            box.addView(e, LinearLayout.LayoutParams(MATCH, WRAP))
            form.addView(box, LinearLayout.LayoutParams(MATCH, WRAP))
            return F(box, e)
        }
        fun segment(opts: List<String>, start: Int, pick: (Int) -> Unit): LinearLayout {
            val box = LinearLayout(this).apply { background = ui.round(ui.segBg, 12); setPadding(px(3), px(3), px(3), px(3)) }
            val cells = ArrayList<TextView>()
            fun paint(cur: Int) { cells.forEachIndexed { i, t -> t.background = if (i == cur) ui.round(ui.segSel, 12) else null; t.setTypeface(null, if (i == cur) Typeface.BOLD else Typeface.NORMAL) } }
            opts.forEachIndexed { i, t ->
                val c = tv(t, 13f, ui.tx, false).apply { gravity = Gravity.CENTER; setPadding(0, px(8), 0, px(8)); setOnClickListener { pick(i); paint(i) } }
                cells.add(c); box.addView(c, LinearLayout.LayoutParams(0, WRAP, 1f))
            }
            paint(start)
            return box
        }
        fun label(t: String) = form.addView(tv(t, 12.5f, ui.gray, false).apply { setPadding(0, px(10), 0, px(3)) })
        fun note(t: String) = form.addView(tv(t, 12f, ui.gray, false).apply { setPadding(0, px(8), 0, px(2)) })
        fun toggle(t: String, on: Boolean) = android.widget.Switch(this).apply { text = t; isChecked = on; setTextColor(ui.tx); textSize = 15f; setPadding(0, px(10), 0, px(6)) }.also { form.addView(it) }
        fun button(t: String, c: () -> Unit) = tv(t, 15f, ui.blue, true).apply {
            setPadding(px(14), px(11), px(14), px(11)); background = ui.round(ui.segBg, 12); gravity = Gravity.CENTER; setOnClickListener { c() }
        }


        val pwType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        val mailType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS

        section("Tài khoản Exchange")
        note("Exchange riêng của công ty, đăng nhập như trên Edison Mail. VietHub chỉ đọc và gửi thư, không bao giờ xoá thư trên máy chủ. Mật khẩu được mã hoá trên máy.")
        val email = field("Email", if (had) Mail.user(this) else "", "ten@congty.vn", mailType)
        val pass = field("Mật khẩu", "", if (had) "Để trống = giữ mật khẩu cũ" else "", pwType)
        val server = field("Máy chủ", if (had) Mail.ewsServerText(this) else "", "mail.congty.vn")
        val domain = field("Domain (không bắt buộc)", if (had) Mail.ewsDomain(this) else "", "Chỉ điền nếu đăng nhập webmail dạng DOMAIN\\tên")
        val username = field("Tên đăng nhập (nếu khác email)", if (had) Mail.ewsUser(this) else "", "Để trống = dùng email", android.text.InputType.TYPE_CLASS_TEXT)
        note("Máy chủ lấy từ địa chỉ webmail của công ty: nếu là https://mail.congty.vn/owa thì nhập mail.congty.vn. Nếu đăng nhập webmail phải gõ dạng DOMAIN\\tên thì điền Domain (và tên ở ô Tên đăng nhập nếu khác email).")

        val status = tv("", 13.5f, ui.gray, false).apply { setPadding(0, px(12), 0, px(2)) }
        fun fail(m: String) { status.setTextColor(ui.red); status.text = m }

        section("Chứng chỉ máy chủ")
        var pin = if (had) Mail.ewsPin(this) else ""
        val pinInfo = tv("", 13f, ui.gray, false).apply { setPadding(0, px(6), 0, px(2)) }
        fun showPin() {
            pinInfo.text = if (pin.isEmpty()) "Dùng chứng chỉ chuẩn của Android. Nếu máy chủ dùng chứng chỉ nội bộ công ty mà báo lỗi chứng chỉ, bấm nút bên dưới."
            else "Đang tin cậy chứng chỉ có vân tay SHA-256 bắt đầu bằng " + pin.chunked(2).take(6).joinToString(":").uppercase() + "…"
        }
        showPin()
        form.addView(pinInfo)
        form.addView(button("Tin cậy chứng chỉ máy chủ") {
            val sv = server.edit.text.toString().trim()
            status.setTextColor(ui.gray); status.text = "Đang lấy chứng chỉ…"
            Thread {
                val r = Mail.fingerprint(sv)
                val fp = r.first
                val err = r.second
                runOnUiThread {
                    if (fp == null) fail(err ?: "Không lấy được chứng chỉ.")
                    else {
                        status.text = ""
                        AlertDialog.Builder(this@SettingsActivity, theme()).setTitle("Tin cậy chứng chỉ này?")
                            .setMessage("Vân tay SHA-256 của máy chủ:\n" + fp.chunked(2).joinToString(":").uppercase() + "\n\nChỉ tin cậy nếu đây đúng là máy chủ mail của công ty (có thể hỏi IT). VietHub sẽ chỉ chấp nhận đúng chứng chỉ này.")
                            .setPositiveButton("Tin cậy") { _, _ -> pin = fp; showPin() }
                            .setNegativeButton("Huỷ", null).show()
                    }
                }
            }.start()
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(6) })

        val tests = LinearLayout(this).apply { setPadding(0, px(14), 0, 0) }
        form.addView(tests, LinearLayout.LayoutParams(MATCH, WRAP))
        form.addView(status)

        val dlg = AlertDialog.Builder(this, theme()).setTitle("Exchange").setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Lưu", null).setNegativeButton("Huỷ", null).create()
        if (had) form.addView(tv("Gỡ hộp thư này", 15f, ui.red, true).apply {
            setPadding(0, px(14), 0, px(10))
            setOnClickListener {
                AlertDialog.Builder(this@SettingsActivity, theme()).setMessage("Gỡ hộp thư và xoá các thư đã tải về VietHub (kể cả tệp đính kèm)? Thư trên máy chủ không bị ảnh hưởng.")
                    .setPositiveButton("Gỡ") { _, _ -> Mail.remove(this@SettingsActivity); dlg.dismiss(); render(); toast("Đã gỡ hộp thư") }
                    .setNegativeButton("Huỷ", null).show()
            }
        })

        /** email, mật khẩu (rỗng = giữ cũ), máy chủ, domain, tên đăng nhập. */
        fun values(): List<String>? {
            val em = email.edit.text.toString().trim()
            val sv = server.edit.text.toString().trim()
            if (!em.contains("@") || sv.isEmpty()) { fail("Nhập Email (có dấu @) và Máy chủ."); return null }
            val pw = pass.edit.text.toString()
            if (pw.isEmpty() && !(had && em == Mail.user(this))) { fail("Nhập mật khẩu."); return null }
            return listOf(em, pw, sv, domain.edit.text.toString().trim(), username.edit.text.toString().trim())
        }
        tests.addView(button("Thử kết nối") {
            val v = values() ?: return@button
            val pw = if (v[1].isEmpty()) (Mail.ewsCfg(this)?.pass ?: "") else v[1]
            if (pw.isEmpty()) { fail("Nhập mật khẩu."); return@button }
            status.setTextColor(ui.gray); status.text = "Đang thử kết nối…"
            val pn = pin
            Thread {
                val r = Mail.testEws(v[0], pw, v[2], v[3], v[4], pn)
                runOnUiThread { status.setTextColor(if (r.startsWith("Kết nối thành công")) ui.green else ui.red); status.text = r }
            }.start()
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val v = values() ?: return@setOnClickListener
            Mail.saveEws(this, v[0], v[1], v[2], v[3], v[4], pin, Mail.minutes(this))
            Mail.syncAsync(this, 0L)
            dlg.dismiss(); render()
            toast("Đã lưu. VietHub đang tải thư, xem ở tab Mail.")
        }
    }

    private fun theme() = if (ui.dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT

    /** Cài đặt Tóm tắt bằng AI: khoá API + công tắc. Tắt công tắc hoặc xoá khoá thì VietHub không gửi gì ra ngoài. */
    private fun showAiSetup() {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20), px(8), px(20), px(8)) }
        form.addView(tv("Khi bật, nút “Tóm tắt” hiện ở màn xem thư và cuộc trò chuyện. Chỉ nội dung bạn bấm Tóm tắt mới được gửi tới api.anthropic.com, mỗi lần một thư hoặc một đoạn chat; tệp đính kèm không gửi. VietHub không tự gửi gì khi bạn không bấm.", 12.5f, ui.gray, false).apply { setPadding(0, px(6), 0, px(6)) })
        form.addView(tv("Khoá API (tạo ở console.anthropic.com)", 12.5f, ui.gray, false).apply { setPadding(0, px(10), 0, px(3)) })
        val et = android.widget.EditText(this).apply {
            hint = if (AiSummary.hasKey(this@SettingsActivity)) "Đã lưu khoá. Nhập khoá mới để thay, để trống để giữ" else "sk-ant-..."
            textSize = 15f; setTextColor(ui.tx); setHintTextColor(ui.gray)
            background = ui.round(ui.segBg, 12); setPadding(px(12), px(9), px(12), px(9)); setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        form.addView(et, LinearLayout.LayoutParams(MATCH, WRAP))
        val on = android.widget.Switch(this).apply { text = "Bật Tóm tắt bằng AI"; isChecked = AiSummary.isOn(this@SettingsActivity); setTextColor(ui.tx); textSize = 15f; setPadding(0, px(14), 0, px(6)) }
        form.addView(on)
        form.addView(tv("Khoá được mã hoá bằng Android Keystore trên máy này và không nằm trong file sao lưu.", 12f, ui.gray, false).apply { setPadding(0, px(4), 0, px(2)) })
        val dlg = AlertDialog.Builder(this, theme()).setTitle("Tóm tắt bằng AI").setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Lưu", null).setNeutralButton("Xoá khoá", null).setNegativeButton("Đóng", null).show()
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val k = et.text.toString().trim()
            if (k.isNotEmpty()) AiSummary.saveKey(this, k)
            if (on.isChecked && !AiSummary.hasKey(this)) { toast("Hãy nhập khoá API trước khi bật."); return@setOnClickListener }
            AiSummary.setEnabled(this, on.isChecked)
            dlg.dismiss(); render()
        }
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { AiSummary.saveKey(this, ""); dlg.dismiss(); render(); toast("Đã xoá khoá API và tắt Tóm tắt bằng AI.") }
    }

    private fun showChangelog() {
        val text = try { assets.open("changelog.txt").bufferedReader().use { it.readText() } } catch (e: Exception) { "" }
        AlertDialog.Builder(this, theme()).setTitle("Có gì mới")
            .setMessage(text.ifBlank { "Chưa có ghi chú." }).setPositiveButton("Đóng", null).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == reqAbout) { if (res == RESULT_FIRST_USER) finish(); return }   // "Kiểm tra bản cập nhật": về màn hình chính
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
