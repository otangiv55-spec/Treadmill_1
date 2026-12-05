package com.example.tapiscontrol

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import java.util.Calendar
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val CYCLE_M = 4.0     // metri di avanzamento di ogni strato prima di ripartire (due strati sfasati di meta')
private const val GRID = 48         // maglia di deformazione: GRID x GRID quadrati
private const val SMAX = 6f         // ingrandimento massimo (cio' che sta quasi addosso alla camera)
private const val HC = 1.6f         // altezza degli occhi dal suolo (m)
private const val SKYFADE = 0.08f   // fascia di transizione fra cielo fermo e resto della scena
private const val FADE_SEC = 1.5f   // durata della dissolvenza quando cambia scena

/** Luce automatica: la scena si scalda al tramonto e si scurisce di notte secondo l'ora del telefono. */
object AutoLight {
    var on by mutableStateOf(true)
    const val PREFS = "tapis_light"
    const val KEY = "autolight"
}

private fun clockHour(): Float {
    val c = Calendar.getInstance()
    return c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60f
}

/** Peso (0..1) di "notte" e di "tramonto/alba" all'ora h, con passaggi graduali di circa un'ora. */
private fun nightWeight(h: Float): Float = when {
    h >= 20.5f || h < 6f -> 1f
    h >= 19.5f -> h - 19.5f
    h < 7f -> 7f - h
    else -> 0f
}

private fun duskWeight(h: Float): Float = when {
    h in 16.5f..17.5f -> h - 16.5f
    h in 17.5f..19.5f -> 1f
    h in 19.5f..20.5f -> 1f
    h in 6f..7f -> 1f
    h in 7f..8f -> 8f - h
    else -> 0f
}

/** Colore da moltiplicare sopra la foto (bianco = nessun cambiamento). */
private fun lightTint(base: SceneLight, hour: Float): Color {
    if (base == SceneLight.NIGHT) return Color.White
    val night = nightWeight(hour)
    val dusk = duskWeight(hour) * (1f - night)
    val duskColor = if (base == SceneLight.DAY) Color(1f, 0.80f, 0.62f) else Color.White
    val nightColor = if (base == SceneLight.DAY) Color(0.35f, 0.42f, 0.62f) else Color(0.42f, 0.48f, 0.70f)
    return lerp(lerp(Color.White, duskColor, dusk), nightColor, night)
}

/**
 * Percorso fotografico con MOVIMENTO REALE: la foto viene deformata come se la camera avanzasse davvero di D metri
 * (D = strada percorsa sul tapis roulant alla velocita' reale). Ogni punto ha una profondita' stimata (terreno
 * piano + "pareti" laterali di alberi/filari/rocce) e si ingrandisce a partire dal punto di fuga come
 * s = 1 / (1 - D / Z): cio' che e' vicino scorre via in fretta, cio' che e' lontano quasi non si muove, il cielo
 * resta fermo. Due strati sfasati di mezzo ciclo si dissolvono l'uno nell'altro per ripartire all'infinito.
 * Con leggero dondolio a ogni passo; la pendenza sposta un po' la scena; gli scenari AUTO_* cambiano foto in
 * base alla pendenza. `onPosition` riporta l'equivalente in secondi di video alla velocita' di ripresa.
 * `overlay = false` non disegna nessun dato (li mostra il chiamante).
 */
/** Instrada: le scene disegnate (ProcRoute) o quelle fotografiche (PhotoRoute). */
@Composable
fun AnimatedRoute(
    speedKmh: Double,
    inclinePct: Double,
    playing: Boolean,
    refSpeedKmh: Double,
    startSec: Double,
    caption: String,
    modifier: Modifier = Modifier,
    hud: HudData? = null,
    hudScale: Float = 1f,
    overlay: Boolean = true,
    theme: SceneTheme = SceneTheme.AUTO_COLLINA,
    onPosition: (Double) -> Unit = {},
    session: Long = 0L,
) {
    val proc = theme.proc
    if (proc == null) {
        PhotoRoute(
            speedKmh = speedKmh, inclinePct = inclinePct, playing = playing, refSpeedKmh = refSpeedKmh,
            startSec = startSec, caption = caption, modifier = modifier, hud = hud, hudScale = hudScale,
            overlay = overlay, theme = theme, onPosition = onPosition, session = session,
        )
        return
    }
    Box(modifier.clipToBounds()) {
        ProcRoute(
            speedKmh = speedKmh, inclinePct = inclinePct, playing = playing, refSpeedKmh = refSpeedKmh,
            startSec = startSec, modifier = Modifier.matchParentSize(), theme = proc,
            light = procLightNow(), onPosition = onPosition, session = session,
        )
        if (overlay) {
            if (hud != null) {
                RunHud(hud, Modifier.matchParentSize(), hudScale)
            } else {
                Column(
                    Modifier.align(Alignment.TopStart).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    HudChip("${fmt(if (playing) speedKmh else 0.0)} km/h")
                    HudChip("pendenza ${inclinePct.roundToInt()} %")
                    if (caption.isNotEmpty()) HudChip(caption)
                }
            }
        }
    }
}

@Composable
private fun PhotoRoute(
    speedKmh: Double,
    inclinePct: Double,
    playing: Boolean,
    refSpeedKmh: Double,
    startSec: Double,
    caption: String,
    modifier: Modifier = Modifier,
    hud: HudData? = null,
    hudScale: Float = 1f,
    overlay: Boolean = true,
    theme: SceneTheme = SceneTheme.AUTO_COLLINA,
    onPosition: (Double) -> Unit = {},
    session: Long = 0L,   // cambia a ogni nuovo allenamento: il percorso riparte dall'inizio
) {
    val speedNow by rememberUpdatedState(speedKmh)
    val inclineNow by rememberUpdatedState(inclinePct)
    val playingNow by rememberUpdatedState(playing)
    val refNow by rememberUpdatedState(refSpeedKmh)
    val posCb by rememberUpdatedState(onPosition)
    val themeNow by rememberUpdatedState(theme)

    var distance by remember(session) { mutableDoubleStateOf(startSec * refSpeedKmh / 3.6) }   // metri percorsi
    var tilt by remember(session) { mutableFloatStateOf(inclinePct.toFloat()) }                // pendenza "ammorbidita"
    var speedSmooth by remember(session) { mutableFloatStateOf(0f) }                           // km/h ammorbiditi
    var shown by remember { mutableStateOf(resolveScene(theme, inclinePct.toFloat(), theme)) }
    var prev by remember { mutableStateOf<SceneTheme?>(null) }                        // scena che sta sfumando via
    var mix by remember { mutableFloatStateOf(1f) }                                   // 0..1 dissolvenza verso `shown`
    var hour by remember { mutableFloatStateOf(clockHour()) }                         // ora del telefono
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        AutoLight.on = ctx.getSharedPreferences(AutoLight.PREFS, 0).getBoolean(AutoLight.KEY, true)
    }

    LaunchedEffect(session) {
        var last = 0L
        var acc = 0.0
        var clockAcc = 0.0
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1_000_000_000.0).coerceIn(0.0, 0.1)
                    val target = if (playingNow) speedNow.toFloat() else 0f
                    speedSmooth += (target - speedSmooth) * min(1.0, dt * 3.0).toFloat()
                    tilt += (inclineNow.toFloat() - tilt) * min(1.0, dt * 2.0).toFloat()
                    distance += speedSmooth / 3.6 * dt
                    val want = resolveScene(themeNow, tilt, shown)
                    if (want != shown) {
                        prev = shown
                        shown = want
                        mix = 0f
                    }
                    if (mix < 1f) {
                        mix = min(1f, mix + (dt / FADE_SEC).toFloat())
                        if (mix >= 1f) prev = null
                    }
                    clockAcc += dt
                    if (clockAcc >= 20.0) {
                        clockAcc = 0.0
                        hour = clockHour()
                    }
                    acc += dt
                    if (acc >= 0.5) {
                        acc = 0.0
                        posCb(distance / (refNow / 3.6))
                    }
                }
                last = now
            }
        }
    }

    Box(modifier.clipToBounds()) {
        BoxWithConstraints(Modifier.matchParentSize()) {
            val w = constraints.maxWidth.toFloat()
            val h = constraints.maxHeight.toFloat()
            val old = prev
            if (old != null) SceneMotion(old, distance, tilt, speedSmooth, 1f, w, h)
            SceneMotion(shown, distance, tilt, speedSmooth, if (old != null) mix else 1f, w, h)
        }
        if (AutoLight.on) {
            val tint = if (prev != null) {
                lerp(lightTint(prev!!.light, hour), lightTint(shown.light, hour), mix)
            } else {
                lightTint(shown.light, hour)
            }
            if (tint != Color.White) {
                Canvas(Modifier.matchParentSize()) { drawRect(tint, blendMode = BlendMode.Multiply) }
            }
        }
        if (overlay) {
            if (hud != null) {
                RunHud(hud, Modifier.matchParentSize(), hudScale)
            } else {
                Column(
                    Modifier.align(Alignment.TopStart).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    HudChip("${fmt(if (playing) speedKmh else 0.0)} km/h")
                    HudChip("pendenza ${inclinePct.roundToInt()} %")
                    if (caption.isNotEmpty()) HudChip(caption)
                }
            }
        }
    }
}

/** Geometria della maglia per una scena e una dimensione dello schermo: profondita' di ogni vertice, calcolata una volta. */
private class MeshGeo(val sc: SceneTheme, val w: Float, val h: Float, imgW: Int, imgH: Int) {
    private val n = GRID
    private val count = (n + 1) * (n + 1)
    private val u = FloatArray(count)
    private val v = FloatArray(count)
    private val inv = FloatArray(count)         // 1/profondita' (1/m)
    val verts = FloatArray(count * 2)
    val dispW: Float
    val dispH: Float
    val offX: Float
    val offY: Float                              // margine della foto sopra lo schermo (px)
    val room: Float                              // margine totale sopra+sotto (px)

    init {
        val aspect = imgW.toFloat() / imgH.toFloat()
        val wider = w / h > aspect
        dispW = if (wider) w else h * aspect
        dispH = if (wider) w / aspect else h
        offX = (dispW - w) * 0.5f
        offY = (dispH - h) * sc.focus
        room = dispH - h
        val yRef = (offY + h) / dispH                        // riga della foto che cade sul bordo basso dello schermo
        val denom = sc.z0 * max(0.05f, yRef - sc.vpY)
        val sideK = if (sc.xs > 0f) aspect * HC / (sc.xs * denom) else 0f
        for (j in 0..n) for (i in 0..n) {
            val k = j * (n + 1) + i
            val uu = i / n.toFloat()
            val vv = j / n.toFloat()
            u[k] = uu
            v[k] = vv
            val ground = if (vv > sc.vpY) (vv - sc.vpY) / denom else 0f
            var side = abs(uu - sc.vpX) * sideK
            if (sc.skyY > 0f || side > 0f) {
                val t = ((vv - sc.skyY) / SKYFADE).coerceIn(0f, 1f)
                side *= t * t * (3f - 2f * t)
            }
            inv[k] = min(max(ground, side), 2f)
        }
    }

    /** Calcola la posizione sullo schermo di ogni vertice dopo un avanzamento di d metri. */
    fun fill(d: Float, ty: Float) {
        val vx = sc.vpX
        val vy = sc.vpY
        for (k in 0 until count) {
            val s = 1f / max(1f - d * inv[k], 1f / SMAX)
            val du = vx + (u[k] - vx) * s
            val dv = vy + (v[k] - vy) * s
            verts[2 * k] = du * dispW - offX
            verts[2 * k + 1] = dv * dispH - offY + ty
        }
    }
}

@Composable
private fun SceneMotion(
    scene: SceneTheme, distance: Double, tiltPct: Float, speed: Float, fade: Float, w: Float, h: Float,
) {
    if (w <= 0f || h <= 0f) return
    val bmp = sceneBitmap(scene.res)
    val geo = remember(scene, w, h, bmp) { MeshGeo(scene, w, h, bmp.width, bmp.height) }
    val paint = remember { android.graphics.Paint().apply { isFilterBitmap = true; isAntiAlias = false } }

    // dondolio a ogni passo (circa 0,75 m) e spostamento in salita, entro il margine che la foto ha sopra/sotto lo schermo
    val bobAmp = if (speed > 0.5f) min(h * 0.004f, min(geo.offY * 0.4f, geo.room - geo.offY)).coerceAtLeast(0f) else 0f
    val bob = (sin(distance / 0.75 * 2.0 * PI) * bobAmp).toFloat()
    val shift = min(tiltPct.coerceAtLeast(0f) * 0.0025f * h, (geo.offY - bobAmp).coerceAtLeast(0f))
    val ty = shift + bob

    // due strati sfasati di mezzo ciclo; quello piu' "nuovo" (meno avanzato) sta sopra e compare con dissolvenza
    val phase = ((distance / CYCLE_M) % 1.0).toFloat()
    val pB = (phase + 0.5f) % 1f
    val low = min(phase, pB)
    val high = max(phase, pB)

    Canvas(Modifier.fillMaxSize()) {
        drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            geo.fill(high * CYCLE_M.toFloat(), ty)
            paint.alpha = (255 * fade).roundToInt().coerceIn(0, 255)
            nc.drawBitmapMesh(bmp, GRID, GRID, geo.verts, 0, null, 0, paint)
            geo.fill(low * CYCLE_M.toFloat(), ty)
            paint.alpha = (255 * fade * min(1f, low * 2f)).roundToInt().coerceIn(0, 255)
            nc.drawBitmapMesh(bmp, GRID, GRID, geo.verts, 0, null, 0, paint)
        }
    }
}

/** Bitmap software della foto (necessario per drawBitmapMesh), decodificato una volta per risorsa. */
@Composable
private fun sceneBitmap(res: Int): android.graphics.Bitmap {
    val img = ImageBitmap.imageResource(res)
    return remember(img) { img.asAndroidBitmap() }
}
