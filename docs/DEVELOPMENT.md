# Development notes

## Architecture

```
 phone (BetterAuto)                                   head unit
 ──────────────────                                   ─────────
 USB accessory (AOA)  ◄──── "Android" / "Android Auto" ──── host
 AAP framing + TLS 1.2 (phone is the TLS server)
 control channel: version, TLS, service discovery, audio focus, ping
 video:  Compose launcher ─► VirtualDisplay ─► H.264 (MediaCodec) ─► channel 3
 audio:  phone playback capture ─► PCM ─────────────────────────────► channel 4
 input:  touch / keys / rotary knob ◄─────────────────────────────── channel 8
 sensors: night mode ◄────────────────────────────────────────────── channel 1
```

| Package | Role |
|---|---|
| `aap/` | Protocol: frame codec, TLS, session state machine, one class per service channel |
| `transport/` | Byte pipe to the head unit (USB accessory; TCP later for wireless) |
| `projection/` | The car screen: private `VirtualDisplay` rendering into the encoder, hosting the launcher in a `Presentation`; touch, keys and knob are injected into it |
| `video/` | H.264 Baseline encoder (`MediaCodec`) |
| `audio/` | Playback capture and delivery to the car, phone speaker muting |
| `media/` | Active media session of the phone (metadata, cover, controls), media apps |
| `ui/` | Jetpack Compose launcher: theme, focus handling, status bar, app rail, widgets, settings |
| `settings/` | Persisted launcher state |

UI sizes are in design units: 1 dp = 1 px on a 1280×720 screen, scaled to the real resolution.

## Build

Android Studio with AGP 9, Kotlin 2.4 (lifted by the Compose compiler plugin), Compose BOM.

```sh
./gradlew assembleDebug testDebugUnitTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows, `scripts\deploy.cmd` does the same in one go: it finds Java (Android Studio's own if none is
set) and adb (from `local.properties`), builds the debug APK, installs it on the connected phone,
pre-approves audio capture (`appops set ... PROJECT_MEDIA allow`) and opens the app. `-Tests` runs the
unit tests first, `-NoLaunch` skips opening the app, `-Serial <id>` picks a phone when more than one is
connected (a phone on both USB and wireless adb is taken by USB). Installing switches BetterAuto back on
if it was off, so the script warns when the official Android Auto is on too.

The protobuf files under `app/src/main/proto/aap_protobuf` are from opencardev/aasdk
(commit in `app/src/main/proto/AASDK_VERSION.txt`).

The APK carries the native libraries for ARM phones only (`arm64-v8a`, `armeabi-v7a`): the x86 ones, for
emulators, made up a third of its size.

## Releases

The version lives in one place, `val appVersion` at the top of `app/build.gradle.kts`; the version code
follows it (1.2.3 → 10203). The notes are in `CHANGELOG.md`, in English and Italian: new entries go under
"Unreleased", renamed to the version and date when it is released. Then, with everything committed and pushed:

```bat
scripts\release.cmd -DryRun      :: tests, the release APK and its checks; nothing published
scripts\release.cmd              :: the same, then the tag and the GitHub release
```

The script builds `assembleRelease -Pbetterauto.certs=dev`, checks that the APK is signed with the release
key (its fingerprint is in `app/build.gradle.kts`, `releaseKeySha256`) and carries only our development
certificate files, byte for byte, and publishes it with `docs/release-intro.md` and the English notes, as a
normal release marked "Latest" (also for `0.x`), so `releases/latest` in the README always finds it.
Everything it makes is in `build\release\<version>` (`-NoBuild` publishes what a dry run left there).

The release key is not in the repository: `%USERPROFILE%\.gradle\gradle.properties` holds
`BETTERAUTO_STORE_FILE`, `BETTERAUTO_STORE_PASSWORD`, `BETTERAUTO_KEY_ALIAS` and `BETTERAUTO_KEY_PASSWORD`.
Keep a backup of the keystore and its password: phones refuse an update signed with another key, so losing it
means every user uninstalling. Without those properties the release build is unsigned; debug builds keep the
usual debug key.

## Test bench

A Raspberry Pi 4 running Crankshaft (aasdk based) acts as the head unit, on a desk, with the phone
reaching the PC over wireless ADB while its USB port is plugged into the Pi:

```sh
adb tcpip 5555 && adb connect <phone-ip>:5555
```

Crankshaft needed fixes on the bench:

- patched `crankshaft-core` (source and build in `/home/pi/src/crankshaft-core`, original binary in
  `/usr/bin/crankshaft-core.orig`): hardware H.264 decode with `v4l2h264dec`, the configured video
  resolution actually advertised, audio playback;
- `/etc/crankshaft/crankshaft.json`: 1920×1080 video, smaller decode buffer, no pre-session USB
  reset, constant fast USB scan;
- `/etc/udev/rules.d/99-crankshaft.rules`: Crankshaft's discovery trigger run detached, so it no
  longer delays USB permissions by ~20 s;
- `/etc/udev/rules.d/99-crankshaft-aoap-restart.rules`: restarts the core when the phone is
  unplugged (the core misses the disconnect);
- `/etc/systemd/system/crankshaft-core.service.d/zz-audio-runtime.conf`: the core's PipeWire
  runtime directory and `ProtectHome=read-only`.

Each file explains itself and can be deleted to go back to the packaged behaviour.

### Desktop Head Unit (a car on the PC)

Google's Desktop Head Unit (DHU, SDK Manager > SDK Tools > "Android Auto Desktop Head Unit Emulator",
installed in `<sdk>\extras\google\auto`) is a head unit on the PC, with no Pi: Google's own implementation,
so it behaves closer to a factory car than aasdk. Like a factory car it verifies the phone's certificate: with our
self-signed development pair it ends the session ("Invalid peer certificate name", then "Verify returned: self
signed certificate"), so it needs a build with a certificate issued by Google (see "TLS certificate"). The phone
only needs USB debugging (cable or wireless ADB).

```bat
scripts\dhu.cmd                          :: 1920x1080 touch screen
scripts\dhu.cmd -Config default_720p     :: another configuration from <sdk>\extras\google\auto\config
scripts\dhu.cmd -InputMode rotary        :: knob only, like a car without a touchscreen
```

The DHU connects to the phone (Android Auto's "head unit server" way): the script forwards the port with
`adb forward tcp:5277 tcp:5277`, the debug broadcast `--es listen 5277` makes BetterAuto wait 60 s on the
phone's loopback (`AapService.ACTION_LISTEN_TCP`), then the DHU starts in the console. Its window is the car
screen (mouse = touch); its console takes commands, `help` lists them: `day`/`night`, `dpad rotate left`/`right`
and `dpad click`/`back` (the knob; with the touch configuration they send nothing, use `-InputMode rotary` or
`hybrid`), `keycode media_next`, `focus video` (the car takes the screen back), `restrict all`, `location`,
`speed`, `mic begin`, `screenshot C:/full/path/shot.png` (forward slashes; without a name it refuses). Closing
the window or `quit` ends the session. The car screen in a screenshot shows the phone's real notifications and
music: keep such pictures out of the repository.

The DHU quits as soon as its console reads the end of its input: started from a tool with no terminal, keep
its stdin open (`tail -f cmd.txt | desktop-head-unit.exe ...`, commands appended to `cmd.txt`).

A car with a touchpad: `-Config touchpad` (no touch, a 240x240 pad of 55 mm that navigates and taps to select)
opens a "TouchPad" window next to the screen; drag the mouse in it. The car sends the bare finger, BetterAuto reads
the gestures (`TouchpadGestures`); the log shows the pad at service discovery ("touchpad: …").

The car's other displays: `-Add` layers more configurations after the main one.

```bat
scripts\dhu.cmd -Add status              :: the cluster's status channels, each in a window of the DHU
scripts\dhu.cmd -Add status,cluster      :: plus a second screen for the cluster (DHU 2.1)
scripts\dhu.cmd -Add cluster_cockpit     :: a cluster screen shaped like a Virtual Cockpit's (1080p, 1440x455 shown)
```

- `status` (ours, `scripts\dhu\status.ini`): navigation status (turn-by-turn, the "Instrument cluster" window:
  arrow, distance, road, plus phone status), and media playback status (title, artist, source, position).
- `cluster` and `auxillary_nav` (DHU 2.1, spelled so): a second video screen, a cluster or a navigation-only
  display, each with its own input (the DHU lists the cluster screen before the main one). `cluster_cockpit` (ours,
  `scripts\dhu\cluster_cockpit.ini`) is the same with a Virtual Cockpit's size, as head unit mods announce it.
  With "Instrument cluster screen" on (Settings › Display › More options; debug `--es clusterScreen on`, from the
  next connection) BetterAuto draws the cluster: `CarDisplays` picks the sink (CLUSTER, else AUXILIARY), a second
  `VideoChannel` (role CLUSTER, `ClusterVideoPlan`: the smallest offer, at most 15 fps, Light's bitrate) feeds a
  `ClusterScreen` (its own virtual display at the car's size and density, `ui/cluster/ClusterContent`), and its input
  opens as `ClusterInputChannel` (keys bound and logged only). Off, the cluster and its input are left closed.

DHU 2.1 is on the SDK's beta channel only: either switch Android Studio's SDK updates to beta, or put the zip
listed for `extras;google;auto` 2.1 in `https://dl.google.com/android/repository/repository2-3.xml` in
`<sdk>\extras\google\auto-2.1` (check its SHA-1 there). The script takes the newest DHU it finds.

Like the user's Audi, the DHU offers the navigation status channel and grants the navigation focus, but never
sends INSTRUMENT_CLUSTER_START: the turn-by-turn goes out once the focus is granted (`NavigationStatusChannel.onNavFocus`),
and the DHU shows our turn, distance and road. For a guidance without a car on the road: `--es mapDrive
43.3105,11.3265,0`, then `--es navigate 43.3188,11.3316`, then `--es mapDrive route,40`. `scripts\dhu-shots.ps1 -OutDir
<folder>` saves every DHU window (main screen, cluster, status) as a picture, also when covered; the console's
`screenshot` takes only the main screen.

## Disabling Android Auto

The official app must be disabled, or it opens the USB accessory before BetterAuto:

```sh
adb shell pm disable-user --user 0 com.google.android.projection.gearhead
adb shell pm enable com.google.android.projection.gearhead   # to bring it back
```

On Windows, `scripts\toggle-aa.cmd` swaps the two: whichever is on goes off (`pm disable-user`, data
kept) and the other comes on. `-Show` only tells which one is on, `-To BetterAuto` or `-To AndroidAuto`
picks one, `-Serial <id>` picks the phone.

## Debugging

- Protocol log: in the app, or `adb logcat -s BetterAuto`.
- Debug overlay (Settings → Debug overlay): frame-accurate clock, render/sent fps, encoder,
  audio format and state, link, night mode.
- Screenshot of the car screen, taken on the phone:

  ```sh
  adb shell dumpsys SurfaceFlinger --display-id   # find the "BetterAuto" display id
  adb exec-out screencap -p -d <id> > car.png
  ```

- Simulate the car's knob and keys (debug builds only; the receiver needs the DUMP permission, which
  the adb shell holds and other apps don't):

  ```sh
  adb shell am broadcast -p com.simoneluconi.betterauto -a com.simoneluconi.betterauto.DEBUG_INPUT --ei rotary 1
  adb shell am broadcast -p com.simoneluconi.betterauto -a com.simoneluconi.betterauto.DEBUG_INPUT --ei key 23  # center press
  adb shell am broadcast -p com.simoneluconi.betterauto -a com.simoneluconi.betterauto.DEBUG_INPUT --ei key 4   # back
  ```

- Try other car screens on the bench: the launcher is drawn only in a centered area of the frame,
  the same way head units apply their margins (`off` goes back to the real screen):

  ```sh
  adb shell am broadcast -p com.simoneluconi.betterauto -a com.simoneluconi.betterauto.DEBUG_INPUT --es screen 9:16      # portrait
  adb shell am broadcast -p com.simoneluconi.betterauto -a com.simoneluconi.betterauto.DEBUG_INPUT --es screen 1920x720  # wide dashboard
  ```

  Home widgets: `--es home "rows:map|clock,music"` arranges them (rows or columns; lines split by `|`,
  their places by `,`, a place's swipe-away widgets after `+`; music, notifications, favorites, clock,
  calendar, weather, map; `default` resets it) for the last car's kind of screen, or `--es homeShape portrait`,
  and opens the home screen; `--es editHome move2` moves place 2 in the edit mode; `--ez widgetDemo true` shows pretend calendar events and favorites (`false` the phone's own);
  `--es vehicle demo` gives the clock an outside temperature; `--es formats uk` (italy, us, uk, auto)
  sets how dates and numbers are written, e.g. English dates for screenshots.
  Navigation prompts: `--es navPrompt "In 300 metres, turn right"` speaks it like a navigation app
  (guidance usage): with Shizuku it goes to the car's guidance stream, otherwise the phone speaks it
  and the music in the car is lowered meanwhile (`Car audio: navigation prompt ...` in the log).
  `--ez copyAudio true` copies the audio as without Shizuku for the current connection (`false` goes
  back), to try that path on a phone that has Shizuku. The bench Crankshaft takes the guidance stream
  and ducks its music but does not play 16 kHz audio: the prompt itself is heard only in a car.
  To find what a car objects to: `--es skipChannels "phone status,media status"` leaves those channels
  (their log names) closed from the next session on (`""` opens them all again), `--ei videoConfig 1`
  uses another of the car's video configurations (`-1` back to the car's choice).
  The video otherwise follows "Video quality" (`video/VideoPlanner`: of the car's configurations of one shape, the
  biggest within the quality's short side; frame rate and a bitrate with ceilings by size, lower over a network;
  "Video ready: configuration N, … quality …: fps, kbps" in the log; `--es videoQuality light|standard|high`).
  Head units whose pixels are not square (`pixel_aspect_ratio_e4`) get the launcher laid out wider and squeezed
  back (`ProjectedLauncher`); `--es pixelAspect 1.4` pretends one, and the Desktop Head Unit takes
  `pixelaspectratio = 1.4` in its `[general]` section (a layer for `scripts\dhu.cmd -Add`), stretching its window.
  Its console `tap x y` is then in the stretched window's pixels.
  `--es exlapDump doorState` logs the raw Exlap values the car sent last for objects whose name contains
  the text (e.g. to see whether a car really fills an object, or what it sends for hazards).
  Other extras: `--es section music`, `--ez musicPanel true`, `--es theme night`,
  `--ez night true` (the car's night sensor), `--es call ringing` (a pretend call: ringing, dialing,
  active, holding, ended or off; the call screen buttons work on it; `--ei phoneKey 1` presses the car's phone key
  on it, also with no car, as a car without answer and hang-up keys does, `0` as one with them). The pretend call also goes to the
  car's phone status channel (instrument cluster), logged as `Phone status: …`; `--es cluster call`
  pretends the car's display pressed a button (call or enter answers a ringing call).
  Pretend messages: `--es notify "Text" --es from "Name"` (add `--ez group true` for a group chat);
  `--ez demo true` shows only pretend notifications, for screenshots without personal data
  (see `docs/screenshots`). `--ez rebindNotifications true` binds the notification listener afresh (turned off
  and on, then its access stated again through Shizuku), as done where Android left it unbound; check with
  `adb shell dumpsys notification` that the listener's binding changed and its access stayed.
  `--ez vitals true` logs one "Memory:" line now (a session logs one a minute, with the WiFi signal on a
  wireless link). A wireless session the app was killed in is connected again at the next start within 3
  minutes (`WirelessResume`), when the device is watched for auto-connect.
  Vehicle: `--es vehicle demo` fills the vehicle screen with pretend data (`off` clears it,
  `diagnostics` opens the fault codes); `--es dtc "P0300,P0171"` sets the fault codes;
  `--es passenger on` pretends someone sits beside the driver (`rear`, `off`, `none`), which the
  notification privacy follows when it is on Auto.
  App bar: `--es rail "MAP:GROUP_1,VEHICLE:GROUP_1"` arranges it (`default` resets it).
  Voice: `--es voice probe [--es phrase "chiama Mario Rossi"]` checks the phone's on-device speech
  recognizer with a synthesized phrase fed as raw audio, like the car's microphone; `--es voice mic`
  listens to the phone's microphone. Results and timings go to the log (`Voice probe:`).
  Voice commands: `--ei key 84` is the steering wheel voice button; `--es mic phone` (or `car`) picks the
  microphone. The bench Pi announces a microphone but sends no audio, so use `phone` there.

- *Car UI preview* in the app shows the launcher full screen on the phone.

## Home widgets

The home is a `HomeArrangement` (`settings/HomeArrangement`): rows or columns, each line with up to three
places, each place its widgets (the first shown, the others a swipe away) and its share of the space; at most
six places. One is kept per kind of car screen (`ScreenShape`, landscape or portrait; one never arranged
follows the other turned), so a car with the other kind doesn't upset it. A screen too small for all of them
(`HomeRoom`: a place is at least 260×180) shows the extra ones a swipe away in a neighbour, never cut.
`ui/widgets/HomeGeometry` lays it out for the home, its editor and the phone's picture, with the lines a finger
drags and the drops of a place being moved (swap, beside, a line of its own).

Each place holds `WidgetChoice`s: a `WidgetType` plus an optional parameter, saved as `TYPE` or
`TYPE:param`. `ui/widgets/HomeWidgets` lists one `HomeWidgetKind` per type: its name
and icon in the picker, the choices it offers on this phone (none hides it, one per parameter for a
kind that takes one, e.g. a smart-home group) and the composable. A new widget is one enum value and one
entry there; the car's and the phone's pickers follow.

Widgets watch their data only while on screen: the minute tick, a `ContentObserver` on the calendar or
the contacts. The weather widget is the phone's own weather app widget, hosted with `AppWidgetHost` like a
launcher (`home/WeatherWidgetHost`): the provider is picked by name (`WeatherProviders`), binding needs
the system dialog once (from the phone app; "always allow" makes later ones silent), the host listens
only while the widget is shown and the car shows our screen, and the hosted view never takes the focus
or a touch. It follows the phone's dark mode, not the car's night mode.

## Vehicle data sources

The screens read only canonical fields (`car/VehicleField`: one meaning, one metric unit each). Every
protocol is a `VehicleSource` that maps its own names to those fields and publishes them to
`VehicleData`; `VehicleMerger` picks each field from a live source first, the higher priority among
live ones (the Android Auto sensor channel over a car maker's protocol), else the newest last-known
value. A new protocol is one more source class with its mapping; values it can't map yet go to the
"All data" page as raw rows under the source's name.

Exlap (`exlap/`) reads every object once at login (logged as `Exlap: first values, ...`, objects with
personal data named without values), then subscribes only to what the screens need
(`VehicleData.demand`): seat occupancy always, the overview's objects while the vehicle screen is open,
everything while "All data" is (dropped 30 s after leaving). `ExlapMapping` holds the object names and
their sources.

## Smart home

Everything outside `smarthome/<service>/` works on the canonical model of `smarthome/` and never knows
the service: the car screen, the arrival buttons, the device selection, the phone section, the widget
card (`SmartHomeGroupCard`). A service is a `SmartHomeProvider`; its KDoc lists what adding one takes.
`SmartHome` asks providers to follow the chosen devices only while a car session runs (or a smart-home
screen is open), so the phone does no network work otherwise.

Sign-in: services with OAuth use a client id page per service on the project's GitHub Pages, branch
`gh-pages` (not on `main`): `https://simoneluconi.github.io/BetterAuto/auth/<provider id>/`, declaring
`<link rel="redirect_uri" href="betterauto://auth/<provider id>">` in its first 10 kB. The browser comes
back to `SignInActivity` (scheme `betterauto`, host `auth`), which hands the query to the provider with
that id. Adding a service with OAuth: its page on `gh-pages`, then the provider (client id and redirect
from `SmartHomeAuth.clientId(id)` / `redirectUri(id)`). Home Assistant: `/auth/authorize`, code
exchanged at `/auth/token`, refresh token kept (encrypted with `SecretStore`); "Advanced" takes a
long-lived token instead. After linking, `get_config` gives the home's name and, when the address typed
only works at home, its external URL (or the Nabu Casa remote one), used from then on.

Home Assistant data comes over the WebSocket API (`HaSocket`, OkHttp): `get_states`,
`config/area_registry/list`, `config/device_registry/list`, `config/entity_registry/list`,
`homeassistant/expose_entity/list` (admin only) and `get_config` when the phone app reads the devices;
in the car only `subscribe_entities` with the chosen entities and `call_service`. Pre-selection: what is
exposed to a voice assistant, of car-useful kinds; with nothing exposed, a guess by kind (no sensors, at
most 24). Hidden, disabled, configuration and diagnostic entities never show.

Arrival buttons: the place is the provider's home zone (radius) plus the driver's offset (300 m by
default); they show inside it, also when the session starts there, and hide 150 m past it. Position:
the car's GPS (Android Auto location sensor) when it talks, otherwise the phone's platform location,
one fix at a time, the next one when the car could at the earliest reach the nearest edge (distance /
speed, 40 m/s or the car's speed ×1.5, 5 s to 10 min), plus passive fixes. Each check is logged:

```
Smart home: homeassistant 812 m, outside, next check in 20 s
Smart home: entered the place of homeassistant at 380 m: arrival buttons shown
```

Debug (see `DebugInputReceiver`): `--es smarthome demo` adds a pretend service with devices and a home
place (`off` removes it, `open` opens its screen); `--es arrival inside|outside|"distance 2000,90"|panel|real`,
`--es location 45.46,9.19[,50]` (`off`), `--es drive 2000,50[,90]` (a drive through the home place, in
and out again) replace the position, with the real devices too, also without a car session;
`--ez carGps true` feeds them like the car's GPS instead of the phone's polled location.

## Shizuku (optional audio routing)

With [Shizuku](https://shizuku.rikka.app/) running and BetterAuto allowed, `CarAudio` starts
`AudioRouterService` as a Shizuku user service: it runs as the shell user (which holds
`MODIFY_AUDIO_ROUTING`), registers an audio policy whose loop-back mix takes media/game/unknown
audio away from the speaker, and streams it as float PCM through a pipe. Two details matter: the policy
calls run with the service's own identity (`Binder.clearCallingIdentity`), and the recorder is attributed
to `com.android.shell`, or the audio server refuses it. Everything falls back to playback capture.

Some phones cannot run any Shizuku user service: Shizuku's starter makes the app's `Application`, and on
ColorOS 13 a vendor hook in `LoadedApk.makeApplication` reads the process name, null there, and throws
(Shizuku's log: `ShizukuServiceStarter: unable to start service`). When the user service does not come up,
`ShizukuShellProcess` starts our own: Shizuku's `newProcess` runs `app_process` as the shell user with our APK
as class path, `ShellMain` builds the service on the shell package's context (no `Application`) and hands its
binder to `ShellServiceProvider` (shell or root callers only), whose reply is a binder of the app the process
watches: it ends with the app, cleanly. It runs in the background of the shell Shizuku started, out of reach of
Shizuku's own kill when the app dies: that came before the routes were unregistered, and the audio device
vanishing at once made the phone pause the music (`ACTION_AUDIO_BECOMING_NOISY`). Once that worked, the phone goes straight to it until its build fingerprint or
Shizuku's version changes (`Shizuku: audio service running in our own shell process` in the log). To try it on
a phone whose user service works: `--es shizuku own` (`userService` goes back).

Without root, Shizuku dies whenever the phone switches its USB port to accessory mode (adbd restarts),
so with the cable it only helps on rooted phones. Debug: `--es shizuku probe` routes audio for 3 s and
logs bytes and peak; `--es shizuku allow` asks for the permission.

### Phone apps in the car

The same shell process runs `AppDisplayHost`: a VirtualDeviceManager device of the shell user whose display has a
display group, and so a power state, of its own, so its apps keep running with the phone locked
(`LOCK_STATE_ALWAYS_UNLOCKED`). Creating a device needs a companion association with an app-streaming profile:
the first time, the shell makes one for itself (`cmd companiondevice associate <user> com.android.shell
02:42:41:55:54:4f android.app.role.COMPANION_DEVICE_APP_STREAMING`, a made-up address). It stays on the phone,
also after BetterAuto is uninstalled; `adb shell cmd companiondevice list <user>` shows it and
`adb shell cmd companiondevice disassociate <user> com.android.shell 02:42:41:55:54:4f` removes it.
The system finds the association by the caller's package name: the shell's context must carry
`com.android.shell` (see `AppDisplayHost.shellIdentity`).
The display is public (still its own content only): on a private one the phone's keyboard, another app, may not add
its window ("does not have access" in the log) and typing was impossible. Its keyboard policy is local
(`setDisplayImePolicy`), so the keyboard shows in the car. The device has a d-pad and a touchscreen but no virtual
keyboard: with one attached a Samsung counts a physical keyboard (`isAccessoryKeyboard 1`) and hides the on-screen
one, so Tab and Shift+Tab are injected on the display instead. Debug: `--es apps start,<package>` (keys, taps, power,
see `AppDisplayProbe`; not with a car session's phone app open: they share the one display), `--es phoneApps
<packages>` sets the chosen apps, `--es screen 800x480` tries the density on other screens.

## TLS certificate

The phone identity is read from the PEM files (`.pem`, `.crt`, `.cer`, `.key`) at the root of
`app/src/main/assets/`, whatever their names: the private key (`BEGIN PRIVATE KEY`, PKCS#8, unencrypted)
and the certificates are told apart by content, the key is paired with the certificate it signs for, and
any other certificates complete the chain. One file may hold everything. If no usable pair is found the
phone shows a "no usable certificate" notification and the log says what is missing.

To try another identity, put its files in `app/src/main/assets/` next to ours: `.gitignore` keeps them out of
the repository, and since an APK may carry only one pair the build leaves ours out while yours are there.
`-Pbetterauto.certs=dev` builds with ours anyway (the public releases do), `-Pbetterauto.certs=own` fails if
yours are missing.

Without building, the phone app imports one: Settings › Advanced › Phone certificate takes the key and its
certificate from files on the phone (PEM, or binary DER, read the same way). `aap/PhoneIdentity` keeps it in the
app's data, the key encrypted with a Keystore key, and it wins over the APK's files. An APK built with its own
certificate has it copied there too at its first start (told from ours by its SHA-256: `devCertificateSha256` in
`app/build.gradle.kts`, given to the app as `BuildConfig.DEV_CERTIFICATE_SHA256`; the build stops if
`phone_cert.pem` holds another certificate, so give your own files other names), so an update to an APK that carries
only ours keeps working: an update replaces the APK, never the app's data. Only a version with this feature copies
it: an APK of your own older than that, updated straight to one with only ours, loses it (import the files then).
Removing it there goes back to the APK's.

The files in the repository are a throwaway self-signed development certificate. aasdk-based head units
do not verify the phone's certificate; factory head units and Google's Desktop Head Unit (2.0 and 2.1) expect one
issued by Google (the DHU checks the subject name, then the chain), so BetterAuto only
works with head units that skip the check (see the README). When a car refuses the connection, the phone shows a
notification explaining the reason (`ConnectionProblem`); `--es problem <name>` on the debug broadcast
shows any of them without a car. A refused certificate's notification opens the phone certificate's settings.

## Updates

A release build updates itself from GitHub releases (`update/AppUpdater`): every 12 hours on an unmetered
network (a `JobScheduler` job) it reads the repository's list of releases, takes the newest above its own version
that has an APK (pre-releases count, drafts don't), downloads it into `noBackupFilesDir/update` and checks it:
the size and SHA-256 GitHub lists for the file (its `digest`; where none is listed the signing key decides alone;
a file that doesn't match is thrown away and fetched again at the next check), our package, a higher version code, signed with the installed app's key alone. It installs when no car is
connected or connecting (no session, `AapService` not running, no wireless join under way) and the phone app is not
on screen: a session's end waits 3 minutes (a wireless car may come back), the app leaving the screen 10 minutes
(put off again when it comes back). With Shizuku the shell service runs `pm install --user <ours> --pkg <ours>`
(silent; `--es shizukuInstall x.apk` on the debug broadcast tries that path with a debug APK); otherwise `PackageInstaller`, silent from Android 12 once the app installed
itself, else Android's confirmation opened from a notification. The first start of the new version clears the
download and says so in a notification that opens the release's notes.

The phone settings (Advanced › Updates) choose Automatic, Notify only (it says, installs on request) or Off, check
or install on request, and may follow another repository (a fork): its releases must be signed with the same key as
the installed app, as Android requires. Debug builds never update; a release build signed with another key than
ours (`releaseKeySha256` in `app/build.gradle.kts`, also read by `release.ps1`) only follows a repository its user
set. Everything it does is in the log, prefixed `Updates:`.
