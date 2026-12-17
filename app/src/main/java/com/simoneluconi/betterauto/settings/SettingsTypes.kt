package com.simoneluconi.betterauto.settings


/**
 * AUTO: the car's night signal where it can be believed, else the sun at the car's place, else the schedule
 * ([com.simoneluconi.betterauto.car.DayNight]). SCHEDULE: night between two times of day.
 */
enum class ThemeMode { AUTO, DAY, NIGHT, SCHEDULE }

/** LEFT: beside the screen, on the driver's side (the name stays from before right-hand drive was handled). */
enum class BarPosition { AUTO, LEFT, BOTTOM }

/** Which side the driver sits: Auto follows the car (left when it says nothing). */
enum class DriverSide {
    AUTO, LEFT, RIGHT;

    /** True when the bar and the big home widget go on the right. */
    fun onRight(carSays: Boolean?): Boolean = when (this) {
        AUTO -> carSays == true
        LEFT -> false
        RIGHT -> true
    }
}

/** SMART_HOME shows the provider in [com.simoneluconi.betterauto.smarthome.SmartHome.screenProvider]. */
/** [APPS]: the grid of every app (ours and the phone's); [PHONE_APP]: a phone app open inside the launcher. */
enum class Section { HOME, MUSIC, MAP, PHONE, VEHICLE, NOTIFICATIONS, SETTINGS, SMART_HOME, APPS, PHONE_APP }

/**
 * Kinds of home widget; what each one shows and when it is offered is in `ui/widgets/HomeWidgets`.
 * [takesParam]: only meaningful with a parameter (which smart-home group), never a blank default.
 */
enum class WidgetType(val takesParam: Boolean = false) { MUSIC, MAP, NOTIFICATIONS, CLOCK, CALENDAR, FAVORITES, WEATHER, SMART_HOME(takesParam = true) }

/** How contact names are written and sorted: "Mario Rossi" or "Rossi Mario". */
enum class NameOrder { FIRST_LAST, LAST_FIRST }

/** Whether notifications hide what they say: Auto follows who the car says is aboard. */
enum class NotificationPrivacy { AUTO, OFF, ON }

/** The map turns with the car (tilted, looking ahead) or keeps north at the top. */
enum class MapOrientation { HEADING, NORTH }

/** How close the map starts and comes back to (MapLibre zoom levels); the knob still zooms from there. */
enum class MapZoom(val level: Double) { CLOSE(19.0), MEDIUM(17.0), FAR(16.0) }

/** What the navigation says: every instruction, only the arrivals (stops, destination), or nothing. */
enum class GuidanceVoice { FULL, ALERTS, MUTE }

/**
 * How the driver wants the route: the fastest or the shortest, and the kinds of road to keep off where there is
 * another way (never "no route" because of them).
 */
data class RoutePreferences(
    val shortest: Boolean = false,
    val avoidTolls: Boolean = false,
    val avoidHighways: Boolean = false,
    val avoidFerries: Boolean = false,
    val avoidUnpaved: Boolean = false,
    val avoidCashTolls: Boolean = false,
    val avoidBorders: Boolean = false,
) {
    val isDefault: Boolean get() = this == RoutePreferences()

    /** For the log: "shortest, no tolls, no ferries" (empty when nothing is asked). */
    fun describe(): String = listOfNotNull(
        "shortest".takeIf { shortest }, "no tolls".takeIf { avoidTolls }, "no motorways".takeIf { avoidHighways },
        "no ferries".takeIf { avoidFerries }, "no unpaved".takeIf { avoidUnpaved },
        "no cash-only tolls".takeIf { avoidCashTolls }, "no borders".takeIf { avoidBorders },
    ).joinToString(", ")
}

/** How big the car screen is drawn: [scale] times the density the car states (Auto: as it states). */
enum class UiSize(val scale: Double) { SMALLER(0.9), AUTO(1.0), LARGER(1.1), LARGEST(1.2) }

/** When a phone app opens on the car's whole screen: only once chosen in its panel, as last chosen there, or always. */
enum class AppFullscreenMode { WHEN_CHOSEN, PER_APP, ALWAYS }

/**
 * The space the car's touches are read in: the touchscreen the car declares, the video picture (adapters that declare
 * the car's screen but send the picture's), or Auto: the declared one until a touch shows otherwise, remembered per car.
 */
enum class TouchMapping { AUTO, DECLARED, PICTURE }
