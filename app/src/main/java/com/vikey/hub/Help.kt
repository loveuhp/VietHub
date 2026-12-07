package com.vikey.hub

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast

/** Giải thích các tình huống do chính Android quyết định, không phải lỗi của VietHub. */
object Help {
    const val ADB_CMD = "adb shell cmd appops set --user 0 com.vikey.hub RECEIVE_SENSITIVE_NOTIFICATIONS allow"

    /**
     * Android 15+ thay nội dung thông báo có mã xác thực (OTP) / dữ liệu nhạy cảm bằng một dòng
     * kiểu "Sensitive notification content hidden" trước khi đưa cho ứng dụng đọc thông báo.
     */
    /** VietHub đã được miễn tối ưu pin (không bị hệ thống tắt ngầm) chưa. */
    fun batteryUnrestricted(ctx: Context): Boolean = try {
        (ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
    } catch (e: Exception) { false }

    /**
     * VietHub có được thấy nội dung nhạy cảm (OTP) không: true = thấy, false = bị ẩn, null = không xác định.
     * Android dưới 15 không có cơ chế ẩn nên luôn là true.
     */
    fun sensitiveVisible(ctx: Context): Boolean? {
        if (android.os.Build.VERSION.SDK_INT < 35) return true
        return try {
            val ao = ctx.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
            @Suppress("DEPRECATION")
            ao.checkOpNoThrow("android:receive_sensitive_notifications", android.os.Process.myUid(), ctx.packageName) ==
                android.app.AppOpsManager.MODE_ALLOWED
        } catch (e: Exception) { null }
    }

    fun looksRedacted(title: String, text: String): Boolean {
        val s = Fmt.fold("$title $text")
        if (s.length > 120) return false
        return s.contains("sensitive notification") ||
            (s.contains("nhay cam") && (s.contains("bi an") || s.contains("da an") || s.contains("an noi dung") || s.contains("hidden")))
    }

    fun showSensitive(act: Activity, dark: Boolean) {
        val theme = if (dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT
        AlertDialog.Builder(act, theme).setTitle("Vì sao nội dung bị ẩn?")
            .setMessage(
                "Từ Android 15, hệ thống tự nhận ra thông báo chứa mã xác thực (OTP) hoặc dữ liệu nhạy cảm " +
                "và thay nội dung bằng dòng “nội dung nhạy cảm bị ẩn” trước khi đưa cho các ứng dụng đọc thông báo, " +
                "kể cả VietHub. Đây là cơ chế bảo mật của Android để mã đăng nhập không bị ứng dụng lạ đọc được. " +
                "Không phải lỗi của VietHub, và VietHub không thấy được nội dung gốc.\n\n" +
                "Cách xem mã: chạm “Mở ứng dụng” để mở thẳng ứng dụng nhận tin (Tin nhắn, ngân hàng…).\n\n" +
                "Nếu bạn tin tưởng VietHub và muốn nó thấy được nội dung này, có hai cách (làm giảm mức bảo vệ OTP):\n" +
                "• Vào Cài đặt > Thông báo, tắt “Thông báo nâng cao” (tên có thể khác tuỳ hãng máy).\n" +
                "• Hoặc cấp quyền từ máy tính bằng ADB:\n$ADB_CMD"
            )
            .setPositiveButton("Đóng", null)
            .setNeutralButton("Sao chép lệnh ADB") { _, _ ->
                val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("adb", ADB_CMD))
                Toast.makeText(act, "Đã sao chép lệnh", Toast.LENGTH_SHORT).show()
            }
            .show()
    }
}
