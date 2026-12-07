package com.vikey.hub

import android.app.Notification
import android.content.Context

/**
 * Quyết định ứng dụng nào được gom thông báo.
 * Tạm thời KHÔNG cho chọn từng ứng dụng: chỉ gom một nhóm cố định các ứng dụng cơ bản:
 *  - Điện thoại: Cuộc gọi, Tin nhắn (SMS);
 *  - Mạng xã hội: Facebook, TikTok;
 *  - OTT: Zalo, Messenger, Telegram;
 *  - Email: Gmail, Outlook, Yahoo Mail, Samsung Email... (và mọi thông báo thuộc loại "email").
 */
object AppFilter {
    /** Tên nhóm để hiện trong Cài đặt. */
    val GROUPS = listOf(
        "Điện thoại" to "Cuộc gọi, Tin nhắn",
        "Mạng xã hội" to "Facebook, TikTok",
        "OTT" to "Zalo, Messenger, Telegram",
        "Email" to "Gmail, Outlook, Yahoo Mail và các ứng dụng email khác"
    )

    private val exact = setOf(
        // Cuộc gọi
        "com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer",
        "com.samsung.android.incallui", "com.android.incallui", "com.android.server.telecom",
        "com.android.phone", "com.android.contacts", "com.samsung.android.app.telephonyui",
        "com.oneplus.dialer", "com.coloros.dialer", "com.oplus.dialer", "com.vivo.dialer",
        // Tin nhắn SMS
        "com.google.android.apps.messaging", "com.android.mms", "com.android.messaging",
        "com.samsung.android.messaging", "com.oneplus.mms", "com.coloros.mms", "com.oplus.mms",
        // Facebook, Messenger
        "com.facebook.katana", "com.facebook.lite", "com.facebook.orca", "com.facebook.mlite",
        // TikTok
        "com.zhiliaoapp.musically", "com.zhiliaoapp.musically.go", "com.ss.android.ugc.trill",
        // Zalo
        "com.zing.zalo",
        // Email
        "com.google.android.gm", "com.google.android.gm.lite", "com.microsoft.office.outlook",
        "com.yahoo.mobile.client.android.mail", "com.samsung.android.email.provider", "com.android.email",
        "com.fsck.k9", "com.fsck.k9.material", "net.thunderbird.android", "ch.protonmail.android",
        "com.readdle.spark", "com.my.mail", "me.bluemail.mail", "com.tencent.androidqqmail"
    )

    private val prefixes = listOf("org.telegram", "com.zing.zalo", "com.android.email", "com.samsung.android.email")

    fun allows(pkg: String, category: String? = null): Boolean {
        if (category == Notification.CATEGORY_EMAIL) return true
        return pkg in exact || prefixes.any { pkg.startsWith(it) }
    }

    fun allows(ctx: Context, pkg: String, category: String? = null) = allows(pkg, category)

    /** Dùng khi gom thông báo. */
    fun gathers(ctx: Context, pkg: String, category: String? = null) = allows(pkg, category)

    /** Dùng khi hiện danh sách / đếm chưa đọc (thông báo cũ của ứng dụng đã bỏ không còn hiện). */
    fun shows(pkg: String) = allows(pkg, null) || pkg == "com.vikey.hub"
}
