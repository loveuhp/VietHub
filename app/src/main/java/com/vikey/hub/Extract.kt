package com.vikey.hub

/**
 * Trích những thứ bấm được ngay trong nội dung tin: số điện thoại, đường link, email, mã OTP, địa chỉ.
 * Chỉ đọc đoạn chữ VietHub đã có sẵn, không cần quyền nào thêm.
 */
object Extract {
    enum class Kind { PHONE, LINK, EMAIL, OTP, ADDRESS }

    class Hit(val kind: Kind, /** Giá trị dùng để thao tác (số đã bỏ khoảng trắng, link đầy đủ...). */ val value: String, /** Chữ hiện trên nút. */ val label: String)

    private const val MAX = 4

    private val link = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"']+|(?<![@\w.-])[a-z0-9][a-z0-9-]*(?:\.[a-z0-9-]+)*\.(?:com|vn|me|net|org|io|app|link|ly|gl)(?:/[^\s<>"']*)?(?![\w@-])""")
    private val email = Regex("""(?i)[a-z0-9._%+\-]+@[a-z0-9.\-]+\.[a-z]{2,}""")
    private val phone = Regex("""(?<![\d+])(?:\+\d{1,3}|0)(?:[ .\-]?\(?\d\)?){8,10}(?!\d)""")
    private val hotline = Regex("""(?<!\d)1[89]00[ .\-]?\d{4,6}(?!\d)""")
    private val otpWord = Regex("""otp|ma xac (?:thuc|minh|nhan)|ma kich hoat|ma dang nhap|ma bao mat|mat khau dung mot lan|verification|verify|security code|login code|one.?time|\bcode\b|\bpin\b""")
    private val otpNum = Regex("""(?<![\d.,])\d{4,8}(?![\d.,])""")
    private val addr = Regex("""(?i)(?:địa chỉ|dia chi|đ/c|đc|address)\s*[:：\-]\s*([^\n]{8,140})""")

    private fun trimEnd(s: String) = s.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '"', '\'')

    /** Tối đa 4 mục, theo thứ tự: mã OTP, số điện thoại, link, email, địa chỉ. Không trùng nhau. */
    fun find(text: String): List<Hit> {
        if (text.isBlank() || text.length > 4000) return emptyList()
        val out = ArrayList<Hit>()
        val seen = HashSet<String>()
        fun add(k: Kind, v: String, l: String) { if (out.size < MAX && seen.add(k.name + v)) out.add(Hit(k, v, l)) }

        // số điện thoại tìm trước để mã OTP không nhặt nhầm một đoạn của số điện thoại
        val phones = ArrayList<Pair<String, String>>()
        val phoneSpans = ArrayList<IntRange>()
        for (m in phone.findAll(text)) {
            val d = m.value.filter { it.isDigit() || it == '+' }
            if (d.count { it.isDigit() } in 9..13) { phones.add(Pair(d, m.value.trim())); phoneSpans.add(m.range) }
        }
        for (m in hotline.findAll(text)) { phones.add(Pair(m.value.filter { it.isDigit() }, m.value.trim())); phoneSpans.add(m.range) }

        // OTP: chỉ khi trong tin có từ khoá (mã xác thực, OTP, code...) để khỏi nhầm với số bất kỳ
        if (otpWord.containsMatchIn(Fmt.fold(text))) {
            otpNum.findAll(text).firstOrNull { m -> phoneSpans.none { it.first <= m.range.last && m.range.first <= it.last } }
                ?.value?.let { add(Kind.OTP, it, it) }
        }
        for ((v, l) in phones) add(Kind.PHONE, v, l)
        val emailSpans = email.findAll(text).map { it.range }.toList()
        for (m in link.findAll(text)) {
            // domain nằm trong email hoặc là một phần của số điện thoại thì bỏ
            if (emailSpans.any { it.first <= m.range.first && m.range.last <= it.last }) continue
            val raw = trimEnd(m.value)
            if (raw.length < 5) continue
            val url = if (raw.startsWith("http", true)) raw else "https://$raw"
            add(Kind.LINK, url, raw.removePrefix("https://").removePrefix("http://").let { if (it.length > 32) it.take(31) + "…" else it })
        }
        for (m in email.findAll(text)) add(Kind.EMAIL, m.value, m.value)
        addr.find(text)?.groupValues?.get(1)?.trim()?.let { a ->
            add(Kind.ADDRESS, a, if (a.length > 28) a.take(27) + "…" else a)
        }
        return out
    }

    fun icon(k: Kind) = when (k) {
        Kind.PHONE -> "📞"; Kind.LINK -> "🔗"; Kind.EMAIL -> "✉️"; Kind.OTP -> "🔑"; Kind.ADDRESS -> "📍"
    }
}
