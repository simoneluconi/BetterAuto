package com.simoneluconi.betterauto.settings

import androidx.annotation.StringRes
import com.simoneluconi.betterauto.EventLog
import android.content.Context
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.car.TemperatureUnit
import com.simoneluconi.betterauto.car.UnitSystem
import com.simoneluconi.betterauto.media.MediaApps
import com.simoneluconi.betterauto.projection.PhoneAppChoices
import com.simoneluconi.betterauto.projection.PhoneAppDisplay
import com.simoneluconi.betterauto.projection.Projection
import com.simoneluconi.betterauto.projection.TouchMemory
import com.simoneluconi.betterauto.video.VideoQuality
import android.os.Build
import kotlinx.coroutines.flow.StateFlow
import java.time.LocalTime

/** Where a setting is being changed from, for the log, and where it is shown. */
enum class SettingsSurface { CAR, PHONE }

val Everywhere: Set<SettingsSurface> = setOf(SettingsSurface.CAR, SettingsSurface.PHONE)

/** Only a line in the car saying it is set up on the phone. */
val CarOnly: Set<SettingsSurface> = setOf(SettingsSurface.CAR)

/**
 * The settings' topics, in the order the phone's settings home and the car's settings list show them.
 * [summaryKeys]: the settings whose values the phone sums up on the category's row.
 */
enum class SettingsCategory(@param:StringRes val title: Int, val summaryKeys: List<String>) {
    HOME_SCREEN(R.string.settings_cat_home, listOf("home_widgets")),
    DISPLAY(R.string.settings_cat_display, listOf("theme", "app_bar")),
    MUSIC(R.string.settings_cat_music, listOf("auto_play")),
    NOTIFICATIONS(R.string.settings_cat_notifications, listOf("quiet_mode", "notification_privacy")),
    VOICE(R.string.settings_cat_voice, listOf("voice_enabled", "voice_microphone")),
    MAP(R.string.settings_cat_map, listOf("map_orientation")),
    VEHICLE(R.string.settings_cat_vehicle, listOf("units", "temperature_unit")),
    SMART_HOME(R.string.settings_cat_smart_home, emptyList()),
    APPS(R.string.settings_cat_apps, listOf("phone_apps", "phone_apps_moving")),
    ADVANCED(R.string.settings_cat_advanced, listOf("debug_overlay")),
}

/**
 * A user-facing setting. Declared once in [SettingsCatalog]: the car's settings screen and the
 * phone app both list the catalog, so a new entry shows up in both places, under its [category].
 */
sealed class SettingItem(
    /** Stable name, used in the log. */
    val key: String,
    val category: SettingsCategory,
    @param:StringRes val title: Int,
    /** What it does in a short plain line (and what Auto means, where there is one): shown under the title everywhere. */
    @param:StringRes val description: Int,
    /** Rarely changed: under the category's "More options". */
    val more: Boolean,
    val surfaces: Set<SettingsSurface>,
    /** Options of this home widget: listed under the home screen's widget options, saying so when it isn't placed. */
    val widget: WidgetType?,
)

/** [time]: an option that is a time of day, shown as the clocks show it (24 or 12 hours) instead of a [label]. */
data class SettingOption<T>(val value: T, @param:StringRes val label: Int = 0, val time: LocalTime? = null)

/** The hours "Schedule" offers for the night to begin and to end. */
private val NightFromHours = 17..23
private val NightUntilHours = 5..9

/** The labels of a plain on/off: such settings show as a switch. */
private val SwitchLabels = setOf(R.string.option_off, R.string.option_on, R.string.option_hide, R.string.option_show)

/** Pick one of a few values, shown as a row of chips; two values off/on (or hide/show) are one switch. */
class ChoiceSetting<T>(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    val options: List<SettingOption<T>>,
    private val current: (LauncherSettings) -> StateFlow<T>,
    private val store: (LauncherSettings, T) -> Unit,
    more: Boolean = false,
    /** Why a value can't be picked now (a string), or null: e.g. hiding the last way to the notifications. */
    private val refuse: (LauncherSettings, T) -> Int? = { _, _ -> null },
    /** An option of this home widget: listed under the home screen's widget options. */
    widget: WidgetType? = null,
) : SettingItem(key, category, title, description, more, Everywhere, widget) {
    /**
     * Off and on (or hide and show): a switch, `true` meaning on. Two named choices that happen to be stored
     * as a boolean ("Where I left off" / "Home") stay chips: a switch would not say which one "on" is.
     */
    val isSwitch: Boolean get() = options.size == 2 && options.all { it.value is Boolean } &&
        options.all { it.label in SwitchLabels }

    fun state(settings: LauncherSettings): StateFlow<T> = current(settings)

    @StringRes
    fun label(value: T): Int? = options.firstOrNull { it.value == value }?.label

    /** Picks [value]; returns why it can't be (a string to show by the setting), or null when done. */
    @StringRes
    fun select(settings: LauncherSettings, value: T, from: SettingsSurface): Int? {
        if (current(settings).value == value) return null
        refuse(settings, value)?.let {
            EventLog.log("Setting $key: $value refused (from ${from.name.lowercase()})")
            return it
        }
        EventLog.log("Setting $key: ${current(settings).value} -> $value (from ${from.name.lowercase()})")
        store(settings, value)
        return null
    }
}

/**
 * The notifications screen always keeps a way in: the top bar's bell, or the app bar's Notifications
 * button (in the bar or a group). Hiding the last of the two is refused with the reason.
 */
object NotificationsWayIn {
    private fun buttonHidden(settings: LauncherSettings) =
        settings.railLayout.value.any { it.item == RailItem.NOTIFICATIONS && it.slot == RailSlot.HIDDEN }

    @StringRes
    fun refuseHidingBell(settings: LauncherSettings): Int? = R.string.notif_way_in_bell.takeIf { buttonHidden(settings) }

    @StringRes
    fun refuseHidingButton(settings: LauncherSettings): Int? = R.string.notif_way_in_button.takeIf { !settings.showBell.value }
}

/**
 * Things to tick (apps, calendars, chats, the bar's buttons, the home's widgets): a row with [summary]
 * that opens a list with one row per item. Each surface draws its own list.
 */
sealed class ListSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    /** The row's value, e.g. "Shown: %1$d of %2$d": what is ticked, out of how many. */
    @param:StringRes val summary: Int,
    more: Boolean,
    widget: WidgetType?,
) : SettingItem(key, category, title, description, more, Everywhere, widget)

/** Pick apps from a list (pinned to the bar, allowed to notify...). */
class AppsSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes summary: Int,
    /** Shown when there are no apps to pick yet. */
    @param:StringRes val empty: Int,
    private val candidates: (Context, LauncherSettings) -> List<String>,
    /** The stored list; [listedMeansSelected] says whether being in it means on or off. */
    private val stored: (LauncherSettings) -> StateFlow<List<String>>,
    private val listedMeansSelected: Boolean,
    private val toggleStored: (LauncherSettings, String) -> Unit,
    /** A line under the list, when picking needs explaining. */
    @param:StringRes val note: Int? = null,
    /** Why the apps picked can't work on this phone now (a string), or null: shown highlighted with the setting. */
    val unavailable: ((Context) -> Int?)? = null,
) : ListSetting(key, category, title, description, summary, more = false, widget = null) {
    fun apps(context: Context, settings: LauncherSettings): List<String> = candidates(context, settings)

    fun state(settings: LauncherSettings): StateFlow<List<String>> = stored(settings)

    fun isSelected(storedList: List<String>, packageName: String) = (packageName in storedList) == listedMeansSelected

    fun toggle(settings: LauncherSettings, packageName: String, from: SettingsSurface) {
        val selected = !isSelected(stored(settings).value, packageName)
        EventLog.log("Setting $key: $packageName ${if (selected) "on" else "off"} (from ${from.name.lowercase()})")
        toggleStored(settings, packageName)
    }
}

/** Chats muted from the notifications widget, to bring them back. */
class MutedChatsSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes summary: Int,
) : ListSetting(key, category, title, description, summary, more = false, widget = null) {
    fun unmute(settings: LauncherSettings, conversationKey: String, from: SettingsSurface) {
        EventLog.log("Setting $key: unmute a chat of ${conversationKey.substringBefore('|')} (from ${from.name.lowercase()})")
        settings.toggleMutedChat(conversationKey)
    }

    companion object {
        /** "package|chat" to the chat name. */
        fun chatName(conversationKey: String) = conversationKey.substringAfter('|')

        fun packageOf(conversationKey: String) = conversationKey.substringBefore('|')
    }
}

/** Order and place (bar, group, hidden) of the app bar's items; in the car, the bar's own editor. */
class RailLayoutSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes summary: Int,
) : ListSetting(key, category, title, description, summary, more = false, widget = null) {
    fun move(settings: LauncherSettings, item: RailItem, delta: Int, from: SettingsSurface) {
        EventLog.log("Setting $key: move ${item.name} ${if (delta < 0) "up" else "down"} (from ${from.name.lowercase()})")
        settings.moveRailItem(item, delta)
    }

    /** Puts [item] in [slot]; returns why it can't be (a string to show), or null when done. */
    @StringRes
    fun place(settings: LauncherSettings, item: RailItem, slot: RailSlot, from: SettingsSurface): Int? {
        if (settings.railLayout.value.firstOrNull { it.item == item }?.slot == slot) return null
        if (item == RailItem.NOTIFICATIONS && slot == RailSlot.HIDDEN) {
            NotificationsWayIn.refuseHidingButton(settings)?.let {
                EventLog.log("Setting $key: hiding ${item.name} refused (from ${from.name.lowercase()})")
                return it
            }
        }
        EventLog.log("Setting $key: ${item.name} -> ${slot.name} (from ${from.name.lowercase()})")
        settings.placeRailItem(item, slot)
        return null
    }

    /** The default bar; with the bell hidden its Notifications button stays, the last way in. */
    fun reset(settings: LauncherSettings, from: SettingsSurface) {
        val default = if (settings.showBell.value) RailLayout.Default
        else RailLayout.Default.map { if (it.item == RailItem.NOTIFICATIONS) it.copy(slot = RailSlot.BAR) else it }
        if (settings.railLayout.value == default) return
        EventLog.log("Setting $key: default (from ${from.name.lowercase()})")
        settings.setRailLayout(default)
    }

    /** Buttons that show (in the bar or a group), out of all. */
    fun shown(layout: List<RailEntry>): Int = layout.count { it.slot != RailSlot.HIDDEN }
}

/**
 * The home's widgets: how many, where each goes and how big ([HomeArrangement], one per kind of car screen),
 * offering what `ui/widgets/HomeWidgets` says this phone can show; in the car, the home screen's own edit mode.
 */
class WidgetSlotsSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes summary: Int,
) : ListSetting(key, category, title, description, summary, more = false, widget = null) {
    /** Any change to the home for [shape], logged as [what] (no widget parameters: they may name a room). */
    fun change(settings: LauncherSettings, shape: ScreenShape, what: String, from: SettingsSurface, change: (HomeArrangement) -> HomeArrangement) {
        val before = settings.home(shape).value
        val after = change(before)
        if (after == before) return
        EventLog.log("Setting $key (${shape.name.lowercase()}): $what -> ${describe(after)} (from ${from.name.lowercase()})")
        settings.setHome(shape, after)
    }

    fun pick(settings: LauncherSettings, shape: ScreenShape, index: Int, choice: WidgetChoice, from: SettingsSurface) =
        change(settings, shape, "place ${index + 1} shows ${choice.type.name}", from) { it.pick(index, choice) }

    /** "rows MUSIC | CLOCK+MAP, NOTIFICATIONS": the lines, their places, a place's swipe-away widgets after '+'. */
    private fun describe(home: HomeArrangement): String = (if (home.rows) "rows " else "columns ") +
        home.lines.joinToString(" | ") { line -> line.places.joinToString(", ") { place -> place.pages.joinToString("+") { it.type.name } } }
}

/** Which of the phone's calendars the calendar widget shows (all by default). */
class CalendarsSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes summary: Int,
) : ListSetting(key, category, title, description, summary, more = false, widget = WidgetType.CALENDAR) {
    fun isShown(hidden: List<String>, calendarId: Long) = calendarId.toString() !in hidden

    fun toggle(settings: LauncherSettings, calendarId: Long, from: SettingsSurface) {
        val shown = !isShown(settings.hiddenCalendars.value, calendarId)
        EventLog.log("Setting $key: calendar $calendarId ${if (shown) "shown" else "hidden"} (from ${from.name.lowercase()})")
        settings.toggleCalendar(calendarId.toString())
    }
}

/** Set up on the phone only: in the car, a short line saying so where the driver would look for it. */
class PhoneNote(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    widget: WidgetType? = null,
) : SettingItem(key, category, title, description, more = false, CarOnly, widget)

/**
 * A button that does something once (calibrate the car's touch, forget the calibrations) where it can be done
 * ([surfaces]); hidden while [available] says it doesn't apply (a car without a touchscreen has nothing to calibrate).
 */
class ActionSetting(
    key: String,
    category: SettingsCategory,
    @StringRes title: Int,
    @StringRes description: Int,
    /** The button's word, e.g. "Calibrate". */
    @param:StringRes val button: Int,
    /** What the button says once done, until the page is left. */
    @param:StringRes val done: Int,
    surfaces: Set<SettingsSurface>,
    val available: () -> Boolean = { true },
    private val action: (Context) -> Unit,
) : SettingItem(key, category, title, description, more = false, surfaces, widget = null) {
    fun run(context: Context, from: SettingsSurface) {
        EventLog.log("Setting $key: done (from ${from.name.lowercase()})")
        action(context)
    }
}

object SettingsCatalog {
    private val onOff = listOf(SettingOption(false, R.string.option_off), SettingOption(true, R.string.option_on))

    private val shownHidden = listOf(SettingOption(false, R.string.option_hide), SettingOption(true, R.string.option_show))

    private val home = SettingsCategory.HOME_SCREEN
    private val display = SettingsCategory.DISPLAY
    private val music = SettingsCategory.MUSIC
    private val notifications = SettingsCategory.NOTIFICATIONS
    private val voice = SettingsCategory.VOICE
    private val vehicle = SettingsCategory.VEHICLE

    val all: List<SettingItem> = listOf(
        // Home screen
        ChoiceSetting(
            "start_section", home, R.string.settings_start_section, R.string.settings_start_section_desc,
            listOf(SettingOption(false, R.string.option_start_last), SettingOption(true, R.string.option_start_home)),
            { it.startOnHome }, LauncherSettings::setStartOnHome,
        ),
        WidgetSlotsSetting("home_widgets", home, R.string.settings_home_widgets, R.string.settings_home_widgets_desc, R.string.settings_home_widgets_summary),
        ChoiceSetting(
            "home_per_car", home, R.string.settings_home_per_car, R.string.settings_home_per_car_desc,
            listOf(SettingOption(false, R.string.option_home_per_screen), SettingOption(true, R.string.option_home_per_car)),
            { it.homePerCar }, LauncherSettings::setHomePerCar, more = true,
        ),
        CalendarsSetting(
            "widget_calendars", home, R.string.settings_widget_calendars, R.string.settings_widget_calendars_desc,
            R.string.settings_shown_summary,
        ),
        ChoiceSetting(
            "clock_sky", home, R.string.settings_clock_sky, R.string.settings_clock_sky_desc, onOff,
            { it.clockSky }, LauncherSettings::setClockSky, widget = WidgetType.CLOCK,
        ),
        PhoneNote("weather_note", home, R.string.weather_title, R.string.settings_weather_car_desc, widget = WidgetType.WEATHER),

        // Display
        ChoiceSetting(
            "theme", display, R.string.settings_theme, R.string.settings_theme_desc,
            listOf(
                SettingOption(ThemeMode.AUTO, R.string.option_auto),
                SettingOption(ThemeMode.DAY, R.string.option_day),
                SettingOption(ThemeMode.NIGHT, R.string.option_night),
                SettingOption(ThemeMode.SCHEDULE, R.string.option_schedule),
            ),
            { it.themeMode }, LauncherSettings::setThemeMode,
        ),
        // The hours of "Schedule", which are also Auto's last resort (no word from the car, no position ever known)
        ChoiceSetting(
            "night_from", display, R.string.settings_night_from, R.string.settings_night_from_desc,
            NightFromHours.map { SettingOption(it * 60, time = LocalTime.of(it, 0)) },
            { it.nightFrom }, LauncherSettings::setNightFrom,
        ),
        ChoiceSetting(
            "night_until", display, R.string.settings_night_until, R.string.settings_night_until_desc,
            NightUntilHours.map { SettingOption(it * 60, time = LocalTime.of(it, 0)) },
            { it.nightUntil }, LauncherSettings::setNightUntil,
        ),
        ChoiceSetting(
            "app_bar", display, R.string.settings_app_bar, R.string.settings_app_bar_desc,
            listOf(
                SettingOption(BarPosition.AUTO, R.string.option_auto),
                SettingOption(BarPosition.LEFT, R.string.option_bar_side),
                SettingOption(BarPosition.BOTTOM, R.string.option_bottom),
            ),
            { it.barPosition }, LauncherSettings::setBarPosition,
        ),
        ChoiceSetting(
            "driver_side", display, R.string.settings_driver_side, R.string.settings_driver_side_desc,
            listOf(
                SettingOption(DriverSide.AUTO, R.string.option_auto),
                SettingOption(DriverSide.LEFT, R.string.option_left),
                SettingOption(DriverSide.RIGHT, R.string.option_right),
            ),
            { it.driverSide }, LauncherSettings::setDriverSide, more = true,
        ),
        ChoiceSetting(
            "ui_size", display, R.string.settings_ui_size, R.string.settings_ui_size_desc,
            listOf(
                SettingOption(UiSize.P70, R.string.option_size_70),
                SettingOption(UiSize.P80, R.string.option_size_80),
                SettingOption(UiSize.SMALLER, R.string.option_size_90),
                SettingOption(UiSize.AUTO, R.string.option_auto),
                SettingOption(UiSize.LARGER, R.string.option_size_110),
                SettingOption(UiSize.LARGEST, R.string.option_size_120),
                SettingOption(UiSize.P135, R.string.option_size_135),
                SettingOption(UiSize.P150, R.string.option_size_150),
            ),
            { it.uiSize }, LauncherSettings::setUiSize,
        ),
        ChoiceSetting(
            "video_quality", display, R.string.settings_video_quality, R.string.settings_video_quality_desc,
            listOf(
                SettingOption(VideoQuality.LIGHT, R.string.option_video_light),
                SettingOption(VideoQuality.STANDARD, R.string.option_video_standard),
                SettingOption(VideoQuality.HIGH, R.string.option_video_high),
            ),
            { it.videoQuality }, LauncherSettings::setVideoQuality, more = true,
        ),
        ChoiceSetting(
            "cluster_screen", display, R.string.settings_cluster_screen, R.string.settings_cluster_screen_desc, onOff,
            { it.clusterScreen }, LauncherSettings::setClusterScreen, more = true,
        ),
        RailLayoutSetting("rail_layout", display, R.string.settings_rail_layout, R.string.settings_rail_layout_desc, R.string.settings_shown_summary),
        ChoiceSetting(
            "clock", display, R.string.settings_clock, R.string.settings_clock_desc,
            listOf(
                SettingOption(ClockStyle.AUTO, R.string.option_clock_auto),
                SettingOption(ClockStyle.H24, R.string.option_clock_24),
                SettingOption(ClockStyle.H12, R.string.option_clock_12),
                SettingOption(ClockStyle.HIDDEN, R.string.option_hide),
            ),
            { it.clockStyle }, LauncherSettings::setClockStyle,
        ),
        ChoiceSetting(
            "date", display, R.string.settings_date, R.string.settings_date_desc,
            listOf(
                SettingOption(DateStyle.SHORT, R.string.option_date_short),
                SettingOption(DateStyle.LONG, R.string.option_date_long),
                SettingOption(DateStyle.NUMERIC, R.string.option_date_numeric),
                SettingOption(DateStyle.HIDDEN, R.string.option_hide),
            ),
            { it.dateStyle }, LauncherSettings::setDateStyle,
        ),
        ChoiceSetting(
            "bell", display, R.string.settings_bell, R.string.settings_bell_desc, shownHidden, { it.showBell }, LauncherSettings::setShowBell, more = true,
            refuse = { settings, show -> if (show) null else NotificationsWayIn.refuseHidingBell(settings) },
        ),
        ChoiceSetting(
            "phone_status", display, R.string.settings_phone_status, R.string.settings_phone_status_desc, shownHidden,
            { it.showPhoneStatus }, LauncherSettings::setShowPhoneStatus, more = true,
        ),

        // Music
        ChoiceSetting("auto_play", music, R.string.settings_auto_play, R.string.settings_auto_play_desc, onOff, { it.autoPlay }, LauncherSettings::setAutoPlay),
        AppsSetting(
            "bar_apps", music, R.string.settings_bar_apps, R.string.settings_bar_apps_desc, R.string.settings_pinned_summary,
            R.string.settings_no_apps,
            { context, _ -> MediaApps.installed(context) },
            { it.pinnedApps }, listedMeansSelected = true, LauncherSettings::togglePinned,
            note = R.string.settings_bar_apps_note,
        ),


        // Notifications and calls
        ChoiceSetting("quiet_mode", notifications, R.string.settings_quiet_mode, R.string.settings_quiet_mode_desc, onOff, { it.quietMode }, LauncherSettings::setQuietMode),
        ChoiceSetting(
            "notification_privacy", notifications, R.string.settings_notification_privacy, R.string.settings_notification_privacy_desc,
            listOf(
                SettingOption(NotificationPrivacy.AUTO, R.string.option_auto),
                SettingOption(NotificationPrivacy.OFF, R.string.option_off),
                SettingOption(NotificationPrivacy.ON, R.string.option_on),
            ),
            { it.notificationPrivacy }, LauncherSettings::setNotificationPrivacy,
        ),
        AppsSetting(
            "notification_apps", notifications, R.string.settings_notification_apps, R.string.settings_notification_apps_desc,
            R.string.settings_allowed_summary, R.string.settings_no_notification_apps,
            { _, settings -> settings.notificationApps.value },
            { it.notificationHiddenApps }, listedMeansSelected = false, LauncherSettings::toggleNotificationApp,
        ),
        MutedChatsSetting("muted_chats", notifications, R.string.settings_muted_chats, R.string.settings_muted_chats_desc, R.string.settings_muted_summary),
        // Quick replies: written and ordered on the phone (typing), offered in every opened chat notification
        PhoneNote("quick_replies_note", notifications, R.string.settings_quick_replies, R.string.settings_quick_replies_car_desc),
        ChoiceSetting(
            "reply_dictation", notifications, R.string.settings_reply_dictation, R.string.settings_reply_dictation_desc, onOff,
            { it.replyDictation }, LauncherSettings::setReplyDictation,
        ),
        ChoiceSetting(
            "contact_names", notifications, R.string.settings_contact_names, R.string.settings_contact_names_desc,
            listOf(
                SettingOption(NameOrder.FIRST_LAST, R.string.option_first_last),
                SettingOption(NameOrder.LAST_FIRST, R.string.option_last_first),
            ),
            { it.nameOrder }, LauncherSettings::setNameOrder,
        ),
        ChoiceSetting(
            "notification_groups", notifications, R.string.settings_notification_groups, R.string.settings_notification_groups_desc, shownHidden,
            { it.notificationGroups }, LauncherSettings::setNotificationGroups, more = true,
        ),

        // Voice
        ChoiceSetting("voice_enabled", voice, R.string.settings_voice, R.string.settings_voice_desc, onOff, { it.voiceEnabled }, LauncherSettings::setVoiceEnabled),
        ChoiceSetting(
            "voice_microphone", voice, R.string.settings_voice_microphone, R.string.settings_voice_microphone_desc,
            // CAR is stored as before: it already meant the car's microphone when there is one, else the phone's
            listOf(SettingOption(MicSource.CAR, R.string.option_auto), SettingOption(MicSource.PHONE, R.string.option_mic_phone)),
            { it.voiceMicrophone }, LauncherSettings::setVoiceMicrophone,
        ),
        ChoiceSetting("voice_replies", voice, R.string.settings_voice_replies, R.string.settings_voice_replies_desc, onOff, { it.voiceReplies }, LauncherSettings::setVoiceReplies),
        ChoiceSetting("mic_button", voice, R.string.settings_mic_button, R.string.settings_mic_button_desc, shownHidden, { it.showMicButton }, LauncherSettings::setShowMicButton),

        // Map
        ChoiceSetting(
            "map_orientation", SettingsCategory.MAP, R.string.settings_map_orientation, R.string.settings_map_orientation_desc,
            listOf(
                SettingOption(MapOrientation.HEADING, R.string.option_map_heading),
                SettingOption(MapOrientation.NORTH, R.string.option_map_north),
            ),
            { it.mapOrientation }, LauncherSettings::setMapOrientation,
        ),
        ChoiceSetting(
            "map_zoom", SettingsCategory.MAP, R.string.settings_map_zoom, R.string.settings_map_zoom_desc,
            listOf(
                SettingOption(MapZoom.CLOSE, R.string.option_map_close),
                SettingOption(MapZoom.MEDIUM, R.string.option_map_medium),
                SettingOption(MapZoom.FAR, R.string.option_map_far),
            ),
            { it.mapZoom }, LauncherSettings::setMapZoom,
        ),
        ChoiceSetting(
            "map_auto_zoom", SettingsCategory.MAP, R.string.settings_map_auto_zoom, R.string.settings_map_auto_zoom_desc, onOff,
            { it.mapAutoZoom }, LauncherSettings::setMapAutoZoom,
        ),
        ChoiceSetting(
            "speed_limit", SettingsCategory.MAP, R.string.settings_speed_limit, R.string.settings_speed_limit_desc, shownHidden,
            { it.showSpeedLimit }, LauncherSettings::setShowSpeedLimit,
        ),
        ChoiceSetting(
            "guidance_voice", SettingsCategory.MAP, R.string.settings_guidance_voice, R.string.settings_guidance_voice_desc,
            listOf(
                SettingOption(GuidanceVoice.FULL, R.string.option_guidance_full),
                SettingOption(GuidanceVoice.ALERTS, R.string.option_guidance_alerts),
                SettingOption(GuidanceVoice.MUTE, R.string.option_guidance_mute),
            ),
            { it.guidanceVoice }, LauncherSettings::setGuidanceVoice,
        ),
        // The route: a change during a trip routes it again
        ChoiceSetting(
            "route_kind", SettingsCategory.MAP, R.string.settings_route_kind, R.string.settings_route_kind_desc,
            listOf(SettingOption(false, R.string.option_route_fastest), SettingOption(true, R.string.option_route_shortest)),
            { it.routeShortest }, LauncherSettings::setRouteShortest,
        ),
        ChoiceSetting("avoid_tolls", SettingsCategory.MAP, R.string.settings_avoid_tolls, R.string.settings_avoid_tolls_desc, onOff, { it.avoidTolls }, LauncherSettings::setAvoidTolls),
        ChoiceSetting("avoid_highways", SettingsCategory.MAP, R.string.settings_avoid_highways, R.string.settings_avoid_highways_desc, onOff, { it.avoidHighways }, LauncherSettings::setAvoidHighways),
        ChoiceSetting("avoid_ferries", SettingsCategory.MAP, R.string.settings_avoid_ferries, R.string.settings_avoid_ferries_desc, onOff, { it.avoidFerries }, LauncherSettings::setAvoidFerries),
        ChoiceSetting(
            "avoid_unpaved", SettingsCategory.MAP, R.string.settings_avoid_unpaved, R.string.settings_avoid_unpaved_desc, onOff,
            { it.avoidUnpaved }, LauncherSettings::setAvoidUnpaved, more = true,
        ),
        ChoiceSetting(
            "avoid_cash_tolls", SettingsCategory.MAP, R.string.settings_avoid_cash_tolls, R.string.settings_avoid_cash_tolls_desc, onOff,
            { it.avoidCashTolls }, LauncherSettings::setAvoidCashTolls, more = true,
        ),
        ChoiceSetting(
            "avoid_borders", SettingsCategory.MAP, R.string.settings_avoid_borders, R.string.settings_avoid_borders_desc, onOff,
            { it.avoidBorders }, LauncherSettings::setAvoidBorders, more = true,
        ),

        // Vehicle and units
        ChoiceSetting(
            "units", vehicle, R.string.settings_units, R.string.settings_units_desc,
            listOf(
                SettingOption(UnitSystem.AUTO, R.string.option_auto),
                SettingOption(UnitSystem.METRIC, R.string.option_metric),
                SettingOption(UnitSystem.IMPERIAL, R.string.option_imperial),
            ),
            { it.unitSystem }, LauncherSettings::setUnitSystem,
        ),
        ChoiceSetting(
            "temperature_unit", vehicle, R.string.settings_temperature_unit, R.string.settings_temperature_unit_desc,
            listOf(
                SettingOption(TemperatureUnit.AUTO, R.string.option_auto),
                SettingOption(TemperatureUnit.CELSIUS, R.string.option_celsius),
                SettingOption(TemperatureUnit.FAHRENHEIT, R.string.option_fahrenheit),
            ),
            { it.temperatureUnit }, LauncherSettings::setTemperatureUnit,
        ),
        ChoiceSetting("engine_light", vehicle, R.string.settings_engine_light, R.string.settings_engine_light_desc, shownHidden, { it.showEngineLight }, LauncherSettings::setShowEngineLight),

        // Smart home: linked and chosen on the phone
        PhoneNote("smart_home_note", SettingsCategory.SMART_HOME, R.string.smarthome_title, R.string.settings_smart_home_car_desc),

        // Phone apps, shown inside the launcher
        AppsSetting(
            "phone_apps", SettingsCategory.APPS, R.string.settings_phone_apps, R.string.settings_phone_apps_desc,
            R.string.settings_shown_summary, R.string.settings_no_apps,
            { context, _ -> PhoneAppChoices.installed(context) },
            { it.phoneApps }, listedMeansSelected = true, LauncherSettings::togglePhoneApp,
            note = R.string.settings_phone_apps_note,
            // Without these nothing shows in the car, and nothing else would say why
            unavailable = { context ->
                when {
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> R.string.settings_phone_apps_needs_android
                    !PhoneAppDisplay.supported(context) -> R.string.settings_phone_apps_needs_shizuku
                    else -> null
                }
            },
        ),
        ChoiceSetting(
            "phone_apps_moving", SettingsCategory.APPS, R.string.settings_phone_apps_moving, R.string.settings_phone_apps_moving_desc,
            listOf(SettingOption(false, R.string.option_parked_only), SettingOption(true, R.string.option_always)),
            { it.phoneAppsWhileMoving }, LauncherSettings::setPhoneAppsWhileMoving,
        ),
        ChoiceSetting(
            "phone_app_size", SettingsCategory.APPS, R.string.settings_phone_app_size, R.string.settings_phone_app_size_desc,
            listOf(
                SettingOption(UiSize.SMALLER, R.string.option_size_smaller),
                SettingOption(UiSize.AUTO, R.string.option_auto),
                SettingOption(UiSize.LARGER, R.string.option_size_larger),
                SettingOption(UiSize.LARGEST, R.string.option_size_largest),
            ),
            { it.phoneAppSize }, LauncherSettings::setPhoneAppSize,
        ),
        ChoiceSetting(
            "phone_app_fullscreen", SettingsCategory.APPS, R.string.settings_phone_app_fullscreen, R.string.settings_phone_app_fullscreen_desc,
            listOf(
                SettingOption(AppFullscreenMode.WHEN_CHOSEN, R.string.option_fullscreen_when_chosen),
                SettingOption(AppFullscreenMode.PER_APP, R.string.option_fullscreen_per_app),
                SettingOption(AppFullscreenMode.ALWAYS, R.string.option_always),
            ),
            { it.phoneAppFullscreen }, LauncherSettings::setPhoneAppFullscreen,
        ),

        // Advanced
        ChoiceSetting(
            "unknown_audio", SettingsCategory.ADVANCED, R.string.settings_unknown_audio, R.string.settings_unknown_audio_desc, onOff,
            { it.unknownAudio }, LauncherSettings::setUnknownAudio,
        ),
        // The car's touch: calibrated on its screen, forgotten from the phone (when taps went wrong even there)
        ActionSetting(
            "touch_calibrate", SettingsCategory.ADVANCED, R.string.settings_touch_calibrate, R.string.settings_touch_calibrate_desc,
            R.string.action_calibrate, R.string.action_calibrate, setOf(SettingsSurface.CAR),
            available = { CarState.touchscreen.value },
        ) { Projection.active?.calibrate() },
        ActionSetting(
            "touch_forget", SettingsCategory.ADVANCED, R.string.settings_touch_forget, R.string.settings_touch_forget_desc,
            R.string.action_forget, R.string.action_forgotten, setOf(SettingsSurface.PHONE),
        ) { context ->
            TouchMemory(context).forget()
            Projection.active?.forgetTouches()
        },
        ChoiceSetting("debug_overlay", SettingsCategory.ADVANCED, R.string.settings_debug, R.string.settings_debug_desc, onOff, { it.debugOverlay }, LauncherSettings::setDebugOverlay),
    )

    /** A category's settings on one surface, in the catalog's order. */
    fun items(category: SettingsCategory, surface: SettingsSurface): List<SettingItem> =
        all.filter { it.category == category && surface in it.surfaces && (it !is ActionSetting || it.available()) }

    /** The categories with something to show in the car. */
    fun carCategories(): List<SettingsCategory> = SettingsCategory.entries.filter { items(it, SettingsSurface.CAR).isNotEmpty() }
}
