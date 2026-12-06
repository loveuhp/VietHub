package com.vikey.hub

import android.content.Context

/**
 * Quyết định ứng dụng nào được gom thông báo.
 *  - Chế độ "tất cả" (mặc định): gom mọi ứng dụng, trừ danh sách "blocked".
 *  - Chế độ "chỉ ứng dụng đã chọn": chỉ gom ứng dụng nằm trong danh sách "allowed".
 * Hai danh sách được giữ riêng nên đổi qua lại giữa hai chế độ không làm mất lựa chọn.
 */
object AppFilter {
    private fun p(ctx: Context) = ctx.getSharedPreferences("hub", Context.MODE_PRIVATE)

    fun onlySelected(ctx: Context) = p(ctx).getBoolean("onlySelected", false)

    fun allows(ctx: Context, pkg: String): Boolean {
        val p = p(ctx)
        return if (p.getBoolean("onlySelected", false)) p.getStringSet("allowed", null)?.contains(pkg) == true
        else p.getStringSet("blocked", null)?.contains(pkg) != true
    }

    fun setAllowed(ctx: Context, pkg: String, on: Boolean) = setMany(ctx, listOf(pkg), on)

    fun setMany(ctx: Context, pkgs: Collection<String>, on: Boolean) {
        val p = p(ctx)
        val key = if (onlySelected(ctx)) "allowed" else "blocked"
        val s = HashSet(p.getStringSet(key, emptySet()) ?: emptySet())
        // "allowed": bật = thêm vào danh sách. "blocked": bật = gỡ khỏi danh sách.
        val add = if (key == "allowed") on else !on
        if (add) s.addAll(pkgs) else s.removeAll(pkgs.toSet())
        p.edit().putStringSet(key, s).apply()
    }

    /** Đổi chế độ. Lần đầu sang "chỉ ứng dụng đã chọn": lấy sẵn các ứng dụng đang được gom làm lựa chọn ban đầu. */
    fun setMode(ctx: Context, only: Boolean) {
        val p = p(ctx)
        if (only && (p.getStringSet("allowed", null)?.isEmpty() != false)) {
            val blocked = p.getStringSet("blocked", null) ?: emptySet()
            val seed = HashSet<String>()
            for (n in NotifStore.snapshot(ctx)) if (n.pkg !in blocked) seed.add(n.pkg)
            p.edit().putStringSet("allowed", seed).apply()
        }
        p.edit().putBoolean("onlySelected", only).apply()
    }
}
