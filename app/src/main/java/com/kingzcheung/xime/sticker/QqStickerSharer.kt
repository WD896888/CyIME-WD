package com.kingzcheung.xime.sticker

import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.MediaStore
import com.kingzcheung.xime.util.FileLogger
import java.io.File
import java.io.FileInputStream

/**
 * QQ 图片表情一键发送：ACTION_SEND 分享给 QQ 的 JumpActivity，再由无障碍自动点「当前聊天」，
 * 最终发送键交给人工。真机验证 QQ 9.3.90 的 JumpActivity 接受 ACTION_SEND + image MIME。
 *
 * 2026-12-10 存储修正：内置表情包是 WebP，旧实现把 WebP 字节原样拷进相册却声明成
 * `.png` / `image/png`，用户 `Pictures/WDIME` 里于是攒下一排「扩展名是 png、其实打不开」的假图片。
 * 现在按**真实内容**建档：能解码的重编码成真 PNG（后缀、MIME、字节三者一致，QQ 收到的仍是已验证
 * 可用的 `image/png`，分享入口的行为没有变化），QQ 直接支持的 png/jpg/jpeg/gif 原样透传，
 * 两者都办不到的情况不谎报、直接判定失败。分享副本的回收见 [StickerSharedCopies]。
 */
internal object QqStickerSharer {
    private const val TAG = "QqStickerSharer"
    private const val QQ = "com.tencent.mobileqq"
    /** 这些格式后缀与内容天然一致，且 QQ 直接认，不需要解码重编码。 */
    private val PASSTHROUGH = setOf("png", "jpg", "jpeg", "gif")

    fun share(context: Context, imagePath: String): Boolean {
        val source = File(imagePath)
        if (!source.exists()) return false

        // 先决定最终格式，才能把 DISPLAY_NAME 和 MIME_TYPE 写得跟字节内容一致。
        val asIs = source.extension.lowercase() in PASSTHROUGH
        val bitmap = if (asIs) null else BitmapFactory.decodeFile(source.absolutePath)
        val extension: String
        val mimeType: String
        if (bitmap != null) {
            extension = "png"
            mimeType = "image/png"
        } else if (asIs) {
            extension = source.extension.lowercase()
            mimeType = mimeOf(extension)
        } else {
            FileLogger.e(TAG, "cannot decode ${source.name}, refusing to mislabel it")
            return false
        }

        val resolver = context.contentResolver
        val name = StickerSharedCopies.NAME_PREFIX + System.currentTimeMillis() + "." + extension
        val values = ContentValues()
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name)
        values.put(MediaStore.Images.Media.MIME_TYPE, mimeType)
        values.put(MediaStore.Images.Media.RELATIVE_PATH, StickerSharedCopies.albumRelativePath())
        values.put(MediaStore.Images.Media.IS_PENDING, 1)

        val uri = runCatching { resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull()
        if (uri == null) {
            bitmap?.recycle()
            FileLogger.e(TAG, "MediaStore insert failed for ${source.name}")
            return false
        }

        val written = runCatching {
            val output = resolver.openOutputStream(uri) ?: return@runCatching false
            output.use {
                if (bitmap != null) {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                } else {
                    FileInputStream(source).use { input -> input.copyTo(it) } > 0
                }
            }
        }.getOrDefault(false)
        bitmap?.recycle()

        if (!written) {
            // 别在相册里留一条空的坏记录。
            runCatching { resolver.delete(uri, null, null) }
            FileLogger.e(TAG, "failed to write shared copy for ${source.name}")
            return false
        }
        val done = ContentValues()
        done.put(MediaStore.Images.Media.IS_PENDING, 0)
        runCatching { resolver.update(uri, done, null, null) }

        val intent = Intent(Intent.ACTION_SEND)
        intent.type = mimeType
        intent.putExtra(Intent.EXTRA_STREAM, uri)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        intent.setPackage(QQ)
        intent.component = ComponentName(QQ, QQ + ".activity.JumpActivity")
        context.startActivity(intent)
        StickerAutoSendService.onShareStarted()
        StickerSharedCopies.pruneAsync(context)
        FileLogger.i(TAG, "shared name=$name mime=$mimeType source=${source.name}")
        return true
    }

    private fun mimeOf(extension: String): String = when (extension) {
        "png" -> "image/png"
        "gif" -> "image/gif"
        else -> "image/jpeg"
    }
}
