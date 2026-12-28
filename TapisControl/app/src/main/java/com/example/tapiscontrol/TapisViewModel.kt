package com.example.tapiscontrol

import android.app.Application
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class TapisViewModel(app: Application) : AndroidViewModel(app) {

    val ble = TreadmillBle(app)
    val runner = WorkoutRunner(ble, viewModelScope)
    private val store = WorkoutStore(app)
    private val adjustStore = AdjustStore(app)

    val workouts = MutableStateFlow(store.loadWorkouts())
    val blockLibrary = MutableStateFlow(store.loadBlockLibrary())
    val editingId = MutableStateFlow<Long?>(null)   // allenamento aperto nell'editor
    val activeId = MutableStateFlow<Long?>(null)    // allenamento in corso / selezionato
    val maxSpeed = MutableStateFlow(store.loadMaxSpeed())
    val maxIncline = MutableStateFlow(store.loadMaxIncline())

    // Avvisi prima del cambio di step/blocco (suono e fascia visiva, ciascuno disattivabile)
    val alertSound = MutableStateFlow(store.loadAlertSound())
    val alertVisual = MutableStateFlow(store.loadAlertVisual())
    val alertLeadSec = MutableStateFlow(store.loadAlertLead())
    private var alertedStep = -1

    // musica da file del telefono e audio del video
    val music = MusicController(app, store)
    val videoMuted = MutableStateFlow(store.loadVideoMuted())
    fun setVideoMuted(v: Boolean) { videoMuted.value = v; store.saveVideoMuted(v) }

    // durata (s) della transizione graduale di velocita' e pendenza all'inizio di ogni step
    val rampSec = MutableStateFlow(store.loadRamp())
    val rampOn = MutableStateFlow(store.loadRampOn())   // false = i valori cambiano subito, senza transizione
    private fun applyRamp() { runner.rampSec = if (rampOn.value) rampSec.value else 0 }
    fun setRamp(v: Int) { rampSec.value = v; store.saveRamp(v); applyRamp() }
    fun setRampOn(v: Boolean) { rampOn.value = v; store.saveRampOn(v); applyRamp() }

    fun setAlertSound(v: Boolean) { alertSound.value = v; store.saveAlertSound(v) }
    fun setAlertVisual(v: Boolean) { alertVisual.value = v; store.saveAlertVisual(v) }
    fun setAlertLead(v: Int) { alertLeadSec.value = v; store.saveAlertLead(v) }

    /** Suona un bip per il cambio di step, tre bip per il cambio di blocco (o la fine dell'allenamento). */
    private fun beep(blockChange: Boolean) {
        viewModelScope.launch {
            val tg = try { ToneGenerator(AudioManager.STREAM_MUSIC, 90) } catch (_: Exception) { return@launch }
            try {
                repeat(if (blockChange) 3 else 1) {
                    tg.startTone(ToneGenerator.TONE_PROP_BEEP)
                    delay(350)
                }
                delay(200)
            } finally {
                tg.release()
            }
        }
    }

    // video della scheda Manuale (indipendente dagli allenamenti)
    // schermo intero in orizzontale: true = l'utente l'ha chiuso (si riattiva ruotando in verticale o col pulsante)
    val fsDismissed = MutableStateFlow(false)
    val manualFsDismissed = MutableStateFlow(false)   // lo stesso, per la scheda Manuale

    val manualVideo = MutableStateFlow(store.loadManualVideo())
    @Volatile var manualVideoPos = 0.0

    fun setManualVideo(v: VideoRef) {
        if (v.source != manualVideo.value.source) manualVideoPos = 0.0
        manualVideo.value = v
        store.saveManualVideo(v)
    }
    val manualSpeed = MutableStateFlow(3.0)
    val manualIncline = MutableStateFlow(0.0)

    init {
        // limiti applicati a ogni comando direttamente nel modulo Bluetooth
        ble.speedLimit = maxSpeed.value
        ble.inclineLimit = maxIncline.value
        applyRamp()

        // preavviso sonoro: una sola volta per step, appena mancano `anticipo` secondi alla fine
        viewModelScope.launch {
            runner.progress.collect { p ->
                if (!p.running) { alertedStep = -1; return@collect }
                if (!alertSound.value || p.stepIndex == alertedStep) return@collect
                val w = workouts.value.firstOrNull { it.id == activeId.value } ?: return@collect
                val a = stepAlertFor(w, w.flatSteps(), p, alertLeadSec.value) ?: return@collect
                alertedStep = p.stepIndex
                beep(a.blockChange)
            }
        }

        // Se si lascia la scheda "In corso" il lettore video viene chiuso: il video "scorre" comunque in modo
        // virtuale alla velocita' reale del tapis roulant, cosi' il profilo del percorso resta allineato e
        // al ritorno il video riparte dal punto giusto.
        viewModelScope.launch {
            while (true) {
                delay(500)
                val moving = (routeRunning.value && !routePaused.value) ||
                    runner.progress.value.let { it.running && !it.paused }
                if (!moving) continue
                if (SystemClock.elapsedRealtime() - lastPlayerReportMs < 1500) continue   // lettore visibile
                val w = workouts.value.firstOrNull { it.id == activeId.value } ?: continue
                if (!w.video.active) continue
                val speed = ble.live.value.speedKmh ?: 0.0
                if (speed < 0.5) continue
                val rate = ((speed / w.video.refSpeedKmh) * 20).roundToInt() / 20.0
                var pos = videoPosSec + 0.5 * rate
                if (videoDurSec > 1.0 && pos >= videoDurSec) pos %= videoDurSec
                applyVideoPosition(pos)
            }
        }

        // Correzioni registrate per questo allenamento + video: quando il video passa da una correzione all'altra
        // (anche tornando indietro o a ogni giro) velocita' e pendenza vengono corrette di conseguenza.
        viewModelScope.launch {
            while (true) {
                delay(500)
                if (!runner.progress.value.running) {
                    lastAdjustIdx = -1
                    if (adjustPrompt.value != null) adjustPrompt.value = null
                    continue
                }
                val w = workouts.value.firstOrNull { it.id == activeId.value } ?: continue
                if (w.mode != WorkoutMode.STEPS || !w.video.active) continue
                val ev = adjustEvents.value
                if (ev.isEmpty()) continue
                val idx = ev.indexAt(videoPosSec)
                val stepNow = runner.progress.value.stepIndex
                val key = idx * 1000 + stepNow
                if (key == lastAdjustIdx) continue
                lastAdjustIdx = key
                val e0 = ev.getOrNull(idx)
                val e = if (e0 != null && e0.sec >= stepStartSec(w, stepNow)) e0 else null
                runner.setOffsets(e?.speedOff ?: 0.0, e?.inclineOff ?: 0.0)
                if (e != null) showAdjustNote("Correzione registrata: ${adjustText(e.speedOff, e.inclineOff)}")
            }
        }

        runner.onManualChange = { onManualAdjust() }
        // Cambi fatti dalla console del tapis: contano come correzioni manuali (domanda Registrare? Si / No)
        viewModelScope.launch {
            ble.consoleChange.collect { c ->
                val p = runner.progress.value
                if (p.running && !p.paused) {
                    runner.onConsoleChange(c.speedKmh, c.inclinePct)
                    onManualAdjust()
                } else if (routeRunning.value && !routePaused.value) {
                    // percorso con video senza step: il valore della consolle diventa il target e viene registrato
                    val w = workouts.value.firstOrNull { it.id == activeId.value }
                    if (w != null && w.mode == WorkoutMode.ROUTE) {
                        c.speedKmh?.let {
                            routeSpeed.value = ((it * 10).roundToInt() / 10.0).coerceIn(1.0, maxSpeed.value)
                            lastProfileSpeed = routeSpeed.value
                            speedSlewing = false
                            speedRampJob?.cancel()
                            speedActual = routeSpeed.value
                        }
                        c.inclinePct?.let {
                            routeIncline.value = roundIncline(it).coerceIn(0.0, maxIncline.value)
                            lastProfileIncline = routeIncline.value
                        }
                        autoRecordRoutePoint()
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- correzioni registrate per allenamento + video
    val adjustEvents = MutableStateFlow<List<AdjustEvent>>(emptyList())
    val adjustPrompt = MutableStateFlow<AdjustPrompt?>(null)
    val adjustNote = MutableStateFlow("")
    private var lastAdjustIdx = -1
    private var promptJob: Job? = null
    private var noteJob: Job? = null

    private fun showAdjustNote(text: String) {
        adjustNote.value = text
        noteJob?.cancel()
        noteJob = viewModelScope.launch { delay(5000); adjustNote.value = "" }
    }

    /** Secondo del video in cui inizia lo step indicato (il video e' allineato agli step). */
    private fun stepStartSec(w: Workout, idx: Int): Int =
        w.flatSteps().take(idx).sumOf { it.durationSec }

    /** Carica le correzioni salvate per l'allenamento + video indicati (vuote se non c'e' un video). */
    fun refreshAdjust(w: Workout?) {
        adjustEvents.value = if (w == null || !w.video.active) emptyList() else adjustStore.load(adjustKey(w))
    }

    fun clearAdjust(w: Workout) {
        adjustStore.save(adjustKey(w), emptyList())
        adjustEvents.value = emptyList()
        adjustPrompt.value = null
        lastAdjustIdx = -1
    }

    /** Dopo una correzione manuale (con video) aspetta che finisci di toccare, poi chiede "Registrare? Si / No". */
    private fun onManualAdjust() {
        val w = workouts.value.firstOrNull { it.id == activeId.value } ?: return
        if (w.mode != WorkoutMode.STEPS || !w.video.active || !runner.progress.value.running) return
        promptJob?.cancel()
        adjustPrompt.value = null
        promptJob = viewModelScope.launch {
            delay(2500)
            val sec = videoPosSec.roundToInt().coerceAtLeast(0)
            val near = adjustEvents.value.any { abs(it.sec - sec) <= 3 }
            adjustPrompt.value = AdjustPrompt(sec, runner.speedOffset, runner.inclineOffset, near)
            delay(25000)   // senza risposta la domanda sparisce e non registra nulla
            adjustPrompt.value = null
        }
    }

    fun answerAdjust(save: Boolean) {
        promptJob?.cancel()
        val p = adjustPrompt.value ?: return
        adjustPrompt.value = null
        if (!save) return
        val w = workouts.value.firstOrNull { it.id == activeId.value } ?: return
        val list = (adjustEvents.value.filter { abs(it.sec - p.sec) > 3 } + AdjustEvent(p.sec, p.speedOff, p.inclineOff))
            .sortedBy { it.sec }
        adjustStore.save(adjustKey(w), list)
        adjustEvents.value = list
        lastAdjustIdx = list.indexAt(videoPosSec) * 1000 + runner.progress.value.stepIndex
        showAdjustNote("Registrato dal minuto ${mmss(p.sec)}: ${adjustText(p.speedOff, p.inclineOff)}")
    }

    // Percorso virtuale: velocita' libera, pendenza guidata dal video
    val routeRunning = MutableStateFlow(false)
    val routeAsk = MutableStateFlow(0)      // cresce a ogni cambio manuale/vocale/consolle nel percorso: chiede "Registrare punto?"
    val routePaused = MutableStateFlow(false)
    val routeSpeed = MutableStateFlow(3.0)
    val routeIncline = MutableStateFlow(0.0)
    val routeMessage = MutableStateFlow("")
    val videoPos = MutableStateFlow(0.0)            // posizione del video (s), per la visualizzazione
    @Volatile var videoPosSec = 0.0
    val videoSeek = MutableStateFlow(SeekReq())      // richiesta di spostare il video (salto di step)
    val videoDur = MutableStateFlow(0.0)            // durata del video (s), per la visualizzazione
    @Volatile var videoDurSec = 0.0                 // durata del video (0 = sconosciuta), per il giro virtuale
        set(v) { field = v; videoDur.value = v }
    @Volatile private var lastPlayerReportMs = 0L   // ultima volta che il lettore ha riportato la posizione
    private var routeJob: Job? = null
    private var speedRampJob: Job? = null   // salita graduale della velocita' del percorso
    private var speedActual = 0.0           // velocita' effettivamente inviata al tapis
    private var lastProfileIncline: Double? = null
    private var lastInclineSentMs = 0L
    private var lastProfileSpeed: Double? = null   // ultima velocita' obiettivo dal profilo
    private var speedSlewing = false               // true finche' la velocita' non ha raggiunto l'obiettivo
    private var lastSpeedSentMs = 0L

    // ---------------------------------------------------------------- allenamenti
    private fun saveWorkouts() = store.saveWorkouts(workouts.value)

    private fun updateWorkout(id: Long, f: (Workout) -> Workout) {
        workouts.update { l -> l.map { if (it.id == id) f(it) else it } }
        saveWorkouts()
    }

    fun editWorkout(f: (Workout) -> Workout) {
        editingId.value?.let { updateWorkout(it, f) }
    }

    fun newWorkout() {
        val w = Workout(
            name = "Nuovo allenamento",
            blocks = listOf(
                Block(name = "Blocco 1", steps = listOf(Step(durationSec = 300, speedKmh = 4.0, inclinePct = 0.0))),
            ),
        )
        workouts.update { it + w }
        saveWorkouts()
        editingId.value = w.id
    }

    /** Importa un allenamento dal JSON del Treadmill Workout Planner. Restituisce il messaggio da mostrare. */
    fun importWorkout(text: String): String {
        val r = parsePlannerWorkout(text)
        val w = r.workout ?: return r.message
        workouts.update { it + w }
        saveWorkouts()
        return r.message
    }

    fun duplicateWorkout(id: Long) {
        val w = workouts.value.firstOrNull { it.id == id } ?: return
        val copy = w.copy(id = newStepId(), name = w.name + " (copia)", blocks = w.blocks.map { it.freshIds() })
        workouts.update { it + copy }
        saveWorkouts()
    }

    fun deleteWorkout(id: Long) {
        workouts.update { l -> l.filterNot { it.id == id } }
        saveWorkouts()
        if (editingId.value == id) editingId.value = null
    }

    fun addBlock() = editWorkout { w ->
        w.copy(
            blocks = w.blocks + Block(
                name = "Blocco ${w.blocks.size + 1}",
                steps = listOf(Step(durationSec = 120, speedKmh = 4.0, inclinePct = 0.0)),
            ),
        )
    }

    fun updateBlock(b: Block) = editWorkout { w ->
        w.copy(blocks = w.blocks.map { if (it.id == b.id) b else it })
    }

    fun removeBlock(id: Long) = editWorkout { w -> w.copy(blocks = w.blocks.filterNot { it.id == id }) }

    fun setVideo(v: VideoRef) = editWorkout { it.copy(video = v) }

    fun setMode(m: WorkoutMode) = editWorkout { it.copy(mode = m) }

    fun addRoutePoint() = editWorkout { w ->
        val last = w.route.maxByOrNull { it.videoSec }
        w.copy(
            route = w.route + RoutePoint(
                videoSec = (last?.videoSec ?: -60) + 60,
                inclinePct = last?.inclinePct ?: 0.0,
                speedKmh = last?.speedKmh,
            ),
        )
    }

    fun updateRoutePoint(p: RoutePoint) = editWorkout { w ->
        w.copy(route = w.route.map { if (it.id == p.id) p else it })
    }

    fun setWorkoutMusic(id: Long, uris: List<String>) = updateWorkout(id) { it.copy(music = uris) }

    fun removeRoutePoint(id: Long) = editWorkout { w -> w.copy(route = w.route.filterNot { it.id == id }) }

    fun clearRoute(id: Long) = updateWorkout(id) { w -> w.copy(route = emptyList()) }

    /** Salva (o sostituisce, entro 2 s) un punto del profilo alla posizione corrente del video. */
    fun recordRoutePoint(id: Long, sec: Double, incline: Double, speed: Double) =
        updateWorkout(id) { w ->
            val s = sec.roundToInt().coerceAtLeast(0)
            // un nuovo punto cancella tutti i punti successivi (fino a nuovo ordine)
            val others = w.route.filter { it.videoSec < s - 2 }
            w.copy(route = (others + RoutePoint(videoSec = s, inclinePct = incline, speedKmh = speed)).sortedBy { it.videoSec })
        }

    fun setVideoRef(id: Long, ref: Double) =
        updateWorkout(id) { it.copy(video = it.video.copy(refSpeedKmh = ref.coerceIn(1.0, 30.0))) }

    // ---------------------------------------------------------------- libreria blocchi
    fun saveBlockToLibrary(b: Block) {
        blockLibrary.update { it + b.freshIds() }
        store.saveBlockLibrary(blockLibrary.value)
    }

    fun insertFromLibrary(index: Int) {
        val b = blockLibrary.value.getOrNull(index) ?: return
        editWorkout { w -> w.copy(blocks = w.blocks + b.freshIds()) }
    }

    fun deleteFromLibrary(index: Int) {
        blockLibrary.update { l -> l.filterIndexed { i, _ -> i != index } }
        store.saveBlockLibrary(blockLibrary.value)
    }

    // ---------------------------------------------------------------- esecuzione
    /** Step da cui partire (scelto nella scheda In corso prima di premere Avvia). */
    val startStep = MutableStateFlow(0)

    /** Durante l'allenamento salta subito allo step; da fermo sceglie lo step di partenza. */
    fun selectStep(index: Int) {
        val p = runner.progress.value
        if (p.running) {
            seekVideoForStepJump(p, index)
            runner.jumpTo(index)
        } else {
            startStep.value = index
        }
    }

    /** Il video avanza (o torna indietro) dello stesso tempo di cui l'allenamento salta in avanti (o indietro). */
    private fun seekVideoForStepJump(p: WorkoutRunner.Progress, target: Int) {
        val w = workouts.value.firstOrNull { it.id == activeId.value } ?: return
        if (!w.video.active || w.video.type == VideoType.ANIMATION) return
        val steps = w.flatSteps()
        if (p.stepIndex !in steps.indices || target !in steps.indices) return
        val now = steps.take(p.stepIndex).sumOf { it.durationSec } +
            (steps[p.stepIndex].durationSec - p.stepRemainingSec)
        val tgt = steps.take(target).sumOf { it.durationSec }
        val delta = tgt - now
        if (delta == 0) return
        var pos = videoPosSec + delta
        val dur = videoDurSec
        pos = if (dur > 1.0) pos.coerceIn(0.0, dur - 1.0) else pos.coerceAtLeast(0.0)
        videoPosSec = pos
        videoPos.value = pos
        videoSeek.value = SeekReq(videoSeek.value.id + 1, pos)
    }

    /** Cambia a ogni avvio di allenamento: le animazioni ripartono da zero. */
    val sessionId = MutableStateFlow(0L)

    fun startWorkout(id: Long, fromStep: Int = 0) {
        if (runner.progress.value.running || routeRunning.value) return

        val w = workouts.value.firstOrNull { it.id == id } ?: return
        if (w.music.isNotEmpty()) music.setPlaylist(w.music)   // brani del singolo allenamento
        if (w.mode == WorkoutMode.ROUTE) {
            startRoute(id)
        } else {
            activeId.value = id
            sessionId.value = System.currentTimeMillis()
            refreshAdjust(w)
            lastAdjustIdx = -1
            adjustPrompt.value = null
            resetVideoPosition()
            // Partenza da uno step intermedio: il video parte dal punto corrispondente (stesso tempo dell'allenamento)
            if (fromStep > 0 && w.video.active && w.video.type != VideoType.ANIMATION) {
                val skip = alignStepsToVideo(w).take(fromStep).sumOf { it.durationSec }.toDouble()
                if (skip > 0.0) {
                    videoPosSec = skip
                    videoPos.value = skip
                    videoSeek.value = SeekReq(videoSeek.value.id + 1, skip)
                }
            }
            savedSpeedOffset = 0.0
            savedInclineOffset = 0.0
            val steps = alignStepsToVideo(w)
            runner.start(steps, maxSpeed.value, maxIncline.value, fromStep)
            startStep.value = 0
        }
    }

    /** Messaggio sull'allineamento video-allenamento, mostrato a schermo intero. */
    val alignNote = MutableStateFlow<String?>(null)

    /** Durata del video locale in secondi, letta dai metadati del file (null se non disponibile). */
    private fun videoDurationSec(source: String): Int? {
        val r = android.media.MediaMetadataRetriever()
        return try {
            if (source.startsWith("/")) r.setDataSource(source)
            else r.setDataSource(getApplication(), android.net.Uri.parse(source))
            r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.let { (it / 1000L).toInt() }
        } catch (e: Exception) {
            null
        } finally {
            r.release()
        }
    }

    /** Con un video locale, gli step vengono scalati perche' la somma coincida con la durata del video. */
    private fun alignStepsToVideo(w: Workout): List<Step> {
        val base = w.flatSteps()
        if (w.video.type != VideoType.LOCAL || w.video.source.isBlank()) {
            alignNote.value = null
            return base
        }
        val dur = videoDurationSec(w.video.source)
        if (dur == null) {
            alignNote.value = "Durata video non letta: allenamento non allineato"
            return base
        }
        alignNote.value = "Video ${dur / 60} min ${dur % 60} s: allenamento allineato"
        // allenamento senza step: un unico step della durata del video, alla velocita' di riferimento del video
        if (base.isEmpty()) {
            return if (dur > 0) listOf(Step(durationSec = dur, speedKmh = w.video.refSpeedKmh, inclinePct = 0.0)) else base
        }
        val total = base.sumOf { it.durationSec }
        if (total <= 0 || dur <= 0 || kotlin.math.abs(dur - total) < 5) return base
        val k = dur.toDouble() / total
        return base.map { it.copy(durationSec = kotlin.math.max(1, (it.durationSec * k).roundToInt())) }
    }

    // correzioni manuali durante un allenamento a intervalli
    private var savedSpeedOffset = 0.0
    private var savedInclineOffset = 0.0

    fun adjustIntervalSpeed(delta: Double) { runner.adjustSpeed(delta); onManualAdjust() }
    /** Velocità assoluta in km/h (comando vocale "velocità 4 punto 1"). */
    fun setIntervalSpeed(target: Double) { runner.setSpeedAbs(target); onManualAdjust() }
    fun routeSetSpeed(target: Double) {
        routeSpeed.value = ((target * 10).roundToInt() / 10.0).coerceIn(1.0, maxSpeed.value)
        pushRouteSpeed()
        autoRecordRoutePoint()
    }
    fun adjustIntervalIncline(delta: Double) { runner.adjustIncline(delta); onManualAdjust() }

    /**
     * Scrive nell'allenamento le correzioni fatte a mano: somma la differenza a ogni step (nei limiti impostati).
     * La sessione in corso passa subito ai valori corretti (senza sommarli); una seconda pressione salva solo le nuove correzioni.
     */
    fun saveIntervalOffsets(id: Long) {
        val ds = runner.speedOffset - savedSpeedOffset
        val di = runner.inclineOffset - savedInclineOffset
        if (ds == 0.0 && di == 0.0) return
        val maxS = maxSpeed.value
        val maxI = maxIncline.value
        updateWorkout(id) { w ->
            w.copy(blocks = w.blocks.map { b ->
                b.copy(steps = b.steps.map { st ->
                    st.copy(
                        speedKmh = ((st.speedKmh + ds).coerceIn(1.0, maxS) * 10).roundToInt() / 10.0,
                        inclinePct = roundIncline((st.inclinePct + di).coerceIn(0.0, maxI)),
                    )
                })
            })
        }
        runner.commitOffsets(ds, di)
        savedSpeedOffset = 0.0
        savedInclineOffset = 0.0
    }

    private fun resetVideoPosition() {
        videoPosSec = 0.0
        videoPos.value = 0.0
        videoDurSec = 0.0
        lastPlayerReportMs = 0L
    }

    // ---------------------------------------------------------------- percorso virtuale
    fun startRoute(id: Long) {
        alignNote.value = "Percorso: segue la posizione del video"
        if (routeJob?.isActive == true || runner.progress.value.running) return
        val w = workouts.value.firstOrNull { it.id == id } ?: return
        if (w.music.isNotEmpty()) music.setPlaylist(w.music)   // brani del singolo allenamento
        activeId.value = id
        resetVideoPosition()
        lastProfileIncline = null
        lastProfileSpeed = null
        speedSlewing = false
        lastSpeedSentMs = SystemClock.elapsedRealtime()
        routeSpeed.value = routeSpeed.value.coerceIn(1.0, maxSpeed.value)
        w.route.speedAt(0.0)?.let { v0 ->
            val c = ((v0 * 10).roundToInt() / 10.0).coerceIn(1.0, maxSpeed.value)
            routeSpeed.value = c
            lastProfileSpeed = c
        }
        routeMessage.value = "Avvio..."
        routePaused.value = false
        routeRunning.value = true
        speedActual = routeSpeed.value
        routeJob = viewModelScope.launch {
            ble.requestControl()
            ble.start()
            ble.awaitBeltMoving()
            val prof = w.route.inclineAt(0.0)
            val inc0 = roundIncline(prof ?: routeIncline.value).coerceIn(0.0, maxIncline.value)
            routeIncline.value = inc0
            if (prof != null) lastProfileIncline = inc0
            lastInclineSentMs = SystemClock.elapsedRealtime()
            ble.setSpeed(routeSpeed.value)
            ble.setIncline(inc0)
            routeMessage.value = ""
            var stoppedTicks = 0
            var movingTicks = 0
            var pausedExternally = false
            while (ble.connected.value) {
                delay(1000)
                val sp = ble.live.value.speedKmh
                if (!routePaused.value) {
                    pausedExternally = false
                    // nastro fermato dalla console o dalla chiave: il percorso si mette in pausa da solo
                    if (sp != null && sp < 0.3) stoppedTicks++ else stoppedTicks = 0
                    if (stoppedTicks >= 3) {
                        stoppedTicks = 0
                        pausedExternally = true
                        ble.clearWanted()
                        routePaused.value = true
                    }
                } else if (pausedExternally) {
                    // il nastro riparte (START della console...): riprendo rimandando velocita' e pendenza
                    if (sp != null && sp >= 0.5) movingTicks++ else movingTicks = 0
                    if (movingTicks >= 2) {
                        movingTicks = 0
                        pausedExternally = false
                        routePaused.value = false
                        ble.requestControl()
                        delay(500)
                        ble.setSpeed(routeSpeed.value)
                        ble.setIncline(routeIncline.value)
                    }
                } else {
                    movingTicks = 0
                }
            }
            routeRunning.value = false
            routeMessage.value = "Connessione persa! Il tapis roulant mantiene l'ultima velocita': " +
                "fermalo con la chiave di sicurezza."
        }
    }

    fun stopRoute() {
        val was = routeRunning.value
        routeJob?.cancel()
        routeJob = null
        speedRampJob?.cancel()
        routeRunning.value = false
        routePaused.value = false
        if (was) ble.stop()
        routeMessage.value = "Fermato"
    }

    /** Porta la velocita' del percorso verso quella scelta: a scatti di 0,2 km/h ogni 3 s se la transizione graduale e' attiva. */
    private fun pushRouteSpeed() {
        if (!routeRunning.value || routePaused.value) return
        if (!rampOn.value) {
            speedRampJob?.cancel()
            speedActual = routeSpeed.value
            ble.setSpeed(routeSpeed.value)
            return
        }
        if (speedRampJob?.isActive == true) return   // il ciclo segue gia' la velocita' scelta
        speedRampJob = viewModelScope.launch {
            while (routeRunning.value && !routePaused.value) {
                val goal = routeSpeed.value
                val diff = goal - speedActual
                if (abs(diff) < 0.05) { speedActual = goal; ble.setSpeed(goal); break }
                speedActual = ((speedActual + diff.coerceIn(-0.2, 0.2)) * 10).roundToInt() / 10.0
                ble.setSpeed(speedActual)
                delay(3000)
            }
        }
    }

    /** Ripartenza dopo pausa: da 1 km/h e salita graduale (se la transizione graduale e' attiva). */
    private suspend fun resumeRouteRamp() {
        speedRampJob?.cancel()
        if (!rampOn.value) { speedActual = routeSpeed.value; ble.setSpeed(routeSpeed.value); return }
        speedActual = 1.0
        ble.setSpeed(1.0)
        pushRouteSpeed()
    }

    fun routePauseResume() {
        if (!routeRunning.value) return
        if (!routePaused.value) {
            routePaused.value = true
            ble.pause()
        } else {
            routePaused.value = false
            viewModelScope.launch {
                ble.start()
                ble.awaitBeltMoving()
                resumeRouteRamp()
                ble.setIncline(routeIncline.value)
            }
        }
    }

    fun routeAdjustSpeed(delta: Double) {
        val v = ((routeSpeed.value + delta) * 10).roundToInt() / 10.0
        routeSpeed.value = v.coerceIn(1.0, maxSpeed.value)
        pushRouteSpeed()
        autoRecordRoutePoint()
    }

    /**
     * Durante un percorso col video, ogni correzione manuale viene registrata come punto del profilo alla
     * posizione corrente: cosi' non viene piu' sovrascritta dal profilo e resta per i giri successivi.
     */
    private fun autoRecordRoutePoint() {
        if (!routeRunning.value || routePaused.value) return
        val id = activeId.value ?: return
        val w = workouts.value.firstOrNull { it.id == id } ?: return
        if (w.mode != WorkoutMode.ROUTE || !w.video.active) return
        routeAsk.value++
        recordRoutePoint(id, videoPosSec, routeIncline.value, routeSpeed.value)
    }

    /** Correzione manuale: vale fino al prossimo cambio di pendenza previsto dal profilo. */
    fun routeAdjustIncline(delta: Double) {
        routeIncline.value = (routeIncline.value + delta).coerceIn(0.0, maxIncline.value)
        lastInclineSentMs = SystemClock.elapsedRealtime()
        if (routeRunning.value && !routePaused.value) ble.setIncline(routeIncline.value)
        autoRecordRoutePoint()
    }

    /** Chiamata dal lettore video (circa 2 volte al secondo) con la posizione in secondi. */
    fun onVideoPosition(sec: Double) {
        lastPlayerReportMs = SystemClock.elapsedRealtime()
        applyVideoPosition(sec)
    }

    private fun applyVideoPosition(sec: Double) {
        videoPosSec = sec
        videoPos.value = sec
        if (!routeRunning.value || routePaused.value) return
        val w = workouts.value.firstOrNull { it.id == activeId.value } ?: return
        if (w.mode != WorkoutMode.ROUTE) return
        val now = SystemClock.elapsedRealtime()

        // Velocita' dal profilo (se i punti la prevedono): al massimo 0,3 km/h ogni 2 s, mai oltre il limite
        w.route.speedAt(sec)?.let { raw ->
            val tgt = ((raw * 10).roundToInt() / 10.0).coerceIn(1.0, maxSpeed.value)
            if ((tgt != lastProfileSpeed || speedSlewing) && now - lastSpeedSentMs >= 2000) {
                val cur = routeSpeed.value
                val next = (((cur + (tgt - cur).coerceIn(-0.3, 0.3)) * 10).roundToInt() / 10.0)
                    .coerceIn(1.0, maxSpeed.value)
                lastProfileSpeed = tgt
                speedSlewing = next != tgt
                lastSpeedSentMs = now
                if (next != cur) {
                    routeSpeed.value = next
                    speedRampJob?.cancel()
                    speedActual = next
                    ble.setSpeed(next)
                }
            }
        }

        // Pendenza dal profilo
        val target = w.route.inclineAt(sec)
            ?.let { roundIncline(it).coerceIn(0.0, maxIncline.value) } ?: return
        if (target == lastProfileIncline) return
        if (now - lastInclineSentMs < 2000) return
        lastProfileIncline = target
        lastInclineSentMs = now
        routeIncline.value = target
        ble.setIncline(target)
    }

    fun setMaxSpeed(v: Double) {
        val c = v.coerceIn(3.0, 15.0)
        maxSpeed.value = c
        ble.speedLimit = c
        store.saveMaxSpeed(c)
    }

    fun setMaxIncline(v: Double) {
        val c = v.coerceIn(0.0, 15.0)
        maxIncline.value = c
        ble.inclineLimit = c
        store.saveMaxIncline(c)
    }

    // ---------------------------------------------------------------- controllo manuale
    fun manualStart() {
        viewModelScope.launch {
            ble.requestControl()
            ble.start()
            ble.awaitBeltMoving()
            ble.setSpeed(manualSpeed.value)
            ble.setIncline(manualIncline.value)
        }
    }

    fun manualStop() = ble.stop()

    fun adjustSpeed(delta: Double) {
        val v = ((manualSpeed.value + delta) * 10).roundToInt() / 10.0
        manualSpeed.value = v.coerceIn(1.0, maxSpeed.value)
        ble.setSpeed(manualSpeed.value)
    }

    fun adjustIncline(delta: Double) {
        manualIncline.value = (manualIncline.value + delta).coerceIn(0.0, maxIncline.value)
        ble.setIncline(manualIncline.value)
    }

    /** Tiene il servizio in primo piano (connessione al tapis) finche' un allenamento o un percorso e' in corso. */
    init {
        viewModelScope.launch {
            combine(runner.progress, routeRunning) { p, r -> p.running || r }
                .distinctUntilChanged()
                .collect { on ->
                    if (on) WorkoutService.start(getApplication()) else WorkoutService.stop(getApplication())
                }
        }
    }

    override fun onCleared() {
        music.release()
        ble.disconnect()
    }
}
