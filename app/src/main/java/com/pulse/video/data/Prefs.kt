package com.pulse.video.data

import android.content.Context
import android.net.Uri

/** 轻量配置存储：保存录制目录授权 URI、格式、分片与各类开关、单流跟录与录制列表 */
object Prefs {
    private const val NAME = "pulse_prefs"
    private const val KEY_DIR_URI = "record_dir_uri"
    private const val KEY_DIR_DISPLAY = "record_dir_display"
    private const val KEY_FMT = "record_fmt"
    private const val KEY_SLICE = "record_slice"
    private const val KEY_BG_RECORD = "bg_record"
    private const val KEY_AUTO_PASTE = "auto_paste"
    private const val KEY_AUTO_SCAN = "auto_scan"
    private const val KEY_THEME = "theme"
    private const val KEY_AUTO_FOLLOW = "auto_follow"
    private const val KEY_SHOW_REC_BANNER = "show_rec_banner"
    private const val KEY_FOLLOW_AUTO = "follow_auto_urls"
    private const val KEY_FOLLOW_ONLY = "follow_only_urls"
    private const val KEY_REC_LIST = "rec_list_urls"
    private const val KEY_LOW_LATENCY = "low_latency"
    private const val KEY_RECONNECT = "reconnect"
    private const val KEY_HARDWARE = "hardware_decode"

    /** 单流跟录覆盖：-1 = 跟随全局，1 = 自动跟录新场，0 = 仅本场 */
    const val FOLLOW_DEFAULT = -1
    const val FOLLOW_AUTO = 1
    const val FOLLOW_ONLY = 0

    private fun sp(context: Context) = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun recordDirUri(context: Context): Uri? =
        sp(context).getString(KEY_DIR_URI, null)?.let { runCatching { Uri.parse(it) }.getOrNull() }

    fun setRecordDir(context: Context, uri: Uri?, display: String) {
        sp(context).edit()
            .putString(KEY_DIR_URI, uri?.toString())
            .putString(KEY_DIR_DISPLAY, display)
            .apply()
    }

    fun recordDirDisplay(context: Context): String =
        sp(context).getString(KEY_DIR_DISPLAY, null) ?: "Movies/PulseRecord/（未授权目录）"

    fun recordFmt(context: Context): String = sp(context).getString(KEY_FMT, "mp4") ?: "mp4"
    fun setRecordFmt(context: Context, v: String) = sp(context).edit().putString(KEY_FMT, v).apply()

    fun recordSliceMin(context: Context): Int = sp(context).getInt(KEY_SLICE, 0)
    fun setRecordSliceMin(context: Context, v: Int) = sp(context).edit().putInt(KEY_SLICE, v).apply()

    fun bgRecord(context: Context): Boolean = sp(context).getBoolean(KEY_BG_RECORD, true)
    fun setBgRecord(context: Context, v: Boolean) = sp(context).edit().putBoolean(KEY_BG_RECORD, v).apply()

    fun autoPaste(context: Context): Boolean = sp(context).getBoolean(KEY_AUTO_PASTE, true)
    fun setAutoPaste(context: Context, v: Boolean) = sp(context).edit().putBoolean(KEY_AUTO_PASTE, v).apply()

    fun autoScan(context: Context): Boolean = sp(context).getBoolean(KEY_AUTO_SCAN, true)
    fun setAutoScan(context: Context, v: Boolean) = sp(context).edit().putBoolean(KEY_AUTO_SCAN, v).apply()

    fun lowLatency(context: Context): Boolean = sp(context).getBoolean(KEY_LOW_LATENCY, true)
    fun setLowLatency(context: Context, v: Boolean) = sp(context).edit().putBoolean(KEY_LOW_LATENCY, v).apply()

    fun reconnect(context: Context): Boolean = sp(context).getBoolean(KEY_RECONNECT, true)
    fun setReconnect(context: Context, v: Boolean) = sp(context).edit().putBoolean(KEY_RECONNECT, v).apply()

    fun hardwareDecode(context: Context): Boolean = sp(context).getBoolean(KEY_HARDWARE, true)
    fun setHardwareDecode(context: Context, v: Boolean) = sp(context).edit().putBoolean(KEY_HARDWARE, v).apply()

    fun theme(context: Context): String = sp(context).getString(KEY_THEME, "deep") ?: "deep"
    fun setTheme(context: Context, v: String) = sp(context).edit().putString(KEY_THEME, v).apply()

    /** 全局默认：下线后自动跟录新一场；仅对「跟录＝默认」的流生效 */
    fun autoFollow(context: Context): Boolean = sp(context).getBoolean(KEY_AUTO_FOLLOW, true)
    fun setAutoFollow(context: Context, v: Boolean) = sp(context).edit().putBoolean(KEY_AUTO_FOLLOW, v).apply()

    /** 可选右下角录制小胶囊；默认关闭，录制状态在底部「录制」角标显示 */
    fun showRecBanner(context: Context): Boolean = sp(context).getBoolean(KEY_SHOW_REC_BANNER, false)
    fun setShowRecBanner(context: Context, v: Boolean) = sp(context).edit().putBoolean(KEY_SHOW_REC_BANNER, v).apply()

    private fun autoUrls(context: Context): Set<String> =
        sp(context).getStringSet(KEY_FOLLOW_AUTO, emptySet()) ?: emptySet()

    private fun onlyUrls(context: Context): Set<String> =
        sp(context).getStringSet(KEY_FOLLOW_ONLY, emptySet()) ?: emptySet()

    fun followState(context: Context, url: String): Int = when {
        url in autoUrls(context) -> FOLLOW_AUTO
        url in onlyUrls(context) -> FOLLOW_ONLY
        else -> FOLLOW_DEFAULT
    }

    /** 当前流实际生效的跟录策略：单流覆盖优先，否则取全局默认 */
    fun effFollow(context: Context, url: String): Boolean = when (followState(context, url)) {
        FOLLOW_AUTO -> true
        FOLLOW_ONLY -> false
        else -> autoFollow(context)
    }

    /** 点击「跟录」按钮循环切换：默认 → 自动 → 仅本场 → 默认 */
    fun cycleFollow(context: Context, url: String): Int {
        val next = when (followState(context, url)) {
            FOLLOW_DEFAULT -> FOLLOW_AUTO
            FOLLOW_AUTO -> FOLLOW_ONLY
            else -> FOLLOW_DEFAULT
        }
        setFollowState(context, url, next)
        return next
    }

    fun setFollowState(context: Context, url: String, state: Int) {
        val auto = autoUrls(context).toMutableSet().apply { remove(url) }
        val only = onlyUrls(context).toMutableSet().apply { remove(url) }
        when (state) {
            FOLLOW_AUTO -> auto.add(url)
            FOLLOW_ONLY -> only.add(url)
        }
        sp(context).edit()
            .putStringSet(KEY_FOLLOW_AUTO, auto)
            .putStringSet(KEY_FOLLOW_ONLY, only)
            .apply()
    }

    fun clearFollowOverrides(context: Context, urls: Collection<String>) {
        if (urls.isEmpty()) return
        sp(context).edit()
            .putStringSet(KEY_FOLLOW_AUTO, autoUrls(context) - urls.toSet())
            .putStringSet(KEY_FOLLOW_ONLY, onlyUrls(context) - urls.toSet())
            .apply()
    }

    /** 手动加入录制列表的直播流地址（仅这些流显示在录制列表） */
    fun recList(context: Context): Set<String> =
        sp(context).getStringSet(KEY_REC_LIST, emptySet()) ?: emptySet()

    fun setRecList(context: Context, urls: Set<String>) =
        sp(context).edit().putStringSet(KEY_REC_LIST, urls).apply()

    fun addRecList(context: Context, url: String) {
        if (url in recList(context)) return
        setRecList(context, recList(context) + url)
    }

    fun removeRecList(context: Context, url: String) =
        setRecList(context, recList(context) - url)
}
