package com.example.tapiscontrol

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun newStepId(): Long = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE)

data class Step(
    val id: Long = newStepId(),
    val durationSec: Int,
    val speedKmh: Double,
    val inclinePct: Double,
)

/** Gruppo di step da ripetere `repeat` volte. */
data class Block(
    val id: Long = newStepId(),
    val name: String = "Blocco",
    val repeat: Int = 1,
    val steps: List<Step>,
)

/** La pendenza di questo tapis roulant cambia di 1 % per volta (console, manubrio e comandi Bluetooth). */
const val INCLINE_STEP = 1.0
fun roundIncline(x: Double): Double = (x / INCLINE_STEP).roundToInt() * INCLINE_STEP

enum class VideoType { NONE, LOCAL, YOUTUBE, ANIMATION }

/** Luce della foto originale: serve alla luce automatica per sapere quanto scurire o scaldare. */
enum class SceneLight { DAY, DUSK, NIGHT }

/**
 * Scenario fotografico dell'animazione. (vpX, vpY) = punto di fuga del sentiero nella foto (0..1);
 * focus = quale parte della foto resta visibile sugli schermi larghi (0 = in alto, 1 = in basso).
 * Parametri di profondita' per il movimento reale: xs = distanza (m) delle "pareti" laterali (alberi, filari,
 * rocce; 0 = solo il terreno si muove), skyY = fino a che altezza (0..1) il cielo resta fermo,
 * z0 = distanza (m) del punto piu' basso dello schermo (piu' grande = movimento piu' dolce).
 * Le voci AUTO_* scelgono da sole la scena in base alla pendenza (vedi resolveScene).
 */
enum class SceneTheme(
    val label: String, val res: Int, val vpX: Float, val vpY: Float, val focus: Float,
    val xs: Float = 0f, val skyY: Float = 0f, val z0: Float = 2.5f,
    val light: SceneLight = SceneLight.DAY,
    val proc: ProcTheme? = null,   // non null = scena disegnata (ProcRoute), altrimenti foto
) {
    COLLINA_FIORITA("Collina fiorita (giorno)", R.drawable.bg_collina_0_giorno, 0.50f, 0.12f, 0.13f, 0f, 0f, 4.0f),
    COLLINA_TRAMONTO("Collina al tramonto", R.drawable.bg_collina_tramonto_gold, 0.50f, 0.09f, 0.07f, 0f, 0f, 3.5f, light = SceneLight.DUSK),
    BOSCO_NEBBIA("Bosco con nebbia (giorno)", R.drawable.bg_bosco_3_giorno, 0.50f, 0.50f, 0.50f, 3.0f, 0f, 5.0f),
    BOSCO_TRAMONTO("Bosco al tramonto", R.drawable.bg_bosco_3_tramonto, 0.55f, 0.45f, 0.50f, 3.0f, 0f, 3.0f, light = SceneLight.DUSK),
    MONTAGNA_SENTIERO("Montagna: sentiero", R.drawable.bg_montagna_9_drammatica, 0.52f, 0.30f, 0.30f, 8.0f, 0.18f),
    MONTAGNA_CRESTA("Montagna: cresta", R.drawable.bg_montagna_12_estremo, 0.50f, 0.20f, 0.20f, 8.0f, 0.12f),
    LAGO_GIORNO("Lungolago (giorno)", R.drawable.bg_lago_6_giorno, 0.47f, 0.22f, 0.16f, 3.0f, 0.25f, 3.5f, light = SceneLight.DUSK),
    LAGO_NOTTE("Lago di notte con barca", R.drawable.bg_lago_sera_stellato, 0.55f, 0.40f, 0.45f, 0f, 0f, 9.0f, light = SceneLight.NIGHT),

    // scenari "automatici": la scena cambia (con dissolvenza) in base alla pendenza reale
    AUTO_COLLINA("Automatico: collina (fiorita → tramonto sopra il 3 %)", R.drawable.bg_collina_0_giorno, 0.50f, 0.12f, 0.13f, 0f, 0f, 4.0f),
    AUTO_BOSCO("Automatico: bosco (nebbia → tramonto sopra il 5 %)", R.drawable.bg_bosco_3_giorno, 0.50f, 0.50f, 0.50f, 3.0f, 0f, 5.0f),
    AUTO_MONTAGNA("Automatico: montagna (sentiero → cresta sopra il 10 %)", R.drawable.bg_montagna_9_drammatica, 0.52f, 0.30f, 0.30f, 8.0f, 0.18f),
    PROC_COLLINA("Disegnata: collina e prati", R.drawable.bg_collina_0_giorno, 0.50f, 0.12f, 0.13f, proc = ProcTheme.COLLINA),
    PROC_MONTAGNA("Disegnata: montagna", R.drawable.bg_montagna_9_drammatica, 0.52f, 0.30f, 0.30f, proc = ProcTheme.MONTAGNA),
    PROC_BOSCO("Disegnata: bosco d'autunno", R.drawable.bg_bosco_3_giorno, 0.50f, 0.50f, 0.50f, proc = ProcTheme.BOSCO),
    PROC_LAGO("Disegnata: lago e mare", R.drawable.bg_lago_6_giorno, 0.47f, 0.22f, 0.16f, proc = ProcTheme.ACQUA),

    AUTO_LAGO("Automatico: lago (giorno → notte sopra il 6 %)", R.drawable.bg_lago_6_giorno, 0.47f, 0.22f, 0.16f, 3.0f, 0.25f, 3.5f, light = SceneLight.DUSK),
}

private const val AUTO_HYST = 0.7f   // isteresi (in % di pendenza) per non far "ballare" la scena

private fun pickByIncline(incl: Float, thr: Float, lo: SceneTheme, hi: SceneTheme, cur: SceneTheme): SceneTheme = when {
    cur == lo && incl > thr + AUTO_HYST -> hi
    cur == hi && incl < thr - AUTO_HYST -> lo
    cur == lo || cur == hi -> cur
    else -> if (incl < thr) lo else hi
}

/** Scena effettivamente mostrata: per gli scenari normali e' la stessa, per quelli AUTO_* dipende dalla pendenza. */
fun resolveScene(sc: SceneTheme, inclinePct: Float, current: SceneTheme): SceneTheme = when (sc) {
    SceneTheme.AUTO_COLLINA -> pickByIncline(inclinePct, 3f, SceneTheme.COLLINA_FIORITA, SceneTheme.COLLINA_TRAMONTO, current)
    SceneTheme.AUTO_BOSCO -> pickByIncline(inclinePct, 5f, SceneTheme.BOSCO_NEBBIA, SceneTheme.BOSCO_TRAMONTO, current)
    SceneTheme.AUTO_MONTAGNA -> pickByIncline(inclinePct, 10f, SceneTheme.MONTAGNA_SENTIERO, SceneTheme.MONTAGNA_CRESTA, current)
    SceneTheme.AUTO_LAGO -> pickByIncline(inclinePct, 6f, SceneTheme.LAGO_GIORNO, SceneTheme.LAGO_NOTTE, current)
    else -> sc
}

private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
    try { enumValueOf<T>(name ?: "") } catch (_: Exception) { default }

/** STEPS = allenamento a intervalli; ROUTE = percorso virtuale (pendenza guidata dal video, velocita' libera). */
enum class WorkoutMode { STEPS, ROUTE }

/** Punto del profilo di pendenza: da `videoSec` del video in poi la pendenza tende a `inclinePct`. */
data class RoutePoint(
    val id: Long = newStepId(),
    val videoSec: Int,
    val inclinePct: Double,
    val speedKmh: Double? = null,   // opzionale: se assente la velocita' resta a controllo manuale
)

/** Pendenza (%) alla posizione `sec` del video: interpolazione lineare tra i punti, costante prima/dopo. */
fun List<RoutePoint>.inclineAt(sec: Double): Double? {
    if (isEmpty()) return null
    val p = sortedBy { it.videoSec }
    if (sec <= p.first().videoSec) return p.first().inclinePct
    if (sec >= p.last().videoSec) return p.last().inclinePct
    val i = p.indexOfLast { it.videoSec <= sec }
    val a = p[i]
    val b = p[i + 1]
    val span = (b.videoSec - a.videoSec).toDouble()
    return a.inclinePct + (b.inclinePct - a.inclinePct) * ((sec - a.videoSec) / span)
}

/** Velocita' (km/h) alla posizione `sec` del video: interpolazione tra i punti che hanno una velocita'. */
fun List<RoutePoint>.speedAt(sec: Double): Double? {
    val p = filter { it.speedKmh != null }.sortedBy { it.videoSec }
    if (p.isEmpty()) return null
    if (sec <= p.first().videoSec) return p.first().speedKmh
    if (sec >= p.last().videoSec) return p.last().speedKmh
    val i = p.indexOfLast { it.videoSec <= sec }
    val a = p[i]
    val b = p[i + 1]
    val span = (b.videoSec - a.videoSec).toDouble()
    return a.speedKmh!! + (b.speedKmh!! - a.speedKmh!!) * ((sec - a.videoSec) / span)
}

/** Video collegato a un allenamento. refSpeedKmh = velocita' a cui e' stato girato il video. */
data class VideoRef(
    val type: VideoType = VideoType.NONE,
    val source: String = "",
    val refSpeedKmh: Double = 5.0,
    val scene: SceneTheme = SceneTheme.AUTO_COLLINA,   // solo per l'animazione fotografica
)

/** C'e' un "video" da mostrare: un file/link oppure l'animazione (che non ha sorgente). */
val VideoRef.active: Boolean get() = type == VideoType.ANIMATION || source.isNotEmpty()

data class Workout(
    val id: Long = newStepId(),
    val name: String,
    val blocks: List<Block>,
    val video: VideoRef = VideoRef(),
    val mode: WorkoutMode = WorkoutMode.STEPS,
    val route: List<RoutePoint> = emptyList(),
)

fun Workout.flatSteps(): List<Step> =
    blocks.flatMap { b -> (1..max(1, b.repeat)).flatMap { b.steps } }

/** Nome del blocco a cui appartiene lo step (indice "piatto", ripetizioni comprese). */
fun Workout.blockNameAt(flat: Int): String {
    var i = 0
    for (b in blocks) {
        val n = b.steps.size * b.repeat
        if (flat < i + n) return b.name
        i += n
    }
    return ""
}

fun Workout.totalSec(): Int = flatSteps().sumOf { it.durationSec }

fun Block.freshIds(): Block = copy(id = newStepId(), steps = steps.map { it.copy(id = newStepId()) })

/** Salvataggio locale di allenamenti, libreria blocchi e limite di velocita'. */
class WorkoutStore(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("workouts", Context.MODE_PRIVATE)

    private fun stepToJson(s: Step) =
        JSONObject().put("d", s.durationSec).put("s", s.speedKmh).put("i", s.inclinePct)

    private fun stepFromJson(o: JSONObject) =
        Step(durationSec = o.getInt("d"), speedKmh = o.getDouble("s"), inclinePct = o.getDouble("i"))

    private fun blockToJson(b: Block) = JSONObject()
        .put("n", b.name)
        .put("r", b.repeat)
        .put("steps", JSONArray().also { a -> b.steps.forEach { a.put(stepToJson(it)) } })

    private fun blockFromJson(o: JSONObject): Block {
        val a = o.getJSONArray("steps")
        return Block(
            name = o.optString("n", "Blocco"),
            repeat = o.optInt("r", 1),
            steps = (0 until a.length()).map { stepFromJson(a.getJSONObject(it)) },
        )
    }

    private fun workoutToJson(w: Workout) = JSONObject()
        .put("id", w.id)
        .put("n", w.name)
        .put("b", JSONArray().also { a -> w.blocks.forEach { a.put(blockToJson(it)) } })
        .put("vt", w.video.type.name)
        .put("vs", w.video.source)
        .put("vr", w.video.refSpeedKmh)
        .put("sc", w.video.scene.name)
        .put("m", w.mode.name)
        .put("rt", JSONArray().also { a ->
            w.route.forEach { pt ->
                val o = JSONObject().put("t", pt.videoSec).put("i", pt.inclinePct)
                pt.speedKmh?.let { o.put("v", it) }
                a.put(o)
            }
        })

    private fun workoutFromJson(o: JSONObject): Workout {
        val a = o.getJSONArray("b")
        return Workout(
            id = o.getLong("id"),
            name = o.getString("n"),
            blocks = (0 until a.length()).map { blockFromJson(a.getJSONObject(it)) },
            video = VideoRef(
                type = VideoType.valueOf(o.optString("vt", "NONE")),
                source = o.optString("vs", ""),
                refSpeedKmh = o.optDouble("vr", 5.0),
                scene = enumOr(o.optString("sc", ""), SceneTheme.AUTO_COLLINA),
            ),
            mode = try {
                WorkoutMode.valueOf(o.optString("m", "STEPS"))
            } catch (e: Exception) {
                WorkoutMode.STEPS
            },
            route = o.optJSONArray("rt")?.let { a ->
                (0 until a.length()).map {
                    val r = a.getJSONObject(it)
                    RoutePoint(
                        videoSec = r.getInt("t"),
                        inclinePct = r.getDouble("i"),
                        speedKmh = if (r.has("v")) r.getDouble("v") else null,
                    )
                }
            } ?: emptyList(),
        )
    }

    fun loadWorkouts(): List<Workout> {
        val raw = prefs.getString("workouts", null) ?: return listOf(sample())
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { workoutFromJson(a.getJSONObject(it)) }
        } catch (e: Exception) {
            listOf(sample())
        }
    }

    fun saveWorkouts(list: List<Workout>) {
        val a = JSONArray()
        list.forEach { a.put(workoutToJson(it)) }
        prefs.edit().putString("workouts", a.toString()).apply()
    }

    fun loadBlockLibrary(): List<Block> {
        val raw = prefs.getString("blocklib", null) ?: return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { blockFromJson(a.getJSONObject(it)) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveBlockLibrary(list: List<Block>) {
        val a = JSONArray()
        list.forEach { a.put(blockToJson(it)) }
        prefs.edit().putString("blocklib", a.toString()).apply()
    }

    fun loadMaxSpeed(): Double = prefs.getFloat("max", 8f).toDouble()
    fun saveMaxSpeed(v: Double) = prefs.edit().putFloat("max", v.toFloat()).apply()

    fun loadManualVideo(): VideoRef = VideoRef(
        type = try { VideoType.valueOf(prefs.getString("mvt", "NONE") ?: "NONE") } catch (_: Exception) { VideoType.NONE },
        source = prefs.getString("mvs", "") ?: "",
        refSpeedKmh = prefs.getFloat("mvr", 5f).toDouble(),
        scene = enumOr(prefs.getString("mvsc", ""), SceneTheme.AUTO_COLLINA),
    )

    fun saveManualVideo(v: VideoRef) = prefs.edit()
        .putString("mvt", v.type.name).putString("mvs", v.source).putFloat("mvr", v.refSpeedKmh.toFloat())
        .putString("mvsc", v.scene.name).apply()

    fun loadMusic(): List<String> =
        (prefs.getString("music", "") ?: "").split("\n").filter { it.isNotBlank() }
    fun saveMusic(list: List<String>) = prefs.edit().putString("music", list.joinToString("\n")).apply()
    fun loadMusicVolume(): Float = prefs.getFloat("musicvol", 0.7f)
    fun saveMusicVolume(v: Float) = prefs.edit().putFloat("musicvol", v).apply()
    fun loadVideoMuted(): Boolean = prefs.getBoolean("vmuted", false)
    fun saveVideoMuted(v: Boolean) = prefs.edit().putBoolean("vmuted", v).apply()

    fun loadRampOn(): Boolean = prefs.getBoolean("rampon", true)
    fun saveRampOn(v: Boolean) = prefs.edit().putBoolean("rampon", v).apply()
    fun loadRamp(): Int = prefs.getInt("ramp", 15)
    fun saveRamp(v: Int) = prefs.edit().putInt("ramp", v).apply()

    fun loadAlertSound(): Boolean = prefs.getBoolean("alsound", true)
    fun saveAlertSound(v: Boolean) = prefs.edit().putBoolean("alsound", v).apply()
    fun loadAlertVisual(): Boolean = prefs.getBoolean("alvisual", true)
    fun saveAlertVisual(v: Boolean) = prefs.edit().putBoolean("alvisual", v).apply()
    fun loadAlertLead(): Int = prefs.getInt("allead", 5).let { if (it == 3 || it == 5) it else 5 }
    fun saveAlertLead(v: Int) = prefs.edit().putInt("allead", v).apply()

    fun loadMaxIncline(): Double = prefs.getFloat("maxinc", 8f).toDouble()
    fun saveMaxIncline(v: Double) = prefs.edit().putFloat("maxinc", v.toFloat()).apply()

    private fun sample() = Workout(
        name = "Camminata base",
        blocks = listOf(
            Block(name = "Riscaldamento", steps = listOf(Step(durationSec = 300, speedKmh = 4.0, inclinePct = 0.0))),
            Block(
                name = "Intervalli", repeat = 4,
                steps = listOf(
                    Step(durationSec = 120, speedKmh = 5.5, inclinePct = 2.0),
                    Step(durationSec = 60, speedKmh = 4.0, inclinePct = 0.0),
                ),
            ),
            Block(name = "Defaticamento", steps = listOf(Step(durationSec = 180, speedKmh = 3.5, inclinePct = 0.0))),
        ),
    )
}

private const val START_DELAY_MS = 4000L     // attesa dopo "Start" (molti tapis fanno un conto alla rovescia)
private const val COOLDOWN_SPEED = 2.0

/** Esegue in automatico la lista di step, con rampe graduali tra uno step e l'altro. */
class WorkoutRunner(private val ble: TreadmillBle, private val scope: CoroutineScope) {

    data class Progress(
        val running: Boolean = false,
        val paused: Boolean = false,
        val stepIndex: Int = -1,
        val stepCount: Int = 0,
        val stepRemainingSec: Int = 0,
        val totalRemainingSec: Int = 0,
        val elapsedSec: Int = 0,          // tempo reale trascorso (la pausa non conta)
        val message: String = "",
    )

    val progress = MutableStateFlow(Progress())

    /** Durata (s) della rampa all'inizio di ogni step (tranne il primo). */
    @Volatile var rampSec = 15

    private var job: Job? = null
    @Volatile private var paused = false
    @Volatile private var pausedExternally = false   // true = pausa rilevata dal nastro fermo (console/chiave), non dal pulsante
    @Volatile private var jumpTarget: Int? = null   // step (indice piatto) a cui saltare subito

    /** Salta subito allo step indicato (anche in pausa), senza attendere gli step intermedi. */
    fun jumpTo(index: Int) {
        if (job?.isActive == true) jumpTarget = index
    }

    // Correzioni manuali: si sommano a velocita' e pendenza di OGNI step da qui alla fine, cosi' non si perdono.
    @Volatile var speedOffset = 0.0
        private set
    @Volatile var inclineOffset = 0.0
        private set
    val speedOffsetFlow = MutableStateFlow(0.0)
    val inclineOffsetFlow = MutableStateFlow(0.0)

    /** Imposta direttamente le correzioni (usato quando scatta una correzione registrata per il video). */
    fun setOffsets(speed: Double, incline: Double) {
        speedOffset = round1(speed.coerceIn(-5.0, 5.0))
        inclineOffset = roundHalf(incline.coerceIn(-8.0, 8.0))
        speedOffsetFlow.value = speedOffset
        inclineOffsetFlow.value = inclineOffset
    }

    @Volatile private var curStep: Step? = null

    /** Avvisa l'interfaccia di un cambio fatto dal tapis (per la domanda Registrare? Si / No). */
    @Volatile var onManualChange: (() -> Unit)? = null

    /**
     * Il tapis e' stato regolato dalla sua console: la differenza fra il valore reale e quello dello step
     * diventa la correzione corrente (cosi' l'app non riporta indietro il cambio).
     */
    fun onConsoleChange(speed: Double?, incline: Double?) {
        val st = curStep ?: return
        if (speed != null) {
            speedOffset = round1((speed - st.speedKmh).coerceIn(-5.0, 5.0))
            speedOffsetFlow.value = speedOffset
        }
        if (incline != null) {
            inclineOffset = roundHalf((incline - st.inclinePct).coerceIn(-8.0, 8.0))
            inclineOffsetFlow.value = inclineOffset
        }
    }

    fun adjustSpeed(delta: Double) {
        speedOffset = round1((speedOffset + delta).coerceIn(-5.0, 5.0))
        speedOffsetFlow.value = speedOffset
    }

    fun adjustIncline(delta: Double) {
        inclineOffset = roundHalf((inclineOffset + delta).coerceIn(-8.0, 8.0))
        inclineOffsetFlow.value = inclineOffset
    }

    private fun round1(x: Double) = (x * 10).roundToInt() / 10.0
    private fun roundHalf(x: Double) = roundIncline(x)   // nome storico: ora arrotonda al passo del tapis (1 %)

    fun start(steps: List<Step>, maxSpeed: Double, maxIncline: Double, startIndex: Int = 0) {
        if (steps.isEmpty() || job?.isActive == true) return
        paused = false
        pausedExternally = false
        jumpTarget = null
        speedOffset = 0.0
        inclineOffset = 0.0
        speedOffsetFlow.value = 0.0
        inclineOffsetFlow.value = 0.0
        job = scope.launch { run(steps, maxSpeed, maxIncline, startIndex.coerceIn(0, steps.lastIndex)) }
    }

    fun pauseResume() {
        if (job?.isActive != true) return
        pausedExternally = false
        paused = !paused
        progress.update { it.copy(paused = paused) }
        if (paused) ble.pause()
    }

    fun stop() {
        val wasRunning = progress.value.running
        job?.cancel()
        job = null
        paused = false
        pausedExternally = false
        if (wasRunning) ble.stop()
        progress.value = Progress(message = "Fermato")
    }

    private suspend fun run(steps: List<Step>, maxSpeed: Double, maxIncline: Double, startIndex: Int) {
        val total = steps.sumOf { it.durationSec }
        var elapsedTotal = steps.take(startIndex).sumOf { it.durationSec }
        progress.value = Progress(
            running = true, stepCount = steps.size, totalRemainingSec = total - elapsedTotal, message = "Avvio...",
        )

        ble.requestControl()
        ble.start()
        ble.awaitBeltMoving()

        var prevSpeed = round1(min(steps[startIndex].speedKmh, maxSpeed))
        var prevInc = roundHalf(min(steps[startIndex].inclinePct, maxIncline))
        var sentSpeed: Double? = null
        var sentInc: Double? = null

        var realElapsed = 0
        // Il tempo si misura con l'orologio, non contando i giri del ciclo (ogni giro dura un po' piu' di 1 s
        // e l'app restava indietro rispetto al tapis).
        var lastTick = SystemClock.elapsedRealtime()
        var carryMs = 0L
        var mismatchTicks = 0   // secondi consecutivi in cui il tapis non fa quello che l'app ha comandato
        var lastCmdMs = 0L      // quando e' stato inviato l'ultimo comando di velocita' o pendenza
        var stoppedTicks = 0   // secondi consecutivi col nastro fermo mentre l'allenamento e' in corso
        var idx = startIndex
        var firstStep = true   // il primo step applicato parte subito, senza rampa
        while (idx < steps.size) {
            val step = steps[idx]
            curStep = step
            var tgtSpeed = prevSpeed
            var tgtInc = prevInc
            var jumpedTo: Int? = null

            var t = 0
            while (t < step.durationSec) {
                val j0 = jumpTarget
                if (j0 != null) {
                    jumpTarget = null
                    if (j0 in steps.indices) { jumpedTo = j0; break }
                }
                tgtSpeed = round1((step.speedKmh + speedOffset).coerceIn(1.0, maxSpeed))
                tgtInc = roundHalf((step.inclinePct + inclineOffset).coerceIn(0.0, maxIncline))
                if (!ble.connected.value) {
                    progress.value = Progress(
                        message = "Connessione persa! Il tapis roulant mantiene l'ultima velocita': " +
                            "fermalo con la chiave di sicurezza.",
                    )
                    return
                }
                // Nastro fermato dalla console o dalla chiave di sicurezza: l'allenamento si mette in pausa da solo
                if (!paused && sentSpeed != null) {
                    val live = ble.live.value.speedKmh
                    if (live != null && live < 0.3) stoppedTicks++ else stoppedTicks = 0
                    if (stoppedTicks >= 3) {
                        stoppedTicks = 0
                        pausedExternally = true
                        paused = true
                        ble.clearWanted()
                        progress.update { it.copy(paused = true) }
                    }
                } else {
                    stoppedTicks = 0
                }
                if (paused) {
                    var restartedByUser = false
                    var movingTicks = 0
                    while (paused) {
                        delay(250)
                        // Se dopo una pausa esterna il nastro riparte (tasto START della console, Start dell'app...)
                        // l'allenamento riprende da solo, rimandando velocita' e pendenza dello step.
                        if (pausedExternally) {
                            val sp = ble.live.value.speedKmh
                            if (sp != null && sp >= 0.5) movingTicks++ else movingTicks = 0
                            if (movingTicks >= 8) {
                                restartedByUser = true
                                pausedExternally = false
                                paused = false
                                progress.update { it.copy(paused = false) }
                            }
                        }
                    }
                    if (!restartedByUser) {
                        ble.start()
                        ble.awaitBeltMoving()
                    } else {
                        ble.requestControl()
                        delay(500)
                    }
                    sentSpeed = null
                    sentInc = null
                    lastTick = SystemClock.elapsedRealtime()   // il tempo di pausa non conta
                    carryMs = 0L
                    if (jumpTarget != null) continue   // salto richiesto durante la pausa
                }

                // la rampa non supera meta' della durata dello step, cosi' lo step resta in parte a regime
                val ramp = min(rampSec, max(1, step.durationSec / 2))
                val f = if (firstStep || rampSec <= 0) 1.0
                else ((t + 1).toDouble() / ramp).coerceAtMost(1.0)
                val sp = round1(prevSpeed + (tgtSpeed - prevSpeed) * f)
                val inc = roundHalf(prevInc + (tgtInc - prevInc) * f)

                if (sp != sentSpeed) { ble.setSpeed(sp); sentSpeed = sp; lastCmdMs = SystemClock.elapsedRealtime() }
                if (inc != sentInc) { ble.setIncline(inc); sentInc = inc; lastCmdMs = SystemClock.elapsedRealtime() }

                progress.value = Progress(
                    running = true,
                    stepIndex = idx,
                    stepCount = steps.size,
                    stepRemainingSec = step.durationSec - t,
                    totalRemainingSec = total - elapsedTotal,
                    elapsedSec = realElapsed,
                )
                delay(1000)
                // Cambi fatti dalla console o dai pulsanti sui manici: il valore letto dal tapis non coincide piu' con
                // quello comandato. Si controlla a rampa finita e dopo 6 s dall'ultimo comando, per 3 secondi di fila.
                if (!paused && f >= 1.0 && sentSpeed != null && sentInc != null &&
                    SystemClock.elapsedRealtime() - lastCmdMs > 6000L
                ) {
                    val ls = ble.live.value.speedKmh
                    val li = ble.live.value.inclinePct
                    if (ls != null && ls > 0.3) {
                        val spMis = abs(ls - sentSpeed!!) > 0.5
                        val incMis = li != null && abs(li - sentInc!!) > 1.0
                        if (spMis || incMis) mismatchTicks++ else mismatchTicks = 0
                        if (mismatchTicks >= 3) {
                            mismatchTicks = 0
                            val newSp = if (spMis) round1(ls) else null
                            val newInc = if (incMis && li != null) roundHalf(li) else null
                            onConsoleChange(newSp, newInc)
                            // il valore reale diventa il comando: niente da rimandare al tapis
                            if (newSp != null) sentSpeed = newSp
                            if (newInc != null) sentInc = newInc
                            onManualChange?.invoke()
                        }
                    }
                }
                val now = SystemClock.elapsedRealtime()
                carryMs += now - lastTick
                lastTick = now
                val adv = min(max(1, (carryMs / 1000).toInt()), step.durationSec - t)
                carryMs = max(0L, carryMs - adv * 1000L)
                elapsedTotal += adv
                realElapsed += adv
                t += adv
            }

            if (jumpedTo != null) {
                // si riparte con una rampa dai valori che il tapis sta eseguendo adesso
                prevSpeed = sentSpeed ?: prevSpeed
                prevInc = sentInc ?: prevInc
                idx = jumpedTo
                elapsedTotal = steps.take(idx).sumOf { it.durationSec }
                firstStep = false
                continue
            }
            prevSpeed = tgtSpeed
            prevInc = tgtInc
            idx++
            firstStep = false
        }

        // Defaticamento graduale, poi stop
        progress.value = Progress(running = true, stepIndex = steps.size - 1, stepCount = steps.size,
            message = "Defaticamento...")
        ble.setIncline(0.0)
        var s = prevSpeed
        while (s > COOLDOWN_SPEED) {
            s = max(COOLDOWN_SPEED, s - 1.0)
            ble.setSpeed(s)
            delay(3000)
        }
        delay(3000)
        ble.stop()
        progress.value = Progress(message = "Allenamento completato")
    }
}
