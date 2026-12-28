package com.example.tapiscontrol

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.widget.Toast
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

// ------------------------------------------------------------------ Scheda "Allenamenti"
@Composable
fun WorkoutsTab(vm: TapisViewModel, onGoRun: () -> Unit) {
    val editingId by vm.editingId.collectAsStateWithLifecycle()
    val workouts by vm.workouts.collectAsStateWithLifecycle()
    val editing = workouts.firstOrNull { it.id == editingId }
    if (editing == null) WorkoutList(vm, workouts, onGoRun) else WorkoutEditor(vm, editing, onGoRun)
}

@Composable
fun WorkoutList(vm: TapisViewModel, workouts: List<Workout>, onGoRun: () -> Unit) {
    val connected by vm.ble.connected.collectAsStateWithLifecycle()
    val progress by vm.runner.progress.collectAsStateWithLifecycle()
    var toDelete by remember { mutableStateOf<Workout?>(null) }
    var showImport by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val inclineRange by vm.ble.inclineRange.collectAsStateWithLifecycle()
    val maxSpeed by vm.maxSpeed.collectAsStateWithLifecycle()

    LazyColumn(
        Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.newWorkout() }) { Text("+ Nuovo allenamento") }
                OutlinedButton(onClick = { showImport = true }) { Text("Importa JSON") }
            }
        }
        item {
            OutlinedButton(onClick = {
                val prompt = plannerPrompt(maxSpeed, inclineRange?.endInclusive ?: 8.0)
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Prompt Tapis Control", prompt))
                Toast.makeText(ctx, "Prompt copiato: incollalo in una chat con Claude", Toast.LENGTH_LONG).show()
            }) { Text("Copia prompt per Claude") }
        }
        items(workouts, key = { it.id }) { w ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(w.name, style = MaterialTheme.typography.titleMedium)
                    if (w.video.type == VideoType.LOCAL && w.video.source.isNotBlank()) {
                        Text("🎬 " + videoFileName(ctx, w.video.source), style = MaterialTheme.typography.bodySmall)
                    }
                    val video = when (w.video.type) {
                        VideoType.NONE -> ""
                        VideoType.LOCAL -> " · video file"
                        VideoType.YOUTUBE -> " · video YouTube"
                        VideoType.ANIMATION -> " · animazione"
                    }
                    Text(
                        if (w.mode == WorkoutMode.ROUTE) {
                            "Percorso virtuale · ${w.route.size} punti profilo$video"
                        } else {
                            "${w.totalSec() / 60} min · ${w.blocks.size} blocchi$video"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.startWorkout(w.id); onGoRun() },
                            enabled = connected && !progress.running,
                        ) { Text("Avvia") }
                        OutlinedButton(onClick = { vm.editingId.value = w.id }) { Text("Modifica") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { vm.duplicateWorkout(w.id) }) { Text("Duplica") }
                        TextButton(onClick = { toDelete = w }) { Text("Elimina") }
                    }
                }
            }
        }
    }

    if (showImport) ImportDialog(vm) { showImport = false }

    toDelete?.let { w ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Eliminare \"${w.name}\"?") },
            confirmButton = {
                TextButton(onClick = { vm.deleteWorkout(w.id); toDelete = null }) { Text("Elimina") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Annulla") } },
        )
    }
}

@Composable
fun WorkoutEditor(vm: TapisViewModel, w: Workout, onGoRun: () -> Unit) {
    val connected by vm.ble.connected.collectAsStateWithLifecycle()
    val progress by vm.runner.progress.collectAsStateWithLifecycle()
    val library by vm.blockLibrary.collectAsStateWithLifecycle()
    var nameTxt by remember(w.id) { mutableStateOf(w.name) }
    var showLib by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.editingId.value = null }) { Text("← Elenco") }
                Button(
                    onClick = { vm.startWorkout(w.id); onGoRun() },
                    enabled = connected && !progress.running,
                ) { Text("Avvia") }
            }
        }
        item {
            OutlinedTextField(
                value = nameTxt,
                onValueChange = { text -> nameTxt = text; vm.editWorkout { x -> x.copy(name = text) } },
                label = { Text("Nome allenamento") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(WorkoutMode.STEPS to "Intervalli", WorkoutMode.ROUTE to "Percorso video")
                    .forEach { (m, label) ->
                        if (w.mode == m) {
                            Button(onClick = {}) { Text(label) }
                        } else {
                            OutlinedButton(onClick = { vm.setMode(m) }) { Text(label) }
                        }
                    }
            }
        }
        if (w.mode == WorkoutMode.STEPS) {
            item { Text("Durata totale: ${w.totalSec() / 60} min", style = MaterialTheme.typography.titleSmall) }
        }
        item { VideoSection(w, vm) }
        item { MusicCard(vm, w.id, w.music) }   // audio di questo allenamento, subito dopo il video
        if (w.mode == WorkoutMode.STEPS) {
            itemsIndexed(w.blocks, key = { _, b -> b.id }) { bi, b ->
                BlockCard(
                    block = b,
                    startIndex = w.blocks.take(bi).sumOf { it.steps.size },
                    flatStart = w.blocks.take(bi).sumOf { it.steps.size * it.repeat },
                    onChange = { vm.updateBlock(it) },
                    onDelete = { vm.removeBlock(b.id) },
                    onSaveLibrary = { vm.saveBlockToLibrary(b) },
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.addBlock() }) { Text("+ Blocco") }
                    OutlinedButton(onClick = { showLib = true }) { Text("+ Da libreria") }
                }
            }
        } else {
            item { RouteEditor(w, vm) }
        }
    }

    if (showLib) {
        LibraryDialog(
            library = library,
            onInsert = { vm.insertFromLibrary(it) },
            onDelete = { vm.deleteFromLibrary(it) },
            onDismiss = { showLib = false },
        )
    }
}

@Composable
fun BlockCard(
    block: Block,
    onChange: (Block) -> Unit,
    onDelete: () -> Unit,
    onSaveLibrary: () -> Unit,
    startIndex: Int = 0,
    flatStart: Int = 0,
) {
    var nameTxt by remember(block.id) { mutableStateOf(block.name) }
    var repTxt by remember(block.id) { mutableStateOf(block.repeat.toString()) }
    var saved by remember(block.id) { mutableStateOf(false) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = nameTxt,
                    onValueChange = { text -> nameTxt = text; onChange(block.copy(name = text)) },
                    label = { Text("Blocco") },
                    singleLine = true,
                    modifier = Modifier.weight(2f),
                )
                OutlinedTextField(
                    value = repTxt,
                    onValueChange = { text ->
                        repTxt = text
                        text.toIntOrNull()?.let { n -> if (n in 1..99) onChange(block.copy(repeat = n)) }
                    },
                    label = { Text("Ripeti ×") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            // numerazione della scheda "In corso", che conta anche le ripetizioni dei blocchi
            if (block.steps.isNotEmpty() && (block.repeat > 1 || flatStart != startIndex)) {
                val first = flatStart + 1
                val last = flatStart + block.steps.size * block.repeat
                val info = if (block.repeat > 1) {
                    "In corso: step $first–$last (${block.steps.size} step × ${block.repeat} ripetizioni)"
                } else {
                    "In corso: step $first–$last"
                }
                Text(info, style = MaterialTheme.typography.bodySmall)
            }
            block.steps.forEachIndexed { i, s ->
                key(s.id) {
                    StepRow(
                        index = startIndex + i,   // numerazione progressiva su tutto l'allenamento
                        s = s,
                        enabled = true,
                        onChange = { ns ->
                            onChange(block.copy(steps = block.steps.map { if (it.id == ns.id) ns else it }))
                        },
                        onDelete = { onChange(block.copy(steps = block.steps.filterNot { it.id == s.id })) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    val last = block.steps.lastOrNull()
                    val new = last?.copy(id = newStepId())
                        ?: Step(durationSec = 120, speedKmh = 4.0, inclinePct = 0.0)
                    onChange(block.copy(steps = block.steps + new))
                }) { Text("+ Step") }
                TextButton(onClick = { onSaveLibrary(); saved = true }) {
                    Text(if (saved) "Salvato ✓" else "In libreria")
                }
                TextButton(onClick = onDelete) { Text("Elimina") }
            }
        }
    }
}

@Composable
fun LibraryDialog(
    library: List<Block>,
    onInsert: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Libreria blocchi") },
        text = {
            if (library.isEmpty()) {
                Text("Vuota. Usa \"In libreria\" su un blocco per salvarlo qui.")
            } else {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    itemsIndexed(library) { i, b ->
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text("${b.name} · ${b.repeat}× · ${b.steps.size} step")
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { onInsert(i); onDismiss() }) { Text("Inserisci") }
                                TextButton(onClick = { onDelete(i) }) { Text("Elimina") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Chiudi") } },
    )
}

@Composable
fun VideoCard(video: VideoRef, key: Any, onChange: (VideoRef) -> Unit) {
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            onChange(video.copy(type = VideoType.LOCAL, source = uri.toString()))
        }
    }
    var linkTxt by remember(key, video.type) { mutableStateOf(video.source) }
    var refTxt by remember(key) { mutableStateOf(fmt(video.refSpeedKmh)) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Video (opzionale)", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    VideoType.NONE to "Nessuno",
                    VideoType.LOCAL to "File",
                    VideoType.YOUTUBE to "YouTube",
                    VideoType.ANIMATION to "Animazione",
                ).forEach { (t, label) ->
                    if (video.type == t) {
                        Button(onClick = {}) { Text(label) }
                    } else {
                        OutlinedButton(onClick = { onChange(video.copy(type = t, source = "")) }) {
                            Text(label)
                        }
                    }
                }
            }
            when (video.type) {
                VideoType.NONE -> {}
                VideoType.ANIMATION -> {
                    Text("Percorso fotografico con movimento reale: la foto si deforma come se avanzassi davvero, alla " +
                        "velocità del tapis roulant (vicino scorre veloce, lontano quasi fermo, cielo fermo), con un " +
                        "leggero dondolio a ogni passo. Segue l'allenamento e non finisce mai. Gli scenari " +
                        "\"Automatico\" cambiano foto da soli in base alla pendenza.")
                    val lightCtx = LocalContext.current
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Switch(
                            checked = AutoLight.on,
                            onCheckedChange = { v ->
                                AutoLight.on = v
                                lightCtx.getSharedPreferences(AutoLight.PREFS, 0).edit().putBoolean(AutoLight.KEY, v).apply()
                            },
                        )
                        Text("Luce automatica: la scena si scalda al tramonto e si scurisce di notte, secondo l'ora del telefono")
                    }
                    Text("Scenario", style = MaterialTheme.typography.titleSmall)
                    var sceneMenu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { sceneMenu = true }) { Text("${video.scene.label} ▾") }
                        DropdownMenu(expanded = sceneMenu, onDismissRequest = { sceneMenu = false }) {
                            SceneTheme.values().forEach { sc ->
                                DropdownMenuItem(
                                    text = { Text(sc.label) },
                                    onClick = {
                                        onChange(video.copy(scene = sc))
                                        sceneMenu = false
                                    },
                                )
                            }
                        }
                    }
                }
                VideoType.LOCAL -> {
                    OutlinedButton(onClick = { picker.launch(arrayOf("video/*")) }) { Text("Scegli file video") }
                    Text(
                        if (video.source.isEmpty()) "Nessun file scelto"
                        else if (video.type == VideoType.LOCAL) "File scelto ✓: 🎬 " + videoFileName(ctx, video.source)
                        else "File scelto ✓"
                    )
                }
                VideoType.YOUTUBE -> {
                    OutlinedTextField(
                        value = linkTxt,
                        onValueChange = { text -> linkTxt = text; onChange(video.copy(source = text.trim())) },
                        label = { Text("Link YouTube") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (video.source.isNotEmpty() && youtubeId(video.source) == null) {
                        Text("Link non riconosciuto")
                    }
                }
            }
            if (video.type != VideoType.NONE) {
                OutlinedTextField(
                    value = refTxt,
                    onValueChange = { text ->
                        refTxt = text
                        text.replace(',', '.').toDoubleOrNull()?.let { v ->
                            if (v in 1.0..30.0) onChange(video.copy(refSpeedKmh = v))
                        }
                    },
                    label = { Text("Velocità di ripresa del video (km/h)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "A che passo cammina chi ha girato il video. Potrai calibrarlo mentre guardi.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
fun VideoSection(w: Workout, vm: TapisViewModel) = VideoCard(w.video, w.id) { vm.setVideo(it) }

// ------------------------------------------------------------------ Profilo pendenza (modalita' percorso)
/** "1:30" oppure "1,5" (minuti) -> secondi. */
private fun parseMinSec(t: String): Int? {
    val s = t.trim().replace(',', '.')
    if (s.contains(':')) {
        val parts = s.split(':')
        if (parts.size != 2) return null
        val m = parts[0].toIntOrNull() ?: return null
        val sec = parts[1].toIntOrNull() ?: return null
        if (m < 0 || sec !in 0..59) return null
        return m * 60 + sec
    }
    val m = s.toDoubleOrNull() ?: return null
    if (m < 0) return null
    return (m * 60).roundToInt()
}

@Composable
fun RoutePointRow(p: RoutePoint, onChange: (RoutePoint) -> Unit, onDelete: () -> Unit) {
    var tTxt by remember(p.id) { mutableStateOf(mmss(p.videoSec)) }
    var iTxt by remember(p.id) { mutableStateOf(fmt(p.inclinePct)) }
    var sTxt by remember(p.id) { mutableStateOf(p.speedKmh?.let { fmt(it) } ?: "") }

    fun push() {
        val t = parseMinSec(tTxt)
        val i = iTxt.replace(',', '.').toDoubleOrNull()
        val sp = sTxt.replace(',', '.').trim()
        val v = if (sp.isEmpty()) null else sp.toDoubleOrNull()
        val vOk = sp.isEmpty() || (v != null && v in 1.0..15.0)
        if (t != null && i != null && i in 0.0..15.0 && vOk) {
            onChange(p.copy(videoSec = t, inclinePct = i, speedKmh = v))
        }
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = tTxt, onValueChange = { tTxt = it; push() },
            label = { Text("minuto (m:ss)") }, singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = iTxt, onValueChange = { iTxt = it; push() },
            label = { Text("pendenza %") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = sTxt, onValueChange = { sTxt = it; push() },
            label = { Text("km/h") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onDelete) { Text("✕") }
    }
}

@Composable
fun RouteEditor(w: Workout, vm: TapisViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Profilo del percorso (pendenza e velocità)", style = MaterialTheme.typography.titleSmall)
            Text(
                "Pendenza e velocità cambiano da sole in base al punto del video: tra due punti vengono interpolate " +
                    "(la velocità al massimo di 0,3 km/h ogni 2 s, e mai oltre il limite impostato). " +
                    "Lascia vuota la velocità di un punto se vuoi gestirla tu a mano. Puoi scrivere i punti qui, " +
                    "oppure registrarli guardando il video dalla scheda In corso (pulsante \"Registra punto qui\").",
                style = MaterialTheme.typography.bodySmall,
            )
            w.route.forEach { p ->
                key(p.id) {
                    RoutePointRow(
                        p = p,
                        onChange = { vm.updateRoutePoint(it) },
                        onDelete = { vm.removeRoutePoint(p.id) },
                    )
                }
            }
            Row {
                TextButton(onClick = { vm.addRoutePoint() }) { Text("+ Punto") }
                TextButton(onClick = { vm.editWorkout { it.copy(route = emptyList()) } }) { Text("Cancella tutti i punti") }
            }
        }
    }
}

// ------------------------------------------------------------------ Scheda "In corso"
@Composable
fun PositionText(vm: TapisViewModel) {
    val pos by vm.videoPos.collectAsStateWithLifecycle()
    Text("Posizione video: ${mmss(pos.toInt())}", style = MaterialTheme.typography.bodySmall)
}

@Composable
fun RouteControls(vm: TapisViewModel, w: Workout, connected: Boolean) {
    val running by vm.routeRunning.collectAsStateWithLifecycle()
    val paused by vm.routePaused.collectAsStateWithLifecycle()
    val speed by vm.routeSpeed.collectAsStateWithLifecycle()
    val incline by vm.routeIncline.collectAsStateWithLifecycle()
    val msg by vm.routeMessage.collectAsStateWithLifecycle()

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PositionText(vm)
            if (msg.isNotEmpty()) Text(msg)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!running) {
                    Button(onClick = { vm.startRoute(w.id) }, enabled = connected) { Text("Avvia") }
                } else {
                    Button(onClick = { vm.routePauseResume() }) { Text(if (paused) "Riprendi" else "Pausa") }
                    OutlinedButton(onClick = { vm.stopRoute() }) { Text("Stop") }
                }
            }

            Text("Velocità target: ${fmt(speed)} km/h", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.routeAdjustSpeed(-1.0) }) { Text("−1") }
                OutlinedButton(onClick = { vm.routeAdjustSpeed(-0.1) }) { Text("−0,1") }
                OutlinedButton(onClick = { vm.routeAdjustSpeed(0.1) }) { Text("+0,1") }
                OutlinedButton(onClick = { vm.routeAdjustSpeed(1.0) }) { Text("+1") }
            }

            Text("Pendenza target: ${fmt(incline)} %", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.routeAdjustIncline(-1.0) }) { Text("−1") }
                OutlinedButton(onClick = { vm.routeAdjustIncline(1.0) }) { Text("+1") }
            }

            if (w.video.active) {
                OutlinedButton(onClick = { vm.recordRoutePoint(w.id, vm.videoPosSec, incline, speed) }) {
                    Text("Registra punto qui (velocità + pendenza)")
                }
            }
            Text(
                "Punti nel profilo: ${w.route.size}. Ogni correzione di velocità o pendenza fatta a mano " +
                    "mentre il percorso è in corso viene registrata da sola nel profilo, alla posizione corrente del video.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
fun RunTab(vm: TapisViewModel) {
    val activeId by vm.activeId.collectAsStateWithLifecycle()
    val workouts by vm.workouts.collectAsStateWithLifecycle()
    val p by vm.runner.progress.collectAsStateWithLifecycle()
    val live by vm.ble.live.collectAsStateWithLifecycle()
    val connected by vm.ble.connected.collectAsStateWithLifecycle()
    val routeRunning by vm.routeRunning.collectAsStateWithLifecycle()
    val routePaused by vm.routePaused.collectAsStateWithLifecycle()
    val speedOff by vm.runner.speedOffsetFlow.collectAsStateWithLifecycle()
    val incOff by vm.runner.inclineOffsetFlow.collectAsStateWithLifecycle()
    val startStep by vm.startStep.collectAsStateWithLifecycle()
    val fsDismissed by vm.fsDismissed.collectAsStateWithLifecycle()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val ctx = LocalContext.current
    val w = workouts.firstOrNull { it.id == activeId }
    var ytError by remember(activeId) { mutableStateOf<String?>(null) }
    val adjustPrompt by vm.adjustPrompt.collectAsStateWithLifecycle()
    val adjustNote by vm.adjustNote.collectAsStateWithLifecycle()
    val sessionId by vm.sessionId.collectAsStateWithLifecycle()
    val adjustEvents by vm.adjustEvents.collectAsStateWithLifecycle()
    LaunchedEffect(w?.id, w?.video?.type, w?.video?.source) { vm.refreshAdjust(w) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (w == null) {
            Text("Nessun allenamento selezionato. Scegline uno nella scheda Allenamenti e premi Avvia.")
        } else {
            Text(w.name, style = MaterialTheme.typography.titleLarge)

            val isRoute = w.mode == WorkoutMode.ROUTE
            val running = if (isRoute) routeRunning else p.running
            val paused = if (isRoute) routePaused else p.paused

            val speed = live.speedKmh ?: 0.0
            val playing = running && !paused && speed >= 0.5
            val ref = w.video.refSpeedKmh
            val rate = if (speed >= 0.5) ((speed / ref) * 20).roundToInt() / 20f else 1f
            val vPos by vm.videoPos.collectAsStateWithLifecycle()
            val seek by vm.videoSeek.collectAsStateWithLifecycle()
            val videoMuted by vm.videoMuted.collectAsStateWithLifecycle()
            val vDur by vm.videoDur.collectAsStateWithLifecycle()
            val steps = remember(w) { w.flatSteps() }
            val hud = buildHud(w, p, live, isRoute, steps, vPos, vDur)
            val alertVisual by vm.alertVisual.collectAsStateWithLifecycle()
            val alertLead by vm.alertLeadSec.collectAsStateWithLifecycle()
            if (!isRoute && alertVisual) {
                stepAlertFor(w, steps, p, alertLead)?.let { StepAlertBanner(it, Modifier.fillMaxWidth()) }
            }

            adjustPrompt?.let { AdjustPromptCard(it, Modifier.fillMaxWidth()) { yes -> vm.answerAdjust(yes) } }
            if (adjustNote.isNotEmpty()) Text(adjustNote, style = MaterialTheme.typography.titleSmall)

            if (w.video.type == VideoType.ANIMATION) {
                AnimatedRoute(
                    session = sessionId,
                    speedKmh = speed,
                    inclinePct = live.inclinePct ?: 0.0,
                    playing = playing,
                    refSpeedKmh = ref,
                    startSec = vm.videoPosSec,
                    caption = "",
                    theme = w.video.scene,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                    hud = hud,
                    onPosition = { vm.onVideoPosition(it) },
                )
            } else if (w.video.source.isNotEmpty()) {
                when (w.video.type) {
                    VideoType.LOCAL ->
                        LocalVideo(
                            muted = videoMuted,
                            uri = Uri.parse(w.video.source),
                            rate = rate,
                            playing = playing,
                            modifier = Modifier.fillMaxWidth(),
                            startSec = vm.videoPosSec,
                            onDuration = { vm.videoDurSec = it },
                            onPosition = { vm.onVideoPosition(it) },
                    seek = seek,
                        )
                    VideoType.YOUTUBE -> {
                        val id = youtubeId(w.video.source)
                        if (id == null) {
                            Text("Link YouTube non valido")
                        } else {
                            YouTubeVideo(
                                muted = videoMuted,
                                videoId = id,
                                rate = youtubeRate(rate),
                                playing = playing,
                                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                                onError = { ytError = it },
                                startSec = vm.videoPosSec,
                                onDuration = { vm.videoDurSec = it },
                                onPosition = { vm.onVideoPosition(it) },
                    seek = seek,
                            )
                        }
                        ytError?.let {
                            Text("YouTube ha rifiutato il video (codice $it): potrebbe non essere incorporabile.")
                        }
                    }
                    VideoType.NONE, VideoType.ANIMATION -> {}
                }
            }

            hud.videoRemainingSec?.let {
                Text(
                    "Video: rimangono ${mmss(it)} su ${mmss(vDur.roundToInt())}",
                    style = MaterialTheme.typography.titleSmall,
                )
            }

            if (w.video.active) {
                if (landscape && fsDismissed) {
                    OutlinedButton(onClick = { vm.fsDismissed.value = false }) { Text("Schermo intero") }
                } else if (!landscape) {
                    Text(
                        "Ruota il telefono in orizzontale per vedere il percorso a schermo intero, con tutti i dati.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            LiveCard(live)

            if (isRoute) {
                RouteControls(vm, w, connected)
            } else {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (p.running && p.stepIndex >= 0) {
                            val stepName = w.blockNameAt(p.stepIndex)
                            Text(
                                (if (stepName.isNotEmpty()) "$stepName · " else "") +
                                    "Step ${p.stepIndex + 1}/${p.stepCount} · restano ${mmss(p.stepRemainingSec)}",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            val nextTxt = if (hud.lastStep || hud.nextInfo == null)
                                "Fine allenamento tra ${mmss(p.stepRemainingSec)}"
                            else
                                "Prossimo step tra ${mmss(p.stepRemainingSec)} (${hud.nextInfo})"
                            Text(nextTxt, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Totale trascorso ${mmss(hud.elapsedSec ?: p.elapsedSec)} · " +
                                    "rimanente ${mmss(p.totalRemainingSec)}",
                            )
                        }
                        if (p.message.isNotEmpty()) Text(p.message)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!p.running) {
                                Button(onClick = { vm.startWorkout(w.id, startStep) }, enabled = connected) {
                                    Text(if (startStep > 0) "Avvia dallo step ${startStep + 1}" else "Avvia")
                                }
                            } else {
                                Button(onClick = { vm.runner.pauseResume() }) {
                                    Text(if (p.paused) "Riprendi" else "Pausa")
                                }
                                OutlinedButton(onClick = { vm.runner.stop() }) { Text("Stop") }
                            }
                        }
                        RampSettings(vm)
                        AlertSettings(vm)
                        if (w.video.active) {
                            Text(
                                if (adjustEvents.isEmpty()) "Correzioni registrate per questo video: nessuna. Se durante " +
                                    "l'allenamento cambi velocità o pendenza, l'app ti chiede se registrarle."
                                else "Correzioni registrate per questo allenamento e questo video: ${adjustEvents.size}. " +
                                    "Si applicano da sole a ogni passaggio.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (adjustEvents.isNotEmpty()) {
                                OutlinedButton(onClick = { vm.clearAdjust(w) }) { Text("Cancella le correzioni registrate") }
                            }
                        }
                        if (p.running) {
                            fun signed(d: Double): String {
                                val r = Math.round(d * 10) / 10.0
                                return (if (r > 0) "+" else "") + fmt(r)
                            }
                            Text(
                                "Correzione manuale: ${signed(speedOff)} km/h · ${signed(incOff)} %",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { vm.adjustIntervalSpeed(-0.5) }) { Text("−0,5") }
                                OutlinedButton(onClick = { vm.adjustIntervalSpeed(-0.1) }) { Text("−0,1") }
                                OutlinedButton(onClick = { vm.adjustIntervalSpeed(0.1) }) { Text("+0,1") }
                                OutlinedButton(onClick = { vm.adjustIntervalSpeed(0.5) }) { Text("+0,5") }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { vm.adjustIntervalIncline(-1.0) }) { Text("−1 %") }
                                OutlinedButton(onClick = { vm.adjustIntervalIncline(1.0) }) { Text("+1 %") }
                            }
                            if (speedOff != 0.0 || incOff != 0.0) {
                                OutlinedButton(onClick = {
                                    vm.saveIntervalOffsets(w.id)
                                    Toast.makeText(ctx, "Correzione salvata nell'allenamento", Toast.LENGTH_SHORT).show()
                                }) { Text("Salva la correzione nell'allenamento") }
                            }
                            Text(
                                "La correzione si somma a tutti gli step rimanenti (nei limiti di velocità e " +
                                    "pendenza). Con \"Salva\" resta anche per i prossimi allenamenti.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            if (!isRoute) {
                StepPicker(
                    w = w,
                    currentStep = if (p.running) p.stepIndex else startStep,
                    running = p.running,
                    onSelect = { vm.selectStep(it) },
                )
            }

            if (w.video.active) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Calibra video: ripreso a ${fmt(ref)} km/h", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { vm.setVideoRef(w.id, ref - 0.5) }) { Text("−0,5") }
                            OutlinedButton(onClick = { vm.setVideoRef(w.id, ref + 0.5) }) { Text("+0,5") }
                        }
                        Text(
                            "Se il video scorre troppo veloce, aumenta il valore; se è troppo lento, diminuiscilo.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}


/** Elenco dei blocchi/step: tocca per saltare subito (in corso) o per scegliere da dove partire (da fermo). */
@Composable
fun StepPicker(w: Workout, currentStep: Int, running: Boolean, onSelect: (Int) -> Unit) {
    var expanded by remember(w.id) { mutableStateOf<Set<Long>>(emptySet()) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Salta a uno step", style = MaterialTheme.typography.titleSmall)
            Text(
                if (running) {
                    "Tocca un blocco o uno step per saltarci subito, senza attendere quelli intermedi. " +
                        "Velocità e pendenza passano al nuovo step con una rampa di pochi secondi."
                } else {
                    "Scegli da quale blocco o step partire, poi premi Avvia."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            var flat = 0
            w.blocks.forEach { b ->
                val blockStart = flat
                val blockEnd = flat + b.steps.size * b.repeat
                flat = blockEnd
                if (b.steps.isEmpty()) return@forEach
                val isCurrent = currentStep in blockStart until blockEnd
                val label = "${b.name}${if (b.repeat > 1) " ×${b.repeat}" else ""} · step ${blockStart + 1}–$blockEnd"
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (isCurrent) {
                        Button(onClick = { onSelect(blockStart) }, modifier = Modifier.weight(1f)) {
                            Text(label, maxLines = 1)
                        }
                    } else {
                        OutlinedButton(onClick = { onSelect(blockStart) }, modifier = Modifier.weight(1f)) {
                            Text(label, maxLines = 1)
                        }
                    }
                    TextButton(onClick = {
                        expanded = if (b.id in expanded) expanded - b.id else expanded + b.id
                    }) { Text(if (b.id in expanded) "▲" else "▼") }
                }
                if (b.id in expanded) {
                    b.steps.forEachIndexed { i, st ->
                        val cur = isCurrent && (currentStep - blockStart) % b.steps.size == i
                        TextButton(onClick = { onSelect(blockStart + i) }, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "${if (cur) "▶ " else ""}Step ${blockStart + i + 1} · ${fmt(st.speedKmh)} km/h · " +
                                    "${fmt(st.inclinePct)} % · ${mmss(st.durationSec)}",
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Importa un allenamento dal JSON del Treadmill Workout Planner: da file oppure incollando il testo. */
@Composable
fun ImportDialog(vm: TapisViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                msg = ""
            } catch (e: Exception) {
                msg = "Impossibile leggere il file: ${e.message}"
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Importa allenamento (JSON)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Scegli file .json") }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; msg = "" },
                    label = { Text("...oppure incolla il JSON") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 240.dp),
                )
                if (msg.isNotEmpty()) Text(msg, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            if (done) {
                TextButton(onClick = onDismiss) { Text("Chiudi") }
            } else {
                TextButton(
                    onClick = {
                        msg = vm.importWorkout(text)
                        done = msg.startsWith("Importato")
                    },
                    enabled = text.isNotBlank(),
                ) { Text("Importa") }
            }
        },
        dismissButton = { if (!done) TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

/** Nome del file video (ultimo pezzo del percorso o dell'URI). */
fun videoFileName(ctx: Context, src: String): String {
    val uri = android.net.Uri.parse(src)
    if (uri.scheme == "content") {
        try {
            ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) return n
                }
            }
        } catch (_: Exception) {
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
        ?: src.substringAfterLast('/')
}
