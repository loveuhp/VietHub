package com.vikey.hub

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.content.Intent
import java.io.File

/**
 * Màn "Về ứng dụng & Thiết bị" (Cài đặt > Hệ thống): thẻ ứng dụng (biểu tượng, phiên bản, nút kiểm tra cập nhật),
 * danh sách thông tin (lưu trữ, ứng dụng được gom, quyền, bảo mật, thiết bị, dung lượng, nguồn cập nhật) và thẻ bản quyền.
 */
class AboutActivity : Activity() {
    private lateinit var ui: Ui
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val prefs by lazy { getSharedPreferences("hub", MODE_PRIVATE) }
    private var sizeView: TextView? = null
    private var sizeText = "Đang tính…"
    private val updDefault = "Kiểm tra bản cập nhật"
    private var updText = updDefault
    private var updBusy = false
    private var updLabel: TextView? = null

    // Hệ số thu nhỏ: nội dung tự co lại cho vừa trọn màn hình, không phải cuộn
    private var k = 1f
    private fun px(v: Int) = ui.px(Math.max(1, Math.round(v * k)))
    private fun sp(v: Float) = v * k

    private fun tv(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = sp(size); setTextColor(color); if (bold) setTypeface(null, Typeface.BOLD)
    }

    private fun tint(c: Int, a: Int) = (a shl 24) or (c and 0xFFFFFF)

    private lateinit var col: LinearLayout

    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ui = Ui(this)
        window.statusBarColor = ui.bg
        window.navigationBarColor = ui.bg
        window.decorView.systemUiVisibility = if (ui.dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        val sv = ScrollView(this).apply { setBackgroundColor(ui.bg); clipChildren = false; clipToPadding = false; isVerticalScrollBarEnabled = false; addView(col) }
        setContentView(ui.centered(sv, 640))
        build()
        fit(sv, 4)

        // dung lượng thư mục dữ liệu: tính ở luồng nền
        val app = applicationContext
        Thread {
            val bytes = try { dirSize(app.filesDir) } catch (e: Exception) { -1L }
            val text = if (bytes < 0) "Không rõ" else if (bytes < 1_048_576L) "${bytes / 1024} KB" else String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576.0)
            runOnUiThread { if (!isDestroyed) { sizeText = text; sizeView?.text = text } }
        }.start()
    }

    /** Đo lại sau khi bố cục xong; nếu cao hơn màn hình thì thu nhỏ theo tỉ lệ rồi dựng lại. */
    private fun fit(sv: ScrollView, tries: Int) {
        if (tries <= 0) return
        sv.post {
            val h = col.height; val avail = sv.height
            if (avail > 0 && h > avail && k > 0.5f) {
                k = Math.max(0.5f, k * avail / h * 0.97f)
                build()
                fit(sv, tries - 1)
            }
        }
    }

    private fun build() {
        col.removeAllViews()
        col.setPadding(px(14), px(8), px(14), px(22))

        // đầu trang: nút quay lại tròn + tiêu đề
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val back = ImageView(this).apply {
            setImageResource(R.drawable.ic_btn_back); setColorFilter(ui.tx); setPadding(px(9), px(9), px(9), px(9))
            background = ui.round(ui.cardBg, 20); elevation = px(3).toFloat(); contentDescription = "Quay lại"
            setOnClickListener { finish() }
        }
        head.addView(back, LinearLayout.LayoutParams(px(38), px(38)).apply { rightMargin = px(12) })
        val ht = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ht.addView(tv("THÔNG TIN HỆ THỐNG", 10.5f, ui.tabBlue, true).apply { letterSpacing = 0.12f })
        ht.addView(tv("Về ứng dụng & Thiết bị", 19f, ui.tx, true))
        head.addView(ht, LinearLayout.LayoutParams(0, WRAP, 1f))
        col.addView(head, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = px(8) })

        // thẻ chính
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(16), px(14), px(16), px(14))
            background = ui.round(ui.cardBg, 24); elevation = px(3).toFloat()
        }
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() } catch (e: Exception) { "" }
        val shortVer = "v" + ver.substringBefore(" ")
        card.addView(ImageView(this).apply {
            setImageDrawable(packageManager.getApplicationIcon(packageName))
            background = ui.round(tint(ui.blue, if (ui.dark) 0x33 else 0x1F), 20); clipToOutline = true
            setPadding(px(6), px(6), px(6), px(6))
        }, LinearLayout.LayoutParams(px(60), px(60)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        card.addView(tv("VietHub", 21f, ui.tx, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(6) })
        card.addView(tv("Hộp thư thông báo hợp nhất", 12.5f, ui.tabBlue).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP))

        val chips = LinearLayout(this).apply { gravity = Gravity.CENTER }
        fun chip(t: String, fg: Int, bg: Int) = tv(t, 12f, fg, true).apply {
            background = ui.round(bg, 12); setPadding(px(11), px(4), px(11), px(4))
        }
        chips.addView(chip(shortVer, 0xFF2E7D4F.toInt().let { if (ui.dark) 0xFF7BE0A4.toInt() else it }, tint(ui.green, if (ui.dark) 0x33 else 0x2E)))
        chips.addView(chip("Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}", ui.tabBlue, tint(ui.blue, if (ui.dark) 0x33 else 0x24)),
            LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = px(6) })
        card.addView(chips, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(8) })

        val green = if (ui.dark) 0xFF7BE0A4.toInt() else 0xFF2E7D4F.toInt()
        val upd = LinearLayout(this).apply {
            gravity = Gravity.CENTER; setPadding(px(14), px(6), px(14), px(6))
            background = GradientDrawable().apply {
                setColor(tint(ui.green, if (ui.dark) 0x22 else 0x1A)); cornerRadius = px(13).toFloat(); setStroke(Math.max(1, px(2)), tint(ui.green, 0x66))
            }
            setOnClickListener { checkUpdate() }
        }
        upd.addView(ImageView(this).apply { setImageResource(R.drawable.ic_ab_refresh); setColorFilter(green) }, LinearLayout.LayoutParams(px(16), px(16)).apply { rightMargin = px(6) })
        updLabel = tv(updText, 12.5f, green, true)
        upd.addView(updLabel)
        card.addView(upd, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(10) })

        card.addView(View(this).apply { setBackgroundColor(ui.sep) }, LinearLayout.LayoutParams(MATCH, 1).apply { topMargin = px(12); bottomMargin = px(2) })

        // danh sách thông tin
        val keep = prefs.getInt("keepDays", 30)
        val count = NotifStore.snapshot(this).size
        fun info(icon: Int, label: String, value: String, valueColor: Int = ui.tx): TextView {
            val r = LinearLayout(this).apply { setPadding(0, px(7), 0, px(4)) }
            r.addView(ImageView(this).apply { setImageResource(icon); setColorFilter(ui.tabBlue) },
                LinearLayout.LayoutParams(px(20), px(20)).apply { rightMargin = px(12); topMargin = px(14) })
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            c.addView(tv(label, 12f, ui.gray))
            val v = tv(value, 13.5f, valueColor, true)
            c.addView(v)
            r.addView(c, LinearLayout.LayoutParams(0, WRAP, 1f))
            card.addView(r)
            return v
        }
        info(R.drawable.ic_ab_store, "Lưu trữ thông báo",
            "Lưu ngay trên máy: $count thông báo, tối đa 3000 mục" + if (keep > 0) ", giữ $keep ngày" else ", không tự xoá theo ngày")
        info(R.drawable.ic_tab_apps, "Ứng dụng được gom", AppFilter.GROUPS.joinToString(" · ") { it.first })
        val on = Perm.enabled(this)
        info(R.drawable.ic_set_perm, "Quyền đọc thông báo", if (on) "Đã bật" else "Chưa bật: bật ở Cài đặt > Quyền", if (on) green else ui.orange)
        info(R.drawable.ic_ab_lock, "Bảo mật dữ liệu", "Thông báo chỉ lưu trên máy, không gửi đi đâu. Mạng chỉ dùng để tải thư và kiểm tra cập nhật; riêng Tóm tắt bằng AI (mặc định tắt, tự bật trong Cài đặt) chỉ gửi nội dung bạn bấm Tóm tắt")
        val maker = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.removePrefix(Build.MANUFACTURER).trim().ifEmpty { Build.MODEL }
        info(R.drawable.ic_ab_phone, "Thiết bị nhận diện", "$maker $model — Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        sizeView = info(R.drawable.ic_ab_store, "Dung lượng dữ liệu của VietHub", sizeText)
        info(R.drawable.ic_ab_refresh, "Nguồn cập nhật",
            "GitHub Releases (loveuhp/VietHub)" + if (prefs.getBoolean("autoUpdate", true)) ", tự kiểm tra tối đa 6 giờ một lần" else ", tự kiểm tra đang tắt")
        col.addView(card, LinearLayout.LayoutParams(MATCH, WRAP))

        // thẻ bản quyền
        val cr = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(16), px(14), px(16), px(14))
            background = ui.round(ui.cardBg, 24); elevation = px(3).toFloat()
        }
        cr.addView(tv("Bản quyền & Tác giả", 15f, ui.tx, true))
        cr.addView(tv("Phát triển bởi HuyArs. VietHub gom thông báo của Zalo, Messenger, Telegram, SMS, email… về một hộp thư duy nhất kiểu BlackBerry Hub, lưu trên máy của bạn, với mục tiêu gọn gàng, nhanh và riêng tư.", 12f, ui.gray)
            .apply { setLineSpacing(0f, 1.1f) }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(4) })
        col.addView(cr, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(10) })
    }

    private fun setUpd(t: String) { updText = t; updLabel?.text = t }

    private fun onUi(block: () -> Unit) = runOnUiThread { if (!isDestroyed) block() }

    /** Kiểm tra ngay tại màn này; có bản mới thì tự tải về và cài (Android cài đè rồi khởi động lại VietHub). */
    private fun checkUpdate() {
        if (updBusy) return
        updBusy = true; setUpd("Đang kiểm tra…")
        val app = applicationContext
        Thread {
            try {
                val info = Updater.latest()
                Updater.remember(app, info)
                if (info.build <= Updater.currentBuild(app)) {
                    onUi { setUpd("Bạn đang dùng bản mới nhất"); updBusy = false; updLabel?.postDelayed({ if (!updBusy) setUpd(updDefault) }, 3000) }
                    return@Thread
                }
                if (!app.packageManager.canRequestPackageInstalls()) {
                    onUi {
                        setUpd(updDefault); updBusy = false
                        Toast.makeText(this, "Có bản v${info.version}. Bật “Cho phép từ nguồn này”, rồi quay lại chạm Kiểm tra bản cập nhật", Toast.LENGTH_LONG).show()
                        startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:$packageName")))
                    }
                    return@Thread
                }
                onUi { setUpd("Có bản v${info.version} · đang tải 0%") }
                val f = Updater.download(app, info) { p -> onUi { setUpd("Đang tải v${info.version} · $p%") } }
                onUi { setUpd("Đang cài đặt v${info.version}…") }
                Updater.install(app, f)
            } catch (e: Exception) {
                onUi {
                    Toast.makeText(this, "Lỗi: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
                    setUpd(updDefault); updBusy = false
                }
            }
        }.start()
    }

    private fun dirSize(f: File): Long =
        if (f.isDirectory) (f.listFiles()?.sumOf { dirSize(it) } ?: 0L) else f.length()
}
