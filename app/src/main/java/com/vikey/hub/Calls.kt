package com.vikey.hub

/** Nhận diện thông báo cuộc gọi (nhỡ / đến) của điện thoại, Zalo, Messenger, Telegram... theo loại thông báo và nội dung. */
object Calls {
    private val missed = listOf("cuoc goi nho", "goi nho", "bo lo cuoc goi", "missed call", "missed voice", "missed video", "missed audio")
    private val incoming = listOf("cuoc goi den", "goi den cho ban", "incoming call", "incoming voice", "incoming video", "is calling", "calling you", "dang goi cho ban")
    private val other = listOf("cuoc goi thoai", "cuoc goi video", "voice call", "video call", "cuoc goi")

    private fun norm(s: String) = Fmt.fold(s).trim().trimStart { !it.isLetterOrDigit() }

    /** Khớp khi dòng bắt đầu bằng mẫu, hoặc dòng ngắn có chứa mẫu (tránh nhầm tin nhắn dài có nhắc tới "cuộc gọi"). */
    private fun hit(s: String, pats: List<String>): Boolean {
        val f = norm(s)
        if (f.isEmpty()) return false
        return pats.any { f.startsWith(it) } || (f.length <= 40 && pats.any { f.contains(it) })
    }

    fun missed(s: String) = hit(s, missed)

    fun ringing(title: String, text: String) = hit(title, incoming) || hit(text, incoming)

    /** Là thông báo cuộc gọi: theo loại hệ thống (call / missed_call) hoặc nội dung ngắn đúng mẫu. */
    fun isCall(category: String?, title: String, text: String): Boolean =
        category == "call" || category == "missed_call" ||
            hit(title, missed + incoming + other) || hit(text, missed + incoming + other)

    fun isCallText(text: String) = hit(text, missed + incoming + other)

    private val phone = Regex("\\+?\\d[\\d .\\-()]{6,16}\\d")

    /** Số điện thoại trong thông báo (cuộc gọi nhỡ của ứng dụng gọi điện thường ghi số), null nếu không có. */
    fun number(s: String): String? {
        val m = phone.find(s)?.value ?: return null
        val d = m.filter { it.isDigit() || it == '+' }
        return if (d.count { it.isDigit() } >= 8) d else null
    }
}
