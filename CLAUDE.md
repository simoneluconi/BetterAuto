# BetterAuto — notes for working on this project

BetterAuto is the **phone side of the Android Auto protocol (AAP)**: a replacement for the Android Auto
app. The head unit (car) is unchanged; the phone renders its own launcher on a virtual display, encodes it
as H.264 and streams it, plus audio, over USB or wirelessly (a wireless head unit or dongle). Kotlin, Jetpack Compose (foundation
only, no Material), minSdk 29. User-facing docs: `README.md`; build, bench and debugging details:
`docs/DEVELOPMENT.md` (read it before touching the protocol or the bench).

This repository is **public**: never commit credentials, IP addresses, device serials, personal data or
anything copied from closed-source apps.

## Working agreements

- **Language**: code, comments, logs and commit messages in English. UI strings in English
  (`res/values`) with an Italian translation (`res/values-it`) for every string; the phone's locale picks.
  The user talks in Italian.
- **Comments**: short, saying *why*, in the tone of the surrounding code. KDoc on classes and non-obvious
  functions. Match the existing naming and idioms; don't add frameworks or libraries casually.
- **Line endings**: files are a mix of CRLF and LF; keep each file's own. Edit with tools that preserve
  them (a Python script reading/writing with `newline=""` is safe; `sed -i` in Git Bash is not).
- **Every batch ends with**: build, unit tests, and a check on the real phone + head unit
  (`scripts\deploy.cmd -Tests`, then a session and a look at the car screen / log).
- **Ask before** big designs or user-visible behaviour changes; small bug fixes can just be done and
  reported. Commit/push only when asked; stage files **by name**, never `git add -A`.
- **Certificates**: `app/src/main/assets/` holds the phone's TLS identity, found by content. Only our own
  self-signed development pair (`phone_cert.pem`, `phone_key.pem`) is public. Anything else put there
  (e.g. a certificate to try a factory head unit) is ignored by `.gitignore` and must never be committed;
  neither must the deletion of our pair. Check `git status` on that folder before every commit. Both may sit
  there: a build takes yours, `-Pbetterauto.certs=dev` ours (public releases).
- **Releases**: `scripts\release.cmd [-DryRun]` (version in `app/build.gradle.kts`, notes in `CHANGELOG.md`
  EN + IT, under "Unreleased" until released; `docs/DEVELOPMENT.md`, "Releases"). Every user-visible change
  gets a line in "Unreleased".
- **Exlap credentials** (VW group vehicle data) are built into `ExlapSettings`: they are publicly known,
  so the user keeps them in the code on purpose. Leave them there, but never echo them in logs or docs.

## Map of the code (`app/src/main/java/com/simoneluconi/betterauto/`)

| Package | What lives there |
|---|---|
| `transport/` | Byte pipe to the head unit: `Transport` interface, `UsbAccessoryTransport`, `TcpTransport`. `wireless/`: `WirelessConnector` (Bluetooth RFCOMM bootstrap `WirelessBootstrap`, WiFi join `WifiJoin`, TCP), auto-connect (`WirelessAutoConnect` + `WirelessCompanionService`, companion device manager; every device used is watched, whichever comes up connects). Retries and the setup timeout live in `AapService`; `WirelessResume` connects again when Android killed the app during a session |
| `aap/` | The protocol: `AapSession` (control channel: version, TLS, auth, service discovery, opens channels), `FrameCodec`, `AapTls`, `PhoneIdentity` (which certificate the car is shown: one imported on the phone or kept from an APK built with its own, in the app's data so updates keep it, else the APK's files), `CarDisplays` (which video sinks are fed: the main screen, and the instrument cluster's when the car offers one and "Instrument cluster screen" is on), one class per service channel (`VideoChannel` (main screen or, role CLUSTER, the cluster), `ClusterInputChannel`, `AudioSinkChannel`, `InputChannel`, `SensorChannel`, `MicrophoneChannel`, `MediaStatusChannel`, `PhoneStatusChannel` (calls and signal for the cluster), `NavigationStatusChannel` (turn-by-turn for the cluster/head-up display once the car sends START: old turn/distance events and new steps/position both, the arrow as a picture for IMAGE clusters), `VendorExtensionChannel`, `BluetoothChannel` (pairs the phone with the car for calls; confirmed through Shizuku when there)), `ConnectionProblem` (why a car refused us) |
| `AapService` | Foreground service owning the session: USB attach → session, teardown, notifications (including connection-problem explanations) |
| `video/` | `VideoEncoder` (MediaCodec H.264 from a Surface); a stall watchdog in `VideoChannel` rebuilds the pipeline. `VideoPlan` (pure): which of the car's video configurations, frame rate and bitrate, per "Video quality" and the link (`Transport.overNetwork`); `ClusterVideoPlan` the same for the instrument cluster's screen (at most 15 fps) |
| `projection/` | `Projection` (virtual display + `LauncherPresentation`), touch/key/rotary injection into the UI. `CarScreen`: what a video channel draws on, `Projection` or `ClusterScreen` (the cluster's own virtual display with `ui/cluster/ClusterContent`; `ClusterLayout` fits it in the part the car shows). Phone apps in the car: `PhoneAppDisplay` (app side: the display, opening apps, keys and touches through one worker) over `AppDisplayHost` (in the Shizuku shell process: a VirtualDeviceManager device of the shell, association made with `cmd companiondevice`, its display has its own power so it runs with the phone locked; the shell identity needs a wrapped context, see its KDoc), `AppDensity` (the app's dpi for any car screen), `PointerMotion` (pointer mode's steps, acceleration and scroll swipe, pure), `TouchpadGestures` (a car's
touchpad: every 7 mm one way a step to the next control that way, sent as an arrow key with source TOUCHPAD that
`LauncherRoot` takes as a Tab with a direction; double tap = press (a single tap nothing), hold = long press; pure, fed by `InputChannel`), `PhoneAppChoices`. Shown by `ui/apps/` (`AppsScreen`: every app, ours and the phone's; `PhoneAppScreen`: the picture in a TextureView, the knob per app as keys (focus mode) or as our own drawn pointer (taps and swipes on the virtual touchscreen); holding the press opens a panel: mode, back to the bar, close the app; `PhoneAppChip` its status bar chip and messages) |
| `audio/` | Phone audio to the car: `CarAudio` picks the way. With Shizuku ready, `ShizukuCapture` + `AudioRouterService` (an AIDL user service running as the shell user, audio policy loopback mix, system APIs by reflection) *move* it; otherwise `AudioCapture` *copies* it (MediaProjection) and `PhoneSpeakerMute` mutes the phone. Navigation prompts: with Shizuku a second route feeds the car's guidance stream (`AudioSinkChannel` for both streams, `CarAudioFocus` shares the one audio focus); capture cannot take them, so otherwise `NavPrompts` notices them playing on the phone, lifts its speaker and ducks the music in the car. `PcmQuantizer` (float → dithered PCM, gain ramp) is shared. Also the car microphone |
| `media/` | `NowPlaying` (follows the active media session), media apps, library browsing |
| `phone/` | Calls (InCallService companion), contacts/call log, phone status (signal, battery; `PhoneSignal` shares the telephony listeners) |
| `notifications/` | Notifications shown in the car; `CarNotifications.reply` answers through the app's own Reply (RemoteInput). The quick replies and dictated replies are `ui/notifications/ReplyBar`, edited on the phone in `QuickRepliesPhoneSettings` |
| `voice/` | Voice commands: on-device speech recognition, `CommandParser`, `VoiceAssistant`; `Dictation` (a reply written from speech, never sent by itself); `CarMicPipe` (the car's microphone as the recognizer's audio, shared) |
| `home/` | Data behind the home widgets: `Agenda` + `CalendarEvents` (calendar), `FavoriteContacts`, `WeatherWidgetHost` + `WeatherProviders` (the phone's weather app widget, hosted like a launcher). The widgets themselves and their registry (`HomeWidgets`, one `HomeWidgetKind` per `WidgetType`) are in `ui/widgets/` (also `HomeGeometry`, `HomeEditor`); the arrangement (rows or columns of places, one per kind of car screen) in `settings/HomeArrangement` |
| `car/` | Data from the car: `VehicleData`/`CarState`, `FaultCodes`, `Units` (metric/imperial, °C/°F), `Viewport`. Vehicle values are canonical `VehicleField`s published by `VehicleSource`s (AA sensors, Exlap, demo) and merged by `VehicleMerger`; the UI never reads a protocol directly. `CarGpsGate`: whether the car's GPS can be believed (shared by the map and the arrival buttons). Touches: `TouchSpace` (what the touches themselves show), `TouchCalibration` (two taps pick how a doubtful car's touches are read; asked by `Projection`, drawn by `ui/launcher/TouchCalibrationOverlay`, kept per head unit in `projection/TouchMemory`) |
| `map/` | The map's data: `MapLocation` (car GPS, else phone GPS only while a map is on screen; heading from the GPS course, never the phone's compass; with no GPS an estimate from the car's speed, compass or checked gyroscope; `MapSource` says which), `MapStyle` (`res/raw/map_style.json`: our style on OpenFreeMap's vector tiles, colors as "@name" placeholders filled from `MapColors` in `CarTheme`, recolored in place on the day/night fade). Drawn by MapLibre in `ui/map/` (`CarMap` + `CarMapState` with the zoom with speed, `CarMapRoute` the route and maneuvers, `MapScreen`, `MapWidget`, `RoadPanel`: speed limit sign and road name). `roads/`: the road under the car, `RoadInfo` (only while a map is on screen) over `RoadTileStore` (Overture's transportation PMTiles read by HTTP range, newest monthly archive looked up, 48 MB disk cache), `PmTiles` + `VectorTile` (minimal readers), `OvertureRoads` (segments, limits by part/direction, names, numbers), `RoadMatcher` (nearest road weighed by heading, sticky); limits only where the data states them. `nav/`: guidance, a prototype on Valhalla's public demo server (bench only, the real routing source is still to choose): `Trip` (stops then destination, one list changed by the car, the voice and the phone page; kept 12 h, resumed at the next connection without the places within 300 m), `Navigation` (follows the trip while a car screen is up: route through every stop, reroute, stop reached, spoken prompts per the voice guidance setting, a turn announced once even across reroutes; `snapToRoute` puts the drawn car on the line within 10 m, `RoadInfo.snap` on the road within 8 m; split into `RouteRequester` (the route server), `RouteProgress` (where the car is along the route), `NavVoice` (spoken prompts)), `NavRoute` (Valhalla legs joined), `TripPace` + `PaceHistory` (the arrival time at the driver's pace: a trip starts from the median of their last guided trips, then follows its own), `PlaceSearch` (Photon, the phone's geocoder, shared links), `Destinations` (recents). `DestinationActivity` is the phone page (search, share target, the trip to edit), `ui/map/TripViews` the trip list (drag, or knob: press to pick up, turn, press) and the stop-or-destination choice |
| `smarthome/` | Smart home, generic: `SmartHomeProvider` (the interface a service implements; its KDoc says how to add one), canonical `SmartDevice`/`DeviceKind`/`DeviceAction`/`DeviceState`/`SmartPlace`, `SmartHome` (registry, choices, talks to services only during a session), `Preselection`/`ArrivalCandidates`, `Geofence` (pure fence logic) + `ArrivalWatcher` (car GPS, else phone location), `SecretStore` (Keystore AES-GCM), `SmartHomeAuth` + `SignInActivity` (OAuth redirect `betterauto://auth/<provider>`). `homeassistant/`: `HomeAssistantProvider`, `HaAuth` (OAuth), `HaSocket` (WebSocket, OkHttp), `HaMapping`, `HaLinkCard` |
| `exlap/` | VW group Exlap (extra vehicle data, read only): `ExlapClient` (protocol), `ExlapSettings`, `ExlapData` (+ `ExlapVehicleSource`), `ExlapMapping` (object names to canonical fields), `ExlapRows`, `ExlapPhoneSettings` (phone-only settings card) |
| `settings/` | `LauncherSettings` (persisted, StateFlows; the setting enums and `RoutePreferences` in `SettingsTypes`), `SettingsCatalog` (one declaration shown both in the car and on the phone), `RailLayout` |
| `ui/` | The car launcher: `launcher/` (root, status bar, app rail, focus zones, settings screen), `widgets/` (music), `phone/`, `vehicle/`, `notifications/`, `voice/`, `smarthome/` (screen, tiles, arrival panel, group card, phone section), `theme/`, shared bits (`CarFocus`, `CarText`, `CarIcons`, `Scrollbar`, `AlphabetJump`) |
| `MainActivity`, `PhoneSetup`, `PhoneSettings` | The phone app: setup steps (`PhoneSetup`), log, settings (the catalog plus phone-only sections; Advanced has `PhoneCertificateSettings` and `PhoneUpdateSettings`) |
| `update/` | The app updates itself from GitHub releases (the project's, or a fork the user sets): `AppUpdater` (check every 12 h on unmetered networks, download, check package/version/signing key, install when no car is connected and the app is closed: Shizuku's `pm install`, else `PackageInstaller`), `Releases` (the release list, pure), `UpdateJob` + receivers. Debug builds never update; `docs/DEVELOPMENT.md`, "Updates" |
| `src/debug/…/DebugInputReceiver` | Debug-only broadcasts to drive the car UI without a car (see its KDoc for the full list) |

## Car UI style

The car screen must look like a realistic, modern car UI (reference: an Audi A4 B9 MMI): calm, big,
legible at a glance, the same in every section. Before adding UI, copy an existing screen's patterns.

- **Colors**: only from `LocalCarColors` (`CarTheme`): `bg`, `surface`, `surface2` (cards inside a surface,
  chips), `line` (hairlines), `text`, `text2` (labels, secondary), `focus` (selection/focus), `album`
  (accent from the cover, music only). Day and night palettes switch with the car's night signal or the
  setting. Warnings use `WarningAmber`. No hard-coded colors elsewhere.
- **Text**: always `CarLabel` (`ui/CarText.kt`): size in sp, `FontWeight.Bold/ExtraBold` for values and
  titles, `tabularNumbers` for anything that changes (times, speeds), `shrinkToFit` where a value may be
  long. Typical sizes: screen title 26 ExtraBold, card title 21 Bold, label 18 `text2`, value 19 Bold,
  big tile values 32–40 ExtraBold.
- **Shapes and spacing**: cards rounded 24–28 dp on `surface`/`surface2`, padding 18 dp; chips and pill
  buttons fully rounded; round icon buttons 52 dp; gaps 10–14 dp. Rows inside cards: label left
  (`text2`), value right (Bold), a 1 dp `line` between rows.
- **Icons**: only `CarIcons` — our own 24 dp stroke icons (2 px lines, path strings). Add new ones there in
  the same style; no icon libraries.
- **Layout**: responsive. The frame can be landscape, portrait or very wide, and `Viewport` gives the part
  the car really shows (margins, insets). Use `BoxWithConstraints` and adapt (rows vs columns), never
  fixed screen sizes. Lists that scroll get a scrollbar (`LazyColumnWithBar`, `LazyVerticalGridWithBar`,
  `verticalScrollWithBar`, `Modifier.scrollbar(state)`).
- **Don't repeat the cluster**: main screens show only what the instrument cluster doesn't (no speed,
  no fuel gauge on the home screen); everything the car shares goes to the Vehicle section's "All data".
- **Status bar**: buttons that are always there (mic, bell) stay at the right, next to Wi-Fi/battery
  (which keep a steady width); buttons that come and go sit to their left, so nothing moves under the
  driver's finger.
- **Phone app**: same components and colors (it uses the car theme), cards per section; phone-only
  settings (e.g. Exlap) are separate sections after the shared catalog.

## Input: touch and the car's knob

Every screen must work fully with **touch** and with the **rotary knob / d-pad / keys** alone.

- Every interactive element uses `Modifier.carClickable(shape, label) { … }` (`ui/CarFocus.kt`): always
  focusable, activated by tap or center/enter, focus ring + slight zoom when focused, press feedback.
  Things that must react to touch but not take the knob (e.g. the notification banner) use a private
  tap-only modifier, like `carTapOnly` in `NotificationsWidget`.
- The knob turns = Tab / Shift+Tab through controls in order; the first knob move only *reveals* the
  focus (`LauncherFocus`). Nudges (the knob pushed sideways, d-pad keys) move between zones
  (`FocusZones`): the app bar, and on the screen every `Modifier.carZone()` (each home widget, the music
  player and its panel, the settings list and page); toward the bar from the last zone they land on the
  current section. A zone is entered back on the control the knob left there (nudged or turned out of it),
  and a nudge from the bar goes back to the zone the knob was in. Mark **one** main control per screen with
  `Modifier.contentFocus()` (where a nudge from the bar lands the first time). Overlays that wait for the
  driver (arrival panel) take the first knob move.
- Back (car key or Escape): closes the topmost thing (voice panel, detail, notifications go back to the
  previous section), otherwise goes home. Handle it in `onKeyEvent`/`onPreviewKeyEvent` like the
  existing screens.
- Steering-wheel media keys act on the player directly; the voice key (long press on VW) starts voice
  commands. Keys arriving from the car are logged as `Input: key …`.
- Overlays that wait for the driver (voice panel) take the focus on their main action (e.g. Cancel)
  and are dismissed by a tap outside.

## Settings

Declare a user setting once in `SettingsCatalog` (with a `LauncherSettings` StateFlow + setter) and it
appears both in the car's settings screen and in the phone app.

- Every setting has a `SettingsCategory` and a short **description** (what it does, and what Auto means),
  shown under its title everywhere, EN + IT: a setting without one is not finished. `more = true` puts it
  under the category's "More options".
- `ChoiceSetting` for chips; reuse `option_auto`, `option_on/off` etc. A boolean shows as a switch only
  with on/off or hide/show labels; two named choices stored as a boolean stay chips. Lists to tick are
  `ListSetting`s with a summary. A setting can refuse a value with a reason (e.g. hiding the last way to
  the notifications).
- Phone-only parts (sign-ins, system dialogs, typing) implement `PhoneSettingsSection` and are listed in
  `PhoneSettingsSections.all`; a `PhoneNote` in the catalog adds the car's "set up on the phone" line
  where the driver would look.
- The car settings (and editing the home or the bar) are available only while the car stands
  (`car/CarMotion`: P, parking brake or no speed; no data = available).
- No dead ends: every choice or setup keeps a visible way to change, redo or go back to Auto.

## Testing and debugging

- `scripts\deploy.cmd [-Tests] [-NoLaunch] [-Serial <id>]`: finds Java and adb, builds the debug APK,
  installs it, pre-approves audio capture, opens the app. `scripts\toggle-aa.cmd [-Show|-To BetterAuto|-To AndroidAuto]`
  switches between BetterAuto and the official Android Auto (both answer the head unit).
- `scripts\dhu.cmd [-Config default_720p] [-InputMode rotary]`: a car on this PC, Google's Desktop Head Unit
  connected to the phone over adb (no Pi needed; its console takes `day`/`night`, `dpad rotate left`, `screenshot`…,
  see `docs/DEVELOPMENT.md`, "Desktop Head Unit"). Usually the quickest bench; the Pi stays for aasdk and USB.
  `-Add status,cluster`: the cluster's turn-by-turn, phone and playback windows, and a second screen (DHU 2.1).
- Installing kills the running session: the head unit must reconnect (re-plug, or restart the bench head
  unit's core service; see `docs/DEVELOPMENT.md`).
- The log: `adb logcat -s BetterAuto` (also shown in the phone app). Logcat keeps only a few minutes: the same
  lines go to `files/log/events.txt` (1 MB files, 3 kept), read after a car trip with
  `adb shell run-as com.simoneluconi.betterauto cat files/log/events.txt` (debug builds). Car screen screenshot:
  `adb exec-out screencap -p -d <display id>` with the id of the "BetterAuto" display from
  `adb shell dumpsys SurfaceFlinger --display-id`.
- `DebugInputReceiver` (debug builds): `adb shell am broadcast -p com.simoneluconi.betterauto -a com.simoneluconi.betterauto.DEBUG_INPUT …`
  with extras for knob/keys, touches and drags in video pixels (`--es touch x,y` / `x1,y1,x2,y2`),
  section, theme, units, home widget slots, pretend calls/notifications/vehicle data/calendar/favorites, voice panel previews, connection
  problem notifications, video pipeline rebuild. Never drive the UI blindly: take a screenshot first.
- Map and car movement on the bench (debug builds): `--es mapDrive roads,lat,lon` drives a pretend car along the
  real roads (`tunnel`/`exit` take every GPS away); `TripRecorder` saves the car's movement data of every real
  session to `files/trips` (never commit those: they say where the car went) and `--es replay latest[,speed]`
  plays one again, or a GPX file (`/data/data/<package>/files/x.gpx`, copied there with `run-as`).
- Unit tests live in `app/src/test` (JVM; `android.util.Log` returns defaults). Protocol pieces are
  written so they can be tested without Android (e.g. `ExlapClient` against a scripted server).

## Known open points

- The H.264 encoder sometimes stops producing frames without an error (car screen frozen); the
  `VideoChannel` watchdog rebuilds the pipeline. Root cause not found yet.
- Factory head units verify the phone certificate against Google's; ours is self-signed.
- Shizuku started without root dies whenever the phone connects to the car by USB (the switch to
  accessory mode restarts adbd); BetterAuto then falls back to copying. Works with root, and will with
  wireless Android Auto.
- Video START goes out only once the car has given the screen (VIDEO_FOCUS PROJECTED), as Android Auto
  does: sent earlier, an Audi MMI (Harman MHI2) put up "observe the warnings on your phone" over the
  picture a few seconds in, depending on timing. A VIDEO_FOCUS_REQUEST goes out only if the car gives
  nothing within 1.5 s (Crankshaft waits for it). When the car takes the screen back (its own voice
  assistant, MEDIA key) the stream gets STOP, and a new START + SPS/PPS + keyframe when it returns: only
  resuming the frames brought the same warning. The car microphone opens only inside a
  VOICE_SESSION_NOTIFICATION START/END.
- Channels the cars offer that are not implemented yet: system audio,
  notifications, media browser, radio. Navigation status: the user's Audi offered it (cluster "enum") but never
  sent INSTRUMENT_CLUSTER_START; we ask for the navigation focus (NAV_FOCUS_REQUEST PROJECTED) when a
  guidance starts, as navigation apps do. The Audi grants it (NAV_FOCUS_PROJECTED) and sends no START, and so does
  Google's Desktop Head Unit, which shows the turn-by-turn sent without START: it now goes out once the focus is
  granted. The Audi (MMX2, cluster "enum") takes it, answers each with an empty message 255 and shows nothing on
  its Virtual Cockpit: it never did with the official Android Auto either, a limit of the car.
- A car GPS may send a second fix a tenth of a second after the last: the map draws at most one every 0.5 s,
  or MapLibre's glide (timed on the last gap) lurched. Out of a garage the Audi sent the old position, 3 km
  off, for a minute with satellites in use: `CarGpsGate` waits for the position to change. The guidance (navigation prompts) stream is tried on the bench
  only; in the car it still has to be heard.
- Wireless with an AAWireless dongle: it often drops the first session while it sets up its USB link to
  the car (retried automatically), and sends an empty control message 0 right before it hangs up (not
  understood yet). On a bench without a car it may never switch its WiFi on.
