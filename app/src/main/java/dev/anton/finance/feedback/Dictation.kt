package dev.anton.finance.feedback

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * In-app dictation through the phone's speech recognition service (Google on this phone).
 *
 * Listens until [stop]: the recognizer ends a session after each pause, so every finished phrase
 * goes to onText and listening restarts at once. Errors that only mean "nothing heard" or a
 * hiccup of the service (no match, timeout, busy, disconnected — Google reports 11 when it
 * reconnects, e.g. after a language change, and then keeps working) restart quietly; only real
 * problems (no permission, language unavailable, no network, or repeated failures) reach onError.
 *
 * The language is passed both as EXTRA_LANGUAGE and EXTRA_LANGUAGE_PREFERENCE: Google's service
 * ignores the first one alone and falls back to the phone language.
 */
class Dictation(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var active = false
    private var language = "en-US"
    private var failuresInRow = 0
    private var onPartial: (String) -> Unit = {}
    private var onText: (String) -> Unit = {}
    private var onEnd: () -> Unit = {}
    private var onError: (Int) -> Unit = {}

    fun start(
        language: String,
        onPartial: (String) -> Unit,
        onText: (String) -> Unit,
        onEnd: () -> Unit,
        onError: (Int) -> Unit,
    ) {
        this.language = language
        this.onPartial = onPartial
        this.onText = onText
        this.onEnd = onEnd
        this.onError = onError
        failuresInRow = 0
        active = true
        listen()
    }

    /** Switch language while listening: the current phrase is kept, the next one uses the new language. */
    fun setLanguage(language: String) {
        if (this.language == language) return
        this.language = language
        if (active) recognizer?.stopListening() // its result arrives, then listening restarts in the new language
    }

    /** Stop listening; the phrase being spoken still arrives in onText, then onEnd. */
    fun stop() {
        if (!active) return
        active = false
        handler.removeCallbacksAndMessages(null)
        val r = recognizer
        if (r == null) onEnd() else {
            r.stopListening()
            // If the service never answers after stop, still end.
            handler.postDelayed({ finish() }, 3000)
        }
    }

    fun destroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
    }

    private fun finish() {
        handler.removeCallbacksAndMessages(null)
        onPartial("")
        onEnd()
        onEnd = {}
    }

    private fun listen() {
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        r.setRecognitionListener(listener)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
            .putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, language)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
        r.startListening(intent)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial)
        }

        override fun onResults(results: Bundle?) {
            failuresInRow = 0
            val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            onPartial("")
            if (said.isNotBlank()) onText(said)
            if (active) listen() else finish()
        }

        override fun onError(error: Int) {
            Log.i(TAG, "speech error $error ($language), active=$active")
            if (!active) { finish(); return }
            failuresInRow++
            if (error in QUIET && failuresInRow <= MAX_QUIET_RETRIES) {
                // A fresh recognizer after a disconnect; a short pause so a busy service can settle.
                if (error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED || error == SpeechRecognizer.ERROR_CLIENT) {
                    recognizer?.destroy(); recognizer = null
                }
                handler.postDelayed({ if (active) listen() }, 250)
                return
            }
            active = false
            finish()
            onError(error)
        }
    }

    private companion object {
        const val TAG = "Dictation"
        /** "Nothing heard" also counts: silence for a long time is not a failure, keep listening. */
        const val MAX_QUIET_RETRIES = 20
        val QUIET = setOf(
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
            SpeechRecognizer.ERROR_CLIENT,
        )
    }
}
