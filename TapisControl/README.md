# Tapis Control (v0.33)

App Android (Kotlin + Jetpack Compose) per comandare un tapis roulant FTMS via Bluetooth LE
(testata sulla carta per Lotto Pace G600: espone il servizio Fitness Machine 0x1826).

## Come aprirla
1. Android Studio (Ladybug o piu' recente) -> File > Open -> cartella `TapisControl`.
2. Attendi il Gradle sync (scarica Gradle 8.9 e le dipendenze).
3. Collega il telefono (debug USB attivo) e premi Run.

## Uso
- Scheda Connessione: "Cerca tapis roulant", tocca il dispositivo, attendi "Pronto".
  Il log mostra le caratteristiche trovate e le risposte del tapis roulant a ogni comando.
- Scheda Manuale: Start/Stop, velocita' e inclinazione con +/-, limite massimo di velocita'.
- Scheda Allenamento: lista di step (minuti, km/h, %), Avvia/Pausa/Stop.
  Tra uno step e l'altro la variazione e' graduale (6 s); a fine allenamento defaticamento a 2 km/h e stop.

## Note
- Lo schermo resta acceso durante l'uso: in questa versione non c'e' un servizio in background.
- Se il tapis roulant risponde "non supportato" a velocita'/inclinazione, controlla il log.
- Tieni sempre la chiave di sicurezza del tapis roulant a portata di mano.

## Compilare l'APK senza Android Studio (GitHub Actions)
1. Crea un account su github.com e un nuovo repository privato.
2. Carica tutto il contenuto della cartella `TapisControl` (compresa la cartella nascosta `.github`).
3. Vai nella scheda Actions: parte da solo il workflow "Build APK" (oppure Run workflow).
4. A fine build (circa 5-10 minuti) apri l'esecuzione e scarica l'artefatto `TapisControl-apk`: dentro c'e' `app-debug.apk`.
5. Sul telefono: copia l'APK, aprilo e consenti l'installazione da origini sconosciute.

## Novita' v0.2
- Scheda **Allenamenti**: piu' allenamenti con nome (nuovo, modifica, duplica, elimina), ognuno fatto di blocchi
  ripetibili ("Ripeti x N"). I blocchi si possono salvare in una libreria e riusare in altri allenamenti.
- **Video collegato** a ogni allenamento: file del telefono (velocita' di riproduzione continua) oppure link YouTube
  (lettore ufficiale incorporato, velocita' a scatti 0.25-2x). Si indica la velocita' a cui e' stato girato il video;
  durante l'allenamento il video segue la velocita' reale del tapis roulant e si ferma quando il nastro e' fermo.
- Scheda **In corso**: video, dati live, progresso, Pausa/Stop e calibrazione della velocita' di ripresa.
- Firma fissa dell'APK (`app/debug.keystore`): dalla v0.2 in poi gli aggiornamenti si installano sopra la
  versione precedente senza perdere gli allenamenti. (La prima volta va disinstallata la v0.1.)

## Aggiornare il repository su GitHub
Add file > Upload files, trascina la cartella `app` (sovrascrive i file esistenti), Commit changes.
La compilazione parte da sola nella scheda Actions.

## Novita' v0.3 - Percorso virtuale
- Nell'editor di un allenamento scegli **Intervalli** (come prima) oppure **Percorso video**.
- In **Percorso video** la velocita' la decidi tu con i pulsanti −1 / −0,1 / +0,1 / +1 nella scheda *In corso*
  (il video la segue); la **pendenza segue il profilo** del percorso: elenco di punti "minuto del video -> %",
  interpolati tra un punto e il successivo.
- Il profilo si scrive a mano nell'editor, oppure si **registra guardando il video**: regola la pendenza con −1/+1
  e premi "Registra pendenza qui" (salva un punto alla posizione corrente del video).
- Se correggi la pendenza a mano, vale fino al prossimo cambio previsto dal profilo.
- Funziona con video su file e con YouTube (la posizione viene letta dal lettore).
- Se il video e' piu' corto del percorso, riparte da capo (e anche il profilo riparte).
- Gli allenamenti salvati con la v0.2 restano validi. Si installa sopra la v0.2 (stessa firma).

## Novita' v0.4 - Importa allenamenti JSON
- Scheda **Allenamenti** > **Importa JSON**: scegli un file `.json` oppure incolla il testo generato dal
  Treadmill Workout Planner (chiavi `units`, `speedUnit`, `name`, `segments`).
- Ogni segmento diventa un blocco; le rampe (velocita'/pendenza che cambiano) sono spezzate in step lunghi quanto
  `speedInterval` / `inclineInterval` (60 s se mancano), cosi' il tapis roulant le segue gradualmente.
- Supporta velocita' (km/h, mph) e passo (M:SS), metrico e imperiale: tutto convertito in km/h.
- Le zone cardio (`targetHRZone`, `recoveryHRZone`...) vengono ignorate: l'app non le gestisce.
- La pendenza durante gli allenamenti a intervalli ora procede a passi di **0,5 %** (prima interi).
- Il limite massimo di velocita' (scheda Manuale) vale anche per gli allenamenti importati: impostalo a 6,5 km/h
  per il tuo tapis roulant. Si installa sopra la v0.3 (stessa firma).

### Percorso virtuale con velocita' guidata dal video (v0.4)
- Ogni punto del profilo ha ora anche una **velocita' (km/h)** facoltativa: velocita' e pendenza seguono il
  video e vengono interpolate tra un punto e il successivo.
- La velocita' cambia al massimo di 0,3 km/h ogni 2 s e non supera mai il limite massimo impostato.
- Punto senza velocita' = velocita' a controllo manuale come prima. Gli allenamenti v0.3 restano validi.
- **Registra punto qui** salva insieme velocita' e pendenza correnti alla posizione del video.
- Una correzione manuale vale fino al prossimo cambio previsto dal profilo.

### Pianificare con Claude (v0.4)
- Scheda **Allenamenti** > **Copia prompt per Claude**: copia negli appunti la guida per generare l'allenamento
  (con il limite di velocita' impostato e la pendenza massima letta dal tapis roulant, o 8 % se non connesso).
- Incollala in una chat con Claude, rispondi alle domande, copia il JSON finale e usa **Importa JSON**.

## Novita' v0.5 - Comandi affidabili e limite di pendenza
- **Partenza**: dopo Start l'app aspetta che il nastro si muova davvero (il tapis fa un conto alla rovescia)
  prima di inviare velocita' e pendenza. Prima il comando poteva arrivare troppo presto e venire ignorato
  (il tapis restava a 1 km/h).
- **Verifica e ripetizione**: se dopo 6 s la velocita' (o la pendenza) letta dal tapis non corrisponde a quella
  richiesta, il comando viene ripetuto (max 5 volte, solo a nastro in movimento, mai in pausa o a nastro fermo).
  Se non basta, lo scrive nel log (scheda Connessione).
- **Limite massimo di pendenza** (scheda Manuale, predefinito 8 %): vale per intervalli, percorso video e comandi
  manuali. Insieme al limite di velocita' viene applicato direttamente a ogni comando Bluetooth.
- Si installa sopra la v0.4 (stessa firma).

## Novita' v0.6 - Il video non si perde piu' cambiando scheda
- Prima, uscendo dalla scheda *In corso* il lettore video veniva chiuso e al ritorno ripartiva da 0:00.
- Ora l'app ricorda la posizione: mentre sei su un'altra scheda il video "scorre" in modo virtuale alla velocita'
  reale del tapis roulant (e il profilo di pendenza/velocita' del percorso continua a seguirlo); al ritorno il
  video riparte dal punto giusto, anche per YouTube. Se il video e' piu' corto del percorso, riparte da capo.
- La posizione si azzera solo quando avvii un nuovo allenamento.
- Si installa sopra la v0.5 (stessa firma).

## Novita' v0.7
- **Percorso video: le correzioni manuali restano.** Ogni volta che durante il percorso tocchi i tasti di velocita'
  o pendenza, il valore viene registrato da solo come punto del profilo alla posizione corrente del video. Prima
  il profilo, che continua a interpolare tra i punti, riportava la velocita' ai valori precedenti dopo pochi secondi.
- **Video nella scheda Manuale**: scegli un file o un link YouTube; il video scorre alla velocita' reale del tapis
  roulant e la calibrazione ("ripreso a ... km/h") si regola con -0,5 / +0,5. Viene ricordato anche a app chiusa.
- Si installa sopra la v0.6 (stessa firma).

## Novita' v0.8 - Correzioni manuali negli allenamenti a intervalli
- Nella scheda *In corso*, durante un allenamento a **Intervalli** (come i JSON importati) ci sono ora i tasti di
  correzione: velocita' -0,5 / -0,1 / +0,1 / +0,5 km/h e pendenza -1 / -0,5 / +0,5 / +1 %.
- La correzione si somma a tutti gli step rimanenti, quindi non "torna" al valore programmato al cambio di step.
  Resta nei limiti massimi di velocita' e pendenza.
- **Salva la correzione nell'allenamento** la scrive in tutti gli step: i prossimi allenamenti partiranno da li'.
- Include le novita' della v0.7 (punti del percorso registrati da soli, video nella scheda Manuale).
- Si installa sopra la v0.6 o v0.7 (stessa firma).

## Novita' v0.9 - Comandi Bluetooth in sequenza
- Il tapis roulant ignora un comando quando ne riceve un altro subito dopo (nel log: nessuna "Risposta a op 0x2"
  per la velocita'). Ora ogni comando di controllo aspetta la risposta del tapis (max 1,5 s) e una breve pausa
  prima del successivo.
- Se un comando di velocita' o pendenza e' ancora in coda quando ne arriva uno piu' recente, viene sostituito:
  toccare piu' volte +0,1 non intasa la coda.
- Se il tapis non applica il valore, la ripetizione parte dopo 3 s (prima 6 s).
- Si installa sopra la v0.8 (stessa firma).

## Novita' v0.10
- **L'app non forza piu' i valori cambiati dalla console del tapis roulant.** La verifica dei comandi (v0.5)
  ripeteva la velocita' richiesta ogni volta che il valore letto era diverso, anche se l'avevi cambiato tu dalla
  console: la riportava a 3 km/h per 5 volte. Ora ripete il comando solo finche' il valore non e' stato raggiunto
  la prima volta; se poi cambia (console), lo scrive nel log e non lo forza piu'. Lo stesso per la pendenza.
- **Pendenza a passi di 0,5 %** anche nei tasti della scheda Manuale e del Percorso video (-1, -0,5, +0,5, +1) e
  nel profilo del percorso (prima era a numeri interi).
- Si installa sopra la v0.9 (stessa firma).

## Novita' v0.11 - Pendenza a passi interi (1 %)
- Il tapis roulant cambia pendenza di **1 % per volta** (console, manubrio, Bluetooth): i mezzi punti della v0.10
  non servivano. Tolti i tasti da 0,5 %.
- Ogni pendenza (intervalli, percorso, correzioni, import JSON, comandi) e' arrotondata al numero intero piu'
  vicino, e mai oltre il limite massimo. Il cursore del limite di pendenza va a numeri interi.
- "Copia prompt per Claude" ora chiede pendenze intere. Nel codice il passo e' `INCLINE_STEP` (Workout.kt).
- Si installa sopra la v0.10 (stessa firma).

## Novita' v0.12 - Step numerati in modo progressivo
- Nell'editor dell'allenamento gli step sono numerati 1, 2, 3... su tutto l'allenamento, e non ripartono da 1 in
  ogni blocco. Un blocco ripetuto (Ripeti x N) conta i suoi step una sola volta nell'editor; la scheda *In corso*
  conta invece anche le ripetizioni (Step X/Y).
- Si installa sopra la v0.11 (stessa firma).

## Novita' v0.13 - Numeri degli step coerenti con "In corso"
- Sotto il nome di ogni blocco ripetuto (o preceduto da blocchi ripetuti) l'editor mostra la numerazione della
  scheda *In corso*, ripetizioni comprese. Esempio: "In corso: step 5-12 (2 step x 4 ripetizioni)".
- Si installa sopra la v0.12 (stessa firma).

## Novita' v0.14 - Percorso animato al posto del video
- Nuova scelta **Animazione** accanto a Nessuno / File / YouTube (nell'editor dell'allenamento e nella scheda
  Manuale): un sentiero con alberi, colline, nuvole e montagne disegnato dall'app, senza file video.
- Scorre alla **velocita' reale** del tapis roulant, si ferma quando il nastro e' fermo e si inclina con la
  **pendenza** letta dal tapis: segue quindi qualsiasi allenamento JSON e le correzioni manuali, e non finisce mai.
- Sopra l'animazione: velocita', pendenza e (negli Intervalli) nome del blocco e numero dello step.
- Funziona anche col Percorso video: "Ripreso a ... km/h" definisce la scala del profilo (secondi equivalenti).
- Si installa sopra la v0.13 (stessa firma).

## Novita' v0.15 - Salto a uno step qualsiasi
- Scheda *In corso* (allenamenti a **Intervalli**): nuovo riquadro **Salta a uno step**. Ogni blocco ha un pulsante
  (nome, ripetizioni, intervallo di step) e una freccia per aprire i suoi step uno per uno.
- Durante l'allenamento, toccando un blocco o uno step l'allenamento salta subito li', senza attendere gli step
  intermedi, anche in pausa. Velocita' e pendenza passano al nuovo step con la solita rampa di 6 s dai valori in
  corso; il tempo rimanente si ricalcola. Le correzioni manuali restano attive.
- Da fermo, la stessa scelta imposta lo step di partenza: il pulsante diventa "Avvia dallo step N".
- Per un blocco ripetuto il salto porta alla prima ripetizione.
- Si installa sopra la v0.14 (stessa firma).

## Novita' v0.16 - Schermo intero, nuova animazione, piu' dati
- **Schermo intero in orizzontale**: nella scheda *In corso*, con animazione o video attivi, ruotando il telefono
  l'immagine occupa tutto lo schermo (barre di sistema nascoste: si richiamano con uno swipe dal bordo). I dati e i
  comandi (Avvia/Pausa/Stop, velocita' e pendenza) sono sovrapposti e si adattano a qualsiasi schermo.
  Pulsanti in alto a destra: **Nascondi comandi** e **Esci** (con "Schermo intero" si rientra; ruotando in
  verticale si riarma da solo). Vale anche per i video da file e YouTube.
- **Dati sull'immagine** (anche nel riquadro in verticale per l'animazione): velocita', pendenza, battiti (se il tapis
  li rileva), distanza (a tutto schermo), nome e numero dello step, **tempo al prossimo step** con i suoi km/h e %,
  **tempo trascorso** (la pausa non conta) e **tempo rimanente** totale.
- **Animazione rinnovata**: sentiero con curve e colline, foschia in lontananza, alberi (tondi, pini), cespugli,
  sassi e fiori, nuvole su due livelli, uccelli, sole con alone, tre fasce di montagne. Si adatta a qualsiasi
  proporzione dello schermo (anche 20:9 in orizzontale).
- **Ruotando lo schermo non si torna piu' alla scheda Connessione**: l'app resta sulla scheda in uso (e il
  video/allenamento non vengono interrotti).
- Non incluso: lo schermo intero della scheda *Manuale*.
- Si installa sopra la v0.15 (stessa firma).

## Novita' v0.17 - Curve piu' marcate nell'animazione
- Il sentiero ora ha curve ben visibili (raggio medio 50-60 m, con S e cambi di direzione) invece di lievi ondulazioni.
- Gli alberi e il paesaggio seguono le curve; il resto e' invariato rispetto alla v0.16.

## Novita' v0.18 - Schermo intero anche nella scheda Manuale
- Nella scheda *Manuale*, con animazione o video scelti, ruotando il telefono in orizzontale l'immagine occupa tutto
  lo schermo, con i dati (velocita', pendenza, battiti, distanza, tempo trascorso) e i comandi manuali
  (Start/Stop, velocita' -1/-0,1/+0,1/+1, pendenza -1/+1 %). Pulsanti **Nascondi comandi** e **Esci** in alto a destra;
  con "Schermo intero" si rientra (ruotando in verticale si riarma da solo).
- Si installa sopra la v0.17 (stessa firma).

## Novita' v0.19 - Schermo intero piu' discreto
- A schermo intero (In corso e Manuale) i dati e i pulsanti sono piu' piccoli (caratteri ~30 % piu' piccoli,
  pulsanti bassi 32 dp) per lasciare libera l'immagine. Resta visibile anche la distanza.

## Novita' v0.20 - Step precedente/successivo a schermo intero
- Nello schermo intero di *In corso* (allenamento a intervalli) il pannello comandi ha i pulsanti
  **Precedente** e **Successivo** (con indicazione "Step n/N"): saltano subito allo step scelto.
- Il tempo al prossimo step ("Prossimo step tra mm:ss (km/h - %)", oppure "Fine allenamento tra" all'ultimo) e'
  ora in grassetto e piu' grande; il tempo "Totale trascorso" e il "Rimane" sono sulla stessa riga in basso a sinistra.

## Novita' v0.31 - Via il contapassi, pausa dalla console, comandi grandi
- **Contapassi rimosso** (stima non affidabile; il tapis non li invia via Bluetooth). Questa versione riparte dalla
  v0.20: tolti anche i passi previsti, la taratura del passo e la diagnostica Bluetooth.
- **Pausa dalla console / chiave di sicurezza:** se durante un allenamento (a step o percorso) il nastro resta fermo per
  3 secondi, l'app mette l'allenamento in pausa da sola (compare "Riprendi"). Se poi il nastro riparte (START della
  console, Start dell'app) l'allenamento riprende da solo rimandando velocita' e pendenza dello step; oppure si puo'
  premere "Riprendi" nell'app.
- **Comandi a schermo intero piu' grandi:** colonna verticale sul lato destro con pulsanti alti 52 dp (Avvia/Pausa, Stop,
  step precedente/successivo, velocita' -0,5/+0,5 e -0,1/+0,1, pendenza -1/+1). "Nascondi" li toglie lasciando solo
  "Comandi" e "Esci"; stessa cosa nello schermo intero della scheda Manuale.

## Novita' v0.32 - Calorie e segni sui comandi
- **Calorie** (kcal totali dal tapis, FTMS "Expended Energy") tra gli indicatori in alto a sinistra a schermo intero e
  nei dati dal tapis (Manuale e In corso).
- Comandi a schermo intero: pulsanti con testo piu' corto (**-** e **+** ben visibili, "Nascondi" non piu' tagliato)
  e intestazioni "VELOCITA' (km/h)" e "PENDENZA (%)" sopra le coppie di pulsanti.

## Novita' v0.33 - Nuova icona
- Icona adattiva (Android 8+, con versione monocromatica per le icone a tema di Android 13+): omino che cammina in
  salita su un tapis, su sfondo sfumato verde acqua-blu. Sorgenti in `res/drawable/ic_launcher_*.xml` e
  `res/mipmap-anydpi-v26/`. Dopo l'aggiornamento il launcher puo' impiegare qualche secondo per mostrarla.

## Novita' v0.34 - Tempo allineato al tapis e prossimo step

- Il tempo dell'allenamento ora e' misurato con l'orologio e non contando i giri del ciclo: prima l'app restava
  indietro di qualche secondo ogni minuto rispetto al tapis. Il tempo di pausa non viene contato.
- "Totale trascorso" mostra il tempo del tapis (quello della console), cosi' i due numeri coincidono.
- Nella scheda In corso (verticale) compaiono "Prossimo step tra mm:ss (velocita' · pendenza)", o "Fine
  allenamento tra" nell'ultimo step, e "Totale trascorso · rimanente".

## Novita' v0.35 - Durata del prossimo step

- Accanto a "Prossimo step tra mm:ss" compare anche la durata dello step successivo
  (es. "5,0 km/h · 3 % · dura 5:00"), sia a schermo intero sia nella scheda In corso.

## Novita' v0.36 - Tempo rimanente del video

- Con i video locali e YouTube compare "Video: rimangono mm:ss" (in minuti, non in Mb): a schermo intero
  sotto i dati dell'allenamento, e nella scheda In corso sotto il video ("rimangono mm:ss su mm:ss").
- E' il tempo del video, che scorre piu' veloce o piu' piano in base alla velocita' del tapis rispetto
  alla velocita' di riferimento; arrivato alla fine il video riparte da capo.

## Novita' v0.37 - Il video segue i salti di step

- Quando si passa a un altro step (pulsanti precedente/successivo, o elenco step) il video avanza o torna
  indietro dello stesso tempo di cui salta l'allenamento (video locali e YouTube; non l'animazione).
  Esempio: mancano 40 s alla fine dello step e premi "successivo" -> il video avanza di 40 s.
- Il nome dello step in corso (il nome del blocco) compare insieme al tempo residuo: nella scheda In corso
  ("Intervalli · Step 3/12 · restano 0:45") e a schermo intero.

## Novita' v0.38 - Avviso prima del cambio di step o blocco

- Prima della fine di ogni step l'app avvisa del cambio in arrivo, con due avvisi indipendenti:
  - suono: 1 bip per il passaggio a uno step dello stesso blocco, 3 bip per un nuovo blocco o per la fine
    dell'allenamento (volume multimediale del telefono);
  - visivo: fascia lampeggiante con il conto alla rovescia e i valori del prossimo step
    (arancione = nuovo step, viola = nuovo blocco o fine).
- Interruttori "Suono" e "Visivo" e anticipo (5, 10, 15 o 20 s) nella scheda In corso; a schermo intero
  due pulsanti rapidi (campanella e occhio). Le scelte restano salvate.
- Per step brevi l'anticipo si riduce a meta' della durata dello step.

## Novita' v0.39 - Preavviso piu' breve

- L'anticipo dell'avviso si sceglie tra 3 e 5 secondi (predefinito 5 s); i valori salvati piu' lunghi tornano a 5 s.

## Novita' v0.40 - Transizioni graduali tra gli step

- Velocita' e pendenza cambiano gradualmente all'inizio di ogni step (e quindi anche tra i blocchi): la
  durata della transizione si sceglie nella scheda In corso tra 6, 10, 15, 20 e 30 s (predefinito 15 s,
  prima era fissa a 6 s). La transizione non supera meta' della durata dello step. La pendenza segue il
  passo del tapis (1 % per volta). La scelta resta salvata e vale anche durante un allenamento in corso.

## Novita' v0.41 - Musica

- Musica: scheda "Musica" (In corso e Manuale) per scegliere uno o piu' file audio del telefono, con
  play/pausa, brano precedente/successivo, volume e "Svuota"; l'elenco resta salvato. "Apri app musicale" apre
  l'app musicale predefinita (Spotify, YouTube Music...): l'audio di un'altra app si mescola con l'app.
- "Silenzia l'audio del video": per sentire solo la musica (video locali e YouTube). A schermo intero un
  pulsante rapido per musica (play/pausa, brano successivo) e per il silenzio del video.

## Novita' v0.42 - Transizione graduale attivabile e disattivabile

- Interruttore "Transizione graduale tra gli step" nella scheda In corso e pulsante a schermo intero: spenta,
  a ogni cambio di step velocita' e pendenza passano subito ai nuovi valori; accesa, cambiano un po' alla
  volta (durata 6-30 s, predefinita 15 s). Funziona anche durante l'allenamento e resta salvata.

## Novita' v0.44 - Animazione con foto (14 scenari)

- L'animazione procedurale (grafica disegnata dall'app) e' stata tolta: al suo posto 14 scenari fotografici
  (cartella app/src/main/res/drawable-nodpi): vigneti, collina fiorita e al tramonto, bosco con nebbia e al
  tramonto, bosco d'autunno, montagna (sentiero e cresta), lungolago di giorno, lago di notte con barca, giungla
  con cascate, deserto, spiaggia tropicale, campi di lavanda.
- Effetto: la foto "avanza" verso il punto di fuga del sentiero alla velocita' REALE del tapis (zoom continuo e
  senza fine, con dissolvenza fra due copie sfasate), con dondolio a ogni passo; in salita la scena si sposta
  un po' verso il basso. Si ferma quando il tapis e' fermo.
- Scelta dello scenario con menu a tendina nella scheda Video (tipo Animazione), per ogni allenamento e per il
  Manuale. Gli allenamenti gia' salvati con l'animazione passano a "Vigneti toscani".
- Le ore del giorno e gli ambienti disegnati della v0.43 non esistono piu' (le foto hanno gia' la loro luce).


## Novita' v0.45 - Movimento reale in tutti gli scenari
- Tutti i 14 scenari fotografici ora hanno un avanzamento REALE: la foto viene deformata (maglia drawBitmapMesh) come se la
  camera percorresse davvero i metri fatti sul tapis roulant. Ogni punto ha una profondita' stimata (terreno + pareti laterali
  di alberi/filari/rocce): il vicino scorre veloce, il lontano quasi fermo, il cielo resta fermo. Due strati sfasati si
  dissolvono per ripartire all'infinito (ciclo di 4 m). Fermo il tapis, ferma la scena.
- Parametri per scena in `SceneTheme` (Workout.kt): xs (distanza pareti), skyY (altezza cielo fermo), z0 (dolcezza).
- Nuovi scenari AUTOMATICI (dal prototipo V5): Collina (fiorita -> tramonto sopra 3 %), Bosco (nebbia -> tramonto sopra 5 %),
  Montagna (sentiero -> cresta sopra 10 %), Lago (giorno -> notte sopra 6 %), con isteresi e dissolvenza di 1,5 s.
- File modificati: AnimatedRoute.kt, Workout.kt, WorkoutsUi.kt, app/build.gradle.kts, README.md.


## Novita' v0.46 - Luce automatica
- Interruttore "Luce automatica" (scheda video, Animazione, acceso di default): la scena si scalda al tramonto (circa 17-20) e si
  scurisce di notte (circa 20:30-6), secondo l'ora del telefono, con passaggi graduali. Funziona sopra qualsiasi foto, tenendo conto
  della sua luce originale (`SceneTheme.light`): una foto gia' al tramonto non viene scaldata due volte, il lago di notte resta com'e'.
- E' un effetto di colore sopra la foto, non una foto notturna vera; ai cambi di scena e alle dissolvenze si adatta da solo.
- File modificati: AnimatedRoute.kt, Workout.kt, WorkoutsUi.kt, app/build.gradle.kts, README.md.


## Novita' v0.47 - Correzioni registrate per allenamento + video, app piu' leggera
- **Correzioni registrate (allenamenti a step con video).** Durante l'allenamento, quando cambi velocita' o pendenza con i
  pulsanti, dopo 2,5 s dall'ultimo tocco compare un riquadro grande al centro: "Registrare questa correzione? SI / NO"
  (pulsanti da 88 dp, facili da toccare camminando). Senza risposta sparisce dopo 25 s senza registrare nulla.
- La correzione e' salvata come variazione (km/h e %) rispetto ai valori dell'allenamento, dal punto del video in cui l'hai fatta,
  ed e' valida fino alla correzione registrata successiva. Alla volta dopo, sullo stesso allenamento e lo stesso video, scatta
  da sola quando il video passa da quel punto (anche tornando indietro o a ogni giro del video).
- Profilo separato per ogni coppia ALLENAMENTO + VIDEO: lo stesso video usato con un altro allenamento parte da zero.
  Una nuova correzione entro 3 s da una gia' registrata la aggiorna (il riquadro chiede "Aggiornare?").
- Nella scheda In corso: numero di correzioni registrate e pulsante "Cancella le correzioni registrate".
- (Il percorso virtuale/ROUTE registrava gia' i punti da solo: invariato.)
- **App piu' leggera:** restano solo i 4 scenari automatici (collina, bosco, montagna, lago) con le loro 8 foto, ricompresse:
  foto da 14 MB a circa 2,7 MB. Tolti vigneti, autunno, cascate, deserto, spiaggia, lavanda. Un allenamento che usava uno scenario
  tolto passa in automatico alla collina.
- File nuovi/modificati: Adjust.kt (nuovo), TapisViewModel.kt, Workout.kt, WorkoutsUi.kt, RunFullscreen.kt, AnimatedRoute.kt,
  Ui.kt, ManualFullscreen.kt (solo scenario di default), app/build.gradle.kts, README.md; res/drawable-nodpi: 6 foto tolte, 8 ricompresse.


## Novita' v0.48 - Il video parte dal punto giusto
- "Avvia dallo step N": se c'e' un video (file o YouTube) parte dal punto corrispondente, cioe' dopo la somma delle durate degli step
  saltati (come gia' avviene per i salti di step durante l'allenamento). Non vale per l'animazione.
- File modificati: TapisViewModel.kt, app/build.gradle.kts, README.md.


## Novita' v0.49 - Cambi fatti dalla console del tapis
- Se cambi velocita' o pendenza dai pulsanti del tapis (e non dall'app), l'app ora lo riconosce: il valore reale letto dal tapis
  diventa la correzione corrente, e compare la domanda "Registrare questa correzione? SI / NO" (solo con video attivo).
  Prima il cambio veniva solo annotato nel log, senza essere registrato.
- Il rilevamento scatta quando il tapis ha raggiunto il valore richiesto e poi si discosta di oltre 0,4 km/h o 0,6 %.
- File modificati: TreadmillBle.kt, Workout.kt, TapisViewModel.kt, app/build.gradle.kts, README.md.


## Novita' v0.50 - Cambi dal tapis: rilevamento nel ciclo principale
- Il controllo dei cambi dalla console o dai pulsanti sui manici ora sta anche nel ciclo dell'allenamento: se per 3 secondi di
  fila la velocita' letta differisce di oltre 0,5 km/h (o la pendenza di oltre 1 %) da quella comandata, il valore reale diventa
  la correzione corrente e compare "Registrare questa correzione? SI / NO" (solo con video attivo).
- Il controllo parte solo a rampa finita e 6 s dopo l'ultimo comando inviato dall'app, per non confondere i propri cambi con quelli del tapis.
- File modificati: Workout.kt, TapisViewModel.kt, app/build.gradle.kts, README.md.


## Novita' v0.51 - Animazione: ogni allenamento riparte da zero
- Prima il percorso dell'animazione continuava dai metri del giro precedente, mentre la posizione del video (correzioni
  registrate incluse) ripartiva da zero: le correzioni scattavano nei punti sbagliati. Ora ogni nuovo allenamento azzera
  il percorso, come fa il video.
- File modificati: AnimatedRoute.kt, TapisViewModel.kt, WorkoutsUi.kt, RunFullscreen.kt, app/build.gradle.kts, README.md.


## Novita' v0.52 - Scene disegnate con persone, foglie e farfalle
- Tornano le scene disegnate da codice (motore della v0.43: colline, montagna, bosco, lago), con ombre, alberi, nuvole e uccelli.
- Nuove voci nel menu "Scenario": "Disegnata: ..." (collina e prati, montagna, bosco d'autunno, lago e mare).
- Animazioni aggiunte: persone che camminano sul bordo della strada e vengono incontro (il passo segue la velocita' del tapis),
  foglie spinte dal vento a raffiche, farfalle che svolazzano (collina e bosco, di giorno).
- La luce segue l'ora del telefono (giorno, tramonto, sera) se la luce automatica e' accesa.
- Le scene fotografiche restano nel menu, sotto "Automatico".
- File nuovi/modificati: ProcRoute.kt (nuovo), AnimatedRoute.kt, Workout.kt, WorkoutsUi.kt, app/build.gradle.kts, README.md.

## Novita' v0.53 - Solo scene disegnate
- Rimosse tutte le scene fotografiche e le relative immagini: restano collina, montagna, bosco d'autunno e lago/mare, disegnate da codice.
- Gli allenamenti salvati con le vecchie scene fotografiche vengono riportati alla scena disegnata più vicina.

## Novita' v0.54
- Le correzioni di velocità e pendenza valgono solo per lo step in cui sono state fatte: lo step successivo riparte dalla sua preimpostazione.
- Scena disegnata: via le persone che camminavano; uno stormo di uccelli attraversa il cielo; le foglie si alzano a raffiche, non in continuo.

## Novita' v0.55
- Scena disegnata: via del tutto le persone che camminavano.
- Correzioni salvate con "Salva": scritte negli step in corso e non più sommate allo scostamento.
- Pieno schermo con video: i dati compaiono per 4,5 s ogni 10 s, oppure restano visibili col pulsante "Mostra dati".

## Novita' v0.56
- Pieno schermo in orizzontale per i percorsi video senza step: pulsante "Registra punto qui" nel menu laterale, e avviso in alto quando cambi velocità o pendenza.

## Novita' v0.57
- Pieno schermo: comandi vocali "mostra dati" e "chiudi dati" (serve il permesso microfono, si attiva dal pannello laterale).
- Dati automatici selezionabili: ogni 10, 15 o 20 secondi, per 4 o 5 secondi.
- Cambio di velocità registrato già da 0,1 km/h, purché resti stabile per circa 4 secondi (cambi a gradini compresi).

## Novita' v0.58
- Pieno schermo: il pulsante "Mostra dati / Nascondi dati" sta sempre sotto "Esci", anche con il pannello comandi nascosto.

## Novita' v0.59
- Correzione di compilazione nei comandi vocali ("mostra dati" / "chiudi dati").

## Novita' v0.60
- Comando vocale "nascondi dati" accettato insieme a "chiudi dati".
- Registrazione dei cambi dalla console e dai manici: velocità da 0,1 km/h e pendenza da 0,5 %, dopo circa 3 secondi di valore stabile.

## Novita' v0.61
- Percorsi con video senza step: i cambi di velocità e pendenza fatti dalla consolle o dai manici vengono registrati come punti del percorso.

## Novita' v0.62
- Microfono sempre attivo a schermo intero; con i dati automatici il microfono si spegne (uno dei due alla volta).
- Comandi vocali: "velocità più 0,2" / "velocità meno 0,5" (default 0,1), "pendenza più" / "pendenza meno" (1 %), "registra" per il punto del percorso, "mostra dati" / "nascondi dati".

## Novita' v0.63
- "Comandi vocali" è di nuovo un interruttore: attivo solo se selezionato, esclude i dati automatici.
- Allenamenti a step con video locale: gli step vengono scalati perché la durata coincida con quella del video (letta dal file).

## Novita' v0.64
- Allenamento con video locale senza step: l'app crea un unico step della durata del video, alla velocità di riferimento del video.

## Novita' v0.65
- Comandi vocali a schermo intero: "avvia", "pausa", "riprendi", "stop", "esci", "mostra comandi", "chiudi comandi", "sì", "no", "registra".
- "sì" e "no" rispondono all'avviso "Registrare punto?" e all'avviso "Registra punto qui"; "registra" conferma.
- Chip fisso "Comandi vocali attivi" in alto a sinistra quando il microfono è acceso; ascolto più rapido.

## Novita' v0.66
- A schermo intero compare un avviso con la durata letta dal video (o "Durata video non letta"), per capire se l'allineamento è avvenuto.

## Novita' v0.68
- Comandi vocali solo sui risultati finali (niente più esecuzioni ripetute); "pendenza più 3" sale di 3 %; numeri in parola (uno, due, tre...).
- Percorso video: avviso "Registrare punto? Sì / No" al centro dello schermo quando cambi velocità o pendenza; "Registra" e "Sì/No" a voce.
- Percorso video: nota in alto che il percorso segue la posizione del video.

## Novita' v0.69
- A schermo intero con video compare in basso a sinistra il nome del file video in riproduzione.

## Novita' v0.70
- Nella scheda Allenamenti, sotto il nome di ogni allenamento con video locale compare il nome del file video.

## Novita' v0.71
- Nella modifica dell'allenamento, il campo video mostra il nome del file scelto.

## Novita' v0.72
- Il nome del video viene letto dal sistema (non dal numero interno del file), così compare il nome reale del file.

## Novita' v0.73
- Comandi vocali più rapidi: quelli di una parola (avvia, pausa, stop, esci, sì, no, mostra/nascondi dati e comandi) partono anche durante il riconoscimento.
- Conferma visiva: ✅ grande al centro per ogni comando riconosciuto; testo grigio con quanto sentito se il comando non è riconosciuto.
- Il comando "registra" è stato tolto: per registrare un punto si usa "sì" quando compare "Registrare punto?", e "no" per annullare.
- Nuovo pulsante "Cancella tutti i punti" nella modifica del percorso video e nello schermo intero (percorso fermo).

## Novita' v0.74
- Velocita' assoluta a voce: "velocità 4", "velocità 4 punto 1" (km/h reali). Conferma visiva con la velocità impostata.
- Servizio in primo piano: durante un allenamento o un percorso l'app resta attiva (con notifica fissa) anche quando si usa un'altra app. Consigliato: escludere l'app dall'ottimizzazione della batteria (Impostazioni > App > Tapis Control > Batteria > Senza restrizioni).

## Novita' v0.75
- Ripartenza dopo pausa graduale: la velocita' sale in circa 1 minuto (negli intervalli) e, nel percorso video, da 1 km/h con +0,2 km/h ogni 3 secondi fino alla velocita' scelta.

## Novita' v0.76
- Il segno di conferma del comando vocale (✅ o testo grigio) ora compare sopra il video.

## Novita' v0.77
- Correzione di compilazione: il segno di conferma del comando vocale è dentro il riquadro dello schermo intero.

## Novita' v0.78
- Correzione: i cambi di velocità e pendenza fatti dai comandi del tapis (consolle e braccioli) vengono registrati anche più volte di seguito.
- Nel percorso video, pulsante grande "📍 Registra punto" in basso, sempre disponibile durante il percorso.
- Nel percorso video, avviso anticipato del prossimo punto (stesso anticipo impostato per gli intervalli).
- Conferma vocale: segno verde ✔ grande, senza cornici.

## Novita' v0.79
- Transizione graduale anche nel percorso video (pannello laterale, interruttore unico): salita graduale della velocita' ai cambi manuali (a scatti di 0,2 km/h ogni 3 s) e alla ripresa dopo pausa.
- Comando vocale per la pendenza: "inclina più" / "inclina meno" (sostituisce "pendenza").
- Risposte vocali: "affermativo" (sì) e "negativo" (no), anche nel riquadro "Registrare punto?".

## Novita' v0.80
- Pendenza a voce: "salita 2" / "discesa 3" (punti percentuali; "salita" da sola = 1). Sostituisce "inclina".
- Percorso video: ogni nuovo punto (voce o pulsanti, anche dalla consolle) cancella tutti i punti successivi.
- Percorso video: la domanda "Registrare punto?" compare solo dopo un cambio fatto a mano, non all'avvio né per i cambi automatici del profilo.

## Novita' v0.81
- Riquadro di conferma degli intervalli: i pulsanti diventano "AFFERMATIVO" e "NEGATIVO", come i comandi vocali.

## Novita' v0.82
- Pendenza a voce: "su 2" / "giù 3" (punti percentuali); "su" o "giù" da sole = 1.
- Velocità relativa a voce: "accelera 0,5" / "rallenta 1" (default 0,1 km/h). Sostituisce "velocità più/meno".
- Velocità assoluta a voce: "passo 4" / "passo 4 punto 1" (km/h). Sostituisce "velocità 4".

## Novita' v0.83
- Riconoscimento vocale online quando c'e' la rete, con piu' alternative per frase.
- Sinonimi: "sali"/"scendi" per pendenza, "aumenta"/"diminuisci" per la velocità relativa.

## Novita' v0.84
- Nella modifica dell'allenamento la scheda "Audio" è subito dopo la scheda Video: scegli file audio del telefono o apri un'app musicale (Spotify, RaiPlay Sound...).

## Novita' v0.85
- Scheda Audio: "Apri app…" mostra l'elenco (Spotify, YouTube, YouTube Music, altra app musicale) da scegliere ogni volta.

## Novita' v0.86
- Brani per singolo allenamento: nella modifica dell'allenamento "Scegli brani" salva l'elenco solo per quell'allenamento. All'avvio parte quello, al posto della musica generale (che resta per le schede In corso e Manuale).

## Novita' v0.87
- Pendenza: "alza N" (sostituisce "su"/"sali"); "giù N" resta, "scendi N" resta come sinonimo.
- Velocità relativa: "svelto N" aumenta, "lento N" diminuisce (sostituiscono accelera/rallenta/aumenta/diminuisci). Senza numero, 0,1 km/h.

## Novita' v0.88
- Comandi vocali e dati automatici possono essere attivi insieme: attivare i dati automatici non spegne più i comandi vocali.
