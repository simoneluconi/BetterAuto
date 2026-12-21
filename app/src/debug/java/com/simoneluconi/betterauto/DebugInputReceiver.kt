package com.simoneluconi.betterauto

import com.simoneluconi.betterauto.car.CarMotionState
import com.simoneluconi.betterauto.car.CarMotion
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import aap_protobuf.aaw.WifiSecurityModeOuterClass.WifiSecurityMode
import aap_protobuf.service.inputsource.message.PointerActionOuterClass.PointerAction
import aap_protobuf.service.inputsource.message.TouchEventOuterClass.TouchEvent
import aap_protobuf.shared.InstrumentClusterInputOuterClass.InstrumentClusterInput.InstrumentClusterAction
import com.simoneluconi.betterauto.aap.AapSession
import com.simoneluconi.betterauto.aap.ConnectionProblem
import com.simoneluconi.betterauto.aap.PhoneStatusChannel
import com.simoneluconi.betterauto.aap.VideoChannel
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.car.TemperatureUnit
import com.simoneluconi.betterauto.car.UnitSystem
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.car.VehicleField
import com.simoneluconi.betterauto.car.VehicleSource
import com.simoneluconi.betterauto.exlap.ExlapData
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.map.nav.Trip
import com.simoneluconi.betterauto.ui.vehicle.VehicleScreenState
import com.simoneluconi.betterauto.ui.cluster.ClusterTestPattern
import com.simoneluconi.betterauto.notifications.CarNotifications
import com.simoneluconi.betterauto.phone.CallPhase
import com.simoneluconi.betterauto.phone.Calls
import com.simoneluconi.betterauto.projection.Projection
import com.simoneluconi.betterauto.settings.DriverSide
import com.simoneluconi.betterauto.settings.FormatRegion
import com.simoneluconi.betterauto.settings.HomeArrangement
import com.simoneluconi.betterauto.settings.HomeLine
import com.simoneluconi.betterauto.settings.HomePlace
import com.simoneluconi.betterauto.settings.ScreenShape
import com.simoneluconi.betterauto.settings.WidgetChoice
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.MicSource
import com.simoneluconi.betterauto.video.VideoQuality
import com.simoneluconi.betterauto.voice.Dictation
import com.simoneluconi.betterauto.voice.VoiceAssistant
import com.simoneluconi.betterauto.voice.VoiceState
import com.simoneluconi.betterauto.settings.RailLayout
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.settings.ThemeMode
import com.simoneluconi.betterauto.settings.UiSize
import com.simoneluconi.betterauto.smarthome.SmartHome
import com.simoneluconi.betterauto.settings.SettingsCategory
import com.simoneluconi.betterauto.ui.launcher.BarEditor
import com.simoneluconi.betterauto.ui.launcher.CarSettingsNav
import com.simoneluconi.betterauto.ui.widgets.HomeEdit
import android.os.ParcelFileDescriptor
import com.simoneluconi.betterauto.audio.CarAudio
import com.simoneluconi.betterauto.audio.ShizukuAudio
import com.simoneluconi.betterauto.audio.ShizukuShellProcess
import com.simoneluconi.betterauto.transport.wireless.WifiEndpoint
import com.simoneluconi.betterauto.transport.wireless.WifiJoin
import kotlin.concurrent.thread

/**
 * Simulates head unit input and car state, for testing without a car:
 *   adb shell am broadcast -p com.simoneluconi.betterauto -a com.simoneluconi.betterauto.DEBUG_INPUT --ei rotary 1
 *   ... --ei key 23          press a key (23 = center, 4 = back)
 *   ... --ei holdKey 87 --ei holdMs 4000   hold a key (87 next, 88 previous: runs through the track)
 *   ... --ei longKey 23      hold a key on the car screen for 800 ms (--ei holdMs to change it): the knob's long
 *                            press (23 = center: on a home widget it edits the home, on a bar button it arranges the bar)
 *   ... --ei phoneKey 1      the car's phone key (KEYCODE_TEL), also with no car: 1 as on a car without answer and
 *                            hang-up keys (a Toyota), 0 as on one with them (an Audi); try it with --es call ringing
 *   ... --ez rebindNotifications true  the notification listener turned off and on (bound again by Android)
 *   ... --ez vitals true     one "Memory:" line now, as a session logs every minute
 *   ... --es longTouch 400,300  a finger held for 900 ms (video pixels)
 *   ... --es editHome on     the home screen's edit mode ("off" leaves it, "pick 1" opens place 1's widget list,
 *                            "move 1" moves place 1: the knob then turns through where it can go)
 *   ... --es arrangeBar on   the app bar's editor ("off" closes it)
 *   ... --es settings display  the car's settings on a category (home_screen, display, music, notifications,
 *                            voice, vehicle, smart_home, advanced): on narrow screens its page is opened
 *   ... --es arrivalButtons off  the smart-home arrival buttons' main switch (on/off)
 *   ... --ez night true      the car's night-mode sensor (used when the theme is Auto)
 *   ... --es theme night     force the theme: day, night or auto
 *   ... --es touch 960,540   a tap from the car's touchscreen (video pixels); "x1,y1,x2,y2" drags
 *   ... --es tcp 192.0.2.10:5277  start a session with a head unit listening on the network (port 5277 if left out)
 *   ... --es listen 5277     wait 60 s on the phone's loopback for a head unit that connects to us (the Desktop
 *                            Head Unit through adb forward, see scripts\dhu.cmd); "" for port 5277
 *   ... --es shizuku probe   move media audio through Shizuku for 3 s and log what arrives ("allow" asks permission)
 *   ... --es apps start,com.spotify.music  a phone app on the app display, without a car (AppDisplayProbe: keys,
 *                            taps, a frame saved, its power; the log counts the frames)
 *   ... --es shizuku bluetooth  answer a pairing that is not happening through Shizuku: logs whether the shell
 *                            side reaches Bluetooth ("false" is right, an exception is not)
 *   ... --es shizuku own     use BetterAuto's own shell process instead of Shizuku's user service, as on phones
 *                            where that cannot start ("userService" goes back), from the next connection on
 *   ... --es shizukuInstall x.apk  install files/x.apk (copied there with run-as) through Shizuku, as the updater
 *                            does: the same debug build again checks the silent path; the app restarts updated
 *   ... --ez restartVideo true  rebuild the car screen pipeline, as the stall watchdog does
 *   ... --es redraw decor    draw the car screen again at one level: decor, views (every view), texture (the
 *                            phone app's picture), layout: to find where a stale picture lives
 *   ... --es uiSize larger   "Size on the car screen": p70, p80, smaller (90%), auto, larger (110%), largest (120%),
 *                            p135 or p150;
 *   ... --es videoQuality light  "Video quality": light, standard or high (from the next connection)
 *   ... --es clusterScreen on    "Instrument cluster screen": on or off (from the next connection)
 *   ... --es clusterPattern on   a 1:1 test picture on the cluster instead of the map: on (1 px lines, small text),
 *                            ruler (numbered rows, bands, a square: how the car resamples it), off
 *   ... --es pixelAspect 1.4  pretend the car's pixels are that much wider than tall (its pixel_aspect_ratio):
 *                            the car screen is drawn again at once; "off" back to the car's own
 *   ... --es wifiJoin "ssid,password,WPA2_WPA3_PERSONAL"  the wireless WiFi join alone (WifiJoin), result in the log
 *   ... --es wireless AA:BB:CC:DD:EE:FF  a wireless connection to that Bluetooth device, as the phone page starts it
 *   ... --ez allowCalls true  ask Shizuku again to let us manage ongoing calls, what it said in the log
 *   ... --es units imperial  distances and pressures: metric, imperial or auto;
 *                            --es temperature fahrenheit: celsius, fahrenheit or auto;
 *                            --es formats uk: dates and numbers as in italy, us, uk or auto
 *                            --es driverSide right: the bar and the big widget on the right (left, auto)
 *   ... --es screen 9:16     pretend the car screen has this shape (or a size like 1280x480) inside the
 *                            real frame, to try portrait and wide layouts on any head unit; "off" to stop
 *   ... --es section music   open a section: home, music, map, phone, settings, apps...
 *   ... --es phoneApps com.google.android.youtube,com.android.chrome  the phone apps chosen for the car ("" none,
 *                            "default" the likely ones, as before any change)
 *   ... --es home "rows:map|clock,music"  the home's widgets: rows or columns, the lines split by '|', their
 *                            places by ',', a place's swipe-away widgets after '+' (music, notifications, favorites,
 *                            clock, calendar, weather, map; "TYPE:param" for a type with a parameter; even sizes);
 *                            "default" resets it; "saved:<form>" puts back a saved one as it was (sizes too: the
 *                            form of the "Debug: home" log line). For the last car's kind of screen, or --es homeShape portrait
 *                            (landscape); opens the home screen
 *   ... --es homeCar "Make|Model"  pretend the session's car is this one (for "Home screen kept: per car")
 *   ... --ez widgetDemo true pretend calendar events and favorites in the home widgets (false = the phone's own)
 *   ... --ez musicPanel true music section with the library panel (false = full-screen player)
 *   ... --es call ringing    pretend call: ringing, dialing, active, holding, ended or off; it also goes to the
 *                            car's phone status channel (cluster), and the call screen's mute and hold change it
 *   ... --es cluster call    a button pressed on the car's display, as the phone status channel gets it:
 *                            call or enter answers a ringing call (any InstrumentClusterAction name)
 *   ... --es notify "Text"   pretend message (add --es from "Name" and --ez group true for a group chat)
 *   ... --ez demo true       show only pretend notifications (screenshots without personal data)
 *   ... --ez clearDemo true  remove the pretend notifications
 *   ... --es dictation "heard:Text"  a dictated reply's step for the newest notification, nothing spoken
 *                            ("listening:Text", "failed", "off")
 *   ... --ez touchscreen false  pretend the car has no touchscreen (knob only: phone apps get the pointer mode)
 *   ... --es touchDeclared 1920x1080  pretend the car declared this touchscreen: the touches below are sent with it,
 *                            raw (an adapter's way: e.g. visible-part pixels with a frame-sized touchscreen);
 *                            "off" back to the video size. --ez calibrate true starts the touch calibration
 *                            (a session started with such a touchscreen offers it by itself: rebuild the video)
 *   ... --es motion moving   pretend the car moves ("standing" stands, "off" back to what the car says): the
 *                            car settings and the edit modes are only there while it stands
 *   ... --es vehicle demo    pretend car data on the vehicle screen ("off" clears it, "diagnostics" opens the codes);
 *                            --es dtc "P0300,P0171" sets the fault codes ("" clears them);
 *                            --es passenger on: someone in the front passenger seat ("rear": only in the back,
 *                            "off": the driver alone, "none": no occupancy reported), for the notification privacy
 *   ... --es rail "MAP:GROUP_1,VEHICLE:GROUP_1"  arrange the app bar (missing items keep their default;
 *                            "default" resets it)
 *   ... --es problem certificate_rejected  the phone notification for a car that refused the connection
 *                            (any ConnectionProblem name; --ei code -3 and --es carMaker Volkswagen fill the
 *                            details, "off" removes it)
 *   ... --es smarthome demo  a pretend smart-home service with devices, areas and a home place (no server):
 *                            in the app bar, choices made, gate and garage as arrival buttons ("off" removes it,
 *                            "open" opens the smart-home screen)
 *   ... --es arrival inside  pretend position for the arrival buttons, with the real or the demo devices:
 *                            "inside", "outside", "distance 2000[,90]" (metres from the home place, bearing),
 *                            "panel" reopens the panel, "real" goes back to the real position. Also works
 *                            without a car session. Each check is logged ("Smart home: <id> 812 m, outside,
 *                            next check in 20 s", "entered ... at 380 m", "left ...")
 *   ... --es navPrompt "In 300 metres, turn right"  speak it like a navigation app (navigation guidance usage):
 *                            with Shizuku it goes to the car's guidance stream, otherwise the phone speaks it and
 *                            the music in the car is lowered meanwhile
 *   ... --ez copyAudio true  copy the car audio as without Shizuku for this connection (asks the capture consent
 *                            if needed; false goes back to Shizuku), to try the no-Shizuku paths
 *   ... --es skipChannels "phone status,media status"  channels (their log names) not opened from the next session
 *                            on, to find which one a car objects to ("" opens them all again)
 *   ... --ei videoConfig 1   use the car's video configuration 1 (its list order, see "video config N" in the
 *                            log) from the next session on, if the car accepts it; -1 back to the car's choice
 *   ... --es exlapDump doorState  log the Exlap values the car sent last whose object name contains the text
 *                            (raw, as received: to see what a car really sends for an object)
 *   ... --es location 45.46,9.19[,50]  a pretend position (and km/h) until --es location off
 *   ... --es drive 2000,50[,90]  a pretend drive through the home place: starts 2000 m away, 50 km/h, goes past
 *                            and away, so the adaptive interval, arriving, the hysteresis and leaving show in the
 *                            log. Add --ez carGps true to any of these to feed it like the car's GPS (every 2 s)
 *                            instead of the phone's polled location
 *   ... --es mapDrive 41.9028,12.4964,40[,90]  the car's GPS and speed driving from there (km/h, bearing), turning
 *                            right every 30 s, for the map; "roads,43.7696,11.2558[,50]" drives along the real
 *                            roads from the nearest one, at their limits (or the given km/h), turning now and then
 *                            at junctions; "tunnel" takes every GPS away (the phone's too) while the speed goes
 *                            on, so the map estimates; "exit" ends the tunnel; "off" stops it all
 *   ... --es navigate "43.3188,11.3316"  a new trip there (or an address: "Piazza del Campo, Siena"); "off" ends it.
 *   ... --es navStop "43.32,11.33"       a stop on the way (same forms); navChoose: as picked in the car (asks stop or destination).
 *                            --es mapDrive route[,50] then drives the pretend car along the route
 *   ... --es replay latest[,4[,190]]  play a recorded drive again as the car's data (4 times faster, from 190 s into
 *                            it, the car as it was then): every session in a
 *                            debug build records the car's movement to files/trips (TripRecorder); "latest", a
 *                            trip's file name, or a GPX file's path on the phone (/sdcard/Download/route.gpx);
 *                            "off" stops it. --ez trips true lists the recorded drives in the log
 *   ... --es mapLag on|off  during a replay, how many seconds behind the car the map shows it (MapLagProbe), logged
 *                            every 30 s and in all at "off"
 */
class DebugInputReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.hasExtra("night")) CarState.nightMode.value = intent.getBooleanExtra("night", false)
        intent.getStringExtra("exlapDump")?.let { filter ->
            val found = ExlapData.values.value.values.filter { it.url.contains(filter, ignoreCase = true) }
            EventLog.log("Debug: ${found.size} Exlap values for \"$filter\"")
            found.forEach { EventLog.log("Debug:   ${it.url}/${it.name} = ${it.value} ${it.unit.orEmpty()}") }
        }
        intent.getStringExtra("problem")?.let { name ->
            if (name == "off") {
                AapService.cancelProblem(context)
            } else {
                ConnectionProblem.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let {
                    val code = if (intent.hasExtra("code")) intent.getIntExtra("code", 0) else null
                    AapService.showProblem(context, it, code, intent.getStringExtra("carMaker"))
                }
            }
        }
        intent.getStringExtra("theme")?.let { name ->
            ThemeMode.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { LauncherSettings.get(context).setThemeMode(it) }
        }
        // What the stall watchdog does: new encoder, virtual display and launcher (off the main thread, it waits for the encoder)
        if (intent.getBooleanExtra("restartVideo", false)) thread(name = "debug-video-restart") { VideoChannel.active?.restartStreaming() }
        // A redraw of the car screen at one level, to find where a stale picture lives (receivers run on the main thread)
        intent.getStringExtra("redraw")?.let { level ->
            val decor = Projection.active?.window?.decorView ?: return@let EventLog.log("Debug: no car screen to redraw")
            fun each(view: android.view.View, action: (android.view.View) -> Unit) {
                action(view)
                if (view is android.view.ViewGroup) for (i in 0 until view.childCount) each(view.getChildAt(i), action)
            }
            var count = 0
            when (level) {
                "decor" -> { decor.invalidate(); count = 1 }
                "views" -> each(decor) { it.invalidate(); count++ }
                "texture" -> each(decor) { if (it is android.view.TextureView) { it.invalidate(); count++ } }
                "layout" -> each(decor) { it.requestLayout(); count++ }
                "dump" -> each(decor) { v ->
                    count++
                    val texture = (v as? android.view.TextureView)?.let { " opaque=${it.isOpaque} available=${it.isAvailable}" }.orEmpty()
                    EventLog.log(
                        "Debug: view ${v.javaClass.simpleName} alpha=${v.alpha} pressed=${v.isPressed} focused=${v.isFocused} " +
                            "layer=${v.layerType} touchMode=${v.isInTouchMode} fg=${v.foreground != null} bg=${v.background != null}$texture",
                    )
                }
            }
            EventLog.log("Debug: redraw $level, $count views")
        }
        // A head unit listening on the network, e.g. the bench Pi in wireless mode: "host" or "host:port"
        intent.getStringExtra("tcp")?.let { target ->
            val host = target.substringBefore(':')
            val port = target.substringAfter(':', "").toIntOrNull() ?: AapService.DEFAULT_TCP_PORT
            runCatching {
                context.startForegroundService(
                    Intent(context, AapService::class.java).setAction(AapService.ACTION_CONNECT_TCP)
                        .putExtra(AapService.EXTRA_HOST, host).putExtra(AapService.EXTRA_PORT, port)
                )
            }.onFailure { EventLog.log("TCP connect: cannot start the service ($it); open the app first") }
        }
        // A head unit that connects to the phone: the Desktop Head Unit through adb forward (scripts\dhu.cmd)
        intent.getStringExtra("listen")?.let { value ->
            val port = value.toIntOrNull() ?: AapService.DEFAULT_TCP_PORT
            runCatching {
                context.startForegroundService(
                    Intent(context, AapService::class.java).setAction(AapService.ACTION_LISTEN_TCP)
                        .putExtra(AapService.EXTRA_PORT, port)
                )
            }.onFailure { EventLog.log("TCP listen: cannot start the service ($it); open the app first") }
        }
        when (intent.getStringExtra("shizuku")) {
            "allow" -> ShizukuAudio.requestPermission()
            "probe" -> thread(name = "debug-shizuku") { probeShizuku(context) }
            "bluetooth" -> thread(name = "debug-shizuku") {
                EventLog.log("Debug: Shizuku Bluetooth answered ${ShizukuAudio.confirmPairing(context, "00:11:22:33:44:55")}")
            }
            "own" -> ShizukuShellProcess.remember(context).also { EventLog.log("Debug: Shizuku through our own shell process") }
            "userService" -> ShizukuShellProcess.forget(context).also { EventLog.log("Debug: Shizuku through its user service") }
        }
        intent.getStringExtra("shizukuInstall")?.let { name ->
            thread(name = "debug-shizuku-install") {
                val apk = java.io.File(context.filesDir, name)
                EventLog.log("Debug: Shizuku install of ${apk.name} (${apk.length()} bytes)")
                EventLog.log("Debug: Shizuku install said ${ShizukuAudio.installUpdate(context, apk)}")
            }
        }
        intent.getStringExtra("apps")?.let { command -> thread(name = "debug-apps-command") { AppDisplayProbe.command(context, command) } }
        intent.getStringExtra("units")?.let { name ->
            UnitSystem.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { LauncherSettings.get(context).setUnitSystem(it) }
        }
        intent.getStringExtra("wifiJoin")?.let { spec ->
            // "ssid,password[,security]": the wireless join alone, as the bootstrap's details would start it
            val parts = spec.split(',')
            val security = parts.getOrNull(2)?.let { name -> WifiSecurityMode.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
                ?: WifiSecurityMode.WPA2_PERSONAL
            thread(name = "debug-wifi-join") {
                val join = WifiJoin(context)
                try {
                    join.join(WifiEndpoint(parts[0], parts.getOrElse(1) { "" }, "", security, "", 0), 20_000)
                    EventLog.log("Debug: joined \"${parts[0]}\"")
                } catch (e: Exception) {
                    EventLog.log("Debug: WiFi join failed: ${e.message}")
                } finally {
                    join.release()
                }
            }
        }
        intent.getStringExtra("wireless")?.let { address ->
            runCatching {
                context.startForegroundService(
                    Intent(context, AapService::class.java).setAction(AapService.ACTION_CONNECT_WIRELESS)
                        .putExtra(AapService.EXTRA_DEVICE, address)
                )
            }.onFailure { EventLog.log("Wireless connect: cannot start the service ($it); open the app first") }
        }
        if (intent.getBooleanExtra("allowCalls", false)) thread(name = "debug-calls") {
            EventLog.log("Debug: ongoing calls through Shizuku: ${ShizukuAudio.allowOngoingCalls(context)}")
        }
        intent.getStringExtra("uiSize")?.let { name ->
            UiSize.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { LauncherSettings.get(context).setUiSize(it) }
        }
        intent.getStringExtra("videoQuality")?.let { name ->
            VideoQuality.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { LauncherSettings.get(context).setVideoQuality(it) }
        }
        intent.getStringExtra("clusterScreen")?.let { value ->
            LauncherSettings.get(context).setClusterScreen(value.equals("on", ignoreCase = true))
            EventLog.log("Debug: instrument cluster screen ${if (value.equals("on", ignoreCase = true)) "on" else "off"} from the next connection")
        }
        intent.getStringExtra("clusterPattern")?.let { value ->
            ClusterTestPattern.mode.value = when (value.lowercase()) {
                "on", "sharpness" -> ClusterTestPattern.Mode.SHARPNESS
                "ruler" -> ClusterTestPattern.Mode.RULER
                else -> ClusterTestPattern.Mode.OFF
            }
            EventLog.log("Debug: cluster test pattern ${ClusterTestPattern.mode.value.name.lowercase()}")
        }
        intent.getStringExtra("pixelAspect")?.let { value ->
            VideoChannel.forcedPixelAspect = value.toFloatOrNull()?.takeIf { it in 0.5f..2f }
            EventLog.log("Debug: pixel aspect ${VideoChannel.forcedPixelAspect ?: "as the car says"}")
            thread(name = "debug-video-restart") { VideoChannel.active?.restartStreaming() }
        }
        intent.getStringExtra("formats")?.let { name ->
            FormatRegion.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { LauncherSettings.get(context).setFormatRegion(it) }
        }
        intent.getStringExtra("driverSide")?.let { name ->
            DriverSide.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { LauncherSettings.get(context).setDriverSide(it) }
        }
        intent.getStringExtra("temperature")?.let { name ->
            TemperatureUnit.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { LauncherSettings.get(context).setTemperatureUnit(it) }
        }

        when (intent.getStringExtra("editHome")) {
            "on" -> HomeEdit.start(LauncherSettings.get(context))
            "off" -> HomeEdit.stop()
            null -> Unit
            else -> intent.getStringExtra("editHome")?.let { command ->
                // "move 3" or "move3": through adb shell the space needs quoting twice
                val place = command.filter { it.isDigit() }.toIntOrNull() ?: return@let
                HomeEdit.start(LauncherSettings.get(context))
                if (command.startsWith("move")) HomeEdit.move(place - 1) else HomeEdit.pick(place - 1)
            }
        }
        when (intent.getStringExtra("arrangeBar")) {
            "on" -> BarEditor.open(null)
            "off" -> BarEditor.close()
        }
        intent.getStringExtra("settings")?.let { name ->
            SettingsCategory.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let {
                CarSettingsNav.category.value = it
                CarSettingsNav.pageOpen.value = true
                LauncherSettings.get(context).setSection(Section.SETTINGS)
            }
        }
        when (intent.getStringExtra("arrivalButtons")) {
            "on" -> SmartHome.run { init(context); setArrivalEnabled(true) }
            "off" -> SmartHome.run { init(context); setArrivalEnabled(false) }
        }
        intent.getStringExtra("section")?.let { name ->
            Section.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { LauncherSettings.get(context).setSection(it) }
        }
        intent.getStringExtra("phoneApps")?.let { list ->
            val settings = LauncherSettings.get(context)
            if (list == "default") {
                settings.resetPhoneApps()
            } else {
                val wanted = list.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                // The chosen apps become exactly these, in this order
                settings.phoneApps.value.forEach { settings.togglePhoneApp(it) }
                wanted.forEach { settings.togglePhoneApp(it) }
            }
            EventLog.log("Debug: phone apps ${settings.phoneApps.value}")
        }
        intent.getStringExtra("mic")?.let { name ->
            MicSource.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { LauncherSettings.get(context).setVoiceMicrophone(it) }
        }
        when (intent.getStringExtra("voice")) {
            // Previews of the voice panel: nothing is dialed
            "preview_call" -> VoiceAssistant.preview(VoiceState.Calling("Mario Rossi", "Mobile", android.os.SystemClock.elapsedRealtime() + 3000))
            "preview_confirm" -> VoiceAssistant.preview(VoiceState.Choosing(listOf("Mario Rossi"), null, confirm = true))
            "preview_listen" -> VoiceAssistant.preview(VoiceState.Listening("chiama Mario", 0.4f, carMicrophone = true))
            "preview_off" -> VoiceAssistant.preview(VoiceState.Idle)
        }
        intent.getStringExtra("navPrompt")?.let { FakeNavPrompt.speak(context, it) }
        if (intent.hasExtra("videoConfig")) {
            VideoChannel.forcedConfig = intent.getIntExtra("videoConfig", -1).takeIf { it >= 0 }
            EventLog.log("Debug: video configuration from the next session: ${VideoChannel.forcedConfig ?: "the car's choice"}")
        }
        intent.getStringExtra("skipChannels")?.let { list ->
            AapSession.skippedChannels = list.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            EventLog.log("Debug: channels left closed from the next session: ${AapSession.skippedChannels.ifEmpty { setOf("none") }.joinToString()}")
        }
        if (intent.hasExtra("copyAudio")) {
            val copy = intent.getBooleanExtra("copyAudio", false)
            CarAudio.copyInstead(copy)
            if (copy && !CarAudio.hasProjection) {
                context.startActivity(Intent(context, AudioConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        intent.getStringExtra("voice")?.takeIf { !it.startsWith("preview") }?.let { mode ->
            VoiceProbe.run(context, mode, intent.getStringExtra("phrase") ?: "chiama Mario Rossi", intent.getStringExtra("lang") ?: "it-IT")
        }
        intent.getStringExtra("rail")?.let { spec ->
            val settings = LauncherSettings.get(context)
            if (spec == "default") {
                settings.setRailLayout(RailLayout.Default)
            } else {
                val changes = RailLayout.decode(spec).filter { e -> spec.contains(e.item.name) }
                settings.setRailLayout(RailLayout.Default.map { d -> changes.firstOrNull { it.item == d.item } ?: d })
            }
        }
        intent.getStringExtra("homeCar")?.let { car ->
            LauncherSettings.get(context).setHomeCar(car)
            EventLog.log("Debug: the car for the home is now another one")
        }
        intent.getStringExtra("home")?.let { spec ->
            val settings = LauncherSettings.get(context)
            val shape = intent.getStringExtra("homeShape")?.let { name -> ScreenShape.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
                ?: settings.homeShape.value
            if (spec == "default") {
                settings.resetHome(shape)
            } else if (spec.startsWith("saved:")) {
                // A home exactly as it was saved (the log's "Debug: home" line, sizes included): to put one back
                HomeArrangement.decode(spec.removePrefix("saved:"))?.let { settings.setHome(shape, it) }
            } else {
                // Type names in any case; a parameter, if any, as it is
                fun choice(text: String) = text.trim().let { WidgetChoice.decode(it.substringBefore(':').uppercase() + it.drop(it.substringBefore(':').length)) }
                val lines = spec.substringAfter(':').split('|').map { line ->
                    HomeLine(line.split(',').mapNotNull { place -> place.split('+').mapNotNull(::choice).takeIf { it.isNotEmpty() }?.let { HomePlace(it) } })
                }.filter { it.places.isNotEmpty() }
                // Through the saved form: what a saved home may not hold (twice the same widget...) goes the same way
                HomeArrangement.decode(HomeArrangement(!spec.startsWith("col", ignoreCase = true), lines).encode())?.let { settings.setHome(shape, it) }
            }
            EventLog.log("Debug: home (${shape.name.lowercase()}) ${settings.home(shape).value.encode()}")
            settings.setSection(Section.HOME)
        }
        if (intent.hasExtra("widgetDemo")) {
            if (intent.getBooleanExtra("widgetDemo", true)) WidgetDemo.show() else WidgetDemo.clear()
        }
        if (intent.hasExtra("musicPanel")) {
            LauncherSettings.get(context).setMusicPanel(intent.getBooleanExtra("musicPanel", true))
        }
        intent.getStringExtra("call")?.let { name ->
            Calls.simulate(CallPhase.entries.firstOrNull { it.name.equals(name, ignoreCase = true) })
        }
        intent.getStringExtra("cluster")?.let { name ->
            InstrumentClusterAction.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let {
                EventLog.log("Phone status: input $it (debug)")
                PhoneStatusChannel.onClusterAction(it)
            }
        }
        // Standing or moving, for what only works while the car stands (the car settings, editing the screen)
        when (intent.getStringExtra("motion")) {
            "moving" -> CarMotionState.pretend.value = CarMotion.MOVING
            "standing" -> CarMotionState.pretend.value = CarMotion.STANDING
            "off" -> CarMotionState.pretend.value = null
        }
        // A car without a touchscreen (the knob alone, a VW's), or with one, until the next session says again
        if (intent.hasExtra("touchscreen")) {
            CarState.touchscreen.value = intent.getBooleanExtra("touchscreen", true)
            EventLog.log("Debug: the car has ${if (CarState.touchscreen.value) "a" else "no"} touchscreen")
        }
        intent.getStringExtra("touchDeclared")?.let { spec ->
            val size = spec.split('x').mapNotNull { it.trim().toIntOrNull() }.takeIf { it.size == 2 }
            touchDeclared = size?.let { it[0] to it[1] }
            Projection.active?.let { it.touchscreen = touchDeclared ?: (CarState.video.value.width to CarState.video.value.height) }
            EventLog.log("Debug: touches sent with a ${touchDeclared?.let { "${it.first}x${it.second}" } ?: "video-sized"} touchscreen")
        }
        if (intent.getBooleanExtra("calibrate", false)) Projection.active?.calibrate()
        intent.getStringExtra("mapDrive")?.let { spec ->
            val p = spec.split(',').mapNotNull { it.trim().toDoubleOrNull() }
            when {
                spec == "off" -> FakeMapDrive.stop()
                spec.startsWith("route") -> FakeMapDrive.alongRoute(p.getOrNull(0))
                spec == "tunnel" -> FakeMapDrive.tunnel(true)
                spec == "exit" -> FakeMapDrive.tunnel(false)
                spec.startsWith("roads") && p.size >= 2 -> FakeMapDrive.onRoads(context, p[0], p[1], p.getOrNull(2))
                p.size >= 3 -> FakeMapDrive.straight(p[0], p[1], p[2], p.getOrNull(3) ?: 0.0)
            }
        }
        intent.getStringExtra("navigate")?.let { spec ->
            Trip.init(context)
            if (spec == "off") Navigation.end() else debugPlace(context, spec) { Trip.newDestination(it) }
        }
        intent.getStringExtra("navStop")?.let { spec ->
            Trip.init(context)
            debugPlace(context, spec) { place ->
                val fix = MapLocation.fix.value
                Trip.addStop(place, fix?.latitude, fix?.longitude)
            }
        }
        intent.getStringExtra("navChoose")?.let { spec ->
            Trip.init(context)
            debugPlace(context, spec) { Trip.choose(it) }
        }
        intent.getStringExtra("replay")?.let { spec ->
            val parts = spec.split(',').map { it.trim() }
            if (parts[0] == "off") TripReplay.stop()
            else TripReplay.play(context, parts[0], parts.getOrNull(1)?.toDoubleOrNull() ?: 1.0, parts.getOrNull(2)?.toDoubleOrNull() ?: 0.0)
        }
        when (intent.getStringExtra("mapLag")) {
            "on" -> MapLagProbe.start()
            "off" -> MapLagProbe.stop()
        }
        if (intent.hasExtra("trips")) {
            val trips = TripRecorder.trips(context)
            EventLog.log("Debug: ${trips.size} recorded drive(s)${trips.joinToString("") { "\n  ${it.name} (${it.length() / 1024} KB)" }}")
        }
        when (intent.getStringExtra("vehicle")) {
            "demo" -> VehicleData.simulate()
            "off" -> VehicleData.clear()
            "diagnostics" -> VehicleScreenState.showDiagnostics.value = true
        }
        intent.getStringExtra("dtc")?.let { codes ->
            val list = codes.split(',', ' ').map { it.trim().uppercase() }.filter { it.isNotEmpty() }
            VehicleData.publish(VehicleSource.DEMO, VehicleField.FaultCodes of list)
        }
        // Pretend occupancy, as a car source would report it: drives the notification privacy on Auto
        intent.getStringExtra("passenger")?.let { who ->
            val (front, rear) = when (who) {
                "on" -> true to false
                "rear" -> false to true
                "off" -> false to false
                else -> null to null
            }
            VehicleData.publish(VehicleSource.DEMO, VehicleField.PassengerPresent of front, VehicleField.RearOccupied of rear)
        }
        if (intent.getBooleanExtra("clearDemo", false)) CarNotifications.clearSimulated()
        if (intent.hasExtra("demo")) CarNotifications.demoOnly = intent.getBooleanExtra("demo", false)
        intent.getStringExtra("notify")?.let { text ->
            CarNotifications.simulate(intent.getStringExtra("from") ?: "Giulia", text, intent.getBooleanExtra("group", false))
        }
        // A dictated reply's steps for the newest notification, without speaking
        intent.getStringExtra("dictation")?.let { spec ->
            val owner = CarNotifications.all.value.firstOrNull()?.key ?: return@let
            Dictation.preview(
                when {
                    spec.startsWith("heard:") -> Dictation.State.Heard(owner, spec.removePrefix("heard:"))
                    spec.startsWith("listening:") -> Dictation.State.Listening(owner, spec.removePrefix("listening:"), 0.6f)
                    spec == "failed" -> Dictation.State.Failed(owner, R.string.reply_dictation_nothing)
                    else -> Dictation.State.Idle
                }
            )
        }
        intent.getStringExtra("screen")?.let { CarState.simulatedScreen.value = it.takeUnless { s -> s == "off" } }
        smartHome(context, intent)

        // Next/previous held: straight to the scrubbing, which needs no car screen (the music player is enough)
        val holdKey = intent.getIntExtra("holdKey", 0)
        if (holdKey == android.view.KeyEvent.KEYCODE_MEDIA_NEXT || holdKey == android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
            com.simoneluconi.betterauto.media.KeyScrub.press(forward = holdKey == android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                { com.simoneluconi.betterauto.media.KeyScrub.release() },
                intent.getIntExtra("holdMs", 3000).toLong(),
            )
        }

        // The car's phone key, also with no car (the preview on the phone): phoneKey 1 as a Toyota's, 0 as an Audi's
        if (intent.hasExtra("phoneKey")) {
            com.simoneluconi.betterauto.phone.Calls.phoneKey(context, handlesCalls = intent.getIntExtra("phoneKey", 1) != 0)
        }

        // The notification listener turned off and on, as done where Android didn't bind it again
        if (intent.hasExtra("rebindNotifications")) {
            com.simoneluconi.betterauto.notifications.CarNotifications.rebind(context)
        }

        // The session's minute line on memory, now and without a session (no WiFi signal then)
        if (intent.hasExtra("vitals")) {
            val app = context.applicationContext
            kotlin.concurrent.thread(name = "debug-vitals") { com.simoneluconi.betterauto.SessionVitals(app) { null }.log() }
        }

        val projection = Projection.active ?: return
        val rotary = intent.getIntExtra("rotary", 0)
        if (rotary != 0) projection.dispatchRotary(rotary)
        val key = intent.getIntExtra("key", 0)
        if (key != 0) {
            projection.dispatchKey(key, down = true, longPress = false)
            projection.dispatchKey(key, down = false, longPress = false)
        }
        // Held like a knob center: down now, up later (no long-press flag, as most cars send it)
        val longKey = intent.getIntExtra("longKey", 0)
        if (longKey != 0) {
            projection.dispatchKey(longKey, down = true, longPress = false)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                { projection.dispatchKey(longKey, down = false, longPress = false) },
                intent.getIntExtra("holdMs", LONG_KEY_MS).toLong(),
            )
        }
        intent.getStringExtra("longTouch")?.split(",")?.mapNotNull { it.trim().toIntOrNull() }?.takeIf { it.size == 2 }?.let { (x, y) ->
            val video = CarState.video.value
            if (video.width == 0) return@let
            thread(name = "debug-long-touch") {
                fun send(action: PointerAction) = projection.dispatchTouch(
                    TouchEvent.newBuilder().setAction(action).setActionIndex(0)
                        .addPointerData(TouchEvent.Pointer.newBuilder().setX(x).setY(y).setPointerId(0)).build(),
                    touchDeclared?.first ?: video.width, touchDeclared?.second ?: video.height,
                )
                send(PointerAction.ACTION_DOWN)
                Thread.sleep(LONG_TOUCH_MS)
                send(PointerAction.ACTION_UP)
            }
        }
        // Touches as the head unit sends them, in video-frame pixels: "x,y" taps, "x1,y1,x2,y2" drags over ~0.6 s
        intent.getStringExtra("touch")?.split(",")?.mapNotNull { it.trim().toIntOrNull() }?.let { p ->
            val video = CarState.video.value
            if (video.width == 0 || (p.size != 2 && p.size != 4)) return@let
            val (x1, y1) = p[0] to p[1]
            val (x2, y2) = if (p.size == 4) p[2] to p[3] else x1 to y1
            thread(name = "debug-touch") {
                fun send(action: PointerAction, x: Int, y: Int) = projection.dispatchTouch(
                    TouchEvent.newBuilder().setAction(action).setActionIndex(0)
                        .addPointerData(TouchEvent.Pointer.newBuilder().setX(x).setY(y).setPointerId(0)).build(),
                    touchDeclared?.first ?: video.width, touchDeclared?.second ?: video.height,
                )
                send(PointerAction.ACTION_DOWN, x1, y1)
                if (p.size == 4) {
                    for (i in 1..TOUCH_DRAG_STEPS) {
                        Thread.sleep(30)
                        send(PointerAction.ACTION_MOVED, x1 + (x2 - x1) * i / TOUCH_DRAG_STEPS, y1 + (y2 - y1) * i / TOUCH_DRAG_STEPS)
                    }
                }
                Thread.sleep(30)
                send(PointerAction.ACTION_UP, x2, y2)
            }
        }
    }

    /** The smart-home extras: the demo service, and pretend positions for the arrival buttons. */
    private fun smartHome(context: Context, intent: Intent) {
        when (intent.getStringExtra("smarthome")) {
            "demo" -> FakeSmartHome.install(context)
            "off" -> SmartHome.unregister(FakeSmartHome.ID)
            "open" -> LauncherSettings.get(context).setSection(Section.SMART_HOME)
        }
        if (intent.hasExtra("arrival") || intent.hasExtra("location") || intent.hasExtra("drive")) SmartHome.init(context)
        val carGps = intent.getBooleanExtra("carGps", false)
        intent.getStringExtra("arrival")?.let { FakeSmartHome.arrival(it, carGps) }
        intent.getStringExtra("location")?.let { FakeSmartHome.location(it, carGps) }
        intent.getStringExtra("drive")?.let { FakeSmartHome.drive(it, carGps) }
    }

    /** Routes media audio through the Shizuku service for a few seconds: how much arrives, and how loud. */
    private fun probeShizuku(context: Context) {
        EventLog.log("Shizuku probe: ${ShizukuAudio.state(context)}")
        // A route of its own, so a car session's routes keep running
        val connection = ShizukuAudio.connect(context, PROBE_ROUTE) ?: return
        try {
            val pipe = connection.router.start(PROBE_ROUTE, 48000, 2, android.media.AudioFormat.ENCODING_PCM_16BIT, intArrayOf(), intArrayOf())
            EventLog.log("Shizuku probe: ${connection.router.status()}")
            if (pipe == null) return
            val input = ParcelFileDescriptor.AutoCloseInputStream(pipe)
            // Nothing playing means nothing to read: close the pipe after the time is up to unblock the read
            thread(name = "debug-shizuku-timer") {
                Thread.sleep(PROBE_MS)
                runCatching { input.close() }
            }
            val buffer = ByteArray(4096)
            var bytes = 0L
            var peak = 0
            runCatching {
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    bytes += n
                    for (i in 0 until n - 1 step 2) {
                        val sample = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xff)).toShort().toInt()
                        peak = maxOf(peak, kotlin.math.abs(sample))
                    }
                }
            }
            EventLog.log("Shizuku probe: $bytes bytes in ${PROBE_MS / 1000} s (${bytes * 1000 / PROBE_MS / 4} frames/s), peak $peak of 32767")
        } finally {
            connection.close()
            EventLog.log("Shizuku probe: done, ${connection.router.runCatching { status() }.getOrDefault("service gone")}")
        }
    }

    /** "lat,lon" or an address (the phone's geocoder, off the main thread), as a place; [use] on the main thread. */
    private fun debugPlace(context: Context, spec: String, use: (Destination) -> Unit) {
        val p = spec.split(',').mapNotNull { it.trim().toDoubleOrNull() }
        if (p.size == 2) return use(Destination("%.4f, %.4f".format(java.util.Locale.ROOT, p[0], p[1]), null, p[0], p[1]))
        thread(name = "debug-geocode") {
            @Suppress("DEPRECATION")
            val found = runCatching { android.location.Geocoder(context).getFromLocationName(spec, 1)?.firstOrNull() }.getOrNull()
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (found == null) EventLog.log("Debug: address not found") else use(Destination(spec, found.getAddressLine(0), found.latitude, found.longitude))
            }
        }
    }

    private companion object {
        /** The touchscreen the debug touches pretend the car declared (null: the video's size). */
        @Volatile
        var touchDeclared: Pair<Int, Int>? = null

        const val LONG_KEY_MS = 800
        const val LONG_TOUCH_MS = 900L
        const val TOUCH_DRAG_STEPS = 20
        const val PROBE_MS = 3000L
        const val PROBE_ROUTE = 9
    }
}
