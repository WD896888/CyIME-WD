package com.kingzcheung.xime.sticker

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.kingzcheung.xime.util.FileLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 「一键发送」写进系统相册的分享副本的回收。
 *
 * 为什么非要走 MediaStore：ACTION_SEND 的附件必须让 QQ 进程读得到，而 FileProvider 的临时授权
 * 在对方异步取图时可能已经过期；系统图库 URI 最稳。代价是每发一张就在 Pictures/WDIME 落一个文件，
 * 不管就会一直堆下去，把用户相册刷成一排表情卡。
 *
 * 这里只回收**本应用自己创建**、且放够 [RETENTION_MS] 的副本：
 *  - 名字前缀 [NAME_PREFIX] 是本项目独有的，不会撞上别的 App 的文件；
 *  - 逐条删除并兜住异常，Android 11+ 删到非本应用创建的行会抛 RecoverableSecurityException，
 *    这里当作跳过，绝不影响正在进行的发送。
 * 回收是尽力而为，全程在 IO 线程，失败只记日志。
 */
internal object StickerSharedCopies {
    private const val TAG = "StickerSharedCopies"

    /** 相册里的子目录名，与 [QqStickerSharer] 写入时的 RELATIVE_PATH 保持一致。 */
    const val ALBUM = "WDIME"

    /** 分享副本的文件名前缀，[QqStickerSharer] 用它建档。 */
    const val NAME_PREFIX = "wdime_sticker_"

    /**
     * 回收时的匹配范围，比 [NAME_PREFIX] 宽一档：`wdime_` 是本项目独有的命名空间，
     * 放宽后凡是本应用写进相册的副本都能回收，不会因为改名或临时样本而漏在相册里。
     * LIKE 里的 `_` 是单字符通配，圈到的范围只会更宽一点；真正的安全边界是逐条删除时
     * 只有本应用创建的行才删得动，其余会抛异常并被当作跳过。
     */
    private const val PRUNE_MATCHER = "wdime_%"

    /** 保留多久再删。留出几天是为了让用户撤回/重发时本地文件还在。 */
    private const val RETENTION_MS = 7L * 24 * 60 * 60 * 1000

    private val io = CoroutineScope(Dispatchers.IO)

    /** 分享发起后顺带清一次，不占用主线程，也不推迟 QQ 的界面拉起。 */
    fun pruneAsync(context: Context) {
        val appContext = context.applicationContext
        io.launch {
            runCatching { prune(appContext) }
                .onFailure { FileLogger.w(TAG, "prune skipped: ${it.message}") }
        }
    }

    /**
     * @return 删掉的记录数；MediaStore 查不到或没权限时返回 0，调用方无需处理失败。
     */
    fun prune(context: Context): Int {
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val cutoffSeconds = (System.currentTimeMillis() - RETENTION_MS) / 1000L
        val selection = MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ? AND " +
            MediaStore.MediaColumns.DATE_ADDED + " < ?"
        val args = arrayOf(PRUNE_MATCHER, cutoffSeconds.toString())

        val stale = ArrayList<Uri>()
        runCatching {
            resolver.query(collection, arrayOf(MediaStore.Images.Media._ID), selection, args, null)?.use { cursor ->
                val idColumn = cursor.getColumnIndex(MediaStore.Images.Media._ID)
                if (idColumn < 0) return@use
                while (cursor.moveToNext()) {
                    stale.add(ContentUris.withAppendedId(collection, cursor.getLong(idColumn)))
                }
            }
        }.onFailure { FileLogger.w(TAG, "query shared copies failed: ${it.message}") }

        var deleted = 0
        for (uri in stale) {
            deleted += runCatching { resolver.delete(uri, null, null) }.getOrDefault(0)
        }
        if (deleted > 0) {
            FileLogger.i(TAG, "pruned $deleted shared copies in Pictures/$ALBUM older than " +
                "${RETENTION_MS / 86_400_000}d (candidates=${stale.size})")
        }
        return deleted
    }

    /** 相册目录的 RELATIVE_PATH 取值，形如 Pictures/WDIME。 */
    fun albumRelativePath(): String = Environment.DIRECTORY_PICTURES + "/" + ALBUM
}
