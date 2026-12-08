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

    /** "nhỡ" + "cuộc gọi" theo bất kỳ thứ tự (Honor/Huawei: "1 cuộc gọi nhỡ", "Nhỡ cuộc gọi", "Bạn bị nhỡ cuộc gọi"...). */
    private val missedLoose = Regex("(\\bnho\\b.{0,14}\\bgoi\\b)|(\\bgoi\\b.{0,14}\\bnho\\b)|(missed.{0,10}call)|(unanswered)")

    fun missed(s: String): Boolean {
        if (hit(s, missed)) return true
        val f = norm(s)
        return f.length <= 60 && missedLoose.containsMatchIn(f)
    }

    /** Dấu hiệu nhận diện người gọi: số điện thoại (9 số cuối) và các dòng không phải mẫu cuộc gọi (tên người gọi). */
    fun identity(title: String, text: String): Set<String> {
        val out = HashSet<String>()
        for (part in listOf(title, text)) {
            number(part)?.let { out.add("#" + it.filter { c -> c.isDigit() }.takeLast(9)) }
            for (line in part.lines()) {
                val f = Fmt.fold(line).trim()
                if (f.length < 2 || f.all { !it.isLetter() } || isCallText(line) || missed(line)) continue
                out.add(f)
            }
        }
        return out
    }

    fun ringing(title: String, text: String) = hit(title, incoming) || hit(text, incoming)

    /** Là thông báo cuộc gọi: theo loại hệ thống (call / missed_call) hoặc nội dung ngắn đúng mẫu. */
    fun isCall(category: String?, title: String, text: String): Boolean =
        category == "call" || category == "missed_call" || category == "missed call" ||
            missed(title) || missed(text) ||
            hit(title, missed + incoming + other) || hit(text, missed + incoming + other)

    fun isCallText(text: String) = missed(text) || hit(text, missed + incoming + other)

    private val phone = Regex("\\+?\\d[\\d .\\-()]{6,16}\\d")

    /** Số điện thoại trong thông báo (cuộc gọi nhỡ của ứng dụng gọi điện thường ghi số), null nếu không có. */
    fun number(s: String): String? {
        val m = phone.find(s)?.value ?: return null
        val d = m.filter { it.isDigit() || it == '+' }
        return if (d.count { it.isDigit() } >= 8) d else null
    }
}
