package com.example.tapiscontrol

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

/** Ascolta in italiano e riconosce "mostra dati" e "chiudi dati". Richiede il permesso microfono. */
@Composable
fun VoiceCommands(enabled: Boolean, onCommand: (String) -> Unit) {
    val ctx = LocalContext.current
    val cbState = rememberUpdatedState(onCommand)
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(ctx)
        val handler = Handler(Looper.getMainLooper())
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        var active = true
        fun listen() { if (active) recognizer.startListening(intent) }
        fun handle(b: Bundle?) {
            val texts = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
            for (t in texts) {
                val s = t.lowercase()
                if (s.contains("mostra dati")) { cbState.value("show"); return }
                if (s.contains("chiudi dati") || s.contains("nascondi dati")) { cbState.value("hide"); return }
            }
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) { handle(results); handler.postDelayed({ listen() }, 300) }
            override fun onPartialResults(partialResults: Bundle?) { handle(partialResults) }
            override fun onError(error: Int) { handler.postDelayed({ listen() }, 800) }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        listen()
        onDispose {
            active = false
            handler.removeCallbacksAndMessages(null)
            recognizer.destroy()
        }
    }
}
