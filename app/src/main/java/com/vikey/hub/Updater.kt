package com.vikey.hub

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cập nhật OTA từ GitHub Releases của kho loveuhp/VietHub.
 * Workflow build.yml tạo release có tag dạng v<VERSION>-build<N> kèm file VietHub-v<VERSION>-build<N>.apk;
 * app so số build trong tag với versionCode đang cài. APK mới ký cùng khoá nên Android cho cài đè.
 */
object Updater {
    const val REPO = "loveuhp/VietHub"
    private const val UA = "VietHub-OTA"
    private val tagRe = Regex("v?(\\d+\\.\\d+)-build(\\d+)")

    class Info(
        val tag: String, val version: String, val build: Long,
        val notes: String, val apkUrl: String, val size: Long
    )

    @Suppress("DEPRECATION")
    fun currentBuild(ctx: Context): Long {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", UA)
        return c
    }

    /** Hỏi GitHub bản phát hành mới nhất. Chạy ở luồng nền. Ném IOException nếu lỗi mạng / dữ liệu. */
    fun latest(): Info {
        val c = open("https://api.github.com/repos/$REPO/releases/latest")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            when (val code = c.responseCode) {
                200 -> {}
                404 -> throw IOException("Chưa có bản phát hành nào trên GitHub (hoặc kho đang để riêng tư)")
                403, 429 -> throw IOException("GitHub tạm giới hạn truy cập, hãy thử lại sau ít phút")
                else -> throw IOException("GitHub trả về mã $code")
            }
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val assets = o.optJSONArray("assets") ?: throw IOException("Bản phát hành không có file đính kèm")
            var apkUrl = ""; var apkName = ""; var size = 0L
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                    apkUrl = a.getString("browser_download_url"); apkName = a.getString("name"); size = a.optLong("size")
                    break
                }
            }
            if (apkUrl.isEmpty()) throw IOException("Bản phát hành không có file APK")
            val tag = o.optString("tag_name")
            val m = tagRe.find(tag) ?: tagRe.find(apkName) ?: throw IOException("Không đọc được số phiên bản từ \"$tag\"")
            return Info(tag, m.groupValues[1], m.groupValues[2].toLong(), o.optString("body").trim(), apkUrl, size)
        } finally {
            c.disconnect()
        }
    }

    /** Tải APK về bộ nhớ đệm và kiểm tra đúng là gói VietHub. Chạy ở luồng nền; onProgress gọi với 0..100. */
    fun download(ctx: Context, info: Info, onProgress: (Int) -> Unit): File {
        val dir = File(ctx.cacheDir, "update").also { it.mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "VietHub-${info.version}-build${info.build}.apk")
        val c = open(info.apkUrl)
        try {
            if (c.responseCode != 200) throw IOException("Tải file lỗi (mã ${c.responseCode})")
            val total = if (c.contentLengthLong > 0) c.contentLengthLong else info.size
            c.inputStream.use { ins ->
                f.outputStream().use { out ->
                    val buf = ByteArray(32 * 1024)
                    var done = 0L
                    var last = -1
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); done += n
                        if (total > 0) {
                            val p = (done * 100 / total).toInt().coerceIn(0, 100)
                            if (p != last) { last = p; onProgress(p) }
                        }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        val pi = ctx.packageManager.getPackageArchiveInfo(f.path, 0)
        if (pi == null || pi.packageName != ctx.packageName) {
            f.delete(); throw IOException("File tải về không phải bản cài đặt VietHub hợp lệ")
        }
        return f
    }

    /** Đưa APK cho trình cài đặt của hệ thống; Android sẽ hiện hộp thoại xác nhận cài đè. */
    fun install(ctx: Context, f: File): Int {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        // Android 12+: cập nhật chính app do app này cài thì không cần hộp thoại xác nhận, % cài đặt chỉ chạy trên nút
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            f.inputStream().use { ins ->
                s.openWrite("viethub.apk", 0, f.length()).use { out ->
                    ins.copyTo(out)
                    s.fsync(out)
                }
            }
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            if (Build.VERSION.SDK_INT >= 31) flags = flags or PendingIntent.FLAG_MUTABLE
            val cb = Intent(ctx, InstallReceiver::class.java).setPackage(ctx.packageName)
            s.commit(PendingIntent.getBroadcast(ctx, id, cb, flags).intentSender)
        }
        return id
    }

    /** Nhớ bản mới nhất đã thấy để nút "Cập nhật" ở màn chính hiện / ẩn đúng. */
    fun remember(ctx: Context, i: Info) {
        ctx.getSharedPreferences("hub", Context.MODE_PRIVATE).edit()
            .putLong("updBuild", i.build).putString("updVersion", i.version).apply()
    }

    /** Phiên bản mới đã biết (chưa cài) hoặc null. */
    fun pending(ctx: Context): String? {
        val p = ctx.getSharedPreferences("hub", Context.MODE_PRIVATE)
        return if (p.getLong("updBuild", 0L) > currentBuild(ctx)) p.getString("updVersion", "") else null
    }

    /** Tự kiểm tra nền khi mở app (tối đa 6 giờ một lần, tắt được trong Cài đặt). */
    fun autoCheck(ctx: Context, onNew: (Info) -> Unit) {
        val p = ctx.getSharedPreferences("hub", Context.MODE_PRIVATE)
        if (!p.getBoolean("autoUpdate", true)) return
        val now = System.currentTimeMillis()
        if (now - p.getLong("updChecked", 0L) < 6 * 3_600_000L) return
        val app = ctx.applicationContext
        Thread {
            try {
                val i = latest()
                p.edit().putLong("updChecked", now).apply()
                remember(app, i)
                if (i.build > currentBuild(app)) onNew(i)
            } catch (e: Exception) { }
        }.start()
    }
}
