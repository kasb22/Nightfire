package com.pulse.video.data

import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object VideoScanner {
    val SUPPORTED_EXT = listOf("mp4", "mkv", "mov", "avi", "flv", "ts", "webm", "m4v", "3gp", "wmv")

    private val PROJECTION = arrayOf(
        MediaStore.Video.Media._ID,
        MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.SIZE,
        MediaStore.Video.Media.DURATION,
        MediaStore.Video.Media.MIME_TYPE,
        MediaStore.Video.Media.RELATIVE_PATH
    )

    private val SELECTION: String =
        SUPPORTED_EXT.joinToString(" OR ") { "LOWER(${MediaStore.Video.Media.DISPLAY_NAME}) LIKE '%.${it}'" }

    suspend fun scan(context: Context): List<LocalVideo> = withContext(Dispatchers.IO) {
        val result = mutableListOf<LocalVideo>()
        val resolver: ContentResolver = context.contentResolver
        val cursor = resolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            PROJECTION,
            SELECTION,
            null,
            "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
        ) ?: return@withContext result
        cursor.use { c ->
            val idIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val sizeIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val durIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val mimeIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
            val relIdx = c.getColumnIndexOrThrow(MediaStore.Video.Media.RELATIVE_PATH)
            while (c.moveToNext()) {
                val id = c.getLong(idIdx)
                val uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString())
                result.add(
                    LocalVideo(
                        id = id,
                        name = c.getString(nameIdx) ?: "video_$id",
                        sizeBytes = c.getLong(sizeIdx),
                        durationMs = c.getLong(durIdx),
                        mime = c.getString(mimeIdx) ?: "video/*",
                        relativePath = c.getString(relIdx) ?: "",
                        uri = uri
                    )
                )
            }
        }
        result
    }

    /** 监听媒体库增删，文件变化后自动重扫 */
    fun registerObserver(context: Context, onChange: () -> Unit): ContentObserver {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                super.onChange(selfChange)
                onChange()
            }
        }
        context.contentResolver.registerContentObserver(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer
        )
        return observer
    }
}
