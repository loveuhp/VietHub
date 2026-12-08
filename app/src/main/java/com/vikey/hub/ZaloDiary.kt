package com.vikey.hub

import java.text.Normalizer

/**
 * Thông báo nhật ký của Zalo (ai đó đăng bài, bình luận, thích...) có tiêu đề chung là "Zalo", tên người nằm trong nội dung
 * ("Nguyễn A đã đăng ... nhật ký"). Nếu để nguyên, mọi thông báo nhật ký rơi vào một cuộc trò chuyện tên "Zalo".
 * Ở đây tách tên người ra để mỗi người một cuộc trò chuyện riêng, tên "Tên · Nhật ký" (không lẫn với chat thường của người đó).
 * Không nhận ra được tên thì trả lại tiêu đề cũ, nên mẫu câu lạ chỉ rơi về nhóm "Zalo" như trước, không mất tin.
 */
object ZaloDiary {
    const val SUFFIX = " · Nhật ký"

    private val prefix = Regex("""(?iu)^(?:nhật ký|zalo)\s*[:\-–]\s*""")
    private val verb = Regex(
        """(?iu)^(.{1,60}?)\s+(?:(?:đã|vừa|mới)\s+)?(?:đăng|bình luận|thích|chia sẻ|nhắc đến|nhắc tới|nhắc|bày tỏ|trả lời|cập nhật|gắn thẻ)(?=[\s:.,!]|$)"""
    )
    // chỉ nhận khi nội dung có từ khoá nhật ký, để thông báo khác của Zalo (thêm vào nhóm, kết bạn...) không bị nhận nhầm
    private val topics = listOf("nhat ky", "bai viet", "bai dang", "khoanh khac", "ky niem", "binh luan", "album", "story", "dong thoi gian")
    // nhiều người ("A và 3 người khác", "A, B") thì không có một cái tên đại diện
    private val multi = Regex("""(?iu)\s+(?:và|cùng|&)\s+|người khác|,|:""")

    fun isDiaryTitle(title: String) = title.trim().endsWith(SUFFIX)

    /** Tên người thực hiện (người đứng đầu câu), hoặc null nếu không chắc. */
    fun nameOf(text: String): String? {
        val norm = Normalizer.normalize(text, Normalizer.Form.NFC)
        val line = norm.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        val f = Fmt.fold(norm)
        if (topics.none { f.contains(it) }) return null
        val body = line.replace(prefix, "")
        val name = verb.find(body)?.groupValues?.get(1)?.trim()?.trim('"', '“', '”', '\'', '‘', '’') ?: return null
        if (name.isEmpty() || name.length > 40) return null
        val fn = Fmt.fold(name)
        if (fn == "ban" || fn.startsWith("ban ")) return null
        if (multi.containsMatchIn(name)) return null
        return name
    }

    /** Tiêu đề dùng để gom cuộc trò chuyện: đổi "Zalo" thành "Tên · Nhật ký" nếu nhận ra, còn lại giữ nguyên. */
    fun retitle(pkg: String, title: String, text: String): String {
        if (!pkg.startsWith("com.zing.zalo")) return title
        val ft = Fmt.fold(title.trim())
        if (ft.isNotEmpty() && ft != "zalo" && ft != "nhat ky") return title
        val name = nameOf(text) ?: return title
        return name + SUFFIX
    }
}
