package com.pulse.video.data

import android.content.Context
import android.net.Uri

/** 轻量配置存储：保存录制目录授权 URI、格式、分片与各类开关 */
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

    fun recordFmt(context: Context): String = sp(context).getString(KEY_FMT, "ts") ?: "ts"
    fun setRecordFmt(context: Context, v: String) = sp(context).edit().putString(KEY_FMT, v).apply()

    fun recordSliceMin(context: Context): Int = sp(context).getInt(KEY_SLICE, 0)
    fun setRecordSliceMin(context: Context, v: Int) = sp(context).edit().putInt(KEY_SLICE, v).apply()

    fun bgRecord(context: Context): Boolean = sp(context).getBoolean(KEY_BG_RECORD, true)
    fun setBgRecord(context: Context, v: Boolean) = sp(context).edit().putBoolean(KEY_BG_RECORD, v).apply()

    fun autoPaste(context: Context): Boolean = sp(context).getBoolean(KEY_AUTO_PASTE, true)
    fun setAutoPaste(context: Context, v: Boolean) = sp(context).edit().putBoolean(KEY_AUTO_PASTE, v).apply()

    fun autoScan(context: Context): Boolean = sp(context).getBoolean(KEY_AUTO_SCAN, true)
    fun setAutoScan(context: Context, v: Boolean) = sp(context).edit().putBoolean(KEY_AUTO_SCAN, v).apply()

    fun theme(context: Context): String = sp(context).getString(KEY_THEME, "deep") ?: "deep"
    fun setTheme(context: Context, v: String) = sp(context).edit().putString(KEY_THEME, v).apply()
}
