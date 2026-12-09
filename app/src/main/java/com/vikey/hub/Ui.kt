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

    companion object { const val CARD_R = 24 }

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

    /**
     * Nút hành động dùng chung (Quay lại, Huỷ, Trả lời, Chuyển tiếp, Gửi): viên thuốc bo tròn, chữ trắng đậm,
     * nền đổ gradient sáng trên → đậm dưới, viền sáng mảnh và đổ bóng nhẹ cho đồng bộ kiểu 3D bóng.
     */
    fun actionBtn(text: String, color: Int): android.widget.TextView = android.widget.TextView(ctx).apply {
        this.text = text; textSize = 14.5f; setTextColor(0xFFFFFFFF.toInt()); setTypeface(null, android.graphics.Typeface.BOLD)
        gravity = android.view.Gravity.CENTER; maxLines = 1
        setPadding(px(13), px(8), px(13), px(8))
        val top = android.graphics.Color.rgb(
            (android.graphics.Color.red(color) + (255 - android.graphics.Color.red(color)) * 0.28f).toInt(),
            (android.graphics.Color.green(color) + (255 - android.graphics.Color.green(color)) * 0.28f).toInt(),
            (android.graphics.Color.blue(color) + (255 - android.graphics.Color.blue(color)) * 0.28f).toInt())
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, color)).apply {
            cornerRadius = px(16).toFloat(); setStroke(maxOf(1, px(1)), 0x59FFFFFF)
        }
        elevation = px(2).toFloat()
    }

    fun round(color: Int, r: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = px(r).toFloat() }

    /** Màu nền dòng khi đang chạm (đặc, để khớp góc bo của thẻ). */
    val press: Int get() = if (dark) 0xFF2C2C2E.toInt() else 0xFFEDEDF2.toInt()

    /**
     * Nền thẻ nổi bo 24: pos 0 = thẻ một dòng (bo 4 góc), 1 = dòng đầu (bo trên), 2 = giữa (vuông), 3 = dòng cuối (bo dưới).
     * Có sẵn trạng thái chạm để hiệu ứng bấm không tràn ra khỏi góc bo.
     */
    fun card(pos: Int): Drawable {
        val r = px(CARD_R).toFloat()
        val t = if (pos == 0 || pos == 1) r else 0f
        val b = if (pos == 0 || pos == 3) r else 0f
        val radii = floatArrayOf(t, t, t, t, b, b, b, b)
        fun shape(c: Int) = GradientDrawable().apply { setColor(c); cornerRadii = radii }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(press))
            addState(intArrayOf(), shape(cardBg))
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
