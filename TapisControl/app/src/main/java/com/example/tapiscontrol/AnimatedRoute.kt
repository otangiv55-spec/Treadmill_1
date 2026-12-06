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
/** Scena disegnata da codice (ProcRoute) con l'HUD. */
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
    theme: SceneTheme = SceneTheme.COLLINA,
    onPosition: (Double) -> Unit = {},
    session: Long = 0L,
) {
    val proc = theme.proc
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
