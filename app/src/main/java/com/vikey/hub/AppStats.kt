package com.vikey.hub

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Calendar

/**
 * Phân tích tần suất hoạt động của một ứng dụng từ các thông báo VietHub đã gom (chỉ tin đến, không tính tin bạn gửi):
 * hôm nay / 7 ngày / trung bình mỗi ngày, biểu đồ 7 ngày gần nhất, biểu đồ theo giờ trong ngày, giờ + thứ cao điểm,
 * và những người / nhóm nhắn nhiều nhất. Dữ liệu chỉ có trong khoảng thời gian VietHub giữ thông báo (Cài đặt > giữ bao nhiêu ngày).
 */
object AppStats {
    private const val DAY = 86_400_000L
    private val WEEKDAYS = arrayOf("Chủ nhật", "Thứ hai", "Thứ ba", "Thứ tư", "Thứ năm", "Thứ sáu", "Thứ bảy")

    fun show(a: Activity, ui: Ui, pkg: String, app: String) {
        val items = NotifStore.snapshot(a).filter { it.pkg == pkg && !it.out }
        val theme = if (ui.dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.px(20), ui.px(8), ui.px(20), ui.px(8)) }
        val sv = ScrollView(a).apply { addView(col) }
        fun tv(t: String, sp: Float, color: Int, bold: Boolean = false) = TextView(a).apply {
            text = t; textSize = sp; setTextColor(color); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        fun header(t: String) = tv(t.uppercase(), 12f, ui.gray).apply { setPadding(0, ui.px(18), 0, ui.px(6)) }

        if (items.isEmpty()) {
            col.addView(tv("Chưa có dữ liệu của “$app”. VietHub sẽ thống kê khi có thông báo đến.", 15f, ui.tx))
        } else {
            val now = System.currentTimeMillis()
            val cal = Calendar.getInstance()
            cal.timeInMillis = now
            cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            val todayStart = cal.timeInMillis

            val days = IntArray(7)          // 0 = hôm nay ... 6 = 6 ngày trước
            val hours = IntArray(24)
            val wdays = IntArray(8)         // theo Calendar.DAY_OF_WEEK (1..7)
            var oldest = now
            for (n in items) {
                if (n.time < oldest) oldest = n.time
                cal.timeInMillis = n.time
                hours[cal.get(Calendar.HOUR_OF_DAY)]++
                wdays[cal.get(Calendar.DAY_OF_WEEK)]++
                val back = if (n.time >= todayStart) 0 else (((todayStart - n.time) + DAY - 1) / DAY).toInt()
                if (back in 0..6) days[back]++
            }
            val span = Math.max(1L, (now - oldest + DAY - 1) / DAY).toInt()
            val total = items.size
            val avg = total.toFloat() / span
            val week = days.sum()
            val unread = items.count { !it.read }

            // 3 ô số liệu
            val boxes = LinearLayout(a).apply { gravity = Gravity.CENTER }
            fun box(big: String, small: String) = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = ui.round(ui.segBg, 14); setPadding(ui.px(6), ui.px(10), ui.px(6), ui.px(10))
                addView(tv(big, 20f, ui.blue, true).apply { gravity = Gravity.CENTER })
                addView(tv(small, 12f, ui.gray).apply { gravity = Gravity.CENTER })
            }
            val lp = { first: Boolean -> LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (!first) leftMargin = ui.px(8) } }
            boxes.addView(box(days[0].toString(), "Hôm nay"), lp(true))
            boxes.addView(box(week.toString(), "7 ngày qua"), lp(false))
            boxes.addView(box(String.format(java.util.Locale.US, "%.1f", avg), "TB mỗi ngày"), lp(false))
            col.addView(boxes)

            col.addView(tv("Tổng ${total} thông báo trong ${span} ngày gần đây" + (if (unread > 0) "  ·  $unread chưa đọc" else ""), 12.5f, ui.gray)
                .apply { setPadding(0, ui.px(8), 0, 0) })

            // 7 ngày: nhãn thứ, cũ -> mới
            col.addView(header("7 ngày gần nhất"))
            val dayVals = IntArray(7) { days[6 - it] }
            val dayLabels = Array(7) { i ->
                cal.timeInMillis = todayStart - (6 - i) * DAY + DAY / 2
                val dow = cal.get(Calendar.DAY_OF_WEEK)
                if (i == 6) "Nay" else if (dow == 1) "CN" else "T$dow"
            }
            col.addView(Bars(a, dayVals, dayLabels, 1, ui, true, 110), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            // theo giờ trong ngày
            col.addView(header("Theo giờ trong ngày"))
            val hourLabels = Array(24) { it.toString() }
            col.addView(Bars(a, hours, hourLabels, 3, ui, false, 90), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            val peakH = hours.indices.maxByOrNull { hours[it] } ?: 0
            var peakD = 1
            for (d in 1..7) if (wdays[d] > wdays[peakD]) peakD = d
            col.addView(tv("Giờ cao điểm: ${peakH}h–${(peakH + 1) % 24}h (${hours[peakH]} tin)\nNgày nhiều tin nhất: ${WEEKDAYS[peakD - 1]} (${wdays[peakD]} tin)", 14f, ui.tx)
                .apply { setPadding(0, ui.px(10), 0, 0) })

            // người / nhóm nhắn nhiều nhất
            val top = items.filter { it.title.isNotBlank() }.groupingBy { it.title.trim() }.eachCount()
                .entries.sortedByDescending { it.value }.take(5)
            if (top.isNotEmpty()) {
                col.addView(header(if (pkg == Mail.PKG) "Người gửi nhiều nhất" else "Người / nhóm nhắn nhiều nhất"))
                for ((i, e) in top.withIndex()) {
                    val r = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.px(4), 0, ui.px(4)) }
                    r.addView(tv("${i + 1}.  ${e.key}", 14f, ui.tx).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    r.addView(tv("${e.value}", 14f, ui.blue, true))
                    col.addView(r)
                }
            }
        }
        AlertDialog.Builder(a, theme).setTitle("Tần suất hoạt động · $app").setView(sv).setPositiveButton("Đóng", null).show()
    }

    /** Biểu đồ cột đơn giản: cột cao nhất tô đậm, số hiện trên đầu cột (nếu bật), nhãn ở đáy cách every cột. */
    private class Bars(
        ctx: Context, private val v: IntArray, private val labels: Array<String>, private val every: Int,
        private val ui: Ui, private val showValues: Boolean, private val dpH: Int
    ) : View(ctx) {
        private val d = ctx.resources.displayMetrics.density
        private val sd = ctx.resources.displayMetrics.scaledDensity
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()

        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (dpH * d).toInt())

        override fun onDraw(c: Canvas) {
            val n = v.size
            val top = if (showValues) 16 * d else 4 * d
            val bottom = 16 * d
            val chartH = height - top - bottom
            val slot = width / n.toFloat()
            val bw = slot * 0.6f
            val max = Math.max(1, v.maxOrNull() ?: 1)
            val best = v.indices.maxByOrNull { v[it] } ?: -1
            p.textAlign = Paint.Align.CENTER
            for (i in 0 until n) {
                val cx = slot * i + slot / 2
                val bh = Math.max(if (v[i] > 0) 3 * d else 1.5f * d, chartH * v[i] / max)
                r.set(cx - bw / 2, top + chartH - bh, cx + bw / 2, top + chartH)
                p.color = ui.blue; p.alpha = if (i == best && v[i] > 0) 255 else if (v[i] > 0) 130 else 50
                c.drawRoundRect(r, 3 * d, 3 * d, p)
                p.alpha = 255; p.color = ui.gray
                if (showValues && v[i] > 0) { p.textSize = 11 * sd; c.drawText(v[i].toString(), cx, r.top - 3 * d, p) }
                if (i % every == 0) { p.textSize = 10.5f * sd; c.drawText(labels[i], cx, height - 3 * d, p) }
            }
        }
    }
}
