# Changelog

Every release has its notes in English and in Italian. `scripts\release.cmd` publishes the English ones on
GitHub, after `docs/release-intro.md`. New entries go under "Unreleased"; a release moves them under its
version and date.

## Unreleased

## 0.4.21 (2026-12-22)

### English

- **Phone apps over wireless**: while an app of the phone (a video) is open in the car, its sound stays in step with
  the picture again: the extra wait 0.4.20 allows over WiFi, which could leave the sound a second or more behind,
  now applies to music only.

### Italiano

- **App del telefono in wireless**: mentre un'app del telefono (un video) è aperta nell'auto, l'audio torna a
  seguire l'immagine: l'attesa in più che la 0.4.20 concede via WiFi, che poteva lasciare l'audio indietro di un
  secondo o più, ora vale solo per la musica.

## 0.4.20 (2026-12-21)

### English

- **Instrument cluster screen** (Settings › Display › More options, off by default): cars whose head unit offers a
  screen on the instrument cluster (most only after a modification) can now get BetterAuto's own picture there, at
  the cluster's own size, beside the main screen: the map, edge to edge in whatever window the cluster opens for it,
  the car always in the part its dials leave free, day or night as the main screen; during a navigation the next
  turn too, unless the car already shows it there itself.
- **Wireless audio**: with a car that confirms the sound late over WiFi (a car's own wireless Android Auto), the music
  no longer skips at every hiccup: up to a second of it waits instead of being dropped.

### Italiano

- **Schermo nel quadro strumenti** (Impostazioni › Aspetto › Altre opzioni, spento di serie): le auto la cui unità
  centrale offre uno schermo nel quadro strumenti (quasi sempre solo dopo una modifica) possono ora ricevere lì
  un'immagine di BetterAuto, alla misura del quadro, accanto allo schermo principale: la mappa, da bordo a bordo nella
  finestra che il quadro le apre, con l'auto sempre nella parte lasciata libera dagli strumenti, di giorno o di notte
  come lo schermo principale; durante una navigazione anche la prossima svolta, se l'auto non la mostra già da sé.
- **Audio wireless**: con un'auto che conferma il suono in ritardo via WiFi (l'Android Auto wireless dell'auto
  stessa), la musica non salta più a ogni intoppo: fino a un secondo di audio aspetta invece di essere scartato.

## 0.4.19 (2026-12-18)

### English

- Navigation: the arrival time now starts from your own usual pace (the middle of your last guided trips that reached
  their destination, seen by the car's GPS) instead of the routing server's slow estimate, and goes over to the trip's
  own pace as you drive. With fewer than three such trips nothing changes.
- **Video quality** (Settings › Display › More options): Light (up to 720p, 30 frames a second, for a phone that
  gets hot or a slow wireless link), Standard (up to 1080p, the default) or High (the most the car takes). BetterAuto
  now picks the biggest picture the car offers within it, leaving out sizes of another shape, and keeps the bitrate
  within a ceiling, lower over wireless, where Standard also sends 30 frames a second.
- **Size on the car screen** goes from 70% to 150% (it was 90–120%): for screens where everything looked too small
  or too big. It applies to text, buttons, the map and phone apps.
- Head units whose screen shows every pixel wider than tall (some aftermarket units) now get a picture with the
  right proportions: no more stretched circles and text, and taps land where they should.
- Updates: the downloaded file must also match the size and SHA-256 checksum GitHub lists for it, or it is fetched
  again.
- The clock in the top bar (and the clock and calendar widgets) no longer stops at times: it no longer waits only for
  the phone's minute signal, which some phones hold back.

### Italiano

- Navigazione: l'orario di arrivo parte dal tuo ritmo abituale (la mediana degli ultimi viaggi guidati arrivati a
  destinazione, visti dal GPS dell'auto) invece della stima lenta del server di percorsi, e passa al ritmo del viaggio
  man mano che guidi. Con meno di tre viaggi di questo tipo non cambia nulla.
- **Qualità video** (Impostazioni › Aspetto › Altre opzioni): Leggera (fino a 720p, 30 fotogrammi al secondo, per un
  telefono che scalda o un wireless lento), Standard (fino a 1080p, la predefinita) o Alta (il massimo che l'auto
  accetta). BetterAuto ora sceglie l'immagine più grande che l'auto offre entro quel limite, scartando le misure di
  un'altra forma, e tiene il bitrate sotto un tetto, più basso in wireless, dove Standard manda anche 30 fotogrammi
  al secondo.
- **Dimensione sullo schermo dell'auto** va dal 70% al 150% (era 90–120%): per gli schermi dove tutto sembrava
  troppo piccolo o troppo grande. Vale per testi, pulsanti, mappa e app del telefono.
- Le autoradio che mostrano ogni pixel più largo che alto (alcune aftermarket) ora ricevono un'immagine con le
  proporzioni giuste: niente più cerchi e testi allungati, e i tocchi arrivano dove devono.
- Aggiornamenti: il file scaricato deve corrispondere anche alla dimensione e al checksum SHA-256 che GitHub indica,
  altrimenti viene riscaricato.
- L'orologio nella barra in alto (e i widget orologio e calendario) non si ferma più ogni tanto: non aspetta più solo
  il segnale del minuto del telefono, che alcuni telefoni trattengono.

## 0.4.18 (2026-12-16)

### English

- Touch calibration: a car whose screen leaves a doubt about where its taps are (adapters that state one touchscreen
  size and send another) is asked, once, to tap two circles; BetterAuto then reads its taps right from the first
  touch. Skip it with the knob or Back. Settings › Advanced › Calibrate touch does it again in the car; Forget touch
  calibrations on the phone starts over. It replaces Touch position: a position chosen there by hand is kept as that
  car's calibration.
- Home screen: Settings › Home screen › More options › Home screen kept can keep a home for each car instead of one
  per kind of screen (landscape, portrait), which stays the default. A car's own home starts as the shared one.
- Music: the music now starts by itself also when the player kept its app open but with nothing loaded (Symfonik
  after a stop): it gets the play key, as from a headset, and picks its last queue up again. Before, nothing played
  until it was started on the phone.
- **Quick replies**: an opened chat notification (WhatsApp, Signal, Messages…: any with a Reply) offers OK, 👍, No
  and a few more; the reply goes 3 seconds after it is picked, with Cancel until then. **Dictate** writes a reply from
  what you say and shows it; it goes only with Send (Settings › Notifications › Dictated replies turns it off). The
  replies are written, ordered by dragging and put back to the defaults on the phone (Settings › Notifications ›
  Quick replies). Touch and knob alike, also while driving. The notification list shows a chat's last 3 messages, and
  your own replies show on the right.
- **Updates by themselves**: BetterAuto now downloads new versions from its GitHub releases, on Wi-Fi, and installs
  them when no car is connected and the app is closed (silently with Shizuku, otherwise with one tap the first
  time). Settings, sign-ins and the phone certificate stay. Settings › Advanced › Updates: automatic, notify only or
  off, check now, and the repository to follow (for a fork).
- **Phone certificate in the settings**: Settings › Advanced › Phone certificate shows the certificate the car is
  shown (who issued it, until when, where it comes from) and imports your own from files on the phone (the
  certificate and its private key, PEM). It is kept in the app's data, so it stays through updates; Remove goes back
  to the app's own. A refused certificate's notification opens it.

### Italiano

- Calibrazione del tocco: a un'auto il cui schermo lascia un dubbio su dove arrivano i tocchi (adattatori che
  dichiarano una misura del touchscreen e ne mandano un'altra) viene chiesto, una volta, di toccare due cerchi; da lì
  BetterAuto legge giusto i suoi tocchi fin dal primo. Si salta con la manopola o Indietro. Impostazioni › Avanzate ›
  Calibra il tocco la rifà in auto; Dimentica le calibrazioni del tocco sul telefono ricomincia da capo. Sostituisce
  Posizione del tocco: una posizione scelta lì a mano resta come calibrazione di quell'auto.
- Home: Impostazioni › Schermata Home › Altre opzioni › Home ricordata può tenere una Home per ogni auto invece di una per tipo
  di schermo (orizzontale, verticale), che resta il predefinito. La Home di un'auto parte da quella comune.
- Musica: ora parte da sola anche quando il lettore ha lasciato l'app aperta ma senza niente caricato (Symfonik dopo
  uno stop): riceve il tasto Play, come da delle cuffie, e riprende la sua ultima coda. Prima non suonava niente
  finché non la si avviava dal telefono.
- **Risposte rapide**: la notifica di una chat aperta (WhatsApp, Signal, Messaggi…: tutte quelle con Rispondi)
  offre OK, 👍, No e qualche altra; la risposta parte 3 secondi dopo averla scelta, con Annulla fino ad allora.
  **Detta** scrive una risposta da quello che dici e te la mostra; parte solo con Invia (Impostazioni › Notifiche ›
  Risposte dettate la disattiva). Le risposte si scrivono, si riordinano trascinandole e si riportano a quelle
  predefinite sul telefono (Impostazioni › Notifiche › Risposte rapide). Funziona con il tocco e con la manopola, anche
  in marcia. L'elenco delle notifiche mostra gli ultimi 3 messaggi di una chat, e le tue risposte compaiono a destra.
- **Si aggiorna da sola**: BetterAuto ora scarica le nuove versioni dalle sue release su GitHub, in Wi-Fi, e le
  installa quando nessuna auto è collegata e l'app è chiusa (in silenzio con Shizuku, altrimenti con un tocco la
  prima volta). Impostazioni, accessi e certificato del telefono restano. Impostazioni › Avanzate › Aggiornamenti:
  automatico, solo avviso o disattivo, controlla ora, e il repository da seguire (per un fork).
- **Certificato del telefono nelle impostazioni**: Impostazioni › Avanzate › Certificato del telefono mostra il
  certificato presentato all'auto (chi l'ha rilasciato, fino a quando, da dove viene) e importa il tuo da file sul
  telefono (il certificato e la sua chiave privata, PEM). Resta nei dati dell'app, quindi anche dopo gli
  aggiornamenti; Rimuovi torna a quello dell'app. La notifica di un certificato rifiutato apre questa sezione.

## 0.4.17 (2026-12-16)

### English

- Shizuku: forks with their own name, such as Shevery, are recognised; before, BetterAuto said Shizuku was not
  installed.
- Touch: with an adapter that asks for a picture with margins and sends its touches in the part it shows (a box
  running OpenAuto), taps landed a quarter of the screen too high. Auto now notices from a touch near the top or the
  side, and remembers it per car; "Visible part" in Touch position sets it by hand. A tap in the margins of Google's
  Desktop Head Unit no longer throws its touches off for good.

### Italiano

- Shizuku: vengono riconosciuti i fork con un nome tutto loro, come Shevery; prima BetterAuto diceva che Shizuku
  non era installato.
- Tocco: con un adattatore che chiede un'immagine con i margini e manda i tocchi nella parte che mostra (un box con
  OpenAuto), i tocchi finivano un quarto di schermo più in alto. Automatico ora se ne accorge da un tocco vicino al
  bordo in alto o di lato, e lo ricorda per ogni auto; "Parte visibile" in Posizione del tocco lo imposta a mano. Un
  tocco nei margini del Desktop Head Unit di Google non sposta più i tocchi per sempre.

## 0.4.16 (2026-12-16)

### English

- Music: the pulse of the progress bar's knob is drawn half as often, so a drive with the music on screen sends the
  car about 6 frames a second instead of 12.
- Car audio: with a car that confirms the sound late (often through a wireless dongle), the phone no longer cuts
  20 ms of music every half minute or so. Once a step back toward a shorter delay fails, it waits longer before
  trying again (up to 4 minutes).

### Italiano

- Musica: la pulsazione del cursore della barra di avanzamento viene disegnata la metà delle volte, così un viaggio con
  la musica sullo schermo manda all'auto circa 6 fotogrammi al secondo invece di 12.
- Audio in auto: con un'auto che conferma il suono in ritardo (spesso con un dongle wireless), il telefono non taglia
  più 20 ms di musica ogni mezzo minuto circa. Se un passo verso un ritardo più corto fallisce, aspetta di più prima di
  riprovare (fino a 4 minuti).

## 0.4.15 (2026-12-14)

### English

- With Shizuku, the sound of the phone apps chosen to open in the car now goes to the car too: until now only music
  players' did, so a video app without a player of its own (Crunchyroll) was heard from the phone. Changing the
  list, or the "Audio of unknown type" setting, during a drive takes effect at once.
- Music: a player that loses its song after a pause (Symfonik) no longer shows "Unknown title" until the next
  connection: the title, artist and cover are taken from what Android itself knows of the song.
- Wireless: when the car screen stops getting a picture and rebuilding it three times doesn't help, the phone now
  connects again by itself instead of leaving a frozen picture the driver can't leave (seen on a Pixel 9 with a
  Bytelink dongle, during a call and without one). Over a cable it keeps trying every 30 s. The log says more
  about the moment, to find the cause.
- Smart home: the arrival buttons no longer close as the car parks in the garage. There the car's GPS loses the
  satellites, and the phone's first position indoors, about 100 m off, looked like the car driving away.
- The song playing shows in the status bar wherever the music isn't on screen: cover, title and artist (a tap opens
  the Music section) and a play/pause button in a ring that fills with the song. It stays a minute after a pause.
- A livelier look:
  - the clock widget's background follows the time of day, with the sun, the moon and the stars (setting "Sky in the
    clock", under the home screen's widget options);
  - the play button has a soft glow in the music's color;
  - the progress bar is thicker, with a soft light around the played part and a knob whose halo breathes while the
    song plays;
  - the knob's focus ring fades in and out;
  - the voice panel's circle ripples with your voice.

### Italiano

- Con Shizuku, anche l'audio delle app del telefono scelte per l'auto ora va all'auto: finora ci andava solo quello
  dei lettori musicali, quindi un'app video senza un lettore suo (Crunchyroll) si sentiva dal telefono. Cambiare
  l'elenco, o l'impostazione "Audio di tipo sconosciuto", durante il viaggio vale subito.
- Musica: un lettore che dopo una pausa perde il brano (Symfonik) non mostra più "Titolo sconosciuto" fino alla
  connessione successiva: titolo, artista e copertina sono presi da quello che Android stesso sa del brano.
- Wireless: quando lo schermo dell'auto smette di ricevere l'immagine e ricostruirlo tre volte non basta, il telefono
  ora si ricollega da solo invece di lasciare un'immagine bloccata da cui non si esce (visto su un Pixel 9 con un
  dongle Bytelink, durante una chiamata e anche senza). Via cavo riprova ogni 30 s. Il log dice di più sul momento,
  per trovarne la causa.
- Casa intelligente: i pulsanti all'arrivo non si chiudono più quando l'auto entra in garage. Lì il GPS dell'auto
  perde i satelliti, e la prima posizione del telefono al chiuso, sbagliata di circa 100 m, sembrava l'auto che se
  ne andava.
- Il brano in riproduzione compare nella barra in alto dovunque la musica non sia già sullo schermo: copertina,
  titolo e artista (toccandoli si apre la sezione Musica) e un tasto play/pausa dentro un anello che si riempie con
  il brano. Resta un minuto dopo una pausa.
- Un aspetto più vivo:
  - lo sfondo del widget dell'orologio segue l'ora del giorno, con il sole, la luna e le stelle (impostazione "Cielo
    nell'orologio", tra le opzioni dei widget della schermata Home);
  - il tasto play ha un alone morbido del colore della musica;
  - la barra di avanzamento è più spessa, con una luce morbida intorno alla parte già ascoltata e un pallino il cui
    alone pulsa mentre il brano suona;
  - l'anello di focus della manopola compare e scompare in dissolvenza;
  - il cerchio del pannello vocale pulsa con la voce.

## 0.4.14 (2026-12-11)

### English

- Phone apps in the car on Android 16 and later take the shape of the car screen: apps locked to portrait (WhatsApp,
  Crunchyroll) filled only a narrow column with bars on a landscape screen. The phone's own screen is untouched.
- Phone apps on Android 14: 0.4.13 got past the first error, then Android refused the app display ("does not belong
  to calling uid"). Fixed.

### Italiano

- Le app del telefono in auto, da Android 16 in poi, prendono la forma dello schermo dell'auto: le app bloccate in
  verticale (WhatsApp, Crunchyroll) occupavano solo una colonna stretta con le bande su uno schermo orizzontale.
  Lo schermo del telefono non cambia.
- App del telefono su Android 14: la 0.4.13 superava il primo errore, poi Android rifiutava lo schermo delle app
  ("does not belong to calling uid"). Corretto.

## 0.4.13 (2026-12-11)

### English

- Phone apps in the car now open on Android 14 too: they never did there ("no association made").
  On Android 14, apps that protect their screen (films, banking) show BetterAuto's "can't be shown in the car"
  page instead of Android's own.
- Wireless with cars on Google's receiver library (a 2025 Dacia): the car's layout request is now answered.
  Left unanswered, it may be why sessions ended after about a minute.
- The log says when the app was closed or stopped in the middle of a session, which it kept quiet about before.

### Italiano

- Le app del telefono in auto ora si aprono anche con Android 14: lì non partivano mai ("no association made").
  Su Android 14 le app che proteggono lo schermo (film, banca) mostrano la pagina di BetterAuto "non può essere
  mostrata in auto" invece di quella di Android.
- Wireless con le auto sulla libreria di Google (una Dacia del 2025): ora si risponde alla richiesta di layout
  dell'auto. Senza risposta, potrebbe essere il motivo per cui le sessioni finivano dopo circa un minuto.
- Il log dice quando l'app è stata chiusa o fermata nel mezzo di una sessione, cosa che prima taceva.

## 0.4.12 (2026-12-11)

### English

- Wireless: the phone's WiFi switched off stopped every connection (Android refuses to join the car's network then).
  With Shizuku BetterAuto turns it on by itself; without it, the phone page says to turn it on, instead of
  trying again in vain.
- Calls: the permission that lets Android show BetterAuto the calls is now set in a second way too, for phones
  (a Xiaomi) where the first one didn't take; the log says what Android reports afterwards.

### Italiano

- Wireless: con il WiFi del telefono spento ogni collegamento falliva (Android rifiuta allora di unirsi alla rete
  dell'auto). Con Shizuku BetterAuto lo accende da solo; senza, la pagina sul telefono dice di accenderlo, invece
  di riprovare a vuoto.
- Chiamate: il permesso che fa vedere le chiamate a BetterAuto ora viene dato anche in un secondo modo, per i
  telefoni (uno Xiaomi) dove il primo non bastava; il log dice cosa risulta ad Android subito dopo.

## 0.4.11 (2026-12-10)

### English

- Wireless: when the car closes the first connection right after starting (seen on a Toyota), or after Android
  closed the app, the phone keeps trying for up to 3 minutes while the car answers but isn't ready, and waits
  longer for its WiFi details: it gave up after 4 tries before.

### Italiano

- Wireless: quando l'auto chiude il primo collegamento appena accesa (visto su una Toyota), o dopo che Android ha
  chiuso l'app, il telefono continua a riprovare fino a 3 minuti finché l'auto risponde ma non è pronta, e aspetta
  di più i dati del suo WiFi: prima si arrendeva dopo 4 tentativi.

## 0.4.10 (2026-12-08)

### English

- Smart home in the car: a first "Auto" tab with the devices set to show by themselves on arriving at a place
  (the arrival buttons), and the screen opens on the tab last left open.
- Map: the car is drawn where it is, no longer about a second behind (the map glided to each position as the next
  one came): in bends the map now turns with the car, with or without a route.
- Map: "Zoom with speed" is now "Automatic zoom": during a navigation the map also shows more road while the next
  turn is far (from 800 m, 2 km and 5 km), and comes close again as it nears.

### Italiano

- Casa intelligente in auto: un primo tab "Auto" con i dispositivi impostati per comparire da soli arrivando in
  un luogo (i pulsanti all'arrivo), e la schermata si riapre sull'ultimo tab lasciato aperto.
- Mappa: l'auto è disegnata dove si trova, non più circa un secondo indietro (la mappa scivolava verso ogni
  posizione mentre arrivava la successiva): in curva ora la mappa gira insieme all'auto, con o senza percorso.
- Mappa: "Zoom secondo la velocità" diventa "Zoom automatico": durante la navigazione la mappa mostra più strada
  anche quando la prossima svolta è lontana (da 800 m, 2 km e 5 km) e torna vicina man mano che si avvicina.

## 0.4.9 (2026-12-05)

### English

- Wireless: when Android refuses to join the car's WiFi, the log now says why (Android's own reason, read through
  Shizuku), with the phone's WiFi and app state and the password's length (never the password).

### Italiano

- Wireless: quando Android rifiuta di collegarsi al WiFi dell'auto, il log ora dice perché (il motivo di Android,
  letto tramite Shizuku), con lo stato del WiFi e dell'app e la lunghezza della password (mai la password).

## 0.4.8 (2026-12-04)

### English

- Wireless with cars whose WiFi uses WPA3 or WPA2/WPA3 (the 2025 Dacia again): the phone dropped the car's WiFi
  details as unreadable and never joined. A WPA2/WPA3 network is joined as WPA2, then as WPA3 if that fails and
  the phone has it; a WPA3-only one as WPA3.
- Settings › Display › Size on the car screen now makes text and buttons bigger too, the navigation's
  directions included: only the map grew.

### Italiano

- Wireless con le auto il cui WiFi usa WPA3 o WPA2/WPA3 (di nuovo la Dacia del 2025): il telefono scartava i dati
  del WiFi dell'auto come illeggibili e non si collegava mai. A un WiFi WPA2/WPA3 il telefono si collega in WPA2,
  poi in WPA3 se non riesce e il telefono lo supporta; a uno solo WPA3 in WPA3.
- Impostazioni › Display › Dimensione sullo schermo dell'auto ora ingrandisce anche testi e pulsanti, comprese le
  indicazioni del navigatore: prima cresceva solo la mappa.

## 0.4.6 (2026-12-04)

### English

- Wireless with cars that have Android Auto wireless built in on Google's newer receiver (seen on a 2025 Dacia): the
  car hung up after the first Bluetooth message every time. The phone now sends what these cars wait for (its id,
  a ping every second) and asks the car to start when it doesn't.

### Italiano

- Wireless con le auto che hanno Android Auto wireless integrato sul ricevitore più recente di Google (vista su una
  Dacia del 2025): l'auto chiudeva dopo il primo messaggio Bluetooth, ogni volta. Ora il telefono manda quello che
  queste auto aspettano (il suo id, un ping ogni secondo) e chiede all'auto di partire quando non lo fa lei.

## 0.4.5 (2026-12-03)

### English

- "Call ended" no longer stays in the status bar after a call: a call hung up from the phone could leave it there
  for hours.
- The battery in the status bar shows a bolt while the phone charges.
- **Night colors without the car's signal**: adapters that always say "day" (a Bytelink) stayed light at night.
  Auto now believes a car's "day" only once it has said "night"; otherwise it is night from sunset to sunrise
  where you are, or between set hours when no position is known. Settings › Display › Theme also has Schedule,
  with the hours to choose.
- The home's map shows the next turn, the distance and the arrival during a navigation, as the Map screen does.

### Italiano

- "Chiamata terminata" non resta più nella barra in alto dopo una chiamata: una chiamata chiusa dal telefono poteva
  lasciarla lì per ore.
- La batteria nella barra in alto mostra un fulmine mentre il telefono è in carica.
- **Colori da notte senza il segnale dell'auto**: con gli adattatori che dicono sempre "giorno" (un Bytelink) di
  notte restava tutto chiaro. Ora Automatico crede al "giorno" di un'auto solo dopo che ha detto "notte" almeno una
  volta; altrimenti è notte dal tramonto all'alba dove sei, o tra due orari se non si conosce la posizione.
  Impostazioni › Display › Tema ha anche Orario, con le ore da scegliere.
- La mappa della home mostra la prossima svolta, la distanza e l'arrivo durante la navigazione, come la schermata Mappa.

## 0.4.3 (2026-12-03)

### English

- Wireless adapters that never got past the first Bluetooth step (a Bytelink, and likely others) now connect:
  BetterAuto introduces itself to them as the official app does.
- Touches landing in the wrong place on adapters that report the car's screen size but send touches in the
  picture's (a Bytelink): taps low or right on the screen did nothing. BetterAuto notices, maps them right and
  remembers it for that car. Settings › Advanced › Touch position sets it by hand (Auto, car's screen or picture).
- Phone apps open the first time on Android 17 too (the first try said "no association made").
- Calls show in the car again on newer Android (a Pixel on Android 17, likely Xiaomi phones too): Android stopped
  showing them to BetterAuto. With Shizuku it is fixed by itself at the next connection; without, the phone app's
  Phone step gives a command to run once from a computer.

### Italiano

- Gli adattatori wireless che si fermavano al primo passo del Bluetooth (un Bytelink, e probabilmente altri) ora si
  collegano: BetterAuto si presenta come fa l'app ufficiale.
- Tocchi nel punto sbagliato con gli adattatori che dichiarano lo schermo dell'auto ma mandano i tocchi in quello
  dell'immagine (un Bytelink): i tocchi in basso o a destra non facevano niente. BetterAuto se ne accorge, li mette
  al posto giusto e lo ricorda per quell'auto. Impostazioni › Avanzate › Posizione del tocco lo sceglie a mano
  (automatico, schermo dell'auto o immagine).
- Le app del telefono si aprono già la prima volta anche su Android 17 (al primo tentativo diceva "no association
  made").
- Le chiamate tornano a comparire in auto sugli Android più recenti (un Pixel con Android 17, probabilmente anche gli
  Xiaomi): Android non le mostrava più a BetterAuto. Con Shizuku si sistema da solo al collegamento successivo; senza,
  il passo Telefono dell'app dà un comando da eseguire una volta da un computer.

## 0.4.0 (2026-11-22)

### English

- **Phone apps in the car** (with Shizuku, Android 14 or later): pick them in Settings › Apps and they open inside
  BetterAuto's screen, also with the phone locked, by touch or knob. They pause while driving unless you allow
  them; apps that protect their content (Netflix, banking) can't be shown. They sit in the bar with a phone badge,
  or under a new Apps button and screen. Maps, Waze, YouTube, Chrome, WhatsApp and Telegram come chosen. While one
  is open its chip stays at the top (press to go back, X to close), and typing brings up the phone's keyboard.
- Holding the knob's press on a phone app opens a panel: back to the bar, close the app, the whole screen (Back
  undoes it), and on cars without a touchscreen a pointer for apps that don't answer the knob (push to move, turn
  to scroll, press to tap; kept per app). Settings › Apps says how apps open.
- **Route choice**: a new destination shows the whole route with up to two others (time, length, tolls, arrival);
  pick with the knob or a tap and Go, or it starts as you drive off or after 10 s. Route preferences in
  Settings › Map: fastest or shortest, avoid tolls, motorways, ferries and more, also right on the route choice.
- **Lanes** before junctions and exits, the ones to take lit, where the map data has them; the cluster gets them
  too.
- During a trip the map's search button opens the navigation's menu (voice, edit trip, skip stop, end).
- The next turn goes to the car's instrument cluster as soon as the car lets BetterAuto navigate: cars that never
  asked got nothing before.
- Cars with a second screen (cluster or navigation display) get BetterAuto on the main one, not on the cluster.
- **Touchpads**: slide one way and the focus moves to the next control that way, double tap to press (a single tap
  does nothing, against a finger laid there by chance), hold for a long press; the pad's buttons select and go back.
- The music keeps closer to the phone: after a hiccup of the connection its delay no longer stays higher, so a
  video stays with its sound.
- The arrival buttons no longer close as the car enters the garage (its GPS losing the satellites there).
- The car screen no longer stays lighter until the knob moves: halfway through a panel's fade, or after a touch
  (Android's own focus highlight, now off).

### Italiano

- **App del telefono in auto** (con Shizuku, Android 14 o successivo): sceglile in Impostazioni › App e si aprono
  dentro lo schermo di BetterAuto, anche a telefono bloccato, col tocco o con la manopola. Durante la guida si
  fermano, se non lo permetti; quelle che proteggono il contenuto (Netflix, banca) non si possono mostrare. Stanno
  nella barra col badge del telefono, o sotto il nuovo pulsante e la nuova schermata App. Maps, Waze, YouTube,
  Chrome, WhatsApp e Telegram sono già scelte. Con un'app aperta la sua chip resta in alto (premi per tornarci, X
  per chiuderla), e per scrivere compare la tastiera del telefono.
- Tenendo premuta la manopola su un'app del telefono si apre un pannello: torna alla barra, chiudi l'app, schermo
  intero (Back lo toglie) e, sulle auto senza touchscreen, un puntatore per le app che non rispondono alla manopola
  (spingi per muoverlo, gira per scorrere, premi per toccare; ricordato per app). In Impostazioni › App scegli come
  si aprono.
- **Scelta del percorso**: una nuova destinazione mostra il percorso intero con fino a due alternative (tempo,
  lunghezza, pedaggi, arrivo); scegli con la manopola o col tocco e Vai, oppure parte quando ti muovi o dopo 10 s.
  Preferenze del percorso in Impostazioni › Mappa: più veloce o più breve, evita pedaggi, autostrade, traghetti e
  altro, anche direttamente sulla scelta del percorso.
- **Corsie** prima di incroci e uscite, evidenziate quelle da prendere, dove i dati della mappa le hanno; le riceve
  anche il quadro strumenti.
- Durante un viaggio il pulsante di ricerca della mappa apre il menu della navigazione (voce, modifica viaggio,
  salta tappa, termina).
- La prossima svolta arriva al quadro strumenti appena l'auto lascia navigare BetterAuto: le auto che non la
  chiedevano prima non ricevevano nulla.
- Le auto con un secondo schermo (quadro o display della navigazione) hanno BetterAuto su quello principale, non
  sul quadro.
- **Touchpad**: striscia in una direzione e il focus passa al controllo successivo da quella parte, doppio tocco per
  premere (un tocco singolo non fa nulla, contro un dito appoggiato per caso), tieni premuto per la pressione lunga;
  i pulsanti del touchpad selezionano e tornano indietro.
- La musica resta più vicina al telefono: dopo un intoppo della connessione il ritardo non resta più alto, così un
  video resta allineato al suo audio.
- I pulsanti dell'arrivo non si chiudono più quando l'auto entra in garage (il suo GPS lì perde i satelliti).
- Lo schermo dell'auto non rimane più schiarito finché non si muove la manopola: a metà della dissolvenza di un
  pannello, o dopo un tocco (l'evidenziazione del focus di Android, ora spenta).

## 0.3.6 (2026-11-18)

### English

- A wireless connection cut by the phone closing BetterAuto for memory during the drive (some Xiaomi phones,
  even with the car screen on) connects again by itself, with auto-connect on.

### Italiano

- Una connessione senza fili interrotta dal telefono che chiude BetterAuto per memoria durante la guida (alcuni
  Xiaomi, anche con lo schermo dell'auto acceso) si ricollega da sola, con la connessione automatica attiva.

## 0.3.5 (2026-11-18)

### English

- With Shizuku, the car's notifications come back on phones that don't hand them to BetterAuto again after closing
  it for memory (some Xiaomi phones): 0.3.4 asked Android in a way that did nothing. Without Shizuku, allow
  BetterAuto's Autostart on those phones.
- Spotify's cover no longer flickers in the car: it was taken as a new one at every update.

### Italiano

- Con Shizuku, le notifiche in auto tornano sui telefoni che non le ridanno a BetterAuto dopo averla chiusa per
  memoria (alcuni Xiaomi): la 0.3.4 lo chiedeva ad Android in un modo che non faceva nulla. Senza Shizuku,
  su quei telefoni consenti l'avvio automatico di BetterAuto.
- La copertina di Spotify non lampeggia più in auto: veniva presa come nuova a ogni aggiornamento.

## 0.3.4 (2026-11-18)

### English

- Phones that don't hand BetterAuto its notifications again after closing it for memory (some Xiaomi phones)
  no longer show "no notification access" in the car with access given: BetterAuto asks for them back.
- On cars with two navigation streams (a Toyota with a Harman head unit) the prompts go to the other one: on the
  first nothing was heard, even with the car granting them their moment.
- Spotify's like ("Add to your collection") is the first of its own buttons shown, before the radio.

### Italiano

- I telefoni che non ridanno le notifiche a BetterAuto dopo averla chiusa per memoria (alcuni Xiaomi) non
  mostrano più "nessun accesso alle notifiche" in auto con l'accesso dato: BetterAuto le richiede.
- Sulle auto con due canali per il navigatore (una Toyota con l'autoradio Harman) le indicazioni vanno
  sull'altro: sul primo non si sentiva nulla, anche con l'auto che dava loro il permesso.
- Il "mi piace" di Spotify ("Aggiungi alla raccolta") è il primo dei suoi pulsanti mostrati, prima della radio.

## 0.3.3 (2026-11-17)

### English

- The navigation prompts ask the car for their moment on its speakers, also over the music: a Toyota with a
  Harman head unit didn't play them otherwise.
- The car's phone key answers a ringing call, otherwise opens the phone; on cars without separate answer and
  hang-up keys (a Toyota) it also hangs up: the car closed its call screen while the call went on. Where Android
  doesn't show BetterAuto the calls (some Xiaomi phones), it still answers and hangs up, with the permission to
  answer calls.
- With nothing playing, the music card has a button to play the music app used last; a music app picked in the
  bar is started as Android Auto does, also when it was closed.
- A player's own buttons (like, radio, add to playlist...) no longer fill the row and squeeze the app's name:
  only the two that matter most in the car are shown, liking the song first.
- A chat app's paused voice message no longer takes the music card as "Unknown title" when the music app is
  closed.

### Italiano

- Le indicazioni del navigatore chiedono all'auto il loro momento sugli altoparlanti, anche sopra la musica:
  una Toyota con l'autoradio Harman altrimenti non le faceva sentire.
- Il tasto del telefono dell'auto risponde a una chiamata che squilla, altrimenti apre il telefono; sulle auto
  senza tasti separati per rispondere e riagganciare (una Toyota) riaggancia anche: l'auto chiudeva la sua
  schermata della chiamata mentre la chiamata continuava. Dove Android non fa vedere le chiamate a BetterAuto
  (alcuni telefoni Xiaomi), risponde e riaggancia lo stesso, con il permesso di rispondere alle chiamate.
- Con niente in riproduzione, il riquadro della musica ha un pulsante per far partire l'ultima app di musica
  usata; un'app scelta dalla barra viene avviata come fa Android Auto, anche se era chiusa.
- I pulsanti propri di un player (mi piace, radio, aggiungi a playlist...) non riempiono più la riga
  schiacciando il nome dell'app: si vedono solo i due che contano di più in auto, prima il "mi piace".
- Un messaggio vocale in pausa di un'app di chat non prende più il riquadro della musica come "Titolo
  sconosciuto" quando l'app di musica è chiusa.

## 0.3.2 (2026-11-17)

### English

- Cars that offer two music channels (a Toyota with a Harman head unit) now get the music on the first one:
  sent to the other, nothing was heard.
- With Shizuku, the voice commands' replies and tones are heard in the car instead of from the phone.
- After a voice command the car's volume knob goes back to the music: on a Toyota it kept changing the
  voice's volume.

### Italiano

- Le auto che offrono due canali per la musica (una Toyota con l'autoradio Harman) ora ricevono la musica sul
  primo: mandata sull'altro, non si sentiva nulla.
- Con Shizuku, le risposte e i suoni dei comandi vocali si sentono in auto invece che dal telefono.
- Dopo un comando vocale la manopola del volume dell'auto torna a regolare la musica: su una Toyota
  continuava a regolare il volume della voce.

## 0.3.0 (2026-11-16)

### English

- The home screen is yours to arrange: up to six widgets, with − and + for how many, in rows or columns, moved
  wherever you like (onto another to swap them, beside one, or on a line of their own) and resized, in the car
  with a finger or the knob, or on the phone. Landscape and portrait car screens each keep their own
  arrangement. The earlier one, two or three widget layouts start over from the default.
- Without Shizuku, a player that doesn't let its sound be copied (recent Spotify versions) now plays on the
  phone with a notification saying why, instead of being heard nowhere.
- The app no longer stops when the connection drops while the car's Bluetooth is being set up.
- The car's destinations panel closes by itself when a destination is set on the phone.
- Shizuku now works on phones where it couldn't start BetterAuto's audio service (some ColorOS phones): the
  music, Spotify included, goes to the car there too.
- With Shizuku, the music sometimes stayed on the phone until you reconnected, when the car's Bluetooth was set
  up at the same moment: now it goes to the car.

### Italiano

- La schermata Home la disponi tu: fino a sei widget, con − e + per quanti, in righe o colonne, spostati dove
  vuoi (su un altro per scambiarli, di fianco a uno, o su una riga tutta loro) e ridimensionati, in auto con il
  dito o la manopola, oppure sul telefono. Gli schermi dell'auto orizzontali e verticali hanno ciascuno la
  propria disposizione. Le vecchie disposizioni a uno, due o tre widget ripartono da quella iniziale.
- Senza Shizuku, un player che non lascia copiare il suo audio (le versioni recenti di Spotify) ora si sente
  dal telefono con una notifica che spiega perché, invece di non sentirsi da nessuna parte.
- L'app non si chiude più quando la connessione cade mentre si prepara il Bluetooth dell'auto.
- Il pannello delle destinazioni in auto si chiude da solo quando si imposta una destinazione sul telefono.
- Shizuku ora funziona anche sui telefoni dove non riusciva ad avviare il servizio audio di BetterAuto (alcuni
  telefoni ColorOS): anche lì la musica, Spotify compreso, va all'auto.
- Con Shizuku la musica a volte restava sul telefono finché non ti ricollegavi, quando il Bluetooth dell'auto si
  preparava nello stesso momento: ora va all'auto.

## 0.2.0 (2026-11-13)

### English

- A quick stop with the car switched off and on again keeps the wireless connection: the calls are connected
  again and the music plays again when you drive off.
- After the phone restarts, a notification says when Shizuku isn't running or doesn't allow BetterAuto,
  before you find out in the car.
- "Send diagnostic log" on the phone, to report a problem: what the app and the car did, with no positions,
  contacts or messages, shared with whoever you choose.
- A download less than half the size: the APK is compressed and carries only what phones run (ARM).

### Italiano

- Una sosta breve con l'auto spenta e riaccesa mantiene la connessione senza fili: le chiamate si ricollegano
  e la musica riparte quando riparti.
- Dopo il riavvio del telefono, una notifica avvisa se Shizuku non è avviato o non dà il permesso a
  BetterAuto, prima di scoprirlo in auto.
- "Invia log di diagnostica" sul telefono, per segnalare un problema: cosa hanno fatto l'app e l'auto, senza
  posizioni, contatti o messaggi, mandato a chi scegli tu.
- Un download grande meno della metà: l'APK è compresso e contiene solo ciò che serve ai telefoni (ARM).

## 0.1.0 (2026-11-11)

### English

First public build of BetterAuto, the phone side of Android Auto: its own car launcher, music, calls,
notifications, voice commands, vehicle data, smart home and a map, over USB or wirelessly.

- The phone keeps its sound if the app stops unexpectedly: the audio moved by Shizuku comes back to its
  speaker, and a dropped wireless link no longer crashes the app.
- Problems told by notification: Shizuku stopped, music staying on the phone.
- The music starts by itself on connecting, even while the player is still connecting or the car briefly
  takes the audio back.
- The phone is connected to the car for calls, with retries when the car is slow to answer.
- The progress bar stays readable on grey covers and at night.

### Italiano

Prima versione pubblica di BetterAuto, il lato telefono di Android Auto: il suo launcher per l'auto, musica,
chiamate, notifiche, comandi vocali, dati del veicolo, casa intelligente e una mappa, via USB o senza fili.

- Il telefono non perde l'audio se l'app si chiude all'improvviso: l'audio spostato da Shizuku torna al suo
  altoparlante, e un collegamento senza fili che cade non fa più chiudere l'app.
- I problemi arrivano per notifica: Shizuku fermo, musica rimasta sul telefono.
- La musica parte da sola alla connessione, anche mentre il lettore si sta ancora collegando o l'auto si
  riprende l'audio per un attimo.
- Il telefono viene collegato all'auto per le chiamate, con nuovi tentativi quando l'auto risponde lenta.
- La barra di avanzamento resta leggibile sulle copertine grigie e di notte.
