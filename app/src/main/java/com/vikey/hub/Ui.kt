package com.vikey.hub

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.provider.Settings
import android.util.LruCache
import java.text.Normalizer
import java.util.Calendar

/** Màu và hàm dựng giao diện dùng chung (kiểu iOS, sáng / tối). */
class Ui(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("hub", Context.MODE_PRIVATE)
    private val d = ctx.resources.displayMetrics.density
    fun px(v: Int) = (v * d).toInt()

    companion object { const val CARD_R = 24; const val EDGE = 10; const val R_SM = 12; const val R_MD = 18; const val R_LG = 24; const val BAR_SIDE = 16 }

    /** MỘT mức lề ngang duy nhất (10dp) cho mọi khối nội dung: danh sách, đầu thư, thanh công cụ, tệp đính kèm, khung thư, khung phải của máy gập. */
    val edge: Int get() = px(EDGE)

    /** Lề ngang của các thanh nổi (Tab, Huỷ·Gửi, Quay lại·Trả lời): 16dp. Bo góc chỉ dùng 3 mức: R_SM 12 (nút, ô nhỏ), R_MD 18 (khối nội dung), R_LG 24 (khung lớn). */
    val barSide: Int get() = px(BAR_SIDE)

    /** 0 theo hệ thống, 1 luôn sáng, 2 luôn tối. */
    val dark: Boolean get() = when (prefs.getInt("appTheme", 0)) {
        1 -> false
        2 -> true
        else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
    val blue = 0xFF007AFF.toInt()
    val green = 0xFF34C759.toInt()
    val orange = 0xFFFF9500.toInt()
    val red = 0xFFFF3B30.toInt()
    val gray = 0xFF8E8E93.toInt()
    val bg: Int get() = if (dark) 0xFF000000.toInt() else 0xFFF2F2F7.toInt()
    val cardBg: Int get() = if (dark) 0xFF1C1C1E.toInt() else 0xFFFFFFFF.toInt()
    val tx: Int get() = if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
    val sep: Int get() = if (dark) 0xFF38383A.toInt() else 0xFFE5E5EA.toInt()
    val segBg: Int get() = if (dark) 0xFF2C2C2E.toInt() else 0xFFE9E9EB.toInt()
    val segSel: Int get() = if (dark) 0xFF636366.toInt() else 0xFFFFFFFF.toInt()

    /** Chiều cao thanh nút nổi = đúng thanh "Đọc hết / Xoá tất cả" (46dp, đệm 4 nên mỗi ô cao 38dp). */
    val floatBarH: Int get() = px(46)

    /** Thanh nút nổi kiểu thanh Tab: thẻ bo tròn (viền sáng khi nền tối), đệm 4, đổ bóng 10, cao floatBarH. Đặt ở đáy FrameLayout. */
    fun floatBar(): android.widget.LinearLayout = android.widget.LinearLayout(ctx).apply {
        gravity = android.view.Gravity.CENTER; setPadding(px(4), px(4), px(4), px(4)); background = tabBarBg(); elevation = px(10).toFloat()
    }

    /**
     * Ô của thanh nổi: icon phẳng nét 1.8 cỡ 20 và nhãn 12.5 xếp ngang; thêm vào thanh với chiều cao MATCH để cao bằng ô "Xoá tất cả" (38dp).
     * solid = true: ô đặc màu bo tròn, icon và chữ trắng (nút chính, như tab đang chọn). Nhãn là con thứ hai của ô.
     */
    fun floatCell(iconRes: Int, label: String, color: Int, solid: Boolean = false, onClick: () -> Unit): android.widget.LinearLayout {
        val fg = if (solid) 0xFFFFFFFF.toInt() else color
        val ic = android.widget.ImageView(ctx).apply { setImageResource(iconRes); setColorFilter(fg) }
        val lb = android.widget.TextView(ctx).apply {
            text = label; textSize = 13f; setTextColor(fg); gravity = android.view.Gravity.CENTER; maxLines = 1
            setTypeface(null, android.graphics.Typeface.BOLD)   // chữ luôn đậm cho mọi nút trên thanh nổi
        }
        return android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER
            setPadding(px(8), 0, px(8), 0)
            if (solid) background = round(color, 18)
            addView(ic, android.widget.LinearLayout.LayoutParams(px(20), px(20)))
            addView(lb, android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(5) })
            setOnClickListener { v ->
                v.animate().cancel()
                v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70).withEndAction {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(android.view.animation.OvershootInterpolator(2.4f)).start()
                }.start()
                onClick()
            }
        }
    }

    fun round(color: Int, r: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = px(r).toFloat() }

    /** Màu nền dòng khi đang chạm (đặc, để khớp góc bo của thẻ). */
    val press: Int get() = if (dark) 0xFF2C2C2E.toInt() else 0xFFEDEDF2.toInt()

    /**
     * Nền thẻ nổi bo 24: pos 0 = thẻ một dòng (bo 4 góc), 1 = dòng đầu (bo trên), 2 = giữa (vuông), 3 = dòng cuối (bo dưới).
     * Có sẵn trạng thái chạm để hiệu ứng bấm không tràn ra khỏi góc bo.
     */
    fun card(pos: Int, selected: Boolean = false): Drawable {
        val r = px(CARD_R).toFloat()
        val t = if (pos == 0 || pos == 1) r else 0f
        val b = if (pos == 0 || pos == 3) r else 0f
        val radii = floatArrayOf(t, t, t, t, b, b, b, b)
        fun shape(c: Int) = GradientDrawable().apply { setColor(c); cornerRadii = radii }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(press))
            addState(intArrayOf(), shape(if (selected) selBg else cardBg))
        }
    }

    /** Nền dòng đang được chọn (khung hội thoại bên phải của máy gập đang mở đúng dòng này). */
    val selBg: Int get() = if (dark) 0xFF16314F.toInt() else 0xFFE1EEFF.toInt()

    /** Cửa sổ đủ rộng cho bố cục 2 khung (máy gập đã mở, máy tính bảng): từ 600dp. */
    val wide: Boolean get() = ctx.resources.configuration.screenWidthDp >= 600

    /**
     * Màn phụ (Cài đặt, Về ứng dụng, đọc / soạn thư) trên màn hình rộng: giữ nội dung ở giữa, rộng tối đa maxDp,
     * hai bên là nền trống, để chữ không bị kéo giãn cả màn hình. Màn hẹp (điện thoại, màn ngoài của máy gập) giữ nguyên.
     */
    fun centered(content: android.view.View, maxDp: Int): android.view.View {
        if (ctx.resources.configuration.screenWidthDp <= maxDp + 40) return content
        return android.widget.FrameLayout(ctx).apply {
            setBackgroundColor(bg)
            addView(content, android.widget.FrameLayout.LayoutParams(px(maxDp), android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.Gravity.CENTER_HORIZONTAL))
        }
    }

    /** Nền thanh tab nổi: thẻ bo tròn; ở giao diện tối có thêm viền trắng nhẹ cho dễ nhìn. */
    fun tabBarBg(): GradientDrawable = round(cardBg, 30).apply { if (dark) setStroke(Math.max(1, px(1)), 0x55FFFFFF) }

    /** Màu chữ / biểu tượng trên thanh tab: ở nền tối dùng màu sáng hơn để dễ đọc. */
    val tabGray: Int get() = if (dark) 0xFFD1D1D6.toInt() else gray
    val tabBlue: Int get() = if (dark) 0xFF64B5FF.toInt() else blue
    val tabRed: Int get() = if (dark) 0xFFFF7A72.toInt() else red

    fun circle(color: Int): GradientDrawable =
        GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
}

object Fmt {
    private fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    /** Hôm nay: giờ:phút. Hôm qua: "Hôm qua". Cũ hơn: ngày/tháng. */
    fun time(t: Long): String {
        val now = Calendar.getInstance()
        val c = Calendar.getInstance().apply { timeInMillis = t }
        if (sameDay(now, c)) return "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        val y = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        if (sameDay(y, c)) return "Hôm qua"
        return "%02d/%02d".format(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1)
    }

    private val marks = Regex("\\p{Mn}+")

    /** Bỏ dấu + chữ thường để tìm kiếm ("nguyen" khớp "Nguyễn"). */
    fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "").replace('đ', 'd')
}

object Perm {
    /** Quyền "Truy cập thông báo" đã được người dùng bật cho VietHub chưa. */
    fun enabled(ctx: Context): Boolean =
        Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
            ?.contains(ctx.packageName) == true
}

object Icons {
    private val cache = LruCache<String, Drawable>(100)

    fun get(ctx: Context, pkg: String): Drawable {
        val base = cache.get(pkg) ?: (if (pkg == Mail.PKG) ctx.getDrawable(R.drawable.ic_app_mail)!! else try {
            ctx.packageManager.getApplicationIcon(pkg)
        } catch (e: Exception) {
            ctx.packageManager.defaultActivityIcon
        }).also { cache.put(pkg, it) }
        // mỗi ImageView một bản riêng để không lệch kích thước
        return base.constantState?.newDrawable(ctx.resources)?.mutate() ?: base
    }
}
