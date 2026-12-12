package com.vikey.hub

import android.animation.ArgbEvaluator
import android.animation.LayoutTransition
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Hộp thư hợp nhất: danh sách thông báo, lọc theo ứng dụng, tìm kiếm, trả lời nhanh. */
class MainActivity : Activity() {
    private lateinit var ui: Ui
    private var builtDark = false
    private lateinit var sub: TextView
    private lateinit var banner: LinearLayout
    private lateinit var frame: FrameLayout
    private lateinit var searchBox: EditText
    private var searchMode = false     // đang gõ ở ô tìm kiếm: ẩn thanh Tab và 2 nút nổi
    private var searchFaded = false    // đã mờ xong và ẩn hẳn
    private var searchKbSeen = false   // bàn phím đã hiện trong lượt tìm này
    private lateinit var backBar: TextView
    private lateinit var tabBar: LinearLayout
    private lateinit var tabBox: FrameLayout
    private lateinit var newMailBtn: View
    private lateinit var unreadMailBtn: LinearLayout
    private lateinit var mailBadge: android.widget.TextView
    private var mailUnread = 0
    private var mailUnreadOnly = false
    private var actionBar: LinearLayout? = null
    private lateinit var indicator: View
    private val tabCol = IntArray(4)
    private var lastTab = -1
    private var lastUnread = 0
    private var pagerActive = false
    private var pagerDir = 0
    private var pagerFrom = ""
    private var pagerTo = ""
    private var pagerFromPos = 0
    private var pagerFromOff = 0
    private var pagerP = 0f
    private var pagerGhost: ImageView? = null
    private var pagerAnim: ValueAnimator? = null
    private var dragPager = false
    private var dragDir = 0
    private lateinit var outerView: FrameLayout
    private var dragX0 = 0f
    private var dragY0 = 0f
    private var dragArmed = false
    private var dragging = false
    private var pulling = false
    private var refreshing = false
    private lateinit var pullHint: TextView
    private var vt: VelocityTracker? = null
    private val touchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }
    private val tabKeys = listOf("all", "unread", "mail", "apps")
    private val tabBgs = ArrayList<LinearLayout>()
    private val tabIcons = ArrayList<ImageView>()
    private val tabLabels = ArrayList<TextView>()
    private lateinit var unreadBadge: TextView
    private lateinit var list: ListView
    // ---- máy gập / màn hình rộng: danh sách bên trái, hội thoại bên phải ----
    private var builtWide = false                   // bố cục đã dựng là 2 khung hay 1 khung
    private val wide: Boolean get() = builtWide
    /** Bề rộng thật của cửa sổ (dp). Android 11+ đọc thẳng từ cửa sổ nên đúng ngay khi máy gập vừa mở / gập, không phụ thuộc cấu hình cũ. */
    private fun winWidthDp(): Float =
        if (Build.VERSION.SDK_INT >= 30) windowManager.currentWindowMetrics.bounds.width() / resources.displayMetrics.density
        else resources.configuration.screenWidthDp.toFloat()
    /** Cửa sổ vừa đổi giữa màn hẹp và màn rộng (gập / mở máy, chia đôi màn hình) mà bố cục chưa đổi theo: dựng lại. */
    private fun checkFoldChange(): Boolean {
        if (isFinishing || (winWidthDp() >= 600f) == builtWide) return false
        recreate(); return true
    }
    private var detail: FrameLayout? = null          // khung bên phải (chỉ có khi wide)
    private var placeholder: View? = null            // nội dung khung phải khi chưa chọn cuộc trò chuyện
    private var curHost: ConvHost? = null            // cuộc trò chuyện đang mở
    private var selConv: String? = null              // dòng đang được tô sáng trong danh sách
    private var openKey: String? = null              // giữ lại khi gập / mở máy (Activity dựng lại)
    private var pendingRestore: String? = null
    private var mailReader: MailReader? = null       // thư đang đọc trong khung phải
    private var paneW = 0
    /** Cỡ chữ khung phải (80–200%), chỉ áp dụng khi màn hình rộng. */
    private fun paneScale() = if (wide) prefs.getInt("paneText", 100) / 100f else 1f
    private lateinit var empty: TextView
    private lateinit var btnRead: TextView
    // ---- nút cập nhật ở đầu màn hình: Phiên bản mới nhất / Cập nhật / Đang tải % / Đang cài đặt % ----
    private enum class Upd { NONE, IDLE, CHECKING, NEW, DL, INST }
    private var upd = Upd.NONE
    private var updInfo: Updater.Info? = null
    private var updPulse: android.animation.Animator? = null
    private var updTok = 0
    private var instSession = -1
    private lateinit var updBox: FrameLayout
    private var updClip: android.graphics.drawable.ClipDrawable? = null   // vệt sáng tiến độ, vẽ trong nền nút (không dùng view con MATCH_PARENT)
    private var updFillAnim: ValueAnimator? = null
    private lateinit var updContent: LinearLayout
    private lateinit var updIcon: TextView
    private lateinit var updTitle: TextView
    private lateinit var updSub: TextView
    private var gearView: ImageView? = null
    private var updColV: View? = null   // cột chữ của nút cập nhật (ẩn khi thu gọn ở màn hình rộng)

    private fun updBusy() = upd == Upd.CHECKING || upd == Upd.DL || upd == Upd.INST

    /** Đồng bộ nút theo việc đã biết có bản mới hay chưa (không đụng khi đang kiểm tra / tải / cài). */
    private fun showUpdateButton() {
        if (updBusy()) return
        val v = Updater.pending(this)
        val target = if (v == null) Upd.IDLE else Upd.NEW
        if (target == upd && (target != Upd.NEW || updPulse != null)) return
        setUpd(target)
    }

    /**
     * Nút Cập nhật kiểu VietKey: viên thuốc xanh gradient, ô tròn mờ chứa biểu tượng (↑ / ↓ / …) + tiêu đề đậm + dòng phụ nhỏ.
     * NEW: "Cập nhật · build N" nhấp nhô; CHECKING / DL / INST: cùng viên thuốc, dòng phụ là % (có vệt sáng chạy theo tiến độ).
     * IDLE: viên thuốc xám mờ, ô tròn ✓ và chữ "Phiên bản / mới nhất"; chạm để kiểm tra lại.
     */
    private fun setUpd(s: Upd) {
        val was = upd; upd = s
        val tok = ++updTok
        updPulse?.cancel(); updPulse = null
        updBox.animate().cancel(); updContent.animate().cancel(); updFillAnim?.cancel()
        updBox.scaleX = 1f; updBox.scaleY = 1f
        val solid = s != Upd.IDLE && s != Upd.NONE   // viên thuốc xanh; IDLE là viên thuốc xám mờ
        val grad = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF38A1FF.toInt(), 0xFF0062E0.toInt()))
            .apply { cornerRadius = px(18).toFloat() }
        if (s == Upd.DL || s == Upd.INST) {
            val clip = android.graphics.drawable.ClipDrawable(ColorDrawable(0x33FFFFFF), Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL)
            clip.level = 0; updClip = clip
            updBox.background = android.graphics.drawable.LayerDrawable(arrayOf(grad, clip))
        } else {
            updClip = null
            updBox.background = if (solid) grad else ui.round((ui.segBg and 0x00FFFFFF) or 0x66000000, 18)
        }
        updBox.elevation = if (solid) px(2).toFloat() else 0f
        // Màn hình rộng (khung danh sách hẹp): nút thu gọn để không đè lên tên "VietHub" — bản mới nhất chỉ còn ô tròn ✓
        val compact = wide
        val iconOnly = compact && s == Upd.IDLE
        updBox.minimumWidth = px(if (compact) 0 else 104)   // giữ bề rộng ổn định khi % đổi từ 0 tới 100 (chỉ ở điện thoại)
        updContent.setPadding(px(4), px(4), px(if (iconOnly) 4 else if (compact) 9 else 11), px(4))
        updColV?.visibility = if (iconOnly) View.GONE else View.VISIBLE
        updSub.visibility = if (compact && s == Upd.NEW) View.GONE else View.VISIBLE
        val a = if (s == Upd.IDLE) 0.55f else 1f
        val apply = Runnable {
            if (tok != updTok) return@Runnable
            val build = prefs.getLong("updBuild", 0L)
            updIcon.background = ui.circle(if (solid) 0x33FFFFFF else 0x268E8E93)
            updIcon.setTextColor(if (solid) Color.WHITE else ui.gray)
            updIcon.text = when (s) { Upd.NEW -> "↑"; Upd.DL -> "↓"; Upd.IDLE -> "✓"; else -> "…" }
            updTitle.text = when (s) {
                Upd.NEW -> "Cập nhật"; Upd.CHECKING -> "Đang kiểm tra"; Upd.DL -> "Đang tải"; Upd.INST -> "Đang cài"
                else -> "Phiên bản"
            }
            updSub.text = when (s) {
                Upd.NEW -> "build $build"; Upd.CHECKING -> "chờ một chút"; Upd.DL -> "0%"; Upd.INST -> "chờ một chút"
                else -> "mới nhất"
            }
            updTitle.textSize = if (compact && solid) 11.5f else if (solid) 12.5f else 11.5f
            updTitle.setTextColor(if (solid) Color.WHITE else ui.gray)
            updSub.textSize = if (solid) 9.5f else 11.5f
            updSub.setTypeface(null, if (solid) Typeface.NORMAL else Typeface.BOLD)
            updSub.setTextColor(if (solid) 0xD9FFFFFF.toInt() else ui.gray)
            updContent.animate().alpha(a).setDuration(180).start()
            when (s) {
                Upd.CHECKING -> updPulse = ObjectAnimator.ofFloat(updContent, "alpha", 0.55f, 1f).apply {
                    duration = 650; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE; start()
                }
                Upd.NEW -> {
                    if (was != Upd.NEW) {
                        updBox.scaleX = 0.6f; updBox.scaleY = 0.6f
                        updBox.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(OvershootInterpolator(2.2f)).start()
                    }
                    updPulse = ObjectAnimator.ofPropertyValuesHolder(updBox,
                        PropertyValuesHolder.ofFloat("scaleX", 1f, 1.04f), PropertyValuesHolder.ofFloat("scaleY", 1f, 1.04f)).apply {
                        duration = 900; startDelay = 450; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE; start()
                    }
                }
                else -> {}
            }
        }
        if (updTitle.text.isNullOrEmpty()) { updContent.alpha = 0f; apply.run() }
        else updContent.animate().alpha(0f).setDuration(110).withEndAction(apply).start()
    }

    /** Dòng phụ "N%" và vệt sáng chạy theo tiến độ tải / cài. */
    private fun updProgress(p: Int) {
        updSub.text = "$p%"
        val clip = updClip ?: return
        updFillAnim?.cancel()
        updFillAnim = ValueAnimator.ofInt(clip.level, p.coerceIn(0, 100) * 100).apply {
            duration = 200; interpolator = DecelerateInterpolator()
            addUpdateListener { clip.level = it.animatedValue as Int }
            start()
        }
    }

    private fun onUpdTap() {
        when (upd) {
            Upd.IDLE, Upd.NONE -> checkUpdateNow(false)
            Upd.NEW -> {
                val i = updInfo
                if (i != null && i.build > Updater.currentBuild(this)) startUpdate(i) else checkUpdateNow(true)
            }
            else -> {}
        }
    }

    private fun checkUpdateNow(thenStart: Boolean) {
        if (updBusy()) return
        setUpd(Upd.CHECKING)
        val t0 = System.currentTimeMillis()
        Thread {
            val r = try { Result.success(Updater.latest()) } catch (e: Exception) { Result.failure<Updater.Info>(e) }
            val wait = (800 - (System.currentTimeMillis() - t0)).coerceAtLeast(0)
            updBox.postDelayed({
                if (isFinishing) return@postDelayed
                val info = r.getOrNull()
                upd = Upd.NONE
                if (info == null) {
                    val e = r.exceptionOrNull()
                    toast("Lỗi: " + (e?.message ?: e?.javaClass?.simpleName ?: "không rõ"))
                    showUpdateButton()
                } else {
                    Updater.remember(this, info); updInfo = info
                    showUpdateButton()
                    if (info.build > Updater.currentBuild(this)) { if (thenStart) startUpdate(info) }
                    else toast("Bạn đang dùng bản mới nhất")
                }
            }, wait)
        }.start()
    }

    private fun startUpdate(info: Updater.Info) {
        if (!packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, "Bật “Cho phép từ nguồn này”, rồi quay lại chạm nút Cập nhật", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:$packageName")))
            return
        }
        setUpd(Upd.DL)
        Thread {
            val r = try {
                Result.success(Updater.download(this, info) { p -> runOnUiThread { if (upd == Upd.DL) updProgress(p) } })
            } catch (e: Exception) { Result.failure<java.io.File>(e) }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                val f = r.getOrNull()
                if (f == null) {
                    val e = r.exceptionOrNull()
                    toast("Lỗi tải: " + (e?.message ?: e?.javaClass?.simpleName ?: "không rõ"))
                    upd = Upd.NONE; showUpdateButton(); return@runOnUiThread
                }
                setUpd(Upd.INST)
                try { instSession = Updater.install(this, f) } catch (e: Exception) {
                    toast("Lỗi cài đặt: " + (e.message ?: e.javaClass.simpleName))
                    instSession = -1; upd = Upd.NONE; showUpdateButton()
                }
            }
        }.start()
    }

    /** % cài đặt do hệ thống báo về (PackageInstaller). Cài xong thì Android khởi động lại VietHub bản mới. */
    private val sessionCb = object : PackageInstaller.SessionCallback() {
        override fun onCreated(id: Int) {}
        override fun onBadgingChanged(id: Int) {}
        override fun onActiveChanged(id: Int, active: Boolean) {}
        override fun onProgressChanged(id: Int, progress: Float) {
            if (id != instSession || upd != Upd.INST) return
            val p = (progress * 100).toInt().coerceIn(0, 100)
            updProgress(p)
        }
        override fun onFinished(id: Int, success: Boolean) {
            if (id != instSession) return
            instSession = -1
            if (!success && upd == Upd.INST) { upd = Upd.NONE; showUpdateButton() }   // lý do (huỷ / lỗi) do InstallReceiver báo
        }
    }
    private lateinit var btnDel: TextView
    private lateinit var cellRead: LinearLayout
    private lateinit var cellDel: LinearLayout
    private lateinit var icRead: ImageView
    private lateinit var icDel: ImageView
    private var armed = false                       // nút Xoá tất cả đang chờ bấm lần 2
    private val disarmTask = Runnable { armed = false; styleButtons() }

    /** all | unread | pinned | apps (danh sách ứng dụng) | pkg:<tên gói> (trong tab Ứng dụng) */
    private var filter = "all"
    private var query = ""
    private var shown: List<NotifStore.Item> = emptyList()

    /** Một dòng của danh sách: tiêu đề nhóm ứng dụng, thông báo, hoặc nút "Xem thêm". */
    private sealed class Row {
        class Head(val pkg: String, val app: String, val total: Int, val unread: Int, val collapsed: Boolean, val pinned: Boolean) : Row()
        class Conv(val c: Conversation, val grouped: Boolean) : Row()
        class More(val pkg: String, val hidden: Int, val expanded: Boolean) : Row()
        class App(val pkg: String, val app: String, val total: Int, val unread: Int, val pinned: Boolean) : Row()
        /** Tiêu đề mục kết quả tìm kiếm ("Thư", "Tệp đính kèm"). */
        class Section(val title: String, val count: Int) : Row()
        /** Một tệp đính kèm khớp từ khoá. */
        class File(val h: AttachIndex.Hit) : Row()
    }
    /** Một cuộc trò chuyện = mọi tin (đến và do bạn gửi) của cùng một đối tượng trong cùng ứng dụng, mới nhất ở đầu. */
    private class Conversation(val items: List<NotifStore.Item>) {
        val latest get() = items[0]
        val pkg get() = latest.pkg
        val app get() = latest.app
        val title get() = latest.title
        val time get() = latest.time
        val unread get() = items.count { !it.read && !it.out }
        val pinned get() = items.any { it.pinned }
        /** Khoá thông báo gốc dùng để trả lời: của tin đến mới nhất. */
        val conv get() = latest.conv
        val replyKey get() = (items.firstOrNull { !it.out } ?: latest).key
    }
    private var snap: List<NotifStore.Item> = emptyList()
    private var rows: List<Row> = emptyList()
    private val expanded = HashSet<String>()   // nhóm đã bấm "Xem thêm"
    private val PREVIEW = 3                    // số thông báo mới nhất hiện sẵn trong mỗi nhóm
    private val prefs by lazy { getSharedPreferences("hub", MODE_PRIVATE) }
    private val adapter = Adapter()
    private val uiHandler = Handler(Looper.getMainLooper())
    private val refreshRun = Runnable { refresh() }
    /** Đồng bộ thư / nhiều thông báo dồn dập chỉ vẽ lại một lần (tránh nhóm lại cả nghìn dòng nhiều lần liên tiếp). */
    private val onChange: () -> Unit = { uiHandler.removeCallbacks(refreshRun); uiHandler.postDelayed(refreshRun, 80L) }

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun px(v: Int) = ui.px(v)
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun tv(text: String, sp: Float, color: Int, bold: Boolean) = TextView(this).apply {
        this.text = text; textSize = sp; setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
    }

    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ui = Ui(this); builtDark = ui.dark
        builtWide = winWidthDp() >= 600f
        pendingRestore = b?.getString("openConv")
        if (wide) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)   // ô trả lời ở khung phải co lại khi bàn phím mở
        window.statusBarColor = ui.bg
        window.navigationBarColor = ui.bg
        window.decorView.systemUiVisibility = if (ui.dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setContentView(build())
        // máy gập: tự đổi giao diện ngay khi cửa sổ đổi rộng / hẹp, kể cả khi hệ thống không tự dựng lại màn hình
        window.decorView.addOnLayoutChangeListener { _, l, _, r, _, ol, _, orr, _ ->
            if (r - l != orr - ol) window.decorView.post { checkFoldChange() }
        }
        try { packageManager.packageInstaller.registerSessionCallback(sessionCb, Handler(Looper.getMainLooper())) } catch (e: Exception) { }
        NotifStore.listen(onChange)
        NotifStore.purge(this)
        // 1.102: bỏ ảnh bên phải đã lưu nhầm là avatar (chạy một lần, ở luồng nền)
        if (getSharedPreferences("hub", MODE_PRIVATE).getInt("imgFix", 0) < 1) Thread {
            try { NotifStore.dropAvatarImages(applicationContext) } catch (e: Exception) { }
            getSharedPreferences("hub", MODE_PRIVATE).edit().putInt("imgFix", 1).apply()
        }.start()
        // 1.104: cuộc gọi Zalo đã gom chung chuyển về đúng cuộc hội thoại từng người (chạy một lần, ở luồng nền)
        if (getSharedPreferences("hub", MODE_PRIVATE).getInt("zaloCallFix", 0) < 2) Thread {
            try { NotifStore.regroupZaloCalls(applicationContext) } catch (e: Exception) { }
            getSharedPreferences("hub", MODE_PRIVATE).edit().putInt("zaloCallFix", 2).apply()
        }.start()
        // OTA: tự kiểm tra bản mới trên GitHub (nền, tối đa 6 giờ một lần)
        Updater.autoCheck(this) { i ->
            runOnUiThread {
                if (!isFinishing) { updInfo = i; showUpdateButton(); toast("Có bản mới VietHub ${i.version}. Chạm nút “Cập nhật” để cài.") }
            }
        }
        showUpdateButton()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        openKey?.let { out.putString("openConv", it) }
    }

    override fun onPause() {
        disarmNow()
        if (pagerActive) { pagerAnim?.cancel(); pagerAnim = null; applyPager(0f); finishPager(false) }
        updPulse?.cancel(); updPulse = null
        super.onPause()
    }

    override fun onDestroy() {
        mailReader?.destroy(); mailReader = null
        NotifStore.unlisten(onChange)
        uiHandler.removeCallbacks(refreshRun)
        try { packageManager.packageInstaller.unregisterSessionCallback(sessionCb) } catch (e: Exception) { }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (Ui(this).dark != builtDark) { recreate(); return }
        if (checkFoldChange()) return
        Mail.schedule(this)
        Mail.applyPush(this)
        Mail.syncAsync(this)
        AttachIndex.backfill(this) { runOnUiThread { if (query.isNotEmpty()) refresh() } }   // lập chỉ mục chữ trong tệp đính kèm của thư đã tải về (nền, chạy một lần cho thư mới)
        if (Perm.enabled(this)) try {
            NotificationListenerService.requestRebind(ComponentName(this, HubListener::class.java))
        } catch (e: Exception) { }
        // đối chiếu với thanh thông báo thật (bắt lần lỡ sự kiện xoá khi app bị hệ thống tắt nền)
        Thread { HubListener.instance?.reconcile() }.start()
        refresh()
        intent?.getStringExtra("openTab")?.let { t -> intent.removeExtra("openTab"); if (t in tabKeys) selectTab(t) }
        showUpdateButton()
        if (prefs.getBoolean("doUpdateCheck", false)) {
            prefs.edit().remove("doUpdateCheck").apply()
            updBox.post { checkUpdateNow(true) }
        }
        gearView?.animate()?.rotation(0f)?.setDuration(320)?.setInterpolator(DecelerateInterpolator())?.start()
        askPostNotifications()
        Badge.update(this)
    }

    /** Android 13+: xin quyền đăng thông báo (để hiện số tin chưa đọc trên biểu tượng), chỉ hỏi một lần. */
    private fun askPostNotifications() {
        if (Build.VERSION.SDK_INT < 33 || !prefs.getBoolean("badge", true) || prefs.getBoolean("askedPost", false)) return
        if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED) return
        prefs.edit().putBoolean("askedPost", true).apply()
        requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 7)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        Badge.update(this)
    }

    private fun action(text: String, f: () -> Unit) = tv(text, 16f, ui.blue, false).apply {
        setPadding(px(10), px(8), px(10), px(8)); setOnClickListener { f() }
    }

    private fun build(): View {
        val outer = FrameLayout(this).apply { setBackgroundColor(ui.bg) }
        outerView = outer
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val head = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(px(20), px(12), px(10), px(4))
        }
        head.addView(ImageView(this).apply {
            setImageDrawable(packageManager.getApplicationIcon(packageName))
            background = ui.round(ui.segBg, 12); clipToOutline = true
        }, LinearLayout.LayoutParams(px(46), px(46)).apply { rightMargin = px(12) })
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(tv("VietHub", if (wide) 26f else 28f, ui.tx, true).apply { maxLines = 1; setHorizontallyScrolling(true) })
        sub = tv("", 13f, ui.gray, false); titles.addView(sub)
        head.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))
        updBox = FrameLayout(this).apply {
            clipToOutline = true
            setOnClickListener { onUpdTap() }
            // phóng to khi nhấp nhô: lấy mép phải làm tâm để nút nở sang trái, không lẹm ra ngoài màn hình
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.pivotX = v.width.toFloat(); v.pivotY = v.height / 2f }
        }
        updIcon = tv("↑", 14f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = ui.circle(0x33FFFFFF)
        }
        updTitle = tv("", 12.5f, Color.WHITE, true).apply { includeFontPadding = false; maxLines = 1 }
        updSub = tv("", 9.5f, 0xD9FFFFFF.toInt(), false).apply {
            includeFontPadding = false; maxLines = 1; setPadding(0, px(1), 0, 0)
        }
        val updCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(7), 0, 0, 0)
        }
        updCol.addView(updTitle); updCol.addView(updSub); updColV = updCol
        updContent = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        updContent.addView(updIcon, LinearLayout.LayoutParams(px(26), px(26)))
        updContent.addView(updCol, LinearLayout.LayoutParams(WRAP, WRAP))
        updBox.addView(updContent, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        head.addView(updBox, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = px(2) })
        head.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_gear_3d); setPadding(px(4), px(4), px(4), px(4))
            contentDescription = "Cài đặt"; gearView = this
            setOnClickListener { v ->
                v.animate().rotation(120f).setDuration(260).setInterpolator(AccelerateDecelerateInterpolator())
                    .withEndAction { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }.start()
            }
        }, LinearLayout.LayoutParams(px(46), px(46)))
        head.layoutTransition = LayoutTransition().apply { enableTransitionType(LayoutTransition.CHANGING) }
        setUpd(Upd.IDLE)
        sub.maxLines = 1; sub.ellipsize = TextUtils.TruncateAt.END
        root.addView(head)

        // Hai nút thao tác nhanh: Đọc hết / Xoá tất cả (bấm 2 lần để xác nhận)
        btnRead = tv("", 13.5f, ui.blue, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        btnDel = tv("", 13.5f, ui.red, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        icRead = ImageView(this).apply { setImageResource(R.drawable.ic_btn_read) }
        icDel = ImageView(this).apply { setImageResource(R.drawable.ic_btn_trash) }
        cellRead = actionCell(icRead, btnRead) { markAllRead() }
        cellDel = actionCell(icDel, btnDel) { onDeleteTap() }
        val bar = LinearLayout(this).apply {
            setPadding(px(4), px(4), px(4), px(4)); background = ui.round(ui.cardBg, 24); elevation = px(4).toFloat()
        }
        bar.addView(cellRead, LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = px(4) })
        bar.addView(cellDel, LinearLayout.LayoutParams(0, MATCH, 1f))
        root.addView(bar, LinearLayout.LayoutParams(MATCH, px(46)).apply { setMargins(ui.edge, px(8), ui.edge, px(4)) })
        actionBar = bar

        banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = ui.round(ui.orange, 12)
            setPadding(px(16), px(12), px(16), px(12)); visibility = View.GONE
            addView(tv("Chưa bật quyền đọc thông báo", 15f, Color.WHITE, true))
            addView(tv("Chạm để bật “VietHub” trong danh sách. Nếu Android chặn (cài ngoài CH Play): " +
                "Cài đặt > Ứng dụng > VietHub > ⋮ > Cho phép cài đặt bị hạn chế.", 12f, Color.WHITE, false))
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        root.addView(banner, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(ui.edge, px(8), ui.edge, px(4)) })

        val search = EditText(this).apply {
            searchBox = this; hint = "Tìm thông báo"; textSize = 15f; setTextColor(ui.tx); setHintTextColor(ui.gray)
            background = ui.round(ui.cardBg, 24); elevation = px(2).toFloat(); setPadding(px(18), px(10), px(18), px(10)); setSingleLine(true)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty().trim(); refresh() }
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            })
        }
        // chạm vào ô tìm kiếm: mờ dần rồi ẩn thanh Tab + 2 nút nổi; đóng bàn phím thì hiện lại
        outer.isFocusableInTouchMode = true   // giữ tiêu điểm mặc định, để ô tìm kiếm không tự được chọn
        search.setOnFocusChangeListener { _, focused -> setSearchMode(focused) }
        search.setOnClickListener { setSearchMode(true) }
        outer.viewTreeObserver.addOnGlobalLayoutListener { checkSearchKeyboard() }
        root.addView(search, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(ui.edge, px(8), ui.edge, px(4)) })
        // thanh Đọc hết / Xoá tất cả luôn cao đúng bằng ô tìm kiếm
        search.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val ab = actionBar
            if (ab != null && v.height > 0 && ab.layoutParams.height != v.height) {
                ab.layoutParams = ab.layoutParams.apply { height = v.height }
            }
        }

        backBar = tv("‹  Ứng dụng", 15f, ui.blue, true).apply {
            setPadding(px(20), px(10), px(20), px(6)); visibility = View.GONE
            setOnClickListener { changeTab("apps", -1) }
        }
        root.addView(backBar, LinearLayout.LayoutParams(WRAP, WRAP))

        list = ListView(this).apply {
            setOnScrollListener(object : android.widget.AbsListView.OnScrollListener {
                private var touching = false
                private var lastPos = 0
                private var lastTop = 0
                override fun onScrollStateChanged(v: android.widget.AbsListView, state: Int) {
                    touching = state != android.widget.AbsListView.OnScrollListener.SCROLL_STATE_IDLE
                }
                override fun onScroll(v: android.widget.AbsListView, first: Int, visible: Int, total: Int) {
                    val top = v.getChildAt(0)?.top ?: 0
                    val dy = if (first == lastPos) lastTop - top else (first - lastPos) * px(100)   // dương = cuộn xuống
                    lastPos = first; lastTop = top
                    if (!touching || filter != "mail" || searchMode) return
                    if (dy > px(4)) showMailFabs(false) else if (dy < -px(4) || (first == 0 && top >= 0)) showMailFabs(true)
                }
            })
            divider = null; dividerHeight = 0
            selector = ColorDrawable(Color.TRANSPARENT)   // hiệu ứng chạm nằm trong nền thẻ (đúng góc bo)
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, pos, _ -> rows.getOrNull(pos)?.let { onRowClick(it) } }
            setOnItemLongClickListener { _, _, pos, _ -> rows.getOrNull(pos)?.let { onRowLong(it) }; true }
        }
        empty = tv("", 15f, ui.gray, false).apply {
            gravity = Gravity.CENTER; setPadding(px(32), 0, px(32), 0)
            setOnClickListener { if (filter == "mail" && !Mail.configured(this@MainActivity)) startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }
        frame = FrameLayout(this)   // trong suốt: mỗi ứng dụng là một thẻ bo 24 nổi trên nền
        roundClip(frame)            // mép trên / dưới của khung danh sách bo góc ở mọi tab: thẻ cuộn vào mép không bị cắt vuông
        list.clipToPadding = false; list.setPadding(0, 0, 0, px(100))
        pullHint = tv("", 13.5f, ui.gray, true).apply { gravity = Gravity.CENTER; alpha = 0f; setPadding(0, px(12), 0, px(10)) }
        frame.addView(pullHint, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        frame.addView(list, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(empty, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
        root.addView(frame, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { setMargins(ui.edge, px(6), ui.edge, if (wide) ui.edge else 0) })
        outer.addView(root, FrameLayout.LayoutParams(MATCH, MATCH))

        // Thanh tab nổi ở đáy: Tất cả / Chưa đọc / Ghim / Ứng dụng
        tabBox = FrameLayout(this).apply {
            setPadding(px(6), px(6), px(6), px(6)); background = ui.tabBarBg(); elevation = px(10).toFloat()
        }
        indicator = View(this)
        tabBar = LinearLayout(this).apply { gravity = Gravity.CENTER }
        tabBox.addView(indicator, FrameLayout.LayoutParams(px(10), px(10)))
        tabBox.addView(tabBar, FrameLayout.LayoutParams(MATCH, WRAP))
        tabBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeIndicator(false) }
        tabBgs.clear(); tabIcons.clear(); tabLabels.clear()
        val names = listOf("Tất cả", "Chưa đọc", "Mail", "Ứng dụng")
        for (i in tabKeys.indices) {
            val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(px(4), px(9), px(4), px(7)) }
            val ic = ImageView(this).apply { setImageDrawable(TabIcon(i, px(24))) }
            val iconBox = FrameLayout(this).apply { clipChildren = false }
            cell.clipChildren = false; cell.clipToPadding = false; tabBar.clipChildren = false
            iconBox.addView(ic, FrameLayout.LayoutParams(px(26), px(26), Gravity.CENTER))
            if (i == 1) {
                unreadBadge = tv("", 10f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER; background = ui.round(ui.red, 12); setPadding(px(5), 0, px(5), 0)
                    minWidth = px(18); maxLines = 1; visibility = View.GONE
                }
                iconBox.addView(unreadBadge, FrameLayout.LayoutParams(WRAP, px(18), Gravity.TOP or Gravity.END).apply { rightMargin = px(2) })
            }
            if (i == 2) {
                mailBadge = tv("", 10f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER; background = ui.round(ui.red, 12); setPadding(px(5), 0, px(5), 0)
                    minWidth = px(18); maxLines = 1; visibility = View.GONE
                }
                iconBox.addView(mailBadge, FrameLayout.LayoutParams(WRAP, px(18), Gravity.TOP or Gravity.END).apply { rightMargin = px(2) })
            }
            val lb = tv(names[i], 11.5f, ui.tabGray, false).apply { gravity = Gravity.CENTER; maxLines = 1 }
            cell.addView(iconBox, LinearLayout.LayoutParams(px(46), px(28)))
            cell.addView(lb, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = px(2) })
            cell.setOnClickListener { selectTab(tabKeys[i]) }
            tabBgs.add(cell); tabIcons.add(ic); tabLabels.add(lb)
            tabBar.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        outer.addView(tabBox, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(ui.barSide, 0, ui.barSide, px(12)) })

        // Nút nổi "New Mail" (chỉ ở tab Mail), nằm ngay trên thanh Tab
        val fabColor = if (ui.dark) ui.tabGray else 0xFF0A58CA.toInt()   // nền tối: giống thanh Tab
        newMailBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER; setPadding(px(16), 0, px(18), 0); elevation = px(10).toFloat()
            background = if (ui.dark) ui.tabBarBg() else ui.round(0xFFD6EBFF.toInt(), 24); visibility = View.GONE; contentDescription = "New Mail"
            addView(android.widget.ImageView(context).apply { setImageResource(R.drawable.ic_btn_new_mail); setColorFilter(fabColor) }, LinearLayout.LayoutParams(px(22), px(22)))
            addView(android.widget.TextView(context).apply { text = "New Mail"; textSize = 14f; setTextColor(fabColor); setTypeface(null, android.graphics.Typeface.BOLD) },
                LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = px(7) })
            setOnClickListener {
                if (Mail.smtpConfigured(context)) startActivity(Intent(context, MailComposeActivity::class.java).putExtra("mode", "new"))
                else android.widget.Toast.makeText(context, "Chưa cài đặt gửi thư. Vào Cài đặt > Hộp thư.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        val fabLp = FrameLayout.LayoutParams(WRAP, px(46), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, ui.barSide, px(86)) }
        outer.addView(newMailBtn, fabLp)
        // Nút nổi "Mail chưa đọc": đối xứng bên trái, bấm để lọc / bấm lại để xem tất cả
        unreadMailBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER; setPadding(px(16), 0, px(18), 0); elevation = px(10).toFloat(); visibility = View.GONE
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_tab_unread) }, LinearLayout.LayoutParams(px(22), px(22)))
            addView(tv("Chưa đọc", 14f, fabColor, true), LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = px(7) })
            setOnClickListener { mailUnreadOnly = !mailUnreadOnly; refresh(); list.setSelection(0) }
        }
        val leftLp = FrameLayout.LayoutParams(WRAP, px(46), Gravity.BOTTOM or Gravity.START).apply { setMargins(ui.barSide, 0, 0, px(86)) }
        outer.addView(unreadMailBtn, leftLp)
        tabBox.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val m = bottom - top + px(24)
            if (fabLp.bottomMargin != m) { fabLp.bottomMargin = m; newMailBtn.post { newMailBtn.layoutParams = fabLp } }
            if (leftLp.bottomMargin != m) { leftLp.bottomMargin = m; unreadMailBtn.post { unreadMailBtn.layoutParams = leftLp } }
        }

        if (!wide) return outer

        // Màn hình rộng: [ danh sách (360-440dp) | đường kẻ | khung hội thoại ]
        val sw = resources.configuration.screenWidthDp
        val minL = 340
        val maxL = (sw - 340).coerceAtLeast(minL)
        val defL = (sw * 0.38f).toInt().coerceIn(360, 440).coerceIn(minL, maxL)
        val leftDp = prefs.getInt("splitDp", defL).coerceIn(minL, maxL)
        paneW = resources.displayMetrics.widthPixels - px(leftDp) - px(40)
        val ph = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(px(32), 0, px(32), 0)
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(packageManager.getApplicationIcon(packageName)); alpha = 0.55f
                background = ui.round(ui.segBg, 18); clipToOutline = true
            }, LinearLayout.LayoutParams(px(72), px(72)))
            addView(tv("Chọn một cuộc trò chuyện", 17f, ui.gray, true).apply { gravity = Gravity.CENTER; setPadding(0, px(14), 0, px(4)) })
            addView(tv("Tin nhắn và ô trả lời sẽ hiện ở khung này", 13f, ui.gray, false).apply { gravity = Gravity.CENTER })
        }
        placeholder = ph
        val det = FrameLayout(this).apply { background = ui.round(ui.cardBg, 24) }
        det.addView(ph, FrameLayout.LayoutParams(MATCH, MATCH))
        detail = det
        val split = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(ui.bg) }
        val paneLp = LinearLayout.LayoutParams(px(leftDp), MATCH)
        split.addView(outer, paneLp)
        // Thanh ngăn ở giữa: kéo trái / phải để chỉnh độ rộng hai khung (nhớ lại lần sau), chạm đúp để về mặc định
        val grip = FrameLayout(this).apply { contentDescription = "Kéo để chỉnh độ rộng hai khung" }
        grip.addView(View(this).apply { setBackgroundColor(ui.sep) }, FrameLayout.LayoutParams(px(1), MATCH, Gravity.CENTER_HORIZONTAL).apply { topMargin = px(12); bottomMargin = px(12) })
        val pill = View(this).apply { background = ui.round(ui.gray, 3); alpha = 0.55f }
        grip.addView(pill, FrameLayout.LayoutParams(px(5), px(44), Gravity.CENTER))
        var gx0 = 0f; var gw0 = 0; var gMoved = false; var gLastUp = 0L
        fun applyW(w: Int) {
            paneLp.width = w
            outer.layoutParams = paneLp
            paneW = resources.displayMetrics.widthPixels - w - px(40)
        }
        grip.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gx0 = ev.rawX; gw0 = paneLp.width; gMoved = false
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    pill.background = ui.round(ui.blue, 3); pill.alpha = 1f
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - gx0
                    if (Math.abs(dx) > touchSlop) gMoved = true
                    if (gMoved) applyW((gw0 + dx).toInt().coerceIn(px(minL), px(maxL)))
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pill.background = ui.round(ui.gray, 3); pill.alpha = 0.55f
                    if (ev.actionMasked == MotionEvent.ACTION_UP) {
                        val now = System.currentTimeMillis()
                        if (gMoved) prefs.edit().putInt("splitDp", (paneLp.width / resources.displayMetrics.density).toInt()).apply()
                        else if (now - gLastUp < 350) { applyW(px(defL)); prefs.edit().remove("splitDp").apply() }
                        gLastUp = if (gMoved) 0L else now
                    }
                }
            }
            true
        }
        split.addView(grip, LinearLayout.LayoutParams(px(14), MATCH).apply { leftMargin = -px(10) })   // chồng lên lề phải của danh sách: khe giữa hai khung chỉ còn ~14dp
        val right = FrameLayout(this)
        right.addView(det, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(0, px(6), ui.edge, ui.edge) })   // lề phải và đáy bằng mức lề chung; đỉnh 6dp để thẻ đầu thư (cách thêm 6dp) ngang hàng biểu tượng VietHub bên trái (12dp)
        split.addView(right, LinearLayout.LayoutParams(0, MATCH, 1f))
        return split
    }

    /**
     * Vuốt ngang trong khung danh sách kiểu ViewPager: trang hiện tại và trang kế nằm cạnh nhau, đi theo ngón tay;
     * nền xanh và màu biểu tượng của thanh tab chạy cùng tiến độ với nội dung. Thả tay đủ đà thì trượt hết sang trang kế, không thì bật về.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        mailReader?.noteTouch(ev)
        if (!::frame.isInitialized) return super.dispatchTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragX0 = ev.rawX; dragY0 = ev.rawY; dragging = false; pulling = false
                val r = android.graphics.Rect()
                dragArmed = !pagerActive && frame.getGlobalVisibleRect(r) && r.contains(ev.rawX.toInt(), ev.rawY.toInt())
                vt?.recycle(); vt = if (dragArmed) VelocityTracker.obtain() else null
                vt?.addMovement(ev)
            }
            MotionEvent.ACTION_MOVE -> if (dragArmed) {
                vt?.addMovement(ev)
                val dx = ev.rawX - dragX0; val dy = ev.rawY - dragY0
                // kéo xuống khi danh sách đang ở đầu: làm mới
                if (!dragging && !pulling && !refreshing && dy > touchSlop * 2 && dy > Math.abs(dx) * 1.6f && !list.canScrollVertically(-1)) {
                    pulling = true
                    val c = MotionEvent.obtain(ev); c.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(c); c.recycle()
                }
                if (pulling) { pullMove(dy); return true }
                if (!dragging && Math.abs(dx) > touchSlop * 2 && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                    dragging = true
                    val c = MotionEvent.obtain(ev); c.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(c); c.recycle()
                    dragDir = if (dx < 0) 1 else -1
                    val t = targetFor(dragDir)
                    dragPager = t != null && startPager(dragDir, t)
                }
                if (dragging) { dragMove(dx); return true }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pulling) {
                    pulling = false; dragArmed = false; vt?.recycle(); vt = null
                    pullRelease(ev.actionMasked == MotionEvent.ACTION_CANCEL)
                    return true
                }
                if (dragging) {
                    vt?.addMovement(ev); vt?.computeCurrentVelocity(1000)
                    dragEnd(ev.rawX - dragX0, vt?.xVelocity ?: 0f, ev.actionMasked == MotionEvent.ACTION_CANCEL)
                    dragging = false; dragArmed = false; vt?.recycle(); vt = null
                    return true
                }
                dragArmed = false; vt?.recycle(); vt = null
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    // ---- kéo xuống để làm mới (mọi tab) ----

    private fun pullMove(dy: Float) {
        val t = ((dy - touchSlop * 2).coerceAtLeast(0f) * 0.5f).coerceAtMost(px(110).toFloat())
        list.translationY = t; empty.translationY = t
        pullHint.alpha = (t / px(40)).coerceAtMost(1f)
        pullHint.text = if (t >= px(64)) "Thả để làm mới" else "Kéo xuống để làm mới"
    }

    private fun pullSnap() {
        list.animate().translationY(0f).setDuration(200).start()
        empty.animate().translationY(0f).setDuration(200).start()
        pullHint.animate().alpha(0f).setDuration(200).start()
    }

    private fun pullRelease(cancelled: Boolean) {
        if (cancelled || list.translationY < px(64)) { pullSnap(); return }
        startRefresh()
    }

    /** Làm mới: đối chiếu với thanh thông báo thật, vẽ lại danh sách, kiểm tra thư mới (ở tab Mail thì chờ kết quả). */
    private fun startRefresh() {
        refreshing = true
        pullHint.text = "Đang làm mới…"; pullHint.alpha = 1f
        list.animate().translationY(px(48).toFloat()).setDuration(150).start()
        empty.animate().translationY(px(48).toFloat()).setDuration(150).start()
        if (Perm.enabled(this)) try {
            NotificationListenerService.requestRebind(ComponentName(this, HubListener::class.java))
        } catch (e: Exception) { }
        Thread { HubListener.instance?.reconcile() }.start()
        refresh()
        if (filter == "mail") {
            if (!Mail.configured(this)) { toast("Chưa thêm hộp thư. Vào Cài đặt > Hộp thư."); list.postDelayed({ endRefresh(null) }, 400) }
            else Mail.syncNow(this) { err -> runOnUiThread { endRefresh(err) } }
        } else {
            Mail.syncAsync(this, 0L)
            list.postDelayed({ endRefresh(null) }, 700)
        }
    }

    private fun endRefresh(err: String?) {
        refreshing = false
        refresh()
        pullSnap()
        if (err != null) toast(err)
    }

    private fun tabIndex(): Int = idxOf(filter)

    private fun idxOf(key: String): Int = if (key.startsWith("pkg:")) 3 else tabKeys.indexOf(key).coerceAtLeast(0)

    /** Tab đích khi vuốt: dir = +1 sang tab kế (vuốt trái), -1 về tab trước (vuốt phải). Đang xem một ứng dụng thì vuốt phải = về danh sách ứng dụng. */
    private fun targetFor(dir: Int): String? =
        if (filter.startsWith("pkg:")) (if (dir < 0) "apps" else null) else tabKeys.getOrNull(tabIndex() + dir)

    private fun order(key: String): Float = if (key.startsWith("pkg:")) 3.5f else tabKeys.indexOf(key).toFloat()

    private fun selectTab(key: String) {
        if (key == "mail") Mail.syncAsync(this, 15_000L)
        if (key != filter) changeTab(key, if (order(key) > order(filter)) 1 else -1)
    }

    private val pageGap get() = px(12)

    /** Chụp trang hiện tại thành ảnh “ma” rồi đổi sang nội dung đích ngay; hai trang trượt cạnh nhau. */
    private fun startPager(dir: Int, target: String): Boolean {
        val w = frame.width; val h = frame.height
        if (pagerActive || w <= 0 || h <= 0 || tabBgs.isEmpty()) return false
        val bmp = try { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) } catch (e: Throwable) { return false }
        frame.draw(Canvas(bmp))
        disarmNow()
        frame.animate().cancel(); indicator.animate().cancel()
        for (ic in tabIcons) ic.animate().cancel()
        val g = ImageView(this).apply {
            setImageBitmap(bmp); scaleType = ImageView.ScaleType.FIT_XY
            roundClip(this)
        }
        outerView.addView(g, FrameLayout.LayoutParams(w, h).apply { leftMargin = frame.left; topMargin = frame.top })
        pagerGhost = g
        pagerFrom = filter; pagerTo = target; pagerDir = dir
        pagerFromPos = list.firstVisiblePosition; pagerFromOff = list.getChildAt(0)?.top ?: 0
        pagerActive = true
        springOn = false
        indicator.scaleX = 1f; indicator.scaleY = 1f
        filter = target
        refresh(); list.setSelection(0)
        applyPager(0f)
        return true
    }

    /** p = 0..1: vị trí hai trang, nền xanh, màu và độ phóng biểu tượng — tất cả cùng một tiến độ nên khớp nhau. */
    private fun applyPager(p: Float) {
        pagerP = p
        val travel = frame.width.toFloat().coerceAtLeast(1f) + pageGap
        val off = -pagerDir * travel * p
        pagerGhost?.translationX = off
        frame.translationX = off + pagerDir * travel
        val fi = idxOf(pagerFrom); val ti = idxOf(pagerTo)
        val fc = tabBgs[fi]; val tc = tabBgs[ti]
        if (springOn) {
            // ô xanh chạy theo lò xo: vọt quá đích một chút rồi nảy về, giữa đường giãn dài ra như giọt nước
            val ip = springEase().getInterpolation(p)
            indicator.translationX = fc.left + (tc.left - fc.left) * ip
            val s = Math.sin(Math.PI * p).toFloat()
            indicator.scaleX = 1f + 0.22f * s; indicator.scaleY = 1f - 0.08f * s
            if (fi != ti && ip >= 0.9f) updateTabIcon(ti, true)   // nền xanh vừa tới: chạy luôn, không đợi nảy xong
        } else {
            indicator.translationX = fc.left + (tc.left - fc.left) * p
        }
        if (fi != ti) {
            val ev = ArgbEvaluator()
            val cf = ev.evaluate(p, ui.tabBlue, ui.tabGray) as Int
            val ct = ev.evaluate(p, ui.tabGray, ui.tabBlue) as Int
            tabIcons[fi].setColorFilter(cf); tabLabels[fi].setTextColor(cf)
            tabIcons[ti].setColorFilter(ct); tabLabels[ti].setTextColor(ct)
            tabIcons[fi].scaleX = 1.12f - 0.12f * p; tabIcons[fi].scaleY = 1.12f - 0.12f * p
            if (!(tabIcons[ti].drawable as TabIcon).selected) { tabIcons[ti].scaleX = 1f + 0.12f * p; tabIcons[ti].scaleY = 1f + 0.12f * p }
        }
    }

    private var springOn = false
    private fun springEase() = OvershootInterpolator(2.2f)

    private fun animatePager(to: Float) {
        pagerAnim?.cancel()
        springOn = to >= 1f
        val from = pagerP
        val a = ValueAnimator.ofFloat(from, to)
        a.duration = (if (springOn) 220 + 300 * Math.abs(to - from) else 150 + 230 * Math.abs(to - from)).toLong()
        a.interpolator = DecelerateInterpolator(1.4f)
        a.addUpdateListener { applyPager(it.animatedValue as Float) }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            var canceled = false
            override fun onAnimationCancel(an: android.animation.Animator) { canceled = true }
            override fun onAnimationEnd(an: android.animation.Animator) {
                if (!canceled) { pagerAnim = null; finishPager(to >= 1f) }
            }
        })
        pagerAnim = a; a.start()
    }

    private fun finishPager(commit: Boolean) {
        pagerGhost?.let { g ->
            outerView.removeView(g)
            (g.drawable as? BitmapDrawable)?.bitmap?.recycle()
        }
        pagerGhost = null
        pagerActive = false
        springOn = false
        indicator.scaleX = 1f; indicator.scaleY = 1f
        frame.translationX = 0f; frame.alpha = 1f
        val fi = idxOf(pagerFrom); val ti = idxOf(pagerTo)
        if (commit) {
            tabCol[fi] = ui.tabGray; tabCol[ti] = ui.tabBlue
            lastTab = ti
            placeIndicator(false)
            styleTabs(lastUnread)
        } else {
            filter = pagerFrom
            refresh(); list.setSelectionFromTop(pagerFromPos, pagerFromOff)
        }
    }

    private fun dragMove(dx: Float) {
        if (dragPager) {
            val travel = frame.width.toFloat().coerceAtLeast(1f) + pageGap
            applyPager(if (dx * dragDir < 0) Math.min(1f, Math.abs(dx) / travel) else 0f)
        } else {
            frame.translationX = dx * 0.25f   // đang ở rìa: kéo giãn nhẹ rồi bật về
        }
    }

    private fun dragEnd(dx: Float, vx: Float, cancel: Boolean) {
        if (dragPager) {
            val aligned = dx * dragDir < 0
            val commit = !cancel && aligned && (pagerP > 0.3f || -dragDir * vx > px(700))
            animatePager(if (commit) 1f else 0f)
        } else {
            frame.animate().translationX(0f).setDuration(260).setInterpolator(OvershootInterpolator(1.4f)).start()
        }
        dragPager = false
    }

    /** Đổi tab bằng chạm: cùng cơ chế hai trang trượt cạnh nhau như khi vuốt. */
    private fun changeTab(key: String, dir: Int) {
        pagerAnim?.end()
        if (key == filter) return
        if (!startPager(dir, key)) { filter = key; refresh(); list.setSelection(0); return }
        animatePager(1f)
    }

    private fun placeIndicator(animate: Boolean) {
        if (tabBgs.isEmpty() || pagerActive) return
        val cell = tabBgs[tabIndex()]
        if (cell.width == 0) return
        val lp = indicator.layoutParams as FrameLayout.LayoutParams
        if (lp.width != cell.width || lp.height != cell.height) { lp.width = cell.width; lp.height = cell.height; indicator.layoutParams = lp }
        indicator.background = ui.round((((if (ui.dark) 0x33 else 0x1F) shl 24) or (ui.blue and 0xFFFFFF)), 24)
        val x = cell.left.toFloat()
        indicator.animate().cancel()
        if (animate) indicator.animate().translationX(x).setDuration(420).setInterpolator(OvershootInterpolator(2.2f)).start()
        else indicator.translationX = x
    }

    private fun setSearchMode(on: Boolean) {
        if (searchMode == on) return
        searchMode = on; searchFaded = false; searchKbSeen = false
        for (v in listOf<View>(tabBox, newMailBtn, unreadMailBtn)) v.animate().cancel()
        if (on) {
            for (v in listOf<View>(newMailBtn, unreadMailBtn)) v.animate().alpha(0f).setDuration(200).withEndAction(null).start()
            // đặt việc cuối trước start(): mờ xong mới ẩn hẳn
            tabBox.animate().alpha(0f).setDuration(200).withEndAction {
                if (searchMode) {
                    searchFaded = true
                    tabBox.visibility = View.INVISIBLE
                    applySearchChrome()
                }
            }.start()
        } else {
            mailFabsShown = true
            tabBox.visibility = View.VISIBLE
            applySearchChrome()
            for (v in listOf<View>(tabBox, newMailBtn, unreadMailBtn)) {
                if (v !== tabBox) v.translationY = 0f
                v.animate().alpha(1f).setDuration(200).withEndAction(null).start()
            }
        }
    }

    /** Hiển thị 2 nút nổi và khoảng chừa đáy danh sách theo tab hiện tại và trạng thái tìm kiếm. */
    private fun applySearchChrome() {
        val mail = filter == "mail"
        val vis = if (!mail) View.GONE else if (searchFaded) View.INVISIBLE else View.VISIBLE
        newMailBtn.visibility = vis
        unreadMailBtn.visibility = vis
        list.setPadding(0, 0, 0, px(if (searchFaded) 12 else if (mail) 164 else 100))   // chừa chỗ để hai nút nổi không che thư cuối
    }

    /** Bàn phím vừa đóng (nút Xong, Back, mũi tên xuống) thì thoát chế độ tìm, kể cả khi ô còn chữ. */
    private fun checkSearchKeyboard() {
        if (!searchMode) return
        val v = searchBox.rootView
        val up = if (Build.VERSION.SDK_INT >= 30) v.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true
            else android.graphics.Rect().let { r -> v.getWindowVisibleDisplayFrame(r); v.height - r.bottom > px(150) }
        if (up) searchKbSeen = true
        else if (searchKbSeen) { setSearchMode(false); searchBox.clearFocus() }
    }

    private var mailFabsShown = true

    /** Trượt 2 nút "Chưa đọc" / "New Mail" xuống khuất màn hình hoặc đưa về chỗ cũ. */
    private fun showMailFabs(show: Boolean) {
        if (searchMode || mailFabsShown == show) return
        mailFabsShown = show
        for (v in listOf<View>(newMailBtn, unreadMailBtn)) {
            val away = (v.height + (v.layoutParams as FrameLayout.LayoutParams).bottomMargin + px(30)).toFloat()
            v.animate().cancel()
            v.animate().translationY(if (show) 0f else away).alpha(if (show) 1f else 0f).setDuration(200).start()
        }
    }

    /** Chỉ chuyển động khi trạng thái chọn vừa đổi (bấm hoặc vuốt tới); làm mới danh sách không chạy lại. */
    private fun updateTabIcon(i: Int, sel: Boolean) {
        val ic = tabIcons[i]
        if (!(ic.drawable as TabIcon).select(sel)) return
        val end = if (sel) 1.12f else 1f
        ic.animate().cancel()
        if (sel && lastTab >= 0) ic.animate().scaleX(1.38f).scaleY(1.38f).setStartDelay(0).setDuration(130).withEndAction {
            ic.animate().scaleX(end).scaleY(end).setStartDelay(420).setDuration(200).withEndAction(null).start()
        }.start()
        else { ic.scaleX = end; ic.scaleY = end }
    }

    private fun styleTabs(unread: Int) {
        unreadBadge.text = if (unread > 99) "99+" else unread.toString()
        unreadBadge.visibility = if (unread > 0) View.VISIBLE else View.GONE
        mailBadge.text = if (mailUnread > 99) "99+" else mailUnread.toString()
        mailBadge.visibility = if (mailUnread > 0) View.VISIBLE else View.GONE
        if (pagerActive) return
        val cur = tabIndex()
        for (i in tabKeys.indices) {
            val sel = i == cur
            val target = if (sel) ui.tabBlue else ui.tabGray
            if (tabCol[i] != target) {
                val from = if (tabCol[i] == 0) target else tabCol[i]
                tabCol[i] = target
                ValueAnimator.ofObject(ArgbEvaluator(), from, target).apply {
                    duration = 240
                    addUpdateListener { v -> val c = v.animatedValue as Int; tabIcons[i].setColorFilter(c); tabLabels[i].setTextColor(c) }
                    start()
                }
            }
            tabLabels[i].setTypeface(null, if (sel) Typeface.BOLD else Typeface.NORMAL)
            updateTabIcon(i, sel)
        }
        if (lastTab != cur) { placeIndicator(lastTab >= 0); lastTab = cur }
    }

    /** Cắt view theo hình chữ nhật bo góc (cùng bán kính thẻ) để nội dung cuộn tới mép luôn có 4 góc bo. */
    private fun roundClip(v: View) {
        val r = px(Ui.CARD_R).toFloat()
        v.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, r)
            }
        }
        v.clipToOutline = true
    }

    /** Dòng phụ của nhóm Mail gồm 2 dòng: "Tên người · Tên Mail" và "Giao thức · N mục". Không có tài khoản thì chỉ còn dòng 2. */
    private fun mailSub1(): String = accLabel()
    private fun mailSub2(rest: String): String = (if (Mail.isEws(this)) "Exchange" else "POP3") + "  ·  " + rest

    /** Tiền tố "tài khoản · " cho dòng phụ của nhóm Mail. */
    private fun accPrefix(pkg: String): String = if (pkg == Mail.PKG) accLabel().let { if (it.isBlank()) "" else "$it  ·  " } else ""

    /** Tên tài khoản thư: tên lấy từ máy chủ (nếu có) kèm địa chỉ email; chưa có tên thì chỉ địa chỉ. */
    private fun accLabel(): String {
        val u = Mail.user(this)
        if (u.isBlank()) return ""
        val n = MailName.cached(this, u)
        if (n == null) MailName.ensure(this, u) { if (!isFinishing) adapter.notifyDataSetChanged() }
        return if (n != null) "$n  ·  $u" else u
    }

    private fun refresh() {
        val all = NotifStore.snapshot(this).filter { AppFilter.shows(this, it.pkg) }
        snap = all
        val unread = all.count { !it.read }
        sub.text = (if (unread > 0) "$unread chưa đọc" else "Đã đọc hết") + "  ·  Tác giả HuyArs"

        val byApp = all.groupBy { it.pkg }
        searchBox.hint = if (filter == "mail") "Tìm kiếm Mail" else "Tìm thông báo"
        mailUnread = all.count { it.pkg == Mail.PKG && !it.read && !it.out }
        if (filter != "mail") showMailFabs(true)   // rời tab Mail: lần sau vào lại thấy đủ nút
        applySearchChrome()
        val fg = if (ui.dark) (if (mailUnreadOnly) ui.tabBlue else ui.tabGray) else if (mailUnreadOnly) Color.WHITE else 0xFF0A58CA.toInt()
        unreadMailBtn.background = if (ui.dark) ui.tabBarBg().apply { if (mailUnreadOnly) setColor(0xFF1B2C48.toInt()) }
            else ui.round(if (mailUnreadOnly) 0xFF0A58CA.toInt() else 0xFFD6EBFF.toInt(), 24)
        (unreadMailBtn.getChildAt(0) as ImageView).setColorFilter(fg)
        (unreadMailBtn.getChildAt(1) as android.widget.TextView).setTextColor(fg)
        if (filter.startsWith("pkg:") && !byApp.containsKey(filter.substring(4))) filter = "apps"

        val q = Fmt.fold(query)
        val pinnedAppSet = prefs.getStringSet("pinnedApps", null) ?: emptySet()
        shown = all.filter { n ->
            val okFilter = when {
                filter == "unread" -> !n.read
                filter == "mail" -> n.pkg == Mail.PKG && (!mailUnreadOnly || (!n.read && !n.out))
                filter.startsWith("pkg:") -> n.pkg == filter.substring(4)
                else -> n.pkg != Mail.PKG      // Tất cả và Ứng dụng: thư đã có tab Mail riêng nên không đẩy sang đây
            }
            okFilter && (q.isEmpty() || Fmt.fold(n.title + " " + n.text + " " + n.app).contains(q))
        }.sortedByDescending { it.pinned }
        requestFileHits(q)
        buildRows()
        actionBar?.visibility = if (filter == "mail" && Folders.current > 0) View.GONE else View.VISIBLE   // tránh "Xoá tất cả" nhầm thư Hộp thư đến

        lastUnread = unread
        styleTabs(unread)
        backBar.visibility = if (filter.startsWith("pkg:")) View.VISIBLE else View.GONE
        if (filter.startsWith("pkg:")) backBar.text = "‹  Ứng dụng  ·  " + (byApp[filter.substring(4)]?.firstOrNull()?.app ?: "")

        val enabled = Perm.enabled(this)
        banner.visibility = if (enabled) View.GONE else View.VISIBLE
        empty.text = when {
            !enabled -> "Bật quyền đọc thông báo để bắt đầu gom."
            query.isNotEmpty() -> "Không có thông báo phù hợp."
            filter == "mail" && mailUnreadOnly -> "Không còn thư chưa đọc."
            filter == "mail" -> when {
                !Mail.configured(this) -> "Chưa thêm hộp thư.\nChạm đây để mở Cài đặt, mục Tin nhắn > Hộp thư (POP3 hoặc Exchange)."
                Mail.lastError(this).isNotEmpty() -> "Chưa tải được thư:\n" + Mail.lastError(this)
                else -> "Chưa có thư nào.\nVietHub kiểm tra hộp thư mỗi " + (if (Mail.pushOn(this)) (Mail.pushSec(this) / 60).coerceAtLeast(1) else Mail.minutes(this).coerceAtLeast(15)) + " phút.\nKéo xuống để làm mới."
            }
            filter == "unread" -> "Không còn tin chưa đọc."
            filter == "apps" -> "Chưa có ứng dụng nào gửi thông báo."
            filter != "all" -> "Không có thông báo phù hợp."
            else -> "Chưa có thông báo nào.\nThông báo mới sẽ hiện ở đây."
        }
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
        styleButtons()
        pendingRestore?.let { k ->
            pendingRestore = null
            val its = all.filter { it.conv == k }.sortedByDescending { it.time }
            if (its.isNotEmpty()) showConversation(Conversation(its))
        }
    }

    /** Phạm vi của hai nút: đúng những gì đang hiện (theo ứng dụng / bộ lọc / ô tìm kiếm đang chọn), không đụng phần bị ẩn. */
    private fun scope(): List<NotifStore.Item> = shown

    /** Nút bo tròn kiểu iOS: nền nhạt cùng màu chữ. */
    private fun pill(f: () -> Unit) = tv("", 14.5f, ui.blue, true).apply {
        gravity = Gravity.CENTER; setPadding(px(10), px(11), px(10), px(11))
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        setOnClickListener { f() }
    }

    private fun tint(c: Int, a: Int) = (a shl 24) or (c and 0xFFFFFF)

    /** Ô thao tác cùng phong cách thanh tab: nền bo tròn, biểu tượng + chữ, chạm có hiệu ứng nảy. */
    private fun actionCell(ic: ImageView, label: TextView, f: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER; setPadding(px(8), 0, px(8), 0)
        addView(ic, LinearLayout.LayoutParams(px(20), px(20)).apply { rightMargin = px(6) })
        addView(label, LinearLayout.LayoutParams(WRAP, WRAP))
        setOnClickListener { v ->
            v.animate().cancel()
            v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70).withEndAction {
                v.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(OvershootInterpolator(2.4f)).start()
            }.start()
            f()
        }
    }

    private fun styleButtons() {
        val unread = scope().count { !it.read }
        val soft = if (ui.dark) 0x33 else 0x1F
        btnRead.text = if (unread > 0) "Đọc hết ($unread)" else "Đọc hết"
        btnRead.setTextColor(ui.blue); icRead.setColorFilter(ui.blue)
        cellRead.background = ui.round(tint(ui.blue, soft), 18)
        cellRead.alpha = if (unread > 0) 1f else 0.45f

        val can = scope().any { !it.pinned }
        if (armed) {
            btnDel.text = "Xoá ${scope().count { !it.pinned }} tin?"
            btnDel.setTextColor(Color.WHITE); icDel.setColorFilter(Color.WHITE)
            cellDel.background = ui.round(ui.red, 18)
        } else {
            btnDel.text = "Xoá tất cả"
            btnDel.setTextColor(ui.red); icDel.setColorFilter(ui.red)
            cellDel.background = ui.round(tint(ui.red, soft), 18)
        }
        cellDel.alpha = if (can) 1f else 0.45f
    }

    /** Rung phản hồi ngắn (không cần cấp quyền; máy tắt rung thì bỏ qua). */
    @Suppress("DEPRECATION")
    private fun buzz(vararg pattern: Long) {
        try {
            val v = getSystemService(android.os.Vibrator::class.java) ?: return
            if (!v.hasVibrator()) return
            v.vibrate(android.os.VibrationEffect.createWaveform(pattern, -1))
        } catch (e: Exception) { }
    }

    private fun disarmNow() { btnDel.removeCallbacks(disarmTask); armed = false }

    /** Đánh dấu đã đọc đúng các tin chưa đọc trong phạm vi đang xem (cập nhật ngay cả khi đang tìm / lọc). */
    private fun markAllRead() {
        disarmNow()
        val ids = scope().filter { !it.read }.map { it.id }
        if (ids.isEmpty()) { toast("Không có tin chưa đọc"); styleButtons(); return }
        NotifStore.markRead(this, ids)
        toast("Đã đánh dấu đọc ${ids.size} tin")
    }

    /** Xoá tất cả: lần bấm đầu chỉ "lên đạn" (3 giây), bấm lần hai mới xoá. Giữ lại mục đã ghim. */
    private fun onDeleteTap() {
        val ids = scope().filter { !it.pinned }.map { it.id }
        if (ids.isEmpty()) { disarmNow(); toast("Không có thông báo nào để xoá"); styleButtons(); return }
        if (!armed) {
            armed = true; styleButtons(); buzz(0, 25)   // rung nhẹ: đã "lên đạn"
            btnDel.removeCallbacks(disarmTask); btnDel.postDelayed(disarmTask, 3000)
            return
        }
        disarmNow(); buzz(0, 45, 70, 45)               // rung đôi: đã xoá
        NotifStore.deleteIds(this, ids)
        toast("Đã xoá ${ids.size} thông báo")
    }

    /**
     * Các cuộc trò chuyện hiện sẵn của một ứng dụng (g đã xếp theo ghim rồi giờ mới nhất):
     *  - nhiều hơn PREVIEW cuộc có tin mới (chưa đọc): hiện toàn bộ các cuộc có tin mới, ẩn cuộc cũ;
     *  - từ PREVIEW cuộc trở xuống có tin mới (kể cả không có): hiện tối đa PREVIEW cuộc, ưu tiên cuộc có tin mới rồi bù bằng cuộc gần nhất.
     */
    private fun preview(g: List<Conversation>): List<Conversation> {
        val fresh = g.filter { it.unread > 0 }
        if (fresh.size > PREVIEW) return fresh
        val pick = HashSet<Conversation>(fresh)
        for (c in g) { if (pick.size >= PREVIEW) break; pick.add(c) }
        return g.filter { it in pick }
    }

    // ---- kết quả tìm tệp đính kèm (mục riêng, dưới mục Thư) ----
    private var fileHits: List<AttachIndex.Hit> = emptyList()
    private var fileQ = ""
    private var fileGen = 0

    /** Tính kết quả tệp đính kèm ở luồng nền khi đang tìm ở tab Mail; xong thì dựng lại danh sách. */
    private fun requestFileHits(q: String) {
        if (filter != "mail" || q.isEmpty()) { if (fileHits.isNotEmpty() || fileQ.isNotEmpty()) { fileHits = emptyList(); fileQ = ""; fileGen++ }; return }
        if (q == fileQ) return
        val gen = ++fileGen
        val src = if (Folders.current > 0 && Mail.isEws(this)) Folders.items.toList() else snap.filter { it.pkg == Mail.PKG && !it.out }
        val app = applicationContext
        Thread {
            val hits = try { AttachIndex.search(app, src, q) } catch (e: Exception) { emptyList() }
            runOnUiThread { if (gen == fileGen && !isFinishing && filter == "mail") { fileHits = hits; fileQ = q; refresh() } }
        }.start()
    }

    /** Dựng danh sách; khi đang tìm ở tab Mail và có tệp khớp thì tách hai mục: "Thư" và "Tệp đính kèm" (tối đa 5 tệp, còn lại bấm Xem thêm). */
    private fun buildRows() {
        buildRowsBase()
        val q = Fmt.fold(query)
        if (filter != "mail" || q.isEmpty() || q != fileQ || fileHits.isEmpty()) return
        val out = ArrayList<Row>()
        val mailRows = rows
        if (mailRows.isNotEmpty()) {
            val n = mailRows.count { it is Row.Conv }
            out.add(Row.Section("Thư", n)); out.addAll(mailRows)
        }
        out.add(Row.Section("Tệp đính kèm", fileHits.size))
        val open = "attach" in expanded
        for (h in if (open) fileHits else fileHits.take(5)) out.add(Row.File(h))
        if (fileHits.size > 5) out.add(Row.More("attach", fileHits.size - 5, open))
        rows = out
    }

    /** Xếp danh sách: mỗi ứng dụng một nhóm (tên app nổi bật), bên dưới là các cuộc trò chuyện, mới nhất ở trên cùng. */
    private fun buildRowsBase() {
        val ids = HashSet<Long>(); for (n in shown) ids.add(n.id)
        val convs = snap.groupBy { it.conv }.values
            .map { Conversation(it.sortedByDescending { n -> n.time }) }
            .filter { c -> c.items.any { it.id in ids } }
        if (filter == "mail" && Folders.current > 0 && Mail.isEws(this)) {
            val q = Fmt.fold(query)
            val found = Folders.items.filter { q.isEmpty() || Fmt.fold(it.title + " " + it.text).contains(q) }
            rows = listOf<Row>(Row.Head(Mail.PKG, Mail.APP, found.size, 0, false, false)) + found.map { Row.Conv(Conversation(listOf(it)), true) }
            return
        }
        val byPin = compareByDescending<Conversation> { it.pinned }.thenByDescending { it.time }
        if (filter == "apps") {
            val pinnedA = prefs.getStringSet("pinnedApps", null) ?: emptySet()
            rows = convs.groupBy { it.pkg }.values
                .sortedWith(compareByDescending<List<Conversation>> { it[0].pkg in pinnedA }.thenByDescending { g -> g.maxOf { it.time } })
                .map { g -> Row.App(g[0].pkg, g[0].app, g.size, g.sumOf { it.unread }, g[0].pkg in pinnedA) }
            return
        }
        if (!prefs.getBoolean("groupByApp", true)) {
            val list = convs.sortedWith(byPin)
            rows = list.map { Row.Conv(it, false) }   // tab Mail: hiện toàn bộ thư
            return
        }

        val collapsed = prefs.getStringSet("collapsed", null) ?: emptySet()
        val pinnedApps = prefs.getStringSet("pinnedApps", null) ?: emptySet()
        val searching = query.isNotEmpty()
        val oneApp = filter.startsWith("pkg:")
        val groups = convs.groupBy { it.pkg }.values
            .map { g -> g.sortedWith(byPin) }
            .sortedWith(compareByDescending<List<Conversation>> { it[0].pkg in pinnedApps }.thenByDescending { g -> g.maxOf { it.time } })
        val out = ArrayList<Row>()
        for (g in groups) {
            val pkg = g[0].pkg
            val isCol = !searching && pkg in collapsed && !(pkg == Mail.PKG && Mail.isEws(this))
            out.add(Row.Head(pkg, g[0].app, g.size, g.sumOf { it.unread }, isCol, pkg in pinnedApps))
            if (isCol) continue
            val all = searching || oneApp || pkg in expanded
            val pv = if (filter == "mail") g else preview(g)   // tab Mail: không giới hạn
            for (c in if (all) g else pv) out.add(Row.Conv(c, true))
            if (!searching && !oneApp && g.size > pv.size) out.add(Row.More(pkg, g.size - pv.size, pkg in expanded))
        }
        rows = out
    }

    /** Tải thư (nếu chưa có) rồi lấy đúng tệp đính kèm theo tên; chạy ở luồng nền, trả kết quả ở luồng giao diện. */
    private fun withAttach(h: AttachIndex.Hit, then: (Mail.MailFile) -> Unit) {
        toast("Đang mở tệp…")
        Thread {
            val (m, err) = Mail.loadFull(applicationContext, h.uid)
            val f = m?.files?.firstOrNull { !it.inline && it.name == h.name }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (f == null) toast(err ?: "Không tìm thấy tệp trong thư (có thể thư đã bị xoá khỏi máy chủ).") else then(f)
            }
        }.start()
    }

    private fun openThread(item: NotifStore.Item) {
        if (wide && detail != null) showMail(item, Conversation(listOf(item)))
        else startActivity(Intent(this, MailViewActivity::class.java).putExtra("id", item.id))
    }

    /** Chạm một tệp trong kết quả: xem trước ngay (không xem trước được thì mở bằng ứng dụng khác). */
    private fun openAttachHit(h: AttachIndex.Hit) = withAttach(h) { f ->
        if (AttachPreview.supported(f)) AttachPreview.show(this, f, { AttachActions.open(this, f) }, null, { AttachActions.shareMenu(this, ui, it, f) })
        else AttachActions.open(this, f)
    }

    /** Giữ một tệp: Xem trước · Gửi Zalo · Gửi Messenger · Chia sẻ… · Mở bằng ứng dụng khác · Mở thư. */
    private fun attachHitMenu(h: AttachIndex.Hit) {
        val at = rows.indexOfFirst { it is Row.File && it.h === h }
        val anchor: View = list.getChildAt(at + list.headerViewsCount - list.firstVisiblePosition) ?: list
        Folders.popup(this, ui, anchor, listOf(
            Folders.Choice("Xem trước", R.drawable.ic_menu_view) { openAttachHit(h) },
            Folders.Choice("Gửi qua Zalo", R.drawable.ic_btn_send) { withAttach(h) { AttachActions.share(this, it, AttachActions.ZALO) } },
            Folders.Choice("Gửi qua Messenger", R.drawable.ic_btn_send) { withAttach(h) { AttachActions.share(this, it, AttachActions.MESSENGER) } },
            Folders.Choice("Chia sẻ…", R.drawable.ic_menu_share) { withAttach(h) { AttachActions.share(this, it, null) } },
            Folders.Choice("Mở bằng ứng dụng khác", R.drawable.ic_menu_open) { withAttach(h) { AttachActions.open(this, it) } },
            Folders.Choice("Mở thư chứa tệp", R.drawable.ic_tab_mail) { openThread(h.item) }))
    }

    private fun onRowClick(r: Row) {
        when (r) {
            is Row.Conv -> {
                // thư: mở thẳng màn hình đọc thư đầy đủ, không qua hộp thoại trung gian
                val first = r.c.items[0]
                if (first.key.startsWith("outbox:")) { Folders.outboxDialog(this, first) { refresh() }; return }
                val mail = if (r.c.pkg == Mail.PKG) r.c.items.filter { !it.out && it.key.startsWith("mail:") }.maxWithOrNull(compareBy<NotifStore.Item>({ !it.read }, { it.time })) else null
                if (mail != null && wide && detail != null) showMail(mail, r.c)
                else if (mail != null) startActivity(Intent(this, MailViewActivity::class.java).putExtra("id", mail.id)) else showConversation(r.c)
            }
            is Row.More -> { if (!expanded.remove(r.pkg)) expanded.add(r.pkg); refresh() }
            is Row.Section -> {}
            is Row.File -> openAttachHit(r.h)
            is Row.App -> changeTab("pkg:" + r.pkg, 1)
            is Row.Head -> if (r.pkg == Mail.PKG && Mail.isEws(this)) {
                val anchor: View = list.getChildAt(rows.indexOf(r) + list.headerViewsCount - list.firstVisiblePosition) ?: list
                Folders.menu(this, ui, anchor, Folders.names.indices.toList()) { i ->
                    Folders.current = i
                    if (filter != "mail") { filter = "mail"; refresh() }
                    Folders.load(this) { refresh() }
                    list.setSelection(0)
                }
            } else {
                val set = HashSet(prefs.getStringSet("collapsed", emptySet()) ?: emptySet())
                if (!set.remove(r.pkg)) set.add(r.pkg)
                prefs.edit().putStringSet("collapsed", set).apply()
                refresh()
            }
        }
    }

    private fun onRowLong(r: Row) {
        when (r) {
            is Row.Conv -> {
                val first = r.c.items[0]
                if (first.id > -1000L) showConvMenu(r.c)
                else if (first.key.startsWith("mail:")) Folders.move(this, ui, list.getChildAt(rows.indexOf(r) + list.headerViewsCount - list.firstVisiblePosition) ?: list, first) { refresh() }
            }
            is Row.Head -> showGroupMenu(r)
            is Row.More -> {}
            is Row.Section -> {}
            is Row.File -> attachHitMenu(r.h)
            is Row.App -> showGroupMenu(Row.Head(r.pkg, r.app, r.total, r.unread, false, r.pinned))
        }
    }

    /** Ghim / bỏ ghim cả ứng dụng: nhóm của ứng dụng luôn nằm trên cùng. */
    private fun toggleAppPin(pkg: String) {
        val set = HashSet(prefs.getStringSet("pinnedApps", emptySet()) ?: emptySet())
        val nowPinned = set.add(pkg)
        if (!nowPinned) set.remove(pkg)
        prefs.edit().putStringSet("pinnedApps", set).apply()
        toast(if (nowPinned) "Đã ghim ứng dụng lên đầu" else "Đã bỏ ghim ứng dụng")
        refresh()
        if (!prefs.getBoolean("groupByApp", true)) toast("Bật “Gom theo ứng dụng” trong Cài đặt để thấy nhóm được ghim")
    }

    /** Loại trừ ứng dụng: ngừng gom thông báo của ứng dụng, ẩn khỏi danh sách và số chưa đọc. Nhận lại ở Cài đặt. */
    private fun muteApp(pkg: String, app: String) {
        val theme = if (ui.dark) AlertDialog.THEME_DEVICE_DEFAULT_DARK else AlertDialog.THEME_DEVICE_DEFAULT_LIGHT
        AlertDialog.Builder(this, theme).setTitle("Ngừng nhận thông báo của “$app”?")
            .setMessage("VietHub sẽ không gom thông báo của ứng dụng này nữa và ẩn các thông báo đã gom (không xoá). Nhận lại ở Cài đặt > Ứng dụng đã loại trừ.")
            .setPositiveButton("Loại trừ") { _, _ ->
                AppFilter.setMuted(this, pkg, true)
                toast("Đã loại trừ $app")
                refresh(); Badge.update(this)
            }.setNegativeButton("Huỷ", null).show()
    }

    /** Giữ lâu tên ứng dụng: thao tác cho cả nhóm (cùng kiểu menu nhấn giữ cuộc trò chuyện). */
    private fun showGroupMenu(h: Row.Head) {
        val at = rows.indexOfFirst { (it is Row.Head && it.pkg == h.pkg) || (it is Row.App && it.pkg == h.pkg) }
        val anchor: View = list.getChildAt(at + list.headerViewsCount - list.firstVisiblePosition) ?: list
        Folders.popup(this, ui, anchor, listOf(
            Folders.Choice(if (h.pinned) "Bỏ ghim ứng dụng" else "Ghim ứng dụng", R.drawable.ic_tab_pin) { toggleAppPin(h.pkg) },
            Folders.Choice("Đánh dấu đã đọc", R.drawable.ic_btn_read) { NotifStore.readAll(this, h.pkg) },
            Folders.Choice("Xoá thông báo (giữ mục ghim)", R.drawable.ic_btn_trash) { NotifStore.deleteApp(this, h.pkg) },
            Folders.Choice("Loại trừ ứng dụng", R.drawable.ic_btn_cancel) { muteApp(h.pkg, h.app) }))
    }

    /** Một bong bóng tin nhắn: tin đến nằm trái, tin do bạn gửi nằm phải (màu xanh). */
    private fun bubble(text: String, out: Boolean, time: Long, img: String = "", call: Boolean = false, recalled: Boolean = false, onTap: (() -> Unit)? = null): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (out) Gravity.END else Gravity.START
            setPadding(0, px(4), 0, px(4))
        }
        val maxW = ((if (wide && paneW > 0) paneW else resources.displayMetrics.widthPixels) * 0.74f).toInt()
        val t = tv(text, 15f * paneScale(), if (out) Color.WHITE else ui.tx, false).apply {
            background = ui.round(if (out) ui.blue else ui.segBg, 18)
            setPadding(px(12), px(8), px(12), px(8)); maxWidth = maxW; setTextIsSelectable(true)
        }
        val bmp = if (img.isNotEmpty()) Images.load(this, img, maxW) else null
        if (bmp != null) {
            val iv = ImageView(this).apply {
                setImageBitmap(bmp); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER
                maxWidth = maxW
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, px(14).toFloat()) }
                }
                clipToOutline = true
                setOnClickListener { showImage(img) }
            }
            wrap.addView(iv, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = px(4) })
        }
        if (text.isNotBlank() || bmp == null) wrap.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))
        if (onTap != null) t.setOnClickListener { onTap() }
        if (call && !out) {
            // cuộc gọi: hiện giữa khung chat, đỏ nếu là cuộc gọi nhỡ
            wrap.gravity = Gravity.CENTER_HORIZONTAL
            t.text = "📞 $text"
            t.setTextColor(if (Calls.missed(text)) ui.red else ui.tx)
        }
        if (recalled && !out) {
            t.alpha = 0.7f
            wrap.addView(tv("🚫 Người gửi đã thu hồi tin này", 12f, ui.red, false).apply { setPadding(px(6), px(3), px(6), 0) },
                LinearLayout.LayoutParams(WRAP, WRAP))
        }
        if (!out && !call && prefs.getBoolean("extract", true)) {
            val hits = Extract.find(text)
            if (hits.isNotEmpty()) {
                val chips = LinearLayout(this).apply { setPadding(0, px(4), 0, 0) }
                for (h in hits) chips.addView(chip(h), LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = px(6) })
                val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }
                wrap.addView(hs, LinearLayout.LayoutParams(maxW, WRAP))
            }
        }
        wrap.addView(tv(Fmt.time(time), 11f, ui.gray, false).apply { setPadding(px(6), px(2), px(6), 0) },
            LinearLayout.LayoutParams(WRAP, WRAP))
        return wrap
    }

    /** Nút nhỏ dưới tin: chạm để gọi / mở link / soạn email / chép mã / mở bản đồ; giữ lâu để chép. */
    private fun chip(h: Extract.Hit): View = tv(Extract.icon(h.kind) + " " + h.label, 13f, ui.blue, true).apply {
        background = ui.round(ui.segBg, 12)
        setPadding(px(10), px(5), px(10), px(5)); maxLines = 1
        setOnClickListener { runHit(h) }
        setOnLongClickListener { copyText(h.value); toast("Đã chép"); true }
    }

    private fun copyText(t: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("VietHub", t))
    }

    private fun runHit(h: Extract.Hit) {
        try {
            when (h.kind) {
                Extract.Kind.OTP -> { copyText(h.value); toast("Đã chép mã ${h.value}") }
                Extract.Kind.PHONE -> startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + android.net.Uri.encode(h.value))))
                Extract.Kind.LINK -> startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(h.value)))
                Extract.Kind.EMAIL -> startActivity(Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:" + h.value)))
                Extract.Kind.ADDRESS -> startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(h.value))))
            }
        } catch (e: Exception) {
            copyText(h.value); toast("Không có ứng dụng để mở, đã chép nội dung")
        }
    }

    /**
     * Thẻ cuộc trò chuyện: đo phần đầu, ô nhập và nút trước, khung chat chiếm phần chỗ còn lại.
     * Nhờ vậy khi bàn phím mở, khung chat thu nhỏ chứ ô nhập và các nút không bị đẩy ra khỏi màn hình.
     */
    private inner class Card : LinearLayout(this@MainActivity) {
        var chat: View? = null
        var fill = false   // trong khung phải của máy gập: lấp đầy chiều cao, khung chat co giãn theo trọng số
        override fun onMeasure(wSpec: Int, hSpec: Int) {
            if (fill) { super.onMeasure(wSpec, hSpec); return }
            val dispH = resources.displayMetrics.heightPixels
            val avail = if (View.MeasureSpec.getMode(hSpec) == View.MeasureSpec.UNSPECIFIED) dispH
                else minOf(View.MeasureSpec.getSize(hSpec), dispH)
            val cw = getChildMeasureSpec(wSpec, paddingLeft + paddingRight, ViewGroup.LayoutParams.MATCH_PARENT)
            var used = paddingTop + paddingBottom
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                if (c === chat) continue
                c.measure(cw, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                used += c.measuredHeight
            }
            var sh = 0
            val s = chat
            if (s != null) {
                s.measure(cw, View.MeasureSpec.makeMeasureSpec(maxOf(avail - used, px(80)), View.MeasureSpec.AT_MOST))
                sh = s.measuredHeight
            }
            setMeasuredDimension(View.MeasureSpec.getSize(wSpec), used + sh)
        }
    }

    /** Xem ảnh toàn màn hình, chạm để đóng. */
    private fun showImage(name: String) {
        val bmp = Images.load(this, name, 1600) ?: return
        val d = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val iv = ImageView(this).apply {
            setImageBitmap(bmp); scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK); setOnClickListener { d.dismiss() }
        }
        d.setContentView(iv)
        d.show()
    }

    /** Máy gập đã mở: đọc thư đầy đủ (đầu thư, tệp đính kèm, nội dung HTML) ngay ở khung bên phải, không mở màn hình riêng. */
    private fun showMail(m: NotifStore.Item, c: Conversation) {
        curHost?.dismiss()
        val d = detail ?: return
        lateinit var host: ConvHost
        host = ConvHost(null, c.conv)
        val rd = MailReader(this, m.id, true) { host.dismiss() }
        mailReader = rd
        host.setOnDismissListener { rd.destroy(); if (mailReader === rd) mailReader = null }
        d.removeAllViews()
        d.addView(rd.view, FrameLayout.LayoutParams(MATCH, MATCH))
        curHost = host; selConv = c.conv
        adapter.notifyDataSetChanged()
    }

    /** Chỗ chứa cuộc trò chuyện: hộp thoại trên điện thoại, hoặc khung bên phải khi màn hình rộng (máy gập đã mở). */
    private inner class ConvHost(val dialog: Dialog?, val conv: String) {
        private var onDis: (() -> Unit)? = null
        private var closed = false
        private fun end() { if (openKey == conv) openKey = null; if (curHost === this) curHost = null }
        fun setOnDismissListener(f: () -> Unit) {
            if (dialog != null) dialog.setOnDismissListener { end(); f() } else onDis = f
        }
        fun dismiss() {
            if (dialog != null) { dialog.dismiss(); return }
            if (closed) return
            closed = true; end()
            detail?.let { d -> d.removeAllViews(); placeholder?.let { d.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) } }
            if (selConv == conv) { selConv = null; adapter.notifyDataSetChanged() }
            onDis?.invoke()
        }
    }

    /** Mở cuộc trò chuyện: mọi tin theo thứ tự thời gian (kèm các tin bạn đã trả lời) + ô trả lời nhanh. */
    private fun showConversation(c: Conversation) {
        NotifStore.markRead(this, c.items.filter { !it.read && it.pkg != Mail.PKG }.map { it.id })
        val inPane = wide && detail != null   // máy gập đã mở / màn hình rộng: hiện ngay ở khung bên phải, không bật hộp thoại
        if (inPane) curHost?.dismiss()
        val dialog = if (inPane) null else Dialog(this).also { it.requestWindowFeature(Window.FEATURE_NO_TITLE) }
        val dlg = ConvHost(dialog, c.conv)
        openKey = c.conv
        val card = Card().apply {
            orientation = LinearLayout.VERTICAL; background = ui.round(ui.cardBg, if (inPane) 24 else 20)
            setPadding(px(20), px(18), px(20), px(12))
            fill = inPane
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(ImageView(this).apply { setImageDrawable(Icons.get(this@MainActivity, c.pkg)) }, LinearLayout.LayoutParams(px(32), px(32)))
        top.addView(tv(c.app, 13f, ui.gray, true).apply { setPadding(px(10), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (c.pinned) top.addView(tv("📌", 13f, ui.gray, false))
        // Tóm tắt bằng AI (tuỳ chọn, mặc định tắt): bấm mới gửi nội dung cuộc trò chuyện này ra ngoài
        if (AiSummary.enabled(this)) top.addView(tv("✦ Tóm tắt", 13f, ui.blue, true).apply {
            setPadding(px(10), px(4), px(6), px(4))
            setOnClickListener {
                val txt = c.items.sortedBy { it.time }.joinToString("\n") { m ->
                    (if (m.out) "Tôi" else m.title.ifBlank { m.app }) + ": " + (if (c.pkg == Mail.PKG && m.full.isNotBlank()) m.full else m.text.ifBlank { m.full })
                }
                AiSummary.run(this@MainActivity, ui, if (c.pkg == Mail.PKG) "chuỗi thư" else "cuộc trò chuyện " + c.app, txt)
            }
        })
        if (inPane) top.addView(tv("✕", 18f, ui.gray, true).apply {
            setPadding(px(14), px(4), px(4), px(4)); contentDescription = "Đóng"; setOnClickListener { dlg.dismiss() }
        })
        card.addView(top)
        if (c.title.isNotBlank()) card.addView(tv(c.title, 18f, ui.tx, true).apply { setPadding(0, px(12), 0, px(4)) })

        val chat = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun fill(items: List<NotifStore.Item>) {
            chat.removeAllViews()
            val msgs = items.sortedBy { it.time }
            val incoming = msgs.count { !it.out }
            for (m in msgs) {
                // chỉ có một tin đến: hiện bản đầy đủ (cả lịch sử / văn bản dài) nếu có
                val body = if ((incoming == 1 || c.pkg == Mail.PKG) && !m.out && m.full.isNotBlank()) m.full else m.text.ifBlank { m.full }
                // tin lẻ có liên kết gốc (hay gặp ở nhật ký Zalo): chạm để mở đúng bài
                val tap: (() -> Unit)? = if (m.pkg == Mail.PKG && !m.out) ({ dlg.dismiss(); startActivity(Intent(this, MailViewActivity::class.java).putExtra("id", m.id)) }) else if (!m.out && !m.call && (ReplyHub.hasItem(m.id) || ZaloDiary.isDiaryTitle(m.title) || (m.pkg.startsWith("com.zing.zalo") && Fmt.fold(m.title.trim()) == "zalo"))) ({ dlg.dismiss(); openItem(c, m) }) else null
                chat.addView(bubble(body, m.out, m.time, m.img, m.call, m.recalled, tap), LinearLayout.LayoutParams(MATCH, WRAP))
                if (m.pkg == Mail.PKG && !m.out) chat.addView(tv("📎 Mở thư đầy đủ (HTML, ảnh, tệp đính kèm)", 14f, ui.blue, true).apply {
                    background = ui.round(ui.segBg, 12); setPadding(px(12), px(8), px(12), px(8))
                    setOnClickListener { dlg.dismiss(); startActivity(Intent(this@MainActivity, MailViewActivity::class.java).putExtra("id", m.id)) }
                }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = px(2); bottomMargin = px(4); leftMargin = px(2) })
                // bài nhật ký Zalo có ảnh nhưng thông báo không kèm ảnh: hiện thẻ số ảnh, chạm để mở bài trong Zalo
                val card0 = if (!m.out && m.img.isEmpty() && ZaloDiary.personOf(m.title) != null) ZaloDiary.mediaCard(m.text.ifBlank { m.full }) else null
                if (card0 != null) chat.addView(tv(card0, 14f, ui.blue, true).apply {
                    background = ui.round(ui.segBg, 12); setPadding(px(12), px(8), px(12), px(8))
                    setOnClickListener { dlg.dismiss(); openItem(c, m) }
                }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = px(2); bottomMargin = px(4); leftMargin = px(2) })
            }
        }
        fill(c.items)
        if (inPane) {
            // A− / A+: chỉnh cỡ chữ tin nhắn ở khung phải (nhớ lại lần sau), đặt trước nút ✕
            lateinit var pctV: TextView
            fun step(d: Int) {
                prefs.edit().putInt("paneText", (prefs.getInt("paneText", 100) + d).coerceIn(80, 200)).apply()
                pctV.text = prefs.getInt("paneText", 100).toString() + "%"
                val fresh = NotifStore.snapshot(this).filter { it.conv == c.conv }
                if (fresh.isNotEmpty()) fill(fresh)
            }
            fun sz(t: String, d: Int) = tv(t, 15f, ui.blue, true).apply {
                setPadding(px(10), px(4), px(6), px(4)); setOnClickListener { step(d) }
                contentDescription = if (d > 0) "Tăng cỡ chữ" else "Giảm cỡ chữ"
            }
            val at = maxOf(0, top.childCount - 1)
            pctV = tv(prefs.getInt("paneText", 100).toString() + "%", 12.5f, ui.gray, true).apply { setPadding(px(2), px(4), px(2), px(4)); minWidth = px(42); gravity = Gravity.CENTER }
            top.addView(sz("A−", -5), at)
            top.addView(pctV, at + 1)
            top.addView(sz("A+", 5), at + 2)
        }
        val scroll = ScrollView(this)
        card.chat = scroll   // khung chat co giãn theo chỗ còn trống (bàn phím mở thì thu nhỏ), ô nhập và nút luôn hiện
        scroll.addView(chat)
        card.addView(scroll, if (inPane) LinearLayout.LayoutParams(MATCH, 0, 1f) else LinearLayout.LayoutParams(MATCH, WRAP))
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }

        if (c.items.any { Help.looksRedacted(it.title, it.text) }) {
            card.addView(tv("🔒 Android đã ẩn nội dung nhạy cảm của thông báo này (thường là mã OTP). Chạm để biết vì sao và cách xem ›",
                13f, ui.blue, false).apply {
                setPadding(0, px(8), 0, px(4)); setOnClickListener { Help.showSensitive(this@MainActivity, ui.dark) }
            })
        }

        var key = c.replyKey
        var quick = ReplyHub.canReplyNow(key, c.conv, c.pkg)

        /** Ứng dụng không cho trả lời từ thông báo: chép tin vào bộ nhớ tạm rồi mở đúng cuộc trò chuyện để dán. */
        val auto = ReplyAssist.enabled(this) && prefs.getBoolean("autoSend", true)
        fun viaClipboard(t: String) {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("VietHub", t))
            // gửi tự động chỉ khi mở được ĐÚNG cuộc trò chuyện (tránh điền nhầm vào chỗ khác)
            if (auto) ReplyAssist.request(c.pkg, t, key, c.app, c.title)
            val r = ReplyHub.open(this, key, c.conv, c.pkg, c.title)
            if (auto && r != 2) ReplyAssist.cancel()
            dlg.dismiss()
            toast(when (r) {
                2 -> if (auto) "Đang mở cuộc trò chuyện và gửi tự động…" else "Đã chép tin. Dán vào ô nhắn tin của cuộc trò chuyện rồi gửi."
                5 -> "Đã chép tin. Đang mở đúng cuộc trò chuyện, hãy dán vào ô nhắn tin rồi gửi."
                1 -> "Đã chép tin và mở ứng dụng. Hãy vào đúng cuộc trò chuyện, dán rồi gửi."
                else -> "Đã chép tin nhưng không mở được ứng dụng"
            })
        }

        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(10), 0, px(6)) }
        val et = EditText(this).apply {
            hint = if (quick) "Trả lời…" else "Soạn tin trả lời…"; textSize = 15f; setTextColor(ui.tx); setHintTextColor(ui.gray)
            background = ui.round(ui.segBg, 18); setPadding(px(14), px(9), px(14), px(9)); maxLines = 4
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val send = tv(if (quick || c.pkg == Mail.PKG) "Gửi" else if (auto) "Gửi tự động" else "Chép & mở", 15f, ui.blue, true).apply { setPadding(px(14), px(8), px(4), px(8)) }
        send.setOnClickListener {
            val t = et.text.toString().trim()
            if (t.isEmpty()) return@setOnClickListener
            if (c.pkg == Mail.PKG) {
                // trả lời thư qua SMTP (không dùng thông báo gốc)
                val target = c.items.filter { !it.out }.maxByOrNull { it.time }
                send.isEnabled = false; send.text = "Đang gửi…"
                Thread {
                    val err = Mail.reply(applicationContext, target?.meta.orEmpty(), t)
                    runOnUiThread {
                        send.isEnabled = true; send.text = "Gửi"
                        if (err == null) {
                            val now = System.currentTimeMillis()
                            NotifStore.addOutgoing(this, "mail:out:$now|" + target?.key.orEmpty().removePrefix("mail:"), c.pkg, c.app, c.title, t, now)
                            chat.addView(bubble(t, true, now), LinearLayout.LayoutParams(MATCH, WRAP))
                            et.setText("")
                            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                            toast("Đã gửi thư trả lời")
                        } else toast(err)
                    }
                }.start()
                return@setOnClickListener
            }
            // luôn thử trả lời trực tiếp trước (thông báo mới có thể vừa xuất hiện); không được thì chép & mở
            if (ReplyHub.reply(this, key, c.conv, c.pkg, t)) {
                val now = System.currentTimeMillis()
                NotifStore.addOutgoing(this, key, c.pkg, c.app, c.title, t, now)
                chat.addView(bubble(t, true, now), LinearLayout.LayoutParams(MATCH, WRAP))
                et.setText("")
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
            } else viaClipboard(t)   // thông báo gốc đã hết hiệu lực: chuyển sang cách chép & mở
        }
        row.addView(et, LinearLayout.LayoutParams(0, WRAP, 1f))
        // Gửi ảnh: thông báo chỉ nhận được chữ nên ảnh đi qua nút Chia sẻ của ứng dụng gốc (chọn ảnh, rồi chọn người nhận trong đó)
        val pic = tv("🖼", 20f, ui.blue, false).apply {
            setPadding(px(10), px(6), px(2), px(6))
            setOnClickListener {
                pickPkg = c.pkg; pickApp = c.app
                try {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), reqPickImage)
                } catch (e: Exception) { toast("Không mở được trình chọn ảnh") }
            }
        }
        if (c.pkg != Mail.PKG) row.addView(pic)
        row.addView(send)
        if (c.pkg != Mail.PKG || Mail.smtpConfigured(this)) card.addView(row)   // trả lời thư cần cài đặt SMTP
        val note = run {
            val v = tv(if (c.pkg == Mail.PKG) "Muốn trả lời thư ngay trong VietHub: vào Cài đặt > Hộp thư, nhập máy chủ gửi thư (SMTP)." else if (auto) "Ứng dụng này không có nút trả lời trên thông báo. VietHub sẽ mở đúng cuộc trò chuyện, điền tin của bạn và bấm gửi giúp (qua Trợ năng). Nếu không gửi được, tin vẫn được chép sẵn để bạn dán."
                else "Ứng dụng này không cho trả lời trực tiếp từ thông báo. VietHub sẽ chép tin của bạn và mở đúng cuộc trò chuyện để bạn dán và gửi. Bật “Trả lời tự động” trong Cài đặt để VietHub gửi giúp.",
                12f, ui.gray, false).apply { setPadding(0, 0, 0, px(4)) }
            if (c.pkg != Mail.PKG || !Mail.smtpConfigured(this)) card.addView(v)
            v
        }
        fun applyQuick() {
            send.text = if (quick) "Gửi" else if (auto) "Gửi tự động" else "Chép & mở"
            et.hint = if (quick) "Trả lời…" else "Soạn tin trả lời…"
            note.visibility = if (quick) View.GONE else View.VISIBLE
        }
        applyQuick()

        fun btn(t: String, col: Int, f: () -> Unit) = tv(t, 15f, col, true).apply {
            gravity = Gravity.CENTER; setPadding(0, px(12), 0, px(6)); setOnClickListener { f() }
        }
        var ids = c.items.map { it.id }
        val bar = LinearLayout(this)
        // cuộc “Tên - Đã đăng nhật ký”: nút mở đúng bài đăng mới nhất bằng liên kết gốc của thông báo
        val diaryPost = if (ZaloDiary.personOf(c.title) != null) c.items.firstOrNull { !it.out } else null
        if (diaryPost != null) bar.addView(btn("Mở bài", ui.blue) {
            dlg.dismiss(); openItem(c, diaryPost)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (c.pkg != Mail.PKG) bar.addView(btn("Mở ứng dụng", ui.blue) {
            dlg.dismiss(); openConv(c)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (canCallBack(c)) bar.addView(btn("📞 Gọi lại", ui.green) {
            dlg.dismiss(); callBack(c)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(btn(if (c.pinned) "Bỏ ghim" else "Ghim", ui.blue) {
            dlg.dismiss(); NotifStore.setPinned(this, ids, !c.pinned)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(btn("Xoá", ui.red) { dlg.dismiss(); NotifStore.deleteIds(this, ids) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        card.addView(bar)

        if (inPane) {
            detail!!.let { d ->
                d.removeAllViews()
                d.addView(card, FrameLayout.LayoutParams(MATCH, MATCH))
            }
            curHost = dlg; selConv = c.conv
            adapter.notifyDataSetChanged()
        } else {
            // Cửa sổ phủ kín màn hình, thẻ nằm sát đáy. Khi bàn phím mở, đẩy cả thẻ lên trên bàn phím
            // (khung chat tự thu nhỏ) để không có gì bị bàn phím đè; chạm vùng trống để đóng.
            val basePad = ui.edge
            val root = FrameLayout(this).apply {
                setPadding(basePad, basePad, basePad, basePad)
                setOnClickListener { dlg.dismiss() }
            }
            card.isClickable = true
            root.addView(card, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
            dialog!!.setContentView(root)
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setGravity(Gravity.BOTTOM)
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
                // Phòng khi hệ thống không tự co cửa sổ (Android mới / một số hãng): tự đo phần bàn phím che rồi chừa chỗ.
                val decor = decorView
                val frame = android.graphics.Rect()
                val loc = IntArray(2)
                var lastPad = -1
                decor.viewTreeObserver.addOnGlobalLayoutListener {
                    decor.getWindowVisibleDisplayFrame(frame)
                    root.getLocationOnScreen(loc)
                    val overlap = maxOf(0, loc[1] + root.height - frame.bottom)
                    val pad = basePad + overlap
                    if (pad != lastPad) {
                        val grew = lastPad >= 0 && pad > lastPad
                        lastPad = pad
                        root.setPadding(basePad, basePad, basePad, pad)
                        if (grew) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }   // bàn phím vừa mở: cuộn tới tin mới nhất
                    }
                }
            }
            dialog.show()
            curHost = dlg
        }

        // Cập nhật theo thời gian thực: tin mới / ảnh mới / khả năng trả lời đổi thì khung hội thoại tự vẽ lại
        var lastSig = ""
        var shownCount = c.items.size
        val live: () -> Unit = {
            val fresh = NotifStore.snapshot(this).filter { it.conv == c.conv }
            if (fresh.isEmpty()) dlg.dismiss() else {
                val unread = fresh.filter { !it.read && it.pkg != Mail.PKG }.map { it.id }
                if (unread.isNotEmpty()) NotifStore.markRead(this, unread)
                val sig = fresh.sortedBy { it.time }.joinToString(",") { "${it.id}|${it.img}|${it.text.length}" }
                if (sig != lastSig) {
                    val first = lastSig.isEmpty()
                    lastSig = sig
                    ids = fresh.map { it.id }
                    key = (fresh.filter { !it.out }.maxByOrNull { it.time } ?: fresh.maxByOrNull { it.time })!!.key
                    quick = ReplyHub.canReplyNow(key, c.conv, c.pkg)
                    applyQuick()
                    if (!first) {
                        fill(fresh)
                        if (fresh.size > shownCount) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                    }
                    shownCount = fresh.size
                }
            }
        }
        NotifStore.listen(live)
        dlg.setOnDismissListener { NotifStore.unlisten(live) }
        live()
    }

    private val reqPickImage = 21
    private var pickPkg = ""
    private var pickApp = ""

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 41) { mailReader?.onResult(req, res, data); return }   // lưu tệp đính kèm của thư đang đọc ở khung phải
        if (req != reqPickImage || res != RESULT_OK) return
        val uri = data?.data ?: return
        val pkg = pickPkg
        if (pkg.isEmpty()) return
        try {
            val send = Intent(Intent.ACTION_SEND).setType(contentResolver.getType(uri) ?: "image/*")
                .putExtra(Intent.EXTRA_STREAM, uri).setPackage(pkg)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(send)
            toast("Chọn đúng người nhận trong $pickApp để gửi ảnh")
        } catch (e: Exception) {
            toast("$pickApp không nhận ảnh chia sẻ từ VietHub")
        }
    }

    /** Gọi lại cuộc gọi nhỡ: bấm nút "Gọi lại" của ứng dụng gốc, không có thì quay số, không có số thì mở cuộc trò chuyện. */
    /** Có nút "Gọi lại": cuộc gọi nhận diện được, hoặc tin của ứng dụng gọi điện (Honor... nội dung cuộc gọi nhỡ khác mẫu). */
    private fun canCallBack(c: Conversation): Boolean =
        c.items.any { it.call && !it.out } || (isDialerPkg(c.pkg) && c.items.any { !it.out && Calls.number(it.title + " " + it.text) != null })

    private fun isDialerPkg(p: String) = listOf("dialer", "incallui", "telecom", "com.android.phone", "contacts").any { p.contains(it) }

    private fun callBack(c: Conversation) {
        val txt = c.items.filter { !it.out && (it.call || isDialerPkg(it.pkg)) }.joinToString(" ") { it.title + " " + it.text }
        when (ReplyHub.callBack(this, c.replyKey, c.conv, c.pkg, txt)) {
            3 -> toast("Đang gọi lại bằng ứng dụng ${c.app}…")
            4 -> {}
            2 -> toast("Ứng dụng này không có nút gọi lại. Đã mở cuộc trò chuyện, hãy bấm gọi trong đó.")
            5 -> toast("Đã mở ${c.app} và đang tìm đúng cuộc trò chuyện “${c.title}”…")
            1 -> toast("Không còn liên kết tới cuộc trò chuyện, đã mở ứng dụng ${c.app}")
            else -> toast("Không gọi lại được")
        }
    }

    /** Chạm một thông báo lẻ: mở đúng bài qua liên kết gốc của nó; mất liên kết thì chỉ mở được ứng dụng. */
    private fun openItem(c: Conversation, m: NotifStore.Item) {
        when (ReplyHub.openItem(this, m.id, m.key, m.pkg, m.text)) {
            2 -> {}
            1 -> toast("Không còn liên kết tới đúng bài (máy đã khởi động lại hoặc ${c.app} đã huỷ thông báo gốc), đã mở ứng dụng ${c.app}")
            else -> toast("Không mở được ứng dụng")
        }
    }

    /** Mở đúng cuộc trò chuyện trong ứng dụng gốc (nếu còn liên kết), không thì mở ứng dụng. */
    private fun openConv(c: Conversation) {
        when (ReplyHub.open(this, c.replyKey, c.conv, c.pkg, c.title)) {
            2 -> {}
            5 -> toast("Thông báo gốc đã mất liên kết. Đã mở ${c.app} và đang tìm đúng cuộc trò chuyện “${c.title}”…")
            1 -> toast("Không còn liên kết tới đúng cuộc trò chuyện (thông báo gốc đã bị xoá hoặc máy đã khởi động lại), đã mở ứng dụng. Bật Trợ năng của VietHub để tự mở đúng cuộc trò chuyện.")
            else -> toast("Không mở được ứng dụng")
        }
    }

    /** Giữ lâu một cuộc trò chuyện: menu nhanh. */
    private fun showConvMenu(c: Conversation) {
        val appPinned = (prefs.getStringSet("pinnedApps", null) ?: emptySet()).contains(c.pkg)
        val ids = c.items.map { it.id }
        val at = rows.indexOfFirst { it is Row.Conv && it.c.conv == c.conv }
        val anchor: View = list.getChildAt(at + list.headerViewsCount - list.firstVisiblePosition) ?: list
        val mail = if (c.pkg == Mail.PKG) c.items.firstOrNull { !it.out && it.key.startsWith("mail:") } else null
        val choices = ArrayList<Folders.Choice>()
        if (mail != null) choices.addAll(Folders.replyChoices(this, mail.id))
        choices.add(Folders.Choice("Đánh dấu đã đọc", R.drawable.ic_btn_read) { NotifStore.markRead(this, ids) })
        choices.add(Folders.Choice(if (c.pinned) "Bỏ ghim" else "Ghim", R.drawable.ic_tab_pin) { NotifStore.setPinned(this, ids, !c.pinned) })
        choices.add(Folders.Choice("Xoá cuộc trò chuyện", R.drawable.ic_btn_trash) { NotifStore.deleteIds(this, ids) })
        choices.add(Folders.Choice(if (appPinned) "Bỏ ghim ứng dụng “${c.app}”" else "Ghim ứng dụng “${c.app}”", R.drawable.ic_tab_apps) { toggleAppPin(c.pkg) })
        choices.add(Folders.Choice("Loại trừ ứng dụng “${c.app}”", R.drawable.ic_btn_cancel) { muteApp(c.pkg, c.app) })
        Folders.popup(this, ui, anchor, choices)
    }

    /** Chấm báo chưa đọc trên avatar / biểu tượng, viền cùng màu nền thẻ. */
    private fun markUnread(dot: View, on: Boolean, selected: Boolean = false) {
        dot.background = ui.circle(ui.blue).apply { setStroke(px(2), if (selected) ui.selBg else ui.cardBg) }
        dot.contentDescription = "Chưa đọc"
        dot.visibility = if (on) View.VISIBLE else View.GONE
    }

    /** Dòng cuộc trò chuyện. grouped = nằm dưới tên ứng dụng (không lặp biểu tượng / tên app). */
    private inner class Holder(val grouped: Boolean) {
        val outer = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val gap = View(this@MainActivity)
        val root = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val sep = View(this@MainActivity).apply { setBackgroundColor(ui.sep) }
        val dot = View(this@MainActivity)
        val avaBox = FrameLayout(this@MainActivity)
        val icon = ImageView(this@MainActivity)
        val name = tv("", 12.5f, ui.gray, true)
        val time = tv("", 12f, ui.gray, false)
        val title = tv("", 15f, ui.tx, true)
        val cnt = tv("", 11f, Color.WHITE, true)
        val body = tv("", 14f, ui.gray, false)
        val subject = tv("", 14f, ui.tx, false)   // chỉ dùng cho dòng thư
        val row = LinearLayout(this@MainActivity)
        val ava = ImageView(this@MainActivity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) { o.setOval(0, 0, v.width, v.height) }
            }
            clipToOutline = true
        }
        val thumb = ImageView(this@MainActivity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, px(12).toFloat()) }
            }
            clipToOutline = true
        }

        init {
            // nội dung sát lề trái; chấm chưa đọc nằm ở góc trên phải avatar / biểu tượng
            row.setPadding(px(12), px(9), px(14), px(9))
            if (!grouped) avaBox.addView(icon, FrameLayout.LayoutParams(px(40), px(40)))
            avaBox.addView(ava, FrameLayout.LayoutParams(px(40), px(40)))
            avaBox.addView(dot, FrameLayout.LayoutParams(px(12), px(12), Gravity.TOP or Gravity.END))
            row.addView(avaBox, LinearLayout.LayoutParams(px(40), px(40)).apply {
                rightMargin = px(10); if (grouped) gravity = Gravity.CENTER_VERTICAL
            })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            val l1 = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL }
            name.maxLines = 1; name.ellipsize = TextUtils.TruncateAt.END
            title.maxLines = 1; title.ellipsize = TextUtils.TruncateAt.END
            // chỉ 1 dòng nội dung; muốn đọc đầy đủ thì chạm để mở cuộc trò chuyện
            body.maxLines = 1; body.ellipsize = TextUtils.TruncateAt.END; body.setSingleLine(true)
            subject.maxLines = 1; subject.ellipsize = TextUtils.TruncateAt.END; subject.visibility = View.GONE
            cnt.background = ui.round(ui.blue, 12); cnt.setPadding(px(6), px(1), px(6), px(1)); cnt.visibility = View.GONE
            val titleRow = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL }
            titleRow.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
            titleRow.addView(cnt, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = px(6); rightMargin = px(6) })
            if (grouped) {
                l1.addView(titleRow, LinearLayout.LayoutParams(0, WRAP, 1f)); l1.addView(time)
                col.addView(l1); col.addView(subject); col.addView(body)
            } else {
                l1.addView(name, LinearLayout.LayoutParams(0, WRAP, 1f)); l1.addView(time)
                col.addView(l1); col.addView(titleRow); col.addView(subject); col.addView(body)
            }
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(thumb, LinearLayout.LayoutParams(px(52), px(52)).apply { leftMargin = px(10); gravity = Gravity.CENTER_VERTICAL })
            root.addView(row)
            root.addView(sep, LinearLayout.LayoutParams(MATCH, 1).apply { leftMargin = px(if (grouped) 12 else 62) })
            outer.addView(gap, LinearLayout.LayoutParams(MATCH, 0))
            outer.addView(root, LinearLayout.LayoutParams(MATCH, WRAP))
            outer.tag = this
        }
    }

    /** Dòng thư: người gửi / tiêu đề (đậm khi chưa đọc) / một dòng nội dung; kẹp giấy nếu có tệp đính kèm. */
    private fun bindMail(h: Holder, c: Conversation) {
        val isMail = c.pkg == Mail.PKG
        val padV = px(if (isMail) 13 else 9)
        h.row.setPadding(px(12), padV, px(14), padV)
        for (v in listOf(h.subject, h.body)) (v.layoutParams as LinearLayout.LayoutParams).let {
            val top = if (isMail) px(3) else 0
            if (it.topMargin != top) { it.topMargin = top; v.layoutParams = it }
        }
        // thư đang hiển thị = thư sẽ mở khi chạm (ưu tiên chưa đọc, rồi mới nhất)
        val m = if (isMail) c.items.filter { !it.out && it.key.startsWith("mail:") }
            .maxWithOrNull(compareBy<NotifStore.Item>({ !it.read }, { it.time })) else null
        if (m == null) { h.subject.visibility = View.GONE; return }
        val meta = m.meta.split("\n")
        val sub = meta.getOrNull(1).orEmpty().ifBlank { if (meta.size > 1) "(Không có tiêu đề)" else m.text.substringBefore(" — ") }
        h.subject.text = sub
        h.subject.setTypeface(null, if (c.unread > 0) Typeface.BOLD else Typeface.NORMAL)
        h.subject.visibility = View.VISIBLE
        val clip = if (hasFile(m)) getDrawable(R.drawable.ic_fmt_attach)!!.mutate().apply { setTint(ui.gray); setBounds(0, 0, px(16), px(16)) } else null
        h.subject.setCompoundDrawablesRelative(null, null, clip, null)
        h.subject.compoundDrawablePadding = px(6)
        h.subject.contentDescription = if (clip != null) "$sub, có tệp đính kèm" else sub
        val full = m.text
        val snippet = if (full.startsWith("$sub — ")) full.removePrefix("$sub — ")
            else if (full.contains(" — ")) full.substringAfter(" — ") else ""
        h.body.text = snippet.ifBlank { "(Thư không có nội dung chữ)" }
        h.body.setTextColor(ui.gray)
        h.body.visibility = View.VISIBLE
    }

    /** Thư mới lưu sẵn cờ ở dòng 5 của meta; thư cũ thì dò danh sách tệp ghi cuối nội dung (bỏ ảnh chữ ký image001...). */
    private fun hasFile(m: NotifStore.Item): Boolean {
        m.meta.split("\n").getOrNull(4)?.let { return it == "1" }
        return m.full.lineSequence().any { l ->
            val name = l.substringAfter(' ', "")
            name.contains('.') && l.substringBefore(' ') == FileIcons.emoji(name) &&
                !Regex("(?i)^image\\d+\\.(png|jpe?g|gif)$").matches(name)
        }
    }

    /** Tiêu đề nhóm: biểu tượng + TÊN ỨNG DỤNG nổi bật, số mục, huy hiệu chưa đọc. */
    private inner class HeadHolder {
        val outer = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val gap = View(this@MainActivity)
        val root = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val icon = ImageView(this@MainActivity)
        val name = tv("", 18f, ui.tx, true)
        val sub = tv("", 12.5f, ui.gray, false)
        val sub2 = tv("", 12.5f, ui.gray, false)
        val badge = tv("", 12f, Color.WHITE, true)
        val arrow = tv("", 16f, ui.gray, false)

        init {
            val row = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(8), px(9), px(10), px(9)) }
            // nền xám nhạt trong suốt cho tiêu đề nhóm; bo 18 = bo thẻ 24 trừ lề 6 nên hai góc đồng tâm
            row.background = ui.round(if (ui.dark) 0x1FFFFFFF else 0x14787880, Ui.CARD_R - 6)
            row.addView(icon, LinearLayout.LayoutParams(px(36), px(36)).apply { rightMargin = px(10) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            name.maxLines = 1; name.ellipsize = TextUtils.TruncateAt.END
            sub.maxLines = 1; sub.ellipsize = TextUtils.TruncateAt.END; sub2.maxLines = 1; sub2.ellipsize = TextUtils.TruncateAt.END
            col.addView(name); col.addView(sub); col.addView(sub2)
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            badge.background = ui.round(ui.blue, 12); badge.setPadding(px(8), px(2), px(8), px(2))
            row.addView(badge, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = px(10) })
            row.addView(arrow)
            root.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(px(6), px(6), px(6), px(6)) })
            outer.addView(gap, LinearLayout.LayoutParams(MATCH, 0))
            outer.addView(root, LinearLayout.LayoutParams(MATCH, WRAP))
            outer.tag = this
        }
    }

    /** Tiêu đề mục kết quả tìm kiếm: chữ nhỏ viết hoa, nằm ngoài thẻ. */
    private inner class SectionHolder {
        val outer = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val text = tv("", 12.5f, ui.gray, true).apply { setPadding(px(26), px(14), px(16), px(0)) }
        init { outer.addView(text, LinearLayout.LayoutParams(MATCH, WRAP)); outer.tag = this }
    }

    /** Một tệp đính kèm khớp: biểu tượng đúng loại tệp, tên tệp, đoạn chữ quanh chỗ khớp, thư chứa tệp. */
    private inner class FileHolder {
        val outer = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val gap = View(this@MainActivity)
        val root = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val line = View(this@MainActivity)
        val icon = ImageView(this@MainActivity)
        val name = tv("", 15.5f, ui.tx, true)
        val snip = tv("", 13f, ui.tx, false)
        val mail = tv("", 12f, ui.gray, false)
        init {
            line.setBackgroundColor(ui.sep)
            val row = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(12), px(11), px(16), px(11)) }
            row.addView(icon, LinearLayout.LayoutParams(px(40), px(40)).apply { rightMargin = px(10) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            name.maxLines = 1; name.ellipsize = TextUtils.TruncateAt.MIDDLE
            snip.maxLines = 2; snip.ellipsize = TextUtils.TruncateAt.END
            mail.maxLines = 1; mail.ellipsize = TextUtils.TruncateAt.END
            col.addView(name); col.addView(snip); col.addView(mail)
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            root.addView(row)
            root.addView(line, LinearLayout.LayoutParams(MATCH, 1).apply { leftMargin = px(62) })
            outer.addView(gap, LinearLayout.LayoutParams(MATCH, 0))
            outer.addView(root, LinearLayout.LayoutParams(MATCH, WRAP))
            outer.tag = this
        }
    }

    /** Dòng ứng dụng trong tab Ứng dụng: logo app, tên, số mục, huy hiệu số tin chưa đọc. */
    private inner class AppHolder {
        val outer = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val gap = View(this@MainActivity)
        val root = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val line = View(this@MainActivity)
        val icon = ImageView(this@MainActivity)
        val dot = View(this@MainActivity)
        val name = tv("", 17f, ui.tx, true)
        val sub = tv("", 12.5f, ui.gray, false)
        val sub2 = tv("", 12.5f, ui.gray, false)
        val badge = tv("", 13f, Color.WHITE, true)
        /** Nút phân tích tần suất hoạt động của ứng dụng (biểu đồ cột). */
        val stats = ImageView(this@MainActivity)

        init {
            line.setBackgroundColor(ui.sep)
            val row = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(12), px(12), px(16), px(12)) }
            val box = FrameLayout(this@MainActivity)
            box.addView(icon, FrameLayout.LayoutParams(px(46), px(46)))
            box.addView(dot, FrameLayout.LayoutParams(px(12), px(12), Gravity.TOP or Gravity.END))
            row.addView(box, LinearLayout.LayoutParams(px(46), px(46)).apply { rightMargin = px(12) })
            val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            name.maxLines = 1; name.ellipsize = TextUtils.TruncateAt.END
            sub.maxLines = 1; sub.ellipsize = TextUtils.TruncateAt.END; sub2.maxLines = 1; sub2.ellipsize = TextUtils.TruncateAt.END
            col.addView(name); col.addView(sub); col.addView(sub2)
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            stats.setImageResource(R.drawable.ic_stats); stats.setColorFilter(ui.tabBlue)
            stats.background = ui.round((((if (ui.dark) 0x33 else 0x1F) shl 24) or (ui.blue and 0xFFFFFF)), 18)
            stats.setPadding(px(8), px(8), px(8), px(8)); stats.isFocusable = false
            stats.contentDescription = "Phân tích tần suất hoạt động"
            badge.gravity = Gravity.CENTER; badge.background = ui.round(ui.red, 12)
            badge.setPadding(px(9), px(3), px(9), px(3)); badge.minWidth = px(26)
            row.addView(badge, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = px(10) })   // số chưa đọc nằm trái nút thống kê
            row.addView(stats, LinearLayout.LayoutParams(px(34), px(34)).apply { rightMargin = px(10) })
            row.addView(tv("›", 20f, ui.gray, false))
            root.addView(row)
            root.addView(line, LinearLayout.LayoutParams(MATCH, 1).apply { leftMargin = px(70) })
            outer.addView(gap, LinearLayout.LayoutParams(MATCH, 0))
            outer.addView(root, LinearLayout.LayoutParams(MATCH, WRAP))
            outer.tag = this
        }
    }

    /** Dòng i mở đầu một thẻ: tiêu đề nhóm, dòng đầu tiên; các dòng tiếp theo (cuộc trò chuyện, "Xem thêm", ứng dụng) cùng thẻ với dòng trước. */
    private fun startsCard(i: Int) = i == 0 || rows[i] is Row.Head || rows[i] is Row.Section || rows[i - 1] is Row.Section
    private fun endsCard(i: Int) = i == rows.size - 1 || startsCard(i + 1)

    /** Áp nền thẻ bo (theo vị trí trong thẻ), khe giữa các thẻ và đường kẻ (bỏ ở dòng cuối thẻ). */
    private fun placeCard(i: Int, gap: View, card: View, sep: View?, sel: Boolean = false) {
        val st = startsCard(i); val en = endsCard(i)
        card.background = ui.card(if (st && en) 0 else if (st) 1 else if (en) 3 else 2, sel)
        val h = if (st && i > 0) px(10) else 0
        val lp = gap.layoutParams as? LinearLayout.LayoutParams
        if (lp == null || lp.height != h) gap.layoutParams = LinearLayout.LayoutParams(MATCH, h)
        sep?.visibility = if (en) View.GONE else View.VISIBLE
    }

    /** Dòng "Xem thêm N mục" / "Thu gọn": nằm cuối thẻ của nhóm. */
    private inner class MoreHolder {
        val outer = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val gap = View(this@MainActivity)
        val card = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        val text = tv("", 14f, ui.blue, true).apply { setPadding(px(12), px(10), px(16), px(14)) }
        init {
            outer.addView(gap, LinearLayout.LayoutParams(MATCH, 0))
            card.addView(text, LinearLayout.LayoutParams(MATCH, WRAP))
            outer.addView(card, LinearLayout.LayoutParams(MATCH, WRAP))
            outer.tag = this
        }
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int): Any = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 7
        override fun getItemViewType(i: Int) = when (val r = rows[i]) {
            is Row.Head -> 0
            is Row.Conv -> if (r.grouped) 1 else 3
            is Row.More -> 2
            is Row.App -> 4
            is Row.Section -> 5
            is Row.File -> 6
        }

        override fun getView(i: Int, cv: View?, parent: ViewGroup?): View {
            return when (val r = rows[i]) {
                is Row.Head -> {
                    val h = (cv?.tag as? HeadHolder) ?: HeadHolder()
                    placeCard(i, h.gap, h.root, null)
                    h.icon.setImageDrawable(Icons.get(this@MainActivity, r.pkg))
                    h.name.text = (if (r.pinned) "📌 ${r.app}" else r.app) + (if (r.pkg == Mail.PKG && Mail.isEws(this@MainActivity)) " - " + Folders.names[if (filter == "mail") Folders.current else 0] else "")
                    if (r.pkg == Mail.PKG) {
                        val l1 = mailSub1()
                        h.sub.text = l1; h.sub.visibility = if (l1.isBlank()) View.GONE else View.VISIBLE
                        h.sub2.text = mailSub2(if (filter == "mail" && Folders.loading) "đang tải…" else "${r.total} mục"); h.sub2.visibility = View.VISIBLE
                    } else {
                        h.sub.text = "${r.total} mục"; h.sub.visibility = View.VISIBLE; h.sub2.visibility = View.GONE
                    }
                    h.badge.text = r.unread.toString()
                    h.badge.visibility = if (r.unread > 0) View.VISIBLE else View.GONE
                    h.arrow.text = if (r.collapsed) "▸" else "▾"
                    h.outer
                }
                is Row.App -> {
                    val h = (cv?.tag as? AppHolder) ?: AppHolder()
                    placeCard(i, h.gap, h.root, h.line)
                    h.icon.setImageDrawable(Icons.get(this@MainActivity, r.pkg))
                    h.name.text = if (r.pinned) "📌 ${r.app}" else r.app
                    h.name.setTypeface(null, if (r.unread > 0) Typeface.BOLD else Typeface.NORMAL)
                    markUnread(h.dot, r.unread > 0)
                    val cnt = if (r.unread > 0) "${r.total} mục  ·  ${r.unread} chưa đọc" else "${r.total} mục"
                    if (r.pkg == Mail.PKG) {
                        val l1 = mailSub1()
                        h.sub.text = l1; h.sub.visibility = if (l1.isBlank()) View.GONE else View.VISIBLE
                        h.sub2.text = mailSub2(cnt); h.sub2.visibility = View.VISIBLE
                    } else {
                        h.sub.text = cnt; h.sub.visibility = View.VISIBLE; h.sub2.visibility = View.GONE
                    }
                    h.badge.text = if (r.unread > 99) "99+" else r.unread.toString()
                    h.badge.visibility = if (r.unread > 0) View.VISIBLE else View.GONE
                    h.stats.setOnClickListener { AppStats.show(this@MainActivity, ui, r.pkg, r.app) }
                    h.outer
                }
                is Row.Section -> {
                    val h = (cv?.tag as? SectionHolder) ?: SectionHolder()
                    h.text.text = r.title.uppercase() + "  ·  " + r.count
                    h.outer
                }
                is Row.File -> {
                    val h = (cv?.tag as? FileHolder) ?: FileHolder()
                    placeCard(i, h.gap, h.root, h.line)
                    h.icon.setImageDrawable(FileIcons.drawable(r.h.name, "", px(40)))
                    h.name.text = r.h.name
                    h.snip.text = r.h.snippet
                    h.snip.visibility = if (r.h.snippet.isBlank()) View.GONE else View.VISIBLE
                    h.mail.text = "Thư: " + (r.h.item.meta.split("\n").getOrNull(1).orEmpty().ifBlank { r.h.item.text.substringBefore(" — ") }.ifBlank { "(Không có tiêu đề)" }) + "  ·  " + r.h.item.title.take(40) + "  ·  " + Fmt.time(r.h.item.time)
                    h.outer
                }
                is Row.More -> {
                    val h = (cv?.tag as? MoreHolder) ?: MoreHolder()
                    placeCard(i, h.gap, h.card, null)
                    h.text.text = if (r.expanded) "Thu gọn" else "Xem thêm ${r.hidden} mục"
                    h.outer
                }
                is Row.Conv -> {
                    val c = r.c
                    val h = (cv?.tag as? Holder) ?: Holder(r.grouped)
                    placeCard(i, h.gap, h.root, h.sep, wide && selConv == c.conv)
                    val p = c.latest
                    markUnread(h.dot, c.unread > 0, wide && selConv == c.conv)
                    h.icon.setImageDrawable(Icons.get(this@MainActivity, c.pkg))
                    // avatar tròn 40dp cho mọi ứng dụng: avatar thật nếu thông báo có kèm; không thì hình người chung (ứng dụng nhắn tin)
                    // hoặc biểu tượng ứng dụng (ứng dụng khác). Dòng riêng thay biểu tượng ứng dụng, dòng gom nhóm thêm cạnh chấm chưa đọc.
                    val showAva = prefs.getBoolean("avatar", true)
                    if (showAva) {
                        val av = Avatars.forConv(this@MainActivity, c.pkg, c.title, c.conv)
                        when {
                            av != null -> { h.ava.setPadding(0, 0, 0, 0); h.ava.background = null; h.ava.setImageBitmap(av) }
                            c.pkg == Mail.PKG -> {
                                h.ava.setPadding(0, 0, 0, 0); h.ava.background = null
                                val addr = MailAvatar.addrOf(c.items.firstOrNull { !it.out } ?: c.latest)
                                val mb = MailAvatar.cached(this@MainActivity, addr)
                                if (mb != null) h.ava.setImageBitmap(mb)
                                else {
                                    h.ava.setImageDrawable(InitialDrawable(InitialDrawable.initials(c.title), c.title, ui.dark))
                                    MailAvatar.ensure(this@MainActivity, addr) { if (!isFinishing) adapter.notifyDataSetChanged() }
                                }
                            }
                            Avatars.isPeople(c.pkg) -> { h.ava.setPadding(0, 0, 0, 0); h.ava.background = null; h.ava.setImageDrawable(PersonDrawable(ui.dark)) }
                            else -> {
                                h.ava.setPadding(px(7), px(7), px(7), px(7))
                                h.ava.background = ui.circle(if (ui.dark) Color.rgb(0x3A, 0x3F, 0x47) else Color.rgb(0xE6, 0xE9, 0xEE))
                                h.ava.setImageDrawable(Icons.get(this@MainActivity, c.pkg))
                            }
                        }
                    } else h.ava.setImageDrawable(null)
                    h.ava.visibility = if (showAva) View.VISIBLE else View.GONE
                    // tắt avatar thì dòng gom nhóm không còn gì để gắn chấm (vẫn có chữ đậm + giờ xanh)
                    h.avaBox.visibility = if (showAva || !r.grouped) View.VISIBLE else View.GONE
                    if (!r.grouped) h.icon.visibility = if (showAva) View.GONE else View.VISIBLE
                    run {
                        val lp = h.sep.layoutParams as LinearLayout.LayoutParams
                        val want = px(if (!r.grouped || showAva) 62 else 12)
                        if (lp.leftMargin != want) { lp.leftMargin = want; h.sep.layoutParams = lp }
                    }
                    if (c.pkg == Mail.PKG) {
                        // thư: biểu tượng thư nhỏ + tên tài khoản (lưu kèm từng thư; thư cũ chưa có thì lấy tài khoản hiện tại)
                        val acc = p.meta.split("\n").getOrNull(3).orEmpty().ifBlank { Mail.user(this@MainActivity) }
                        val accName = if (acc.contains("@")) MailName.cached(this@MainActivity, acc) else null
                        if (accName == null && acc.contains("@")) MailName.ensure(this@MainActivity, acc) { if (!isFinishing) adapter.notifyDataSetChanged() }
                        h.name.text = (if (c.pinned) "📌 " else "") + (if (accName != null) "$accName  ·  $acc" else acc.ifBlank { c.app })
                        val d = this@MainActivity.getDrawable(R.drawable.ic_app_mail)!!.mutate()
                        d.setBounds(0, 0, px(15), px(15))
                        h.name.setCompoundDrawables(d, null, null, null)
                        h.name.compoundDrawablePadding = px(6)
                    } else {
                        h.name.setCompoundDrawables(null, null, null, null)
                        h.name.text = if (c.pinned) "📌 ${c.app}" else c.app
                    }
                    h.time.text = Fmt.time(p.time)
                    h.time.setTextColor(if (c.unread > 0) ui.blue else ui.gray)
                    h.time.setTypeface(null, if (c.unread > 0) Typeface.BOLD else Typeface.NORMAL)
                    // biểu tượng trả lời 3D đứng trước giờ nếu trả lời trực tiếp được
                    h.time.setCompoundDrawablesWithIntrinsicBounds(if (ReplyHub.canReply(c.replyKey, c.conv)) R.drawable.ic_reply_3d else 0, 0, 0, 0)
                    h.time.compoundDrawablePadding = px(5)
                    var ttl = c.title.ifBlank { c.app }
                    if (c.pkg == Mail.PKG) {
                        val sa = MailAvatar.addrOf(c.items.firstOrNull { !it.out } ?: c.latest)
                        if (sa.isNotEmpty()) {
                            val sn = MailName.cached(this@MainActivity, sa)
                            if (sn != null) { if (ttl.isBlank() || ttl.contains("@") || ttl.equals(sa, true)) ttl = sn }
                            else if (ttl.contains("@")) MailName.ensure(this@MainActivity, sa) { if (!isFinishing) adapter.notifyDataSetChanged() }
                        }
                    }
                    h.title.text = if (r.grouped && c.pinned) "📌 $ttl" else ttl
                    h.title.setTypeface(null, if (c.unread > 0) Typeface.BOLD else Typeface.NORMAL)
                    // cuộc gọi nhỡ: tên người gọi cũng bôi đỏ
                    h.title.setTextColor(if (p.call && !p.out && (Calls.missed(p.text) || Calls.missed(p.title))) ui.red else ui.tx)
                    h.cnt.text = c.unread.toString()
                    h.cnt.visibility = if (c.unread > 1) View.VISIBLE else View.GONE
                    val prev = p.text.ifBlank { p.full.lineSequence().firstOrNull().orEmpty() }
                    h.body.text = (if (p.out) "Bạn: " else "") + (if (p.call) "📞 " else "") + prev
                    h.body.setTextColor(if (p.call && (Calls.missed(p.text) || Calls.missed(p.title))) ui.red else ui.gray)
                    h.body.visibility = if (prev.isBlank()) View.GONE else View.VISIBLE
                    bindMail(h, c)
                    val pic = c.items.firstOrNull { it.img.isNotEmpty() }
                    val pb = if (pic != null) Images.load(this@MainActivity, pic.img, 160) else null
                    if (pb != null) { h.thumb.setImageBitmap(pb); h.thumb.visibility = View.VISIBLE } else { h.thumb.setImageDrawable(null); h.thumb.visibility = View.GONE }
                    h.outer
                }
            }
        }
    }
}
