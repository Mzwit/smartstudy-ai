package com.smartstudy.ai.ui.engage

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.smartstudy.ai.domain.engage.Lessons
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * The phone's own voice: text-to-speech for the tutor and speech recognition for the student.
 * Both are free and built in (Google's engines on most Android phones).
 */
@Singleton
class VoiceEngine @Inject constructor(@ApplicationContext private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = CompletableDeferred<Boolean>()
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val main = Handler(Looper.getMainLooper())
    var onPiece: (Int) -> Unit = {}

    val canListen: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    private suspend fun engine(): TextToSpeech? {
        if (tts == null) {
            ready = CompletableDeferred()
            tts = TextToSpeech(context) { status -> ready.complete(status == TextToSpeech.SUCCESS) }
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) { id.substringAfterLast('#').toIntOrNull()?.let { i -> main.post { onPiece(i) } } }
                override fun onDone(id: String) { waiting.remove(id)?.complete(true) }
                @Deprecated("Deprecated in Java") override fun onError(id: String) { waiting.remove(id)?.complete(false) }
                override fun onError(id: String, errorCode: Int) { waiting.remove(id)?.complete(false) }
                override fun onStop(id: String, interrupted: Boolean) { waiting.remove(id)?.complete(false) }
            })
        }
        val ok = withTimeoutOrNull(8000) { ready.await() } ?: false
        if (!ok) return null
        tts?.let { t ->
            // Prefer a natural English voice; the phone's default English otherwise.
            val voices = runCatching { t.voices }.getOrNull().orEmpty()
                .filter { it.locale.language == "en" && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
            val best = voices.sortedByDescending { v -> (if (!v.isNetworkConnectionRequired) 1 else 0) + v.quality / 100 + (if (v.locale.country in setOf("ZA", "GB")) 2 else 0) }.firstOrNull()
            if (best != null) runCatching { t.voice = best } else t.language = Locale.UK
        }
        return tts
    }

    /** Speaks [text]; returns true if it finished, false if stopped or no voice is available. */
    suspend fun speak(text: String, rate: Float): Boolean {
        val t = engine() ?: return false
        t.setSpeechRate(rate)
        val pieces = Lessons.speechPieces(text)
        if (pieces.isEmpty()) return true
        val tag = System.nanoTime().toString()
        val last = CompletableDeferred<Boolean>()
        pieces.forEachIndexed { i, p ->
            val id = "$tag#$i"
            if (i == pieces.lastIndex) waiting[id] = last
            t.speak(p, TextToSpeech.QUEUE_ADD, Bundle(), id)
        }
        return last.await()
    }

    fun stop() {
        tts?.stop()
        waiting.values.forEach { it.complete(false) }; waiting.clear()
    }

    /** Listens once; returns what was said, "" for silence, or null when listening is impossible. */
    suspend fun listen(onPartial: (String) -> Unit): String? = suspendCancellableCoroutine { cont ->
        main.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) { cont.resume(null); return@post }
            val rec = SpeechRecognizer.createSpeechRecognizer(context)
            fun finish(v: String?) { if (cont.isActive) cont.resume(v); main.post { runCatching { rec.destroy() } } }
            rec.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) = finish(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
                override fun onPartialResults(partial: Bundle?) { partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial) }
                override fun onError(error: Int) = finish(if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) "" else null)
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-ZA")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            runCatching { rec.startListening(intent) }.onFailure { finish(null) }
            cont.invokeOnCancellation { main.post { runCatching { rec.cancel(); rec.destroy() } } }
        }
    }
}
