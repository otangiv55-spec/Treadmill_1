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
 * Comandi vocali in italiano. Restituisce una chiave:
 * show, hide, show_controls, hide_controls, start, pause, resume, stop, exit,
 * yes, no, record, speed:+0.2, speed:-0.5, incline:+1.0, incline:-1.0
 */
fun parseVoiceCommand(text: String): String? {
    val s = text.lowercase().trim()
    val tokens = s.split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
    // parole con lettere, cifre e virgole (per "su 2", "passo 4,5")
    val toks = Regex("[\\p{L}\\p{N},]+").findAll(s).map { it.value }.toList()
    if (s.contains("mostra dati")) return "show"
    if (s.contains("chiudi dati") || s.contains("nascondi dati")) return "hide"
    if (s.contains("mostra comandi")) return "show_controls"
    if (s.contains("chiudi comandi") || s.contains("nascondi comandi")) return "hide_controls"
    if (s.contains("riprendi")) return "resume"
    if (s.contains("pausa")) return "pause"
    if (tokens.contains("avvia")) return "start"
    if (tokens.contains("stop")) return "stop"
    if (tokens.contains("esci")) return "exit"
    if (tokens.contains("affermativo")) return "yes"
    if (tokens.contains("negativo")) return "no"
    val words = mapOf("uno" to 1.0, "due" to 2.0, "tre" to 3.0, "quattro" to 4.0, "cinque" to 5.0,
        "sei" to 6.0, "sette" to 7.0, "otto" to 8.0, "nove" to 9.0, "dieci" to 10.0, "undici" to 11.0,
        "dodici" to 12.0, "mezzo" to 0.5)
    fun numOf(t: String): Double? = t.replace(',', '.').toDoubleOrNull() ?: words[t]
    fun numAfter(m: MatchResult): Double? {
        val raw = m.groupValues[2]
        if (raw.isNotEmpty()) return raw.replace(',', '.').toDoubleOrNull()
        val w = m.groupValues.getOrNull(3)?.takeIf { it.isNotEmpty() } ?: return null
        return words[w]
    }
    // velocita' relativa: "accelera" / "rallenta", con km/h (default 0,1)
    Regex("(accelera|aumenta|rallenta|diminuisci)\\s*(?:([0-9]+(?:[.,][0-9]+)?)|(uno|due|tre|quattro|cinque|sei|sette|otto|nove|dieci|mezzo))?").find(s)?.let { m ->
        val sign = if (m.groupValues[1] == "accelera" || m.groupValues[1] == "aumenta") "+" else "-"
        val value = numAfter(m) ?: 0.1
        return "speed:$sign$value"
    }
    // velocita' assoluta in km/h: "passo 4", "passo 4 punto 1"
    Regex("passo\\s*(\\d+(?:[.,]\\d+)?|uno|due|tre|quattro|cinque|sei|sette|otto|nove|dieci|undici|dodici)(?:\\s+(?:punto|virgola)\\s+(\\d|uno|due|tre|quattro|cinque|sei|sette|otto|nove))?").find(s)?.let { m ->
        val whole = numOf(m.groupValues[1]) ?: return@let
        val frac = m.groupValues[2].takeIf { it.isNotEmpty() }?.let { numOf(it) } ?: 0.0
        return "setspeed:" + (whole + frac / 10.0)
    }
    // pendenza: "su 2" / "giù 3" di punti percentuali; "su" o "giù" da sole = 1
    val k = toks.indexOfFirst { it == "su" || it == "sù" || it == "sali" || it == "giù" || it == "giu" || it == "scendi" }
    if (k >= 0) {
        val sign = if (toks[k] == "su" || toks[k] == "sù" || toks[k] == "sali") "+" else "-"
        val value = toks.getOrNull(k + 1)?.let { numOf(it) } ?: 1.0
        return "incline:$sign$value"
    }
    return null
}

/** Ascolto continuo in italiano: riparte subito dopo ogni risultato o errore. Richiede il permesso microfono. */
@Composable
fun VoiceCommands(enabled: Boolean, onUnknown: (String) -> Unit = {}, onCommand: (String) -> Unit) {
    val ctx = LocalContext.current
    val cbState = rememberUpdatedState(onCommand)
    val unknownState = rememberUpdatedState(onUnknown)
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(ctx)
        val handler = Handler(Looper.getMainLooper())
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // riconoscimento online quando c'e' la rete (il pacchetto offline sbaglia le parole corte); piu' alternative
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 8)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 600L)
        }
        var active = true
        var lastCmd: String? = null
        var lastAt = 0L
        fun listen() { if (active) recognizer.startListening(intent) }
        // comandi di una sola parola: eseguiti subito anche dai risultati parziali (meno ritardo)
        val instant = setOf("show", "hide", "show_controls", "hide_controls", "start", "pause", "resume", "stop", "exit", "yes", "no")
        fun fire(cmd: String): Boolean {
            val now = System.currentTimeMillis()
            // stesso comando ripetuto nei risultati parziali e finali: lo esegue una volta sola
            if (cmd == lastCmd && now - lastAt < 1500) return true
            lastCmd = cmd; lastAt = now
            cbState.value(cmd)
            return true
        }
        fun handle(b: Bundle?, final: Boolean) {
            val texts = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
            for (t in texts) {
                val cmd = parseVoiceCommand(t) ?: continue
                if (!final && cmd !in instant) continue
                fire(cmd)
                return
            }
            if (final && texts.isNotEmpty()) unknownState.value(texts[0])
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) { handle(results, true); handler.postDelayed({ listen() }, 150) }
            override fun onPartialResults(partialResults: Bundle?) { handle(partialResults, false) }
            override fun onError(error: Int) {
                val busy = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                handler.postDelayed({ listen() }, if (busy) 1200L else 400L)
            }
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
