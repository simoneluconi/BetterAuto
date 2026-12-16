package com.simoneluconi.betterauto.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.StringRes
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.MicSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * A reply dictated in the car: the car's microphone (the phone's as the voice commands choose) to the phone's speech
 * recognizer, the words shown as they come. It only writes: what was heard waits in [State.Heard] for the driver to
 * send it, dictate it again or drop it. [State] carries the [owner] (the notification) it was started for, so only
 * that one shows it. The music steps aside while listening. Everything on the main thread; the text is never logged.
 */
object Dictation {
    sealed interface State {
        data object Idle : State

        /** [text] is what was heard so far; [level] 0..1 follows the voice. */
        data class Listening(val owner: String, val text: String, val level: Float) : State

        data class Heard(val owner: String, val text: String) : State

        data class Failed(val owner: String, @param:StringRes val message: Int) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var request: Intent? = null
    private var pipe: CarMicPipe? = null
    private var owner = ""
    private var heard = ""
    private var resumeMusic = false
    private var usingSpeechService = false
    private lateinit var appContext: Context

    private val giveUp = Runnable { finish() }

    /** Whether this phone can recognize speech at all. */
    fun available(context: Context): Boolean =
        (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) ||
            SpeechRecognizer.isRecognitionAvailable(context)

    fun start(context: Context, owner: String) {
        appContext = context.applicationContext
        if (VoiceAssistant.isBusy) VoiceAssistant.cancel()
        stopRecognition()
        this.owner = owner
        heard = ""
        usingSpeechService = false
        resumeMusic = NowPlaying.isPlaying
        if (resumeMusic) NowPlaying.pause()
        Speech.stop()
        Speech.chime()

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, AppLocales.voice(appContext).toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        val carMic = LauncherSettings.get(appContext).voiceMicrophone.value == MicSource.CAR && Build.VERSION.SDK_INT >= 33 &&
            CarMicPipe.attach(intent).also { pipe = it } != null
        val onDevice = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        EventLog.log("Dictation: listening (${if (carMic) "car" else "phone"} microphone, ${if (onDevice) "on device" else "speech service"})")
        val rec = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext) else SpeechRecognizer.createSpeechRecognizer(appContext)
        usingSpeechService = !onDevice
        recognizer = rec
        request = intent
        rec.setRecognitionListener(listener)
        _state.value = State.Listening(owner, "", 0f)
        main.postDelayed(giveUp, MAX_LISTEN_MS)
        rec.startListening(intent)
    }

    /** Dropped by the driver (Cancel, Back, the notification closed): nothing kept. */
    fun cancel() {
        if (_state.value == State.Idle && recognizer == null) return
        if (_state.value is State.Listening) EventLog.log("Dictation: cancelled")
        stopRecognition()
        Speech.cancelTone()
        restoreMusic()
        _state.value = State.Idle
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            val listening = _state.value as? State.Listening ?: return
            _state.value = listening.copy(level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }

        override fun onPartialResults(partialResults: Bundle?) {
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(::onText)
        }

        override fun onResults(results: Bundle?) {
            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(::onText)
            finish()
        }

        override fun onError(error: Int) {
            EventLog.log("Dictation: recognizer error $error")
            // No on-device model for the language: the phone's speech service often has one
            if (error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE && heard.isBlank() && !usingSpeechService &&
                SpeechRecognizer.isRecognitionAvailable(appContext)
            ) {
                useSpeechService()
                return
            }
            finish()
        }
    }

    private fun onText(text: String) {
        val listening = _state.value as? State.Listening ?: return
        heard = text
        _state.value = listening.copy(text = text)
    }

    private fun useSpeechService() {
        val intent = request ?: return finish()
        usingSpeechService = true
        recognizer?.let {
            it.setRecognitionListener(null)
            runCatching { it.cancel() }
            it.destroy()
        }
        EventLog.log("Dictation: no on-device model, using the phone's speech service")
        val rec = SpeechRecognizer.createSpeechRecognizer(appContext)
        recognizer = rec
        rec.setRecognitionListener(listener)
        rec.startListening(intent)
    }

    private fun finish() {
        if (_state.value !is State.Listening) return
        stopRecognition()
        restoreMusic()
        val text = heard.trim()
        if (text.isEmpty()) Speech.cancelTone()
        EventLog.log("Dictation: ${if (text.isEmpty()) "nothing heard" else "${text.length} characters heard"}")
        _state.value = if (text.isEmpty()) State.Failed(owner, R.string.reply_dictation_nothing) else State.Heard(owner, text)
    }

    /** Development: shows a step with no recognizer behind it (what a dictation of [State.Heard] would look like). */
    fun preview(state: State) {
        stopRecognition()
        _state.value = state
    }

    /** What was heard was used (sent, or replaced by a quick reply): back to nothing. */
    fun clear() {
        if (_state.value !is State.Listening) _state.value = State.Idle
    }

    private fun stopRecognition() {
        main.removeCallbacks(giveUp)
        recognizer?.let {
            it.setRecognitionListener(null)
            runCatching { it.cancel() }
            it.destroy()
        }
        recognizer = null
        request = null
        pipe?.close()
        pipe = null
    }

    private fun restoreMusic() {
        if (resumeMusic) NowPlaying.resume()
        resumeMusic = false
    }

    /** A reply can be longer than a command: the recognizer usually ends on a pause well before. */
    private const val MAX_LISTEN_MS = 20_000L
}
