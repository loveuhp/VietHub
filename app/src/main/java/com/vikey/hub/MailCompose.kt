package com.vikey.hub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.text.TextUtils
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MultiAutoCompleteTextView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Soạn thư trả lời dạng HTML, bố cục giống màn hình đọc thư: đầu thư (người gửi, Từ / Tới / Cc / Tiêu đề), thanh định dạng,
 * khung soạn (WebView contentEditable) có sẵn phần "trích thư gốc" như Outlook, thanh tệp đính kèm, nút chèn ảnh vào thân thư.
 *
 * An toàn: nội dung thư nhận được đi qua bộ lọc danh sách cho phép (DOMParser, không chạy được gì) trước khi vào khung soạn;
 * khung soạn có CSP (chỉ script có nonce, ảnh chỉ data:), không tải mạng, không đọc file; JS chỉ chạy trong khung này.
 * Không dùng addJavascriptInterface: Kotlin lấy nội dung bằng evaluateJavascript.
 */
class MailComposeActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var web: WebView
    private lateinit var toEt: EditText
    private lateinit var ccEt: EditText
    private lateinit var subjEt: EditText
    private lateinit var ccRow: LinearLayout
    private lateinit var quoteBtn: TextView
    private lateinit var attScroll: HorizontalScrollView
    private lateinit var attRow: LinearLayout
    private lateinit var sendBtn: View
    private lateinit var bar: View
    private lateinit var prog: View
    private lateinit var progTrack: android.widget.FrameLayout
    private lateinit var progFill: View
    private lateinit var progText: TextView
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private class Att(val name: String, val type: String, val file: File)
    private val atts = ArrayList<Att>()
    /** base64 của ảnh nhúng trong thư gốc → tên tệp gốc, để trả lời / chuyển tiếp vẫn giữ tên. */
    private val inlineNames = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var pageReady = false
    private var pendingQuote: String? = null
    private var quoteOn = true
    private var sending = false
    private var uid = ""
    private var itemTitle = ""
    private var inReplyTo = ""
    private var fwd = false
    private var isNew = false
    private var sign = false
    private var plainMode = false
    private lateinit var plainEt: EditText
    private var plain0 = ""
    private var nonce = ""
    private val MAX_TOTAL = 18_000_000L

    private fun px(v: Int) = ui.px(v)

    private val toolBtns = HashMap<String, ImageView>()

    /** Nhún nhẹ khi bấm, để nút nào cũng có phản hồi. */
    private fun bounce(v: View) {
        v.animate().cancel()
        v.animate().scaleX(0.85f).scaleY(0.85f).setDuration(70).withEndAction { v.animate().scaleX(1f).scaleY(1f).setDuration(130).start() }.start()
    }

    /** state do trang soạn gửi qua tiêu đề trang: "S;b;i;u;trái;giữa;phải;ds;link;font;màu chữ;highlight". */
    private fun showToolState(state: String) {
        val f = state.split(";")
        if (f.size < 12 || f[0] != "S") return
        fun paint(key: String, fill: Int, icon: Int) {
            val v = toolBtns[key] ?: return
            v.background = ui.round(fill, 12); v.setColorFilter(icon)
        }
        listOf("b", "i", "u", "left", "center", "right", "ul", "link", "font").forEachIndexed { n, key ->
            val on = f[n + 1] == "1"
            paint(key, if (on) ui.blue else ui.segBg, if (on) Color.WHITE else ui.blue)
        }
        fun rgb(s: String): Int? = s.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 }?.let { Color.rgb(it[0], it[1], it[2]) }
        val fg = rgb(f[10])
        paint("fg", if (fg != null) Color.WHITE else ui.segBg, fg ?: ui.blue)       // chữ A mang màu đang dùng
        val bg = rgb(f[11])
        paint("bg", bg ?: ui.segBg, if (bg != null) Color.BLACK else ui.blue)       // nền nút = màu highlight
    }
    private fun tv(text: String, sp: Float, color: Int, bold: Boolean) = TextView(this).apply {
        this.text = text; textSize = sp; setTextColor(color); if (bold) setTypeface(null, Typeface.BOLD)
    }
    private fun theme() = if (ui.dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT
    private fun pill(t: String) = tv(t, 13.5f, ui.blue, true).apply { setPadding(px(12), px(7), px(12), px(7)); background = ui.round(ui.segBg, 14) }

    private fun field(label: String, hint: String, type: Int, suggest: Boolean = false): Pair<LinearLayout, EditText> {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(2), 0, px(2)) }
        if (label.isNotEmpty()) row.addView(tv(label, 13.5f, ui.gray, false).apply { minWidth = px(54) })
        val et = (if (suggest) MultiAutoCompleteTextView(this).apply { setTokenizer(MultiAutoCompleteTextView.CommaTokenizer()); threshold = 1; setDropDownBackgroundDrawable(ui.round(ui.cardBg, 12)) } else EditText(this)).apply {
            this.hint = hint; setHintTextColor(ui.gray); setTextColor(ui.tx); textSize = 15f; background = null; inputType = type
            setPadding(0, px(8), 0, px(8))
        }
        row.addView(et, LinearLayout.LayoutParams(0, WRAP, 1f))
        return row to et
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ui = Ui(this)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val id = intent.getLongExtra("id", -1L)
        val item = NotifStore.snapshot(this).firstOrNull { it.id == id } ?: Folders.find(id)
        sign = intent.getStringExtra("mode") == "sign"
        isNew = intent.getStringExtra("mode") == "new"
        if (!sign && !isNew && (item == null || !item.key.startsWith("mail:"))) { finish(); return }
        uid = item?.key?.removePrefix("mail:") ?: "new"
        itemTitle = item?.title.orEmpty()
        val meta = item?.meta.orEmpty().split("\n")
        val addr = meta.getOrNull(0)?.trim().orEmpty().takeIf { it.contains("@") }.orEmpty()
        val sub = meta.getOrNull(1).orEmpty().trim().ifBlank { item?.text.orEmpty().substringBefore(" — ") }.ifBlank { "(Không có tiêu đề)" }
        fwd = intent.getStringExtra("mode") == "fwd"
        inReplyTo = if (fwd) "" else meta.getOrNull(2).orEmpty().trim()
        nonce = UUID.randomUUID().toString().replace("-", "")

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(10), 0, 0) }

        // thanh nút nổi ở đáy như thanh Tab: Huỷ · Gửi (Gửi đặc màu như tab đang chọn)
        val bar = ui.floatBar()
        this.bar = bar
        val cancel = ui.floatCell(R.drawable.ic_btn_cancel, "Huỷ", ui.tabGray) { onBackPressed() }
        sendBtn = ui.floatCell(R.drawable.ic_btn_send, if (sign) "Lưu" else "Gửi", ui.blue, true) { if (sign) saveSign() else send() }
        bar.addView(cancel, LinearLayout.LayoutParams(0, MATCH, 1f))
        bar.addView(sendBtn, LinearLayout.LayoutParams(0, MATCH, 1f))

        // thanh tiến độ gửi: thế chỗ thanh Huỷ · Gửi trong lúc gửi (cùng khung nổi, cùng chiều cao)
        prog = ui.floatBar().apply { visibility = View.GONE }
        progTrack = android.widget.FrameLayout(this).apply { background = ui.round(ui.segBg, 18); clipToOutline = true }
        progFill = View(this).apply { setBackgroundColor((ui.blue and 0x00FFFFFF) or (0x70 shl 24)) }
        progTrack.addView(progFill, android.widget.FrameLayout.LayoutParams(0, MATCH))
        progText = tv("", 14f, ui.tx, true).apply { gravity = Gravity.CENTER; maxLines = 1 }
        progTrack.addView(progText, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
        (prog as LinearLayout).addView(progTrack, LinearLayout.LayoutParams(MATCH, MATCH))

        // đầu thư giống màn hình đọc: tiêu đề, người nhận (ảnh chữ cái), các ô Từ / Tới / Cc
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = ui.round(ui.cardBg, 18); setPadding(px(16), px(12), px(16), px(8)) }
        val subjRow = field("", "Tiêu đề", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        subjEt = subjRow.second
        subjEt.textSize = 18f; subjEt.setTypeface(null, Typeface.BOLD)
        subjEt.setText(if (fwd) (if (Regex("(?i)^(fwd?|chuyển tiếp):").containsMatchIn(sub)) sub else "Fwd: $sub") else (if (sub.startsWith("Re:", true)) sub else "Re: $sub"))
        if (isNew) subjEt.setText("")
        head.addView(subjRow.first)
        val from = Mail.smtpFrom(this)
        val who = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(6), 0, px(6)) }
        who.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) { o.setOval(0, 0, v.width, v.height) }
            }
            clipToOutline = true
            val cached = item?.let { MailAvatar.cached(this@MailComposeActivity, MailAvatar.addrOf(it)) }
            if (cached != null) setImageBitmap(cached) else setImageDrawable(InitialDrawable(InitialDrawable.initials(item?.title ?: "Mail"), item?.title ?: "Mail", ui.dark))
        },
            LinearLayout.LayoutParams(px(38), px(38)).apply { rightMargin = px(12) })
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv(if (isNew) "Thư mới" else (if (fwd) "Chuyển tiếp thư của " else "Trả lời ") + itemTitle, 15f, ui.tx, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        if (from.isNotBlank()) col.addView(tv("Từ: $from", 12.5f, ui.gray, false).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        who.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        who.addView(tv("Cc", 13.5f, ui.blue, true).apply { setPadding(px(10), px(6), px(2), px(6)); setOnClickListener { ccRow.visibility = View.VISIBLE; ccEt.requestFocus() } })
        head.addView(who)
        val toRow = field("Tới:", "người nhận", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS or InputType.TYPE_TEXT_FLAG_MULTI_LINE, true)
        toEt = toRow.second
        val presetTo = if (isNew) intent.getStringExtra("to").orEmpty().trim() else ""
        if (!fwd && !isNew) toEt.setText(addr)
        else if (presetTo.isNotEmpty()) { toEt.setText(presetTo); subjEt.requestFocus() }   // "Gửi thư mới" từ một địa chỉ email: người nhận điền sẵn
        else toEt.requestFocus()
        head.addView(toRow.first)
        val cr = field("Cc:", "cách nhau bằng dấu phẩy", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS or InputType.TYPE_TEXT_FLAG_MULTI_LINE, true)
        ccRow = cr.first; ccEt = cr.second; ccRow.visibility = View.GONE
        head.addView(ccRow)
        if (!sign) root.addView(head, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(px(12), px(2), px(12), px(6)) })

        // thanh công cụ: định dạng, chèn ảnh, đính kèm, bật/tắt trích thư gốc
        // MỘT hàng duy nhất, vuốt ngang để xem hết nút (toolScroll bên dưới) cho đỡ tốn chỗ soạn thư
        val tools = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12), 0, px(12), 0) }
        val row1 = LinearLayout(this)
        val row2 = row1
        tools.addView(row1)
        fun tool(icon: Int, label: String, act: () -> Unit) = ImageView(this).apply {
            setImageResource(icon); setColorFilter(ui.blue); contentDescription = label
            setPadding(px(10), px(8), px(10), px(8)); background = ui.round(ui.segBg, 12)
            setOnClickListener { bounce(it); act() }
        }
        fun cmd(c: String) = js("document.execCommand('$c',false,null);focusEd();report();")
        val lp = { LinearLayout.LayoutParams(px(40), px(36)).apply { rightMargin = px(6); bottomMargin = px(6) } }
        // nút Thư chuyển tiếp / Trích thư gốc: đứng ĐẦU thanh công cụ nên luôn thấy; xanh đặc = đang bật, xám = tắt
        quoteBtn = tv("", 13.5f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(px(10), 0, px(14), 0); compoundDrawablePadding = px(6); maxLines = 1
            setOnClickListener { bounce(it); toggleQuote() }
        }
        if (!sign && !isNew) { paintQuote(); row1.addView(quoteBtn, LinearLayout.LayoutParams(WRAP, px(36)).apply { rightMargin = px(6); bottomMargin = px(6) }) }
        row1.addView(tool(R.drawable.ic_fmt_font, "Font chữ") { fontDialog() }.also { toolBtns["font"] = it }, lp())
        row1.addView(tool(R.drawable.ic_fmt_bold, "In đậm") { cmd("bold") }.also { toolBtns["b"] = it }, lp())
        row1.addView(tool(R.drawable.ic_fmt_italic, "In nghiêng") { cmd("italic") }.also { toolBtns["i"] = it }, lp())
        row1.addView(tool(R.drawable.ic_fmt_underline, "Gạch chân") { cmd("underline") }.also { toolBtns["u"] = it }, lp())
        row1.addView(tool(R.drawable.ic_fmt_color, "Màu chữ") { colorDialog(false) }.also { toolBtns["fg"] = it }, lp())
        row1.addView(tool(R.drawable.ic_fmt_highlight, "Highlight") { colorDialog(true) }.also { toolBtns["bg"] = it }, lp())
        row2.addView(tool(R.drawable.ic_fmt_left, "Căn trái") { cmd("justifyLeft") }.also { toolBtns["left"] = it }, lp())
        row2.addView(tool(R.drawable.ic_fmt_center, "Căn giữa") { cmd("justifyCenter") }.also { toolBtns["center"] = it }, lp())
        row2.addView(tool(R.drawable.ic_fmt_right, "Căn phải") { cmd("justifyRight") }.also { toolBtns["right"] = it }, lp())
        row2.addView(tool(R.drawable.ic_fmt_bullet, "Danh sách dấu đầu dòng") { cmd("insertUnorderedList") }.also { toolBtns["ul"] = it }, lp())
        row2.addView(tool(R.drawable.ic_fmt_link, "Chèn liên kết") { linkDialog() }.also { toolBtns["link"] = it }, lp())
        row2.addView(tool(R.drawable.ic_fmt_image, "Chèn ảnh") { pick("image/*", 51) }, lp())
        if (!sign) row2.addView(tool(R.drawable.ic_fmt_attach, "Đính kèm tệp") { pick("*/*", 52) }, lp())
        else row2.addView(tv("</>", 14f, ui.blue, true).apply {
            gravity = Gravity.CENTER; background = ui.round(ui.segBg, 12); contentDescription = "Mã HTML"; setOnClickListener { sourceDialog() }
        }, lp())
        val toolScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tools) }
        if (sign) {
            val sp = getSharedPreferences("hub", MODE_PRIVATE)
            plainMode = sp.getBoolean("sigPlain", false)
            plain0 = sp.getString("sigText", "").orEmpty()
            val opts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12), 0, px(12), px(8)) }
            fun show() { toolScroll.visibility = if (plainMode) View.GONE else View.VISIBLE; web.visibility = toolScroll.visibility; plainEt.visibility = if (plainMode) View.VISIBLE else View.GONE }
            fun option(label: () -> String, act: () -> Unit) {
                val v = pill(label()); v.setOnClickListener { act(); v.text = label() }
                opts.addView(v, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = px(6) })
            }
            fun onOff(key: String, name: String) = option({ name + ": " + (if (sp.getBoolean(key, true)) "Bật" else "Tắt") }) { sp.edit().putBoolean(key, !sp.getBoolean(key, true)).apply() }
            opts.addView(tv("Chữ ký", 20f, ui.tx, true).apply { setPadding(0, px(4), 0, px(8)) })
            option({ "Dạng chữ ký: " + if (plainMode) "Plain (chữ thuần)" else "HTML (định dạng, ảnh)" }) { plainMode = !plainMode; show() }
            onOff("sigNew", "Dùng cho thư mới")
            onOff("sigReply", "Dùng khi trả lời / chuyển tiếp")
            root.addView(opts)
            plainEt = EditText(this).apply {
                setText(plain0); hint = "Nhập chữ ký"; gravity = Gravity.TOP; textSize = 16f; setTextColor(ui.tx); setHintTextColor(ui.gray)
                background = ui.round(ui.cardBg, 14); setPadding(px(12), px(12), px(12), px(12))
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            }
            root.addView(toolScroll)
            root.addView(plainEt, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(px(12), 0, px(12), px(72)) })
            root.post { show() }
        } else root.addView(toolScroll)

        // thanh tệp đính kèm
        attRow = LinearLayout(this).apply { setPadding(px(12), px(2), px(12), px(6)) }
        attScroll = HorizontalScrollView(this).apply { addView(attRow); visibility = View.GONE; isHorizontalScrollBarEnabled = false }
        root.addView(attScroll)

        web = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            with(settings) {
                javaScriptEnabled = true   // chỉ cho khung soạn; nội dung đã lọc + CSP có nonce
                allowFileAccess = false; allowContentAccess = false; blockNetworkLoads = true
                domStorageEnabled = false; setSupportZoom(false)
            }
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onReceivedTitle(v: WebView, title: String?) { showToolState(title.orEmpty()) }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
                override fun onPageFinished(v: WebView, url: String) {
                    pageReady = true
                    applySign()
                    pendingQuote?.let { q -> js("setQuote(" + JSONObject.quote(q) + ");"); pendingQuote = null }
                }
            }
        }
        // khung soạn: bo góc 18 như thẻ đầu thư; gần hết mép dưới, thanh nổi đè lên trên
        val webBottom = if (sign) px(72) else px(12)   // 12dp đủ 4 cạnh (trên / trái / phải / dưới) đều nhau
        val webLp = LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(px(12), px(2), px(12), webBottom) }
        web.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) {
                val r = px(18)
                o.setRoundRect(0, 0, v.width, v.height, r.toFloat())   // bo đủ 4 góc, đáy cách mép 6dp để thấy góc bo dưới
            }
        }
        web.clipToOutline = true
        root.addView(web, webLp)
        val outer = android.widget.FrameLayout(this).apply { setBackgroundColor(ui.bg); fitsSystemWindows = true }
        outer.addView(root, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
        // thanh nổi nằm lọt trong khung soạn, cách mép khung 10dp mỗi bên và phía dưới
        val barBottom = if (sign) px(12) else px(22)
        val barLp = android.widget.FrameLayout.LayoutParams(MATCH, ui.floatBarH, Gravity.BOTTOM).apply { setMargins(px(22), 0, px(22), barBottom) }
        // đặt thẳng vào outer (không bọc thêm lớp nào) để bóng đổ không bị cắt thành khối xám vuông ở hai góc dưới
        outer.addView(bar, barLp)
        outer.addView(prog, android.widget.FrameLayout.LayoutParams(barLp))
        setContentView(ui.centered(outer, 760))
        // khi bàn phím mở: thanh nổi sát đáy hơn để nhường chỗ soạn thư
        var compact = false
        outer.viewTreeObserver.addOnGlobalLayoutListener {
            val r = android.graphics.Rect(); outer.getWindowVisibleDisplayFrame(r)
            val kb = outer.rootView.height - r.bottom > px(160)
            if (kb != compact) {
                compact = kb
                barLp.bottomMargin = if (sign) (if (kb) px(6) else px(12)) else (if (kb) px(16) else px(22))
                bar.layoutParams = barLp; prog.layoutParams = android.widget.FrameLayout.LayoutParams(barLp)
                webLp.bottomMargin = if (sign) (if (kb) px(60) else px(72)) else px(12); web.layoutParams = webLp
            }
        }

        if (!sign) loadContacts()
        val hp = getSharedPreferences("hub", MODE_PRIVATE)
        if (!sign && !MailContacts.hasPhonePermission(this) && !hp.getBoolean("askedContacts", false)) {
            hp.edit().putBoolean("askedContacts", true).apply()
            try { requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), 61) } catch (e: Exception) { }
        }
        web.loadDataWithBaseURL("about:blank", editorPage(), "text/html", "utf-8", null)
        if (item == null || sign || isNew) return

        // nạp thư gốc (đã lưu trên máy nên nhanh) để trích dẫn
        val whenStr = SimpleDateFormat("EEEE, dd/MM/yyyy HH:mm", Locale("vi")).format(Date(item.time))
        val who2 = TextUtils.htmlEncode(item.title) + (if (addr.isNotEmpty()) " &lt;" + TextUtils.htmlEncode(addr) + "&gt;" else "")
        val subjHtml = TextUtils.htmlEncode(sub)
        val replyHead = "<div class=\"qh\">Vào " + whenStr + ", <b>" + who2 + "</b> đã viết:</div>"
        Thread {
            var body = ""
            var headHtml = replyHead
            try {
                val (m, _) = Mail.loadFull(this, uid)
                if (m != null) {
                    body = if (m.html.isNotBlank()) m.html else "<pre>" + TextUtils.htmlEncode(m.text) + "</pre>"
                    if (m.html.isNotBlank()) for (f in m.files) if (f.cid.isNotEmpty() && f.type.startsWith("image/") && f.size <= 600_000L) {
                        try {
                            val b64 = Base64.encodeToString(f.file.readBytes(), Base64.NO_WRAP)
                            inlineNames[b64] = f.name       // nhớ tên gốc để khi gửi ảnh nhúng vẫn giữ tên
                            body = body.replace("cid:" + f.cid, "data:" + f.type + ";base64," + b64, ignoreCase = true)
                        } catch (e: Exception) { }
                    }
                    if (fwd) {
                        headHtml = "<div class=\"qh\">---------- Thư được chuyển tiếp ----------<br>Từ: <b>" + who2 + "</b><br>Ngày: " + whenStr +
                            "<br>Tiêu đề: " + subjHtml + (if (m.to.isNotBlank()) "<br>Tới: " + TextUtils.htmlEncode(m.to) else "") +
                            (if (m.cc.isNotBlank()) "<br>Cc: " + TextUtils.htmlEncode(m.cc) else "") + "</div>"
                        // tự đính kèm lại các tệp của thư gốc (ảnh nhúng đã nằm trong thân thư)
                        val dir = File(cacheDir, "compose").apply { mkdirs() }
                        var skipped = false
                        var tot = 0L
                        for (f in m.files.filter { !it.inline }) {
                            if (tot + f.size > MAX_TOTAL) { skipped = true; continue }
                            try {
                                val c = File(dir, UUID.randomUUID().toString().take(8) + "_" + f.name.replace(Regex("[\\\\/:*?\"<>|]"), "_"))
                                f.file.copyTo(c, overwrite = true); tot += c.length()
                                val a = Att(f.name, f.type, c)
                                runOnUiThread { atts.add(a); refreshAtts() }
                            } catch (e: Exception) { }
                        }
                        if (skipped) runOnUiThread { Toast.makeText(this, "Một số tệp gốc không đính kèm lại vì vượt 18 MB", Toast.LENGTH_LONG).show() }
                    }
                } else body = "<pre>" + TextUtils.htmlEncode(item.full) + "</pre>"
            } catch (e: Exception) { body = "<pre>" + TextUtils.htmlEncode(item.full) + "</pre>" }
            val q = "$headHtml\u0001$body"
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (pageReady) js("setQuote(" + JSONObject.quote(q) + ");") else pendingQuote = q
            }
        }.start()
    }

    /** Nạp danh bạ gợi ý (người gửi trong hộp thư, địa chỉ đã gửi, danh bạ điện thoại nếu được cấp quyền) ở luồng nền. */
    private fun loadContacts() {
        try { ExchangeSync.maybeAsync(applicationContext) } catch (e: Exception) { }   // Exchange: làm mới danh bạ gợi ý (có giới hạn tần suất)
        Thread {
            val list = MailContacts.load(applicationContext)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                val ad = ContactAdapter(this, ui, list)
                (toEt as? MultiAutoCompleteTextView)?.setAdapter(ad)
                (ccEt as? MultiAutoCompleteTextView)?.setAdapter(ad)
                ad.attach(toEt as? MultiAutoCompleteTextView)
                ad.attach(ccEt as? MultiAutoCompleteTextView)
            }
        }.start()
    }

    override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(req, perms, res)
        if (req == 61 && res.isNotEmpty() && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) loadContacts()
    }

    private fun js(code: String) { try { web.evaluateJavascript(code, null) } catch (e: Exception) { } }

    private fun applySign() {
        val sp = getSharedPreferences("hub", MODE_PRIVATE)
        val html = sp.getString("sigHtml", "").orEmpty()
        if (sign) { js("setHtml(" + JSONObject.quote(html) + ");"); return }
        if (!sp.getBoolean(if (isNew) "sigNew" else "sigReply", true)) return
        val s = if (sp.getBoolean("sigPlain", false)) TextUtils.htmlEncode(sp.getString("sigText", "").orEmpty().trim()).replace("\n", "<br>") else html
        if (s.isNotBlank()) js("setSig(" + JSONObject.quote(s) + ");")
    }

    private fun saveSign() {
        if (!pageReady) return
        web.evaluateJavascript("getContent()") { r ->
            val o = try { JSONObject(JSONObject("{\"v\":$r}").getString("v")) } catch (e: Exception) { null }
            if (o == null) { Toast.makeText(this, "Không đọc được chữ ký", Toast.LENGTH_SHORT).show(); return@evaluateJavascript }
            val html = if (o.optBoolean("empty")) "" else o.optString("html")
            getSharedPreferences("hub", MODE_PRIVATE).edit().putString("sigHtml", html)
                .putString("sigText", plainEt.text.toString()).putBoolean("sigPlain", plainMode).apply()
            Toast.makeText(this, "Đã lưu chữ ký", Toast.LENGTH_SHORT).show()
            cleanup(); finish()
        }
    }

    /** Sửa / dán mã HTML của chữ ký; ảnh được thay bằng [[ANH1]]... cho gọn. */
    private fun sourceDialog() {
        web.evaluateJavascript("document.getElementById('ed').innerHTML") { r ->
            var src = try { JSONObject("{\"v\":$r}").getString("v") } catch (e: Exception) { return@evaluateJavascript }
            val imgs = ArrayList<String>()
            src = Regex("data:image/[a-zA-Z+]+;base64,[A-Za-z0-9+/=]+").replace(src) { imgs.add(it.value); "[[ANH${imgs.size}]]" }
            val et = EditText(this).apply { setText(src); textSize = 13f; minLines = 8; gravity = Gravity.TOP }
            AlertDialog.Builder(this, theme()).setTitle("Mã HTML").setView(et)
                .setPositiveButton("Áp dụng") { _, _ ->
                    var out = et.text.toString()
                    imgs.forEachIndexed { i, d -> out = out.replace("[[ANH${i + 1}]]", d) }
                    js("setHtml(" + JSONObject.quote(out) + ");mark();")
                }.setNegativeButton("Huỷ", null).show()
        }
    }

    private fun toggleQuote() {
        quoteOn = !quoteOn
        paintQuote()
        js("showQuote($quoteOn);")
    }

    private fun paintQuote() {
        val fg = if (quoteOn) Color.WHITE else ui.gray
        quoteBtn.text = (if (fwd) "Thư chuyển tiếp" else "Trích thư gốc") + (if (quoteOn) "" else " · Tắt")
        quoteBtn.setTextColor(fg)
        quoteBtn.background = ui.round(if (quoteOn) ui.blue else ui.segBg, 12)
        val ic = getDrawable(if (fwd) R.drawable.ic_btn_forward else R.drawable.ic_btn_reply)!!.mutate()
        ic.setTint(fg); ic.setBounds(0, 0, px(18), px(18))
        quoteBtn.setCompoundDrawablesRelative(ic, null, null, null)
    }

    /** Chọn font: các font phổ biến của Outlook; máy người nhận không có thì dùng font dự phòng cùng kiểu. */
    private fun fontDialog() {
        val names = arrayOf("Arial", "Calibri", "Segoe UI", "Tahoma", "Verdana", "Times New Roman", "Georgia", "Courier New")
        val css = arrayOf("Arial, sans-serif", "Calibri, sans-serif", "'Segoe UI', sans-serif", "Tahoma, sans-serif",
            "Verdana, sans-serif", "'Times New Roman', serif", "Georgia, serif", "'Courier New', monospace")
        AlertDialog.Builder(this, theme()).setTitle("Font chữ")
            .setItems(names) { _, i -> js("styleCmd('fontName'," + JSONObject.quote(css[i]) + ");") }.show()
    }

    /** Bảng màu cho chữ hoặc highlight. */
    private fun colorDialog(highlight: Boolean) {
        val colors = if (highlight) listOf("#FFFF00", "#00FF00", "#00FFFF", "#FF99CC", "#FFC000", "#BDD7EE", "#D9D9D9", "transparent")
        else listOf("#1B1B1B", "#7F7F7F", "#C00000", "#FF0000", "#ED7D31", "#00B050", "#0070C0", "#7030A0")
        val grid = android.widget.GridLayout(this).apply { columnCount = 4; setPadding(px(16), px(12), px(16), px(12)) }
        val dlg = AlertDialog.Builder(this, theme()).setTitle(if (highlight) "Highlight chữ" else "Màu chữ")
            .setView(LinearLayout(this).apply { gravity = Gravity.CENTER; addView(grid, WRAP, WRAP) }).create()
        for (c in colors) {
            val none = c == "transparent"
            val v = tv(if (none) "✕" else "", 18f, ui.gray, true).apply {
                gravity = Gravity.CENTER; contentDescription = if (none) "Bỏ highlight" else c
                background = ui.circle(if (none) Color.TRANSPARENT else Color.parseColor(c)).apply { setStroke(px(1), ui.gray) }
                setOnClickListener { js("styleCmd('" + (if (highlight) "hiliteColor" else "foreColor") + "','" + c + "');"); dlg.dismiss() }
            }
            grid.addView(v, android.widget.GridLayout.LayoutParams().apply { width = px(44); height = px(44); setMargins(px(8), px(8), px(8), px(8)) })
        }
        dlg.show()
    }

    private fun linkDialog() {
        val et = EditText(this).apply { hint = "https://"; setTextColor(ui.tx); setHintTextColor(ui.gray); inputType = InputType.TYPE_TEXT_VARIATION_URI; setSingleLine() }
        val box = LinearLayout(this).apply { setPadding(px(20), px(8), px(20), 0); addView(et, MATCH, WRAP) }
        AlertDialog.Builder(this, theme()).setTitle("Chèn liên kết").setView(box)
            .setPositiveButton("Chèn") { _, _ ->
                var u = et.text.toString().trim()
                if (u.isEmpty()) return@setPositiveButton
                if (!Regex("(?i)^(https?://|mailto:|tel:)").containsMatchIn(u)) u = "https://$u"
                js("insertLink(" + JSONObject.quote(u) + ");")
            }.setNegativeButton("Huỷ", null).show()
    }

    // ---------- chọn ảnh / tệp ----------
    private fun pick(type: String, req: Int) {
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), req)
        } catch (e: Exception) { Toast.makeText(this, "Không mở được trình chọn tệp", Toast.LENGTH_SHORT).show() }
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (res != RESULT_OK || data == null || (req != 51 && req != 52)) return
        val uris = ArrayList<Uri>()
        data.data?.let { uris.add(it) }
        data.clipData?.let { c -> for (i in 0 until c.itemCount) uris.add(c.getItemAt(i).uri) }
        Thread {
            for (u in uris.distinct()) {
                try { if (req == 51) addImage(u) else addFile(u) } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "Không đọc được tệp đã chọn", Toast.LENGTH_SHORT).show() }
                }
            }
        }.start()
    }

    private fun nameOf(u: Uri): String {
        contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) return c.getString(0).orEmpty() }
        return u.lastPathSegment.orEmpty().substringAfterLast('/').ifBlank { "tep" }
    }

    private fun mimeOf(u: Uri, name: String): String {
        val t = contentResolver.getType(u).orEmpty()
        if (t.isNotBlank() && t != "application/octet-stream") return t
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
    }

    private fun totalSize(): Long = atts.sumOf { it.file.length() }

    private fun addFile(u: Uri) {
        val name = nameOf(u)
        val dir = File(cacheDir, "compose").apply { mkdirs() }
        val f = File(dir, UUID.randomUUID().toString().take(8) + "_" + name.replace(Regex("[\\\\/:*?\"<>|]"), "_"))
        contentResolver.openInputStream(u)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } } ?: throw java.io.IOException()
        if (totalSize() + f.length() > MAX_TOTAL) {
            f.delete(); runOnUiThread { Toast.makeText(this, "Tổng dung lượng đính kèm vượt 18 MB", Toast.LENGTH_LONG).show() }; return
        }
        val a = Att(name, mimeOf(u, name), f)
        runOnUiThread { atts.add(a); refreshAtts() }
    }

    /** Ảnh chèn thẳng vào thân thư: thu nhỏ còn tối đa 1280 px, nén JPEG (PNG/GIF nhỏ thì giữ nguyên). */
    private fun addImage(u: Uri) {
        val name = nameOf(u)
        val raw = contentResolver.openInputStream(u)?.use { it.readBytes() } ?: throw java.io.IOException()
        val type = mimeOf(u, name)
        val keep = raw.size <= (if (sign) 80_000 else 250_000) && (type == "image/png" || type == "image/gif" || type == "image/jpeg")
        val bytes: ByteArray; val outType: String
        if (keep) { bytes = raw; outType = type } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, o)
            var ss = 1
            while (maxOf(o.outWidth, o.outHeight) / ss > 2560) ss *= 2
            val bm = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = ss }) ?: throw java.io.IOException()
            val k = (if (sign) 480f else 1280f) / maxOf(bm.width, bm.height)
            val sc = if (k < 1f) Bitmap.createScaledBitmap(bm, (bm.width * k).toInt(), (bm.height * k).toInt(), true) else bm
            val bo = ByteArrayOutputStream()
            val png = sign && type == "image/png"   // giữ nền trong suốt của logo
            sc.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 82, bo)
            bytes = bo.toByteArray(); outType = if (png) "image/png" else "image/jpeg"
        }
        val uri = "data:" + outType + ";base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
        runOnUiThread {
            if (!sign) js("insertImg(" + JSONObject.quote(uri) + ");")
            else AlertDialog.Builder(this, theme()).setTitle("Cỡ ảnh").setItems(arrayOf("Nhỏ", "Vừa", "Lớn")) { _, i ->
                js("insertImg(" + JSONObject.quote(uri) + "," + intArrayOf(100, 200, 360)[i] + ");")
            }.show()
        }
    }

    private fun refreshAtts() {
        attRow.removeAllViews()
        attScroll.visibility = if (atts.isEmpty()) View.GONE else View.VISIBLE
        for (a in atts) {
            val chip = tv(a.name + "  ·  " + sizeOf(a.file.length()) + "  ✕", 13f, ui.tx, false).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE; maxWidth = px(320)
                setPadding(px(12), px(8), px(12), px(8)); background = ui.round(ui.cardBg, 12)
                // biểu tượng đúng định dạng tệp: Excel xanh lá, Word xanh dương, PDF đỏ...
                setCompoundDrawablesRelativeWithIntrinsicBounds(FileIcons.drawable(a.name, a.type, px(22)), null, null, null)
                compoundDrawablePadding = px(8)
                setOnClickListener {
                    AlertDialog.Builder(this@MailComposeActivity, theme()).setTitle(a.name)
                        .setPositiveButton("Gỡ tệp") { _, _ -> a.file.delete(); atts.remove(a); refreshAtts() }.setNegativeButton("Giữ", null).show()
                }
            }
            attRow.addView(chip, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = px(8) })
        }
    }

    private fun sizeOf(n: Long) = if (n >= 1_000_000) "%.1f MB".format(n / 1_000_000.0) else "${maxOf(1L, n / 1000)} KB"

    // ---------- gửi ----------
    private fun emails(s: String): List<String> =
        s.split(',', ';', '\n', ' ').map { it.trim().trim('<', '>') }.filter { it.isNotEmpty() }

    private fun send() {
        if (sending) return
        if (!Mail.smtpConfigured(this)) { Toast.makeText(this, "Chưa cài đặt gửi thư (SMTP). Vào Cài đặt > Hộp thư.", Toast.LENGTH_LONG).show(); return }
        val to = emails(toEt.text.toString()); val cc = emails(ccEt.text.toString())
        val bad = (to + cc).firstOrNull { !Regex("^[^@\\s<>\"]+@[^@\\s<>\"]+\\.[^@\\s<>\"]+$").matches(it) }
        if (to.isEmpty()) { Toast.makeText(this, "Chưa có người nhận", Toast.LENGTH_SHORT).show(); return }
        if (bad != null) { Toast.makeText(this, "Địa chỉ không hợp lệ: $bad", Toast.LENGTH_LONG).show(); return }
        val subject = subjEt.text.toString().trim().ifBlank { "(Không có tiêu đề)" }
        sending = true; sendBtn.alpha = 0.5f
        web.evaluateJavascript("getContent()") { r ->
            val o = try { JSONObject(JSONObject("{\"v\":$r}").getString("v")) } catch (e: Exception) { null }
            if (o == null) { sending = false; sendBtn.alpha = 1f; Toast.makeText(this, "Không đọc được nội dung thư", Toast.LENGTH_SHORT).show(); return@evaluateJavascript }
            val html0 = o.optString("html"); val text0 = o.optString("text").trim()
            if ((text0.isEmpty() || o.optBoolean("empty")) && !(html0.contains("<img") && !o.optBoolean("empty")) && atts.isEmpty()) {
                sending = false; sendBtn.alpha = 1f; Toast.makeText(this, "Thư chưa có nội dung", Toast.LENGTH_SHORT).show(); return@evaluateJavascript
            }
            showProg(true); setProg(6, "Đang chuẩn bị thư…")
            val app = applicationContext
            Thread {
                // ảnh data: trong thân thư → ảnh nhúng cid
                val inl = ArrayList<MailSend.Part>()
                var html = html0
                val seen = HashMap<String, String>()
                html = Regex("src=\"data:(image/[a-zA-Z0-9.+-]+);base64,([A-Za-z0-9+/=]+)\"").replace(html) { m ->
                    val key = m.groupValues[2]
                    val cid = seen.getOrPut(key) {
                        val c = "img" + (inl.size + 1) + "." + UUID.randomUUID().toString().take(8) + "@viethub"
                        val ext = when (m.groupValues[1]) { "image/png" -> "png"; "image/gif" -> "gif"; "image/webp" -> "webp"; else -> "jpg" }
                        inl.add(MailSend.Part(inlineNames[key] ?: ("anh" + (inl.size + 1) + "." + ext), m.groupValues[1], Base64.decode(key, Base64.DEFAULT), c)); c
                    }
                    "src=\"cid:$cid\""
                }
                val full = "<html><head><meta charset=\"utf-8\"></head><body style=\"font-family:'Segoe UI',Calibri,Arial,sans-serif;font-size:15px;color:#1b1b1b\">$html</body></html>"
                val parts = atts.map { MailSend.Part(it.name, it.type, it.file.readBytes()) }
                val err = Mail.sendRich(app, to, cc, subject, text0, full, inl, parts, inReplyTo) { pc, label -> runOnUiThread { if (sending) setProg(pc, label) } }
                runOnUiThread {
                    if (err != null) { sending = false; sendBtn.alpha = 1f; showProg(false) }
                    if (err == null) {
                        setProg(100, "Đã gửi ✓")
                        MailContacts.remember(app, to + cc)
                        val now = System.currentTimeMillis()
                        NotifStore.addOutgoing(this, "mail:out:$now|$uid", Mail.PKG, Mail.APP, itemTitle.ifBlank { to.first() }, text0.take(400), now)
                        Toast.makeText(this, if (isNew) "Đã gửi thư" else if (fwd) "Đã chuyển tiếp thư" else "Đã gửi thư trả lời", Toast.LENGTH_SHORT).show()
                        cleanup()
                        progTrack.postDelayed({ if (!isFinishing) finish() }, 450)    // cho thấy thanh đầy 100% rồi mới đóng
                    } else Toast.makeText(this, err, Toast.LENGTH_LONG).show()
                }
            }.start()
        }
    }

    /** Bật / tắt thanh tiến độ gửi (thế chỗ thanh Huỷ · Gửi). */
    private fun showProg(on: Boolean) {
        bar.visibility = if (on) View.GONE else View.VISIBLE
        prog.visibility = if (on) View.VISIBLE else View.GONE
        if (on) { progFill.layoutParams = progFill.layoutParams.apply { width = 0 }; progText.text = "" }
    }

    /** Đặt tiến độ 0..100 và nhãn; thanh chạy mượt tới mức mới (không bao giờ lùi). */
    private fun setProg(pct: Int, label: String) {
        val w = progTrack.width
        if (w == 0) { progTrack.post { if (sending) setProg(pct, label) }; return }
        val p = pct.coerceIn(0, 100)
        progText.text = if (p in 1..99) "$label  $p%" else label
        val from = progFill.layoutParams.width
        val to = maxOf(from, (w * p / 100f).toInt())
        android.animation.ValueAnimator.ofInt(from, to).apply {
            duration = 260
            addUpdateListener { progFill.layoutParams = progFill.layoutParams.apply { width = it.animatedValue as Int } }
            start()
        }
    }

    private fun cleanup() { try { File(cacheDir, "compose").deleteRecursively() } catch (e: Exception) { } }

    override fun onBackPressed() {
        if (sending) return
        web.evaluateJavascript("document.getElementById('ed').dataset.dirty||''") { r ->
            val dirty = r != null && r.trim('"').isNotEmpty() && r != "null"
            if (!dirty && atts.isEmpty() && !(sign && plainEt.text.toString() != plain0)) { cleanup(); finish(); return@evaluateJavascript }
            AlertDialog.Builder(this, theme()).setMessage(if (sign) "Bỏ thay đổi chữ ký?" else "Bỏ thư đang soạn?")
                .setPositiveButton("Bỏ") { _, _ -> cleanup(); finish() }.setNegativeButton("Tiếp tục soạn", null).show()
        }
    }

    override fun onDestroy() { try { web.destroy() } catch (e: Exception) { }; super.onDestroy() }

    // ---------- trang soạn thảo ----------
    private fun editorPage(): String {
        val css = "html,body{margin:0;padding:0;background:#fff}" +
            "#ed{min-height:100%;box-sizing:border-box;padding:12px 10px 40vh;font-family:'Segoe UI',Calibri,Roboto,Arial,sans-serif;font-size:16px;line-height:1.45;color:#1b1b1b;outline:none;word-wrap:break-word}" +
            "#ed img{max-width:100%;height:auto}#ed table{max-width:100%}" +
            "#quote{margin-top:14px;padding-left:12px;border-left:3px solid #c8c8c8;color:#555;font-size:14.5px}" +
            "#quote .qh{color:#777;margin-bottom:8px}#quote pre{white-space:pre-wrap;font-family:inherit;margin:0}" +
            "#ed a{color:#0a58ca}#ed blockquote{margin:6px 0;padding-left:10px;border-left:3px solid #ddd}"
        val script = """
var ed=document.getElementById('ed');
var DROP={SCRIPT:1,STYLE:1,HEAD:1,TITLE:1,IFRAME:1,OBJECT:1,EMBED:1,FORM:1,INPUT:1,BUTTON:1,SELECT:1,TEXTAREA:1,LINK:1,META:1,SVG:1,MATH:1,AUDIO:1,VIDEO:1,CANVAS:1,NOSCRIPT:1,BASE:1};
var KEEP={A:1,B:1,STRONG:1,I:1,EM:1,U:1,S:1,STRIKE:1,P:1,DIV:1,SPAN:1,BR:1,UL:1,OL:1,LI:1,H1:1,H2:1,H3:1,H4:1,H5:1,H6:1,BLOCKQUOTE:1,PRE:1,CODE:1,TABLE:1,THEAD:1,TBODY:1,TFOOT:1,TR:1,TD:1,TH:1,IMG:1,FONT:1,HR:1,SUP:1,SUB:1,CENTER:1};
var STY=/^(color|background-color|font-weight|font-style|font-size|font-family|text-align|text-decoration|border(-top|-bottom|-left|-right)?(-width|-style|-color)?|border-collapse|padding(-top|-bottom|-left|-right)?|margin(-top|-bottom|-left|-right)?|width|max-width|vertical-align)$/;
function cleanStyle(s){var out=[];(s||'').split(';').forEach(function(d){var i=d.indexOf(':');if(i<0)return;var k=d.slice(0,i).trim().toLowerCase(),v=d.slice(i+1).trim();
 if(STY.test(k)&&!/url\(|expression|javascript|@import|[<>]/i.test(v))out.push(k+':'+v);});return out.join(';');}
function clean(node,into){
 for(var c=node.firstChild;c;c=c.nextSibling){
  if(c.nodeType===3){into.appendChild(document.createTextNode(c.nodeValue));continue;}
  if(c.nodeType!==1)continue;
  var t=c.tagName;
  if(DROP[t])continue;
  if(!KEEP[t]){clean(c,into);continue;}
  if(t==='IMG'){var s=c.getAttribute('src')||'';if(!/^data:image\/(png|jpe?g|gif|webp);base64,[A-Za-z0-9+\/=]+$/i.test(s))continue;
   var im=document.createElement('img');im.setAttribute('src',s);var w=c.getAttribute('width');if(w&&/^[0-9]{1,4}${'$'}/.test(w))im.setAttribute('width',w);into.appendChild(im);continue;}
  var e=document.createElement(t.toLowerCase());
  if(t==='A'){var h=(c.getAttribute('href')||'').trim();if(/^(https?:|mailto:|tel:)/i.test(h)){e.setAttribute('href',h);e.setAttribute('rel','noopener');}}
  ['colspan','rowspan','align','valign'].forEach(function(a){var v=c.getAttribute(a);if(v&&/^[a-z0-9]{1,10}${'$'}/i.test(v))e.setAttribute(a,v);});
  var st=cleanStyle(c.getAttribute('style'));if(st)e.setAttribute('style',st);
  clean(c,e);into.appendChild(e);
 }
}
function mark(){ed.dataset.dirty='1';}
ed.addEventListener('input',mark);
function focusEd(){ed.focus();mark();}
// nhớ vùng đang bôi đen để áp font / màu sau khi hộp thoại đóng
var lastSel=null;
document.addEventListener('selectionchange',function(){var s=getSelection();if(s.rangeCount&&ed.contains(s.anchorNode))lastSel=s.getRangeAt(0).cloneRange();});
function styleCmd(c,v){ed.focus();if(lastSel){var s=getSelection();s.removeAllRanges();s.addRange(lastSel);}
 document.execCommand('styleWithCSS',false,true);document.execCommand(c,false,v);document.execCommand('styleWithCSS',false,false);mark();report();}
// báo trạng thái định dạng tại con trỏ cho thanh công cụ (qua tiêu đề trang, không cần cầu nối JS)
function report(){
 var s=getSelection();if(!s.rangeCount||!ed.contains(s.anchorNode))return;
 var f=['S'];
 ['bold','italic','underline','justifyLeft','justifyCenter','justifyRight','insertUnorderedList'].forEach(function(c){f.push(document.queryCommandState(c)?1:0);});
 var n=s.anchorNode,a=0;while(n&&n!==ed){if(n.nodeName==='A')a=1;n=n.parentNode;}
 f.push(a);
 var fn=String(document.queryCommandValue('fontName')||'').split(',')[0].replace(/["']/g,'').trim().toLowerCase();
 f.push(fn&&fn!=='segoe ui'?1:0);
 function col(c,skip){var m=String(document.queryCommandValue(c)||'').match(/[0-9.]+/g);if(!m||m.length<3||(m.length>3&&+m[3]===0))return '';var v=m.slice(0,3).join(',');return v===skip?'':v;}
 f.push(col('foreColor','27,27,27'));f.push(col('backColor','255,255,255'));
 document.title=f.join(';');
}
document.addEventListener('selectionchange',report);
ed.addEventListener('input',report);
var qEl=null;
function setQuote(s){
 var i=s.indexOf('\u0001');var headHtml=s.slice(0,i),body=s.slice(i+1);
 var doc=new DOMParser().parseFromString(body,'text/html');
 var q=document.createElement('div');q.id='quote';
 var h=document.createElement('div');h.className='qh';
 // phần đầu "Vào ..., X đã viết:" do ứng dụng tạo (đã mã hoá ký tự), vẫn đi qua DOMParser
 var hd=new DOMParser().parseFromString(headHtml,'text/html');clean(hd.body,h.appendChild(document.createElement('span')));
 q.appendChild(h);
 var holder=document.createElement('div');clean(doc.body,holder);q.appendChild(holder);
 qEl=q;
 if(!ed.firstChild){var p=document.createElement('div');p.appendChild(document.createElement('br'));ed.appendChild(p);}
 ed.appendChild(q);
 var f=ed.firstChild;try{var r=document.createRange();r.setStart(f,0);r.collapse(true);var sel=getSelection();sel.removeAllRanges();sel.addRange(r);}catch(x){}
}
function showQuote(on){if(!qEl)return;if(on){if(!qEl.parentNode)ed.appendChild(qEl);}else if(qEl.parentNode){qEl.parentNode.removeChild(qEl);}}
function insertImg(u,w){ed.focus();document.execCommand('insertHTML',false,'<img src="'+u+'"'+(w?' width="'+w+'"':'')+'><br>');mark();}
function safeInto(h,el){clean(new DOMParser().parseFromString(h,'text/html').body,el);}
function setHtml(h){ed.innerHTML='';safeInto(h,ed);}
function blank(){var p=document.createElement('div');p.appendChild(document.createElement('br'));return p;}
function setSig(h){var s=document.createElement('div');s.id='sig';safeInto(h,s);
 if(!ed.firstChild)ed.appendChild(blank());
 var at=(qEl&&qEl.parentNode)?qEl:null;ed.insertBefore(blank(),at);ed.insertBefore(s,at);}
function insertLink(u){ed.focus();var s=getSelection();if(s&&!s.isCollapsed){document.execCommand('createLink',false,u);}else{document.execCommand('insertHTML',false,'<a href="'+u.replace(/"/g,'')+'">'+u.replace(/[<>&"]/g,'')+'</a>&nbsp;');}mark();}
// dán: chỉ lấy chữ thuần, không đưa HTML lạ vào thư
ed.addEventListener('paste',function(e){e.preventDefault();var t=(e.clipboardData||window.clipboardData).getData('text/plain');document.execCommand('insertText',false,t);});
function getContent(){
 var tx=ed.innerText||ed.textContent||'';
 var q=ed.querySelector('#quote');
 if(q){var qt=q.innerText||'';var main=tx.replace(qt,'').trim();tx=main+'\n\n'+qt.split('\n').map(function(l){return '> '+l;}).join('\n');}
 var c=ed.cloneNode(true);
 var e=ed.cloneNode(true);var s=e.querySelector('#sig');if(s)s.remove();
 return JSON.stringify({html:c.innerHTML,text:tx,empty:!e.textContent.trim()&&!e.querySelector('img')});}
"""
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src data:; style-src 'unsafe-inline'; script-src 'nonce-" + nonce + "'\">" +
            "<style>" + css + "</style></head><body><div id=\"ed\" contenteditable=\"true\"></div>" +
            "<script nonce=\"" + nonce + "\">" + script + "</script></body></html>"
    }
}
