package com.example.camscanner.rtsp

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import com.example.camscanner.security.NetworkSafetyValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class RtspPlaybackState {
    data object Idle : RtspPlaybackState()
    data object Connecting : RtspPlaybackState()
    data object Playing : RtspPlaybackState()
    data object Paused : RtspPlaybackState()
    data class Error(val message: String) : RtspPlaybackState()
}

/**
 * Wraps AndroidX Media3 ExoPlayer with RTSP support.
 * Validates stream URLs, keeps credentials in memory only, and never logs passwords.
 */
@OptIn(UnstableApi::class)
class RtspPlayerController(private val context: Context) {

    private var _player: ExoPlayer? = null
    val player: ExoPlayer
        get() = _player ?: ExoPlayer.Builder(context).build().also { exo ->
            exo.addListener(playerListener)
            _player = exo
        }

    private val _state = MutableStateFlow<RtspPlaybackState>(RtspPlaybackState.Idle)
    val state: StateFlow<RtspPlaybackState> = _state.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> _state.value = RtspPlaybackState.Connecting
                Player.STATE_READY -> {
                    _state.value = if (_player?.isPlaying == true) RtspPlaybackState.Playing else RtspPlaybackState.Paused
                }
                Player.STATE_ENDED -> _state.value = RtspPlaybackState.Idle
                Player.STATE_IDLE -> if (_state.value !is RtspPlaybackState.Error) _state.value = RtspPlaybackState.Idle
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (_player?.playbackState == Player.STATE_READY) {
                _state.value = if (isPlaying) RtspPlaybackState.Playing else RtspPlaybackState.Paused
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val safeMsg = NetworkSafetyValidator.redactSecrets(
                error.localizedMessage ?: "RTSP stream failed (code ${error.errorCodeName})."
            )
            _state.value = RtspPlaybackState.Error(
                "$safeMsg\nCheck camera credentials, H.264/H.265 codec support, RTSP port 554, and LAN reachability."
            )
        }
    }

    fun play(
        baseRtspUrl: String,
        username: String,
        password: String,
        expectedHost: String? = null
    ) {
        val fullUri = NetworkSafetyValidator.buildAuthenticatedRtspUri(
            baseUrl = baseRtspUrl,
            username = username,
            password = password,
            expectedHost = expectedHost
        )
        if (fullUri == null) {
            _state.value = RtspPlaybackState.Error(
                "Invalid RTSP URL or host mismatch. Use rtsp://<device-ip>:554/<path> matching the selected camera."
            )
            return
        }
        _state.value = RtspPlaybackState.Connecting
        runCatching {
            val source = RtspMediaSource.Factory()
                .setForceUseRtpTcp(true)
                .createMediaSource(MediaItem.fromUri(fullUri))
            player.setMediaSource(source)
            player.prepare()
            player.playWhenReady = true
        }.onFailure { err ->
            val safe = NetworkSafetyValidator.redactSecrets(err.message ?: "Unable to open RTSP stream.")
            _state.value = RtspPlaybackState.Error(safe)
        }
    }

    fun pause() {
        _player?.playWhenReady = false
        _state.value = RtspPlaybackState.Paused
    }

    fun resume() {
        _player?.playWhenReady = true
    }

    fun stop() {
        _player?.stop()
        _player?.clearMediaItems()
        _state.value = RtspPlaybackState.Idle
    }

    fun release() {
        _player?.removeListener(playerListener)
        _player?.release()
        _player = null
        _state.value = RtspPlaybackState.Idle
    }
}
