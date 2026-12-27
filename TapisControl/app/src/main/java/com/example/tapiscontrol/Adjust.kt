package com.example.tapiscontrol

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Correzione registrata durante un allenamento con video: da `sec` (posizione nel video) in poi la velocita' e la
 * pendenza dell'allenamento vengono modificate di `speedOff` km/h e `inclineOff` %, fino alla correzione successiva.
 */
data class AdjustEvent(val sec: Int, val speedOff: Double, val inclineOff: Double)

/** Chiave del profilo: l'allenamento decide, il video e' solo parte della chiave (altro video = altro profilo). */
fun adjustKey(w: Workout) = "${w.id}|${w.video.type.name}|${w.video.source}"

/** Indice dell'ultima correzione che inizia a `sec` o prima (la lista e' ordinata), -1 se nessuna. */
fun List<AdjustEvent>.indexAt(sec: Double): Int {
    var r = -1
    for (i in indices) if (this[i].sec <= sec) r = i else break
    return r
}

/** Memoria delle correzioni, una lista per ogni coppia allenamento + video. */
class AdjustStore(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("adjust", Context.MODE_PRIVATE)

    fun load(key: String): List<AdjustEvent> {
        val txt = prefs.getString(key, null) ?: return emptyList()
        return try {
            val a = JSONArray(txt)
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                AdjustEvent(o.getInt("s"), o.getDouble("v"), o.getDouble("i"))
            }.sortedBy { it.sec }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(key: String, list: List<AdjustEvent>) {
        if (list.isEmpty()) {
            prefs.edit().remove(key).apply()
            return
        }
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("s", it.sec).put("v", it.speedOff).put("i", it.inclineOff)) }
        prefs.edit().putString(key, a.toString()).apply()
    }
}

/** Domanda "Registrare?" mostrata dopo una correzione manuale. */
data class AdjustPrompt(val sec: Int, val speedOff: Double, val inclineOff: Double, val updates: Boolean)

fun signedOff(d: Double): String {
    val r = (d * 10).roundToInt() / 10.0
    return (if (r > 0) "+" else "") + fmt(r)
}

fun adjustText(speedOff: Double, inclineOff: Double) = "${signedOff(speedOff)} km/h · ${signedOff(inclineOff)} %"

/** Riquadro scuro con due pulsanti molto grandi, facili da toccare anche camminando. */
@Composable
fun AdjustPromptCard(prompt: AdjustPrompt, modifier: Modifier = Modifier, onAnswer: (Boolean) -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xEE101820))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            if (prompt.updates) "Aggiornare la correzione registrata?" else "Registrare questa correzione?",
            color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "${adjustText(prompt.speedOff, prompt.inclineOff)}  ·  dal minuto ${mmss(prompt.sec)} del video",
            color = Color.White, fontSize = 17.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Button(
                onClick = { onAnswer(true) },
                modifier = Modifier.weight(1f).height(88.dp),
            ) { Text("AFFERMATIVO", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
            OutlinedButton(
                onClick = { onAnswer(false) },
                modifier = Modifier.weight(1f).height(88.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
            ) { Text("NEGATIVO", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        }
    }
}
