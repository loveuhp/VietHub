package com.vikey.hub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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
        // mở từ nút "Cập nhật" ở màn chính: kiểm tra và hỏi cài ngay
        if (intent.getBooleanExtra("checkUpdate", false)) content.post { checkUpdate() }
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

        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }
        // thẻ giới thiệu: logo + tên + phiên bản + tác giả
        val about = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(px(16), px(22), px(16), px(18)) }
        about.addView(ImageView(this).apply {
            setImageDrawable(packageManager.getApplicationIcon(packageName))
            background = ui.round(ui.segBg, 20); clipToOutline = true
        }, LinearLayout.LayoutParams(px(84), px(84)))
        about.addView(tv("VietHub", 24f, ui.tx, true).apply { gravity = Gravity.CENTER; setPadding(0, px(12), 0, 0) })
        about.addView(tv("Phiên bản ${ver.orEmpty()}", 13f, ui.gray, false).apply { gravity = Gravity.CENTER; setPadding(0, px(2), 0, 0) })
        about.addView(tv("Tác giả: HuyArs", 15f, ui.tx, false).apply { gravity = Gravity.CENTER; setPadding(0, px(10), 0, 0) })
        addCard(about)

        val on = Perm.enabled(this)
        content.addView(header("Quyền truy cập"))
        addCard(row("Đọc thông báo", if (on) "VietHub đang gom thông báo của máy" else "Chạm để bật “VietHub” trong danh sách",
            tv(if (on) "Đã bật" else "Chưa bật", 15f, if (on) ui.green else ui.orange, true)) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }, row("Trả lời tự động (Trợ năng)",
            if (ReplyAssist.enabled(this)) "Facebook và các ứng dụng không có nút trả lời: VietHub mở cuộc trò chuyện, điền và gửi giúp bạn"
            else "Chạm để bật “VietHub – Trả lời tự động”. Chỉ cần nếu muốn trả lời Facebook ngay trong VietHub; chỉ chạy khi bạn bấm Gửi.",
            tv(if (ReplyAssist.enabled(this)) "Đã bật" else "Chưa bật", 15f, if (ReplyAssist.enabled(this)) ui.green else ui.gray, true)) {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Exception) { toast("Không mở được cài đặt Trợ năng") }
        }, statusRow("Giữ VietHub chạy nền",
            if (Help.batteryUnrestricted(this)) "Đã bật: VietHub không bị tối ưu pin nên không bị hệ thống tắt ngầm. Chạm để xem lại."
            else "Chưa bật: chạm, chọn “Tất cả ứng dụng” > VietHub > “Không tối ưu hoá” để thông báo và trạng thái đã đọc cập nhật tức thì.",
            Help.batteryUnrestricted(this)) {
            try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (e: Exception) { toast("Máy không có màn cài đặt này") }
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
        addCard(
            sw("Hiện số tin chưa đọc trên biểu tượng", "Đăng một thông báo yên lặng để biểu tượng VietHub có số. Một số launcher chỉ hiện chấm.", "badge", true),
            sw("Gom theo ứng dụng", "Mỗi ứng dụng một nhóm: tên ứng dụng nổi bật, thông báo mới nhất ở trên cùng.", "groupByApp", true),
            sw("Gạt thông báo gốc = đã đọc", "Khi bạn gạt thông báo khỏi thanh trạng thái, bản trong VietHub cũng thành đã đọc.", "swipeRead", true),
            sw("Đồng bộ đã đọc theo thời gian thực", "Tin đã đọc ở laptop, ứng dụng chính chủ hay đồng hồ (thông báo gốc tự biến mất) cũng thành đã đọc trong VietHub, với mọi ứng dụng.", "syncRead", true),
            sw("Giữ tin bị thu hồi", "Khi người gửi thu hồi một tin (Zalo, Messenger...), VietHub vẫn giữ nội dung đã nhận và ghi chú “đã thu hồi”. Tắt thì tin đó bị xoá khỏi VietHub.", "recallKeep", true),
            sw("Nút nhanh dưới tin nhắn", "Tự nhận số điện thoại, link, email, mã OTP và địa chỉ trong tin đến, hiện thành nút để gọi, mở, chép hoặc mở bản đồ.", "extract", true),
            sw("Gửi tự động qua Trợ năng", "Khi ứng dụng không có nút trả lời (Facebook...), bấm Gửi trong VietHub sẽ điền và gửi giúp. Cần bật Trợ năng ở trên.", "autoSend", true)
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

        content.addView(header("Cập nhật"))
        addCard(
            row("Phiên bản đang cài", null, tv(ver.orEmpty(), 14f, ui.gray, false)),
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

    private fun theme() = if (ui.dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT

    private fun showChangelog() {
        val text = try { assets.open("changelog.txt").bufferedReader().use { it.readText() } } catch (e: Exception) { "" }
        AlertDialog.Builder(this, theme()).setTitle("Có gì mới")
            .setMessage(text.ifBlank { "Chưa có ghi chú." }).setPositiveButton("Đóng", null).show()
    }

    private fun checkUpdate() {
        if (updBusy) return
        updBusy = true
        updStatus = "Đang kiểm tra…"; render()
        Thread {
            val r = try { Result.success(Updater.latest()) } catch (e: Exception) { Result.failure<Updater.Info>(e) }
            runOnUiThread {
                updBusy = false
                if (isFinishing) return@runOnUiThread
                val info = r.getOrNull()
                if (info != null) Updater.remember(this, info)
                if (info == null) {
                    val e = r.exceptionOrNull()
                    updStatus = "Lỗi: " + (e?.message ?: e?.javaClass?.simpleName ?: "không rõ")
                    render()
                } else if (info.build > Updater.currentBuild(this)) {
                    updStatus = "Có bản mới ${info.version} (build ${info.build})"
                    render(); offerUpdate(info)
                } else {
                    updStatus = "Bạn đang dùng bản mới nhất"; render()
                }
            }
        }.start()
    }

    private fun offerUpdate(info: Updater.Info) {
        val mb = if (info.size > 0) "  (%.1f MB)".format(info.size / 1048576.0) else ""
        val notes = if (info.notes.isBlank()) "" else "\n\n" + info.notes
        AlertDialog.Builder(this, theme()).setTitle("VietHub ${info.version} (build ${info.build})")
            .setMessage("Đã có bản mới$mb.$notes")
            .setPositiveButton("Cập nhật") { _, _ -> startUpdate(info) }
            .setNegativeButton("Để sau", null).show()
    }

    private fun startUpdate(info: Updater.Info) {
        if (!packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(this, theme()).setTitle("Cho phép cài đặt")
                .setMessage("Android cần bạn cho phép VietHub cài ứng dụng. Bật “Cho phép từ nguồn này”, rồi quay lại và chạm Kiểm tra cập nhật.")
                .setPositiveButton("Mở cài đặt") { _, _ ->
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                }
                .setNegativeButton("Huỷ", null).show()
            return
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val txt = tv("Đang tải 0%", 14f, ui.tx, false)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(24), px(20), px(24), px(8))
            addView(txt); addView(bar, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(10) })
        }
        val dlg = AlertDialog.Builder(this, theme()).setTitle("Đang tải bản cập nhật").setView(box).setCancelable(false).show()
        Thread {
            val r = try {
                Result.success(Updater.download(this, info) { p -> runOnUiThread { bar.progress = p; txt.text = "Đang tải $p%" } })
            } catch (e: Exception) { Result.failure<java.io.File>(e) }
            runOnUiThread {
                try { dlg.dismiss() } catch (e: Exception) { }
                val f = r.getOrNull()
                if (f == null) {
                    val e = r.exceptionOrNull()
                    toast("Lỗi tải: " + (e?.message ?: e?.javaClass?.simpleName ?: "không rõ"))
                } else try {
                    Updater.install(this, f)
                } catch (e: Exception) {
                    toast("Lỗi cài đặt: " + (e.message ?: e.javaClass.simpleName))
                }
            }
        }.start()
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
