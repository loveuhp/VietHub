package com.vikey.hub

import java.text.Normalizer

/**
 * Thông báo nhật ký của Zalo (ai đó đăng bài, bình luận, thích...) có tiêu đề chung là "Zalo", tên người nằm trong nội dung
 * ("Nguyễn A đã đăng ... nhật ký"). Nếu để nguyên, mọi thông báo nhật ký rơi vào một cuộc trò chuyện tên "Zalo".
 * Từ 1.55 chia làm 4 nhóm theo động từ đứng sau tên:
 *  - thích / thả tim / bày tỏ cảm xúc  -> "Zalo - Bày tỏ cảm xúc" (gộp chung)
 *  - bình luận / trả lời bình luận      -> "Zalo - Bình Luận bài viết" (gộp chung)
 *  - nhắc đến / gắn thẻ                 -> "Zalo - Nhắc đến/Gắn thẻ" (gộp chung)
 *  - đăng bài mới                       -> "Tên - Đã đăng nhật ký" (mỗi người một cuộc trò chuyện)
 * Không phân loại được (mẫu câu lạ, bài đăng của nhiều người "A và 3 người khác") thì trả lại tiêu đề cũ, vẫn nằm ở nhóm "Zalo", không mất tin.
 */
object ZaloDiary {
    const val SUFFIX = " - Đã đăng nhật ký"
    private const val OLD_SUFFIX = " · Nhật ký"   // đuôi của 1.54, vẫn nhận ra để cuộc trò chuyện cũ được đổi sang tên mới
    const val T_REACT = "Zalo - Bày tỏ cảm xúc"
    const val T_COMMENT = "Zalo - Bình Luận bài viết"
    const val T_MENTION = "Zalo - Nhắc đến/Gắn thẻ"

    private enum class Kind { REACT, COMMENT, MENTION, POST }
    private class Head(val name: String, val verb: String)

    private val prefix = Regex("""(?iu)^(?:nhật ký|zalo)\s*[:\-–]\s*""")
    private val verb = Regex(
        """(?iu)^(.{1,60}?)\s+(?:(?:đã|vừa|mới|được)\s+)?(đăng|bình luận|thích|chia sẻ|nhắc đến|nhắc tới|nhắc|bày tỏ|thả|trả lời|cập nhật|gắn thẻ)(?=[\s:.,!]|$)"""
    )
    // chỉ nhận khi nội dung có từ khoá nhật ký, để thông báo khác của Zalo (thêm vào nhóm, kết bạn...) không bị nhận nhầm
    private val topics = listOf("nhat ky", "bai viet", "bai dang", "khoanh khac", "ky niem", "binh luan", "album", "story", "dong thoi gian", "cam xuc", "tha tim", "gan the")
    // nhiều người ("A và 3 người khác", "A, B") thì không có một cái tên đại diện
    private val multi = Regex("""(?iu)\s+(?:và|cùng|&)\s+|người khác|,|:""")

    private val groups = setOf(T_REACT, T_COMMENT, T_MENTION)

    /** Tiêu đề của một cuộc trò chuyện nhật ký (4 nhóm của 1.55, kể cả "Tên - Đã đăng nhật ký"). */
    fun isDiaryTitle(title: String): Boolean = title.trim().let { it.endsWith(SUFFIX) || it.endsWith(OLD_SUFFIX) || it in groups }

    /** Tên người trong cuộc trò chuyện “Tên - Đã đăng nhật ký” (hoặc “Tên · Nhật ký” cũ), null nếu không phải. */
    fun personOf(title: String): String? {
        val t = title.trim()
        val n = when {
            t.endsWith(SUFFIX) -> t.removeSuffix(SUFFIX)
            t.endsWith(OLD_SUFFIX) -> t.removeSuffix(OLD_SUFFIX)
            else -> return null
        }.trim()
        return n.ifEmpty { null }
    }

    private val media = Regex("""(?iu)đăng\s+(?:(\d+)\s+)?(hình ảnh|ảnh|video)""")

    /** Thẻ báo bài nhật ký có ảnh / video (“🖼 5 ảnh · mở Zalo để xem”), null nếu câu thông báo không nói đến ảnh. Thông báo của Zalo không kèm ảnh nên chỉ báo số lượng. */
    fun mediaCard(text: String): String? {
        val m = media.find(Normalizer.normalize(text, Normalizer.Form.NFC)) ?: return null
        val n = m.groupValues[1]
        val video = m.groupValues[2].lowercase() == "video"
        return (if (video) "🎬 " else "🖼 ") + (if (n.isNotEmpty()) "$n " else "") + (if (video) "video" else "ảnh") + " · mở Zalo để xem"
    }

    /** Nhóm gộp nhiều người (“Zalo - Bày tỏ cảm xúc”, “Zalo - Bình Luận bài viết”, “Zalo - Nhắc đến/Gắn thẻ”). */
    fun isSharedTitle(title: String): Boolean = title.trim() in groups

    private fun head(text: String): Head? {
        val norm = Normalizer.normalize(text, Normalizer.Form.NFC)
        val line = norm.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        val f = Fmt.fold(norm)
        if (topics.none { f.contains(it) }) return null
        val body = line.replace(prefix, "")
        val m = verb.find(body) ?: return null
        return Head(m.groupValues[1].trim().trim('"', '“', '”', '\'', '‘', '’'), m.groupValues[2].lowercase())
    }

    private fun kindOf(verb: String): Kind = when (verb) {
        "thích", "bày tỏ", "thả" -> Kind.REACT
        "bình luận", "trả lời" -> Kind.COMMENT
        "nhắc đến", "nhắc tới", "nhắc", "gắn thẻ" -> Kind.MENTION
        else -> Kind.POST   // đăng, chia sẻ, cập nhật
    }

    /** Tên người đăng (chỉ dùng cho bài đăng mới), hoặc null nếu không chắc / nhiều người. */
    private fun postName(name: String): String? {
        if (name.isEmpty() || name.length > 40) return null
        val fn = Fmt.fold(name)
        if (fn == "ban" || fn.startsWith("ban ")) return null
        if (multi.containsMatchIn(name)) return null
        return name
    }

    /** Tiêu đề dùng để gom cuộc trò chuyện: đổi "Zalo" thành tên nhóm / "Tên - Đã đăng nhật ký" nếu phân loại được, còn lại giữ nguyên. */
    fun retitle(pkg: String, title: String, text: String): String {
        if (!pkg.startsWith("com.zing.zalo")) return title
        val ft = Fmt.fold(title.trim())
        if (ft.isNotEmpty() && ft != "zalo" && ft != "nhat ky" && !isDiaryTitle(title)) return title
        val h = head(text) ?: return title
        return when (kindOf(h.verb)) {
            Kind.REACT -> T_REACT
            Kind.COMMENT -> T_COMMENT
            Kind.MENTION -> T_MENTION
            Kind.POST -> (postName(h.name) ?: return title) + SUFFIX
        }
    }
}
