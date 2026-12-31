package com.workspacehub.launcher

import org.json.JSONObject
import java.net.URLEncoder
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale

/** The dark gray that widgets start with. */
const val SLATE = 0xFF232B34.toInt()
const val WIDEST_WIDGET = 10

/** Whether a kind of widget is one row, three rows, or your choice. */
enum class Rows { Bar, Tall, Either }

/** Names are saved with the grid, so renaming one here loses the widgets of that kind. */
enum class WidgetKind(val title: String, val about: String, val width: Int, val rows: Rows, val startsTall: Boolean = true, val narrowest: Int = 2) {
    Search("Search bar", "Search the web in your browser", 5, Rows.Bar, narrowest = 1),
    Clock("Clock", "The time here, or in another city", 3, Rows.Either, false),
    Analog("Clock with hands", "A round clock face", 3, Rows.Tall, narrowest = 3),
    Date("Date", "Today's day and date", 3, Rows.Either, false),
    Month("Month", "This month at a glance", 4, Rows.Tall, narrowest = 4),
    Weather("Weather", "Now, and today's high and low", 3, Rows.Either),
    Events("Calendar events", "What's next on your calendar", 4, Rows.Either, narrowest = 3),
    Note("Note", "A few words to keep in sight", 3, Rows.Either),
    Todo("To-do list", "Tick things off", 4, Rows.Either, narrowest = 3),
    Countdown("Countdown", "Days until a date", 3, Rows.Either),
    Photo("Photo", "A picture from your phone", 3, Rows.Either),
    Music("Music buttons", "Play, pause and skip", 3, Rows.Bar, narrowest = 3),
    Battery("Battery", "Charge left", 2, Rows.Bar, narrowest = 1),
    Torch("Flashlight", "On and off with a tap", 1, Rows.Bar, narrowest = 1),
    Contact("Contact", "Dial someone with a tap", 2, Rows.Bar, narrowest = 1),
    Storage("Storage", "Free space on this phone", 2, Rows.Bar),
}

val SearchEngines = linkedMapOf(
    "Google" to "https://www.google.com/search?q=",
    "DuckDuckGo" to "https://duckduckgo.com/?q=",
    "Bing" to "https://www.bing.com/search?q=",
    "Brave" to "https://search.brave.com/search?q=",
    "Startpage" to "https://www.startpage.com/do/search?q=",
)

/** A web address is opened as it is; anything else is searched for. */
fun searchAddress(engine: String?, text: String): String =
    webLink(text) ?: ((SearchEngines[engine] ?: SearchEngines.values.first()) + URLEncoder.encode(text.trim(), "UTF-8"))

data class Task(val text: String, val done: Boolean)

fun readTasks(saved: String?): List<Task> =
    saved.orEmpty().lines().filter { it.length > 2 }.map { Task(it.drop(2), it.startsWith("x")) }

fun writeTasks(tasks: List<Task>): String =
    tasks.joinToString("\n") { (if (it.done) "x " else "- ") + it.text.replace('\n', ' ') }

/** For example "12 days" or "Today", or null if no date is set. */
fun countdown(date: String?, today: LocalDate): String? {
    val days = runCatching { ChronoUnit.DAYS.between(today, LocalDate.parse(date)) }.getOrNull() ?: return null
    return when {
        days == 0L -> "Today"
        days == 1L -> "1 day"
        days > 0 -> "$days days"
        days == -1L -> "1 day ago"
        else -> "${-days} days ago"
    }
}

/** The days of a month in rows of seven, with null before the first and after the last. */
fun monthRows(month: YearMonth, firstDay: DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek): List<List<Int?>> {
    val before = (month.atDay(1).dayOfWeek.value - firstDay.value).mod(7)
    val days = List(before) { null } + (1..month.lengthOfMonth())
    return days.chunked(7).map { it + List(7 - it.size) { null } }
}

/** Temperatures are in Celsius. */
data class Weather(val place: String, val now: Double, val high: Double, val low: Double, val code: Int) {
    val words get() = when (code) {
        0 -> "Clear"
        1, 2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        in 51..57 -> "Drizzle"
        in 61..67 -> "Rain"
        in 71..77 -> "Snow"
        in 80..82 -> "Showers"
        85, 86 -> "Snow showers"
        in 95..99 -> "Thunderstorm"
        else -> "Unknown"
    }
}

fun degrees(celsius: Double, fahrenheit: Boolean) = "${Math.round(if (fahrenheit) celsius * 9 / 5 + 32 else celsius)}°"

fun readForecast(place: String, json: String): Weather {
    val root = JSONObject(json)
    val current = root.getJSONObject("current")
    val day = root.getJSONObject("daily")
    return Weather(
        place, current.getDouble("temperature_2m"), day.getJSONArray("temperature_2m_max").getDouble(0),
        day.getJSONArray("temperature_2m_min").getDouble(0), current.getInt("weather_code"),
    )
}

/** Looks a city up by name and gets its weather from Open-Meteo. Null if no such city is known. */
fun fetchWeather(city: String): Weather? {
    val found = JSONObject(httpGet("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + URLEncoder.encode(city.trim(), "UTF-8")).text)
        .optJSONArray("results")?.optJSONObject(0) ?: return null
    val spot = "latitude=${found.getDouble("latitude")}&longitude=${found.getDouble("longitude")}"
    val wanted = "current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1"
    return readForecast(found.getString("name"), httpGet("https://api.open-meteo.com/v1/forecast?$spot&$wanted").text)
}
