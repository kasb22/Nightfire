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
    val bytes: Long = 0
)

/** 录制服务与 Compose UI 共享的实时状态 */
object RecorderRegistry {
    private val _active = MutableStateFlow<Map<String, ActiveRecording>>(emptyMap())
    val active: StateFlow<Map<String, ActiveRecording>> = _active

    fun put(rec: ActiveRecording) = _active.update { it + (rec.url to rec) }

    fun addBytes(url: String, delta: Long) = _active.update { map ->
        val cur = map[url] ?: return@update map
        map + (url to cur.copy(bytes = cur.bytes + delta))
    }

    fun remove(url: String) = _active.update { it - url }

    fun clear() = _active.update { emptyMap() }
}
