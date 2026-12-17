package com.simoneluconi.betterauto.map.nav

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.settings.AppLocales

/**
 * The instructions, spoken as a navigation app speaks them (usage navigation guidance), in the voice language.
 * Safe from any thread: the engine reports ready on its own thread.
 */
internal class NavVoice(private val context: Context) {
    private val lock = Any()
    private var ready = false
    private var closed = false
    private val pending = ArrayList<String>()
    private val tts: TextToSpeech = TextToSpeech(context) { status ->
        if (status != TextToSpeech.SUCCESS) {
            EventLog.log("Navigation: no text-to-speech ($status)")
            return@TextToSpeech
        }
        synchronized(lock) {
            if (closed) return@TextToSpeech
            ready = true
            configure()
            pending.forEach { speakNow(it, queue = true) }
            pending.clear()
        }
    }

    private fun configure() {
        tts.language = AppLocales.voice(context)
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
    }

    /** Says [text], over what was being said unless [queue]. */
    fun say(text: String, queue: Boolean = false) {
        synchronized(lock) {
            if (closed) return
            if (ready) return speakNow(text, queue)
            if (!queue) pending.clear()
            pending.add(text)
        }
    }

    private fun speakNow(text: String, queue: Boolean) {
        EventLog.log("Navigation: speaking")
        tts.speak(text, if (queue) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, "nav")
    }

    fun silence() {
        synchronized(lock) {
            pending.clear()
            if (ready && !closed) tts.stop()
        }
    }

    fun shutdown() {
        synchronized(lock) {
            closed = true
            pending.clear()
        }
        tts.shutdown()
    }

    companion object {
        /**
         * "In 300 metres, [maneuver]" in the voice language (which may not be the app's), the distance rounded as a
         * driver hears it: 50 m steps near, 100 m farther, tenths of a km beyond.
         */
        fun aheadPhrase(context: Context, metres: Double, maneuver: String): String {
            val locale = AppLocales.voice(context)
            val res = AppLocales.voiceContext(context).resources
            if (metres >= 950) {
                val tenths = Math.round(metres / 100)
                return if (tenths % 10 == 0L) {
                    val km = (tenths / 10).toInt()
                    res.getQuantityString(R.plurals.nav_spoken_in_km, km, km, maneuver)
                } else {
                    res.getString(R.string.nav_spoken_in_km_decimal, "%.1f".format(locale, tenths / 10.0), maneuver)
                }
            }
            val step = if (metres < 300) 50 else 100
            val m = (Math.round(metres / step) * step).coerceAtLeast(step.toLong()).toInt()
            return res.getString(R.string.nav_spoken_in_metres, m, maneuver)
        }
    }
}
