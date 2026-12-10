package com.vikey.hub

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Đồng bộ danh bạ và lịch từ hộp thư Exchange (EWS), CHỈ ĐỌC từ máy chủ: không bao giờ sửa hay xoá gì trên Exchange.
 * - Danh bạ: lưu một bản trong VietHub để gợi ý khi gõ ô Tới / Cc; tuỳ chọn ghi thêm vào danh bạ điện thoại (liên hệ không gắn tài khoản).
 * - Lịch: tạo một lịch riêng “Exchange (VietHub)” (tài khoản nội bộ trên máy) trong ứng dụng Lịch của điện thoại, chỉ đọc.
 * Chỉ những mục do VietHub tạo mới bị cập nhật hoặc xoá; danh bạ và lịch có sẵn của người dùng không bị đụng tới.
 */
object ExchangeSync {
    private const val ACCT = "VietHub Exchange"
    private const val HOUR = 3_600_000L
    private const val DAY = 86_400_000L
    private const val BACK_DAYS = 30
    @Volatile private var running = false

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("exsync", Context.MODE_PRIVATE)
    private fun has(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Mặc định bật (không cần quyền gì): để gợi ý địa chỉ khi gõ ô Tới / Cc. */
    fun contactsOn(ctx: Context) = sp(ctx).getBoolean("contacts", true)
    fun phoneOn(ctx: Context) = sp(ctx).getBoolean("phone", false)
    fun calendarOn(ctx: Context) = sp(ctx).getBoolean("calendar", false)
    /** Số ngày lịch phía trước cần đồng bộ (luôn lấy thêm 30 ngày phía sau). */
    fun ahead(ctx: Context) = sp(ctx).getInt("ahead", 90)

    /** Quyền Android còn thiếu cho các tuỳ chọn đang bật. */
    fun missingPerms(ctx: Context): Array<String> {
        val l = ArrayList<String>()
        if (contactsOn(ctx) && phoneOn(ctx)) {
            for (p in arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)) if (!has(ctx, p)) l.add(p)
        }
        if (calendarOn(ctx)) {
            for (p in arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) if (!has(ctx, p)) l.add(p)
        }
        return l.toTypedArray()
    }

    /** Lưu cài đặt. Tắt mục nào thì dữ liệu VietHub đã ghi cho mục đó bị gỡ khỏi điện thoại. */
    fun save(ctx: Context, contacts: Boolean, phone: Boolean, calendar: Boolean, ahead: Int) {
        val app = ctx.applicationContext
        val p = sp(app)
        val oldPhone = p.getBoolean("contacts", true) && p.getBoolean("phone", false)
        val oldCal = p.getBoolean("calendar", false)
        val newPhone = contacts && phone
        p.edit().putBoolean("contacts", contacts).putBoolean("phone", phone).putBoolean("calendar", calendar).putInt("ahead", ahead)
            .putLong("tC", 0L).putLong("tE", 0L).apply()
        if (oldPhone && !newPhone || oldCal && !calendar || !contacts) Thread {
            if (oldPhone && !newPhone) try { removePhone(app) } catch (e: Exception) { }
            if (oldCal && !calendar) try { removeCalendar(app) } catch (e: Exception) { }
            if (!contacts) try { cacheFile(app).delete(); p.edit().remove("lastC").remove("cCount").apply() } catch (e: Exception) { }
            if (!calendar) p.edit().remove("lastE").remove("eCount").apply()
        }.start()
    }

    /** Gỡ toàn bộ dữ liệu Exchange mà VietHub đã ghi (danh bạ trong app, liên hệ và lịch trên điện thoại). */
    fun removeAll(ctx: Context) {
        val app = ctx.applicationContext
        try { removePhone(app) } catch (e: Exception) { }
        try { removeCalendar(app) } catch (e: Exception) { }
        try { cacheFile(app).delete() } catch (e: Exception) { }
        sp(app).edit().remove("lastC").remove("cCount").remove("lastE").remove("eCount").remove("err").remove("tC").remove("tE").apply()
    }

    /** Tự chạy nền khi vừa đồng bộ thư xong (không quá thường xuyên: danh bạ 6 giờ, lịch 1 giờ một lần). */
    fun maybeAsync(ctx: Context) {
        val app = ctx.applicationContext
        if (!contactsOn(app) && !calendarOn(app)) return
        if (running) return
        Thread { try { run(app, false) } catch (e: Exception) { } }.start()
    }

    /** Chạy đồng bộ (luồng nền). force = bỏ qua giới hạn thời gian. Trả về null nếu ổn, hoặc lời báo lỗi. */
    fun run(ctx: Context, force: Boolean): String? {
        val app = ctx.applicationContext
        val doC = contactsOn(app)
        val doE = calendarOn(app)
        if (!doC && !doE) return null
        val cfg = Mail.ewsCfg(app) ?: return "Cần thêm hộp thư Exchange trước."
        if (Mail.authFailed(app)) return "Sai mật khẩu Exchange: nhập lại ở Cài đặt > Hộp thư."
        val p = sp(app)
        val now = System.currentTimeMillis()
        val wantC = doC && (force || now - p.getLong("tC", 0L) > 6 * HOUR)
        val wantE = doE && (force || now - p.getLong("tE", 0L) > HOUR)
        if (!wantC && !wantE) return null
        if (running) return null
        running = true
        val errs = ArrayList<String>()
        try {
            EwsClient(cfg).use { s ->
                if (wantC) {
                    p.edit().putLong("tC", now).apply()
                    try { syncContacts(app, s) }
                    catch (e: EwsClient.AuthException) { throw e }
                    catch (e: Exception) { errs.add("Danh bạ: " + msg(e)) }
                }
                if (wantE) {
                    p.edit().putLong("tE", now).apply()
                    try { syncCalendar(app, s) }
                    catch (e: EwsClient.AuthException) { throw e }
                    catch (e: Exception) { errs.add("Lịch: " + msg(e)) }
                }
            }
        } catch (e: Exception) {
            errs.add(msg(e))
        } finally {
            running = false
        }
        val text = errs.joinToString("\n")
        p.edit().putString("err", text).apply()
        return if (errs.isEmpty()) null else text
    }

    private fun msg(e: Exception): String = if (e is IllegalStateException) e.message.orEmpty() else Mail.explain(e)

    /** Dòng trạng thái để hiện trong Cài đặt. */
    fun status(ctx: Context): String {
        val p = sp(ctx)
        val f = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault())
        val sb = StringBuilder()
        if (contactsOn(ctx)) {
            val t = p.getLong("lastC", 0L)
            sb.append("Danh bạ: ").append(if (t > 0) "${p.getInt("cCount", 0)} liên hệ · ${f.format(Date(t))}" else "chưa đồng bộ").append('\n')
        }
        if (calendarOn(ctx)) {
            val t = p.getLong("lastE", 0L)
            sb.append("Lịch: ").append(if (t > 0) "${p.getInt("eCount", 0)} sự kiện · ${f.format(Date(t))}" else "chưa đồng bộ").append('\n')
        }
        val err = p.getString("err", "").orEmpty()
        if (err.isNotBlank()) sb.append(err)
        return sb.toString().trim()
    }

    // ---------------------------------------------------------------- danh bạ

    private fun cacheFile(app: Context) = File(File(app.filesDir, "hub"), "exchange_contacts.json")

    /** Liên hệ Exchange để gợi ý địa chỉ khi soạn thư: danh sách (tên, địa chỉ). */
    fun suggestions(ctx: Context): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        try {
            val f = cacheFile(ctx.applicationContext)
            if (!f.exists()) return out
            val a = JSONArray(f.readText())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val name = o.optString("name")
                val em = o.optJSONArray("emails") ?: continue
                for (j in 0 until em.length()) out.add(name to em.getString(j))
            }
        } catch (e: Exception) { }
        return out
    }

    private fun syncContacts(app: Context, s: EwsClient) {
        val list = s.contacts(3000)
        val arr = JSONArray()
        for (c in list) {
            arr.put(JSONObject().put("id", c.id).put("name", c.name).put("company", c.company).put("title", c.title)
                .put("emails", JSONArray(c.emails)).put("phones", JSONArray(c.phones)))
        }
        val f = cacheFile(app)
        f.parentFile?.mkdirs()
        f.writeText(arr.toString())
        if (phoneOn(app)) {
            if (!has(app, Manifest.permission.READ_CONTACTS) || !has(app, Manifest.permission.WRITE_CONTACTS))
                throw IllegalStateException("Chưa cấp quyền Danh bạ cho VietHub (đã lưu danh bạ trong app, chưa ghi vào danh bạ điện thoại).")
            writePhone(app, list)
        }
        sp(app).edit().putLong("lastC", System.currentTimeMillis()).putInt("cCount", list.size).apply()
    }

    private fun hashOf(c: EwsClient.Contact) =
        listOf(c.name, c.company, c.title, c.emails.joinToString(","), c.phones.joinToString(",")).joinToString("|").hashCode().toString()

    private fun loadMap(app: Context): JSONObject = try { JSONObject(sp(app).getString("phoneMap", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
    private fun saveMap(app: Context, m: JSONObject) { sp(app).edit().putString("phoneMap", m.toString()).apply() }

    private fun rawExists(app: Context, raw: Long): Boolean {
        if (raw <= 0) return false
        app.contentResolver.query(ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts._ID),
            "${ContactsContract.RawContacts._ID}=? AND ${ContactsContract.RawContacts.DELETED}=0", arrayOf(raw.toString()), null)?.use { return it.moveToFirst() }
        return false
    }

    private fun deleteRaw(app: Context, raw: Long) {
        if (raw <= 0) return
        app.contentResolver.delete(ContactsContract.RawContacts.CONTENT_URI, "${ContactsContract.RawContacts._ID}=?", arrayOf(raw.toString()))
    }

    private fun phoneType(key: String): Int = when (key) {
        "MobilePhone" -> ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
        "HomePhone", "HomePhone2" -> ContactsContract.CommonDataKinds.Phone.TYPE_HOME
        "BusinessFax" -> ContactsContract.CommonDataKinds.Phone.TYPE_FAX_WORK
        "BusinessPhone", "BusinessPhone2", "CompanyMainPhone" -> ContactsContract.CommonDataKinds.Phone.TYPE_WORK
        else -> ContactsContract.CommonDataKinds.Phone.TYPE_OTHER
    }

    /** Ghi liên hệ Exchange vào danh bạ điện thoại (không gắn tài khoản). Chỉ thêm, sửa, xoá những liên hệ do VietHub đã tạo. */
    private fun writePhone(app: Context, list: List<EwsClient.Contact>) {
        val map = loadMap(app)
        val seen = HashSet<String>()
        val todo = ArrayList<EwsClient.Contact>()
        for (c in list) {
            if (c.name.isBlank() && c.emails.isEmpty() && c.phones.isEmpty()) continue
            seen.add(c.id)
            val old = map.optJSONObject(c.id)
            if (old != null && old.optString("h") == hashOf(c) && rawExists(app, old.optLong("raw"))) continue
            if (old != null) { deleteRaw(app, old.optLong("raw")); map.remove(c.id) }
            todo.add(c)
        }
        val gone = ArrayList<String>()
        val keys = map.keys()
        while (keys.hasNext()) { val k = keys.next(); if (k !in seen) gone.add(k) }
        for (k in gone) { deleteRaw(app, map.optJSONObject(k)?.optLong("raw") ?: 0L); map.remove(k) }
        saveMap(app, map)

        val cr = app.contentResolver
        for (chunk in todo.chunked(40)) {
            val ops = ArrayList<ContentProviderOperation>()
            val at = ArrayList<Int>()
            for (c in chunk) {
                val idx = ops.size
                at.add(idx)
                ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build())
                val nm = c.name.ifBlank { c.emails.firstOrNull().orEmpty() }
                if (nm.isNotBlank()) ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, idx)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, nm).build())
                for (e in c.emails) ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, idx)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, e)
                    .withValue(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_WORK).build())
                for (ph in c.phones) {
                    val key = ph.substringBefore('\t')
                    val num = ph.substringAfter('\t').trim()
                    if (num.isEmpty()) continue
                    ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, idx)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, num)
                        .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, phoneType(key)).build())
                }
                if (c.company.isNotBlank() || c.title.isNotBlank()) ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, idx)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Organization.COMPANY, c.company)
                    .withValue(ContactsContract.CommonDataKinds.Organization.TITLE, c.title).build())
            }
            val res = cr.applyBatch(ContactsContract.AUTHORITY, ops)
            for (i in chunk.indices) {
                val u = res[at[i]].uri ?: continue
                map.put(chunk[i].id, JSONObject().put("raw", ContentUris.parseId(u)).put("h", hashOf(chunk[i])))
            }
            saveMap(app, map)
        }
    }

    private fun removePhone(app: Context) {
        val map = loadMap(app)
        val keys = map.keys()
        val raws = ArrayList<Long>()
        while (keys.hasNext()) raws.add(map.optJSONObject(keys.next())?.optLong("raw") ?: 0L)
        for (r in raws) try { deleteRaw(app, r) } catch (e: Exception) { }
        saveMap(app, JSONObject())
    }

    // ---------------------------------------------------------------- lịch

    private fun syncUri(base: Uri): Uri = base.buildUpon()
        .appendQueryParameter("caller_is_syncadapter", "true")
        .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, ACCT)
        .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL).build()

    private fun calId(app: Context, create: Boolean): Long {
        val cr = app.contentResolver
        cr.query(CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.ACCOUNT_NAME}=? AND ${CalendarContract.Calendars.ACCOUNT_TYPE}=?",
            arrayOf(ACCT, CalendarContract.ACCOUNT_TYPE_LOCAL), null)?.use { if (it.moveToFirst()) return it.getLong(0) }
        if (!create) return -1L
        val v = ContentValues()
        v.put(CalendarContract.Calendars.ACCOUNT_NAME, ACCT)
        v.put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
        v.put(CalendarContract.Calendars.NAME, "viethub_exchange")
        v.put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, "Exchange (VietHub)")
        v.put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF3B82F6.toInt())
        v.put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_READ)
        v.put(CalendarContract.Calendars.OWNER_ACCOUNT, ACCT)
        v.put(CalendarContract.Calendars.VISIBLE, 1)
        v.put(CalendarContract.Calendars.SYNC_EVENTS, 1)
        v.put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().id)
        val u = cr.insert(syncUri(CalendarContract.Calendars.CONTENT_URI), v) ?: return -1L
        return ContentUris.parseId(u)
    }

    private fun removeCalendar(app: Context) {
        val id = calId(app, false)
        if (id >= 0) app.contentResolver.delete(ContentUris.withAppendedId(syncUri(CalendarContract.Calendars.CONTENT_URI), id), null, null)
    }

    /** Sự kiện cả ngày của Android phải là nửa đêm UTC: làm tròn về ngày gần nhất theo múi giờ máy. */
    private fun utcDay(ms: Long): Long {
        val d = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
        val day = if (d.hour >= 12) d.toLocalDate().plusDays(1) else d.toLocalDate()
        return day.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    }

    private fun syncCalendar(app: Context, s: EwsClient) {
        if (!has(app, Manifest.permission.READ_CALENDAR) || !has(app, Manifest.permission.WRITE_CALENDAR))
            throw IllegalStateException("Chưa cấp quyền Lịch cho VietHub.")
        val now = System.currentTimeMillis()
        val list = s.calendar(now - BACK_DAYS * DAY, now + ahead(app) * DAY, 1000)
        val cal = calId(app, true)
        if (cal < 0) throw IllegalStateException("Không tạo được lịch “Exchange (VietHub)” trên điện thoại.")
        val cr = app.contentResolver
        val have = HashMap<String, Pair<Long, String>>()
        cr.query(CalendarContract.Events.CONTENT_URI,
            arrayOf(CalendarContract.Events._ID, CalendarContract.Events._SYNC_ID, CalendarContract.Events.SYNC_DATA1),
            "${CalendarContract.Events.CALENDAR_ID}=?", arrayOf(cal.toString()), null)?.use {
            while (it.moveToNext()) have[it.getString(1).orEmpty()] = it.getLong(0) to it.getString(2).orEmpty()
        }
        val evUri = syncUri(CalendarContract.Events.CONTENT_URI)
        val ops = ArrayList<ContentProviderOperation>()
        val seen = HashSet<String>()
        for (e in list) {
            if (!seen.add(e.id)) continue
            val st: Long
            val en: Long
            val tz: String
            if (e.allDay) {
                st = utcDay(e.start); en = maxOf(utcDay(e.end), st + DAY); tz = "UTC"
            } else {
                st = e.start; en = maxOf(e.end, e.start); tz = TimeZone.getDefault().id
            }
            val hash = "$st|$en|${e.allDay}|${e.subject}|${e.location}"
            val old = have[e.id]
            if (old != null && old.second == hash) continue
            val v = ContentValues()
            v.put(CalendarContract.Events.CALENDAR_ID, cal)
            v.put(CalendarContract.Events.TITLE, e.subject.ifBlank { "(Không có tiêu đề)" })
            v.put(CalendarContract.Events.EVENT_LOCATION, e.location)
            v.put(CalendarContract.Events.DTSTART, st)
            v.put(CalendarContract.Events.DTEND, en)
            v.put(CalendarContract.Events.EVENT_TIMEZONE, tz)
            v.put(CalendarContract.Events.ALL_DAY, if (e.allDay) 1 else 0)
            v.put(CalendarContract.Events._SYNC_ID, e.id)
            v.put(CalendarContract.Events.SYNC_DATA1, hash)
            if (old == null) ops.add(ContentProviderOperation.newInsert(evUri).withValues(v).build())
            else ops.add(ContentProviderOperation.newUpdate(ContentUris.withAppendedId(evUri, old.first)).withValues(v).build())
        }
        for ((k, v) in have) if (k !in seen) ops.add(ContentProviderOperation.newDelete(ContentUris.withAppendedId(evUri, v.first)).build())
        for (chunk in ops.chunked(100)) cr.applyBatch(CalendarContract.AUTHORITY, ArrayList(chunk))
        sp(app).edit().putLong("lastE", System.currentTimeMillis()).putInt("eCount", seen.size).apply()
    }
}
