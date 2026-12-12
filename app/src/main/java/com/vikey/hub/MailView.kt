package com.vikey.hub

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.InputType
import android.text.TextUtils
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileNotFoundException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Xem thư đầy đủ như Outlook trên máy tính: tiêu đề, người gửi, Tới / Cc, thanh tệp đính kèm, rồi thân thư trong WebView đã khoá
 * (không chạy JavaScript, không đọc file, mặc định chặn ảnh từ web để không bị theo dõi; bấm "Tải ảnh" để hiện).
 * Bố cục "Như Outlook PC": thư dàn ở bề rộng máy tính rồi thu nhỏ vừa màn hình, phóng to bằng hai ngón hoặc chạm đúp.
 */
/** Màn đọc thư toàn màn hình (điện thoại): chỉ là vỏ chứa MailReader. Máy gập đã mở thì MainActivity nhúng MailReader vào khung phải. */
class MailViewActivity : Activity() {
    private var reader: MailReader? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val id = intent.getLongExtra("id", -1L)
        val item = NotifStore.snapshot(this).firstOrNull { it.id == id } ?: Folders.find(id)
        if (item == null || !item.key.startsWith("mail:")) { finish(); return }
        val r = MailReader(this, id, false) { finish() }
        reader = r
        setContentView(Ui(this).centered(r.view, 760))
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        reader?.noteTouch(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        reader?.onResult(req, res, data)
    }

    override fun onDestroy() { reader?.destroy(); super.onDestroy() }
}

class MailReader(private val act: Activity, private val id: Long, private val embedded: Boolean, private val onBack: () -> Unit) : android.content.ContextWrapper(act) {
    private val ui = Ui(act)
    lateinit var view: View
        private set
    private var dead = false
    private var subjV: TextView? = null
    // cỡ chữ khung phải (80–200%), dùng chung với khung hội thoại
    private var textPct = if (embedded) getSharedPreferences("hub", MODE_PRIVATE).getInt("paneText", 100) else 100
    private fun applyText() {
        web.settings.textZoom = textPct
        subjV?.textSize = (if (embedded) 16f else 19f) * textPct / 100f
        pctV?.text = "$textPct%"
    }
    private var pctV: TextView? = null
    private fun stepText(d: Int) {
        textPct = (textPct + d).coerceIn(80, 200)
        getSharedPreferences("hub", MODE_PRIVATE).edit().putInt("paneText", textPct).apply()
        applyText()
    }
    private val gone: Boolean get() = dead || act.isFinishing
    private lateinit var web: WebView
    private lateinit var status: TextView
    private lateinit var remoteBar: LinearLayout
    private lateinit var attScroll: HorizontalScrollView
    private lateinit var attRow: LinearLayout
    private lateinit var fmtBtn: TextView
    private lateinit var layBtn: TextView
    private lateinit var aiBtn: TextView
    private lateinit var toLine: TextView
    private lateinit var ccLine: TextView
    private lateinit var toRow: LinearLayout
    private lateinit var ccRow: LinearLayout
    private var html = ""
    private var full: Mail.FullMail? = null
    private var plainMode = false
    private var pcMode = true
    private var allowRemote = false
    private var saveFile: File? = null
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun px(v: Int) = ui.px(v)
    private fun tv(text: String, sp: Float, color: Int, bold: Boolean) = TextView(this).apply {
        this.text = text; textSize = sp; setTextColor(color); if (bold) setTypeface(null, Typeface.BOLD)
    }
    private fun theme() = if (ui.dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT
    private fun pill() = tv("", if (embedded) 12.5f else 13.5f, ui.blue, true).apply { setPadding(px(if (embedded) 10 else 12), px(if (embedded) 5 else 7), px(if (embedded) 10 else 12), px(if (embedded) 5 else 7)); background = ui.round(ui.segBg, 12); visibility = View.GONE }

    private fun build(): View {
        val item = NotifStore.snapshot(this).firstOrNull { it.id == id } ?: Folders.find(id)
        if (item == null || !item.key.startsWith("mail:")) { act.runOnUiThread { onBack() }; return View(this) }
        NotifStore.markRead(this, listOf(id))
        val uid = item.key.removePrefix("mail:")
        val meta = item.meta.split("\n")
        val subject = meta.getOrNull(1).orEmpty().ifBlank { item.text.substringBefore(" — ") }
        plainMode = Mail.viewPlain(this)
        pcMode = Mail.viewPc(this)

        val hm = if (embedded) 0 else ui.edge   // một mức lề chung: ở khung phải của máy gập, khung ngoài (MainActivity) đã lo đúng mức lề này nên bên trong để 0, tránh cộng đôi
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(if (embedded) 4 else 10), 0, 0) }

        // thanh nút nổi ở đáy như thanh Tab: Quay lại · Trả lời · Chuyển tiếp
        val bar = ui.floatBar()
        fun lp() = LinearLayout.LayoutParams(0, MATCH, 1f)
        fun compose(mode: String) = startActivity(Intent(this, MailComposeActivity::class.java).putExtra("id", id).putExtra("mode", mode))
        bar.addView(ui.floatCell(R.drawable.ic_btn_back, if (embedded) "Đóng" else "Quay lại", ui.tabGray) { onBack() }, lp())
        bar.addView(ui.floatCell(R.drawable.ic_btn_reply, "Trả lời", ui.tabBlue) { compose("reply") }, lp())
        bar.addView(ui.floatCell(R.drawable.ic_btn_forward, "Chuyển tiếp", ui.green) { compose("fwd") }, lp())

        // đầu thư: tiêu đề, người gửi (ảnh chữ cái), ngày giờ, Tới / Cc
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = ui.round(ui.cardBg, 18); setPadding(px(16), px(12), px(16), px(10)) }
        head.addView(tv(subject.ifBlank { "(Không có tiêu đề)" }, if (embedded) 16f else 19f, ui.tx, true).also { subjV = it; if (embedded) { it.maxLines = 2; it.ellipsize = TextUtils.TruncateAt.END } })
        val who = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(if (embedded) 6 else 12), 0, 0) }
        val avaView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) { o.setOval(0, 0, v.width, v.height) }
            }
            clipToOutline = true
            setImageDrawable(InitialDrawable(InitialDrawable.initials(item.title), item.title, ui.dark))
        }
        who.addView(avaView, LinearLayout.LayoutParams(px(if (embedded) 34 else 42), px(if (embedded) 34 else 42)).apply { rightMargin = px(if (embedded) 10 else 12) })
        // ảnh đại diện thật của người gửi trên máy chủ Exchange (nếu có)
        val senderAddr = MailAvatar.addrOf(item)
        MailAvatar.cached(this, senderAddr)?.let { avaView.setImageBitmap(it) }
        MailAvatar.ensure(this, senderAddr) { bmp -> if (!gone) avaView.setImageBitmap(bmp) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val nameView = tv(item.title, if (embedded) 14.5f else 15.5f, ui.tx, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val dateStr = SimpleDateFormat(if (embedded) "EEE, dd/MM/yyyy HH:mm" else "EEEE, dd/MM/yyyy HH:mm", Locale("vi")).format(Date(item.time))
        if (embedded) {
            // tên và ngày giờ chung một dòng: bớt một dòng đầu thư
            val nameRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            nameRow.addView(nameView, LinearLayout.LayoutParams(0, WRAP, 1f))
            nameRow.addView(tv(dateStr, 11.5f, ui.gray, false).apply { maxLines = 1; setPadding(px(8), 0, 0, 0) }, LinearLayout.LayoutParams(WRAP, WRAP))
            col.addView(nameRow)
        } else col.addView(nameView)
        // tên người gửi trên máy chủ Exchange: thay cho địa chỉ email khi thư không kèm tên
        if (senderAddr.isNotEmpty() && (item.title.contains("@") || item.title.isBlank())) {
            MailName.cached(this, senderAddr)?.let { nameView.text = it }
            MailName.ensure(this, senderAddr) { n -> if (!gone) nameView.text = n }
        }
        val addr = meta.getOrNull(0)?.takeIf { it.contains("@") }.orEmpty()
        if (addr.isNotEmpty()) col.addView(tv(addr, 12.5f, ui.gray, false).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; linkify(this) })
        if (!embedded) col.addView(tv(dateStr, 12.5f, ui.gray, false))
        who.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(who)
        // dòng Tới / Cc: chạm vào email chỉ mở menu; ẩn / hiện cả danh sách bằng nút đậm bên phải
        fun listRow(top: Int): Pair<LinearLayout, TextView> {
            val line = tv("", 12.5f, ui.gray, false).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            val btn = tv("Hiện", 13f, ui.tabBlue, true).apply { setPadding(px(12), px(if (embedded) 0 else 2), 0, px(if (embedded) 0 else 2)) }
            btn.setOnClickListener {
                val open = line.maxLines == 1
                line.maxLines = if (open) 200 else 1
                line.ellipsize = if (open) null else TextUtils.TruncateAt.END
                btn.text = if (open) "Ẩn" else "Hiện"
            }
            val row = LinearLayout(this).apply { setPadding(0, px(top), 0, 0); visibility = View.GONE }
            row.addView(line, LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(btn, LinearLayout.LayoutParams(WRAP, WRAP))
            return row to line
        }
        listRow(if (embedded) 4 else 8).let { toRow = it.first; toLine = it.second }
        listRow(if (embedded) 1 else 3).let { ccRow = it.first; ccLine = it.second }
        head.addView(toRow); head.addView(ccRow)
        root.addView(head, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(hm, px(2), hm, px(6)) })

        // nút đổi dạng (HTML / Plain) và bố cục (Máy tính / Điện thoại)
        val pills = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(hm, 0, hm, px(6)) }
        fmtBtn = pill().apply { setOnClickListener { full?.let { plainMode = !plainMode; render(it) } } }
        layBtn = pill().apply { setOnClickListener { full?.let { pcMode = !pcMode; render(it) } } }
        pills.addView(fmtBtn, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = px(8) })
        pills.addView(layBtn, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = px(8) })
        // Tóm tắt bằng AI: chỉ hiện khi bạn đã bật và nhập khoá API trong Cài đặt (nội dung thư được gửi ra ngoài khi bấm)
        aiBtn = pill().apply {
            text = "✦ Tóm tắt"
            setOnClickListener {
                val m = full ?: return@setOnClickListener
                val body = m.text.ifBlank { android.text.Html.fromHtml(m.html, android.text.Html.FROM_HTML_MODE_LEGACY).toString() }
                AiSummary.run(act, ui, "thư", "Từ: " + item.title + "\nTiêu đề: " + subject + "\n\n" + body)
            }
        }
        pills.addView(aiBtn)
        if (embedded) {
            // chỉnh cỡ chữ (chỉ ở khung phải của máy gập)
            fun sizeBtn(t: String, d: Int) = tv(t, 12.5f, ui.blue, true).apply {
                gravity = Gravity.CENTER; minWidth = px(34); setPadding(px(8), px(5), px(8), px(5)); background = ui.round(ui.segBg, 12)
                contentDescription = if (d > 0) "Tăng cỡ chữ" else "Giảm cỡ chữ"; setOnClickListener { stepText(d) }
            }
            pills.addView(sizeBtn("A−", -5), LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = px(6) })
            // % cỡ chữ hiện tại, nằm giữa A− và A+
            val pv = tv("$textPct%", 12f, ui.gray, true).apply { gravity = Gravity.CENTER; minWidth = px(40); maxLines = 1 }
            pctV = pv
            pills.addView(pv, LinearLayout.LayoutParams(WRAP, WRAP))
            pills.addView(sizeBtn("A+", 5), LinearLayout.LayoutParams(WRAP, WRAP))
        }
        if (embedded) root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pills) }) else root.addView(pills)

        // thanh tệp đính kèm (dưới đầu thư, như Outlook)
        attRow = LinearLayout(this).apply { setPadding(hm, 0, hm, px(6)) }
        attScroll = HorizontalScrollView(this).apply { addView(attRow); visibility = View.GONE; isHorizontalScrollBarEnabled = false }
        root.addView(attScroll)

        status = tv("Đang tải thư về máy…", 14f, ui.gray, false).apply { setPadding(px(18), px(8), px(18), px(8)) }
        root.addView(status)

        // thanh vàng báo đã chặn ảnh từ web
        remoteBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = ui.round(0xFFFFF4CE.toInt(), 12); setPadding(px(12), px(8), px(12), px(8)); visibility = View.GONE
        }
        remoteBar.addView(tv("Ảnh trong thư đã bị chặn để bảo vệ quyền riêng tư.", 12.5f, 0xFF3B3300.toInt(), false), LinearLayout.LayoutParams(0, WRAP, 1f))
        remoteBar.addView(tv("Tải ảnh", 13.5f, ui.blue, true).apply { setPadding(px(10), px(4), px(2), px(4)); setOnClickListener { allowRemote = true; full?.let { render(it) } } })
        root.addView(remoteBar, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(hm, 0, hm, px(6)) })

        web = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            with(settings) {
                javaScriptEnabled = false; allowFileAccess = false; allowContentAccess = false
                blockNetworkLoads = true
                setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false
                useWideViewPort = true; loadWithOverviewMode = true
            }
            webViewClient = object : WebViewClient() {
                // chỉ mở liên kết khi người dùng chạm (tránh trang tự chuyển hướng); mở bằng ứng dụng ngoài, không điều hướng trong thư
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                    if (r.url.scheme.equals("mailto", true)) {
                        if (r.hasGesture()) emailMenu(r.url.schemeSpecificPart.substringBefore('?').trim())
                        return true
                    }
                    if (r.hasGesture()) try { startActivity(Intent(Intent.ACTION_VIEW, r.url)) } catch (e: Exception) { }
                    return true
                }
            }
        }
        // khung nội dung bo tròn cho đồng bộ với đầu thư và các thẻ khác
        val webFrame = android.widget.FrameLayout(this).apply {
            background = ui.round(Color.WHITE, 18)
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, px(18).toFloat()) }
            }
            clipToOutline = true
            addView(web, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
        }
        root.addView(webFrame, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(hm, 0, hm, if (embedded) 0 else ui.edge) })   // khung bo đủ 4 góc, cùng lề với đầu thư; thanh nút nổi đè lên, cuối thư chừa dải trống, thanh nút nổi đè lên; cuối thư chừa chỗ bằng dải trống
        val outer = android.widget.FrameLayout(this).apply { if (embedded) background = ui.round(ui.bg, 24) else setBackgroundColor(ui.bg); fitsSystemWindows = !embedded }
        outer.addView(root, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
        outer.addView(bar, android.widget.FrameLayout.LayoutParams(MATCH, ui.floatBarH, Gravity.BOTTOM).apply { setMargins(ui.barSide, 0, ui.barSide, px(12)) })

        applyText()
        Thread {
            val (m, err) = Mail.loadFull(this, uid)
            act.runOnUiThread {
                if (gone) return@runOnUiThread
                if (m == null) { status.setTextColor(ui.red); status.text = err ?: "Không tải được thư."; showText(item.full) }
                else show(m)
            }
        }.start()
        return outer
    }

    private val EMAIL = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9\\-]+(?:\\.[A-Za-z0-9\\-]+)+")

    /** Biến địa chỉ email trong một dòng chữ thành liên kết chạm được (hiện menu Sao chép / Gửi thư mới). */
    private fun linkify(t: TextView) {
        val sp = android.text.SpannableString(t.text)
        var any = false
        for (m in EMAIL.findAll(t.text)) {
            any = true
            val a = m.value
            sp.setSpan(object : android.text.style.ClickableSpan() {
                override fun onClick(w: View) { emailMenu(a) }
                override fun updateDrawState(ds: android.text.TextPaint) { ds.color = ui.blue; ds.isUnderlineText = false }
            }, m.range.first, m.range.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (!any) return
        t.text = sp
        t.movementMethod = android.text.method.LinkMovementMethod.getInstance()
        t.highlightColor = Color.TRANSPARENT
    }

    /** Biến email nằm trong chữ của thân thư (ngoài thẻ <a>, <script>, <style>) thành liên kết mailto. */
    private fun linkEmails(h: String): String {
        val sb = StringBuilder(h.length + 256)
        var inA = 0
        var skip = 0
        for (m in Regex("<[^>]*>|[^<]+|<").findAll(h)) {
            val s = m.value
            if (s.startsWith("<")) {
                val l = s.lowercase()
                when {
                    l.startsWith("<a ") || l == "<a>" -> inA++
                    l.startsWith("</a") -> if (inA > 0) inA--
                    l.startsWith("<script") || l.startsWith("<style") -> skip++
                    l.startsWith("</script") || l.startsWith("</style") -> if (skip > 0) skip--
                }
                sb.append(s)
            } else if (inA > 0 || skip > 0) sb.append(s)
            else sb.append(EMAIL.replace(s) { r -> "<a href=\"mailto:" + r.value + "\">" + r.value + "</a>" })
        }
        return sb.toString()
    }

    // vị trí chạm gần nhất (để mở menu nhỏ đúng chỗ vừa chạm)
    private var touchX = 0f
    private var touchY = 0f

    fun noteTouch(ev: android.view.MotionEvent) {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN || ev.actionMasked == android.view.MotionEvent.ACTION_UP) { touchX = ev.rawX; touchY = ev.rawY }
    }

    /** Chạm một địa chỉ email: menu nhỏ ngay tại chỗ chạm với Sao chép / Gửi thư mới. */
    private fun emailMenu(addr: String) {
        if (addr.isBlank()) return
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(8), px(8), px(8), px(8))
            // cùng kiểu menu thư mục / nhấn giữ: bo 24, đệm 8, viền sáng khi nền tối, đổ bóng 10
            background = ui.round(ui.cardBg, 24).apply { if (ui.dark) setStroke(Math.max(1, px(1)), 0x55FFFFFF) }
            elevation = px(10).toFloat()
        }
        val pad = px(16)   // chừa chỗ cho bóng đổ nằm trong cửa sổ popup
        val holder = android.widget.FrameLayout(this).apply { clipChildren = false; clipToPadding = false; setPadding(pad, pad, pad, pad); addView(card) }
        var pop: android.widget.PopupWindow? = null
        fun row(label: String, f: () -> Unit) = tv(label, 16f, ui.tx, false).apply {
            setPadding(px(14), px(12), px(14), px(12)); minWidth = px(200)
            setOnClickListener { pop?.dismiss(); f() }
        }
        card.addView(row("Sao chép email") {
            (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                .setPrimaryClip(android.content.ClipData.newPlainText("email", addr))
            Toast.makeText(this, "Đã sao chép", Toast.LENGTH_SHORT).show()
        })
        card.addView(row("Gửi thư mới") {
            startActivity(Intent(this, MailComposeActivity::class.java).putExtra("mode", "new").putExtra("to", addr))
        })
        val p = android.widget.PopupWindow(holder, WRAP, WRAP, true)
        pop = p
        p.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        p.isOutsideTouchable = true
        p.animationStyle = R.style.PopFade
        holder.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val dm = resources.displayMetrics
        val w = holder.measuredWidth
        val h = holder.measuredHeight
        val m = ui.edge
        val x = (touchX - w / 2f).toInt().coerceIn(0, maxOf(0, dm.widthPixels - w))
        var y = touchY.toInt() + px(6)
        if (y + h > dm.heightPixels - m) y = (touchY - h - px(6)).toInt().coerceAtLeast(0)
        p.showAtLocation(act.window.decorView, Gravity.TOP or Gravity.START, x, y)
    }

    /** Khi chưa tải được bản đầy đủ thì vẫn cho đọc bản chữ đã lưu. */
    private fun showText(t: String) {
        html = wrap(linkEmails("<pre>" + TextUtils.htmlEncode(t.ifBlank { "(Không có nội dung)" }) + "</pre>"), pcMode)
        web.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)
    }

    /** Khung HTML của thư. Máy tính: bề rộng 860 rồi thu nhỏ vừa màn hình (như khung đọc của Outlook); Điện thoại: chữ vừa màn hình. */
    private fun wrap(body: String, pc: Boolean): String {
        val vp = if (pc) "width=860" else "width=device-width, initial-scale=1"
        val fs = if (pc) "15px" else "16px"
        val font = "'Segoe UI',Calibri,Roboto,Arial,sans-serif"
        return "<html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"" + vp + "\"><style>" +
            "body{font-family:" + font + ";font-size:" + fs + ";word-wrap:break-word;margin:" + (if (pc) "16px 20px" else "12px") + ";color:#1b1b1b;background:#fff}" +
            "img{max-width:100%;height:auto}table{max-width:100%}" +
            "pre{white-space:pre-wrap;font-family:" + font + ";font-size:" + fs + ";margin:0}" +
            "</style></head><body>" + body + "<div style=\"height:76px\"></div>" + "</body></html>"
    }

    /** Bản chữ thuần của thư: phần text/plain nếu có, không thì lấy chữ từ bản HTML. */
    private fun plainText(m: Mail.FullMail): String =
        m.text.ifBlank {
            if (m.html.isBlank()) "" else android.text.Html.fromHtml(m.html.replace(Regex("(?is)<(style|script|head)[^>]*>.*?</\\1>"), ""), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
        }

    /** Hiện thư theo dạng (HTML / Plain) và bố cục (Máy tính / Điện thoại) đang chọn. */
    private fun render(m: Mail.FullMail) {
        val asHtml = !plainMode && m.html.isNotBlank()
        var body = if (asHtml) m.html else "<pre>" + TextUtils.htmlEncode(plainText(m).ifBlank { "(Thư không có nội dung)" }) + "</pre>"
        if (asHtml) for (f in m.files) if (f.cid.isNotEmpty() && f.type.startsWith("image/") && f.size <= 3_000_000L) {
            try { body = body.replace("cid:" + f.cid, "data:" + f.type + ";base64," + Base64.encodeToString(f.file.readBytes(), Base64.NO_WRAP), ignoreCase = true) } catch (e: Exception) { }
        }
        body = linkEmails(body)
        html = wrap(body, pcMode)
        web.settings.layoutAlgorithm = if (pcMode) WebSettings.LayoutAlgorithm.NORMAL else WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
        web.settings.blockNetworkLoads = !allowRemote
        remoteBar.visibility = if (asHtml && !allowRemote && Regex("(?i)<img[^>]+src\\s*=\\s*[\"']?https?://").containsMatchIn(body)) View.VISIBLE else View.GONE
        web.loadDataWithBaseURL("about:blank", html, "text/html", "utf-8", null)
        fmtBtn.visibility = if (m.html.isNotBlank()) View.VISIBLE else View.GONE
        fmtBtn.text = "Dạng: " + (if (asHtml) "HTML" else "Plain") + "  ⇄"
        layBtn.visibility = View.VISIBLE
        aiBtn.visibility = if (AiSummary.enabled(this)) View.VISIBLE else View.GONE
        layBtn.text = "Bố cục: " + (if (pcMode) "Máy tính" else "Điện thoại") + "  ⇄"
    }

    private fun show(m: Mail.FullMail) {
        status.visibility = View.GONE
        full = m
        if (m.to.isNotBlank()) { toLine.text = "Tới: " + m.to; linkify(toLine); toRow.visibility = View.VISIBLE }
        if (m.cc.isNotBlank()) { ccLine.text = "Cc: " + m.cc; linkify(ccLine); ccRow.visibility = View.VISIBLE }
        render(m)

        val atts = m.files.filter { !it.inline }
        if (atts.isEmpty()) return
        attScroll.visibility = View.VISIBLE
        attRow.removeAllViews()
        for (f in atts) {
            val chip = tv(f.name + "  ·  " + size(f.size), 13f, ui.tx, false).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE; maxWidth = px(300)
                setPadding(px(12), px(8), px(12), px(8)); background = ui.round(ui.cardBg, 12)
                // biểu tượng đúng định dạng tệp: Excel xanh lá, Word xanh dương, PDF đỏ...
                setCompoundDrawablesRelativeWithIntrinsicBounds(FileIcons.drawable(f.name, f.type, px(22)), null, null, null)
                compoundDrawablePadding = px(8)
                // chạm = xem trước (không xem trước được thì mở bằng ứng dụng ngoài); giữ = menu Mở / Lưu
                setOnClickListener { if (AttachPreview.supported(f)) AttachPreview.show(act, f, { open(f) }, { save(f) }, { shareMenu(f) }) else open(f) }
                setOnLongClickListener {
                    // giữ = menu: Xem trước · Gửi Zalo · Gửi Messenger · Chia sẻ… · Mở bằng ứng dụng khác · Lưu vào máy (gửi thẳng, khỏi lưu về máy rồi mở lại)
                    val canPrev = AttachPreview.supported(f)
                    val acts = ArrayList<Pair<String, () -> Unit>>()
                    if (canPrev) acts.add("Xem trước" to { AttachPreview.show(act, f, { open(f) }, { save(f) }, { shareMenu(f) }) })
                    acts.add("Gửi qua Zalo" to { share(f, "com.zing.zalo") })
                    acts.add("Gửi qua Messenger" to { share(f, "com.facebook.orca") })
                    acts.add("Chia sẻ…" to { share(f, null) })
                    acts.add("Mở bằng ứng dụng khác" to { open(f) })
                    acts.add("Lưu vào máy…" to { save(f) })
                    AlertDialog.Builder(act, theme()).setTitle(f.name)
                        .setItems(acts.map { it.first }.toTypedArray()) { _, which -> acts[which].second() }.show()
                    true
                }
            }
            attRow.addView(chip, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = px(8) })
        }
    }

    /** Trả lời thư ngay trong màn hình đọc (qua SMTP đã cài đặt). */
    private fun replyDialog(item: NotifStore.Item, uid: String) {
        if (!Mail.smtpConfigured(this)) { Toast.makeText(this, "Chưa cài đặt gửi thư (SMTP). Vào Cài đặt > Hộp thư.", Toast.LENGTH_LONG).show(); return }
        val et = EditText(this).apply {
            hint = "Nội dung trả lời"; minLines = 4; gravity = Gravity.TOP; setTextColor(ui.tx); setHintTextColor(ui.gray)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val box = LinearLayout(this).apply { setPadding(px(20), px(8), px(20), 0); addView(et, MATCH, WRAP) }
        AlertDialog.Builder(act, theme()).setTitle("Trả lời " + item.title).setView(box)
            .setPositiveButton("Gửi") { _, _ ->
                val t = et.text.toString().trim()
                if (t.isEmpty()) return@setPositiveButton
                Toast.makeText(this, "Đang gửi…", Toast.LENGTH_SHORT).show()
                Thread {
                    val err = Mail.reply(applicationContext, item.meta, t)
                    act.runOnUiThread {
                        if (err == null) {
                            val now = System.currentTimeMillis()
                            NotifStore.addOutgoing(this, "mail:out:$now|$uid", Mail.PKG, Mail.APP, item.title, t, now)
                            Toast.makeText(this, "Đã gửi thư trả lời", Toast.LENGTH_SHORT).show()
                        } else Toast.makeText(this, err, Toast.LENGTH_LONG).show()
                    }
                }.start()
            }.setNegativeButton("Huỷ", null).show()
    }

    private fun size(n: Long) = if (n >= 1_000_000) "%.1f MB".format(n / 1_000_000.0) else "${maxOf(1L, n / 1000)} KB"

    private fun mime(f: Mail.MailFile): String {
        if (f.type.isNotBlank() && f.type != "application/octet-stream") return f.type
        val ext = f.name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    private fun open(f: Mail.MailFile) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(MailFiles.uri(this, f.file), mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) { Toast.makeText(this, "Không có ứng dụng nào mở được tệp này. Hãy bấm Lưu.", Toast.LENGTH_LONG).show() }
    }

    /** Gửi thẳng tệp đính kèm sang ứng dụng khác (Zalo, Messenger...) qua nút chia sẻ của Android; không cần lưu về máy rồi mở lại. */
    private fun share(f: Mail.MailFile, pkg: String?) {
        val send = Intent(Intent.ACTION_SEND).setType(mime(f)).putExtra(Intent.EXTRA_STREAM, MailFiles.uri(this, f.file))
            .putExtra(Intent.EXTRA_SUBJECT, f.name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (pkg != null) {
            try { startActivity(Intent(send).setPackage(pkg)); return } catch (e: Exception) {
                Toast.makeText(this, "Không mở được ứng dụng này (chưa cài?). Hãy chọn ứng dụng khác.", Toast.LENGTH_SHORT).show()
            }
        }
        try { startActivity(Intent.createChooser(send, "Gửi tệp qua").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
        catch (e: Exception) { Toast.makeText(this, "Không có ứng dụng nào nhận được tệp này", Toast.LENGTH_SHORT).show() }
    }

    /** Hộp chọn nơi gửi, dùng cho nút Gửi trong khung xem trước. */
    private fun shareMenu(f: Mail.MailFile) {
        val names = arrayOf("Zalo", "Messenger", "Ứng dụng khác…")
        AlertDialog.Builder(act, theme()).setTitle("Gửi " + f.name)
            .setItems(names) { _, w -> share(f, when (w) { 0 -> "com.zing.zalo"; 1 -> "com.facebook.orca"; else -> null }) }.show()
    }

    private fun save(f: Mail.MailFile) {
        saveFile = f.file
        try {
            act.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime(f)).putExtra(Intent.EXTRA_TITLE, f.name), 41)
        } catch (e: Exception) { Toast.makeText(this, "Không mở được trình chọn nơi lưu", Toast.LENGTH_SHORT).show() }
    }

    fun onResult(req: Int, res: Int, data: Intent?) {
        val src = saveFile
        val dst = data?.data
        if (req != 41 || res != Activity.RESULT_OK || src == null || dst == null) return
        try {
            contentResolver.openOutputStream(dst)?.use { o -> src.inputStream().use { it.copyTo(o) } }
            Toast.makeText(this, "Đã lưu tệp", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) { Toast.makeText(this, "Không lưu được tệp", Toast.LENGTH_SHORT).show() }
    }

    fun destroy() { dead = true; try { web.destroy() } catch (e: Exception) { } }

    init { view = build() }   // cuối lớp: mọi thuộc tính đã khởi tạo xong
}

/** Cho ứng dụng khác (xem ảnh, PDF...) đọc tệp đính kèm trong files/hub/mail qua content://, chỉ khi VietHub cấp quyền cho đúng tệp đó. */
class MailFiles : ContentProvider() {
    companion object {
        const val AUTH = "com.vikey.hub.mailfiles"
        fun uri(ctx: android.content.Context, f: File): Uri {
            val base = File(ctx.filesDir, "hub/mail").canonicalFile
            val rel = f.canonicalFile.relativeTo(base).path.split(File.separatorChar)
            val b = Uri.Builder().scheme("content").authority(AUTH)
            for (s in rel) b.appendPath(s)
            return b.build()
        }
    }

    private fun resolve(u: Uri): File? {
        val c = context ?: return null
        val base = File(c.filesDir, "hub/mail").canonicalFile
        val f = File(base, u.pathSegments.joinToString("/")).canonicalFile
        return if (f.path.startsWith(base.path + File.separator) && f.isFile) f else null
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = resolve(uri) ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? {
        val f = resolve(uri) ?: return null
        val c = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
        c.addRow(arrayOf(f.name.replace(Regex("^f\\d+_"), ""), f.length()))
        return c
    }

    override fun getType(uri: Uri): String? {
        val ext = uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
