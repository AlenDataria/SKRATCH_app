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
- [x] **6. Extra.** Ricevere i link dal pulsante Condividi di YouTube, libreria dei mix salvati, pulsante "aggiorna yt-dlp", grafica. Da decidere quando ci arrivo.
  - **Da fare la prossima volta:**
    - Pulsante **Elimina** sui brani nella sezione Download (cancella il file da `Musica/Music_app` e lo toglie dall'elenco).
    - **Playlist**: crearne di proprie e aggiungerci brani, anche non scaricati.
    - **Aggiungi alla coda**: mettere un brano dopo quello in ascolto o in fondo alla coda, anche se non è scaricato (lo streaming lo gestisce già il player).
  - Ricerca mentre scrivi: i risultati compaiono e cambiano a ogni lettera. Con yt-dlp (2-5 secondi a ricerca) sarebbe lenta e pesante; da fare passando la ricerca a NewPipeExtractor, oppure mostrando i suggerimenti di YouTube mentre scrivo e cercando solo alla scelta. Decidere dopo la tappa 2, vista la velocità reale dei mix.

## Tappe 7-12: livello Spotify

Decise l'11 dicembre 2026. L'algoritmo non lo costruiamo noi: leggiamo quello di YouTube Music (InnerTube, `music.youtube.com/youtubei/v1/...` con i cookie del login, chiamato direttamente come già si fa per gli album dell'artista: ~0,5 s invece dei 2-5 di yt-dlp). Sopra c'è un piccolo algoritmo nostro basato sulla cronologia. Scelte: look simile a Spotify (si lascia SKRATCH/VHS), Coil per le copertine, "Mi piace" e ascolti mandati all'account Google.

- [x] **7. YouTube Music diretto.** Nuovo `YouTubeMusic.kt` che legge le pagine di YouTube Music con i cookie. Fatto quando: l'app mostra, anche come elenco grezzo, le stesse sezioni della home di YouTube Music (Supermix, Mixed for you, Discover mix…).
  - Note: richiesta `youtubei/v1/browse` (`FEmusic_home`, client `WEB_REMIX`) con i cookie di `cookies.txt` e l'intestazione `SAPISIDHASH`; la versione del client si legge da music.youtube.com una volta per avvio. Le righe stanno nella pagina Cerca sotto "Mix per te" e hanno ancora l'aspetto dei vecchi mix. Si legge solo la prima pagina della home; le schede degli artisti sono saltate (tappa 8). Mix, album e brani si aprono ancora con yt-dlp (`YouTube.mix`) e funzionano tutti. Il vecchio lettore yt-dlp `:ytrec` è stato tolto.
- [x] **8. Pagina artista completa.** Foto grande, brani più ascoltati, album, singoli, "Appare in", artisti simili (si aprono), pulsante "Radio artista". Fatto quando: corrisponde alla pagina dello stesso artista su YouTube Music.
  - Note: la pagina è il `browse` di YouTube Music con l'id del canale (`UC…`). Anche i canali delle etichette (es. Carosello Records) hanno una pagina, con solo Video e Playlist: "Vai all'artista" apre il canale di chi ha caricato il video, che non sempre è l'artista. Con l'account, il pulsante Radio non stava dove lo dava la pagina senza login: ora il mix `RDEM…` si cerca in tutta l'intestazione, altrimenti si usa il mix del brano più ascoltato. Gli artisti aperti uno dall'altro formano una pila: Indietro torna all'artista precedente, che però si ricarica dall'inizio. Il vecchio lettore della scheda "Releases" è stato tolto.
- [x] **9. Home e design in stile Spotify.** Righe orizzontali di copertine ("Ascoltati di recente", "I tuoi mix", "Scopri", "Nuove uscite"), barra in basso Home/Cerca/Libreria, mini player sempre visibile, player a schermo intero col colore della copertina, cache delle immagini con Coil. Fatto quando: aprendo l'app vedo subito cosa ascoltare senza cercare.
  - [x] 9a. Barra in basso Home/Cerca/Libreria (Account dall'icona nella Home), Home con righe di copertine, Coil. Mix e artisti si aprono sopra la pagina in cui sono.
  - [x] 9b. Colori grigi di Spotify con l'arancione come accento, titoli in grassetto, mini player a scheda col colore della copertina e barra di avanzamento, player con lo sfondo sfumato dal colore della copertina.
  - [x] Suggerimenti mentre scrivo in Cerca (YouTube Music `music/get_search_suggestions`) e ultima coda che resta alla riapertura (`last_queue.json`, in pausa dove era arrivata).
  - [x] 9c-9e. Tutto nel nuovo stile, senza più etichette VHS né carattere graffiti: righe dei brani con miniatura quadrata e segno "scaricato" (il download è nel menu ⋮), menu ⋮ come pannello dal basso, Libreria con pillole Playlist/Scaricati/Non in playlist e anche le playlist virtuali, pagine playlist/mix/album con copertina grande e play tondo, pagina artista con foto e "Popolari", Account e schermata d'apertura.
  - [x] Ricerca passata a YouTube Music (`search`, ~1 s invece di 2-5, con il risultato migliore), ricerche recenti (`recent_searches.json`), player con barra sottile col pallino e play bianco (Ripeti provato e tolto: non serviva).
- [x] **10. Mix per genere e umore.** Le pagine "Moods & genres" di YouTube Music, più i nostri "Daily Mix 1-4" (artisti più ascoltati raggruppati, con le loro radio unite). Fatto quando: tocco "Rock" o "Daily Mix 2" e parte una lista coerente.
  - [x] Tessere "Mood e momenti" e "Generi" in Cerca con la casella vuota (`FEmusic_moods_and_genres`); ogni tessera apre righe di playlist.
  - [x] Conteggio degli ascolti in `play_stats.json`: ascoltato = almeno 30 s di riproduzione vera (le pause non contano), saltato = "avanti" prima dei 30 s. Al primo avvio i 50 brani della cronologia valgono un ascolto. Provato col simulatore dei tasti multimediali (`adb shell cmd media_session dispatch`): i tre casi tornano.
  - [x] Daily Mix 1-4 nella Home, rifatti una volta al giorno (`daily_mixes.json`): gli 8 artisti più ascoltati, raggruppati per nome con gli "artisti simili" di YouTube Music (gli id dei canali dei brani spesso non coincidono con quelli delle pagine artista), brani preferiti alternati alle radio lette con `next` (~1,5 s per 50 brani). Tenuti solo i mix con almeno 15 brani.
- [ ] **11. I segnali dei gusti.** Cuore "Mi piace" che arriva anche all'account YouTube, conteggio di ascolti e brani saltati, ascolti mandati alla cronologia YouTube (uno per brano, dopo almeno 30 secondi, per sembrare un uso normale). Fatto quando: un brano col cuore nell'app compare nei "Mi piace" di YouTube Music.
  - Scritta l'11 dicembre: cuore nel player e nel menu ⋮; i "Mi piace" sono la playlist virtuale "Brani che ti piacciono" (id `liked`) e, con l'accesso fatto, vanno all'account con `like/like` e `like/removelike`. Gli ascolti di almeno 30 s vanno alla cronologia di YouTube con yt-dlp `--mark-watched` (uno alla volta in background, 3-40 s). Simulato: l'app registra l'invio alla cronologia senza errori. Da confermare sul telefono: il brano col cuore compare nei "Mi piace" di YouTube Music e quelli ascoltati nella cronologia.
- [ ] **12. Scopri.** Dai brani e artisti preferiti si prendono le loro radio, si tolgono i brani già ascoltati e si mettono in cima quelli che compaiono in più radio. Si rinnova ogni settimana. Fatto quando: ogni lunedì c'è una lista di brani mai sentiti che mi piacciono.
  - Scritta e simulata l'11 dicembre: 10 brani di partenza (prima i "Mi piace", poi i più ascoltati), le loro radio lette con `next`, tolti i brani già sentiti, saltati o piaciuti; in cima quelli presenti in più radio, al massimo 2 per artista; 30 brani in `discover.json`, rifatti ogni settimana (lunedì). Nella Home la riga "Fatti per te" (Scopri + Daily Mix). Da confermare: i brani piacciono?

## Rifiniture fatte dopo la tappa 10

- Mix, album e playlist si aprono con `next` di YouTube Music (<1 s) invece di yt-dlp (~5 s), che resta come riserva se la risposta è vuota. Solo la prima pagina (24-50 brani).
- Colore della copertina: media vera del quadrato centrale (prima si rimpiccioliva a 1 pixel, che legge solo pochi pixel).
- Pagine artista tenute in memoria finché l'app è aperta: tornare all'artista precedente è immediato.
- Home: dopo la prima pagina si leggono fino a 3 pagine in più (11 righe invece di 6-10).
- Registro dell'app: `adb logcat -s MusicApp` mostra righe della Home, Scopri, "Mi piace" e cronologia mandati a YouTube.

## Rifiniture del 13 dicembre

- Audio dei brani chiesto direttamente a YouTube con il client "visionos" (lo stesso che usa yt-dlp, senza il JavaScript di YouTube) e un codice visitatore letto una volta da youtube.com: 0,1-0,4 s invece di ~19 s di yt-dlp sul telefono (che avvia Python a ogni chiamata). yt-dlp resta come riserva. Misurato col simulatore dei tasti: play 0,7 s, avanti 1,3 s. In più l'audio dei 2 brani successivi e dei primi di ogni lista aperta si cerca in anticipo, e yt-dlp si prepara all'avvio.
- La riproduzione non si ferma mai: a 2 brani dalla fine della coda si aggiunge la radio dell'ultimo brano (provato: +48 brani); un brano che non si carica viene saltato (fino a 3 di fila).
- Home: cronologia dall'icona in alto al posto della riga dei recenti; "Mixtape per te" sopra "Album per te"; si aggiorna trascinando verso il basso.
- Cerca: gli artisti che ascolti prima, nei suggerimenti ("18" → 18K) e nei risultati (Taste.kt, con test).

## Rifiniture del 15 dicembre

- Copertina delle playlist: la prima cover riempie tutto il quadrato, le altre sono sparse sopra; niente più grigio.
- "Condividi" nel menu ⋮ dei brani scaricati (anche più d'uno): apre il pannello di Android con WhatsApp, Gmail ecc. e allega i file audio.

## Rischi e limiti noti

- **InnerTube (tappe 7-12):** come yt-dlp è un'interfaccia non ufficiale, ma qui non basta aggiornare yt-dlp: se Google la cambia, il codice va aggiustato a mano.
- **Download e account:** i download restano senza cookie, quindi non si legano all'account; il rischio di limitazioni viene da tante richieste in poco tempo, non dai "Mi piace".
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
