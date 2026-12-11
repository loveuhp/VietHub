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
import java.io.File

/**
 * Màn "Về ứng dụng & Thiết bị" (Cài đặt > Hệ thống): thẻ ứng dụng (biểu tượng, phiên bản, nút kiểm tra cập nhật),
 * danh sách thông tin (lưu trữ, ứng dụng được gom, quyền, bảo mật, thiết bị, dung lượng, nguồn cập nhật) và thẻ bản quyền.
 */
class AboutActivity : Activity() {
    private lateinit var ui: Ui
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private fun px(v: Int) = ui.px(v)
    private val prefs by lazy { getSharedPreferences("hub", MODE_PRIVATE) }
    private var sizeView: TextView? = null

    private fun tv(text: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = sp; setTextColor(color); if (bold) setTypeface(null, Typeface.BOLD)
    }

    private fun tint(c: Int, a: Int) = (a shl 24) or (c and 0xFFFFFF)

    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ui = Ui(this)
        window.statusBarColor = ui.bg
        window.navigationBarColor = ui.bg
        window.decorView.systemUiVisibility = if (ui.dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(12), px(16), px(28)) }
        val sv = ScrollView(this).apply { setBackgroundColor(ui.bg); isVerticalScrollBarEnabled = false; addView(col) }
        setContentView(sv)

        // đầu trang: nút quay lại tròn + tiêu đề
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val back = ImageView(this).apply {
            setImageResource(R.drawable.ic_btn_back); setColorFilter(ui.tx); setPadding(px(11), px(11), px(11), px(11))
            background = ui.round(ui.cardBg, 24); elevation = px(3).toFloat(); contentDescription = "Quay lại"
            setOnClickListener { finish() }
        }
        head.addView(back, LinearLayout.LayoutParams(px(48), px(48)).apply { rightMargin = px(14) })
        val ht = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ht.addView(tv("THÔNG TIN HỆ THỐNG", 12.5f, ui.tabBlue, true).apply { letterSpacing = 0.12f })
        ht.addView(tv("Về ứng dụng & Thiết bị", 24f, ui.tx, true))
        head.addView(ht, LinearLayout.LayoutParams(0, WRAP, 1f))
        col.addView(head, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = px(14) })

        // thẻ chính
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(20), px(22), px(20), px(20))
            background = ui.round(ui.cardBg, 30); elevation = px(3).toFloat()
        }
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() } catch (e: Exception) { "" }
        val shortVer = "v" + ver.substringBefore(" ")
        card.addView(ImageView(this).apply {
            setImageDrawable(packageManager.getApplicationIcon(packageName))
            background = ui.round(tint(ui.blue, if (ui.dark) 0x33 else 0x1F), 26); clipToOutline = true
            setPadding(px(8), px(8), px(8), px(8))
        }, LinearLayout.LayoutParams(px(84), px(84)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        card.addView(tv("VietHub", 26f, ui.tx, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(14) })
        card.addView(tv("Hộp thư thông báo hợp nhất", 15f, ui.tabBlue).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(MATCH, WRAP))

        val chips = LinearLayout(this).apply { gravity = Gravity.CENTER }
        fun chip(t: String, fg: Int, bg: Int) = tv(t, 14f, fg, true).apply {
            background = ui.round(bg, 16); setPadding(px(14), px(7), px(14), px(7))
        }
        chips.addView(chip(shortVer, 0xFF2E7D4F.toInt().let { if (ui.dark) 0xFF7BE0A4.toInt() else it }, tint(ui.green, if (ui.dark) 0x33 else 0x2E)))
        chips.addView(chip("Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}", ui.tabBlue, tint(ui.blue, if (ui.dark) 0x33 else 0x24)),
            LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = px(8) })
        card.addView(chips, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(12) })

        val green = if (ui.dark) 0xFF7BE0A4.toInt() else 0xFF2E7D4F.toInt()
        val upd = LinearLayout(this).apply {
            gravity = Gravity.CENTER; setPadding(px(18), px(10), px(18), px(10))
            background = GradientDrawable().apply {
                setColor(tint(ui.green, if (ui.dark) 0x22 else 0x1A)); cornerRadius = px(16).toFloat(); setStroke(px(2), tint(ui.green, 0x66))
            }
            setOnClickListener {
                // Cập nhật được kiểm tra và cài ở màn hình chính: đóng cả Cài đặt để về đó
                prefs.edit().putBoolean("doUpdateCheck", true).apply()
                setResult(RESULT_FIRST_USER); finish()
            }
        }
        upd.addView(ImageView(this).apply { setImageResource(R.drawable.ic_ab_refresh); setColorFilter(green) }, LinearLayout.LayoutParams(px(20), px(20)).apply { rightMargin = px(8) })
        upd.addView(tv("Kiểm tra bản cập nhật", 15f, green, true))
        card.addView(upd, LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(14) })

        card.addView(View(this).apply { setBackgroundColor(ui.sep) }, LinearLayout.LayoutParams(MATCH, 1).apply { topMargin = px(20); bottomMargin = px(6) })

        // danh sách thông tin
        val keep = prefs.getInt("keepDays", 30)
        val count = NotifStore.snapshot(this).size
        fun info(icon: Int, label: String, value: String, valueColor: Int = ui.tx): TextView {
            val r = LinearLayout(this).apply { setPadding(0, px(10), 0, px(6)) }
            r.addView(ImageView(this).apply { setImageResource(icon); setColorFilter(ui.tabBlue) },
                LinearLayout.LayoutParams(px(24), px(24)).apply { rightMargin = px(16); topMargin = px(18) })
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            c.addView(tv(label, 14f, ui.gray))
            val v = tv(value, 16f, valueColor, true)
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
        info(R.drawable.ic_ab_lock, "Bảo mật dữ liệu", "Thông báo chỉ lưu trên máy, không gửi đi đâu. Mạng chỉ dùng để tải thư và kiểm tra cập nhật")
        val maker = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.removePrefix(Build.MANUFACTURER).trim().ifEmpty { Build.MODEL }
        info(R.drawable.ic_ab_phone, "Thiết bị nhận diện", "$maker $model — Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        sizeView = info(R.drawable.ic_ab_store, "Dung lượng dữ liệu của VietHub", "Đang tính…")
        info(R.drawable.ic_ab_refresh, "Nguồn cập nhật",
            "GitHub Releases (loveuhp/VietHub)" + if (prefs.getBoolean("autoUpdate", true)) ", tự kiểm tra tối đa 6 giờ một lần" else ", tự kiểm tra đang tắt")
        col.addView(card, LinearLayout.LayoutParams(MATCH, WRAP))

        // thẻ bản quyền
        val cr = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(20), px(20), px(20), px(20))
            background = ui.round(ui.cardBg, 30); elevation = px(3).toFloat()
        }
        cr.addView(tv("Bản quyền & Tác giả", 19f, ui.tx, true))
        cr.addView(tv("Phát triển bởi HuyArs. VietHub gom thông báo của Zalo, Messenger, Telegram, SMS, email… về một hộp thư duy nhất kiểu BlackBerry Hub, lưu trên máy của bạn, với mục tiêu gọn gàng, nhanh và riêng tư.", 15f, ui.gray)
            .apply { setLineSpacing(0f, 1.15f) }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(8) })
        col.addView(cr, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(16) })

        // dung lượng thư mục dữ liệu: tính ở luồng nền
        val app = applicationContext
        Thread {
            val bytes = try { dirSize(app.filesDir) } catch (e: Exception) { -1L }
            val text = if (bytes < 0) "Không rõ" else if (bytes < 1_048_576L) "${bytes / 1024} KB" else String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576.0)
            runOnUiThread { if (!isDestroyed) sizeView?.text = text }
        }.start()
    }

    private fun dirSize(f: File): Long =
        if (f.isDirectory) (f.listFiles()?.sumOf { dirSize(it) } ?: 0L) else f.length()
}
