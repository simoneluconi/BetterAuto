# BetterAuto

**A custom launcher for the car's Android Auto screen, with the Android Auto protocol written from
scratch.**

BetterAuto is an Android app that takes the place of Android Auto on the phone. When the phone is
connected to a head unit, by cable or wirelessly, BetterAuto answers instead of Google's app, speaks the Android Auto
protocol itself and shows its own interface on the car screen: a widget-based home designed for the
road, with music, phone, notifications, vehicle data and voice commands.

It runs on head units that don't check the phone's certificate, such as the open-source Android Auto
receivers [Crankshaft](https://github.com/opencardev/crankshaft) and OpenAuto. Factory head units
built into cars want a certificate issued by Google: see [Where it works](#where-it-works). The
project is also a fairly complete map of what it takes to replace Android Auto on the phone side.

> ⚠️ Personal, experimental project, not affiliated with or endorsed by Google. Android Auto is a
> trademark of Google LLC.

## Download

**[⬇️ Get the latest version](https://github.com/simoneluconi/BetterAuto/releases)**: open the link on the
phone, tap the newest release, then `BetterAuto-x.y.z.apk` under *Assets*, and allow your browser to install
apps when Android asks. Android 10 or newer.

Install it once: from then on **BetterAuto updates itself** from these releases, on Wi-Fi, when no car is
connected and the app is closed, keeping your settings (Settings › Advanced › Updates: automatic, notify only or
off). The setup steps are in [Trying it](#trying-it).

## Screenshots

All taken from the car screen on the test bench. Messages, calls, calendar, car data and the smart
home are made up (the app has a demo mode for this).

| Home | Vehicle |
|---|---|
| ![Home with the music player](docs/screenshots/01_home_music.jpg) | ![Vehicle overview](docs/screenshots/17_vehicle.jpg) |
| **Fault codes, explained** | **Voice commands** |
| ![Fault codes](docs/screenshots/18_vehicle_diagnostics.jpg) | ![Voice: calling a contact](docs/screenshots/21_voice_calling.jpg) |
| **Smart home** | **Arriving home** |
| ![Smart home devices](docs/screenshots/22_smart_home.jpg) | ![Arrival buttons for the gate and the garage](docs/screenshots/23_arrival_buttons.jpg) |
| **Widgets: calendar, favorites, clock** | **Settings** |
| ![Home with calendar, favorites and clock](docs/screenshots/02_home_three_widgets.jpg) | ![Settings](docs/screenshots/11_settings.jpg) |
| **Call in progress** | **Night theme** |
| ![Call in progress](docs/screenshots/10_call_active.jpg) | ![Night theme](docs/screenshots/12_home_night.jpg) |

More in [docs/screenshots](docs/screenshots): notifications, music library, keypad, portrait and
wide screens.

## Where it works

Android Auto opens every session with a TLS handshake inside the protocol. The head unit is the TLS
client and the phone is the server, so the phone presents a certificate, and what matters is whether
the head unit checks it.

- **Head units that don't verify the phone.** Open-source Android Auto receivers built on
  [aasdk](https://github.com/opencardev/aasdk), such as
  [Crankshaft](https://github.com/opencardev/crankshaft) and OpenAuto, skip the check
  (`SSL_VERIFY_NONE`), and so can other DIY receivers: BetterAuto works with them. Aftermarket radios
  with their own Android Auto receiver might too; none has been tried yet.
- **Factory head units**, the ones built into cars, accept phones whose certificate is issued by
  Google's Android Auto certificate authority. BetterAuto ships with a self-signed development
  certificate, so they refuse the connection, and the phone shows a notification explaining why.
  If you have a certificate your car accepts, import it in the app: **Settings › Advanced › Phone
  certificate**, picking the certificate file and its private key (PEM). It stays in the app's data, so
  updates keep it.

How the phone's certificate is loaded is described in
[docs/DEVELOPMENT.md](docs/DEVELOPMENT.md#tls-certificate).

## What it does

Developed and tested with a Raspberry Pi 4 running Crankshaft as the head unit:

- 🔌 **The Android Auto protocol, from scratch in Kotlin**: USB accessory (AOA) negotiation, or wireless
  (Bluetooth handshake, the head unit's WiFi, TCP; auto-connect when the car comes on), framing, TLS,
  service discovery, audio and video focus, and one class per service channel.
- 🖥️ **The car screen is a Jetpack Compose app**, drawn on a private virtual display, encoded as
  H.264 in hardware and streamed to the car; touch, rotary knob, joystick and steering wheel buttons
  come back the other way.
- 🎵 **Music player** for whatever plays on the phone (Spotify, YouTube Music, local FLAC
  players…), with cover art, colors taken from the album, library browsing and big controls.
- 🔊 **Car audio over the same connection**, uncompressed PCM, captured from the phone and reduced to the
  car's format only at the very end, with dithering.
- 🚘 **Now playing, calls and phone signal on the car's own displays** (instrument cluster, driver
  info screen) when the car supports it.
- 📞 **Phone**: recents, favorites, contacts with A–Z jump, keypad, and a call screen to answer,
  hang up, mute and hold, also from the steering wheel's phone keys (call audio goes through the car's
  Bluetooth, as with Android Auto).
- 🔔 **Notifications** grouped by chat, with filters per app and for group chats, a quiet mode, and
  a privacy mode that hides what they say (on Auto, only while the car reports a passenger).
- 🚗 **Vehicle**: everything the car shares (tyre pressure, range, odometer, climate, gear, doors…),
  fault codes explained in plain words, and an engine-light shortcut in the top bar. On VW group cars
  the extra data of Exlap fills in what the standard Android Auto sensors leave out.
- 🏠 **Smart home** (Home Assistant first, other services can plug in): your gates, garage doors,
  locks, lights, scenes and scripts as big tiles with live state, one tap to act. Linking takes the
  address and Home Assistant's own sign-in; the devices you already share with your voice assistants
  come ticked. Arriving home (by the car's GPS, or the phone's during the drive) the gate and garage
  buttons slide in by themselves.
- 🗺️ **Map** in our own calm style, day and night, following the car: its own GPS when it has one,
  otherwise the phone's (switched on only while a map is on screen), heading from the way the car
  moves, and through tunnels an estimate from the car's speed. The road's name and number and its speed
  limit (only where the map data states it), a zoom that widens with speed. Zoom with the knob, press to
  come back to the car; also as a home widget. Free OpenStreetMap data, no account.
- 🧭 **Directions** (first version): a destination sent from another app ("Share" on a place), searched on
  the phone, picked among the recent ones or said ("take me to…"); stops on the way, reordered in the car or
  from the phone by a passenger; spoken prompts (full, alerts only or muted); the next turn on the car's
  instrument cluster where the car offers it. A trip broken off by switching the car off goes on at the
  next connection. Routes come from Valhalla's public demonstration server while the routing source for
  everyday use is chosen.
- 🎙️ **Voice commands** through the car's microphone, recognized offline by the phone itself:
  calls (with a cancel window before dialing), music, sections, quiet mode, reading messages.
- 🧩 **Widget home** with up to six widgets placed as you like, in rows or columns (one big and two small,
  two rows of which one split in half...), in the car or on the phone; landscape and portrait car screens
  each keep their own. An app bar and a top bar arranged from the settings. Widgets: music, notifications, favorite contacts (one tap calls), a big clock with the
  outside temperature, today's and tomorrow's events from the calendars you pick, and the weather, shown by hosting the
  phone's own weather app widget (no weather service of ours). Sensible defaults, nothing to set up
  unless a widget needs a permission, asked on the phone only when it is picked.
- 🌗 **Day and night themes** following the car's lights.
- 📐 **Any screen shape**, from 800×480 to wide dashboards and portrait displays.
- 🌍 English and Italian, following the phone's language.

Ideas for what could come next: speed camera warnings, fuel stations on the map, more smart-home
services, a trip log.

## Trying it

You need an Android phone (Android 10 or newer), a head unit that doesn't verify the phone (see
[Where it works](#where-it-works); a Raspberry Pi with
[Crankshaft](https://github.com/opencardev/crankshaft) is the easy route) and a computer with
[ADB](https://developer.android.com/tools/releases/platform-tools).

1. **Install the APK** (see [Download](#download); each release says what changed), or build it with
   Android Studio, see [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md). Open the app and follow its setup
   checklist. A copy you build yourself is signed with your own key: it doesn't take the published
   updates (Android refuses them), and moving to the published APK means uninstalling it once; import your
   certificate again afterwards.
2. **Disable the official Android Auto app**, otherwise it grabs the USB connection first. The
   `adb` commands to disable and re-enable it are in
   [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md#disabling-android-auto).
3. **Optional, only without [Shizuku](#with-shizuku-the-sound-is-moved-like-the-official-app): skip
   the audio prompt.** Without Shizuku the sound is copied, and Android asks for that on every
   connection; this answers once for all (with Shizuku there is no prompt to skip):

   ```sh
   adb shell appops set com.simoneluconi.betterauto PROJECT_MEDIA allow
   ```

4. **Plug the phone into the head unit** and pick BetterAuto when Android asks which app to open. A
   wireless head unit or a wireless dongle is picked in the app's *Wireless* page instead, once: from
   then on the phone connects by itself when the car comes on.

## Car audio: how it works

The official Android Auto is a system app, with permissions that let it *move* all of the phone's
sound to the car. BetterAuto is a regular app, so by default it *copies* other apps' sound instead,
through the screen-capture permission. It works well, with a few side effects:

- Android shows a permission prompt on every connection (an `adb` command removes it) and a
  screen-sharing indicator while audio goes to the car;
- the phone's own speaker is muted while connected, since the sound is copied, not moved;
- apps can refuse to be captured (paid video apps, and recent Spotify versions): their sound then
  stays on the phone, with a notification saying why;
- navigation prompts (Maps, Waze...) can't be captured at all: BetterAuto lets them play on the
  phone, bringing its speaker back up while they speak, and lowers the music in the car meanwhile
  (for that moment the music is heard faintly from the phone too);
- calls go over Bluetooth, which is what Android Auto does too.

Sound quality is great: Android Auto carries uncompressed PCM (typically 48 kHz / 16-bit), better
than Bluetooth.

### With Shizuku: the sound is moved, like the official app

If [Shizuku](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api) is installed,
running and BetterAuto is allowed to use it, BetterAuto moves media audio to the car the way the system
app does (an audio policy registered through Shizuku): no permission prompt, no screen-sharing
indicator, the phone speaker is not muted by BetterAuto (the sound simply isn't there any more), and
apps that only block capture by regular apps play too. Navigation prompts go to the car on their own
stream, which the car plays over the music, lowering it, as with the official app (if a car has no
such stream, they stay on the phone and the music is lowered under them). The app's setup checklist shows whether Shizuku
is installed, running and allowed. Without Shizuku, or if it stops, BetterAuto copies the sound as
described above, automatically.

- **With the USB cable, Shizuku needs a rooted phone.** Started without root (wireless debugging),
  Shizuku stops as soon as the phone connects to the car: switching the USB port to accessory mode
  restarts Android's debugging service, which Shizuku runs under. BetterAuto then falls back to
  copying. Connected wirelessly (a wireless head unit or dongle) there is no such limit.
- Without root, Shizuku must be started again after every phone restart. Keep *Developer options*
  and *USB debugging* on, enable *Disable adb authorization timeout* (Android 11+) and let Shizuku run
  in the background (see the [Shizuku guide](https://shizuku.rikka.app/guide/setup/)).

## Status

Tested on a Samsung Galaxy S25 Ultra (Android 17) with a Raspberry Pi 4 running Crankshaft, by cable and
wirelessly through a wireless Android Auto dongle; also used on OnePlus (ColorOS) and Xiaomi (HyperOS) phones.

## How it works, in short

When the phone is plugged in, or a wireless head unit calls it over Bluetooth and hands it its WiFi, the
head unit asks it to start Android Auto. BetterAuto answers
instead, speaks the protocol, draws its interface on a virtual screen, encodes it as video and
streams it to the head unit, along with the audio. Touches, knob turns, button presses, sensor data
and the microphone travel back the other way. Architecture, build, test bench and debugging tools
are in [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## License and credits

The Android Auto protocol definitions come from
[opencardev/aasdk](https://github.com/opencardev/aasdk), licensed under GPLv3, so BetterAuto is
distributed under the GPLv3 as well: see [LICENSE](LICENSE).

The map is drawn with [MapLibre Native](https://github.com/maplibre/maplibre-native) (BSD-2-Clause)
from the free vector tiles of [OpenFreeMap](https://openfreemap.org) (© OpenMapTiles), with map data
© [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors (ODbL). Road names, numbers and
speed limits come from the transportation tiles of [Overture Maps](https://overturemaps.org) (built
from OpenStreetMap, ODbL). Routes come from [Valhalla](https://github.com/valhalla/valhalla) (MIT), on
the public server run by [FOSSGIS e.V.](https://www.fossgis.de); places are searched with
[Photon](https://photon.komoot.io) by komoot (OpenStreetMap data).

BetterAuto is built with:

| Part | What for | Licence |
|---|---|---|
| [aasdk](https://github.com/opencardev/aasdk) protocol definitions | The Android Auto messages | GPL-3.0 |
| [MapLibre Native](https://github.com/maplibre/maplibre-native) | The map (with the components listed in its notice) | BSD-2-Clause |
| [Protocol Buffers](https://github.com/protocolbuffers/protobuf) | Reading and writing the messages | BSD-3-Clause |
| [Jetpack Compose, AndroidX, Media3](https://developer.android.com/jetpack/androidx) | Screens, media sessions, cover colours | Apache-2.0 |
| [Kotlin, kotlinx.coroutines](https://kotlinlang.org) | The language and its background work | Apache-2.0 |
| [OkHttp, Okio](https://square.github.io/okhttp/) | Internet connections | Apache-2.0 |
| [Shizuku API](https://github.com/RikkaApps/Shizuku-API) | Moving the sound to the car | MIT |

The app shows the same list under *Open source licences*, with the full licence texts.
