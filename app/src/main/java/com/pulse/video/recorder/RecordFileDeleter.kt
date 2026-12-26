package com.pulse.video.recorder

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.pulse.video.data.Prefs
import com.pulse.video.data.db.RecordEntity

/** 按文件名删除已归档录制文件：优先 SAF 授权目录，其次 MediaStore Downloads */
object RecordFileDeleter {

    fun delete(context: Context, record: RecordEntity): Boolean {
        val name = record.fileName
        val treeUri = Prefs.recordDirUri(context)
        if (treeUri != null) {
            val root = DocumentFile.fromTreeUri(context, treeUri)
            val target = root?.listFiles()?.firstOrNull { it.name == name }
            if (target != null && target.exists()) return target.delete()
        }
        return runCatching {
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val projection = arrayOf(MediaStore.Downloads._ID)
            val cursor = context.contentResolver.query(
                collection, projection,
                "${MediaStore.Downloads.DISPLAY_NAME} = ?", arrayOf(name), null
            ) ?: return@runCatching false
            val uri = cursor.use { c ->
                if (c.moveToFirst()) {
                    ContentUris.withAppendedId(collection, c.getLong(0))
                } else null
            } ?: return@runCatching false
            context.contentResolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
    }
}
