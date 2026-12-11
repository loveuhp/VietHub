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
        "com.zing.zalo"
    )

    /** Ứng dụng email: chỉ báo thư MỚI (bỏ thông báo "đã gửi", "đang gửi"...). */
    private val emailPkgs = setOf(
        "com.google.android.gm", "com.google.android.gm.lite", "com.microsoft.office.outlook",
        "com.yahoo.mobile.client.android.mail", "com.samsung.android.email.provider", "com.android.email",
        "com.fsck.k9", "com.fsck.k9.material", "net.thunderbird.android", "ch.protonmail.android",
        "com.readdle.spark", "com.my.mail", "me.bluemail.mail", "com.tencent.androidqqmail",
        "com.easilydo.mail"   // Edison Mail
    )

    private val nonAlnum = Regex("[^a-z0-9]+")
    private val prefixes = listOf("org.telegram", "com.zing.zalo", "com.android.email", "com.samsung.android.email")

    private fun isEmailPkg(pkg: String) = pkg in emailPkgs || pkg.startsWith("com.android.email") || pkg.startsWith("com.samsung.android.email")

    /** Loại thông báo trạng thái của ứng dụng email (không phải thư mới). */
    private val mailNoiseCategories = setOf(
        Notification.CATEGORY_STATUS, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE,
        Notification.CATEGORY_ERROR, Notification.CATEGORY_SYSTEM, Notification.CATEGORY_TRANSPORT
    )

    /** Cả câu (đã bỏ dấu, chữ thường, bỏ dấu câu) trùng một trong các câu này thì là thông báo gửi thư, không phải thư mới. */
    private val sendPhrases = setOf(
        "da gui", "da gui email", "da gui thu", "da gui mail", "da gui tin nhan", "da gui thanh cong",
        "da gui email thanh cong", "da gui thu thanh cong", "gui thanh cong", "gui email thanh cong", "gui thu thanh cong",
        "dang gui", "dang gui email", "dang gui thu", "dang gui tin nhan",
        "gui that bai", "gui khong thanh cong", "khong gui duoc", "khong gui duoc email", "khong gui duoc thu",
        "sent", "message sent", "email sent", "mail sent", "e mail sent", "sent message", "sent successfully",
        "email sent successfully", "message sent successfully", "mail sent successfully",
        "your message has been sent", "your message was sent", "your email has been sent", "your email was sent",
        "sending", "sending email", "sending message", "sending mail",
        "send failed", "failed to send", "message not sent", "email not sent", "could not send", "couldn t send", "unable to send",
        "undo send", "message queued", "email queued"
    )

    private fun norm(s: String) =
        Fmt.fold(s).replace(nonAlnum, " ").trim()

    /**
     * Thông báo của ứng dụng email nhưng không phải thư mới (đã gửi / đang gửi / gửi lỗi, trạng thái đồng bộ...): bỏ qua.
     * Chỉ so khớp CẢ CÂU nên thư thật có tiêu đề như "Đã gửi hợp đồng" vẫn được giữ.
     */
    fun isMailNoise(pkg: String, category: String?, title: String, text: String): Boolean {
        if (!(category == Notification.CATEGORY_EMAIL || isEmailPkg(pkg))) return false
        if (category in mailNoiseCategories) return true
        return norm(title) in sendPhrases || norm(text) in sendPhrases
    }

    /** Tên gói của ứng dụng điện thoại / tin nhắn mỗi hãng một khác: nhận theo từ khoá trong tên gói. */
    private val phoneWords = listOf("dialer", "incallui", "telecom", "telephony", "com.android.phone", ".mms", "messaging",
        "hihonor", "contacts")   // Honor / Huawei: com.hihonor.*, com.android.contacts

    /** Ứng dụng đã học được từ thông báo cuộc gọi (category call / missed_call) của máy này. */
    @Volatile private var learned: Set<String>? = null

    private fun learnedSet(ctx: Context): Set<String> =
        learned ?: ctx.getSharedPreferences("hub", Context.MODE_PRIVATE).getStringSet("learnedCallPkgs", emptySet())!!.toSet().also { learned = it }

    private fun isCallCategory(c: String?) = c == "call" || c == "missed_call" || c == "missed call"

    private fun byPackage(pkg: String) = pkg in exact || pkg in emailPkgs || prefixes.any { pkg.startsWith(it) } || phoneWords.any { pkg.contains(it) }

    fun allows(pkg: String, category: String? = null): Boolean {
        if (category == Notification.CATEGORY_EMAIL) return true
        return byPackage(pkg)
    }

    /** Ứng dụng người dùng đã loại trừ (giữ lâu tên ứng dụng > Ngừng nhận thông báo). */
    fun muted(ctx: Context): Set<String> =
        ctx.getSharedPreferences("hub", Context.MODE_PRIVATE).getStringSet("mutedApps", emptySet()) ?: emptySet()

    fun setMuted(ctx: Context, pkg: String, on: Boolean) {
        val p = ctx.getSharedPreferences("hub", Context.MODE_PRIVATE)
        val set = HashSet(p.getStringSet("mutedApps", emptySet()) ?: emptySet())
        if (on) set.add(pkg) else set.remove(pkg)
        p.edit().putStringSet("mutedApps", set).apply()
    }

    fun allows(ctx: Context, pkg: String, category: String? = null): Boolean =
        pkg !in muted(ctx) && allows(pkg, category) || isCallCategory(category) || pkg in learnedSet(ctx)

    /** Dùng khi gom thông báo. Thông báo cuộc gọi của ứng dụng lạ (hãng máy khác) được nhận và nhớ lại tên gói. */
    fun gathers(ctx: Context, pkg: String, category: String? = null): Boolean {
        if (pkg in muted(ctx)) return false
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
    fun shows(ctx: Context, pkg: String) = pkg !in muted(ctx) && byPackage(pkg) || pkg == "com.vikey.hub" || pkg == Mail.PKG || pkg in learnedSet(ctx)
}
