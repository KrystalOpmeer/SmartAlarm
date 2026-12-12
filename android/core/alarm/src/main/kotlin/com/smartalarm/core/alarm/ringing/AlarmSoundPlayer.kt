package com.smartalarm.core.alarm.ringing

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import androidx.core.net.toUri
import com.smartalarm.core.alarm.AlarmLog
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Plays the alarm sound on the alarm stream with transient audio focus and a volume ramp. The data source is
 * opened off the main thread (StrictMode, D9). Falls back to the default alarm sound, then to silence (the caller
 * vibrates at maximum).
 */
class AlarmSoundPlayer(private val context: Context, private val scope: CoroutineScope) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes)
        .build()
    private var player: MediaPlayer? = null
    private var ramp: Job? = null

    /** Starts playback; [onOutcome] reports which sound plays (or none) once known. */
    fun start(customUri: String?, onOutcome: (SoundOutcome) -> Unit) {
        audioManager.requestAudioFocus(focusRequest)
        val default = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)?.toString()
        val plan = SoundPlan.of(customUri, default)
        scope.launch {
            val started = withContext(Dispatchers.IO) { firstPlayable(plan.candidates) }
            if (started == null) {
                AlarmLog.event("SOUND_NONE")
                onOutcome(SoundOutcome.NONE)
                return@launch
            }
            val (index, mediaPlayer) = started
            player = mediaPlayer
            mediaPlayer.setVolume(SoundPlan.START, SoundPlan.START)
            mediaPlayer.start()
            val outcome = if (index == 0 && customUri != null) SoundOutcome.CUSTOM else SoundOutcome.DEFAULT_FALLBACK
            if (outcome == SoundOutcome.DEFAULT_FALLBACK && customUri != null) AlarmLog.event("SOUND_FALLBACK")
            onOutcome(outcome)
            ramp = scope.launch {
                for (step in 1..SoundPlan.STEPS) {
                    delay(SoundPlan.RAMP_MILLIS / SoundPlan.STEPS)
                    val volume = SoundPlan.volumeAt(step)
                    player?.setVolume(volume, volume)
                }
            }
        }
    }

    fun stop() {
        ramp?.cancel()
        player?.run {
            runCatching { stop() }
            release()
        }
        player = null
        audioManager.abandonAudioFocusRequest(focusRequest)
    }

    // Each failure means "try the next sound"; the outcome is reported as a reason code by the caller.
    @Suppress("SwallowedException")
    private fun firstPlayable(candidates: List<String>): Pair<Int, MediaPlayer>? {
        candidates.forEachIndexed { index, uri ->
            val mediaPlayer = MediaPlayer()
            try {
                mediaPlayer.setAudioAttributes(attributes)
                mediaPlayer.setDataSource(context, uri.toUri())
                mediaPlayer.isLooping = true
                mediaPlayer.prepare() // on Dispatchers.IO
                return index to mediaPlayer
            } catch (e: IOException) {
                mediaPlayer.release()
            } catch (e: IllegalStateException) {
                mediaPlayer.release()
            } catch (e: SecurityException) {
                mediaPlayer.release()
            } catch (e: IllegalArgumentException) {
                mediaPlayer.release()
            }
        }
        return null
    }
}
