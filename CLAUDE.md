# Music_app

App Android personale per un solo telefono, installata via USB (niente Play Store). Il piano e lo stato delle tappe sono in PIANO.md: leggilo all'inizio di ogni sessione e lavora solo sulla prima tappa non spuntata.

## Chi la sviluppa

- Alen non ha mai fatto app Android: spiega ogni passo in italiano semplice, uno alla volta, e di' esattamente cosa cliccare in Android Studio.
- Sviluppo su Windows con Android Studio. Il progetto Gradle sta nella root di questa cartella.

## Stack

- Kotlin + Jetpack Compose
- youtubedl-android (yt-dlp) per ricerca (`ytsearch20:<testo>`), mix (`RD<videoId>`) e download
- Media3 (ExoPlayer + MediaSession) per la riproduzione
- WebView per il login Google (solo alla tappa 5)
- InnerTube di YouTube Music chiamato direttamente (HttpURLConnection + org.json, nessuna libreria) dalla tappa 7
- Coil per le copertine (dalla tappa 9)

## Regole

- Una tappa è finita solo quando funziona sul telefono: dopo, spunta la casella in PIANO.md e annota sotto la tappa i problemi incontrati.
- Non aggiungere librerie fuori dallo stack senza chiedere.
- Non committare mai i cookie di login né file con credenziali.
