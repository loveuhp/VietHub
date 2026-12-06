package com.vikey.hub

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.util.LruCache
import java.text.Normalizer
import java.util.Calendar

/** Màu và hàm dựng giao diện dùng chung (kiểu iOS, sáng / tối). */
class Ui(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("hub", Context.MODE_PRIVATE)
    private val d = ctx.resources.displayMetrics.density
    fun px(v: Int) = (v * d).toInt()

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

    fun round(color: Int, r: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = px(r).toFloat() }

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
        val base = cache.get(pkg) ?: (try {
            ctx.packageManager.getApplicationIcon(pkg)
        } catch (e: Exception) {
            ctx.packageManager.defaultActivityIcon
        }).also { cache.put(pkg, it) }
        // mỗi ImageView một bản riêng để không lệch kích thước
        return base.constantState?.newDrawable(ctx.resources)?.mutate() ?: base
    }
}
