package com.vikey.hub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.Toast

/** Thao tác dùng chung cho tệp đính kèm: mở bằng ứng dụng khác, gửi / chia sẻ (Zalo, Messenger, bảng chọn của Android). */
object AttachActions {
    const val ZALO = "com.zing.zalo"
    const val MESSENGER = "com.facebook.orca"

    fun mime(f: Mail.MailFile): String {
        if (f.type.isNotBlank() && f.type != "application/octet-stream") return f.type
        val ext = f.name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    fun open(ctx: Context, f: Mail.MailFile) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(MailFiles.uri(ctx, f.file), mime(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) { Toast.makeText(ctx, "Không có ứng dụng nào mở được tệp này.", Toast.LENGTH_LONG).show() }
    }

    /** Gửi thẳng tệp sang ứng dụng khác; pkg = null hoặc ứng dụng chưa cài thì hiện bảng chọn của Android. */
    fun share(ctx: Context, f: Mail.MailFile, pkg: String?) {
        val send = Intent(Intent.ACTION_SEND).setType(mime(f)).putExtra(Intent.EXTRA_STREAM, MailFiles.uri(ctx, f.file))
            .putExtra(Intent.EXTRA_SUBJECT, f.name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (pkg != null) {
            try { ctx.startActivity(Intent(send).setPackage(pkg)); return } catch (e: Exception) {
                Toast.makeText(ctx, "Không mở được ứng dụng này (chưa cài?). Hãy chọn ứng dụng khác.", Toast.LENGTH_SHORT).show()
            }
        }
        try { ctx.startActivity(Intent.createChooser(send, "Gửi tệp qua").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
        catch (e: Exception) { Toast.makeText(ctx, "Không có ứng dụng nào nhận được tệp này", Toast.LENGTH_SHORT).show() }
    }

    fun shareMenu(act: Activity, ui: Ui, anchor: View, f: Mail.MailFile) {
        Folders.popup(act, ui, anchor, listOf(
            Folders.Choice("Gửi qua Zalo", R.drawable.ic_btn_send) { share(act, f, ZALO) },
            Folders.Choice("Gửi qua Messenger", R.drawable.ic_btn_send) { share(act, f, MESSENGER) },
            Folders.Choice("Ứng dụng khác…", R.drawable.ic_menu_share) { share(act, f, null) }))
    }
}
