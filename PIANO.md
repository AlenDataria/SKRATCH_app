# App lettore musicale YouTube – Piano

Oct 26, 2026 · @Alen

## Obiettivo

Un'app Android personale (solo per il mio telefono) che cerca canzoni su YouTube, genera i mix che YouTube propone a partire da una canzone, scarica le canzoni e le riproduce anche offline. Lo sviluppo si fa su un PC Windows.

Scelte chiave:

- **Una sola libreria fa quasi tutto:** yt-dlp (tramite youtubedl-android) gestisce ricerca, lettura dei mix e download. Si aggiorna dall'interno dell'app quando YouTube cambia qualcosa.
- **Il mix di una canzone non richiede login:** se l'ID della canzone è `dQw4w9WgXcQ`, il suo mix è la playlist `RDdQw4w9WgXcQ`.
- **Il login serve solo per i mix personali** ("Il mio mix", basati sui miei gusti). Si fa con una pagina di login di Google dentro l'app; i cookie salvati vengono passati a yt-dlp.
- **Ogni tappa termina con qualcosa che funziona davvero sul telefono.** Il login arriva per ultimo perché è la parte più fragile.

## Strumenti e librerie

| Pezzo | Strumento | A cosa serve |
| --- | --- | --- |
| Ambiente di sviluppo | Android Studio (gratis, per Windows) | Scrivere il codice, compilarlo, installare l'app sul telefono |
| Linguaggio e interfaccia | Kotlin + Jetpack Compose | Il modo standard di fare app Android oggi |
| Ricerca, mix, download | [youtubedl-android](https://github.com/yausername/youtubedl-android) (contiene yt-dlp) | Cerca con `ytsearch20:testo`, legge le playlist `RD<id>`, scarica l'audio |
| Riproduzione | Media3 (ExoPlayer + MediaSession) | Player con la notifica, i comandi nella schermata di blocco e le cuffie Bluetooth |
| Login | WebView di Android | Pagina di login di Google dentro l'app, da cui si salvano i cookie |
| Installazione | APK installato via cavo USB | Niente Play Store: l'app resta solo sul mio telefono |

Se yt-dlp risulta troppo lento per ricerca e mix (2-5 secondi per ogni chiamata), queste due funzioni si possono passare a [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor), che è più veloce; yt-dlp resterebbe solo per i download.

## Tappa 0: preparare Windows e il telefono

Fatto quando: un'app "Ciao mondo" creata su Windows si apre sul mio telefono.

- [x] Scaricare e installare Android Studio da [developer.android.com/studio](https://developer.android.com/studio), con le opzioni predefinite (scarica anche l'SDK di Android)
- [x] Sul telefono: Impostazioni → Info sul telefono → toccare 7 volte "Numero build" per attivare le **Opzioni sviluppatore**
- [x] Nelle Opzioni sviluppatore: attivare **Debug USB**
- [x] Collegare il telefono al PC con un cavo che trasferisce dati (non solo ricarica) e accettare il messaggio "Consenti debug USB" sul telefono
- [x] Se Windows non riconosce il telefono: installare il driver USB del produttore (Samsung, Xiaomi, ecc.) (non è servito)
- [x] In Android Studio: New Project → **Empty Activity** (Compose), linguaggio Kotlin
- [x] Premere Run (triangolo verde) con il telefono selezionato in alto

Telefono: Xiaomi Mi 11i (M2012K11G), Android 14 (API 34). App: package `com.alen.musicapp`, minSdk 24.

Note:
- Sugli Xiaomi serve anche **Installa tramite USB** nelle Opzioni sviluppatore, e a ogni installazione va confermato l'avviso sul telefono.
- La prima compilazione dura circa 5 minuti, la sincronizzazione Gradle circa 9.

## Tappe 1-6

Ogni tappa parte solo quando la precedente funziona sul telefono.

- [x] **1. Ricerca.** Una casella di testo e una lista di risultati (titolo, artista, durata, miniatura). Si usa yt-dlp con `ytsearch20:<testo>`. Fatto quando: scrivo il nome di una canzone e vedo i risultati.
  - Note: youtubedl-android 0.18.1 (`io.github.junkfood02.youtubedl-android`); yt-dlp si aggiorna da solo alla prima ricerca dopo l'apertura dell'app, che per questo è più lenta. APK solo arm64 (circa 30 MB). Le miniature si scaricano senza cache.
- [x] **2. Mix da una canzone.** Toccando un risultato si apre il suo mix (playlist `RD<id>`) con l'elenco dei brani. Fatto quando: il mix mostrato corrisponde a quello che YouTube propone per la stessa canzone. Qui si verifica anche che yt-dlp legga correttamente i mix.
  - Note: yt-dlp legge i mix senza login. Un mix completo è di circa 300 brani e richiedeva circa 20 secondi; ora si leggono solo i primi 50 (`-I :50`), in circa 5 secondi. Ogni 25 brani in più costano circa 1,5 secondi.
- [x] **3. Player in streaming.** Toccando un brano parte subito, senza scaricarlo: yt-dlp trova l'indirizzo del solo audio e Media3 (ExoPlayer + MediaSession) lo riproduce, con play/pausa/avanti/indietro, notifica e comandi nella schermata di blocco. In un mix i brani passano uno dopo l'altro. Fatto quando: la musica continua a schermo spento e risponde ai tasti delle cuffie.
- [x] **4. Download.** Pulsante per scaricare una canzone o l'intero mix in audio (m4a/opus) nella cartella Musica, con la barra di avanzamento. Il download continua in background. Nell'app c'è una **sezione Download** con i brani scaricati, da cui si ascoltano offline. Il player usa il file scaricato quando c'è. Fatto quando: i file sono nel telefono, si ascoltano dalla sezione Download in modalità aereo e si aprono con un altro lettore.
  - Note: file in `Musica/Music_app` con nome `Titolo [id].m4a` (opzione `--no-part`, perché la cartella Musica accetta solo file audio). L'elenco dei brani scaricati sta in `downloads.json`, nella memoria privata dell'app. Ancora da fare: eliminare i brani dall'app, scrivere titolo e artista nei file (serve FFmpeg), coda dei download che sopravviva alla chiusura dell'app, permesso per la notifica.
- [x] **5. Login e mix personali.** Login con Google in una WebView, salvataggio dei cookie, passaggio dei cookie a yt-dlp, schermata con "Il mio mix" e gli altri mix personali. Fatto quando: vedo nell'app gli stessi mix personali che vedo nella home di YouTube.
  - Note: il login passa togliendo dal user agent della WebView i segni `; wv` e `Version/…`. I cookie stanno in `files/cookies.txt`, nella memoria privata dell'app. La scheda "Per te" legge la home con yt-dlp `:ytrec` e tiene solo i mix (id `RD…`); "Il mio mix" è `RDMM<id>` e si apre da `watch?v=<id>&list=RDMM<id>`: senza cookie torna generico. Con l'accesso fatto, anche ricerca e mix delle canzoni usano i cookie; streaming e download restano anonimi. I mix di YouTube Music (Supermix ecc.) non ci sono: yt-dlp non legge quella home.
- [ ] **6. Extra.** Ricevere i link dal pulsante Condividi di YouTube, libreria dei mix salvati, pulsante "aggiorna yt-dlp", grafica. Da decidere quando ci arrivo.
  - **Da fare la prossima volta:**
    - Pulsante **Elimina** sui brani nella sezione Download (cancella il file da `Musica/Music_app` e lo toglie dall'elenco).
    - **Playlist**: crearne di proprie e aggiungerci brani, anche non scaricati.
    - **Aggiungi alla coda**: mettere un brano dopo quello in ascolto o in fondo alla coda, anche se non è scaricato (lo streaming lo gestisce già il player).
  - Ricerca mentre scrivi: i risultati compaiono e cambiano a ogni lettera. Con yt-dlp (2-5 secondi a ricerca) sarebbe lenta e pesante; da fare passando la ricerca a NewPipeExtractor, oppure mostrando i suggerimenti di YouTube mentre scrivo e cercando solo alla scelta. Decidere dopo la tappa 2, vista la velocità reale dei mix.

## Rischi e limiti noti

- **API non ufficiali:** YouTube cambia spesso il suo funzionamento interno. Quando qualcosa smette di funzionare, di solito basta aggiornare yt-dlp.
- **Velocità:** yt-dlp su Android impiega 2-5 secondi per ogni ricerca o mix.
- **Login nella WebView:** a volte Google lo rifiuta con il messaggio "questo browser potrebbe non essere sicuro". Ci sono soluzioni, da vedere alla tappa 5.
- **Sicurezza dei cookie:** danno accesso completo all'account. Restano solo nell'app; valutare un account Google secondario.
- **Termini di servizio:** scaricare da YouTube li viola. Per uso personale il rischio pratico è basso, ma Google può limitare l'account usato.
- **Da verificare in pratica:** la lettura dei mix `RD<id>` (tappa 2) e il login via WebView (tappa 5).

## Come riprendere con Claude sul PC Windows

Con Claude nel browser posso chiedere spiegazioni e farmi scrivere il codice da incollare in Android Studio. Con **Claude Code** installato su Windows, invece, Claude può creare e modificare direttamente i file del progetto: è la soluzione più comoda per chi non ha mai programmato app.

Messaggio per iniziare una nuova chat:

> Sto costruendo un'app Android personale seguendo questo piano: \[link a questo documento\]. Sono su Windows e non ho mai fatto app. Partiamo dalla tappa 0: la versione di Android del mio telefono è \_\_\_. Guidami un passo alla volta.

Dopo ogni tappa completata: spuntare la casella in questo documento e annotare sotto la tappa eventuali problemi incontrati.
