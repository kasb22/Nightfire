package com.pulse.video.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import kotlinx.coroutines.delay

/** 剪贴板读取/写入与轮询：Android 10+ 仅在前台/获得焦点时允许读取剪贴板 */
object ClipboardMonitor {
    private var lastText: String? = null

    fun manager(context: Context): ClipboardManager =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    fun read(context: Context): String? = runCatching {
        manager(context).primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.text?.toString()
    }.getOrNull()

    fun write(context: Context, text: String) {
        manager(context).setPrimaryClip(ClipData.newPlainText("PulsePlayer", text))
    }

    /** 忽略本次复制产生的剪贴板内容，避免自触发 */
    fun writeSilently(context: Context, text: String) {
        lastText = text
        write(context, text)
    }

    suspend fun startLoop(
        context: Context,
        enabled: () -> Boolean,
        onSingle: (String) -> Unit,
        onBatch: (List<String>) -> Unit
    ) {
        while (true) {
            delay(2500)
            if (!enabled()) continue
            val text = read(context) ?: continue
            if (text == lastText) continue
            lastText = text
            val urls = StreamTools.parseUrls(text)
            when {
                urls.size > 1 -> onBatch(urls)
                urls.size == 1 -> onSingle(urls.first())
            }
        }
    }

    fun checkNow(context: Context, onSingle: (String) -> Unit, onBatch: (List<String>) -> Unit) {
        val text = read(context) ?: return
        if (text == lastText) return
        lastText = text
        val urls = StreamTools.parseUrls(text)
        when {
            urls.size > 1 -> onBatch(urls)
            urls.size == 1 -> onSingle(urls.first())
        }
    }
}
