package hr.sting.hermes.voice

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import hr.sting.hermes.R
import hr.sting.hermes.util.AppLog

/**
 * The one decision point for spoken replies.
 *
 * Android Auto projects audio it recognises: a media app with an active
 * [MediaSession], or guidance audio. A plain [AudioAttributes.USAGE_MEDIA]
 * stream is not projected, so the reply stays on the phone. Every TTS player
 * therefore plays as navigation guidance and asks for transient focus that may
 * duck music; no player may hold that focus once its reply is done.
 */
class TtsAudio(private val context: Context) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var focusRequest: AudioFocusRequest? = null
    private var mediaSession: MediaSession? = null
    private var focused = false
    private var onMediaStop: (() -> Unit)? = null

    /** Shared by AudioTrack, MediaPlayer and the TTS engine. */
    val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /**
     * Requests transient, ducking audio focus and, only when the fallback is
     * switched on, opens a MediaSession around the utterance. Safe to call
     * again for every sentence of the same reply.
     */
    fun start(onFocusChange: (Int) -> Unit, onMediaStop: (() -> Unit)? = null) {
        this.onMediaStop = onMediaStop
        val car = describeCarState(context)
        VoiceDiagnostics.update { it.copy(carAudio = car) }
        if (!focused) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener { change -> onFocusChange(change) }
                .build()
            focusRequest = request
            val granted = audioManager.requestAudioFocus(request) ==
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            // A loss delivered while the request was in flight already cleared it.
            focused = granted && focusRequest === request
            AppLog.add(
                "tts audio: guidance, car=$car, focus=" + if (focused) "granted" else "denied",
            )
        }
        if (TtsMediaSessionFallback.ENABLED) {
            runCatching { activateMediaSession() }.onFailure {
                AppLog.add("tts audio: MediaSession fallback failed: ${it.message}")
            }
        }
    }

    /** Abandons focus and closes the fallback session; call on completion and on stop. */
    fun stop() {
        abandonFocus()
        closeMediaSession()
    }

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
        focused = false
    }

    private fun activateMediaSession() {
        if (mediaSession != null) return
        val session = MediaSession(context, "HermesTts")
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, context.getString(R.string.app_name))
                .build(),
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_STOP)
                .setState(
                    PlaybackState.STATE_PLAYING,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    1f,
                )
                .build(),
        )
        session.setCallback(
            object : MediaSession.Callback() {
                override fun onPause() {
                    onMediaStop?.invoke()
                }

                override fun onStop() {
                    onMediaStop?.invoke()
                }
            },
        )
        session.isActive = true
        mediaSession = session
        AppLog.add("tts audio: MediaSession fallback active")
    }

    private fun closeMediaSession() {
        val session = mediaSession ?: return
        mediaSession = null
        runCatching {
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setState(PlaybackState.STATE_STOPPED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f)
                    .build(),
            )
        }
        runCatching { session.isActive = false }
        runCatching { session.release() }
        AppLog.add("tts audio: MediaSession fallback closed")
    }

    companion object {
        private const val CAR_CONNECTION_AUTHORITY = "androidx.car.app.connection"
        private const val CAR_CONNECTION_STATE = "CarConnectionState"
        private const val CONNECTION_TYPE_NOT_CONNECTED = 0
        private const val CONNECTION_TYPE_NATIVE = 1
        private const val CONNECTION_TYPE_PROJECTION = 2

        /**
         * Diagnostic only: the players never change what they say or how they
         * play because of this. It answers "was the phone even projecting when
         * the report said the car was silent?".
         */
        fun describeCarState(context: Context): String {
            val carMode = context.getSystemService(UiModeManager::class.java)
                ?.currentModeType == Configuration.UI_MODE_TYPE_CAR
            val automotive = context.packageManager
                .hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
            val projection = projectionState(context)
            val device = when {
                automotive -> "automotive"
                carMode -> "car mode on"
                else -> "phone, car mode off"
            }
            return "$device, $projection"
        }

        /** Same content provider CarConnection reads, without pulling in the Car App library. */
        private fun projectionState(context: Context): String = runCatching {
            context.contentResolver.query(
                Uri.parse("content://$CAR_CONNECTION_AUTHORITY"),
                arrayOf(CAR_CONNECTION_STATE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use "projection: not connected"
                when (cursor.getInt(cursor.getColumnIndexOrThrow(CAR_CONNECTION_STATE))) {
                    CONNECTION_TYPE_NATIVE -> "projection: native car"
                    CONNECTION_TYPE_PROJECTION -> "projection: Android Auto"
                    CONNECTION_TYPE_NOT_CONNECTED -> "projection: not connected"
                    else -> "projection: unknown"
                }
            } ?: "projection: not connected"
        }.getOrDefault("projection: unavailable")
    }
}

/**
 * Emergency switch for a head unit that still ignores guidance audio. It wraps
 * every reply in an active [MediaSession] with a PLAYING [PlaybackState], which
 * makes the app look like a media app the car projects.
 *
 * Off by default: guidance audio is the preferred route (it is what cars always
 * play and it does not pretend the reply is a song). Flip to true only for a
 * debug build when testing such a car.
 */
object TtsMediaSessionFallback {
    const val ENABLED = false
}
