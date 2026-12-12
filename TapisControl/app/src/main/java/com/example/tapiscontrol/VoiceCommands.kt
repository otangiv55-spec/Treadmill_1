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

/**
 * Comandi vocali in italiano. Restituisce una stringa:
 * "show", "hide", "record", "speed:+0.2", "speed:-0.5", "incline:+1.0", "incline:-1.0".
 */
fun parseVoiceCommand(text: String): String? {
    val s = text.lowercase()
    if (s.contains("mostra dati")) return "show"
    if (s.contains("chiudi dati") || s.contains("nascondi dati")) return "hide"
    if (s.contains("registra")) return "record"
    Regex("velocit[aà'\\s]*\\s*(pi[uù]|meno)(?:\\s+([0-9]+(?:[.,][0-9]+)?))?").find(s)?.let { m ->
        val sign = if (m.groupValues[1].startsWith("pi")) "+" else "-"
        val value = m.groupValues[2].replace(',', '.').toDoubleOrNull() ?: 0.1
        return "speed:$sign$value"
    }
    Regex("pendenza\\s*(pi[uù]|meno)").find(s)?.let { m ->
        val sign = if (m.groupValues[1].startsWith("pi")) "+" else "-"
        return "incline:${sign}1.0"
    }
    return null
}

/** Ascolta in italiano e riconosce i comandi. Richiede il permesso microfono. */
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
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        var active = true
        fun listen() { if (active) recognizer.startListening(intent) }
        fun handle(b: Bundle?) {
            val texts = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
            for (t in texts) {
                val cmd = parseVoiceCommand(t) ?: continue
                cbState.value(cmd)
                return
            }
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) { handle(results); handler.postDelayed({ listen() }, 300) }
            override fun onPartialResults(partialResults: Bundle?) {}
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
