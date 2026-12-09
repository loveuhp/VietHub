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
 * Danh bạ thư dùng để gợi ý khi gõ ô Tới / Cc: gộp (1) người gửi trong hộp thư đã nhận, (2) địa chỉ đã từng gửi thư tới,
 * (3) email trong danh bạ điện thoại (chỉ khi người dùng cấp quyền đọc danh bạ). Chỉ lưu và dùng trên máy.
 */
object MailContacts {
    class C(val name: String, val addr: String) {
        val key = fold("$name $addr")
        override fun toString() = addr   // khi chọn gợi ý, chỉ chèn địa chỉ (người gửi tách theo dấu phẩy)
    }

    private const val PREF = "mailContacts"

    fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace('đ', 'd').replace('Đ', 'D').lowercase()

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

/** Danh sách gợi ý thả xuống: tên đậm, địa chỉ nhỏ bên dưới; lọc không phân biệt dấu tiếng Việt. */
class ContactAdapter(private val ctx: Context, private val ui: Ui, private val all: List<MailContacts.C>) : BaseAdapter(), Filterable {
    private var shown: List<MailContacts.C> = emptyList()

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

    override fun getFilter(): Filter = object : Filter() {
        override fun performFiltering(cs: CharSequence?): FilterResults {
            val q = MailContacts.fold(cs?.toString().orEmpty().trim())
            val out: List<MailContacts.C> = if (q.isEmpty()) {
                emptyList<MailContacts.C>()
            } else {
                val starts: List<MailContacts.C> = all.filter { MailContacts.fold(it.name).startsWith(q) || it.addr.lowercase().startsWith(q) }
                val has: List<MailContacts.C> = all.filter { c -> c.key.contains(q) && !starts.contains(c) }
                (starts + has).take(8)
            }
            return FilterResults().apply { values = out; count = out.size }
        }
        @Suppress("UNCHECKED_CAST")
        override fun publishResults(cs: CharSequence?, r: FilterResults?) {
            shown = (r?.values as? List<MailContacts.C>).orEmpty()
            if (shown.isEmpty()) notifyDataSetInvalidated() else notifyDataSetChanged()
        }
    }
}
