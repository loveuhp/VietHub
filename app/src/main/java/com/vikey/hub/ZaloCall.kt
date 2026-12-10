package com.vikey.hub

import java.text.Normalizer

/**
 * Cuộc gọi thoại / video (nhỡ hoặc đến) của Zalo thường có tiêu đề chung (\"Zalo\", \"Cuộc gọi nhỡ\"...) với tên người gọi nằm trong nội dung,
 * nên mọi cuộc gọi rơi vào một cuộc trò chuyện chung. Từ 1.104 tách tên người gọi ra làm tiêu đề để cuộc gọi nằm đúng
 * cuộc hội thoại của người đó (cùng chỗ với tin nhắn của họ); cuộc gọi nhỡ đổi thành dòng gọn \"Cuộc gọi thoại nhỡ\" / \"Cuộc gọi video nhỡ\" và hiện màu đỏ.
 */
object ZaloCall {
    private val from = Regex("""(?iu)(?:cuộc gọi|gọi|nhỡ|missed|call)[^:\n]*?\s(?:từ|của|from)\s+(.{1,60})$""")
    private val who = Regex("""(?iu)^(.{1,60}?)\s+(?:đã\s+|vừa\s+|đang\s+)?(?:gọi|bỏ lỡ|missed|called|calling)\b""")

    // "Tên: [Cuộc gọi video nhỡ]" / "Tên - Cuộc gọi nhỡ"
    private val colon = Regex("""(?iu)^(.{1,60}?)\s*[:\-–]\s*[\[(]?\s*(?:cuộc gọi|gọi nhỡ|nhỡ cuộc gọi|missed)""")

    /** Chuỗi có vẻ là tên người thật: không chứa ngoặc, không phải cụm từ cuộc gọi. */
    private fun plausible(n: String): Boolean {
        if (n.isEmpty() || n.length > 60 || n.any { it == '[' || it == ']' || it == '(' || it == ')' }) return false
        val f = Fmt.fold(n)
        if (f == "ban" || f.startsWith("ban ") || f == "cuoc" || f.startsWith("cuoc ") || f.startsWith("goi ")) return false
        return !generic(n)
    }

    private fun clean(s: String) = s.trim().trim('"', '“', '”', '\'', '‘', '’', '.', ',', ':', '!').trim()

    private fun generic(line: String): Boolean {
        val f = Fmt.fold(line.trim())
        return f.isEmpty() || f == "zalo" || f == "nhat ky" || Calls.isCallText(line) || Calls.missed(line)
    }

    /** Trả về (tiêu đề mới, nội dung mới) cho cuộc gọi Zalo; null nếu không phải cuộc gọi Zalo hoặc không tìm được tên người gọi. */
    fun normalize(pkg: String, category: String?, title: String, text: String): Pair<String, String>? {
        if (!pkg.startsWith("com.zing.zalo")) return null
        if (!Calls.isCall(category, title, text)) return null
        val lines = (title.lines() + text.lines()).map { Normalizer.normalize(it, Normalizer.Form.NFC).trim() }.filter { it.isNotEmpty() }
        var name: String? = null
        for (l in lines) { from.find(l)?.let { m -> clean(m.groupValues[1]).takeIf { plausible(it) }?.let { name = it } }; if (name != null) break }
        if (name == null) for (l in lines) {
            if (!Calls.isCallText(l) && !Calls.missed(l)) continue
            colon.find(l)?.let { m -> clean(m.groupValues[1]).takeIf { plausible(it) }?.let { name = it } }
            if (name == null) who.find(l)?.let { m -> clean(m.groupValues[1]).takeIf { plausible(it) }?.let { name = it } }
            if (name != null) break
        }
        if (name == null) name = lines.firstOrNull { plausible(clean(it)) }?.let { clean(it) }
        val n = name?.takeIf { plausible(it) } ?: return null
        val all = Fmt.fold(lines.joinToString(" "))
        val missed = lines.any { Calls.missed(it) }
        val newText = if (missed) when {
            all.contains("video") -> "Cuộc gọi video nhỡ"
            all.contains("thoai") || all.contains("voice") -> "Cuộc gọi thoại nhỡ"
            else -> "Cuộc gọi nhỡ"
        } else text.trim().ifBlank { title.trim() }
        return n to newText
    }
}
