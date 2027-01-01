package com.workspacehub.launcher

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.PathParser
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** How WorkspaceHub's own icons are colored. The names are saved, so they stay. */
enum class SymbolLook(val title: String) { Wallpaper("Your theme"), Muted("Your theme, dark"), Colorful("A color each"), Dark("White on black"), Light("Black on white") }

/** How they are drawn. */
enum class SymbolDraw(val title: String) { Line("Lines"), TwoTone("Two-tone"), Filled("Filled") }

/** One drawing in the icon library, as paths on a square of 24. */
class Glyph(val name: String, val title: String, val group: String, private val tags: String, private val lines: List<String>, private val solids: List<String>) {
    /** What the drawing is saved as where a picture's file name could also be. */
    val key get() = "@$name"
    fun matches(words: String) = words.isBlank() || words.trim().lowercase().split(' ').all { it in title.lowercase() || it in tags || it in name || it in group.lowercase() }

    val outline by lazy { lines.map { PathParser.createPathFromPathData(it)!! } }
    /** Its filled version, or null if it has none. */
    val filled by lazy { solids.map { PathParser.createPathFromPathData(it)!! }.ifEmpty { null } }
    /** The parts of the outline that enclose something. */
    val inside by lazy {
        Path().also { all ->
            for (path in outline) {
                val measure = PathMeasure(path, false)
                do {
                    val (from, to) = FloatArray(2) to FloatArray(2)
                    if (measure.length < 4 || !measure.getPosTan(0f, from, null) || !measure.getPosTan(measure.length, to, null)) continue
                    if (measure.isClosed || hypot(from[0] - to[0], from[1] - to[1]) < .15f) measure.getSegment(0f, measure.length, all, true)
                } while (measure.nextContour())
            }
        }
    }
}

/** The icon library: Tabler's line icons, and a few drawn for WorkspaceHub. */
object Glyphs {
    private lateinit var assets: AssetManager
    fun open(from: AssetManager) { assets = from }

    val all: List<Glyph> by lazy {
        assets.open("icons.tsv").bufferedReader().readLines().filter { it.isNotBlank() }.map { row ->
            val (name, title, group, tags, lines) = row.split('\t')
            Glyph(name, title, group, tags, lines.split('|'), row.split('\t')[5].split('|').filter { it.isNotEmpty() })
        }
    }
    private val byName by lazy { all.associateBy { it.name } }

    /** The drawing saved as [key], with or without its @. */
    fun find(key: String?): Glyph? = key?.let { byName[it.removePrefix("@")] }

    private val colors = listOf(0xFF2F8FE0, 0xFFD9534A, 0xFF2FA866, 0xFFE0A83A, 0xFF7A63E8, 0xFF35A9C9, 0xFFC94F8D, 0xFFE5774B, 0xFF2F9E9A, 0xFF5A7BEF)
    fun colorOf(glyph: Glyph): Color = Color(Symbol.entries.find { it.glyph == glyph.name }?.color ?: colors[abs(glyph.name.hashCode()) % colors.size])
}

/** Basic apps and the drawings that stand for them. [packages] finds the apps; those without any are only for choosing yourself. The names are saved. */
enum class Symbol(val title: String, val glyph: String, val color: Long, packages: String? = null) {
    Calculator("Calculator", "calculator", 0xFF5B6472, "calculator|calc"),
    Camera("Camera", "camera", 0xFF3B4250, "camera|googlecamera"),
    Gallery("Gallery", "photo", 0xFF2F8FE0, "gallery|gallery3d|photos"),
    Clock("Clock", "clock", 0xFFD9534A, "clock|deskclock|alarmclock|clockpackage"),
    Settings("Settings", "settings", 0xFF4A5563, "settings"),
    Files("Files", "folder-tall", 0xFFE0A83A, "files|myfiles|filemanager|fileexplorer|documentsui"),
    Phone("Phone", "phone", 0xFF2FA866, "phone|dialer|contacts\\.activities\\.dialtactsactivity"),
    Messages("Messages", "message-dots", 0xFF3E8EF0, "messages|messaging|mms"),
    Contacts("Contacts", "user", 0xFF5A7BEF, "contacts"),
    Calendar("Calendar", "calendar", 0xFFE5674B, "calendar"),
    Notes("Notes", "notes", 0xFFD99A26, "notes?|notepad|memo|keep"),
    Recorder("Recorder", "microphone", 0xFFC94F6D, "recorder|soundrecorder|voicerecorder|voicenote"),
    Weather("Weather", "cloud", 0xFF35A9C9, "weather|weather2"),
    Mail("Mail", "mail", 0xFF7A63E8),
    Browser("Browser", "world", 0xFF2F9E9A),
    Music("Music", "music", 0xFF8B4FE0),
    Play("Play", "player-play", 0xFFD64545);

    private val match = packages?.let { Regex("(^|\\.)($it)($|\\.)") }

    companion object {
        /** The symbol for an app by its [Tile.iconKey], or null for apps with a brand of their own. */
        fun of(key: String): Symbol? {
            if (key.startsWith("file:") || key.startsWith("chat:") || key.startsWith("glyph:")) return null
            val name = key.substringBefore('/').lowercase()
            return entries.firstOrNull { it.match?.containsMatchIn(name) == true }
        }

        /** The drawing an [IconStyle.symbol] names: one of these, or any in the library. */
        fun glyph(name: String?): Glyph? = Glyphs.find(entries.find { it.name == name }?.glyph ?: name)
    }
}

/** The background for [glyph] in a certain [look], and the color of its lines. [own] is a color chosen for all of them. */
fun symbolColors(glyph: Glyph, look: SymbolLook, scheme: ColorScheme, theme: Blend, own: Blend? = null): Pair<Blend, Color> = if (own != null) own to own.ink else when (look) {
    SymbolLook.Wallpaper -> theme to theme.ink
    SymbolLook.Muted -> Blend(scheme.secondaryContainer) to readable(Color(theme.first), scheme.secondaryContainer)
    SymbolLook.Colorful -> Glyphs.colorOf(glyph).let { Blend(it) to Color.White }
    SymbolLook.Dark -> Blend(Color(0xFF111316)) to Color.White
    SymbolLook.Light -> Blend(Color(0xFFF4F5F6)) to Blend.Ink
}

/** Draws [glyph] in white, in the middle of a square as wide as a hexagon is tall. [line] is how thick its lines are. Clocks show [time]. */
fun drawGlyph(glyph: Glyph, size: Int, draw: SymbolDraw = SymbolDraw.Line, line: Float = 2f, time: LocalTime = LocalTime.now(), fit: Float = .6f): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.translate(size / 2f, size / 2f)
    (size * fit / 24).let { canvas.scale(it, it) }
    canvas.translate(-12f, -12f)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; style = Paint.Style.STROKE; strokeWidth = line; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    fun solid(strength: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; alpha = (255 * strength).toInt() }
    if (glyph.name == Symbol.Clock.glyph) {
        if (draw != SymbolDraw.Line) canvas.drawCircle(12f, 12f, if (draw == SymbolDraw.Filled) 10f else 9f, solid(if (draw == SymbolDraw.Filled) 1f else .34f))
        if (draw != SymbolDraw.Filled) canvas.drawCircle(12f, 12f, 9f, stroke)
        else stroke.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        fun hand(turn: Double, reach: Float) = canvas.drawLine(12f, 12f, 12 + (sin(turn) * reach).toFloat(), 12 - (cos(turn) * reach).toFloat(), stroke)
        hand((time.hour % 12 + time.minute / 60.0) * Math.PI / 6, 3.6f)
        hand(time.minute * Math.PI / 30, 5.6f)
        return bitmap
    }
    val filled = glyph.filled
    if (draw == SymbolDraw.Filled && filled != null) filled.forEach { canvas.drawPath(it, solid(1f)) }
    else {
        // Drawings without a filled version get a stronger tint instead, which keeps their details.
        if (draw != SymbolDraw.Line) canvas.drawPath(glyph.inside, solid(if (draw == SymbolDraw.Filled) .5f else .34f))
        glyph.outline.forEach { canvas.drawPath(it, stroke) }
    }
    return bitmap
}
