package com.pulse.video.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.mutableStateOf
import java.io.File
import java.security.MessageDigest

/**
 * 直播流真实预览帧缓存：保存首帧画面到应用私有目录，供直播流 / 收藏夹卡片展示。
 * 在线判定与预览来源统一为「ExoPlayer 实际渲染出的画面」，不再使用渐变占位图冒充预览。
 */
object PreviewStore {

    /** 每次保存新预览后自增，驱动卡片重组刷新 */
    val version = mutableStateOf(0)

    private fun key(url: String): String = runCatching {
        val md5 = MessageDigest.getInstance("MD5").digest(url.toByteArray(Charsets.UTF_8))
        md5.joinToString("") { "%02x".format(it) }
    }.getOrDefault(url.hashCode().toUInt().toString(16))

    private fun dir(context: Context): File =
        File(context.filesDir, "stream_previews").apply { if (!exists()) mkdirs() }

    fun file(context: Context, url: String): File = File(dir(context), "${key(url)}.jpg")

    /** 保存预览帧（等比缩放到最大边 480，JPEG 75） */
    fun save(context: Context, url: String, bitmap: Bitmap) {
        runCatching {
            val maxSide = 480
            val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1))
            val out = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else bitmap
            val f = file(context, url)
            f.outputStream().use { os -> out.compress(Bitmap.CompressFormat.JPEG, 75, os) }
            if (out !== bitmap) out.recycle()
            version.value += 1
        }
    }

    fun load(context: Context, url: String): Bitmap? = runCatching {
        val f = file(context, url)
        if (!f.exists() || f.length() < 100L) null else BitmapFactory.decodeFile(f.absolutePath)
    }.getOrNull()

    fun delete(context: Context, url: String) {
        runCatching {
            val f = file(context, url)
            if (f.exists()) f.delete()
            version.value += 1
        }
    }
}
