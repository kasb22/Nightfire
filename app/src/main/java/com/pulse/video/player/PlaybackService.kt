package com.pulse.video.player

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.rtmp.RtmpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.common.util.UnstableApi
import com.pulse.video.MainActivity
import com.pulse.video.data.Prefs

/** 后台播放服务：HLS / RTSP / RTMP / 本地文件统一由 Media3 驱动 */
@UnstableApi
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        // 显式注册 RtmpDataSource，HLS/RTSP 由 DefaultMediaSourceFactory 自动识别
        val dataSourceFactory = DefaultDataSource.Factory(this, RtmpDataSource.Factory())
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        val loadControl = if (Prefs.lowLatency(this)) {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(1500, 8000, 300, 600)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
        } else DefaultLoadControl()
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = true
            }
        val activityIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(activityIntent)
            .setId("pulse_playback_session")
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.player?.release()
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        fun sessionToken(context: Context) =
            androidx.media3.session.SessionToken(context, ComponentName(context, PlaybackService::class.java))
    }
}
