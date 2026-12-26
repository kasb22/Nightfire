package com.pulse.video.recorder

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class ActiveRecording(
    val url: String,
    val room: String,
    val protocol: String,
    val fileName: String,
    val startedAt: Long,
    val bytes: Long = 0,
    val session: Int = 1,
    val paused: Boolean = false
)

/** 录制服务与 Compose UI 共享的实时状态 */
object RecorderRegistry {
    private val _active = MutableStateFlow<Map<String, ActiveRecording>>(emptyMap())
    val active: StateFlow<Map<String, ActiveRecording>> = _active

    /** 等待新一场开播的流（已下线且该流生效策略为自动跟录） */
    private val _waiting = MutableStateFlow<Set<String>>(emptySet())
    val waiting: StateFlow<Set<String>> = _waiting

    fun put(rec: ActiveRecording) = _active.update { it + (rec.url to rec) }

    fun addBytes(url: String, delta: Long) = _active.update { map ->
        val cur = map[url] ?: return@update map
        map + (url to cur.copy(bytes = cur.bytes + delta))
    }

    /** 按文件真实字节数设置（MP4 直写 FD 与 TS 流式写入均用绝对值，避免 0KB） */
    fun setBytes(url: String, bytes: Long) = _active.update { map ->
        val cur = map[url] ?: return@update map
        if (cur.bytes == bytes) map else map + (url to cur.copy(bytes = bytes))
    }

    fun setPaused(url: String, paused: Boolean) = _active.update { map ->
        val cur = map[url] ?: return@update map
        if (cur.paused == paused) map else map + (url to cur.copy(paused = paused))
    }

    fun remove(url: String) = _active.update { it - url }

    fun clear() = _active.update { emptyMap() }

    fun markWaiting(url: String) = _waiting.update { it + url }

    fun unmarkWaiting(url: String) = _waiting.update { it - url }

    fun clearWaiting() = _waiting.update { emptySet() }
}
