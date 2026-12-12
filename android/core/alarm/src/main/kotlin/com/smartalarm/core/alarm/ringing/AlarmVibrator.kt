package com.smartalarm.core.alarm.ringing

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.smartalarm.core.domain.VibrationPattern

/** Repeating alarm vibration; [maximum] is used when no sound could be played (D10). */
class AlarmVibrator(context: Context) {
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

    fun start(pattern: VibrationPattern, maximum: Boolean) {
        if (!vibrator.hasVibrator()) return
        val effect = when {
            maximum -> VibrationEffect.createWaveform(MAX_TIMINGS, MAX_AMPLITUDES, 0)
            pattern == VibrationPattern.OFF -> return
            pattern == VibrationPattern.PULSE -> VibrationEffect.createWaveform(PULSE_TIMINGS, 0)
            else -> VibrationEffect.createWaveform(STANDARD_TIMINGS, 0)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(
                effect,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
            )
        }
    }

    fun stop() = vibrator.cancel()

    private companion object {
        val STANDARD_TIMINGS = longArrayOf(0, 800, 600)
        val PULSE_TIMINGS = longArrayOf(0, 200, 200, 200, 800)
        val MAX_TIMINGS = longArrayOf(0, 1_000, 300)
        val MAX_AMPLITUDES = intArrayOf(0, MAX_AMPLITUDE, 0)
        const val MAX_AMPLITUDE = 255
    }
}
