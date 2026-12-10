package ai.saarthi.companion.scam

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * Is a voice call active? Permission-free first: the audio mode is IN_CALL for SIM calls and
 * IN_COMMUNICATION for VoIP calls (WhatsApp, Meet). TelephonyManager is only a fallback and
 * only when READ_PHONE_STATE happens to be granted; Saarthi never asks for it here.
 * Never reads caller identity.
 */
class CallSignal(
    private val audioMode: () -> Int,
    private val telephonyOffHook: () -> Boolean?,
) {
    fun isCallActive(): Boolean {
        val mode = runCatching(audioMode).getOrDefault(MODE_NORMAL)
        if (isInCallMode(mode)) return true
        return runCatching(telephonyOffHook).getOrNull() == true
    }

    companion object {
        // AudioManager constants, kept here so JVM tests do not depend on the android.jar stubs.
        const val MODE_NORMAL = 0
        const val MODE_RINGTONE = 1
        const val MODE_IN_CALL = 2
        const val MODE_IN_COMMUNICATION = 3
        const val MODE_CALL_SCREENING = 4

        fun isInCallMode(mode: Int): Boolean =
            mode == MODE_IN_CALL || mode == MODE_IN_COMMUNICATION || mode == MODE_CALL_SCREENING

        fun forContext(context: Context): CallSignal = CallSignal(
            audioMode = {
                (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.mode ?: MODE_NORMAL
            },
            telephonyOffHook = { telephonyOffHook(context) },
        )

        @SuppressLint("MissingPermission")
        private fun telephonyOffHook(context: Context): Boolean? {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_PHONE_STATE,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return null
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return null
            return try {
                @Suppress("DEPRECATION")
                tm.callState == TelephonyManager.CALL_STATE_OFFHOOK
            } catch (_: SecurityException) {
                null
            }
        }
    }
}
