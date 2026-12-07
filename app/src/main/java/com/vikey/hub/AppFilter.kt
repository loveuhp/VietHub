package com.vikey.hub

import android.app.Notification
import android.content.Context

/**
 * Quyết định ứng dụng nào được gom thông báo.
 * Tạm thời KHÔNG cho chọn từng ứng dụng: chỉ gom một nhóm cố định các ứng dụng cơ bản:
 *  - Điện thoại: Cuộc gọi, Tin nhắn (SMS);
 *  - Mạng xã hội: Facebook, TikTok;
 *  - OTT: Zalo, Messenger, Telegram;
 *  - Email: Gmail, Outlook, Yahoo Mail, Edison Mail, Samsung Email... (và mọi thông báo thuộc loại "email").
 */
object AppFilter {
    /** Tên nhóm để hiện trong Cài đặt. */
    val GROUPS = listOf(
        "Điện thoại" to "Cuộc gọi, Tin nhắn",
        "Mạng xã hội" to "Facebook, TikTok",
        "OTT" to "Zalo, Messenger, Telegram",
        "Email" to "Gmail, Outlook, Yahoo Mail, Edison Mail và các ứng dụng email khác"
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
        "com.readdle.spark", "com.my.mail", "me.bluemail.mail", "com.tencent.androidqqmail",
        "com.easilydo.mail"   // Edison Mail
    )

    private val prefixes = listOf("org.telegram", "com.zing.zalo", "com.android.email", "com.samsung.android.email")

    /** Tên gói của ứng dụng điện thoại / tin nhắn mỗi hãng một khác: nhận theo từ khoá trong tên gói. */
    private val phoneWords = listOf("dialer", "incallui", "telecom", "telephony", "com.android.phone", ".mms", "messaging",
        "hihonor", "contacts")   // Honor / Huawei: com.hihonor.*, com.android.contacts

    /** Ứng dụng đã học được từ thông báo cuộc gọi (category call / missed_call) của máy này. */
    @Volatile private var learned: Set<String>? = null

    private fun learnedSet(ctx: Context): Set<String> =
        learned ?: ctx.getSharedPreferences("hub", Context.MODE_PRIVATE).getStringSet("learnedCallPkgs", emptySet())!!.toSet().also { learned = it }

    private fun isCallCategory(c: String?) = c == "call" || c == "missed_call" || c == "missed call"

    private fun byPackage(pkg: String) = pkg in exact || prefixes.any { pkg.startsWith(it) } || phoneWords.any { pkg.contains(it) }

    fun allows(pkg: String, category: String? = null): Boolean {
        if (category == Notification.CATEGORY_EMAIL) return true
        return byPackage(pkg)
    }

    fun allows(ctx: Context, pkg: String, category: String? = null): Boolean =
        allows(pkg, category) || isCallCategory(category) || pkg in learnedSet(ctx)

    /** Dùng khi gom thông báo. Thông báo cuộc gọi của ứng dụng lạ (hãng máy khác) được nhận và nhớ lại tên gói. */
    fun gathers(ctx: Context, pkg: String, category: String? = null): Boolean {
        if (allows(pkg, category)) return true
        if (isCallCategory(category)) {
            val set = learnedSet(ctx)
            if (pkg !in set) {
                val n = set + pkg
                learned = n
                ctx.getSharedPreferences("hub", Context.MODE_PRIVATE).edit().putStringSet("learnedCallPkgs", n).apply()
            }
            return true
        }
        return pkg in learnedSet(ctx)
    }

    /** Dùng khi hiện danh sách / đếm chưa đọc (thông báo cũ của ứng dụng đã bỏ không còn hiện). */
    fun shows(ctx: Context, pkg: String) = byPackage(pkg) || pkg == "com.vikey.hub" || pkg in learnedSet(ctx)
}
