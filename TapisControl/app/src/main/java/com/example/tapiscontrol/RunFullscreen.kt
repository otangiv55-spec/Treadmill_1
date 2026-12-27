package com.example.tapiscontrol

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.height
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

private val BTN_PAD = PaddingValues(horizontal = 8.dp, vertical = 2.dp)

@Composable
private fun SmallOutlined(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.height(32.dp),
        contentPadding = BTN_PAD,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
    ) { Text(text, fontSize = 12.sp) }
}

/**
 * Schermo intero (telefono in orizzontale): animazione o video a tutto schermo con i dati sopra
 * (velocita', pendenza, battiti, tempo al prossimo step, tempo trascorso e rimanente) e i comandi essenziali.
 */
@Composable
fun RunFullscreen(vm: TapisViewModel, w: Workout, onExit: () -> Unit) {
    val p by vm.runner.progress.collectAsStateWithLifecycle()
    val live by vm.ble.live.collectAsStateWithLifecycle()
    val connected by vm.ble.connected.collectAsStateWithLifecycle()
    val routeRunning by vm.routeRunning.collectAsStateWithLifecycle()
    val routePaused by vm.routePaused.collectAsStateWithLifecycle()
    val routeMsg by vm.routeMessage.collectAsStateWithLifecycle()
    val startStep by vm.startStep.collectAsStateWithLifecycle()
    var showControls by rememberSaveable { mutableStateOf(true) }
    var ytError by remember(w.id) { mutableStateOf<String?>(null) }

    val isRoute = w.mode == WorkoutMode.ROUTE
    val running = if (isRoute) routeRunning else p.running
    val paused = if (isRoute) routePaused else p.paused
    val speed = live.speedKmh ?: 0.0
    val playing = running && !paused && speed >= 0.5
    val ref = w.video.refSpeedKmh
    val rate = if (speed >= 0.5) ((speed / ref) * 20).roundToInt() / 20f else 1f
    val steps = remember(w) { w.flatSteps() }
    val vPos by vm.videoPos.collectAsStateWithLifecycle()
    val seek by vm.videoSeek.collectAsStateWithLifecycle()
    val videoMuted by vm.videoMuted.collectAsStateWithLifecycle()
    val rampOn by vm.rampOn.collectAsStateWithLifecycle()
    val musicPlaying by vm.music.playing.collectAsStateWithLifecycle()
    val hasMusic by vm.music.playlist.collectAsStateWithLifecycle()
    val vDur by vm.videoDur.collectAsStateWithLifecycle()
    val hud = buildHud(w, p, live, isRoute, steps, vPos, vDur)
    val alertSound by vm.alertSound.collectAsStateWithLifecycle()
    val alertVisual by vm.alertVisual.collectAsStateWithLifecycle()
    val alertLead by vm.alertLeadSec.collectAsStateWithLifecycle()
    val stepAlert = if (!isRoute && alertVisual) stepAlertFor(w, steps, p, alertLead) else null
    val message = if (isRoute) routeMsg else p.message
    val adjustPrompt by vm.adjustPrompt.collectAsStateWithLifecycle()
    val adjustNote by vm.adjustNote.collectAsStateWithLifecycle()
    val sessionId by vm.sessionId.collectAsStateWithLifecycle()
    LaunchedEffect(w.id, w.video.type, w.video.source) { vm.refreshAdjust(w) }
    // percorsi con video senza step: avviso "registra punto qui" quando cambi velocita' o pendenza
    val routeSpeed by vm.routeSpeed.collectAsStateWithLifecycle()
    val routeIncline by vm.routeIncline.collectAsStateWithLifecycle()
    val askTick by vm.routeAsk.collectAsStateWithLifecycle()
    var routeAlert by remember { mutableStateOf(false) }
    LaunchedEffect(askTick) {
        if (askTick > 0 && isRoute && routeRunning && w.video.active) {
            routeAlert = true
            delay(8000)
            routeAlert = false
        }
    }
    // dati a comparsa: 4,5 s ogni 10 s, oppure sempre visibili se li attivi col pulsante
    var autoOn by rememberSaveable { mutableStateOf(false) }
    var autoEverySec by rememberSaveable { mutableStateOf(15) }   // 10, 15 o 20 secondi
    var autoShowSec by rememberSaveable { mutableStateOf(5) }     // 4 o 5 secondi
    var hudAuto by remember { mutableStateOf(false) }
    var hudManual by rememberSaveable { mutableStateOf(false) }
    var voiceOn by rememberSaveable { mutableStateOf(false) }  // microfono attivo solo con "Comandi vocali" selezionato
    val appCtx = LocalContext.current
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        voiceOn = ok
        if (ok) autoOn = false
    }
    LaunchedEffect(autoOn, autoEverySec, autoShowSec) {
        hudAuto = false
        if (!autoOn) return@LaunchedEffect
        while (true) {
            hudAuto = true
            delay(autoShowSec * 1000L)
            hudAuto = false
            delay((autoEverySec - autoShowSec) * 1000L)
        }
    }
    // conferma visiva: ✔ grande per ogni comando riconosciuto, testo grigio per quello non riconosciuto
    var voiceFb by remember { mutableStateOf("") }
    var voiceFbN by remember { mutableStateOf(0) }
    LaunchedEffect(voiceFbN) {
        if (voiceFbN > 0) { delay(1400); voiceFb = "" }
    }
    VoiceCommands(
        enabled = voiceOn && !autoOn,
        onUnknown = { heard -> voiceFb = "❔ " + heard; voiceFbN++ },
    ) { cmd ->
        val absT = if (cmd.startsWith("setspeed:")) cmd.removePrefix("setspeed:").toDoubleOrNull() else null
        voiceFb = if (absT != null) "✔ " + "%.1f km/h".format(absT) else "✔"; voiceFbN++
        when {
            cmd == "show" -> hudManual = true
            cmd == "hide" -> hudManual = false
            cmd == "show_controls" -> showControls = true
            cmd == "hide_controls" -> showControls = false
            cmd == "start" -> if (!running) { if (isRoute) vm.startRoute(w.id) else vm.startWorkout(w.id) }
            cmd == "pause" -> if (running && !paused) { if (isRoute) vm.routePauseResume() else vm.runner.pauseResume() }
            cmd == "resume" -> if (running && paused) { if (isRoute) vm.routePauseResume() else vm.runner.pauseResume() }
            cmd == "stop" -> if (running) { if (isRoute) vm.stopRoute() else vm.runner.stop() }
            cmd == "exit" -> onExit()
            cmd == "yes" -> when {
                adjustPrompt != null -> vm.answerAdjust(true)
                routeAlert -> { vm.recordRoutePoint(w.id, vm.videoPosSec, routeIncline, routeSpeed); routeAlert = false }
            }
            cmd == "no" -> when {
                adjustPrompt != null -> vm.answerAdjust(false)
                routeAlert -> routeAlert = false
            }
            cmd == "record" -> when {
                adjustPrompt != null -> vm.answerAdjust(true)
                isRoute && running && w.video.active -> { vm.recordRoutePoint(w.id, vm.videoPosSec, routeIncline, routeSpeed); routeAlert = false }
            }
            cmd.startsWith("setspeed:") -> {
                val t = cmd.removePrefix("setspeed:").toDoubleOrNull() ?: return@VoiceCommands
                if (isRoute) vm.routeSetSpeed(t) else vm.setIntervalSpeed(t)
            }
            cmd.startsWith("speed:") -> {
                val d = cmd.removePrefix("speed:").toDoubleOrNull() ?: 0.0
                if (isRoute) vm.routeAdjustSpeed(d) else vm.adjustIntervalSpeed(d)
            }
            cmd.startsWith("incline:") -> {
                val d = cmd.removePrefix("incline:").toDoubleOrNull() ?: 0.0
                if (isRoute) vm.routeAdjustIncline(d) else vm.adjustIntervalIncline(d)
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
    // nome del file video in corso, in basso a sinistra
    if (w.video.active && w.video.source.isNotBlank()) {
        val fileName = remember(w.video.source) {
            val src = w.video.source
            android.net.Uri.parse(src).lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: src.substringAfterLast('/')
        }
        Box(Modifier.align(Alignment.BottomStart).windowInsetsPadding(WindowInsets.displayCutout).padding(8.dp)) {
            HudChip("🎬 $fileName", 12f)
        }
    }
    val alignNote by vm.alignNote.collectAsStateWithLifecycle()
    alignNote?.let {
        Box(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.displayCutout).padding(top = 8.dp)) {
            HudChip(it, 12f)
        }
    }
    // icona fissa: microfono acceso = chip sempre visibile in alto a sinistra
    if (voiceOn && !autoOn) {
        Box(Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.displayCutout).padding(8.dp)) {
            HudChip("🎙 Comandi vocali attivi", 12f)
        }
    }

        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when (w.video.type) {
                VideoType.ANIMATION -> AnimatedRoute(
                    session = sessionId,
                    speedKmh = speed,
                    inclinePct = live.inclinePct ?: 0.0,
                    playing = playing,
                    refSpeedKmh = ref,
                    startSec = vm.videoPosSec,
                    caption = "",
                    theme = w.video.scene,
                    modifier = Modifier.fillMaxSize(),
                    overlay = false,
                    onPosition = { vm.onVideoPosition(it) },
                )
                VideoType.LOCAL -> LocalVideo(
                    muted = videoMuted,
                    uri = Uri.parse(w.video.source),
                    rate = rate,
                    playing = playing,
                    startSec = vm.videoPosSec,
                    onDuration = { vm.videoDurSec = it },
                    onPosition = { vm.onVideoPosition(it) },
                    seek = seek,
                )
                VideoType.YOUTUBE -> {
                    val id = youtubeId(w.video.source)
                    if (id != null) {
                        YouTubeVideo(
                            muted = videoMuted,
                            videoId = id,
                            rate = youtubeRate(rate),
                            playing = playing,
                            modifier = Modifier.aspectRatio(16f / 9f),
                            onError = { ytError = it },
                            startSec = vm.videoPosSec,
                            onDuration = { vm.videoDurSec = it },
                            onPosition = { vm.onVideoPosition(it) },
                    seek = seek,
                        )
                    }
                }
                VideoType.NONE -> {}
            }
        }

        if (isRoute && running && w.video.active && routeAlert) {
            Column(
                Modifier.align(Alignment.Center).background(Color(0xDD000000)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HudChip("Registrare punto? (Affermativo / Negativo)", 16f, bold = true)
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BigBtn("Affermativo", Modifier.width(180.dp), primary = true) {
                        vm.recordRoutePoint(w.id, vm.videoPosSec, routeIncline, routeSpeed)
                        routeAlert = false
                    }
                    BigBtn("Negativo", Modifier.width(180.dp)) { routeAlert = false }
                }
            }
        }
        if (hudAuto || hudManual) {
            RunHud(hud, Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout), scale = 0.95f, showDistance = true)
        }

        stepAlert?.let {
            StepAlertBanner(it, Modifier.align(Alignment.TopCenter).padding(top = 12.dp).fillMaxWidth(0.5f))
        }

        adjustPrompt?.let {
            AdjustPromptCard(it, Modifier.align(Alignment.Center).fillMaxWidth(0.5f)) { yes -> vm.answerAdjust(yes) }
        }
        if (adjustNote.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.displayCutout).padding(bottom = 14.dp),
            ) { HudChip(adjustNote, 14f) }
        }

        val note = ytError?.let { "YouTube ha rifiutato il video (codice $it)" } ?: message
        if (note.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.displayCutout).padding(8.dp),
            ) { HudChip(note, 14f) }
        }

        SidePanel(
            showControls,
            onToggle = { showControls = !showControls },
            onExit = onExit,
            topExtra = {
                BigBtn(
                    if (hudManual) "Nascondi dati" else "Mostra dati",
                    Modifier.width(130.dp), height = 40.dp, fontSize = 14.sp,
                ) { hudManual = !hudManual }
            },
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!running) {
                    BigBtn(
                        if (!isRoute && startStep > 0) "Avvia da ${startStep + 1}" else "Avvia",
                        Modifier.weight(1f), enabled = connected, primary = true,
                    ) { if (isRoute) vm.startRoute(w.id) else vm.startWorkout(w.id, startStep) }
                } else {
                    BigBtn(if (paused) "Riprendi" else "Pausa", Modifier.weight(1f), primary = true) {
                        if (isRoute) vm.routePauseResume() else vm.runner.pauseResume()
                    }
                    BigBtn("Stop", Modifier.weight(1f)) { if (isRoute) vm.stopRoute() else vm.runner.stop() }
                }
            }
            if (isRoute && running && w.video.active) {
                BigBtn("Registra punto qui", Modifier.fillMaxWidth(), primary = true) {
                    vm.recordRoutePoint(w.id, vm.videoPosSec, routeIncline, routeSpeed)
                }
            }
            if (isRoute && !running && w.route.isNotEmpty()) {
                BigBtn("Cancella tutti i punti", Modifier.fillMaxWidth()) { vm.clearRoute(w.id) }
            }
            BigBtn("Comandi vocali: ${if (voiceOn) "sì" else "no"}", Modifier.fillMaxWidth()) {
                if (voiceOn) {
                    voiceOn = false
                } else if (ContextCompat.checkSelfPermission(appCtx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    voiceOn = true
                    autoOn = false
                } else {
                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            BigBtn("Dati automatici: ${if (autoOn) "sì" else "no"}", Modifier.fillMaxWidth()) {
                autoOn = !autoOn
                if (autoOn) voiceOn = false
                hudManual = false
            }
            if (autoOn) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigBtn("Ogni $autoEverySec s", Modifier.weight(1f)) {
                        autoEverySec = when (autoEverySec) { 10 -> 15; 15 -> 20; else -> 10 }
                    }
                    BigBtn("Per $autoShowSec s", Modifier.weight(1f)) { autoShowSec = if (autoShowSec == 4) 5 else 4 }
                }
            }
            if (running && !isRoute) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigBtn("⏮ ${(p.stepIndex).coerceAtLeast(1)}", Modifier.weight(1f)) {
                        vm.selectStep((p.stepIndex - 1).coerceAtLeast(0))
                    }
                    BigBtn("${(p.stepIndex + 2).coerceAtMost(p.stepCount)} ⏭", Modifier.weight(1f)) {
                        vm.selectStep((p.stepIndex + 1).coerceAtMost(p.stepCount - 1))
                    }
                }
            }
            if (running && !isRoute) {
                Text("AVVISO CAMBIO STEP", color = Color.White, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigBtn("🔔 ${if (alertSound) "ON" else "OFF"}", Modifier.weight(1f), primary = alertSound) {
                        vm.setAlertSound(!alertSound)
                    }
                    BigBtn("👁 ${if (alertVisual) "ON" else "OFF"}", Modifier.weight(1f), primary = alertVisual) {
                        vm.setAlertVisual(!alertVisual)
                    }
                }
            }
            if (running) {
                Text("TRANSIZIONE GRADUALE", color = Color.White, fontSize = 13.sp)
                BigBtn(
                    if (rampOn) "Attiva (ON)" else "Spenta (OFF)",
                    Modifier.fillMaxWidth(),
                    primary = rampOn,
                ) { vm.setRampOn(!rampOn) }
            }
            Text("MUSICA / VIDEO", color = Color.White, fontSize = 13.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigBtn(if (musicPlaying) "⏸" else "▶", Modifier.weight(1f), enabled = hasMusic.isNotEmpty()) {
                    vm.music.toggle()
                }
                BigBtn("⏭", Modifier.weight(1f), enabled = hasMusic.isNotEmpty()) { vm.music.next() }
                BigBtn(if (videoMuted) "🔇" else "🔈", Modifier.weight(1f), primary = videoMuted) {
                    vm.setVideoMuted(!videoMuted)
                }
            }
            if (running) {
                val big = if (isRoute) 1.0 else 0.5
                Text("VELOCITÀ (km/h)", color = Color.White, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigBtn("−${fmt(big)}", Modifier.weight(1f)) { if (isRoute) vm.routeAdjustSpeed(-big) else vm.adjustIntervalSpeed(-big) }
                    BigBtn("+${fmt(big)}", Modifier.weight(1f)) { if (isRoute) vm.routeAdjustSpeed(big) else vm.adjustIntervalSpeed(big) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigBtn("−0,1", Modifier.weight(1f)) { if (isRoute) vm.routeAdjustSpeed(-0.1) else vm.adjustIntervalSpeed(-0.1) }
                    BigBtn("+0,1", Modifier.weight(1f)) { if (isRoute) vm.routeAdjustSpeed(0.1) else vm.adjustIntervalSpeed(0.1) }
                }
                Text("PENDENZA (%)", color = Color.White, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigBtn("−1", Modifier.weight(1f)) { if (isRoute) vm.routeAdjustIncline(-1.0) else vm.adjustIntervalIncline(-1.0) }
                    BigBtn("+1", Modifier.weight(1f)) { if (isRoute) vm.routeAdjustIncline(1.0) else vm.adjustIntervalIncline(1.0) }
                }
            }
        }
    // conferma visiva sopra a tutto (dentro il riquadro, dopo il video)
    if (voiceFb.isNotEmpty()) {
        Box(Modifier.align(Alignment.Center)) {
            if (voiceFb.startsWith("✔")) {
                // segno verde grande, senza cornici: ombra scura per leggerlo sul video
                Text(
                    voiceFb,
                    color = Color(0xFF22C55E),
                    fontSize = (if (voiceFb == "✔") 140 else 48).sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(shadow = Shadow(color = Color.Black, blurRadius = 16f)),
                )
            } else {
                HudChip(voiceFb, 18f, bold = true)
            }
        }
    }
    // avviso anticipato del prossimo punto del percorso (stesso anticipo degli intervalli)
    val routeAhead = if (isRoute && running && alertVisual) w.route.filter { it.videoSec.toDouble() > vPos }.minByOrNull { it.videoSec.toDouble() } else null
    if (routeAhead != null && routeAhead.videoSec.toDouble() - vPos <= alertLead) {
        val parts = listOfNotNull(
            routeAhead.speedKmh?.let { "velocità ${fmt(it)} km/h" },
            routeAhead.inclinePct?.let { "pendenza ${fmt(it)} %" },
        )
        Box(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.displayCutout).padding(top = 40.dp)) {
            HudChip("Tra ${(routeAhead.videoSec.toDouble() - vPos).toInt()} s: " + parts.joinToString(", "), 16f, bold = true)
        }
    }
    // pulsante grande per registrare il punto a mano (anche in movimento)
    if (isRoute && running && w.video.active) {
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)) {
            BigBtn("📍 Registra punto", Modifier.width(280.dp), primary = true) {
                vm.recordRoutePoint(w.id, vm.videoPosSec, routeIncline, routeSpeed)
            }
        }
    }
    }
}
