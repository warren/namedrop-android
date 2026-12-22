package io.github.warren.namedrop.nfc

import android.content.Context
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.content.edit
import io.github.warren.namedrop.quietly

/**
 * The buzz as an iPhone first touches us: a firm tap that fades out over ~0.4 s, as on the iPhone.
 * Settings can turn it off.
 */
object TouchHaptic {
    private const val PREFS = "haptics"
    private const val KEY_ON = "touch_on"

    // A hit, then a tail that dies away.
    private val TIMINGS = longArrayOf(30, 60, 70, 80, 90, 100)
    private val AMPLITUDES = intArrayOf(255, 170, 120, 80, 50, 25)

    fun isOn(context: Context) = prefs(context).getBoolean(KEY_ON, true)

    fun setOn(context: Context, on: Boolean) = prefs(context).edit { putBoolean(KEY_ON, on) }

    fun play(context: Context) {
        if (!isOn(context)) return
        val v = context.getSystemService(Vibrator::class.java)?.takeIf { it.hasVibrator() } ?: return
        val effect = if (v.hasAmplitudeControl()) VibrationEffect.createWaveform(TIMINGS, AMPLITUDES, -1)
        else VibrationEffect.createOneShot(TIMINGS.sum(), VibrationEffect.DEFAULT_AMPLITUDE)
        // Android drops a background app's vibrations unless they're of a kind that may interrupt;
        // the app is in the background whenever an iPhone touches, so this goes as a "communication request".
        quietly { v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_COMMUNICATION_REQUEST)) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
