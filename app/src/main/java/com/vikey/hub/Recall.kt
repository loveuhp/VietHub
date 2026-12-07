package com.vikey.hub

/**
 * Nhận diện thông báo "người gửi đã thu hồi tin nhắn" (Zalo, Messenger...).
 * Chỉ khớp khi CẢ câu là câu báo thu hồi (kèm tối đa một cái tên phía trước), nên tin nhắn thật có nhắc tới
 * "thu hồi" vẫn được giữ nguyên.
 */
object Recall {
    /** 0 = không phải; 1 = người khác thu hồi tin của họ; 2 = chính bạn thu hồi tin của bạn. */
    fun kind(text: String): Int {
        val f = Fmt.fold(text).trim().trim { !it.isLetterOrDigit() }.replace(Regex("\\s+"), " ")
        if (f.isEmpty() || f.length > 90) return 0
        if (own.any { it.matches(f) }) return 2
        if (other.any { it.matches(f) }) return 1
        return 0
    }

    private val own = listOf(
        Regex("""ban da (?:thu hoi|go|xoa) (?:mot )?tin nhan(?: nay)?"""),
        Regex("""you (?:unsent|removed|deleted) (?:a|this) message""")
    )

    private val other = listOf(
        Regex("""(?:.{1,60} )?da (?:thu hoi|go|xoa) (?:mot )?tin nhan(?: nay)?"""),
        Regex("""tin nhan (?:nay )?da (?:duoc |bi )?(?:thu hoi|go|xoa)"""),
        Regex("""(?:.{1,60} )?(?:unsent|removed|deleted) (?:a|this) message"""),
        Regex("""(?:this )?message (?:was|has been) (?:unsent|removed|deleted)""")
    )
}
