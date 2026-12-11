package com.vikey.hub

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable
import android.widget.LinearLayout
import android.widget.TextView
import java.text.Normalizer

/**
 * Danh bạ thư dùng để gợi ý khi gõ ô Tới / Cc: gộp (0) danh bạ Exchange đã đồng bộ, (1) người gửi trong hộp thư đã nhận, (2) địa chỉ đã từng gửi thư tới,
 * (3) email trong danh bạ điện thoại (chỉ khi người dùng cấp quyền đọc danh bạ). Chỉ lưu và dùng trên máy.
 */
object MailContacts {
    class C(val name: String, val addr: String) {
        val key = fold("$name $addr")
        override fun toString() = addr   // khi chọn gợi ý, chỉ chèn địa chỉ (người gửi tách theo dấu phẩy)
    }

    private const val PREF = "mailContacts"

    private val marksRe = Regex("\\p{M}+")

    fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(marksRe, "").replace('đ', 'd').replace('Đ', 'D').lowercase()

    fun hasPhonePermission(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("hub", Context.MODE_PRIVATE)

    /** Ghi nhớ các địa chỉ vừa gửi thư tới. */
    fun remember(ctx: Context, addrs: List<String>) {
        val p = prefs(ctx)
        val set = HashSet(p.getStringSet(PREF, emptySet()) ?: emptySet())
        for (a in addrs) if (a.contains("@") && set.none { it.substringAfter('\t').equals(a, true) }) set.add("\t$a")
        p.edit().putStringSet(PREF, set.toSet()).apply()
    }

    /** Dựng danh sách (chạy ở luồng nền). */
    fun load(ctx: Context): List<C> {
        val byAddr = LinkedHashMap<String, C>()
        fun add(name: String, addr: String) {
            val a = addr.trim()
            if (!a.contains("@") || a.contains(' ')) return
            val k = a.lowercase()
            val old = byAddr[k]
            if (old == null || (old.name.isBlank() && name.isNotBlank())) byAddr[k] = C(name.trim(), a)
        }
        // 0) danh bạ Exchange đã đồng bộ (Cài đặt > Hộp thư > Danh bạ và lịch Exchange)
        try { for ((n, a) in ExchangeSync.suggestions(ctx)) add(n, a) } catch (e: Exception) { }
        // 1) người gửi trong hộp thư (meta dòng đầu là địa chỉ, title là tên hiển thị)
        try {
            for (it in NotifStore.snapshot(ctx)) {
                if (!it.key.startsWith("mail:") || it.key.startsWith("mail:out:")) continue
                val a = it.meta.split("\n").getOrNull(0).orEmpty()
                if (a.contains("@")) add(it.title.takeIf { t -> !t.contains("@") }.orEmpty(), a)
            }
        } catch (e: Exception) { }
        // 2) địa chỉ đã gửi
        try {
            for (s in prefs(ctx).getStringSet(PREF, emptySet()) ?: emptySet()) add(s.substringBefore('\t'), s.substringAfter('\t'))
        } catch (e: Exception) { }
        // 3) danh bạ điện thoại
        if (hasPhonePermission(ctx)) try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                arrayOf(ContactsContract.Contacts.DISPLAY_NAME, ContactsContract.CommonDataKinds.Email.ADDRESS),
                null, null, null)?.use { c ->
                var n = 0
                while (c.moveToNext() && n++ < 5000) add(c.getString(0).orEmpty(), c.getString(1).orEmpty())
            }
        } catch (e: Exception) { }
        return byAddr.values.toList()
    }
}

/**
 * Danh sách gợi ý thả xuống: tên đậm, địa chỉ nhỏ bên dưới; lọc không phân biệt dấu tiếng Việt.
 * Với hộp thư Exchange còn hỏi thêm danh bạ chung của công ty (GAL) theo từng chữ đang gõ, giống Edison Mail.
 */
class ContactAdapter(private val ctx: Context, private val ui: Ui, private val all: List<MailContacts.C>) : BaseAdapter(), Filterable {
    private var shown: List<MailContacts.C> = emptyList()
    private val galCache = java.util.concurrent.ConcurrentHashMap<String, List<MailContacts.C>>()
    private val galBusy = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val anchors = ArrayList<android.widget.AutoCompleteTextView>()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var lastQ = ""
    private val ews: EwsClient.Cfg? = try { if (Mail.authFailed(ctx)) null else Mail.ewsCfg(ctx) } catch (e: Exception) { null }

    /** Ô nhập dùng chung bộ gợi ý này: để mở lại danh sách khi kết quả từ máy chủ về sau. */
    fun attach(v: android.widget.AutoCompleteTextView?) { if (v != null) anchors.add(v) }

    override fun getCount() = shown.size
    override fun getItem(i: Int): Any = shown[i]
    override fun getItemId(i: Int) = i.toLong()

    override fun getView(i: Int, v: View?, p: ViewGroup?): View {
        val c = shown[i]
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.px(14), ui.px(8), ui.px(14), ui.px(8)) }
        if (c.name.isNotBlank()) box.addView(TextView(ctx).apply { text = c.name; textSize = 14.5f; setTextColor(ui.tx); setTypeface(null, android.graphics.Typeface.BOLD); maxLines = 1 })
        box.addView(TextView(ctx).apply { text = c.addr; textSize = 12.5f; setTextColor(ui.gray); maxLines = 1 })
        return box
    }

    private fun compute(q: String): List<MailContacts.C> {
        if (q.isEmpty()) return emptyList()
        val starts: List<MailContacts.C> = all.filter { MailContacts.fold(it.name).startsWith(q) || it.addr.lowercase().startsWith(q) }
        val has: List<MailContacts.C> = all.filter { c -> c.key.contains(q) && !starts.contains(c) }
        val local = starts + has
        val gal = if (q.length >= 2 && ews != null) galFor(q) else emptyList()
        if (gal.isEmpty()) return local.take(8)
        val have = HashSet<String>()
        val out = ArrayList<MailContacts.C>()
        for (c in local.take(5)) { out.add(c); have.add(c.addr.lowercase()) }
        for (c in gal) if (out.size < 8 && have.add(c.addr.lowercase())) out.add(c)
        for (c in local.drop(5)) if (out.size < 8 && have.add(c.addr.lowercase())) out.add(c)
        return out
    }

    /** Kết quả danh bạ chung đã có cho chữ này (rỗng nếu chưa có); chưa có thì hỏi máy chủ ở luồng nền rồi mở lại danh sách. */
    private fun galFor(q: String): List<MailContacts.C> {
        galCache[q]?.let { return it }
        val cfg = ews ?: return emptyList()
        if (galBusy.putIfAbsent(q, true) == null) {
            Thread {
                try {
                    Thread.sleep(300)            // người dùng còn đang gõ thì thôi, đỡ gọi máy chủ liên tục
                    if (lastQ != q) return@Thread
                    val res = ArrayList<MailContacts.C>()
                    try {
                        EwsClient(cfg).use { s -> for (pe in s.resolveNames(q)) res.add(MailContacts.C(pe.name.takeIf { n -> !n.contains("@") }.orEmpty(), pe.email)) }
                    } catch (e: Exception) { }
                    galCache[q] = res
                    if (res.isNotEmpty()) main.post {
                        if (lastQ != q) return@post
                        shown = compute(q)
                        if (shown.isEmpty()) { notifyDataSetInvalidated(); return@post }
                        notifyDataSetChanged()
                        anchors.firstOrNull { a -> a.hasFocus() }?.let { a -> if (!a.isPopupShowing) try { a.showDropDown() } catch (e: Exception) { } }
                    }
                } finally { galBusy.remove(q) }
            }.start()
        }
        return emptyList()
    }

    private val flt = object : Filter() {
        override fun performFiltering(cs: CharSequence?): FilterResults {
            val q = MailContacts.fold(cs?.toString().orEmpty().trim())
            lastQ = q
            val out = compute(q)
            return FilterResults().apply { values = out; count = out.size }
        }
        @Suppress("UNCHECKED_CAST")
        override fun publishResults(cs: CharSequence?, r: FilterResults?) {
            shown = (r?.values as? List<MailContacts.C>).orEmpty()
            if (shown.isEmpty()) notifyDataSetInvalidated() else notifyDataSetChanged()
        }
    }

    override fun getFilter(): Filter = flt
}
